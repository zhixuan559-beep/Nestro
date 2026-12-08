package app.nestro.phone

import app.nestro.phone.virtualdisplay.mika.ConnectFailure
import app.nestro.phone.virtualdisplay.mika.ConnectFailureReason
import app.nestro.phone.virtualdisplay.mika.ConnectRetryPolicy
import app.nestro.phone.virtualdisplay.mika.ConnectStage
import app.nestro.phone.virtualdisplay.mika.HandoffWaitBudget
import app.nestro.phone.virtualdisplay.mika.HelperRuntimeSnapshot
import app.nestro.phone.virtualdisplay.mika.HelperShellCommands
import app.nestro.phone.virtualdisplay.mika.MikaHelperCommandFactory
import app.nestro.phone.virtualdisplay.mika.MikaHelperMain
import app.nestro.phone.virtualdisplay.mika.PendingNonceRing
import app.nestro.phone.virtualdisplay.mika.classifyTimedOutHelperFailure
import app.nestro.phone.virtualdisplay.mika.detectEarlyHelperFailure
import app.nestro.phone.virtualdisplay.mika.parseHelperCleanupOutput
import app.nestro.phone.virtualdisplay.mika.parseHelperRuntimeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第十五轮 1.4：助手回应超时整链断言——慢启动不被重试口令判死、旧进程真杀且不误杀
 * 自身 shell、各失败分支说人话卡哪步、重试自愈策略分级。
 */
class Round15HelperHandoffTest {

    // ---------- 口令环：慢启动收敛 ----------

    @Test
    fun slowHelperIsNotKilledByNextRetryNonce() {
        val ring = PendingNonceRing()
        ring.issueLaunch("nonce-a", nowMs = 1_000L)
        // 9 秒后重试又发新口令：还在冷启动的旧助手拿 nonce-a 到达不能吃 bad_nonce。
        ring.issueLaunch("nonce-b", nowMs = 10_000L)
        assertEquals(
            PendingNonceRing.VerifyResult.Accepted,
            ring.verifyCandidate("nonce-a", nowMs = 12_500L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.Accepted,
            ring.verifyCandidate("nonce-b", nowMs = 12_500L),
        )
    }

    @Test
    fun acceptClearsAllPendingLaunchesAndRotatesSession() {
        val ring = PendingNonceRing()
        ring.issueLaunch("nonce-a", nowMs = 1_000L)
        ring.issueLaunch("nonce-b", nowMs = 2_000L)
        ring.commitAccept("session-next", nowMs = 3_000L)
        assertEquals(
            PendingNonceRing.VerifyResult.BadNonce,
            ring.verifyCandidate("nonce-a", nowMs = 3_100L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.BadNonce,
            ring.verifyCandidate("nonce-b", nowMs = 3_100L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.Accepted,
            ring.verifyCandidate("session-next", nowMs = 3_100L),
        )
        assertEquals(0, ring.pendingCount(nowMs = 3_100L))
    }

    @Test
    fun pendingNonceExpiresAndCapacityEvictsOldest() {
        val ring = PendingNonceRing()
        ring.issueLaunch("old", nowMs = 0L)
        assertEquals(
            PendingNonceRing.VerifyResult.NoPendingNonce,
            ring.verifyCandidate("old", nowMs = PendingNonceRing.PENDING_LAUNCH_NONCE_TTL_MS + 1),
        )
        val capped = PendingNonceRing()
        repeat(PendingNonceRing.MAX_PENDING_LAUNCH_NONCES + 2) { i ->
            capped.issueLaunch("n$i", nowMs = 1_000L + i)
        }
        assertEquals(
            PendingNonceRing.MAX_PENDING_LAUNCH_NONCES,
            capped.pendingCount(nowMs = 2_000L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.BadNonce,
            capped.verifyCandidate("n0", nowMs = 2_000L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.Accepted,
            capped.verifyCandidate(
                "n${PendingNonceRing.MAX_PENDING_LAUNCH_NONCES + 1}",
                nowMs = 2_000L,
            ),
        )
    }

    @Test
    fun nonceRingEncodeLoadRoundTripAndLegacyCompat() {
        val ring = PendingNonceRing()
        ring.loadFrom(encoded = null, legacySingleNonce = "legacy-session", nowMs = 1_000L)
        assertEquals(
            PendingNonceRing.VerifyResult.Accepted,
            ring.verifyCandidate("legacy-session", nowMs = 1_000L),
        )
        ring.issueLaunch("pending-1", nowMs = 1_500L)
        val restored = PendingNonceRing()
        restored.loadFrom(encoded = ring.encode(nowMs = 2_000L), legacySingleNonce = null, nowMs = 2_000L)
        assertEquals(
            PendingNonceRing.VerifyResult.Accepted,
            restored.verifyCandidate("legacy-session", nowMs = 2_000L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.Accepted,
            restored.verifyCandidate("pending-1", nowMs = 2_000L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.BadNonce,
            restored.verifyCandidate("wrong", nowMs = 2_000L),
        )
        assertEquals(
            PendingNonceRing.VerifyResult.BadNonce,
            restored.verifyCandidate(null, nowMs = 2_000L),
        )
    }

    // ---------- 旧进程清理：真杀、不误杀自身 ----------

    @Test
    fun killAndInspectCommandsAnchorCmdlineAndExcludeOwnShell() {
        val paths = MikaHelperCommandFactory.helperDiagnosticPaths("app.nestro")
        val kill = HelperShellCommands.buildKillCommand("app.nestro")
        val inspect = HelperShellCommands.buildInspectCommand("app.nestro", paths)
        for (cmd in listOf(kill, inspect)) {
            // 锚定 cmdline 开头，脚本自身含 MikaHelperMain 字样也不会命中自己。
            assertTrue(cmd, cmd.contains("'/system/bin/app_process '"))
            assertTrue(cmd, cmd.contains("'app.nestro:helper'"))
            // case 模式必须以引号字面量开头（锚定 cmdline 起点），不许以 * 通配开头；
            // 中段 '/system/bin/app_process '*'MikaHelperMain…' 的 * 只跨 classpath 参数，合法。
            assertTrue(cmd, cmd.contains("case \"\$c\" in 'app.nestro:helper'"))
            assertFalse(cmd, cmd.contains("in *"))
            assertFalse(cmd, cmd.contains("*MikaHelperMain"))
            // 排除自身与父 shell。
            assertTrue(cmd, cmd.contains("\"\$\$\""))
            assertTrue(cmd, cmd.contains("\"\$PPID\""))
            // 只认 shell uid。
            assertTrue(cmd, cmd.contains("\"2000\""))
        }
        assertTrue(kill.contains("kill -TERM"))
        assertTrue(kill.contains("kill -KILL"))
        assertTrue(kill.contains("REMAINING:"))
        assertTrue(inspect.contains("---STATUS---"))
    }

    @Test
    fun cleanupOutputParsesCleanAndStuckOutcomes() {
        val clean = parseHelperCleanupOutput("FOUND: 123 456\nREMAINING:\n")
        assertEquals(listOf(123, 456), clean.foundPids)
        assertTrue(clean.verifiedClean)

        val stuck = parseHelperCleanupOutput("FOUND: 123 456\nREMAINING: 456\n")
        assertEquals(listOf(456), stuck.remainingPids)
        assertFalse("旧进程卡住必须判未清净，走人话失败分支", stuck.verifiedClean)

        val none = parseHelperCleanupOutput("FOUND:\nREMAINING:\n")
        assertTrue(none.foundPids.isEmpty())
        assertTrue(none.verifiedClean)
    }

    @Test
    fun helperCmdlineMatchingRejectsShellScriptsAndOtherPackages() {
        fun cmdline(vararg tokens: String) =
            tokens.joinToString("\u0000", postfix = "\u0000").toByteArray(Charsets.UTF_8)

        assertTrue(
            MikaHelperMain.isMatchingHelperCmdline(
                cmdline("app.nestro:helper"),
                "app.nestro",
            ),
        )
        assertTrue(
            MikaHelperMain.isMatchingHelperCmdline(
                cmdline(
                    "/system/bin/app_process",
                    "-Djava.class.path=/data/app/base.apk",
                    "/system/bin",
                    "--nice-name=app.nestro:helper",
                    "app.nestro.phone.virtualdisplay.mika.MikaHelperMain",
                    "app.nestro",
                    "10123",
                ),
                "app.nestro",
            ),
        )
        // 巡检/启动 shell 的整段脚本是一个 token，不能误判为助手。
        assertFalse(
            MikaHelperMain.isMatchingHelperCmdline(
                cmdline("sh", "-c", "for p in /proc/[0-9]*; do case MikaHelperMain app.nestro in x) ;; esac; done"),
                "app.nestro",
            ),
        )
        assertFalse(
            MikaHelperMain.isMatchingHelperCmdline(
                cmdline("app.nestro2:helper"),
                "app.nestro",
            ),
        )
        assertFalse(
            MikaHelperMain.isMatchingHelperCmdline(
                cmdline(
                    "app_process",
                    "app.nestro.phone.virtualdisplay.mika.MikaHelperMain",
                    "com.other.app",
                ),
                "app.nestro",
            ),
        )
    }

    // ---------- 启动命令与诊断路径 ----------

    @Test
    fun launchCommandDetachesLogsToFileAndNeverEmbedsNonce() {
        val paths = MikaHelperCommandFactory.helperDiagnosticPaths("app.nestro")
        val command = MikaHelperCommandFactory.buildLaunchCommand(
            packageName = "app.nestro",
            uid = 10123,
            certPin = "abc123",
            apkPath = "/data/app/base.apk",
            classPath = "/data/app/base.apk:/data/app/split_arm64.apk",
            paths = paths,
        )
        assertTrue(command.contains("setsid"))
        assertTrue(command.contains("-Djava.class.path='/data/app/base.apk:/data/app/split_arm64.apk'"))
        assertTrue(command.contains("export CLASSPATH='/data/app/base.apk:/data/app/split_arm64.apk'"))
        assertTrue(command.contains(paths.statusPath))
        assertTrue(command.contains(paths.logPath))
        assertTrue("助手输出落日志文件不再丢 /dev/null", command.contains(">> \"\$L\" 2>&1"))
        assertTrue(command.contains("stage=shell_spawning"))
        assertTrue(command.contains("LAUNCHED"))
        // 口令只走 stdin 变量，命令文本里不能出现口令值。
        assertTrue(command.contains("printf '%s\\n' \"\$n\""))
    }

    @Test
    fun classPathIncludesBaseAndSplitsWithoutDuplicates() {
        assertEquals(
            "/data/app/base.apk:/data/app/split.apk",
            MikaHelperCommandFactory.buildClassPath(
                "/data/app/base.apk",
                arrayOf("/data/app/split.apk", "/data/app/base.apk", ""),
            ),
        )
        assertEquals(
            "/data/app/base.apk",
            MikaHelperCommandFactory.buildClassPath("/data/app/base.apk", null),
        )
    }

    // ---------- 失败分支分类 ----------

    private fun snapshot(
        alivePids: List<Int> = emptyList(),
        lastStage: String? = null,
        lastDetail: String? = null,
        stagesSeen: List<String> = emptyList(),
        lastPid: Int? = null,
        logTail: String = "",
    ) = HelperRuntimeSnapshot(alivePids, lastPid, lastStage, lastDetail, stagesSeen, logTail)

    @Test
    fun earlyFailureDistinguishesCrashedNotStartedAndRejected() {
        val permanent = setOf("bad_nonce", "stale_apk")

        val crashed = detectEarlyHelperFailure(
            snapshot = snapshot(
                lastStage = "init_failed",
                lastDetail = "NoSuchMethodException:getSystemContext",
                stagesSeen = listOf("main_entered", "init_failed"),
                lastPid = 777,
            ),
            lastRejection = null,
            lastRejectionSeq = 0L,
            initialRejectionSeq = 0L,
            permanentRejections = permanent,
            elapsedMs = 2_000L,
            streamClosedEarly = false,
        )
        assertEquals(ConnectFailureReason.HELPER_CRASHED, crashed?.reason)
        assertTrue(crashed!!.toUserMessage().contains("连接重试"))

        val notStarted = detectEarlyHelperFailure(
            snapshot = snapshot(
                lastStage = "shell_spawning",
                stagesSeen = listOf("shell_spawning"),
            ),
            lastRejection = null,
            lastRejectionSeq = 0L,
            initialRejectionSeq = 0L,
            permanentRejections = permanent,
            elapsedMs = 2_000L,
            streamClosedEarly = false,
        )
        assertEquals(ConnectFailureReason.HELPER_NOT_STARTED, notStarted?.reason)

        val diedAfterMain = detectEarlyHelperFailure(
            snapshot = snapshot(
                lastStage = "stdin_ok",
                stagesSeen = listOf("main_entered", "stdin_ok"),
                lastPid = 888,
            ),
            lastRejection = null,
            lastRejectionSeq = 0L,
            initialRejectionSeq = 0L,
            permanentRejections = permanent,
            elapsedMs = 2_000L,
            streamClosedEarly = false,
        )
        assertEquals(ConnectFailureReason.HELPER_CRASHED, diedAfterMain?.reason)

        val rejected = detectEarlyHelperFailure(
            snapshot = null,
            lastRejection = "stale_apk",
            lastRejectionSeq = 3L,
            initialRejectionSeq = 2L,
            permanentRejections = permanent,
            elapsedMs = 500L,
            streamClosedEarly = false,
        )
        assertEquals(ConnectFailureReason.HELPER_HANDOFF_REJECTED, rejected?.reason)
        assertTrue(rejected!!.toUserMessage().contains("旧安装包"))

        // 陈旧拒收记录（seq 未变）不能误报。
        val stale = detectEarlyHelperFailure(
            snapshot = snapshot(alivePids = listOf(999), lastStage = "service_ok"),
            lastRejection = "stale_apk",
            lastRejectionSeq = 2L,
            initialRejectionSeq = 2L,
            permanentRejections = permanent,
            elapsedMs = 2_000L,
            streamClosedEarly = false,
        )
        assertNull(stale)

        // 还活着冷启动：不许提前判死。
        val booting = detectEarlyHelperFailure(
            snapshot = snapshot(
                alivePids = listOf(999),
                lastStage = "context_ok",
                stagesSeen = listOf("main_entered", "context_ok"),
                lastPid = 999,
            ),
            lastRejection = null,
            lastRejectionSeq = 0L,
            initialRejectionSeq = 0L,
            permanentRejections = permanent,
            elapsedMs = 3_000L,
            streamClosedEarly = false,
        )
        assertNull(booting)
    }

    @Test
    fun timedOutFailureClassifiesBlockedCrashedAndSlowBoot() {
        val blocked = classifyTimedOutHelperFailure(
            snapshot = snapshot(
                alivePids = listOf(999),
                lastStage = "calling_provider",
                stagesSeen = listOf("main_entered", "calling_provider"),
                lastPid = 999,
            ),
            lastRejection = null,
            streamClosedEarly = false,
        )
        assertEquals(ConnectFailureReason.HELPER_HANDOFF_BLOCKED, blocked.reason)
        assertTrue(blocked.toUserMessage().contains("无限制"))

        val slowBoot = classifyTimedOutHelperFailure(
            snapshot = snapshot(
                alivePids = listOf(999),
                lastStage = "service_ok",
                stagesSeen = listOf("main_entered", "service_ok"),
                lastPid = 999,
            ),
            lastRejection = null,
            streamClosedEarly = false,
        )
        assertEquals(ConnectFailureReason.HELPER_ATTACH_TIMEOUT, slowBoot.reason)

        val rejected = classifyTimedOutHelperFailure(
            snapshot = null,
            lastRejection = "bad_nonce",
            streamClosedEarly = false,
        )
        assertEquals(ConnectFailureReason.HELPER_HANDOFF_REJECTED, rejected.reason)

        val notStarted = classifyTimedOutHelperFailure(
            snapshot = null,
            lastRejection = null,
            streamClosedEarly = true,
        )
        assertEquals(ConnectFailureReason.HELPER_NOT_STARTED, notStarted.reason)
    }

    @Test
    fun runtimeSnapshotParsesStagesPidsAndRedactsSecrets() {
        val raw = """
            PID:4242:/system/bin/app_process -Djava.class.path=/data/app/base.apk MikaHelperMain app.nestro
            ---STATUS---
            pid=4242 ts=100 stage=main_entered
            pid=4242 ts=200 stage=calling_provider detail=token=0123456789abcdef0123456789abcdef01234567
            ---LOG---
            some log line
        """.trimIndent()
        val parsed = parseHelperRuntimeSnapshot(raw)
        assertEquals(listOf(4242), parsed.alivePids)
        assertEquals(4242, parsed.lastPid)
        assertEquals("calling_provider", parsed.lastStage)
        assertEquals(listOf("main_entered", "calling_provider"), parsed.stagesSeen)
        assertFalse(parsed.lastDetail.orEmpty().contains("0123456789abcdef"))
        assertTrue(parsed.logTail.contains("some log line"))
    }

    // ---------- 重试自愈策略 ----------

    @Test
    fun handoffBudgetGradesColdStartAndRetry() {
        assertEquals(12_000L, HandoffWaitBudget.handoffTimeoutMs(1))
        assertEquals(15_000L, HandoffWaitBudget.handoffTimeoutMs(2))
        assertEquals(15_000L, HandoffWaitBudget.handoffTimeoutMs(4))
        assertTrue(HandoffWaitBudget.isBootingStage("service_ok"))
        assertFalse(HandoffWaitBudget.isBootingStage("calling_provider"))
        assertTrue(HandoffWaitBudget.isHandoffBlockedStage("calling_provider"))
        assertTrue(HandoffWaitBudget.isHandoffBlockedStage("attach_call_timeout"))
    }

    @Test
    fun retryStopsEarlyOnlyForUnrecoverableHelperStates() {
        fun failure(reason: ConnectFailureReason, detail: String? = null) =
            ConnectFailure(ConnectStage.LAUNCH_HELPER, reason, detail)

        assertTrue(
            ConnectRetryPolicy.shouldStopEarly(
                failure(ConnectFailureReason.HELPER_PROCESS_STUCK),
                attemptNumber = 1,
            ),
        )
        assertTrue(
            ConnectRetryPolicy.shouldStopEarly(
                failure(ConnectFailureReason.HELPER_HANDOFF_REJECTED, "stale_apk"),
                attemptNumber = 1,
            ),
        )
        // 口令不一致、崩溃、没拉起、交接卡住都靠重试自愈，不许早停。
        for (reason in listOf(
            ConnectFailureReason.HELPER_CRASHED,
            ConnectFailureReason.HELPER_NOT_STARTED,
            ConnectFailureReason.HELPER_HANDOFF_BLOCKED,
            ConnectFailureReason.HELPER_ATTACH_TIMEOUT,
        )) {
            assertFalse(reason.name, ConnectRetryPolicy.shouldStopEarly(failure(reason), 1))
        }
        assertFalse(
            ConnectRetryPolicy.shouldStopEarly(
                failure(ConnectFailureReason.HELPER_HANDOFF_REJECTED, "bad_nonce"),
                attemptNumber = 1,
            ),
        )
        val stuckMessage = failure(ConnectFailureReason.HELPER_PROCESS_STUCK).toUserMessage()
        assertTrue(stuckMessage.contains("无线调试"))
        assertTrue(stuckMessage.contains("连接重试"))
    }
}
