/*
 * Nestro wireless-debugging transport for the Mika-compatible shell helper.
 * ADB pairing, TLS transport and NSD discovery are adapted from Mika (Apache-2.0).
 */
package app.nestro.phone.virtualdisplay.mika

import android.content.Context
import android.os.Build
import android.util.Log
import app.nestro.phone.virtualdisplay.mika.adb.AdbConnection
import app.nestro.phone.virtualdisplay.mika.adb.AdbConnectionException
import app.nestro.phone.virtualdisplay.mika.adb.AdbKeyUnreadableException
import app.nestro.phone.virtualdisplay.mika.adb.AdbPairing
import app.nestro.phone.virtualdisplay.mika.adb.AdbPeerInfo
import app.nestro.phone.virtualdisplay.mika.adb.AdbServiceEndpoint
import app.nestro.phone.virtualdisplay.mika.adb.AdbServiceTypes
import app.nestro.phone.virtualdisplay.mika.adb.AndroidAdb
import app.nestro.phone.virtualdisplay.mika.adb.NsdAdbServiceFinder
import app.nestro.phone.virtualdisplay.mika.adb.NsdDiscoveryException
import com.wangzan101.mika.shell.IMikaShell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MikaAdbManager(context: Context) {
    private val app = context.applicationContext
    private val finder = NsdAdbServiceFinder(app)

    val shell = MikaHelperHandoffProvider.shell

    suspend fun findPairingPorts(timeoutMs: Long = 3_000L): List<Int> =
        finder.findPorts(AdbServiceTypes.PAIRING, timeoutMs)

    suspend fun findConnectionPorts(timeoutMs: Long = 3_000L): List<Int> =
        finder.findPorts(AdbServiceTypes.CONNECT, timeoutMs)

    suspend fun findConnectionEndpoints(
        timeoutMs: Long = 3_000L,
        forceGlobalFallback: Boolean = false,
    ): List<AdbServiceEndpoint> = finder.findEndpoints(AdbServiceTypes.CONNECT, timeoutMs, forceGlobalFallback)

    /** 第十一轮配对修复：配对等待长驻单次发现，不再每约 4 秒重启撞 FAILURE_MAX_LIMIT。 */
    fun watchPairingPorts(
        onPorts: (List<Int>) -> Unit,
        onError: (Int) -> Unit
    ): AutoCloseable = finder.watchPorts(AdbServiceTypes.PAIRING, onPorts, onError)

    /**
     * 第 8 轮：对已发现的连接端口做一次真实建连探测（TLS + ADB 握手），只问通不通。
     * 未配对的设备握手会失败，探测返回 false——正好说明 ADB 还没连通，不当作已满足。
     */
    suspend fun probeConnectPort(port: Int): Boolean = withContext(Dispatchers.IO) {
        require(port in 1..65535)
        val identity = runCatching { AndroidAdb.identity(app) }.getOrNull() ?: return@withContext false
        val tls = AndroidAdb.tls(identity)
        val hosts = ConnectHostSelector.buildConnectHostCandidates(emptyList())
        hosts.any { host ->
            runCatching {
                AdbConnection.open(host, port, tls, timeoutMs = PROBE_SOCKET_TIMEOUT_MS).use { true }
            }.getOrDefault(false)
        }
    }

    suspend fun pair(pairingPort: Int, pairingCode: String, timeoutMs: Long = PAIR_TIMEOUT_MS): AdbPeerInfo =
        withTimeout(timeoutMs) {
            withContext(Dispatchers.IO) {
                check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "Wireless ADB TLS pairing requires Android 10 or later" }
                require(pairingPort in 1..65535)
                require(pairingCode.matches(Regex("[0-9]{6}")))
                val activeSocket = AtomicReference<Closeable?>(null)
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation {
                        runCatching { activeSocket.getAndSet(null)?.close() }
                    }
                    try {
                        val identity = AndroidAdb.pairingIdentity(app)
                        val info = AdbPairing(AndroidAdb.tls(identity)).pair(
                            host = "127.0.0.1",
                            port = pairingPort,
                            code = pairingCode,
                            timeoutMs = timeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                            onSocketOpened = { socket -> activeSocket.set(socket) }
                        )
                        if (continuation.isActive) continuation.resume(info)
                    } catch (t: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(t)
                    } finally {
                        activeSocket.set(null)
                    }
                }
            }
        }

    /** Launch the shell-UID helper through the already paired local adbd service (legacy boolean wrapper). */
    suspend fun launchHelper(timeoutMs: Long = CONNECT_TIMEOUT_MS): Boolean =
        when (val outcome = launchHelperResult(timeoutMs = timeoutMs)) {
            ConnectOutcome.Success -> true
            is ConnectOutcome.Failure -> throw ConnectFailureException(outcome.failure)
        }

    /**
     * 完整诊断版拉起无线调试助手：
     * - 支持手动连接端口、强制清理并重启残留助手；
     * - NSD 先绑定物理 Wi-Fi（绕 VPN），无结果或出错自动回退全局发现；
     * - 多 host 候选逐个试（127.0.0.1 → NSD 解析本机地址 → ::1 → 本机 IPv4 接口）；
     * - 失败返回带阶段与原因的 [ConnectOutcome.Failure]，不吞原因。
     */
    suspend fun launchHelperResult(
        manualPort: Int? = null,
        forceRestartHelper: Boolean = false,
        forceGlobalDiscovery: Boolean = false,
        attemptNumber: Int = 1,
        previousFailure: ConnectFailure? = null,
        onProgress: ((ConnectStage, String) -> Unit)? = null,
        timeoutMs: Long = CONNECT_TIMEOUT_MS,
    ): ConnectOutcome = withContext(Dispatchers.IO) {
        var currentStage = ConnectStage.DISCOVER_PORT
        var deepestFailure: ConnectFailure? = null
        val outerDeadlineMs = System.currentTimeMillis() + timeoutMs
        val outcome = withTimeoutOrNull(timeoutMs) {
            val existing = shell.value
            if (existing != null) {
                val existingAlive = runCatching {
                    existing.asBinder().isBinderAlive && existing.asBinder().pingBinder()
                }.getOrDefault(false)
                val keepConvergedHelper = existingAlive &&
                    previousFailure?.stage == ConnectStage.LAUNCH_HELPER &&
                    runCatching { existing.identity() }.isSuccess
                if ((!forceRestartHelper && existingAlive) || keepConvergedHelper) {
                    return@withTimeoutOrNull ConnectOutcome.Success
                }
                if (forceRestartHelper) {
                    runCatching { existing.releaseAll() }
                }
                MikaHelperHandoffProvider.forceClearStaleBinder(existing)
                if (shell.value != null) {
                    return@withTimeoutOrNull ConnectOutcome.Failure(
                        ConnectFailure(
                            stage = ConnectStage.LAUNCH_HELPER,
                            reason = ConnectFailureReason.HELPER_BINDER_STUCK,
                        )
                    )
                }
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                return@withTimeoutOrNull ConnectOutcome.Failure(
                    ConnectFailure(
                        stage = ConnectStage.LAUNCH_HELPER,
                        reason = ConnectFailureReason.HELPER_EXEC_FAILED,
                        detail = "Isolated shell helper requires Android 12 or later",
                    )
                )
            }
            val identity = try {
                AndroidAdb.identity(app)
            } catch (e: AdbKeyUnreadableException) {
                return@withTimeoutOrNull ConnectOutcome.Failure(
                    ConnectFailure(
                        stage = ConnectStage.TLS_HANDSHAKE,
                        reason = ConnectFailureReason.KEY_UNREADABLE,
                        detail = e.message,
                        cause = e,
                    )
                )
            }

            currentStage = ConnectStage.DISCOVER_PORT
            onProgress?.invoke(
                ConnectStage.DISCOVER_PORT,
                if (manualPort != null) "正在准备使用手动端口 $manualPort 连接…" else "正在查找无线调试连接端口…",
            )
            val discoveryResult = resolveConnectCandidates(
                manualPort = manualPort,
                forceGlobalDiscovery = forceGlobalDiscovery,
            )
            val candidates = discoveryResult.endpoints
            if (candidates.isEmpty()) {
                return@withTimeoutOrNull ConnectOutcome.Failure(
                    ConnectFailure(
                        stage = ConnectStage.DISCOVER_PORT,
                        reason = if (discoveryResult.nsdError != null) {
                            ConnectFailureReason.NSD_DISCOVERY_ERROR
                        } else {
                            ConnectFailureReason.PORT_NOT_FOUND
                        },
                        detail = discoveryResult.nsdError?.message,
                        cause = discoveryResult.nsdError,
                    )
                )
            }

            val tls = AndroidAdb.tls(identity)
            val localAddresses = ConnectHostSelector.localInterfaceAddresses()
            val diagPaths = MikaHelperCommandFactory.helperDiagnosticPaths(app.packageName)
            val activeSocket = AtomicReference<Closeable?>(null)
            val activeConnection = AtomicReference<AdbConnection?>(null)
            val cancelHook = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { activeConnection.getAndSet(null)?.close() }
                    runCatching { activeSocket.getAndSet(null)?.close() }
                }
            }
            try {
                for (endpoint in candidates) {
                    ensureActive()
                    val hosts = ConnectHostSelector.buildConnectHostCandidates(
                        resolvedHosts = endpoint.hosts,
                        localAddresses = localAddresses,
                    )
                    var reachedAdbdOnPort = false
                    for (host in hosts) {
                        ensureActive()
                        if (reachedAdbdOnPort) break
                        val before = shell.value
                        try {
                            currentStage = ConnectStage.TCP_CONNECT
                            onProgress?.invoke(
                                ConnectStage.TCP_CONNECT,
                                "正在尝试连接端口 ${endpoint.port}（$host）…",
                            )
                            val connection = AdbConnection.open(
                                host = host,
                                port = endpoint.port,
                                tls = tls,
                                timeoutMs = CONNECT_SOCKET_TIMEOUT_MS,
                                onSocketOpened = { activeSocket.set(it) },
                            )
                            reachedAdbdOnPort = true
                            activeConnection.set(connection)
                            val launchResult = connection.use { conn ->
                                currentStage = ConnectStage.LAUNCH_HELPER
                                if (attemptNumber == 2 &&
                                    forceRestartHelper &&
                                    previousFailure?.reason == ConnectFailureReason.HELPER_ATTACH_TIMEOUT
                                ) {
                                    val existingRuntime = inspectHelperRuntime(conn, diagPaths)
                                    if (existingRuntime != null &&
                                        existingRuntime.alivePids.isNotEmpty() &&
                                        HandoffWaitBudget.isBootingStage(existingRuntime.lastStage)
                                    ) {
                                        onProgress?.invoke(
                                            ConnectStage.LAUNCH_HELPER,
                                            "助手仍在冷启动，继续等待回应…",
                                        )
                                        val graceAttach = awaitShellOrGrace(
                                            before = before,
                                            timeoutMs = HandoffWaitBudget.CONVERGENCE_GRACE_MS,
                                        )
                                        if (graceAttach) {
                                            return@use ConnectOutcome.Success
                                        }
                                    }
                                }

                                onProgress?.invoke(
                                    ConnectStage.LAUNCH_HELPER,
                                    "正在清理残留助手进程并准备启动…",
                                )
                                val cleanup = killHelperProcesses(conn, app.packageName)
                                if (cleanup != null && !cleanup.verifiedClean) {
                                    return@use ConnectOutcome.Failure(
                                        ConnectFailure(
                                            stage = ConnectStage.LAUNCH_HELPER,
                                            reason = ConnectFailureReason.HELPER_PROCESS_STUCK,
                                            detail = "remaining_pids=${cleanup.remainingPids.joinToString(",")}",
                                        )
                                    )
                                }

                                val initialRejectionSeq = MikaHelperHandoffProvider.currentRejectionSeq()
                                val request = MikaHelperCommandFactory.create(app)
                                onProgress?.invoke(
                                    ConnectStage.LAUNCH_HELPER,
                                    "已连上无线调试（端口 ${endpoint.port}），正在拉起助手进程…",
                                )
                                val stream = try {
                                    conn.exec(request.command)
                                } catch (e: IOException) {
                                    return@use ConnectOutcome.Failure(
                                        ConnectFailure(
                                            stage = ConnectStage.LAUNCH_HELPER,
                                            reason = ConnectFailureReason.HELPER_EXEC_FAILED,
                                            detail = e.message,
                                            cause = e,
                                        )
                                    )
                                }
                                try {
                                    try {
                                        stream.write(request.stdinLine)
                                    } catch (e: IOException) {
                                        return@use ConnectOutcome.Failure(
                                            ConnectFailure(
                                                stage = ConnectStage.LAUNCH_HELPER,
                                                reason = ConnectFailureReason.HELPER_EXEC_FAILED,
                                                detail = e.message,
                                                cause = e,
                                            )
                                        )
                                    }
                                    val remainingForAttach = (outerDeadlineMs - System.currentTimeMillis() - 1_500L)
                                        .coerceAtLeast(2_500L)
                                    val handoffBudgetMs = minOf(
                                        HandoffWaitBudget.handoffTimeoutMs(attemptNumber),
                                        remainingForAttach,
                                    )
                                    val attachFailure = awaitHelperAttach(
                                        before = before,
                                        conn = conn,
                                        launchStream = stream,
                                        diagPaths = diagPaths,
                                        initialRejectionSeq = initialRejectionSeq,
                                        timeoutMs = handoffBudgetMs,
                                        onProgress = onProgress,
                                    )
                                    if (attachFailure == null) {
                                        ConnectOutcome.Success
                                    } else {
                                        ConnectOutcome.Failure(attachFailure)
                                    }
                                } finally {
                                    runCatching { stream.close() }
                                }
                            }
                            if (launchResult === ConnectOutcome.Success) {
                                return@withTimeoutOrNull ConnectOutcome.Success
                            }
                            if (launchResult is ConnectOutcome.Failure) {
                                return@withTimeoutOrNull launchResult
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: AdbConnectionException) {
                            val mapped = mapConnectionException(e)
                            currentStage = mapped.stage
                            deepestFailure = pickMoreInformativeFailure(deepestFailure, mapped)
                            Log.w(TAG, "helper connect failed on $host:${endpoint.port} (${e.reason})", e)
                        } catch (t: Throwable) {
                            val mapped = ConnectFailure(
                                stage = ConnectStage.LAUNCH_HELPER,
                                reason = ConnectFailureReason.HELPER_EXEC_FAILED,
                                detail = t.message,
                                cause = t,
                            )
                            deepestFailure = pickMoreInformativeFailure(deepestFailure, mapped)
                            Log.w(TAG, "helper launch failed on $host:${endpoint.port}", t)
                        } finally {
                            activeConnection.set(null)
                            activeSocket.set(null)
                        }
                    }
                }
                ConnectOutcome.Failure(
                    deepestFailure ?: ConnectFailure(
                        stage = currentStage,
                        reason = ConnectFailureReason.TCP_CONNECT_FAILED,
                    )
                )
            } finally {
                cancelHook?.dispose()
            }
        }
        if (outcome != null) return@withContext outcome
        currentCoroutineContext().ensureActive()
        ConnectOutcome.Failure(
            deepestFailure ?: ConnectFailure(
                stage = currentStage,
                reason = ConnectFailureReason.TIMED_OUT,
            )
        )
    }

    private suspend fun awaitShellOrGrace(
        before: IMikaShell?,
        timeoutMs: Long,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val current = shell.value
            if (current != null && current !== before && current.asBinder().isBinderAlive) {
                return true
            }
            val slice = (deadline - System.currentTimeMillis()).coerceAtMost(150L)
            if (slice <= 0L) break
            val found = withTimeoutOrNull(slice) {
                shell.first { currentShell -> currentShell != null && currentShell !== before }
            }
            if (found != null && found.asBinder().isBinderAlive) return true
        }
        return false
    }

    private suspend fun awaitHelperAttach(
        before: IMikaShell?,
        conn: AdbConnection,
        launchStream: AdbConnection.AdbStream,
        diagPaths: HelperDiagnosticPaths,
        initialRejectionSeq: Long,
        timeoutMs: Long,
        onProgress: ((ConnectStage, String) -> Unit)?,
    ): ConnectFailure? {
        val startedAt = System.currentTimeMillis()
        val deadline = startedAt + timeoutMs
        var nextProbeAt = startedAt + 1_600L
        var sawLaunched = false
        var lastSnapshot: HelperRuntimeSnapshot? = null
        var progressNotifiedBoot = false
        var progressNotifiedHandoff = false

        while (System.currentTimeMillis() < deadline) {
            val current = shell.value
            if (current != null && current !== before && current.asBinder().isBinderAlive) {
                return null
            }

            val streamOut = launchStream.drainIncomingTextNonBlocking()
            if (streamOut.contains("LAUNCHED")) sawLaunched = true
            val streamClosedEarly = launchStream.isRemoteClosed && !sawLaunched
            val now = System.currentTimeMillis()
            val elapsedMs = now - startedAt

            val rejection = MikaHelperHandoffProvider.lastRejectionReason
            val rejectionSeq = MikaHelperHandoffProvider.currentRejectionSeq()
            if (rejection != null && rejectionSeq != initialRejectionSeq && rejection in PERMANENT_HANDOFF_REJECTIONS) {
                return ConnectFailure(
                    stage = ConnectStage.LAUNCH_HELPER,
                    reason = ConnectFailureReason.HELPER_HANDOFF_REJECTED,
                    detail = rejection,
                )
            }

            if (now >= nextProbeAt || (streamClosedEarly && elapsedMs >= 400L)) {
                lastSnapshot = inspectHelperRuntime(conn, diagPaths) ?: lastSnapshot
                if (lastSnapshot != null) {
                    if (!progressNotifiedBoot && lastSnapshot.alivePids.isNotEmpty() &&
                        HandoffWaitBudget.isBootingStage(lastSnapshot.lastStage)
                    ) {
                        progressNotifiedBoot = true
                        onProgress?.invoke(ConnectStage.LAUNCH_HELPER, "助手进程已启动，正在等待建立控制通道…")
                    } else if (!progressNotifiedHandoff && HandoffWaitBudget.isHandoffBlockedStage(lastSnapshot.lastStage)) {
                        progressNotifiedHandoff = true
                        onProgress?.invoke(ConnectStage.LAUNCH_HELPER, "助手正在回传控制通道…")
                    }
                }
                val earlyFailure = detectEarlyHelperFailure(
                    snapshot = lastSnapshot,
                    lastRejection = MikaHelperHandoffProvider.lastRejectionReason,
                    lastRejectionSeq = MikaHelperHandoffProvider.currentRejectionSeq(),
                    initialRejectionSeq = initialRejectionSeq,
                    permanentRejections = PERMANENT_HANDOFF_REJECTIONS,
                    elapsedMs = elapsedMs,
                    streamClosedEarly = streamClosedEarly,
                )
                if (earlyFailure != null) return earlyFailure
                nextProbeAt = now + 2_500L
            }

            val slice = (deadline - System.currentTimeMillis()).coerceAtMost(150L)
            if (slice <= 0L) break
            val found = withTimeoutOrNull(slice) {
                shell.first { currentShell -> currentShell != null && currentShell !== before }
            }
            if (found != null && found.asBinder().isBinderAlive) return null
        }

        val currentAfter = shell.value
        if (currentAfter != null && currentAfter !== before && currentAfter.asBinder().isBinderAlive) {
            return null
        }
        val finalRejectionSeq = MikaHelperHandoffProvider.currentRejectionSeq()
        val finalRejection = MikaHelperHandoffProvider.lastRejectionReason
            ?.takeIf { finalRejectionSeq != initialRejectionSeq }
        val finalSnapshot = inspectHelperRuntime(conn, diagPaths) ?: lastSnapshot
        val finalStreamClosedEarly = launchStream.isRemoteClosed && !sawLaunched
        return classifyTimedOutHelperFailure(
            snapshot = finalSnapshot,
            lastRejection = finalRejection,
            streamClosedEarly = finalStreamClosedEarly,
        )
    }

    private suspend fun inspectHelperRuntime(
        conn: AdbConnection,
        diagPaths: HelperDiagnosticPaths,
    ): HelperRuntimeSnapshot? {
        if (conn.isClosed) return null
        val cmd = HelperShellCommands.buildInspectCommand(app.packageName, diagPaths)
        val raw = runShellOnConnection(conn, cmd, SHELL_DIAG_TIMEOUT_MS) ?: return null
        if (!raw.contains("---STATUS---")) return null
        return parseHelperRuntimeSnapshot(raw)
    }

    private suspend fun killHelperProcesses(
        conn: AdbConnection,
        packageName: String,
    ): HelperCleanupOutcome? {
        if (conn.isClosed) return null
        val cmd = HelperShellCommands.buildKillCommand(packageName)
        val raw = runShellOnConnection(conn, cmd, SHELL_KILL_TIMEOUT_MS) ?: return null
        if (!raw.contains("REMAINING:")) return null
        return parseHelperCleanupOutput(raw)
    }

    private suspend fun runShellOnConnection(
        conn: AdbConnection,
        command: String,
        timeoutMs: Long,
    ): String? = runCatching {
        val stream = conn.exec("sh -c " + shellQuote(command))
        try {
            readStreamTextBounded(stream, timeoutMs)
        } finally {
            runCatching { stream.close() }
        }
    }.getOrNull()

    private suspend fun readStreamTextBounded(
        stream: AdbConnection.AdbStream,
        timeoutMs: Long,
    ): String? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { stream.close() } }
            Thread({
                try {
                    val text = stream.readText()
                    if (cont.isActive) cont.resume(text)
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            }, "nestro-adb-stream-read").apply {
                isDaemon = true
                start()
            }
        }
    }.also { result ->
        if (result == null) runCatching { stream.close() }
    }

    private fun mapConnectionException(e: AdbConnectionException): ConnectFailure = when (e.reason) {
        AdbConnectionException.Reason.NOT_LOCAL,
        AdbConnectionException.Reason.CONNECT_FAILED,
        AdbConnectionException.Reason.PROTOCOL -> ConnectFailure(
            stage = ConnectStage.TCP_CONNECT,
            reason = ConnectFailureReason.TCP_CONNECT_FAILED,
            detail = e.message,
            cause = e,
        )
        AdbConnectionException.Reason.TLS_FAILED -> ConnectFailure(
            stage = ConnectStage.TLS_HANDSHAKE,
            reason = ConnectFailureReason.TLS_HANDSHAKE_FAILED,
            detail = e.message,
            cause = e,
        )
        AdbConnectionException.Reason.UNAUTHORIZED -> ConnectFailure(
            stage = ConnectStage.TLS_HANDSHAKE,
            reason = ConnectFailureReason.UNAUTHORIZED,
            detail = e.message,
            cause = e,
        )
    }

    /**
     * 第 6 轮：经已配对的无线调试连接执行一条 shell 命令并返回标准输出。
     * 屏幕读取（`uiautomator dump`）与中文兜底输入都走这里。
     * 命令经 `sh -c` 执行；readText 会等到命令退出、对端关闭流为止，
     * 超时用 withTimeoutOrNull 兜底（极端情况下底层的阻塞读可能多占一个 IO 线程，
     * 命令本身已退出时不影响结果）。
     */
    suspend fun execShellCommand(command: String, timeoutMs: Long = 15_000L): String = withContext(Dispatchers.IO) {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { "Shell helper requires Android 12 or later" }
        val candidates = resolveConnectCandidates(manualPort = null, forceGlobalDiscovery = false).endpoints
        if (candidates.isEmpty()) throw IOException("No local wireless-debugging connect port was found")
        val tls = AndroidAdb.tls(AndroidAdb.identity(app))
        val localAddresses = ConnectHostSelector.localInterfaceAddresses()
        var lastFailure: Throwable? = null
        for (endpoint in candidates) {
            val hosts = ConnectHostSelector.buildConnectHostCandidates(endpoint.hosts, localAddresses)
            for (host in hosts) {
                try {
                    AdbConnection.open(host, endpoint.port, tls, timeoutMs = CONNECT_SOCKET_TIMEOUT_MS).use { connection ->
                        val stream = connection.exec("sh -c " + shellQuote(command))
                        try {
                            return@withContext readStreamTextBounded(stream, timeoutMs)
                                ?: throw IOException("shell command timed out after ${timeoutMs}ms")
                        } finally {
                            runCatching { stream.close() }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    lastFailure = t
                    Log.w(TAG, "shell exec failed on $host:${endpoint.port}", t)
                }
            }
        }
        throw IOException("Unable to run shell command over wireless debugging", lastFailure)
    }

    private data class DiscoveryResult(
        val endpoints: List<AdbServiceEndpoint>,
        val nsdError: NsdDiscoveryException?,
    )

    /**
     * 连接端点发现：
     * - 有手动端口时直接优先尝试手动端口（不白等 3 秒 NSD）；
     * - 自动发现先试非 VPN 物理 Wi-Fi NSD，若空或失败（如刚停看门服务撞上限或 VPN 路由差异）退避后改全局 NSD 再查一次；
     * - 末尾补充 systemTlsPort（如系统允许读取）与多端去重。
     */
    private suspend fun resolveConnectCandidates(
        manualPort: Int?,
        forceGlobalDiscovery: Boolean,
    ): DiscoveryResult {
        val merged = LinkedHashMap<Int, AdbServiceEndpoint>()
        fun addEndpoint(ep: AdbServiceEndpoint) {
            val existing = merged[ep.port]
            if (existing == null) {
                merged[ep.port] = ep
            } else {
                val hosts = (existing.hosts + ep.hosts).distinctBy { it.hostAddress }
                merged[ep.port] = AdbServiceEndpoint(
                    port = ep.port,
                    hosts = hosts,
                    hasConfirmedLocalInterface = existing.hasConfirmedLocalInterface || ep.hasConfirmedLocalInterface,
                )
            }
        }

        manualPort?.takeIf { it in 1..65535 }?.let { port ->
            addEndpoint(AdbServiceEndpoint(port = port, hosts = emptyList(), hasConfirmedLocalInterface = true))
            systemTlsPort()?.takeIf { it != port }?.let { sysPort ->
                addEndpoint(AdbServiceEndpoint(port = sysPort, hosts = emptyList(), hasConfirmedLocalInterface = false))
            }
            return DiscoveryResult(endpoints = merged.values.toList(), nsdError = null)
        }

        var nsdError: NsdDiscoveryException? = null
        val firstPass = try {
            finder.findEndpoints(AdbServiceTypes.CONNECT, DISCOVERY_TIMEOUT_MS, forceGlobalFallback = forceGlobalDiscovery)
        } catch (e: NsdDiscoveryException) {
            nsdError = e
            emptyList()
        }
        firstPass.forEach(::addEndpoint)

        if (merged.isEmpty() && !forceGlobalDiscovery) {
            if (nsdError != null) delay(NSD_RETRY_SETTLE_MS)
            val fallbackPass = try {
                finder.findEndpoints(AdbServiceTypes.CONNECT, DISCOVERY_TIMEOUT_MS, forceGlobalFallback = true)
            } catch (e: NsdDiscoveryException) {
                nsdError = e
                emptyList()
            }
            fallbackPass.forEach(::addEndpoint)
        }

        systemTlsPort()?.let { sysPort ->
            addEndpoint(AdbServiceEndpoint(port = sysPort, hosts = emptyList(), hasConfirmedLocalInterface = false))
        }
        return DiscoveryResult(
            endpoints = merged.values.toList(),
            nsdError = if (merged.isEmpty()) nsdError else null,
        )
    }

    private fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    fun adapterOrNull(): MikaAidlShellAdapter? = shell.value?.let(::MikaAidlShellAdapter)

    private fun systemTlsPort(): Int? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, "service.adb.tls.port") as? String
    }.getOrNull()?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }

    private companion object {
        const val TAG = "NestroMikaAdb"
        const val PAIR_TIMEOUT_MS = 12_000L
        const val CONNECT_TIMEOUT_MS = 28_000L
        const val DISCOVERY_TIMEOUT_MS = 3_000L
        const val NSD_RETRY_SETTLE_MS = 500L
        const val CONNECT_SOCKET_TIMEOUT_MS = 2_500
        // 探测走多 host 候选，单 host 超时收紧，避免状态检测被陈旧端口拖住数秒。
        const val PROBE_SOCKET_TIMEOUT_MS = 1_000
        const val SHELL_DIAG_TIMEOUT_MS = 1_500L
        const val SHELL_KILL_TIMEOUT_MS = 2_500L
        val PERMANENT_HANDOFF_REJECTIONS = setOf(
            "stale_apk",
            "certificate_mismatch",
            "app_identity_mismatch",
            "caller_not_shell",
            "bad_nonce",
            "no_pending_nonce",
            "missing_package",
            "missing_cert",
            "missing_binder",
            "missing_token",
            "missing_next_nonce",
            "invalid_binder",
            "dead_binder",
            "identity_mismatch",
            "identity_unavailable",
            "identity_security_error",
            "binder_process_mismatch",
        )
    }
}
