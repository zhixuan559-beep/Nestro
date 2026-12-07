package app.nestro.phone.virtualdisplay.mika

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

/** 无线调试连接与虚拟屏启动阶段（全链共用，不吞步骤）。 */
enum class ConnectStage(val id: String, val label: String) {
    DISCOVER_PORT("discover_connect_port", "查找连接端口"),
    TCP_CONNECT("tcp_connect", "连接无线调试端口"),
    TLS_HANDSHAKE("tls_handshake", "安全加密握手"),
    LAUNCH_HELPER("launch_helper", "拉起无线调试助手"),
    CREATE_SESSION("create_session", "创建隔离虚拟屏"),
    ACTIVATE("activate", "激活手机控制环境"),
}

/** 无线调试连接各阶段的细粒度失败原因。 */
enum class ConnectFailureReason {
    PORT_NOT_FOUND,
    NSD_DISCOVERY_ERROR,
    TCP_CONNECT_FAILED,
    TLS_HANDSHAKE_FAILED,
    UNAUTHORIZED,
    KEY_UNREADABLE,
    HELPER_EXEC_FAILED,
    HELPER_HANDOFF_REJECTED,
    HELPER_ATTACH_TIMEOUT,
    HELPER_BINDER_STUCK,
    SESSION_NO_HELPER,
    SESSION_DISPLAY_FAILED,
    SESSION_TIMEOUT,
    ACTIVATE_NO_SESSION,
    ACTIVATE_PREFS_FAILED,
    ACTIVATE_TIMEOUT,
    TIMED_OUT,
    UNEXPECTED,
}

/** 结构化连接失败信息：明确卡在哪一步、为什么、以及用户下一步怎么做（不含堆栈/术语）。 */
data class ConnectFailure(
    val stage: ConnectStage,
    val reason: ConnectFailureReason,
    val detail: String? = null,
    val cause: Throwable? = null,
) {
    val allowManualPort: Boolean
        get() = stage == ConnectStage.DISCOVER_PORT ||
            reason == ConnectFailureReason.TCP_CONNECT_FAILED ||
            reason == ConnectFailureReason.PORT_NOT_FOUND ||
            reason == ConnectFailureReason.NSD_DISCOVERY_ERROR

    val requiresRepair: Boolean
        get() = reason == ConnectFailureReason.UNAUTHORIZED ||
            reason == ConnectFailureReason.KEY_UNREADABLE

    fun toUserMessage(): String = when (reason) {
        ConnectFailureReason.PORT_NOT_FOUND ->
            "已配对，但没找到无线调试连接端口：可能无线调试开关已关，或局域网端口广播被当前网络或代理挡住。请确认「无线调试」开着后点「连接重试」，或在下方手动填写无线调试页面「IP 地址和端口」里的端口号。"

        ConnectFailureReason.NSD_DISCOVERY_ERROR ->
            "已配对，但系统查找连接端口服务暂时繁忙：端口发现被系统限流或打断。请稍等片刻点「连接重试」，也可以直接对照无线调试页「IP 地址和端口」手动填端口连接。"

        ConnectFailureReason.TCP_CONNECT_FAILED ->
            "已配对，但连接无线调试端口时被拒绝或无响应：无线调试可能已关闭或端口刚变化。请确认「无线调试」开着后点「连接重试」，也可对照无线调试页「IP 地址和端口」核对并手动填端口。"

        ConnectFailureReason.TLS_HANDSHAKE_FAILED ->
            "已配对，但在安全连接握手时未通过：加密通道建立失败（可能端口刚刷新或有旧端口残留）。不用重输配对码，请点「连接重试」重新找端口；如反复失败，可到无线调试里重新配对一次。"

        ConnectFailureReason.UNAUTHORIZED,
        ConnectFailureReason.KEY_UNREADABLE ->
            "已配对，但设备未认可当前配对密钥（可能在系统设置里被撤销）：回 Nestro 手机控制页先点「连接重试」，不行再点「重新配对」。"

        ConnectFailureReason.HELPER_EXEC_FAILED ->
            "已配对并连上无线调试，但启动无线调试助手失败：系统没能拉起助手进程。请确认「无线调试」仍开着后点「连接重试」，必要时开关一次无线调试再试。"

        ConnectFailureReason.HELPER_HANDOFF_REJECTED ->
            "已配对并拉起助手，但助手接入校验未通过：可能是应用刚更新或上次启动残留冲突。请点「连接重试」重新拉起助手；若仍不行可重启应用后再试。"

        ConnectFailureReason.HELPER_ATTACH_TIMEOUT ->
            "已配对并启动了助手，但等待助手回应超时：设备后台较忙或旧助手进程卡住。请点「连接重试」，系统会自动重启助手再试。"

        ConnectFailureReason.HELPER_BINDER_STUCK ->
            "已配对，但上一个助手进程尚未完全退出导致重连卡住：请点「连接重试」，系统会重新拉起新助手；若仍卡住可关闭无线调试再重新打开。"

        ConnectFailureReason.SESSION_NO_HELPER,
        ConnectFailureReason.SESSION_DISPLAY_FAILED ->
            "已配对并连上助手，但创建虚拟屏失败：系统暂时没能创建隔离虚拟屏。请点「连接重试」，系统会重启助手后重建虚拟屏。"

        ConnectFailureReason.SESSION_TIMEOUT ->
            "已配对并连上助手，但创建虚拟屏超时：不用再输码，回 Nestro 手机控制页点「连接重试」。"

        ConnectFailureReason.ACTIVATE_NO_SESSION,
        ConnectFailureReason.ACTIVATE_PREFS_FAILED ->
            "已配对并建好虚拟屏，但激活手机控制失败：回 Nestro 手机控制页点「连接重试」。"

        ConnectFailureReason.ACTIVATE_TIMEOUT ->
            "已配对并建好虚拟屏，但激活手机控制超时：回 Nestro 手机控制页点「连接重试」。"

        ConnectFailureReason.TIMED_OUT -> when (stage) {
            ConnectStage.CREATE_SESSION ->
                "已配对并连上助手，但创建虚拟屏超时：不用再输码，回 Nestro 手机控制页点「连接重试」。"
            ConnectStage.ACTIVATE ->
                "已配对并建好虚拟屏，但激活手机控制超时：回 Nestro 手机控制页点「连接重试」。"
            else ->
                "已配对成功，但连接无线调试助手超时：不用再输码，确认「无线调试」开着后回 Nestro 手机控制页点「连接重试」。"
        }

        ConnectFailureReason.UNEXPECTED -> when (stage) {
            ConnectStage.CREATE_SESSION ->
                "已配对并连上助手，但创建虚拟屏失败：不用再输码，回 Nestro 手机控制页点「连接重试」。"
            ConnectStage.ACTIVATE ->
                "已配对并建好虚拟屏，但激活手机控制失败：回 Nestro 手机控制页点「连接重试」。"
            else ->
                "已配对成功，但无线调试助手没连上：不用再输码，确认「无线调试」开着后回 Nestro 手机控制页点「连接重试」。"
        }
    }
}

sealed interface ConnectOutcome {
    data object Success : ConnectOutcome
    data class Failure(val failure: ConnectFailure) : ConnectOutcome
}

class ConnectFailureException(val failure: ConnectFailure) :
    IOException(failure.toUserMessage(), failure.cause)

internal fun failurePriority(failure: ConnectFailure): Int {
    val stageWeight = when (failure.stage) {
        ConnectStage.DISCOVER_PORT -> 10
        ConnectStage.TCP_CONNECT -> 20
        ConnectStage.TLS_HANDSHAKE -> 30
        ConnectStage.LAUNCH_HELPER -> 40
        ConnectStage.CREATE_SESSION -> 50
        ConnectStage.ACTIVATE -> 60
    }
    val reasonBoost = when (failure.reason) {
        ConnectFailureReason.KEY_UNREADABLE -> 25
        ConnectFailureReason.UNAUTHORIZED -> 15
        ConnectFailureReason.HELPER_HANDOFF_REJECTED -> 8
        ConnectFailureReason.HELPER_ATTACH_TIMEOUT -> 6
        ConnectFailureReason.HELPER_EXEC_FAILED -> 4
        else -> 0
    }
    return stageWeight + reasonBoost
}

internal fun pickMoreInformativeFailure(
    current: ConnectFailure?,
    candidate: ConnectFailure,
): ConnectFailure =
    if (current == null || failurePriority(candidate) >= failurePriority(current)) candidate else current

/**
 * 本机连接 host 候选生成器：按 127.0.0.1 → NSD 解析到的本机接口地址 → ::1 → 本机其它 IPv4 接口排序。
 * 只接受本机地址，绝不把非本机局域网 IP 加入连接候选。
 */
object ConnectHostSelector {
    fun localInterfaceAddresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.asSequence()
            ?.flatMap { nic -> nic.inetAddresses.asSequence() }
            ?.toList()
            .orEmpty()
    }.getOrDefault(emptyList())

    fun buildConnectHostCandidates(
        resolvedHosts: List<InetAddress>,
        localAddresses: List<InetAddress> = localInterfaceAddresses(),
        maxHosts: Int = 5,
    ): List<String> {
        val candidates = LinkedHashSet<String>()
        candidates += "127.0.0.1"

        resolvedHosts.forEach { addr ->
            val matchesLocal = addr.isLoopbackAddress ||
                localAddresses.any { local -> local.address.contentEquals(addr.address) }
            if (matchesLocal) {
                addr.hostAddress?.takeIf { it.isNotBlank() }?.let { raw ->
                    val withoutZone = raw.substringBefore('%')
                    candidates += raw
                    if (withoutZone != raw && !addr.isLinkLocalAddress) {
                        candidates += withoutZone
                    }
                }
            }
        }

        candidates += "::1"

        localAddresses.asSequence()
            .filterIsInstance<Inet4Address>()
            .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            .forEach { addr ->
                addr.hostAddress?.takeIf { it.isNotBlank() }?.let { candidates += it }
            }

        return candidates.take(maxHosts.coerceAtLeast(1))
    }
}

/**
 * 连接段多策略自动重试策略：
 * - 上限 4 次，退避间隔递增（0 → 1000 → 2500 → 5000 ms）；
 * - 第 2 次起切换全局 NSD 发现并按需强制重启助手进程；
 * - 不可靠自动重试恢复的本地密钥损坏直接早停；未授权允许最多一次跨端口刷新后早停。
 */
object ConnectRetryPolicy {
    const val DEFAULT_MAX_ATTEMPTS = 4

    fun backoffMs(attemptIndex: Int): Long = when (attemptIndex.coerceAtLeast(0)) {
        0 -> 0L
        1 -> 1_000L
        2 -> 2_500L
        else -> 5_000L
    }

    fun shouldStopEarly(failure: ConnectFailure, attemptNumber: Int): Boolean = when (failure.reason) {
        ConnectFailureReason.KEY_UNREADABLE -> true
        ConnectFailureReason.UNAUTHORIZED -> attemptNumber >= 2
        else -> false
    }

    data class AttemptPlan(
        val attemptNumber: Int,
        val totalAttempts: Int,
        val forceGlobalDiscovery: Boolean,
        val forceRestartHelper: Boolean,
    )

    data class RetryResult<T>(
        val value: T?,
        val failure: ConnectFailure?,
        val attemptsUsed: Int,
    )

    suspend fun <T> execute(
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        backoffDelayMs: (Int) -> Long = ::backoffMs,
        sleep: suspend (Long) -> Unit = { delay(it) },
        onRetryWaiting: ((nextAttempt: Int, totalAttempts: Int, lastFailure: ConnectFailure) -> Unit)? = null,
        runAttempt: suspend (AttemptPlan) -> Pair<T?, ConnectFailure?>,
    ): RetryResult<T> {
        val total = maxAttempts.coerceAtLeast(1)
        var lastFailure: ConnectFailure? = null
        var needHelperRestart = false
        for (idx in 0 until total) {
            val attemptNumber = idx + 1
            if (idx > 0) {
                lastFailure?.let { prev -> onRetryWaiting?.invoke(attemptNumber, total, prev) }
                val waitMs = backoffDelayMs(idx)
                if (waitMs > 0L) sleep(waitMs)
            }
            val plan = AttemptPlan(
                attemptNumber = attemptNumber,
                totalAttempts = total,
                forceGlobalDiscovery = attemptNumber >= 2,
                forceRestartHelper = needHelperRestart || attemptNumber >= 2,
            )
            val (result, failure) = try {
                runAttempt(plan)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                val mapped = (t as? ConnectFailureException)?.failure ?: ConnectFailure(
                    stage = ConnectStage.LAUNCH_HELPER,
                    reason = ConnectFailureReason.UNEXPECTED,
                    detail = t.message,
                    cause = t,
                )
                null to mapped
            }
            if (result != null && failure == null) {
                return RetryResult(value = result, failure = null, attemptsUsed = attemptNumber)
            }
            val actualFailure = failure ?: ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = ConnectFailureReason.UNEXPECTED,
            )
            lastFailure = actualFailure
            needHelperRestart = actualFailure.stage in setOf(
                ConnectStage.LAUNCH_HELPER,
                ConnectStage.CREATE_SESSION,
                ConnectStage.ACTIVATE,
            )
            if (shouldStopEarly(actualFailure, attemptNumber)) {
                return RetryResult(value = null, failure = lastFailure, attemptsUsed = attemptNumber)
            }
        }
        return RetryResult(value = null, failure = lastFailure, attemptsUsed = total)
    }
}

/**
 * 有界子进程执行器：并发排空 stdout/stderr 并受 timeoutMs 约束，防止管道写满堵死或 readText 无限阻塞。
 * 使用 java.lang.Process（避免被 android.os.Process 遮蔽）。
 */
internal object MikaProcessRunner {
    data class BoundedResult(val exitCode: Int?, val output: String)

    fun runBounded(
        process: java.lang.Process,
        timeoutMs: Long = 3_000L,
        maxOutputChars: Int = 2_000,
    ): BoundedResult {
        runCatching { process.outputStream.close() }
        val output = StringBuilder()
        val drain = Thread({
            runCatching {
                process.inputStream.bufferedReader().use { reader ->
                    val buf = CharArray(512)
                    while (true) {
                        val n = reader.read(buf)
                        if (n < 0) break
                        if (output.length < maxOutputChars) {
                            val remain = maxOutputChars - output.length
                            output.append(buf, 0, minOf(n, remain))
                        }
                    }
                }
            }
        }, "nestro-proc-drain").apply {
            isDaemon = true
            start()
        }
        val exited = runCatching { process.waitFor(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!exited) {
            runCatching { process.destroyForcibly() }
        }
        runCatching { drain.join(250L) }
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        val code = if (exited) runCatching { process.exitValue() }.getOrNull() else null
        return BoundedResult(code, output.toString())
    }
}
