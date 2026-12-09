package app.nestro.phone

import app.nestro.data.NestroDao
import app.nestro.data.PhoneAgentTaskStore
import app.nestro.data.runCatchingCancellable
import app.nestro.agent.AgentAuthorization
import app.nestro.agent.AgentPermissionRouter
import app.nestro.agent.AgentRuntime
import app.nestro.agent.AgentTaskExecutionContext
import app.nestro.agent.AgentToolPermission
import app.nestro.agent.AgentToolRequest
import app.nestro.agent.AgentToolResult
import app.nestro.agent.AgentToolSpec
import app.nestro.agent.AgentToolLeaseRegistry
import app.nestro.agent.AgentToolCatalog
import app.nestro.agent.DefaultAgentRuntime
import app.nestro.agent.InMemoryAgentToolCatalog
import app.nestro.agent.RoomAgentTaskStateStore
import app.nestro.agent.RoomAgentTaskTraceStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Executes typed actions only. Model prose is never interpreted as a click command. */
object PhoneAgentExecutor {
    sealed class Action {
        data class OpenUrl(val url: String) : Action()
        data class LaunchApp(val packageName: String) : Action()
        data class DownloadAsset(val url: String, val displayName: String, val sourceUrl: String, val licenseLabel: String) : Action()
        data class ClickText(val exactText: String, val expectedAfter: String? = null) : Action()
        /** 按快照标注的千分比坐标点按：用于无文字的图标控件，或多个同名目标中点指定的一个。 */
        data class ClickAt(val xPermille: Int, val yPermille: Int, val expectedAfter: String? = null) : Action()
        data class EnterText(val fieldLabel: String, val value: String) : Action()
        data class Scroll(val direction: String) : Action()
        data class Wait(val millis: Long) : Action()
        data class VerifyText(val expected: String) : Action()
        object Back : Action()
        data class ConfirmSensitive(val description: String) : Action()
    }
    /**
     * 第16轮小窗显隐：正在操作手机的任务集合。对话页小窗与悬浮胶囊统一由它驱动——
     * 只在操作中显示，闲时/结束/失败/取消/等用户时立即收起（runFrom 的 finally 保证）。
     */
    private val _operatingTaskIds = MutableStateFlow<Set<String>>(emptySet())
    val operatingTaskIds: StateFlow<Set<String>> = _operatingTaskIds.asStateFlow()

    enum class Outcome { COMPLETED, PAUSED, WAITING_USER, FAILED, CANCELLED }
    data class ActionResult(val index: Int, val action: String, val success: Boolean, val detail: String)
    data class ExecutionResult(val outcome: Outcome, val completedActions: Int, val results: List<ActionResult>, val handoffReason: String = "")

    suspend fun execute(dao: NestroDao, taskId: String, taskContext: AgentTaskExecutionContext, actions: List<Action>, markTaskCompleted: Boolean = true, catalog: AgentToolCatalog = InMemoryAgentToolCatalog(), onProgress: suspend (Int, ActionResult) -> Unit = { _, _ -> }): ExecutionResult {
        require(actions.size in 1..80) { "任务动作数量必须为 1 到 80" }
        PhoneAgentTaskStore.persistActions(dao, taskId, actions)
        return runFrom(dao, taskId, taskContext, actions, 0, markTaskCompleted, catalog, onProgress)
    }

    /** Resume only previously persisted actions. If waiting for the user, skip the handoff marker after user completion. */
    suspend fun resume(dao: NestroDao, taskId: String, taskContext: AgentTaskExecutionContext, afterUserHandoff: Boolean = false, allowRetryCurrentAction: Boolean = false, catalog: AgentToolCatalog = InMemoryAgentToolCatalog(), onProgress: suspend (Int, ActionResult) -> Unit = { _, _ -> }): ExecutionResult {
        val task = dao.phoneAgentTask(taskId) ?: return ExecutionResult(Outcome.FAILED, 0, emptyList(), "任务不存在")
        val actionCount = try { PhoneAgentTaskStore.decodeActions(task.planJson).size } catch (_: Exception) { 0 }
        if (task.status in setOf(PhoneAgentTaskStore.STATUS_RUNNING, PhoneAgentTaskStore.STATUS_FAILED, PhoneAgentTaskStore.STATUS_INTERRUPTED) && task.currentStep < actionCount && !allowRetryCurrentAction) {
            PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_PAUSED, task.currentStep)
            taskContext.pause("任务曾在动作执行期间中断。请先核对手机当前页面，再点击继续。")
            return ExecutionResult(Outcome.PAUSED, 0, emptyList(), "任务曾在动作执行期间中断。请先核对手机当前页面，再点击继续。")
        }
        val actions = try {
            PhoneAgentTaskStore.decodeActions(task.planJson)
        } catch (error: Exception) {
            return ExecutionResult(
                Outcome.FAILED, 0, emptyList(),
                PhoneAgentRecoveryPolicy.humanDetail(error.message, "动作计划无法恢复，请重新派活")
            )
        }
        val start = if (afterUserHandoff && task.status == PhoneAgentTaskStore.STATUS_WAITING_USER &&
            actions.getOrNull(task.currentStep) is Action.ConfirmSensitive) task.currentStep + 1 else task.currentStep
        return runFrom(dao, taskId, taskContext, actions, start, false, catalog, onProgress)
    }

    private suspend fun runFrom(dao: NestroDao, taskId: String, taskContext: AgentTaskExecutionContext, actions: List<Action>, startIndex: Int, markTaskCompleted: Boolean, catalog: AgentToolCatalog, onProgress: suspend (Int, ActionResult) -> Unit): ExecutionResult {
        // 第16轮：操作中状态与胶囊同起同落——try/finally 保证任何结局（完成/失败/取消/
        // 等用户/异常）都收起，闲时绝不挂着。等用户接手靠对话内提示，不再靠胶囊常驻。
        _operatingTaskIds.update { it + taskId }
        try {
            return runFromInner(dao, taskId, taskContext, actions, startIndex, markTaskCompleted, catalog, onProgress)
        } finally {
            _operatingTaskIds.update { it - taskId }
            PhoneAgentCapsuleHost.hideCapsule()
        }
    }

    private suspend fun runFromInner(dao: NestroDao, taskId: String, taskContext: AgentTaskExecutionContext, actions: List<Action>, startIndex: Int, markTaskCompleted: Boolean, catalog: AgentToolCatalog, onProgress: suspend (Int, ActionResult) -> Unit): ExecutionResult {
        val task = dao.phoneAgentTask(taskId) ?: return ExecutionResult(Outcome.FAILED, 0, emptyList(), "任务不存在")
        if (task.status == PhoneAgentTaskStore.STATUS_CANCELLED) {
            return ExecutionResult(Outcome.CANCELLED, 0, emptyList(), "任务已取消")
        }
        val agentStates = RoomAgentTaskStateStore(dao)
        // 第16轮操作整链：环境脱落（连接断开）先自动重连再派活，不直接卡死；
        // 重连仍失败才暂停说人话，点继续可重试。
        val service = PhoneAgentExecutionEnvironmentProvider.active
            ?: PhoneAgentExecutionEnvironmentProvider.recoverer?.invoke()
        if (service == null) {
            val reason = "连接还没恢复，自动重连没成功。点继续重试。"
            PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_PAUSED, task.currentStep)
            taskContext.pause(reason)
            return ExecutionResult(Outcome.PAUSED, 0, emptyList(), reason)
        }
        if (!service.hasValidGrant()) {
            PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_PAUSED, task.currentStep)
            taskContext.pause("没有有效的操作授权")
            return ExecutionResult(Outcome.PAUSED, 0, emptyList(), "没有有效的操作授权")
        }
        // 第16轮：开跑前确保助手在线、虚拟屏有画面（掉线自动重连、无首帧重建一次）。
        service.ensureChannelReady()?.let { reason ->
            PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_PAUSED, startIndex)
            taskContext.pause(reason)
            return ExecutionResult(Outcome.PAUSED, 0, emptyList(), reason)
        }
        val results = mutableListOf<ActionResult>()
        taskContext.checkpoint(task.planJson, startIndex)
        PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_RUNNING, startIndex)
        PhoneAgentCapsuleHost.showCapsuleFor("正在执行：" + task.goal.take(24))
        var action: Action = actions.getOrNull(startIndex) ?: Action.Wait(0)
        val toolPermissionRouter = AgentPermissionRouter { _, _ ->
                when {
                    service.isTaskStopped(taskId) -> AgentAuthorization.Deny("用户已请求停止")
                    !service.hasValidGrant() -> AgentAuthorization.Deny("操作授权已失效")
                    else -> AgentAuthorization.Allow
                }
            }
        for (index in startIndex until actions.size) {
            val latestTask = dao.phoneAgentTask(taskId)
                ?: return ExecutionResult(Outcome.FAILED, results.size, results, "任务不存在")
            if (latestTask.status == PhoneAgentTaskStore.STATUS_CANCELLED) {
                return ExecutionResult(Outcome.CANCELLED, results.size, results, "任务已取消")
            }
            if (service.isTaskStopped(taskId)) {
                PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_PAUSED, index)
                taskContext.pause("用户已请求停止")
                return ExecutionResult(Outcome.PAUSED, results.size, results, "用户已请求停止")
            }
            if (!service.hasValidGrant()) {
                PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_PAUSED, index)
                taskContext.pause("操作授权已失效")
                return ExecutionResult(Outcome.PAUSED, results.size, results, "操作授权已失效")
            }
            var screenBeforeAction = service.captureVisibleText()
            if (PhoneAgentRecoveryPolicy.isScreenUnreadable(screenBeforeAction)) {
                // 第16轮：执行中掉线——自动重连一次后从当前步续跑；当前动作还没执行，
                // 已完成的动作（尤其已发送的）绝不重放。恢复不了暂停在当前步说人话。
                val recoverReason = service.ensureChannelReady()
                screenBeforeAction = service.captureVisibleText()
                if (recoverReason != null || PhoneAgentRecoveryPolicy.isScreenUnreadable(screenBeforeAction)) {
                    val reason = PhoneAgentRecoveryPolicy.pauseMessage(
                        index, actions.size, actionLabel(actions[index])
                    )
                    PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_PAUSED, index)
                    taskContext.pause(reason)
                    return ExecutionResult(Outcome.PAUSED, results.count { it.success }, results, reason)
                }
            }
            if (PhoneAgentScreenSafetyPolicy.requiresUserHandoff(screenBeforeAction)) {
                val message = "检测到登录、验证码或风控页面。请在目标应用中自行完成验证，再回到任务页继续。"
                val handedOff = service.handoffToUser(taskId, message)
                val userMessage = if (handedOff) message else "$message 隔离屏自动交接未成功，请检查执行窗口。"
                PhoneAgentTaskStore.recordActionResult(dao, taskId, index, "需要用户接手", false, userMessage)
                PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_WAITING_USER, index)
                taskContext.waitForUser(userMessage)
                return ExecutionResult(Outcome.WAITING_USER, results.size, results, userMessage)
            }
            action = actions[index]
            if (action is Action.ClickText &&
                PhoneAgentScreenSafetyPolicy.requiresNavigationStartHandoff(screenBeforeAction, action.exactText)
            ) {
                val message = "即将启动地图导航，请本人核对路线后再启动。"
                val handedOff = service.handoffToUser(taskId, message)
                val userMessage = if (handedOff) message else "$message 隔离屏自动交接未成功，请检查执行窗口。"
                // This action is always user-owned; never replay the navigation-start click on resume.
                val resumeAt = index + 1
                PhoneAgentTaskStore.recordActionResult(
                    dao,
                    taskId,
                    index,
                    "等待用户确认启动导航",
                    handedOff,
                    if (handedOff) "已交由用户本人核对路线并启动导航" else userMessage
                )
                PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_WAITING_USER, resumeAt)
                taskContext.checkpoint(task.planJson, resumeAt)
                taskContext.waitForUser(userMessage)
                return ExecutionResult(Outcome.WAITING_USER, results.size, results, userMessage)
            }
            if (action is Action.ConfirmSensitive) {
                val handedOff = service.handoffToUser(taskId, action.description)
                val userMessage = if (handedOff) action.description else "${action.description} 隔离屏自动交接未成功，请检查执行窗口。"
                PhoneAgentTaskStore.recordActionResult(dao, taskId, index, "等待用户", false, userMessage)
                PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_WAITING_USER, index)
                taskContext.waitForUser(userMessage)
                return ExecutionResult(Outcome.WAITING_USER, results.size, results, userMessage)
            }
            val toolId = toolIdFor(action)
            catalog.register(
                AgentToolSpec(
                    id = toolId,
                    description = "执行当前步骤指定的手机动作：" + action.javaClass.simpleName,
                    permission = AgentToolPermission.DEVICE_ACTION
                )
            ) {
                        val executingAction = action
                        var actionOutput = ""
                        val attempt = runCatchingCancellable {
                            when (executingAction) {
                                is Action.OpenUrl -> {
                                    val before = service.captureVisibleText()
                                    val opened = service.openUrl(executingAction.url)
                                    delay(1200)
                                    opened && service.screenTextChanged(before)
                                }
                                is Action.LaunchApp -> {
                                    val beforePackage = service.activePackageName()
                                    val beforeText = service.captureVisibleText()
                                    // 第17轮③：启动失败原因透传人话（如微信在主屏开着先切走）。
                                    val launch = service.launchPackageResult(executingAction.packageName)
                                    if (!launch.success) actionOutput = launch.humanDetail
                                    delay(1000)
                                    launch.success && (service.activePackageName() != beforePackage || service.screenTextChanged(beforeText))
                                }
                                is Action.DownloadAsset -> {
                                    val imported = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        service.downloadAsset(taskId, task.projectId, executingAction.url, executingAction.displayName, executingAction.sourceUrl, executingAction.licenseLabel)
                                    }
                                    actionOutput = imported.orEmpty()
                                    actionOutput.isNotBlank()
                                }
                                is Action.ClickText -> {
                                    val before = service.captureVisibleText()
                                    val clicked = service.clickVisibleText(executingAction.exactText)
                                    if (clicked) {
                                        delay(500)
                                        if (executingAction.expectedAfter != null) service.verifyVisibleText(executingAction.expectedAfter)
                                        else service.screenTextChanged(before)
                                    } else false
                                }
                                is Action.ClickAt -> {
                                    val before = service.captureVisibleText()
                                    val clicked = service.clickAt(executingAction.xPermille, executingAction.yPermille)
                                    if (clicked) {
                                        delay(500)
                                        if (executingAction.expectedAfter != null) service.verifyVisibleText(executingAction.expectedAfter)
                                        else service.screenTextChanged(before)
                                    } else false
                                }
                                is Action.EnterText -> service.setTextOnVisibleField(executingAction.fieldLabel, executingAction.value)
                                is Action.Scroll -> {
                                    val before = service.captureVisibleText()
                                    val scrolled = service.scroll(executingAction.direction)
                                    if (scrolled) { delay(350); service.screenTextChanged(before) } else false
                                }
                                is Action.Wait -> { delay(executingAction.millis.coerceIn(0, 10_000)); true }
                                is Action.VerifyText -> service.verifyVisibleText(executingAction.expected)
                                Action.Back -> {
                                    val beforePackage = service.activePackageName()
                                    val beforeText = service.captureVisibleText()
                                    val backed = service.pressBack()
                                    if (backed) { delay(350); service.activePackageName() != beforePackage || service.screenTextChanged(beforeText) } else false
                                }
                                is Action.ConfirmSensitive -> false
                            }
                        }
                        val failure = attempt.exceptionOrNull()
                        val success = attempt.getOrDefault(false)
                        // 第16轮：失败详情只说中文人话，英文异常原文永不直出到对话。
                        val detail = if (failure != null) {
                            PhoneAgentRecoveryPolicy.humanDetail(failure.message, "这一步没执行成功，点继续重试")
                        } else if (success) actionOutput.ifBlank { "动作已执行并核验" }
                        else actionOutput.ifBlank { "目标未匹配或动作未成功" }
                        AgentToolResult(success = success, output = detail, error = if (success) "" else detail)
                    }
            val toolLease = AgentToolLeaseRegistry.open(taskId, catalog, setOf(toolId))
            val runtime: AgentRuntime = DefaultAgentRuntime(
                catalog = toolLease.access,
                permissions = toolPermissionRouter,
                states = agentStates,
                traces = RoomAgentTaskTraceStore(dao),
                executionContext = taskContext
            )
            val toolResult = try {
                runtime.execute(AgentToolRequest(taskId, toolId))
            } finally {
                AgentToolLeaseRegistry.release(toolLease.id)
                catalog.remove(toolId)
            }
            val success = toolResult.success
            val detail = if (success) toolResult.output.ifBlank { "动作已执行并核验" }
                else toolResult.error.ifBlank { "目标未匹配或动作未成功" }
            val result = ActionResult(index, actionLabel(action), success, detail)
            results += result
            PhoneAgentTaskStore.recordActionResult(dao, taskId, index, result.action, result.success, result.detail)
            onProgress(index + 1, result)
            if (!success) {
                val stoppedOrUnauthorized = service.isTaskStopped(taskId) || !service.hasValidGrant()
                when {
                    toolResult.requiresUser -> {
                        PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_WAITING_USER, index)
                        taskContext.waitForUser(detail)
                    }
                    stoppedOrUnauthorized -> {
                        // Preserve the domain-level ambiguous-action marker so the UI requires
                        // a manual page check before retrying a possibly completed external action.
                        PhoneAgentTaskStore.markInterrupted(dao, taskId)
                        taskContext.pause(detail)
                    }
                    else -> {
                        PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_FAILED, index)
                        taskContext.fail(detail)
                    }
                }
                val outcome = if (toolResult.requiresUser) Outcome.WAITING_USER
                    else if (stoppedOrUnauthorized) Outcome.PAUSED
                    else Outcome.FAILED
                return ExecutionResult(outcome, results.count { it.success }, results, detail)
            }
            PhoneAgentTaskStore.updateProgress(dao, taskId, PhoneAgentTaskStore.STATUS_RUNNING, index + 1)
            taskContext.checkpoint(task.planJson, index + 1)
        }
        PhoneAgentTaskStore.updateProgress(
            dao, taskId,
            if (markTaskCompleted) PhoneAgentTaskStore.STATUS_COMPLETED else PhoneAgentTaskStore.STATUS_RUNNING,
            actions.size
        )
        taskContext.checkpoint(task.planJson, actions.size)
        if (markTaskCompleted) taskContext.transition(app.nestro.agent.AgentTaskStatus.COMPLETED, currentStep = actions.size)
        return ExecutionResult(Outcome.COMPLETED, results.size, results)
    }
    private fun actionLabel(action: Action): String = when (action) {
        is Action.OpenUrl -> {
            val uri = runCatching { java.net.URI(action.url) }.getOrNull()
            if (uri?.host in setOf("html.duckduckgo.com", "www.google.com", "www.bing.com")) {
                val encodedQuery = uri?.rawQuery.orEmpty().substringAfter("q=", "")
                val query = runCatching { java.net.URLDecoder.decode(encodedQuery, "UTF-8") }.getOrDefault("")
                "网页搜索：" + PhoneAgentRiskPolicy.redactSensitiveText(query).take(80)
            } else {
                "打开网页：" + (uri?.host ?: "网页")
            }
        }
        is Action.LaunchApp -> "打开应用：" + action.packageName.take(80)
        is Action.DownloadAsset -> "下载并导入素材：" + action.displayName.take(80) + "；授权：" + action.licenseLabel.take(60)
        is Action.ClickText -> "点击目标：" + PhoneAgentRiskPolicy.redactSensitiveText(action.exactText).take(80)
        is Action.ClickAt -> "点击坐标：[${action.xPermille},${action.yPermille}]"
        is Action.EnterText -> "填写字段：" + action.fieldLabel.take(60) + "（${action.value.length} 字符，内容不记录）"
        is Action.Scroll -> if (action.direction == "forward") "向下滚动" else "向上滚动"
        is Action.Wait -> "等待 ${action.millis.coerceIn(0, 10_000)} ms"
        is Action.VerifyText -> "核验页面文字：" + PhoneAgentRiskPolicy.redactSensitiveText(action.expected).take(80)
        Action.Back -> "返回上一页"
        is Action.ConfirmSensitive -> "等待用户处理：" + PhoneAgentRiskPolicy.redactSensitiveText(action.description).take(100)
    }

    private fun toolIdFor(action: Action): String = when (action) {
        is Action.OpenUrl -> "phone.open_url"
        is Action.LaunchApp -> "phone.launch_app"
        is Action.DownloadAsset -> "phone.download_asset"
        is Action.ClickText -> "phone.click"
        is Action.ClickAt -> "phone.click_at"
        is Action.EnterText -> "phone.enter_text"
        is Action.Scroll -> "phone.scroll"
        is Action.Wait -> "phone.wait"
        is Action.VerifyText -> "phone.verify"
        Action.Back -> "phone.back"
        is Action.ConfirmSensitive -> "phone.confirm_sensitive"
    }

}
