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
    HELPER_NOT_STARTED,
    HELPER_CRASHED,
    HELPER_HANDOFF_BLOCKED,
    HELPER_HANDOFF_REJECTED,
    HELPER_ATTACH_TIMEOUT,
    HELPER_BINDER_STUCK,
    HELPER_PROCESS_STUCK,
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

        ConnectFailureReason.HELPER_NOT_STARTED ->
            "已配对并连上无线调试，但系统未能把助手进程拉起来：可能无线调试刚断开或受系统限制拦截。请确认「无线调试」开着后点「连接重试」，必要时开关一次无线调试再试。"

        ConnectFailureReason.HELPER_CRASHED ->
            "已配对并拉起助手，但助手初始化时异常退出：可能是系统兼容或刚更新应用未就绪。请点「连接重试」重新拉起；若仍失败，重启应用或开关一次无线调试后再试。"

        ConnectFailureReason.HELPER_HANDOFF_BLOCKED ->
            "已配对并启动了助手，但助手回传控制通道时被卡住：常见于系统省电或后台限制拦截。请把 Nestro 电池策略设为「无限制」并允许后台运行后点「连接重试」。"

        ConnectFailureReason.HELPER_HANDOFF_REJECTED -> when (detail?.substringBefore(':')?.trim()) {
            "stale_apk" ->
                "已配对并拉起助手，但检测到助手加载了旧安装包：可能是刚更新应用尚未就绪。请关闭应用重开后再点「连接重试」。"
            "certificate_mismatch" ->
                "已配对并拉起助手，但应用签名校验不一致：请确认安装包未混装后点「连接重试」，必要时重启应用再试。"
            "app_identity_mismatch" ->
                "已配对并拉起助手，但助手与当前应用身份不一致（如双开或分身环境）：请在主空间使用后点「连接重试」。"
            "caller_not_shell" ->
                "已配对并拉起助手，但助手未以无线调试身份运行：请关闭再重新打开「无线调试」后点「连接重试」。"
            "bad_nonce", "no_pending_nonce" ->
                "已配对并拉起助手，但本次启动口令与助手不一致：请点「连接重试」重新拉起助手。"
            "identity_unavailable", "identity_security_error", "binder_process_mismatch", "dead_binder", "invalid_binder" ->
                "已配对并拉起助手，但助手身份回验未通过或刚退出：请点「连接重试」重新拉起，若仍失败可开关一次无线调试。"
            else ->
                "已配对并拉起助手，但助手接入校验未通过：可能是应用刚更新或上次启动残留冲突。请点「连接重试」重新拉起助手；若仍不行可重启应用后再试。"
        }

        ConnectFailureReason.HELPER_ATTACH_TIMEOUT ->
            "已配对并启动了助手，但等待助手回应超时：设备冷启动较慢或后台受限。请把 Nestro 设为允许后台运行并点「连接重试」，系统会清理旧进程后重连。"

        ConnectFailureReason.HELPER_BINDER_STUCK ->
            "已配对，但上一个助手进程尚未完全退出导致重连卡住：请点「连接重试」，系统会重新拉起新助手；若仍卡住可关闭无线调试再重新打开。"

        ConnectFailureReason.HELPER_PROCESS_STUCK ->
            "已配对，但检测到残留的旧助手进程卡死无法退出：请先到系统设置里关闭「无线调试」再重新打开，然后回这里点「连接重试」。"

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
        ConnectFailureReason.HELPER_PROCESS_STUCK -> 12
        ConnectFailureReason.HELPER_HANDOFF_REJECTED -> 11
        ConnectFailureReason.HELPER_CRASHED -> 10
        ConnectFailureReason.HELPER_HANDOFF_BLOCKED -> 9
        ConnectFailureReason.HELPER_NOT_STARTED -> 8
        ConnectFailureReason.HELPER_BINDER_STUCK -> 7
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
        ConnectFailureReason.HELPER_PROCESS_STUCK -> true
        ConnectFailureReason.HELPER_HANDOFF_REJECTED ->
            failure.detail?.substringBefore(':')?.trim() in setOf(
                "stale_apk",
                "certificate_mismatch",
                "app_identity_mismatch",
            )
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

/** 助手运行态诊断与精准清理命令构造及解析（纯函数，支持 JVM 单测）。 */
internal object HelperShellCommands {
    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    private fun sanitizePackage(packageName: String): String =
        packageName.trim().replace(Regex("[^A-Za-z0-9._]"), "")

    /**
     * 仅匹配 Uid=2000 且 cmdline 以 `<pkg>:helper` 或 `app_process … MikaHelperMain <pkg>`
     * 开头的进程，绝不命中宿主应用进程（uid >= 10000）或前缀相似的其它包名。
     * 必须锚定开头并排除自身/父 shell：巡检与清理脚本自身的 cmdline 里就含
     * `MikaHelperMain <pkg>` 字样，不锚定会把自己算成存活助手、甚至 kill 自己；
     * 启动命令的 shell（read _ 占流）同理不能算助手存活。
     */
    private fun helperCmdlineCasePatterns(packageName: String): String {
        val pkg = sanitizePackage(packageName)
        val helperName = "$pkg:helper"
        return quote(helperName) + "|" + quote("$helperName ") + "*|" +
            quote("/system/bin/app_process ") + "*" + quote("MikaHelperMain $pkg ") + "*|" +
            quote("/system/bin/app_process ") + "*" + quote("MikaHelperMain $pkg") + "|" +
            quote("app_process ") + "*" + quote("MikaHelperMain $pkg ") + "*|" +
            quote("app_process ") + "*" + quote("MikaHelperMain $pkg")
    }

    private fun buildHelperScanLoop(packageName: String, onMatch: String): String =
        "for p in /proc/[0-9]*; do" +
            " [ \"\${p##*/}\" = \"\$\$\" ] && continue;" +
            " [ \"\${p##*/}\" = \"\$PPID\" ] && continue;" +
            " [ -r \"\$p/status\" ] && [ -r \"\$p/cmdline\" ] || continue;" +
            " u=''; while IFS=': \t' read -r k v _; do if [ \"\$k\" = \"Uid\" ]; then u=\"\$v\"; break; fi; done < \"\$p/status\";" +
            " [ \"\$u\" = \"2000\" ] || continue;" +
            " c=\$(tr '\\0' ' ' < \"\$p/cmdline\" 2>/dev/null);" +
            " case \"\$c\" in " + helperCmdlineCasePatterns(packageName) + ") " +
            onMatch + ";; esac; done"

    private fun buildFindHelperPidsLoop(packageName: String): String =
        buildHelperScanLoop(packageName, "pids=\"\$pids \${p##*/}\"")

    fun buildInspectCommand(packageName: String, paths: HelperDiagnosticPaths): String =
        "S=" + quote(paths.statusPath) + "; L=" + quote(paths.logPath) + "; " +
            buildHelperScanLoop(packageName, "printf 'PID:%s:%s\\n' \"\${p##*/}\" \"\$c\"") +
            "; echo '---STATUS---'; tail -n 20 \"\$S\" 2>/dev/null;" +
            " echo '---LOG---'; tail -c 1500 \"\$L\" 2>/dev/null"

    fun buildKillCommand(packageName: String): String {
        val findLoop = buildFindHelperPidsLoop(packageName)
        return "pids=''; $findLoop;" +
            " echo \"FOUND:\$pids\";" +
            " if [ -n \"\$pids\" ]; then" +
            "   for pid in \$pids; do kill -TERM \"\$pid\" 2>/dev/null; done;" +
            "   (sleep 0.35 2>/dev/null || sleep 1);" +
            "   still=''; for pid in \$pids; do [ -d \"/proc/\$pid\" ] && still=\"\$still \$pid\"; done;" +
            "   if [ -n \"\$still\" ]; then" +
            "     for pid in \$still; do kill -KILL \"\$pid\" 2>/dev/null; done;" +
            "     (sleep 0.35 2>/dev/null || sleep 1);" +
            "   fi;" +
            " fi;" +
            " pids=''; $findLoop;" +
            " echo \"REMAINING:\$pids\""
    }
}

internal data class HelperCleanupOutcome(
    val foundPids: List<Int>,
    val remainingPids: List<Int>,
    val verifiedClean: Boolean,
)

internal fun parseHelperCleanupOutput(rawOutput: String): HelperCleanupOutcome {
    var found = emptyList<Int>()
    var remaining = emptyList<Int>()
    rawOutput.lineSequence().forEach { line ->
        val trimmed = line.trim()
        when {
            trimmed.startsWith("FOUND:") -> {
                found = trimmed.removePrefix("FOUND:").trim().split(Regex("\\s+"))
                    .mapNotNull { it.toIntOrNull() }
            }
            trimmed.startsWith("REMAINING:") -> {
                remaining = trimmed.removePrefix("REMAINING:").trim().split(Regex("\\s+"))
                    .mapNotNull { it.toIntOrNull() }
            }
        }
    }
    return HelperCleanupOutcome(
        foundPids = found,
        remainingPids = remaining,
        verifiedClean = remaining.isEmpty(),
    )
}

internal data class HelperRuntimeSnapshot(
    val alivePids: List<Int>,
    val lastPid: Int?,
    val lastStage: String?,
    val lastDetail: String?,
    val stagesSeen: List<String>,
    val logTail: String,
)

internal fun parseHelperRuntimeSnapshot(rawOutput: String): HelperRuntimeSnapshot {
    val alivePids = ArrayList<Int>()
    val stagesSeen = ArrayList<String>()
    val logLines = ArrayList<String>()
    var section = "PROC"
    var lastPid: Int? = null
    var lastStage: String? = null
    var lastDetail: String? = null

    rawOutput.lineSequence().forEach { rawLine ->
        val line = rawLine.trimEnd('\r')
        when (line) {
            "---STATUS---" -> {
                section = "STATUS"
                return@forEach
            }
            "---LOG---" -> {
                section = "LOG"
                return@forEach
            }
        }
        when (section) {
            "PROC" -> if (line.startsWith("PID:")) {
                val pid = line.removePrefix("PID:").substringBefore(':').trim().toIntOrNull()
                if (pid != null) alivePids += pid
            }
            "STATUS" -> if (line.isNotBlank()) {
                val pidMatch = Regex("(?:^|\\s)pid=(\\d+)").find(line)
                if (pidMatch != null) lastPid = pidMatch.groupValues[1].toIntOrNull()
                val stageMatch = Regex("(?:^|\\s)stage=([^\\s]+)").find(line)
                if (stageMatch != null) {
                    val s = stageMatch.groupValues[1]
                    lastStage = s
                    stagesSeen += s
                }
                val detailIdx = line.indexOf("detail=")
                lastDetail = if (detailIdx >= 0) {
                    sanitizeDiagnosticText(line.substring(detailIdx + "detail=".length))
                } else {
                    null
                }
            }
            "LOG" -> if (line.isNotBlank()) {
                logLines += sanitizeDiagnosticText(line)
            }
        }
    }
    return HelperRuntimeSnapshot(
        alivePids = alivePids.distinct(),
        lastPid = lastPid,
        lastStage = lastStage,
        lastDetail = lastDetail,
        stagesSeen = stagesSeen,
        logTail = logLines.takeLast(8).joinToString(" | ").take(400),
    )
}

/** 脱敏：隐藏任何类似 32+ 位十六进制口令串或隐私内容。 */
internal fun sanitizeDiagnosticText(raw: String): String =
    raw.trim()
        .replace(Regex("\\b[0-9a-fA-F]{32,}\\b"), "<redacted>")
        .take(240)

internal object HandoffWaitBudget {
    const val ATTEMPT_1_HANDOFF_MS = 12_000L
    const val RETRY_HANDOFF_MS = 15_000L
    const val CONVERGENCE_GRACE_MS = 6_000L
    const val EARLY_DEAD_CHECK_MIN_ELAPSED_MS = 1_500L

    fun handoffTimeoutMs(attemptNumber: Int): Long =
        if (attemptNumber <= 1) ATTEMPT_1_HANDOFF_MS else RETRY_HANDOFF_MS

    fun isBootingStage(stage: String?): Boolean = stage in setOf(
        "shell_spawning",
        "main_entered",
        "stdin_ok",
        "looper_ok",
        "context_ok",
        "service_ok",
    )

    fun isHandoffBlockedStage(stage: String?): Boolean = stage in setOf(
        "acquiring_provider",
        "calling_provider",
        "calling_provider_fallback",
        "attach_call_timeout",
        "attach_error",
        "provider_null_reply",
    )
}

internal fun detectEarlyHelperFailure(
    snapshot: HelperRuntimeSnapshot?,
    lastRejection: String?,
    lastRejectionSeq: Long,
    initialRejectionSeq: Long,
    permanentRejections: Set<String>,
    elapsedMs: Long,
    streamClosedEarly: Boolean,
): ConnectFailure? {
    if (lastRejection != null && lastRejectionSeq != initialRejectionSeq && lastRejection in permanentRejections) {
        return ConnectFailure(
            stage = ConnectStage.LAUNCH_HELPER,
            reason = ConnectFailureReason.HELPER_HANDOFF_REJECTED,
            detail = lastRejection,
        )
    }
    if (snapshot != null) {
        val stage = snapshot.lastStage
        if ((stage == "rejected" || stage == "exited_rejected") &&
            snapshot.lastDetail in permanentRejections
        ) {
            return ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = ConnectFailureReason.HELPER_HANDOFF_REJECTED,
                detail = snapshot.lastDetail,
            )
        }
        if (stage in setOf("init_failed", "exit_bad_stdin", "exit_not_shell_uid")) {
            return ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = ConnectFailureReason.HELPER_CRASHED,
                detail = listOfNotNull(stage, snapshot.lastDetail).joinToString(":"),
            )
        }
        val canJudgeDead = elapsedMs >= HandoffWaitBudget.EARLY_DEAD_CHECK_MIN_ELAPSED_MS || streamClosedEarly
        if (canJudgeDead && snapshot.alivePids.isEmpty() && snapshot.stagesSeen.isNotEmpty()) {
            val enteredMain = "main_entered" in snapshot.stagesSeen || snapshot.lastPid != null
            return ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = if (enteredMain) ConnectFailureReason.HELPER_CRASHED else ConnectFailureReason.HELPER_NOT_STARTED,
                detail = buildDiagnosticDetail(snapshot),
            )
        }
    }
    if (streamClosedEarly && snapshot == null && elapsedMs >= 400L) {
        return ConnectFailure(
            stage = ConnectStage.LAUNCH_HELPER,
            reason = ConnectFailureReason.HELPER_NOT_STARTED,
            detail = "shell_stream_closed_early",
        )
    }
    return null
}

internal fun classifyTimedOutHelperFailure(
    snapshot: HelperRuntimeSnapshot?,
    lastRejection: String?,
    streamClosedEarly: Boolean,
): ConnectFailure {
    if (lastRejection != null) {
        return ConnectFailure(
            stage = ConnectStage.LAUNCH_HELPER,
            reason = ConnectFailureReason.HELPER_HANDOFF_REJECTED,
            detail = lastRejection,
        )
    }
    if (snapshot != null) {
        val stage = snapshot.lastStage
        if (stage == "rejected" || stage == "exited_rejected") {
            return ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = ConnectFailureReason.HELPER_HANDOFF_REJECTED,
                detail = snapshot.lastDetail,
            )
        }
        if (stage in setOf("init_failed", "exit_bad_stdin", "exit_not_shell_uid")) {
            return ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = ConnectFailureReason.HELPER_CRASHED,
                detail = listOfNotNull(stage, snapshot.lastDetail).joinToString(":"),
            )
        }
        if (snapshot.alivePids.isEmpty() && (snapshot.stagesSeen.isNotEmpty() || snapshot.logTail.isNotBlank())) {
            val enteredMain = "main_entered" in snapshot.stagesSeen || snapshot.lastPid != null
            return ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = if (enteredMain) ConnectFailureReason.HELPER_CRASHED else ConnectFailureReason.HELPER_NOT_STARTED,
                detail = buildDiagnosticDetail(snapshot),
            )
        }
        if (snapshot.alivePids.isNotEmpty() && HandoffWaitBudget.isHandoffBlockedStage(stage)) {
            return ConnectFailure(
                stage = ConnectStage.LAUNCH_HELPER,
                reason = ConnectFailureReason.HELPER_HANDOFF_BLOCKED,
                detail = buildDiagnosticDetail(snapshot),
            )
        }
        return ConnectFailure(
            stage = ConnectStage.LAUNCH_HELPER,
            reason = ConnectFailureReason.HELPER_ATTACH_TIMEOUT,
            detail = buildDiagnosticDetail(snapshot),
        )
    }
    if (streamClosedEarly) {
        return ConnectFailure(
            stage = ConnectStage.LAUNCH_HELPER,
            reason = ConnectFailureReason.HELPER_NOT_STARTED,
            detail = "shell_stream_closed_early",
        )
    }
    return ConnectFailure(
        stage = ConnectStage.LAUNCH_HELPER,
        reason = ConnectFailureReason.HELPER_ATTACH_TIMEOUT,
    )
}

private fun buildDiagnosticDetail(snapshot: HelperRuntimeSnapshot): String? {
    val parts = buildList {
        snapshot.lastStage?.let { add("stage=$it") }
        snapshot.lastDetail?.takeIf { it.isNotBlank() }?.let { add("detail=$it") }
        if (snapshot.alivePids.isNotEmpty()) add("pids=${snapshot.alivePids.joinToString(",")}")
        snapshot.logTail.takeIf { it.isNotBlank() }?.let { add("log=$it") }
    }
    return parts.joinToString("; ").takeIf { it.isNotBlank() }
}
