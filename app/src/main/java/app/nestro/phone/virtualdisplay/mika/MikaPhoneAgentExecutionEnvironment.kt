/*
 * Isolated-display adapter for the shared Phone Agent execution contract.
 * 第 6 轮重写：执行原语全部改走米卡助手通道（MikaScreenChannel），
 * 不再依赖 PhoneAgentService / AccessibilityService。
 * 读屏：shell `uiautomator dump` → MikaShellScreenReader 解析；
 * 点按/滑动/按键：helper 的 injectTap / injectStroke / injectKey；
 * 输字：纯 ASCII 走 injectAsciiText，中文等多字节走剪贴板粘贴（scrcpy 同款做法）。
 */
package app.nestro.phone.virtualdisplay.mika

import android.app.DownloadManager
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.view.KeyEvent
import app.nestro.media.MediaProjectStore
import app.nestro.phone.PhoneAgentAudit
import app.nestro.phone.PhoneAgentCoordinates
import app.nestro.phone.PhoneAgentExecutionEnvironment
import app.nestro.phone.PhoneAgentGrantStore
import app.nestro.phone.PhoneAgentRiskPolicy
import app.nestro.phone.PhoneAgentTargetPolicy
import app.nestro.phone.PhoneAgentUrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class MikaPhoneAgentExecutionEnvironment(
    context: Context,
    initialChannel: MikaScreenChannel,
    /**
     * 第16轮操作整链：通道掉线/无首帧时的自动恢复入口（控制器注入）。
     * 返回可用的新通道（可能就是原会话），恢复不了返回 null。
     * 测试可注入假恢复，验证掉线续跑不重放已完成动作。
     */
    private val reconnectChannel: (suspend (current: MikaScreenChannel) -> MikaScreenChannel?)? = null,
) : PhoneAgentExecutionEnvironment {
    @Volatile
    private var channel: MikaScreenChannel = initialChannel
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)

    private data class TextUndoRecord(val label: String, val previousValue: String, val appliedValue: String, val screenSnapshot: String)
    @Volatile private var lastTextUndo: TextUndoRecord? = null

    private fun handoffKey(taskId: String) = "mika_handoff_" + taskId.take(80)

    override fun hasValidGrant() = PhoneAgentGrantStore.hasValidGrant(prefs)
    override fun isTaskStopped(taskId: String) = PhoneAgentGrantStore.isTaskStopped(prefs, taskId)
    override fun requestTaskStop(taskId: String) {
        PhoneAgentGrantStore.requestTaskStop(prefs, taskId)
        audit("TASK_STOP", "用户请求停止任务 " + taskId.take(48))
    }

    fun clearTaskStop(taskId: String) = PhoneAgentGrantStore.clearTaskStop(prefs, taskId)

    /** 当前虚拟屏的界面快照（dump 解析后的文本 + 坐标标注）；dump 失败时说明原因，不返回主屏内容。 */
    override fun captureVisibleText(): String {
        val nodes = dumpNodes() ?: return app.nestro.phone.PhoneAgentRecoveryPolicy.SCREEN_UNREADABLE_PREFIX +
            "：画面暂时读不到，点继续重试。"
        val text = MikaShellScreenReader.formatSnapshot(nodes, channel.logicalWidth, channel.logicalHeight)
        audit("SCREEN_READ", "读取隔离虚拟屏的界面层级")
        return text
    }

    /**
     * 第16轮：先探活（读一次界面层级）；读不到就自动恢复一次（重连助手/重建虚拟屏，
     * 由控制器实现多策略退避），恢复后换上新通道并复探。仍读不到才返回人话原因，
     * 执行器据此暂停在当前步等用户点继续——已发送的动作不重放。
     */
    override suspend fun ensureChannelReady(): String? {
        if (runBlocking(Dispatchers.IO) { channel.dumpHierarchyXml() } != null) return null
        val recovered = reconnectChannel?.invoke(channel)
            ?: return "连接断了，自动重连没成功。点继续重试。"
        channel = recovered
        // 第18轮照 Mika：空屏 dump 读不到不等于通道坏——帧和层级都随目标 App 来。
        // 重连成功就放行开 App，真帧断言在 launchPackageResult 开 App 后做；
        // 旧版在这里暂停整任务，App 永远开不起来、小窗永远等画面。
        return null
    }

    private fun dumpNodes(): List<MikaShellScreenReader.Node>? {
        val xml = runBlocking(Dispatchers.IO) { channel.dumpHierarchyXml() } ?: return null
        return MikaShellScreenReader.parseHierarchy(xml)
    }

    private fun dumpSnapshotText(): String = captureVisibleText()

    override fun clickVisibleText(exactText: String): Boolean {
        val normalized = exactText.trim()
        require(normalized.isNotBlank() && normalized.length <= 80) { "目标文本无效" }
        require(!PhoneAgentRiskPolicy.requiresUserHandoffForClick(normalized)) { "该操作属于高风险操作，必须由用户本人完成确认" }
        require(!PhoneAgentRiskPolicy.containsSensitiveValue(normalized)) { "页面目标包含个人敏感信息，已阻止点击" }
        require(hasValidGrant()) { "没有有效的操作授权" }
        val nodes = dumpNodes() ?: return false
        val matches = MikaShellScreenReader.findByText(nodes, normalized)
        if (matches.size != 1) {
            audit("CLICK_BLOCKED", if (matches.isEmpty()) "未找到唯一可见目标" else "存在多个同名目标，已阻止点击")
            return false
        }
        val target = matches.single()
        if (!PhoneAgentTargetPolicy.canClick(matches.size, target.bounds != null, target.enabled)) {
            audit("CLICK_BLOCKED", "目标不可见或不可用")
            return false
        }
        val center = MikaShellScreenReader.centerPermille(target, channel.logicalWidth, channel.logicalHeight)
            ?: return false
        val success = runBlocking(Dispatchers.IO) { channel.tap(center.first, center.second) }
        PhoneAgentGrantStore.consumeSingleGrantIfNeeded(prefs)
        audit("CLICK", redact(normalized))
        return success
    }

    /** 按千分比坐标点按：用于快照里有坐标、无文字的图标控件，或多个同名目标中点指定的一个。 */
    override fun clickAt(xPermille: Int, yPermille: Int): Boolean {
        require(PhoneAgentCoordinates.isValid(xPermille, yPermille)) { "点击坐标无效" }
        require(hasValidGrant()) { "没有有效的操作授权" }
        val nodes = dumpNodes() ?: return false
        val x = PhoneAgentCoordinates.toPixels(xPermille, channel.logicalWidth)
        val y = PhoneAgentCoordinates.toPixels(yPermille, channel.logicalHeight)
        val target = MikaShellScreenReader.findNodeAtPoint(nodes, x, y) ?: run {
            audit("CLICK_AT_BLOCKED", "目标点无可见控件")
            return false
        }
        if (target.password) {
            audit("CLICK_AT_BLOCKED", "目标为密码字段")
            return false
        }
        // 点位节点的文字/描述仍走与 clickVisibleText 相同的风控：高风险与敏感目标拒绝点按。
        val label = target.displayText.trim()
        require(!PhoneAgentRiskPolicy.requiresUserHandoffForClick(label)) { "该操作属于高风险操作，必须由用户本人完成确认" }
        require(!PhoneAgentRiskPolicy.containsSensitiveValue(label)) { "页面目标包含个人敏感信息，已阻止点击" }
        val success = runBlocking(Dispatchers.IO) { channel.tap(xPermille, yPermille) }
        PhoneAgentGrantStore.consumeSingleGrantIfNeeded(prefs)
        audit("CLICK_AT", "坐标=[$xPermille,$yPermille]")
        return success
    }

    override fun setTextOnVisibleField(label: String, value: String): Boolean {
        val target = label.trim()
        require(target.isNotBlank() && target.length <= 80) { "输入框定位文本无效" }
        require(value.length <= 1000) { "输入内容过长" }
        require(!PhoneAgentRiskPolicy.containsSensitiveValue(value)) { "输入内容包含敏感信息，必须由用户本人处理" }
        require(
            !PhoneAgentRiskPolicy.isSensitiveField(target) &&
                !PhoneAgentRiskPolicy.containsSensitiveValue(target)
        ) { "密码、验证码及敏感字段必须由用户本人填写" }
        require(hasValidGrant()) { "没有有效的操作授权" }
        val nodes = dumpNodes() ?: return false
        val matches = MikaShellScreenReader.findEditableFields(nodes, target)
        if (matches.size != 1) {
            audit("SET_TEXT_BLOCKED", if (matches.isEmpty()) "未找到唯一可见输入框" else "存在多个同名输入框，已阻止填写")
            return false
        }
        val node = matches.single()
        if (!PhoneAgentTargetPolicy.canFillField(matches.size, node.bounds != null, node.enabled, node.password)) {
            audit("SET_TEXT_BLOCKED", "输入框不可见、不可用或属于密码字段")
            return false
        }
        val previousValue = node.text.orEmpty()
        if (PhoneAgentRiskPolicy.redactSensitiveText(previousValue) != previousValue) {
            audit("SET_TEXT_BLOCKED", "原输入框包含敏感信息，已阻止覆盖以避免保存敏感撤销数据")
            return false
        }
        val center = MikaShellScreenReader.centerPermille(node, channel.logicalWidth, channel.logicalHeight)
            ?: return false
        val typed = runBlocking(Dispatchers.IO) {
            if (!channel.tap(center.first, center.second)) return@runBlocking false
            // 先清掉原有内容（ACTION_SET_TEXT 是替换语义，点按输入是追加语义）。
            if (previousValue.isNotEmpty()) {
                channel.pressKey(KeyEvent.KEYCODE_MOVE_END)
                repeat(previousValue.length) { channel.pressKey(KeyEvent.KEYCODE_DEL) }
            }
            typeText(value)
        }
        if (!typed) return false
        // 重新 dump 核验：字段值确为目标值才算成功。
        val after = dumpNodes() ?: return false
        val filled = MikaShellScreenReader.findEditableFields(after, target).singleOrNull()
        val success = filled?.text == value
        if (success) {
            lastTextUndo = if (PhoneAgentRiskPolicy.redactSensitiveText(value) == value) {
                // 撤销快照与 captureVisibleText 用同一格式，否则 undoLastTextEdit 的快照比对恒不成立；
                // 快照取填字成功后的画面（与旧实现一致），撤销时先确认页面仍是填字后的样子。
                TextUndoRecord(target, previousValue, value, dumpSnapshotText())
            } else null
        }
        PhoneAgentGrantStore.consumeSingleGrantIfNeeded(prefs)
        audit("SET_TEXT", "字段=$target，字符数=" + value.length)
        return success
    }

    /**
     * 输字：纯 ASCII 走 helper 的 injectAsciiText；中文、换行等多字节内容走剪贴板粘贴
     * （`input text` 不支持中文；粘贴是 scrcpy 同款做法，剪贴板写在通道一侧）。
     */
    private suspend fun typeText(value: String): Boolean {
        if (value.all { it.code in 32..126 }) {
            val taskId = channel.topTaskId()
            val pkg = channel.topTaskPackage()
            if (taskId >= 0 && pkg != null) {
                return channel.typeAsciiText(taskId, pkg, value) == 1
            }
            return false
        }
        return channel.pasteText(value)
    }

    override fun canUndoLastTextEdit(): Boolean = lastTextUndo != null

    override fun undoLastTextEdit(): Boolean {
        val record = lastTextUndo ?: return false
        if (!hasValidGrant() || PhoneAgentRiskPolicy.isSensitiveField(record.label) ||
            PhoneAgentRiskPolicy.redactSensitiveText(record.previousValue) != record.previousValue ||
            PhoneAgentRiskPolicy.redactSensitiveText(record.appliedValue) != record.appliedValue
        ) return false
        val currentSnapshot = dumpSnapshotText()
        if (currentSnapshot != record.screenSnapshot) return false
        val nodes = dumpNodes() ?: return false
        val matches = MikaShellScreenReader.findEditableFields(nodes, record.label)
        if (matches.size != 1) return false
        val node = matches.single()
        if (!PhoneAgentTargetPolicy.canFillField(matches.size, node.bounds != null, node.enabled, node.password) ||
            node.text.orEmpty() != record.appliedValue
        ) return false
        val center = MikaShellScreenReader.centerPermille(node, channel.logicalWidth, channel.logicalHeight)
            ?: return false
        val restored = runBlocking(Dispatchers.IO) {
            if (!channel.tap(center.first, center.second)) return@runBlocking false
            channel.pressKey(KeyEvent.KEYCODE_MOVE_END)
            repeat(record.appliedValue.length) { channel.pressKey(KeyEvent.KEYCODE_DEL) }
            if (record.previousValue.isEmpty()) return@runBlocking true
            if (record.previousValue.all { it.code in 32..126 }) {
                val taskId = channel.topTaskId()
                val pkg = channel.topTaskPackage()
                taskId >= 0 && pkg != null && channel.typeAsciiText(taskId, pkg, record.previousValue) == 1
            } else {
                channel.pasteText(record.previousValue)
            }
        }
        if (!restored) return false
        val after = dumpNodes() ?: return false
        val field = MikaShellScreenReader.findEditableFields(after, record.label).singleOrNull()
        if (field?.text.orEmpty() != record.previousValue) return false
        lastTextUndo = null
        PhoneAgentGrantStore.consumeSingleGrantIfNeeded(prefs)
        audit("UNDO_SET_TEXT", "已撤销字段填写：${record.label.take(60)}")
        return true
    }

    override fun scroll(direction: String): Boolean {
        require(direction == "forward" || direction == "backward") { "滚动方向无效" }
        require(hasValidGrant()) { "没有有效的操作授权" }
        val nodes = dumpNodes() ?: return false
        if (MikaShellScreenReader.findScrollable(nodes) == null) return false
        val points = if (direction == "forward") {
            listOf(0.5f to 0.7f, 0.5f to 0.3f)
        } else {
            listOf(0.5f to 0.3f, 0.5f to 0.7f)
        }
        val success = runBlocking(Dispatchers.IO) { channel.swipe(points, 300L) }
        PhoneAgentGrantStore.consumeSingleGrantIfNeeded(prefs)
        audit("SCROLL", direction)
        return success
    }

    override fun openUrl(rawUrl: String): Boolean {
        if (!PhoneAgentUrlPolicy.isSafePublicWebUrl(rawUrl)) return false
        return runBlocking(Dispatchers.IO) { channel.openUrl(rawUrl) }
    }

    override fun launchPackage(packageName: String): Boolean =
        launchPackageResult(packageName).success

    /** 第17轮③：启动返回码透传人话（主屏占用/没找到/其余），不再压成 Boolean。 */
    override fun launchPackageResult(
        packageName: String,
    ): PhoneAgentExecutionEnvironment.LaunchResult {
        if (packageName.isBlank()) {
            return PhoneAgentExecutionEnvironment.LaunchResult(
                success = false,
                humanDetail = MikaLaunchCode.humanMessage(MikaLaunchCode.NOT_FOUND, ""),
            )
        }
        val code = runBlocking(Dispatchers.IO) { channel.launchAppCode(packageName) }
        if (code != MikaLaunchCode.OK) {
            return PhoneAgentExecutionEnvironment.LaunchResult(
                success = false,
                humanDetail = MikaLaunchCode.humanMessage(code, appLabel(packageName)),
            )
        }
        // 第18轮真帧断言段：开 App 后限时 5s 等真帧；无帧且层级也读不到，
        // 明确报哪一段断了（帧没产生/没回传），给重试出路，不无限等画面。
        // 无帧但层级可读则放行（预览降级不堵任务）。
        val framed = runBlocking(Dispatchers.IO) { channel.awaitFrame(FRAME_AFTER_LAUNCH_TIMEOUT_MS) }
        if (!framed && dumpNodes() == null) {
            return PhoneAgentExecutionEnvironment.LaunchResult(
                success = false,
                humanDetail = "${appLabel(packageName)}打开了，但画面没出来，点继续重试",
            )
        }
        return PhoneAgentExecutionEnvironment.LaunchResult(
            success = true,
            humanDetail = MikaLaunchCode.humanMessage(code, appLabel(packageName)),
        )
    }

    /** 应用显示名（微信等），取不到退包名；只用于失败人话文案。 */
    private fun appLabel(packageName: String): String = runCatching {
        val pm = appContext.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    override fun pressBack(): Boolean = runBlocking(Dispatchers.IO) { channel.pressBack() }

    override fun verifyVisibleText(expected: String): Boolean {
        val needle = expected.trim()
        if (needle.isBlank()) return false
        val nodes = dumpNodes() ?: return false
        val found = MikaShellScreenReader.findByText(nodes, needle).isNotEmpty()
        audit("VERIFY", "目标文本=" + redact(needle.take(60)) + "，结果=" + found)
        return found
    }

    override fun activePackageName(): String? = runBlocking(Dispatchers.IO) { channel.topTaskPackage() }

    override fun screenTextChanged(before: String): Boolean = captureVisibleText() != before

    /** Read-only snapshot for a non-focus-stealing virtual-screen layer. */
    fun captureReadOnlySnapshot(maxLines: Int = 120, maxChars: Int = 12000): String {
        return captureVisibleText().lines().take(maxLines).joinToString("\n").take(maxChars)
    }

    override fun latestFrameBytes(): ByteArray? = channel.latestFrameBytes()

    override fun downloadAsset(taskId: String, projectId: String, url: String, displayName: String, sourceUrl: String, licenseLabel: String): String? {
        require(hasValidGrant()) { "没有有效的操作授权" }
        require(url.startsWith("https://", ignoreCase = true) && PhoneAgentUrlPolicy.isSafePublicWebUrl(url) && !PhoneAgentRiskPolicy.containsSensitiveValue(url)) { "素材下载地址必须是安全的公开 HTTPS 直链" }
        require(sourceUrl.startsWith("https://", ignoreCase = true) && PhoneAgentUrlPolicy.isSafePublicWebUrl(sourceUrl) && !PhoneAgentRiskPolicy.containsSensitiveValue(sourceUrl)) { "素材来源页面必须是安全的公开 HTTPS 地址" }
        require(licenseLabel.isNotBlank() && licenseLabel.length <= 120) { "素材授权说明缺失或过长" }
        require(projectId.matches(Regex("^[A-Za-z0-9_-]{1,80}$"))) { "当前项目标识无效" }
        require(displayName.length in 1..160 && displayName.matches(Regex("[A-Za-z0-9_ .()\\-\\u4e00-\\u9fff]+\\.(jpg|jpeg|png|webp|heic|mp4|mov|mkv|webm|mp3|m4a|wav|aac|ogg|flac)", RegexOption.IGNORE_CASE))) { "仅支持图片、视频和音频素材文件" }
        val extension = displayName.substringAfterLast('.').lowercase()
        val mime = when (extension) {
            "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "webp" -> "image/webp"; "heic" -> "image/heic"
            "mp4" -> "video/mp4"; "mov" -> "video/quicktime"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "wav" -> "audio/wav"; "aac" -> "audio/aac"; "ogg" -> "audio/ogg"; else -> "audio/flac"
        }
        val manager = appContext.getSystemService(DownloadManager::class.java) ?: error("系统下载服务不可用")
        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle(displayName.take(100))
            setDescription("Nestro 正在下载并导入项目素材")
            setMimeType(mime)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setAllowedOverRoaming(false)
            setDestinationInExternalFilesDir(appContext, Environment.DIRECTORY_DOWNLOADS, "nestro-$taskId-${System.currentTimeMillis()}.$extension")
        }
        val downloadId = manager.enqueue(request)
        try {
            val deadline = SystemClock.elapsedRealtime() + 120_000L
            while (SystemClock.elapsedRealtime() < deadline) {
                if (isTaskStopped(taskId) || !hasValidGrant()) {
                    manager.remove(downloadId)
                    return null
                }
                manager.query(DownloadManager.Query().setFilterById(downloadId)).use { cursor ->
                    if (cursor != null && cursor.moveToFirst()) {
                        val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        require(downloaded <= 512L * 1024 * 1024 && (total <= 0L || total <= 512L * 1024 * 1024)) { "素材超过 512 MB 下载上限" }
                        if (status == DownloadManager.STATUS_FAILED) {
                            val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            error("素材下载失败，系统错误码：$reason")
                        }
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            val uri = manager.getUriForDownloadedFile(downloadId) ?: error("下载完成但无法读取文件")
                            val asset = MediaProjectStore.importAsset(appContext, projectId, uri, displayName)
                            audit("ASSET_IMPORTED", "项目素材已导入：${asset.kind}，${asset.byteSize} 字节")
                            return "素材已下载并导入当前项目素材库：${asset.displayName}；素材 ID：${asset.id}；类型：${asset.kind}；大小：${asset.byteSize} 字节；来源页面：${sourceUrl.take(500)}；授权标记：${licenseLabel.take(120)}。"
                        }
                    }
                }
                Thread.sleep(500L)
            }
            error("素材下载超时，已停止等待")
        } finally {
            manager.remove(downloadId)
        }
    }

    override fun handoffToUser(taskId: String, reason: String): Boolean = runBlocking(Dispatchers.IO) {
        val taskIdOnDisplay = channel.topTaskId()
        if (taskIdOnDisplay < 0) return@runBlocking false
        // Persist the task mapping before moving it, so process death cannot orphan a foreground handoff.
        val saved = prefs.edit().putInt(handoffKey(taskId), taskIdOnDisplay).commit()
        if (!saved) return@runBlocking false
        val moved = channel.moveTopTaskToMain()
        if (!moved) prefs.edit().remove(handoffKey(taskId)).commit()
        moved
    }

    override fun resumeAfterUserHandoff(taskId: String): Boolean = runBlocking(Dispatchers.IO) {
        val taskIdOnDisplay = prefs.getInt(handoffKey(taskId), -1)
        if (taskIdOnDisplay < 0) return@runBlocking true
        val moved = channel.moveTaskBack(taskIdOnDisplay)
        if (moved) prefs.edit().remove(handoffKey(taskId)).commit()
        moved
    }

    private companion object {
        /** 第18轮：开目标 App 后等真帧上限，超时走层级双判。 */
        const val FRAME_AFTER_LAUNCH_TIMEOUT_MS = 5_000L
    }

    private fun redact(value: String): String = PhoneAgentRiskPolicy.redactSensitiveText(value)

    private fun audit(action: String, detail: String) = PhoneAgentAudit.record(prefs, action, detail)
}
