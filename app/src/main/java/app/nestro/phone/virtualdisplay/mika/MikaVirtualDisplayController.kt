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
import android.os.IBinder
import android.view.Display
import android.view.KeyEvent
import app.nestro.phone.AdbPairingState
import app.nestro.phone.PhoneAgentExecutionEnvironmentProvider
import app.nestro.phone.PhoneAgentGrantStore
import app.nestro.phone.virtualdisplay.mika.adb.AdbServiceEndpoint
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
    @Volatile private var activeSessionBinder: IBinder? = null
    private val _sessionState = MutableStateFlow<Session?>(null)
    val sessionState: StateFlow<Session?> = _sessionState.asStateFlow()
    @Volatile private var activeEnvironment: MikaPhoneAgentExecutionEnvironment? = null

    init {
        MikaHelperHandoffProvider.registerShellDropListener {
            val stale = activeSession
            activeSessionBinder = null
            if (stale != null) {
                runCatching { stale.close() }
            }
            detachPhoneAgentEnvironment()
        }
        // 第16轮操作整链：环境脱落后执行器派活前先自动重连（已配对免输码），
        // 不再直接卡在「尚未连接」；重连走既有多策略退避，失败才暂停说人话。
        PhoneAgentExecutionEnvironmentProvider.recoverer = {
            val session = ensureExecutionChannelReady(activeSession)
            if (session == null) null
            else PhoneAgentExecutionEnvironmentProvider.active
                ?: run {
                    activatePhoneAgent()
                    PhoneAgentExecutionEnvironmentProvider.active
                }
        }
    }

    val helperConnected get() = adb.shell.value != null
    val virtualExecutionPreferred get() = app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
        .getBoolean("phone_virtual_execution_preferred", false)
    fun helperState() = adb.shell

    suspend fun pair(pairingPort: Int, pairingCode: String) = adb.pair(pairingPort, pairingCode)
    suspend fun findPairingPorts(timeoutMs: Long = 3_000L) = adb.findPairingPorts(timeoutMs)
    suspend fun findConnectionPorts(timeoutMs: Long = 3_000L) = adb.findConnectionPorts(timeoutMs)
    suspend fun findConnectionEndpoints(timeoutMs: Long = 3_000L, forceGlobalFallback: Boolean = false): List<AdbServiceEndpoint> =
        adb.findConnectionEndpoints(timeoutMs, forceGlobalFallback)
    fun watchPairingPorts(onPorts: (List<Int>) -> Unit, onError: (Int) -> Unit): AutoCloseable =
        adb.watchPairingPorts(onPorts, onError)
    /** 第 8 轮：对已发现的连接端口做一次真实建连探测，只问 ADB 通不通。 */
    suspend fun probeAdbConnect(port: Int): Boolean = adb.probeConnectPort(port)
    suspend fun connectHelper() = adb.launchHelper()
    suspend fun connectHelperResult(
        manualPort: Int? = null,
        forceRestartHelper: Boolean = false,
        forceGlobalDiscovery: Boolean = false,
        attemptNumber: Int = 1,
        previousFailure: ConnectFailure? = null,
        onProgress: ((ConnectStage, String) -> Unit)? = null,
        timeoutMs: Long = 28_000L,
    ): ConnectOutcome = adb.launchHelperResult(
        manualPort = manualPort,
        forceRestartHelper = forceRestartHelper,
        forceGlobalDiscovery = forceGlobalDiscovery,
        attemptNumber = attemptNumber,
        previousFailure = previousFailure,
        onProgress = onProgress,
        timeoutMs = timeoutMs,
    )

    sealed interface SessionCreateOutcome {
        data class Created(val session: Session) : SessionCreateOutcome
        data class Failed(val failure: ConnectFailure) : SessionCreateOutcome
    }

    sealed interface ControllerConnectResult {
        data class Connected(val session: Session) : ControllerConnectResult
        data class Failed(val failure: ConnectFailure) : ControllerConnectResult
    }

    /** 第 6 轮：经已配对的无线调试连接执行 shell 命令（屏幕读取等走这里）。 */
    suspend fun shellExec(command: String): String = adb.execShellCommand(command)

    suspend fun createSession(width: Int, height: Int, densityDpi: Int): Session =
        when (val outcome = createSessionResult(width, height, densityDpi)) {
            is SessionCreateOutcome.Created -> outcome.session
            is SessionCreateOutcome.Failed -> throw ConnectFailureException(outcome.failure)
        }

    suspend fun createSessionResult(width: Int, height: Int, densityDpi: Int): SessionCreateOutcome =
        withContext(Dispatchers.IO) {
            require(width > 0 && height > 0 && densityDpi > 0)
            val binder = adb.shell.value?.asBinder()
            val remote = adb.adapterOrNull()
            if (remote == null || binder == null || !binder.isBinderAlive) {
                return@withContext SessionCreateOutcome.Failed(
                    ConnectFailure(
                        stage = ConnectStage.CREATE_SESSION,
                        reason = ConnectFailureReason.SESSION_NO_HELPER,
                    )
                )
            }
            activeSession?.close()
            val viewport = phoneViewport(width, height, densityDpi)
            val display = try {
                MikaAgentDisplay(remote, viewport.width, viewport.height, viewport.dpi, displayManager)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                return@withContext SessionCreateOutcome.Failed(
                    ConnectFailure(
                        stage = ConnectStage.CREATE_SESSION,
                        reason = ConnectFailureReason.SESSION_DISPLAY_FAILED,
                        detail = t.message,
                        cause = t,
                    )
                )
            }
            val session = Session(remote, display)
            activeSession = session
            activeSessionBinder = binder
            _sessionState.value = session
            // 会话（重）建后立即重挂：此前已选虚拟执行时才挂；不碰主屏，绝不自动接管主屏。
            if (virtualExecutionPreferred) {
                activatePhoneAgent()
            }
            SessionCreateOutcome.Created(session)
        }

    fun currentSession(): Session? = activeSession

    /**
     * 已配对设备的重连与激活入口（内部多策略自动重试：重启 NSD 发现、切换本机 host 接口、
     * 按需重启助手进程、递增退避）。每步与整链都有阶段+原因结构化失败诊断，不丢已配对状态。
     */
    suspend fun connectAndActivate(
        width: Int = 540,
        height: Int = 960,
        densityDpi: Int = 420,
        connectTimeoutMs: Long = 28_000L,
        sessionTimeoutMs: Long = 10_000L,
        activateTimeoutMs: Long = 5_000L,
    ): Session = when (
        val result = connectAndActivateWithRetry(
            manualPort = null,
            width = width,
            height = height,
            densityDpi = densityDpi,
            connectTimeoutMs = connectTimeoutMs,
            sessionTimeoutMs = sessionTimeoutMs,
            activateTimeoutMs = activateTimeoutMs,
        )
    ) {
        is ControllerConnectResult.Connected -> result.session
        is ControllerConnectResult.Failed -> throw ConnectFailureException(result.failure)
    }

    suspend fun connectAndActivateWithRetry(
        manualPort: Int? = null,
        width: Int = 540,
        height: Int = 960,
        densityDpi: Int = 420,
        maxAttempts: Int = ConnectRetryPolicy.DEFAULT_MAX_ATTEMPTS,
        connectTimeoutMs: Long = 28_000L,
        sessionTimeoutMs: Long = 10_000L,
        activateTimeoutMs: Long = 5_000L,
    ): ControllerConnectResult = connectMutex.withLock {
        AdbPairingState.ensureLoaded(app)
        var currentStage = ConnectStage.DISCOVER_PORT
        var previousFailure: ConnectFailure? = null
        try {
            val retryResult = ConnectRetryPolicy.execute<Session>(
                maxAttempts = maxAttempts,
                onRetryWaiting = { nextAttempt, totalAttempts, lastFailure ->
                    AdbPairingState.markInProgress(
                        stageMessage = "第 $nextAttempt/$totalAttempts 次自动重试（上次卡在「${lastFailure.stage.label}」），正在切换策略与重连…",
                        attempt = nextAttempt,
                        maxAttempts = totalAttempts,
                    )
                },
            ) { plan ->
                val currentShell = adb.shell.value
                val currentBinder = currentShell?.asBinder()
                val currentAlive = currentBinder != null &&
                    runCatching { currentBinder.isBinderAlive && currentBinder.pingBinder() }.getOrDefault(false)
                val convergedSlowHelper = currentAlive &&
                    previousFailure?.stage == ConnectStage.LAUNCH_HELPER &&
                    runCatching { currentShell?.identity() }.isSuccess
                val shouldRestartExisting = plan.forceRestartHelper && !convergedSlowHelper
                if (shouldRestartExisting) {
                    activeSession?.close()
                    activeSessionBinder = null
                    detachPhoneAgentEnvironment()
                }
                val helperNeedsConnect = shouldRestartExisting || !currentAlive
                if (helperNeedsConnect) {
                    currentStage = ConnectStage.DISCOVER_PORT
                    AdbPairingState.markInProgress(
                        stageMessage = "正在连接无线调试助手（第 ${plan.attemptNumber}/${plan.totalAttempts} 次）…",
                        attempt = plan.attemptNumber,
                        maxAttempts = plan.totalAttempts,
                    )
                    val helperOutcome = connectHelperResult(
                        manualPort = manualPort,
                        forceRestartHelper = plan.forceRestartHelper,
                        forceGlobalDiscovery = plan.forceGlobalDiscovery,
                        attemptNumber = plan.attemptNumber,
                        previousFailure = previousFailure,
                        onProgress = { stage, text ->
                            currentStage = stage
                            AdbPairingState.markInProgress(
                                stageMessage = "第 ${plan.attemptNumber}/${plan.totalAttempts} 次：$text",
                                attempt = plan.attemptNumber,
                                maxAttempts = plan.totalAttempts,
                            )
                        },
                        timeoutMs = connectTimeoutMs,
                    )
                    if (helperOutcome is ConnectOutcome.Failure) {
                        currentStage = helperOutcome.failure.stage
                        previousFailure = helperOutcome.failure
                        return@execute null to helperOutcome.failure
                    }
                }

                currentStage = ConnectStage.CREATE_SESSION
                val attachedBinder = adb.shell.value?.asBinder()
                val reusableSession = activeSession?.takeIf {
                    attachedBinder != null &&
                        activeSessionBinder === attachedBinder &&
                        attachedBinder.isBinderAlive
                }
                val session = if (reusableSession != null) {
                    reusableSession
                } else {
                    activeSession?.close()
                    activeSessionBinder = null
                    AdbPairingState.markInProgress(
                        stageMessage = "第 ${plan.attemptNumber}/${plan.totalAttempts} 次：助手已连上，正在创建虚拟屏…",
                        attempt = plan.attemptNumber,
                        maxAttempts = plan.totalAttempts,
                    )
                    val sessionOutcome = withTimeoutOrNull(sessionTimeoutMs) {
                        createSessionResult(width, height, densityDpi)
                    }
                    when (sessionOutcome) {
                        null -> {
                            val f = ConnectFailure(
                                stage = ConnectStage.CREATE_SESSION,
                                reason = ConnectFailureReason.SESSION_TIMEOUT,
                            )
                            previousFailure = f
                            return@execute null to f
                        }
                        is SessionCreateOutcome.Failed -> {
                            previousFailure = sessionOutcome.failure
                            return@execute null to sessionOutcome.failure
                        }
                        is SessionCreateOutcome.Created -> sessionOutcome.session
                    }
                }

                currentStage = ConnectStage.ACTIVATE
                if (PhoneAgentExecutionEnvironmentProvider.active == null) {
                    AdbPairingState.markInProgress(
                        stageMessage = "第 ${plan.attemptNumber}/${plan.totalAttempts} 次：正在激活手机控制环境…",
                        attempt = plan.attemptNumber,
                        maxAttempts = plan.totalAttempts,
                    )
                    val activateOutcome = withTimeoutOrNull(activateTimeoutMs) {
                        activatePhoneAgentResult()
                    }
                    when (activateOutcome) {
                        null -> {
                            val f = ConnectFailure(
                                stage = ConnectStage.ACTIVATE,
                                reason = ConnectFailureReason.ACTIVATE_TIMEOUT,
                            )
                            previousFailure = f
                            return@execute null to f
                        }
                        is ConnectOutcome.Failure -> {
                            previousFailure = activateOutcome.failure
                            return@execute null to activateOutcome.failure
                        }
                        ConnectOutcome.Success -> Unit
                    }
                }

                val prefs = app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
                if (!PhoneAgentGrantStore.hasValidGrant(prefs)) PhoneAgentGrantStore.grantSession(prefs)
                AdbPairingState.markConnected(app)
                session to null
            }

            if (retryResult.value != null) {
                return@withLock ControllerConnectResult.Connected(retryResult.value)
            }
            val finalFailure = retryResult.failure ?: ConnectFailure(
                stage = currentStage,
                reason = ConnectFailureReason.UNEXPECTED,
            )
            if (AdbPairingState.isPaired(app)) {
                AdbPairingState.markConnectionFailed(
                    app,
                    finalFailure.stage.id,
                    finalFailure.toUserMessage(),
                    finalFailure.reason.name,
                )
            }
            ControllerConnectResult.Failed(finalFailure)
        } catch (cancelled: CancellationException) {
            if (AdbPairingState.isPaired(app)) {
                val failure = ConnectFailure(
                    stage = currentStage,
                    reason = ConnectFailureReason.TIMED_OUT,
                    cause = cancelled,
                )
                AdbPairingState.markConnectionFailed(
                    app,
                    failure.stage.id,
                    failure.toUserMessage(),
                    failure.reason.name,
                )
            }
            throw cancelled
        } catch (t: Throwable) {
            val failure = (t as? ConnectFailureException)?.failure ?: ConnectFailure(
                stage = currentStage,
                reason = ConnectFailureReason.UNEXPECTED,
                detail = t.message,
                cause = t,
            )
            if (AdbPairingState.isPaired(app)) {
                AdbPairingState.markConnectionFailed(
                    app,
                    failure.stage.id,
                    failure.toUserMessage(),
                    failure.reason.name,
                )
            }
            ControllerConnectResult.Failed(failure)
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
        val currentBinder = adb.shell.value?.asBinder()
        if (currentBinder == null || !currentBinder.isBinderAlive) return@withLock null
        val reusable = activeSession?.takeIf { activeSessionBinder === currentBinder }
        val session = if (reusable != null) {
            reusable
        } else {
            activeSession?.close()
            activeSessionBinder = null
            val outcome = withTimeoutOrNull(sessionTimeoutMs) {
                createSessionResult(width, height, densityDpi)
            }
            when (outcome) {
                is SessionCreateOutcome.Created -> outcome.session
                is SessionCreateOutcome.Failed -> {
                    if (AdbPairingState.isPaired(app)) {
                        AdbPairingState.markConnectionFailed(
                            app,
                            outcome.failure.stage.id,
                            outcome.failure.toUserMessage(),
                            outcome.failure.reason.name,
                        )
                    }
                    return@withLock null
                }
                null -> {
                    if (AdbPairingState.isPaired(app)) {
                        val failure = ConnectFailure(
                            stage = ConnectStage.CREATE_SESSION,
                            reason = ConnectFailureReason.SESSION_TIMEOUT,
                        )
                        AdbPairingState.markConnectionFailed(
                            app,
                            failure.stage.id,
                            failure.toUserMessage(),
                            failure.reason.name,
                        )
                    }
                    return@withLock null
                }
            }
        }
        if (PhoneAgentExecutionEnvironmentProvider.active == null) {
            val actOutcome = withTimeoutOrNull(activateTimeoutMs) { activatePhoneAgentResult() }
            if (actOutcome is ConnectOutcome.Failure && AdbPairingState.isPaired(app)) {
                AdbPairingState.markConnectionFailed(
                    app,
                    actOutcome.failure.stage.id,
                    actOutcome.failure.toUserMessage(),
                    actOutcome.failure.reason.name,
                )
            } else if (actOutcome == null && AdbPairingState.isPaired(app)) {
                val failure = ConnectFailure(
                    stage = ConnectStage.ACTIVATE,
                    reason = ConnectFailureReason.ACTIVATE_TIMEOUT,
                )
                AdbPairingState.markConnectionFailed(
                    app,
                    failure.stage.id,
                    failure.toUserMessage(),
                    failure.reason.name,
                )
            }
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
     * 无会话时返回带原因的 [ConnectOutcome.Failure]。
     */
    fun activatePhoneAgentResult(): ConnectOutcome {
        val session = activeSession ?: return ConnectOutcome.Failure(
            ConnectFailure(
                stage = ConnectStage.ACTIVATE,
                reason = ConnectFailureReason.ACTIVATE_NO_SESSION,
            )
        )
        val preferenceSaved = app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE).edit()
            .putBoolean("phone_virtual_execution_preferred", true).commit()
        if (!preferenceSaved) {
            return ConnectOutcome.Failure(
                ConnectFailure(
                    stage = ConnectStage.ACTIVATE,
                    reason = ConnectFailureReason.ACTIVATE_PREFS_FAILED,
                )
            )
        }
        val environment = MikaPhoneAgentExecutionEnvironment(app, session) { current ->
            ensureExecutionChannelReady(current as? Session)
        }
        activeEnvironment = environment
        PhoneAgentExecutionEnvironmentProvider.attach(environment)
        // 第 7 轮：环境挂上的那一刻配对已经完成——用户亲手走完了授权流程，
        // 系统自动发一次本次任务授权，不再让用户另点授权开关。
        PhoneAgentGrantStore.grantSession(
            app.getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
        )
        return ConnectOutcome.Success
    }

    fun activatePhoneAgent(): Boolean = activatePhoneAgentResult() is ConnectOutcome.Success


    fun detachPhoneAgentEnvironment() {
        activeEnvironment?.let(PhoneAgentExecutionEnvironmentProvider::detach)
        activeEnvironment = null
    }

    /**
     * 第16轮操作整链恢复：助手还活着且会话是当前会话就复用；否则自动重连
     * （已配对免输码、多策略退避，复用 connectAndActivateWithRetry）。
     * 等首帧超时（8 秒无画面）重建虚拟屏会话一次，不让「等待画面」无限挂着。
     * 返回可用会话；恢复不了返回 null，由调用方暂停并说人话。
     */
    suspend fun ensureExecutionChannelReady(current: Session?): Session? {
        val reusable = current?.takeIf { helperConnected && activeSession === it }
        val session = reusable ?: when (val result = connectAndActivateWithRetry()) {
            is ControllerConnectResult.Connected -> result.session
            is ControllerConnectResult.Failed -> return null
        }
        // 第18轮照 Mika 出帧路：Mika 没有首帧门挡在开 App 之前——任务第一次
        // 打开 App 时建屏，帧随目标 App 来。旧门等占位帧 8s×2、无帧整任务暂停，
        // 占位一旦没起来，目标 App 永远开不起来，小窗永远等画面。
        // 新路：占位短等 3s → 无帧重建一次再短等 → 仍无帧也放行开目标 App，
        // 真帧断言挪到 launchApp 之后（环境层限时等帧+读屏双判）。
        var rebuiltSession: Session? = null
        val gated = MikaFirstFrameGate.awaitOrRebuild(
            first = session,
            hasFrame = { candidate ->
                if (candidate.frames.value == null) candidate.launchPlaceholder()
                awaitFirstFrame(candidate, PLACEHOLDER_FRAME_TIMEOUT_MS)
            },
            rebuild = {
                runCatching { session.close() }
                ensureSessionAndActivate().also { rebuiltSession = it }
            },
        )
        // 两次都无帧也放行最新会话开目标 App；重建本身失败才返回 null 说人话。
        return gated ?: rebuiltSession
    }

    /** 等虚拟屏首帧到达（真画面而非等待占位）；超时返回 false，由调用方重建会话。 */
    private suspend fun awaitFirstFrame(session: Session, timeoutMs: Long = FIRST_FRAME_TIMEOUT_MS): Boolean {
        if (session.frames.value != null) return true
        val deadline = android.os.SystemClock.uptimeMillis() + timeoutMs
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            kotlinx.coroutines.delay(200L)
            if (session.frames.value != null) return true
        }
        return session.frames.value != null
    }

    inner class Session constructor(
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

        init {
            // 第17轮①：建会话后立刻在虚拟屏启动自家占位页出真帧。
            // 空屏无窗口时 SurfaceFlinger 无内容合成、ImageReader 永不回调，
            // 小窗就一直「等待虚拟屏画面…」；占位页也是真帧，打开微信后退后台。
            launchPlaceholder()
        }

        /**
         * 在虚拟屏（重新）启动占位页：显式组件 + launchDisplayId 专用通道，
         * 绕开 in-use 检查。启动失败返回 false，由首帧门超时重建/暂停兜底，
         * 不在这里无限重试。
         */
        fun launchPlaceholder(): Boolean = runCatching {
            // 屏上已有目标应用时绝不抢前台（resize 清帧后 ensure 会再调这里）；
            // 只在空屏或占位页自己在顶时（重）启动。
            val topTaskId = shell.topTaskId(displayId)
            if (topTaskId >= 0 && shell.packageOfTask(topTaskId) != app.packageName) {
                return@runCatching false
            }
            val code = shell.startComponent(
                displayId,
                app.packageName,
                VirtualDisplayPlaceholderActivity.CLASS_NAME,
            )
            // 第18轮：占位启动结果记日志，不再静默吞（旧版失败无声、小窗永远等画面）。
            android.util.Log.i(
                "NestroVirtualDisplay",
                "launchPlaceholder display=$displayId code=$code",
            )
            code == MikaLaunchCode.OK
        }.onFailure {
            android.util.Log.w("NestroVirtualDisplay", "launchPlaceholder failed", it)
        }.getOrDefault(false)

        override suspend fun launchAppCode(packageName: String): Int = withContext(Dispatchers.IO) {
            shell.startApp(displayId, packageName)
        }

        override suspend fun awaitFrame(timeoutMs: Long): Boolean =
            awaitFirstFrame(this, timeoutMs)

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

        /**
         * 第17轮②按屏读屏：优先助手侧按 displayId 读虚拟屏层级；
         * 助手读不到退 shell `uiautomator dump --display-id <id>`；
         * 两条都失败返回 null。绝不退回不带 display 的主屏 dump——
         * 旧版读主屏层级，探活恒成功、微信列表永远读不到、点击坐标全错位。
         */
        override suspend fun dumpHierarchyXml(): String? = withContext(Dispatchers.IO) {
            val fromHelper = runCatching { shell.dumpHierarchyOnDisplay(displayId) }.getOrNull()
            MikaDisplayHierarchy.extractHierarchy(fromHelper)
                ?.takeIf { MikaShellScreenReader.parseHierarchy(it).isNotEmpty() }
                ?: runCatching {
                    this@MikaVirtualDisplayController.shellExec(
                        MikaDisplayHierarchy.dumpCommand(displayId)
                    )
                }.getOrNull()
                    ?.let { MikaDisplayHierarchy.extractHierarchy(it) }
                    ?.takeIf { MikaShellScreenReader.parseHierarchy(it).isNotEmpty() }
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
                activeSessionBinder = null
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
        /** 第16轮：虚拟屏首帧等待上限；超时重建会话一次，小窗侧同步给出重连出路。 */
        const val FIRST_FRAME_TIMEOUT_MS = 8_000L

        /** 第18轮：占位页短等上限；等不到不堵任务，放行开目标 App 出帧。 */
        const val PLACEHOLDER_FRAME_TIMEOUT_MS = 3_000L
    }
}
