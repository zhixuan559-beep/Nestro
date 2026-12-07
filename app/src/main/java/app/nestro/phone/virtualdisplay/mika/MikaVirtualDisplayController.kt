/*
 * Nestro lifecycle/controller for the Mika-derived isolated phone display.
 * Preview scaling is deliberately independent from virtual-display resolution.
 */
package app.nestro.phone.virtualdisplay.mika

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.net.Uri
import android.view.Display
import android.view.KeyEvent
import app.nestro.phone.AdbPairingNotification
import app.nestro.phone.AdbPairingState
import app.nestro.phone.PhoneAgentExecutionEnvironmentProvider
import app.nestro.phone.PhoneAgentGrantStore
import app.nestro.phone.StepTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.Closeable

class MikaVirtualDisplayController(context: Context) {
    private val app = context.applicationContext
    private val adb = MikaAdbManager(app)
    private val displayManager = app.getSystemService(DisplayManager::class.java)
    private val connectMutex = Mutex()
    @Volatile private var activeSession: Session? = null
    private val _sessionState = MutableStateFlow<Session?>(null)
    val sessionState: StateFlow<Session?> = _sessionState.asStateFlow()
    @Volatile private var activeEnvironment: MikaPhoneAgentExecutionEnvironment? = null

    val helperConnected get() = adb.shell.value != null
    val virtualExecutionPreferred get() = app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
        .getBoolean("phone_virtual_execution_preferred", false)
    fun helperState() = adb.shell

    suspend fun pair(pairingPort: Int, pairingCode: String) = adb.pair(pairingPort, pairingCode)
    suspend fun findPairingPorts(timeoutMs: Long = 3_000L) = adb.findPairingPorts(timeoutMs)
    suspend fun findConnectionPorts(timeoutMs: Long = 3_000L) = adb.findConnectionPorts(timeoutMs)
    fun watchPairingPorts(onPorts: (List<Int>) -> Unit, onError: (Int) -> Unit): AutoCloseable =
        adb.watchPairingPorts(onPorts, onError)
    /** 第 8 轮：对已发现的连接端口做一次真实建连探测，只问 ADB 通不通。 */
    suspend fun probeAdbConnect(port: Int): Boolean = adb.probeConnectPort(port)
    suspend fun connectHelper() = adb.launchHelper()

    /** 第 6 轮：经已配对的无线调试连接执行 shell 命令（屏幕读取等走这里）。 */
    suspend fun shellExec(command: String): String = adb.execShellCommand(command)

    suspend fun createSession(width: Int, height: Int, densityDpi: Int): Session = withContext(Dispatchers.IO) {
        require(width > 0 && height > 0 && densityDpi > 0)
        val remote = adb.adapterOrNull() ?: throw IllegalStateException("无线调试助手尚未连接")
        activeSession?.close()
        val viewport = phoneViewport(width, height, densityDpi)
        val display = MikaAgentDisplay(remote, viewport.width, viewport.height, viewport.dpi, displayManager)
        val session = Session(remote, display)
        activeSession = session
        _sessionState.value = session
        // 会话（重）建后立即重挂：此前已选虚拟执行时才挂；不碰主屏，绝不自动接管主屏。
        if (virtualExecutionPreferred) {
            activatePhoneAgent()
        }
        session
    }

    fun currentSession(): Session? = activeSession

    /**
     * 已配对设备的重连与激活入口（只用已保存密钥重新发现连接端口并重连，不重输配对码）。
     * 每一步都有明确超时，失败时保留「已配对」状态并写入可读失败原因。
     */
    suspend fun connectAndActivate(
        width: Int = 540,
        height: Int = 960,
        densityDpi: Int = 420,
        connectTimeoutMs: Long = 18_000L,
        sessionTimeoutMs: Long = 10_000L,
        activateTimeoutMs: Long = 5_000L,
    ): Session = connectMutex.withLock {
        AdbPairingState.ensureLoaded(app)
        AdbPairingState.markInProgress("正在连接无线调试助手…")
        var stage = AdbPairingNotification.STAGE_CONNECT_HELPER
        try {
            if (!helperConnected) {
                val connected = withTimeoutOrNull(connectTimeoutMs) {
                    connectHelper()
                } ?: throw StepTimeoutException(AdbPairingNotification.STAGE_CONNECT_HELPER)
                if (!connected) throw IllegalStateException("未能连接到无线调试助手")
            }
            stage = AdbPairingNotification.STAGE_CREATE_SESSION
            AdbPairingState.markInProgress("助手已连上，正在创建虚拟屏…")
            val session = activeSession ?: withTimeoutOrNull(sessionTimeoutMs) {
                createSession(width, height, densityDpi)
            } ?: throw StepTimeoutException(AdbPairingNotification.STAGE_CREATE_SESSION)
            stage = AdbPairingNotification.STAGE_ACTIVATE
            if (PhoneAgentExecutionEnvironmentProvider.active == null) {
                AdbPairingState.markInProgress("正在激活手机控制环境…")
                val activated = withTimeoutOrNull(activateTimeoutMs) {
                    activatePhoneAgent()
                } ?: throw StepTimeoutException(AdbPairingNotification.STAGE_ACTIVATE)
                if (!activated) throw IllegalStateException("激活虚拟屏执行环境失败")
            }
            val prefs = app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
            if (!PhoneAgentGrantStore.hasValidGrant(prefs)) PhoneAgentGrantStore.grantSession(prefs)
            AdbPairingState.markConnected(app)
            session
        } catch (cancelled: CancellationException) {
            if (AdbPairingState.isPaired(app)) {
                AdbPairingState.markConnectionFailed(
                    app,
                    stage,
                    AdbPairingNotification.humanizeConnectionFailure(stage, cancelled),
                )
            }
            throw cancelled
        } catch (t: Throwable) {
            if (AdbPairingState.isPaired(app)) {
                AdbPairingState.markConnectionFailed(
                    app,
                    stage,
                    AdbPairingNotification.humanizeConnectionFailure(stage, t),
                )
            }
            throw t
        }
    }

    /** 助手已连上但虚拟屏尚未创建时，在互斥锁下补建会话并激活（避免与后台配对服务并发建屏）。 */
    suspend fun ensureSessionAndActivate(
        width: Int = 540,
        height: Int = 960,
        densityDpi: Int = 420,
        sessionTimeoutMs: Long = 10_000L,
        activateTimeoutMs: Long = 5_000L,
    ): Session? = connectMutex.withLock {
        if (!helperConnected) return@withLock null
        val session = activeSession ?: withTimeoutOrNull(sessionTimeoutMs) {
            createSession(width, height, densityDpi)
        } ?: return@withLock null
        if (PhoneAgentExecutionEnvironmentProvider.active == null) {
            withTimeoutOrNull(activateTimeoutMs) { activatePhoneAgent() }
        }
        val prefs = app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
        if (!PhoneAgentGrantStore.hasValidGrant(prefs)) PhoneAgentGrantStore.grantSession(prefs)
        if (PhoneAgentExecutionEnvironmentProvider.active != null) {
            AdbPairingState.markConnected(app)
        }
        session
    }

    /**
     * 第 6 轮：执行环境只从当前虚拟会话挂载，不再依赖无障碍桥接服务。
     * 无会话时返回 false；会话就绪后由 createSession 在偏好已选时重挂。
     */
    fun activatePhoneAgent(): Boolean {
        val session = activeSession ?: return false
        val preferenceSaved = app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE).edit()
            .putBoolean("phone_virtual_execution_preferred", true).commit()
        if (!preferenceSaved) return false
        val environment = MikaPhoneAgentExecutionEnvironment(app, session)
        activeEnvironment = environment
        PhoneAgentExecutionEnvironmentProvider.attach(environment)
        // 第 7 轮：环境挂上的那一刻配对已经完成——用户亲手走完了授权流程，
        // 系统自动发一次本次任务授权，不再让用户另点授权开关。
        PhoneAgentGrantStore.grantSession(
            app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
        )
        return true
    }


    fun detachPhoneAgentEnvironment() {
        activeEnvironment?.let(PhoneAgentExecutionEnvironmentProvider::detach)
        activeEnvironment = null
    }

    inner class Session internal constructor(
        private val shell: MikaVirtualDisplayShell,
        val display: MikaAgentDisplay,
    ) : Closeable, MikaScreenChannel {
        val displayId get() = display.displayId
        override val logicalWidth get() = display.width
        override val logicalHeight get() = display.height
        val frames get() = display.frames
        val pipInput: MikaPipInput = object : MikaPipInput {
            override suspend fun tap(fx: Float, fy: Float) { this@Session.tap(fx, fy) }
            override suspend fun swipe(points: List<Pair<Float, Float>>, durationMs: Long) {
                this@Session.swipe(points, durationMs)
            }
            override suspend fun back() { this@Session.back() }
        }

        override suspend fun launchApp(packageName: String): Boolean = withContext(Dispatchers.IO) {
            shell.startApp(displayId, packageName) == 0
        }

        override suspend fun openUrl(rawUrl: String): Boolean = withContext(Dispatchers.IO) {
            val uri = Uri.parse(rawUrl)
            require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank())
            shell.startView(displayId, android.content.Intent.ACTION_VIEW, uri.toString(), null) == 0
        }

        suspend fun tap(fx: Float, fy: Float): Boolean = withContext(Dispatchers.IO) {
            if (fx !in 0f..1f || fy !in 0f..1f) return@withContext false
            shell.injectTap(displayId, (fx * logicalWidth).toInt().coerceIn(0, logicalWidth - 1),
                (fy * logicalHeight).toInt().coerceIn(0, logicalHeight - 1))
        }

        override suspend fun swipe(points: List<Pair<Float, Float>>, durationMs: Long): Boolean = withContext(Dispatchers.IO) {
            if (points.size < 2 || points.size > 1024 || durationMs !in 1L..10_000L) return@withContext false
            if (points.any { it.first !in 0f..1f || it.second !in 0f..1f }) return@withContext false
            val xs = IntArray(points.size) { (points[it].first * logicalWidth).toInt().coerceIn(0, logicalWidth - 1) }
            val ys = IntArray(points.size) { (points[it].second * logicalHeight).toInt().coerceIn(0, logicalHeight - 1) }
            val times = LongArray(points.size) { durationMs * it / (points.size - 1) }
            shell.injectStroke(displayId, xs, ys, times)
        }

        suspend fun back(): Boolean = withContext(Dispatchers.IO) {
            shell.injectKey(displayId, android.view.KeyEvent.KEYCODE_BACK)
        }

        /** 第 6 轮：屏幕读取——`uiautomator dump` 的原始输出（含前导提示行），失败时为 null。 */
        override suspend fun dumpHierarchyXml(): String? = withContext(Dispatchers.IO) {
            runCatching { this@MikaVirtualDisplayController.shellExec(DUMP_HIERARCHY_COMMAND) }.getOrNull()
                ?.let { raw ->
                    val start = raw.indexOf("<hierarchy")
                    if (start < 0) null else raw.substring(start)
                }
        }

        /** 按千分比坐标点按（模型快照标注的坐标口径）。 */
        override suspend fun tap(xPermille: Int, yPermille: Int): Boolean {
            if (xPermille !in 0..1000 || yPermille !in 0..1000) return false
            return tap(xPermille / 1000f, yPermille / 1000f)
        }

        override suspend fun pressKey(keyCode: Int): Boolean = withContext(Dispatchers.IO) {
            shell.injectKey(displayId, keyCode)
        }

        override suspend fun pressBack(): Boolean = back()

        override suspend fun typeAsciiText(taskId: Int, packageName: String, text: String): Int =
            withContext(Dispatchers.IO) {
                shell.injectAsciiText(displayId, taskId, packageName, text)
            }

        /** 中文/换行等多字节文本走剪贴板粘贴：写系统剪贴板后向虚拟屏注入 KEYCODE_PASTE，由前台应用自行读取。 */
        override suspend fun pasteText(text: String): Boolean = withContext(Dispatchers.IO) {
            val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@withContext false
            clipboard.setPrimaryClip(ClipData.newPlainText("Nestro", text))
            shell.injectKey(displayId, KeyEvent.KEYCODE_PASTE)
        }

        override suspend fun execShell(command: String): String =
            this@MikaVirtualDisplayController.shellExec(command)

        /** 最新一帧画面的 PNG 字节（截屏回传）；无帧时为 null。 */
        override fun latestFrameBytes(): ByteArray? {
            val bitmap = display.frames.value ?: return null
            if (bitmap.isRecycled) return null
            val out = ByteArrayOutputStream()
            return if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
        }

        override suspend fun topTaskId(): Int = withContext(Dispatchers.IO) { shell.topTaskId(displayId) }

        override suspend fun topTaskPackage(): String? = withContext(Dispatchers.IO) {
            val taskId = shell.topTaskId(displayId)
            if (taskId < 0) null else shell.packageOfTask(taskId)
        }

        suspend fun moveTaskToMain(taskId: Int): Boolean = withContext(Dispatchers.IO) {
            taskId >= 0 && shell.moveTask(taskId, Display.DEFAULT_DISPLAY)
        }

        override suspend fun moveTopTaskToMain(): Boolean = withContext(Dispatchers.IO) {
            val taskId = shell.topTaskId(displayId)
            taskId >= 0 && shell.moveTask(taskId, Display.DEFAULT_DISPLAY)
        }

        override suspend fun moveTaskBack(taskId: Int): Boolean = withContext(Dispatchers.IO) {
            shell.moveTask(taskId, displayId)
        }

        suspend fun watchMainScreen(windowMs: Int): Int = withContext(Dispatchers.IO) {
            shell.watchMainScreen(windowMs.coerceIn(0, 30_000))
        }

        suspend fun mainScreenArrivals(sinceUptimeMs: Long): android.os.Bundle = withContext(Dispatchers.IO) {
            shell.mainArrivals(sinceUptimeMs)
        }

        suspend fun resizeVirtualDisplay(width: Int, height: Int, densityDpi: Int): Boolean {
            val viewport = phoneViewport(width, height, densityDpi)
            return display.resize(viewport.width, viewport.height, viewport.dpi)
        }

        override fun close() {
            // A stale Session may be closed after a replacement session has become active.
            // It must release only its own display, never detach the replacement session's
            // Phone Agent environment.
            val isCurrentSession = activeSession === this
            if (isCurrentSession) {
                activeSession = null
                _sessionState.value = null
                activeEnvironment?.let(PhoneAgentExecutionEnvironmentProvider::detach)
                activeEnvironment = null
            }
            // 关闭后不自动挂载任何执行环境；任务暂停，直至虚拟屏恢复。
            // MikaAgentDisplay.release() already releases the remote display; calling
            // finishDisplay here first would send a duplicate Binder release.
            display.release()
        }
    }

    companion object {
        /** 界面层级读取：dump 到临时文件再读回（`uiautomator dump` 不直接写 stdout）。 */
        private const val DUMP_HIERARCHY_COMMAND =
            "uiautomator dump /data/local/tmp/nestro_dump.xml && cat /data/local/tmp/nestro_dump.xml"
    }
}
