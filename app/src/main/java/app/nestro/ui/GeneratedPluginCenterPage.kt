package app.nestro.ui

import app.nestro.ui.theme.NestroTypeScale

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.nestro.NestroApplication
import app.nestro.data.GeneratedPluginDraftTransport
import app.nestro.data.GeneratedPluginFactory
import app.nestro.data.GeneratedPluginPackage
import app.nestro.data.GeneratedPluginPackageCodec
import app.nestro.data.GeneratedPluginPackageValidator
import app.nestro.data.GeneratedPluginStore
import app.nestro.data.AgentTaskStateEntity
import app.nestro.data.AgentTaskTraceEntity
import app.nestro.data.ModelConfig
import kotlinx.coroutines.Dispatchers
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.text.DateFormat
import java.util.Date
import org.json.JSONObject
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class GeneratedPluginAuditEntry(
    val state: AgentTaskStateEntity,
    val traces: List<AgentTaskTraceEntity>
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun GeneratedPluginCenterPage(
    application: NestroApplication,
    configs: List<ModelConfig>,
    onUsage: (ModelConfig, Int, Int) -> Unit,
    onProviderUsage: (ModelConfig, Int, Int) -> Unit,
    onBack: (() -> Unit)? = null
) {
    val store = remember(application) { GeneratedPluginStore(application) }
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<GeneratedPluginPackage?>(null) }
    var updateTarget by remember { mutableStateOf<GeneratedPluginPackage?>(null) }
    var plugins by remember {
        mutableStateOf(run {
            store.list(application.agentToolCatalog)
            store.list()
        })
    }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pluginToExport by remember { mutableStateOf<GeneratedPluginPackage?>(null) }
    var auditEntries by remember { mutableStateOf<List<GeneratedPluginAuditEntry>>(emptyList()) }

    suspend fun reloadAudit() {
        auditEntries = withContext(Dispatchers.IO) {
            val dao = application.database.dao()
            (
                dao.recoverableGeneratedPluginTaskStates(200) +
                    dao.recentGeneratedPluginTaskStates(10)
                )
                .distinctBy { it.taskId }
                .sortedByDescending { it.updatedAt }
                .map { state ->
                    GeneratedPluginAuditEntry(
                        state = state,
                        traces = dao.recentAgentTaskTraces(state.taskId, 20).reversed()
                    )
                }
        }
    }

    LaunchedEffect(application) { reloadAudit() }

    fun reload() {
        store.list(application.agentToolCatalog)
        plugins = store.list()
    }

    val pluginExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val selected = pluginToExport
        if (uri != null && selected != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = GeneratedPluginPackageCodec.encode(listOf(selected.copy(enabled = false)))
                        application.contentResolver.openOutputStream(uri)?.use { output ->
                            OutputStreamWriter(output, Charsets.UTF_8).use { writer -> writer.write(payload) }
                        } ?: error("无法写入插件包")
                    }
                }
                status = if (result.isSuccess) "插件包已导出。导入其他设备时仍需重新审核工具权限。" else
                    "插件导出失败：" + (result.exceptionOrNull()?.message ?: "未知错误")
                pluginToExport = null
            }
        } else {
            pluginToExport = null
        }
    }
    val pluginImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = ByteArrayOutputStream()
                        application.contentResolver.openInputStream(uri)?.use { input ->
                            val buffer = ByteArray(8 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(bytes.size() + count <= 1_000_000) { "插件包超过 1 MB 限制" }
                                bytes.write(buffer, 0, count)
                            }
                        } ?: error("无法读取插件包")
                        val decoded = GeneratedPluginPackageCodec.decode(bytes.toString(Charsets.UTF_8.name()))
                        require(decoded.size == 1) { "插件包必须且只能包含一个有效插件" }
                        val candidate = decoded.single().copy(enabled = false)
                        GeneratedPluginPackageValidator.validate(candidate, application.agentToolCatalog)
                        store.install(candidate, application.agentToolCatalog)
                        candidate
                    }
                }
                result.onSuccess { imported ->
                    application.refreshGeneratedPluginTools()
                    reload()
                    status = "插件包“${imported.name}”已导入并安装，默认关闭。请检查后再启用。"
                }.onFailure {
                    status = "插件导入失败：" + (it.message ?: "插件包无效或依赖工具不匹配")
                }
                busy = false
            }
        }
    }

    SettingsPageScaffold(
        title = "插件",
        subtitle = "描述流程，主模型组合已注册能力生成插件；不执行任意代码。",
        scrollKey = "plugins",
        onBack = onBack,
        headerTrailing = {
            OutlinedButton(onClick = { pluginImportLauncher.launch(arrayOf("application/json", "text/json")) }, enabled = !busy) {
                Text("导入插件")
            }
        }
    ) {
        SettingsGroupLabel("创建插件")
        SettingsGroupCard {
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = request,
            onValueChange = { request = it.take(8_000) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("描述要创建的插件") },
            minLines = 3
        )
        Button(
            onClick = {
                if (configs.isEmpty() || request.isBlank()) {
                    status = if (configs.isEmpty()) "请先在模型管理中配置可用模型。" else "先描述插件要完成的工作。"
                } else {
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val factory = GeneratedPluginFactory(
                                    GeneratedPluginDraftTransport { selectedConfigs, history, systemPrompt, usage ->
                                        application.chatExecutionService.completeWithFallback(
                                            selectedConfigs, history, systemPrompt,
                                            onUsage = usage, onProviderUsage = onProviderUsage
                                        )
                                    }
                                )
                                factory.generate(
                                    request = request.trim(),
                                    existingPluginIds = plugins.map { it.id }.filterNot { it == updateTarget?.id }.toSet(),
                                    discovery = application.agentToolCatalog,
                                    allowExistingPluginId = updateTarget?.id,
                                    configs = configs,
                                    onUsage = onUsage
                                )
                            }
                        }
                        result.onSuccess {
                            draft = it
                            status = "插件草案已生成。检查工作步骤后再安装；安装后默认关闭。"
                        }.onFailure {
                            status = "生成失败：" + (it.message ?: "模型没有返回有效插件包")
                        }
                        busy = false
                    }
                }
            },
            enabled = !busy && request.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "生成中…" else "AI 生成插件草案") }

            }
        }
        if (status.isNotBlank()) AnimatedStatusText(status, style = NestroTypeScale.secondary)

        draft?.let { candidate ->
            SettingsGroupCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("草案预览", style = NestroTypeScale.rowTitle)
                    Text("${candidate.name} · ${candidate.id} · v${candidate.version}")
                    Text(candidate.description, style = NestroTypeScale.secondary)
                    Text("输入参数：${candidate.inputs.joinToString { it.name + if (it.required) "（必填）" else "（可选）" }}")
                    candidate.steps.forEachIndexed { index, step ->
                        Text("${index + 1}. ${step.id} → ${step.toolId}", style = NestroTypeScale.secondary)
                    }
                    Text("安全边界：不执行任意代码；高风险设备、身份验证和金融工具不能加入插件。", style = NestroTypeScale.secondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val wasUpdate = updateTarget != null
                            val result = runCatching {
                                val target = updateTarget
                                if (target == null) store.install(candidate, application.agentToolCatalog)
                                else {
                                    require(candidate.id == target.id) { "升级草案必须保留原插件 ID" }
                                    store.replaceVersion(candidate, application.agentToolCatalog)
                                }
                            }
                            result.onSuccess {
                                draft = null
                                updateTarget = null
                                application.refreshGeneratedPluginTools()
                                reload()
                                            status = if (wasUpdate) "插件版本已更新并默认停用，可检查后重新启用。" else "插件已安装，默认关闭。启用后才能在主聊天中调用。"
                            }.onFailure { status = it.message ?: "插件安装/更新失败" }
                        }) { Text(if (updateTarget == null) "安装（默认关闭）" else "更新版本（默认关闭）") }
                        OutlinedButton(onClick = { draft = null; updateTarget = null }) { Text("丢弃草案") }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            SettingsGroupLabel("执行审计")
            OutlinedButton(onClick = { scope.launch { reloadAudit() } }, enabled = !busy) { Text("刷新记录") }
        }
        if (auditEntries.isEmpty()) {
            SettingsGroupCard {
                Text(
                    "暂无插件执行记录。",
                    style = NestroTypeScale.secondary,
                    color = Muted,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            auditEntries.forEach { entry ->
                SettingsGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${entry.state.owner.removePrefix("generated-plugin:")} · ${entry.state.status}",
                            style = NestroTypeScale.rowTitle
                        )
                        Text(DateFormat.getDateTimeInstance().format(Date(entry.state.updatedAt)), style = NestroTypeScale.groupLabel)
                        if (entry.state.lastError.isNotBlank()) {
                            Text(entry.state.lastError.take(600), color = ColorStop, style = NestroTypeScale.secondary)
                        }
                        entry.traces.forEach { trace ->
                            Text(
                                "${trace.event}：${trace.detail.take(400)}",
                                style = NestroTypeScale.secondary
                            )
                        }
                        if (
                            entry.state.kind == "generated_plugin" &&
                            entry.state.status in setOf("WAITING_FOR_USER", "WAITING_FOR_TASK", "PAUSED")
                        ) {
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val payload = entry.state.input
                                                val separator = payload.indexOf('\n')
                                                require(separator > 0 && payload.startsWith("request_id=")) {
                                                    "旧版插件任务没有可恢复的完整输入，请核对审计后重新发起"
                                                }
                                                val requestId = payload.substring("request_id=".length, separator)
                                                require(requestId.isNotBlank() && requestId.length <= 120)
                                                val inputObject = JSONObject(payload.substring(separator + 1))
                                                val arguments = buildMap {
                                                    val keys = inputObject.keys()
                                                    while (keys.hasNext()) {
                                                        val key = keys.next()
                                                        put(key, inputObject.optString(key).take(2_000))
                                                    }
                                                    put("__nestro_project_id", entry.state.projectId)
                                                    put("__nestro_conversation_id", entry.state.conversationId)
                                                    put("__nestro_request_id", requestId)
                                                }
                                                val toolId = "plugin." + entry.state.capabilityId
                                                when (application.agentApprovalCoordinator.authorize(
                                                    requestId,
                                                    toolId,
                                                    "恢复插件任务需要重新确认插件执行权限：${entry.state.title}"
                                                )) {
                                                    app.nestro.agent.AgentApprovalDecision.AUTHORIZE_ONCE,
                                                    app.nestro.agent.AgentApprovalDecision.AUTHORIZE_TASK -> {
                                                        val invocation = application.agentToolCatalog.invoke(toolId, arguments)
                                                        if (!invocation.success) {
                                                            error(invocation.error.ifBlank { invocation.output }.ifBlank { "插件恢复执行失败" })
                                                        }
                                                        invocation.output.ifBlank { "插件任务已恢复并完成。" }
                                                    }
                                                    app.nestro.agent.AgentApprovalDecision.REJECT -> {
                                                        application.agentTaskCoordinator.transitionTask(
                                                            entry.state.taskId,
                                                            app.nestro.agent.AgentTaskStatus.FAILED,
                                                            "用户拒绝恢复插件任务"
                                                        )
                                                        error("用户拒绝恢复插件任务")
                                                    }
                                                    null -> "审批窗口已关闭，任务继续保持等待；可稍后再次恢复。"
                                                }
                                            }
                                        }
                                        result.onSuccess { status = it }
                                            .onFailure { status = "插件恢复未完成：" + (it.message ?: "未知错误") }
                                        withContext(Dispatchers.IO) {
                                            val state = application.agentTaskCoordinator.state(entry.state.taskId)
                                            if (state?.status !in setOf(
                                                    app.nestro.agent.AgentTaskStatus.WAITING_FOR_USER,
                                                    app.nestro.agent.AgentTaskStatus.WAITING_FOR_TASK,
                                                    app.nestro.agent.AgentTaskStatus.PAUSED
                                                )
                                            ) {
                                                val separator = entry.state.input.indexOf('\n')
                                                if (separator > 0) {
                                                    application.agentApprovalCoordinator.endScopeAndAudit(
                                                        entry.state.input.substring("request_id=".length, separator),
                                                        "CLOSED"
                                                    )
                                                }
                                            }
                                            reloadAudit()
                                        }
                                        busy = false
                                    }
                                }
                            ) { Text("恢复插件任务并重新审批") }
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching {
                                                application.agentTaskCoordinator.cancel(entry.state.taskId)
                                                val separator = entry.state.input.indexOf('\n')
                                                if (separator > 0) {
                                                    application.agentApprovalCoordinator.endScopeAndAudit(
                                                        entry.state.input.substring("request_id=".length, separator),
                                                        "CANCELLED"
                                                    )
                                                }
                                            }
                                        }
                                        status = result.fold(
                                            { "插件待恢复任务已终止。" },
                                            { "终止插件任务失败：" + (it.message ?: "未知错误") }
                                        )
                                        reloadAudit()
                                        busy = false
                                    }
                                }
                            ) { Text("终止任务") }
                        }
                    }
                }
            }
        }

        SettingsGroupLabel("已安装插件（${plugins.size}）")
        if (plugins.isEmpty()) {
            SettingsGroupCard {
                Text(
                    "还没有安装插件。",
                    style = NestroTypeScale.secondary,
                    color = Muted,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
        plugins.forEach { plugin ->
                SettingsGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${plugin.name} · v${plugin.version}", style = NestroTypeScale.rowTitle)
                        Text(plugin.id, style = NestroTypeScale.groupLabel)
                        Text(plugin.description, style = NestroTypeScale.secondary)
                        val compatibility = runCatching {
                            GeneratedPluginPackageValidator.validate(plugin, application.agentToolCatalog)
                        }
                        if (compatibility.isFailure) {
                            Text(
                                "依赖不兼容：${compatibility.exceptionOrNull()?.message ?: "请重新审查插件"}",
                                style = NestroTypeScale.groupLabel,
                                color = ColorStop
                            )
                        }
                        Text("${plugin.steps.size} 个步骤 · ${plugin.inputs.size} 个输入参数", style = NestroTypeScale.groupLabel)
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(onClick = {
                                val result = runCatching {
                                    store.setEnabled(plugin.id, !plugin.enabled, application.agentToolCatalog)
                                }
                                result.onSuccess {
                                    application.refreshGeneratedPluginTools()
                                    reload()
                                                    status = if (it.enabled) "插件已启用，可在主聊天中由模型按需调用。" else "插件已停用，已从工具目录移除。"
                                }.onFailure { status = it.message ?: "插件状态更新失败" }
                            }) { Text(if (plugin.enabled) "停用" else "启用") }
                            OutlinedButton(onClick = {
                                if (store.remove(plugin.id)) {
                                    application.refreshGeneratedPluginTools()
                                    reload()
                                                    status = "插件已卸载。"
                                }
                            }) { Text("卸载") }
                            if (store.historyVersions(plugin.id).isNotEmpty()) {
                                OutlinedButton(onClick = {
                                    val result = runCatching { store.rollbackPrevious(plugin.id, application.agentToolCatalog) }
                                    result.onSuccess {
                                        application.refreshGeneratedPluginTools()
                                        reload()
                                                            status = "已回滚到 ${it.version}，插件默认停用。"
                                    }.onFailure { status = it.message ?: "插件回滚失败" }
                                }) { Text("回滚上一版本") }
                            }
                            OutlinedButton(onClick = {
                                pluginToExport = plugin
                                pluginExportLauncher.launch("plugin-${plugin.id}.json")
                            }) { Text("导出") }
                            OutlinedButton(onClick = {
                                updateTarget = plugin
                                draft = null
                                request = "升级现有插件 ID：${plugin.id}。当前版本：${plugin.version}。保持相同 ID，生成更高的 SemVer 版本；在不改变既有输入含义的前提下优化以下流程：${plugin.description}"
                                status = "正在准备插件升级草案，请检查生成结果后再替换。"
                            }) { Text("生成升级草案") }
                        }
                    }
                }
        }
    }
}
