package app.nestro.phone

import app.nestro.phone.virtualdisplay.mika.ConnectFailure
import app.nestro.phone.virtualdisplay.mika.ConnectFailureException
import app.nestro.phone.virtualdisplay.mika.ConnectFailureReason
import app.nestro.phone.virtualdisplay.mika.ConnectHostSelector
import app.nestro.phone.virtualdisplay.mika.ConnectRetryPolicy
import app.nestro.phone.virtualdisplay.mika.ConnectStage
import app.nestro.phone.virtualdisplay.mika.MikaProcessRunner
import app.nestro.phone.virtualdisplay.mika.adb.AdbConnectionException
import app.nestro.phone.virtualdisplay.mika.adb.AdbKeyUnreadableException
import app.nestro.phone.virtualdisplay.mika.adb.NsdDiscoveryException
import app.nestro.phone.virtualdisplay.mika.pickMoreInformativeFailure
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 第14轮：连接段结构化结果、重试策略、退避序列、多 host 选择、失败文案与进程排空单测。 */
class ConnectPipelineTest {

    @Test
    fun allFailureReasonsProducePlainChineseMessagesWithoutStackOrCodeTerms() {
        val forbiddenTerms = listOf(
            "Exception",
            "StackTrace",
            "Binder",
            "NsdManager",
            "createSession",
            "activatePhoneAgent",
            "launchHelper",
            "at app.nestro",
        )
        for (reason in ConnectFailureReason.entries) {
            val stage = when (reason) {
                ConnectFailureReason.PORT_NOT_FOUND,
                ConnectFailureReason.NSD_DISCOVERY_ERROR -> ConnectStage.DISCOVER_PORT
                ConnectFailureReason.TCP_CONNECT_FAILED -> ConnectStage.TCP_CONNECT
                ConnectFailureReason.TLS_HANDSHAKE_FAILED,
                ConnectFailureReason.UNAUTHORIZED,
                ConnectFailureReason.KEY_UNREADABLE -> ConnectStage.TLS_HANDSHAKE
                ConnectFailureReason.HELPER_EXEC_FAILED,
                ConnectFailureReason.HELPER_NOT_STARTED,
                ConnectFailureReason.HELPER_CRASHED,
                ConnectFailureReason.HELPER_HANDOFF_BLOCKED,
                ConnectFailureReason.HELPER_HANDOFF_REJECTED,
                ConnectFailureReason.HELPER_ATTACH_TIMEOUT,
                ConnectFailureReason.HELPER_BINDER_STUCK,
                ConnectFailureReason.HELPER_PROCESS_STUCK -> ConnectStage.LAUNCH_HELPER
                ConnectFailureReason.SESSION_NO_HELPER,
                ConnectFailureReason.SESSION_DISPLAY_FAILED,
                ConnectFailureReason.SESSION_TIMEOUT -> ConnectStage.CREATE_SESSION
                ConnectFailureReason.ACTIVATE_NO_SESSION,
                ConnectFailureReason.ACTIVATE_PREFS_FAILED,
                ConnectFailureReason.ACTIVATE_TIMEOUT -> ConnectStage.ACTIVATE
                ConnectFailureReason.TIMED_OUT,
                ConnectFailureReason.UNEXPECTED -> ConnectStage.LAUNCH_HELPER
            }
            val msg = ConnectFailure(stage, reason, detail = "raw debug stack").toUserMessage()
            assertTrue("文案不能为空: $reason", msg.isNotBlank())
            assertTrue("文案应告知已配对不用重输码或下一步: $reason -> $msg", msg.contains("连接重试"))
            forbiddenTerms.forEach { term ->
                assertFalse("文案不得泄漏术语或堆栈 $term: $msg", msg.contains(term))
            }
        }
    }

    @Test
    fun classifyConnectionFailureMapsEveryLayerAccurately() {
        val noPort = AdbPairingNotification.classifyConnectionFailure(
            AdbPairingNotification.STAGE_CONNECT_HELPER,
            IOException("No local wireless-debugging connect port was found"),
        )
        assertEquals(ConnectStage.DISCOVER_PORT, noPort.stage)
        assertEquals(ConnectFailureReason.PORT_NOT_FOUND, noPort.reason)
        assertTrue(noPort.allowManualPort)
        assertTrue(noPort.toUserMessage().contains("IP 地址和端口"))

        val nsdBusy = AdbPairingNotification.classifyConnectionFailure(
            AdbPairingNotification.STAGE_CONNECT_HELPER,
            NsdDiscoveryException(4),
        )
        assertEquals(ConnectStage.DISCOVER_PORT, nsdBusy.stage)
        assertEquals(ConnectFailureReason.NSD_DISCOVERY_ERROR, nsdBusy.reason)
        assertTrue(nsdBusy.allowManualPort)

        val tlsFailed = AdbPairingNotification.classifyConnectionFailure(
            AdbPairingNotification.STAGE_CONNECT_HELPER,
            AdbConnectionException(AdbConnectionException.Reason.TLS_FAILED, "handshake failed"),
        )
        assertEquals(ConnectStage.TLS_HANDSHAKE, tlsFailed.stage)
        assertEquals(ConnectFailureReason.TLS_HANDSHAKE_FAILED, tlsFailed.reason)
        assertTrue(tlsFailed.toUserMessage().contains("安全连接握手"))

        val keyUnreadable = AdbPairingNotification.classifyConnectionFailure(
            AdbPairingNotification.STAGE_CONNECT_HELPER,
            AdbKeyUnreadableException("corrupt"),
        )
        assertEquals(ConnectStage.TLS_HANDSHAKE, keyUnreadable.stage)
        assertEquals(ConnectFailureReason.KEY_UNREADABLE, keyUnreadable.reason)
        assertTrue(keyUnreadable.requiresRepair)

        val structuredHelperFail = ConnectFailure(
            stage = ConnectStage.LAUNCH_HELPER,
            reason = ConnectFailureReason.HELPER_ATTACH_TIMEOUT,
        )
        val unwrapped = AdbPairingNotification.classifyConnectionFailure(
            AdbPairingNotification.STAGE_CONNECT_HELPER,
            IOException("wrapper", ConnectFailureException(structuredHelperFail)),
        )
        assertEquals(ConnectStage.LAUNCH_HELPER, unwrapped.stage)
        assertEquals(ConnectFailureReason.HELPER_ATTACH_TIMEOUT, unwrapped.reason)
        assertTrue(unwrapped.toUserMessage().contains("等待助手回应超时"))
    }

    @Test
    fun backoffGrowsMonotonicallyWithCap() {
        assertEquals(0L, ConnectRetryPolicy.backoffMs(0))
        assertEquals(1_000L, ConnectRetryPolicy.backoffMs(1))
        assertEquals(2_500L, ConnectRetryPolicy.backoffMs(2))
        assertEquals(5_000L, ConnectRetryPolicy.backoffMs(3))
        assertEquals(5_000L, ConnectRetryPolicy.backoffMs(10))
    }

    @Test
    fun retryPolicyRetriesWithBackoffAndSucceedsOnThirdAttempt() = runTest {
        val sleeps = mutableListOf<Long>()
        val plans = mutableListOf<ConnectRetryPolicy.AttemptPlan>()
        val waitingNotified = mutableListOf<Int>()

        val result = ConnectRetryPolicy.execute(
            maxAttempts = 4,
            sleep = { ms -> sleeps += ms },
            onRetryWaiting = { nextAttempt, _, _ -> waitingNotified += nextAttempt },
        ) { plan ->
            plans += plan
            when (plan.attemptNumber) {
                1 -> null to ConnectFailure(ConnectStage.DISCOVER_PORT, ConnectFailureReason.PORT_NOT_FOUND)
                2 -> null to ConnectFailure(ConnectStage.LAUNCH_HELPER, ConnectFailureReason.HELPER_ATTACH_TIMEOUT)
                else -> "connected-session" to null
            }
        }

        assertEquals("connected-session", result.value)
        assertNull(result.failure)
        assertEquals(3, result.attemptsUsed)
        assertEquals(listOf(1_000L, 2_500L), sleeps)
        assertEquals(listOf(2, 3), waitingNotified)
        assertFalse(plans[0].forceGlobalDiscovery)
        assertFalse(plans[0].forceRestartHelper)
        assertTrue(plans[1].forceGlobalDiscovery)
        assertTrue(plans[1].forceRestartHelper)
        assertTrue(plans[2].forceGlobalDiscovery)
        assertTrue(plans[2].forceRestartHelper)
    }

    @Test
    fun retryPolicyEnforcesMaxAttemptsAndStopsEarlyOnUnrecoverableKeyErrors() = runTest {
        val exhaustedSleeps = mutableListOf<Long>()
        val exhausted = ConnectRetryPolicy.execute<String>(
            maxAttempts = 4,
            sleep = { ms -> exhaustedSleeps += ms },
        ) { plan ->
            null to ConnectFailure(
                ConnectStage.CREATE_SESSION,
                ConnectFailureReason.SESSION_DISPLAY_FAILED,
                detail = "attempt-${plan.attemptNumber}",
            )
        }
        assertNull(exhausted.value)
        assertEquals(4, exhausted.attemptsUsed)
        assertEquals(ConnectFailureReason.SESSION_DISPLAY_FAILED, exhausted.failure?.reason)
        assertEquals(listOf(1_000L, 2_500L, 5_000L), exhaustedSleeps)

        val keyErrorSleeps = mutableListOf<Long>()
        val keyError = ConnectRetryPolicy.execute<String>(
            maxAttempts = 4,
            sleep = { ms -> keyErrorSleeps += ms },
        ) {
            null to ConnectFailure(ConnectStage.TLS_HANDSHAKE, ConnectFailureReason.KEY_UNREADABLE)
        }
        assertEquals(1, keyError.attemptsUsed)
        assertTrue(keyErrorSleeps.isEmpty())

        val unauthorizedSleeps = mutableListOf<Long>()
        val unauthorized = ConnectRetryPolicy.execute<String>(
            maxAttempts = 4,
            sleep = { ms -> unauthorizedSleeps += ms },
        ) {
            null to ConnectFailure(ConnectStage.TLS_HANDSHAKE, ConnectFailureReason.UNAUTHORIZED)
        }
        assertEquals(2, unauthorized.attemptsUsed)
        assertEquals(listOf(1_000L), unauthorizedSleeps)
    }

    @Test
    fun hostSelectorOrdersLocalHostsAndRejectsNeighborLanAddresses() {
        val ownTunnel = InetAddress.getByName("172.19.0.1")
        val ownWifi = InetAddress.getByName("192.168.1.23")
        val neighborPhone = InetAddress.getByName("192.168.1.88")

        val candidates = ConnectHostSelector.buildConnectHostCandidates(
            resolvedHosts = listOf(neighborPhone, ownTunnel),
            localAddresses = listOf(ownTunnel, ownWifi),
            maxHosts = 5,
        )

        assertEquals(listOf("127.0.0.1", "172.19.0.1", "::1", "192.168.1.23"), candidates)
        assertFalse("不得尝试非本机网卡的邻居设备 IP", "192.168.1.88" in candidates)
    }

    @Test
    fun deepestFailureTakesPrecedenceOverTrailingPortConnectRefusal() {
        val helperTimeout = ConnectFailure(ConnectStage.LAUNCH_HELPER, ConnectFailureReason.HELPER_ATTACH_TIMEOUT)
        val trailingRefused = ConnectFailure(ConnectStage.TCP_CONNECT, ConnectFailureReason.TCP_CONNECT_FAILED)
        val picked = pickMoreInformativeFailure(helperTimeout, trailingRefused)
        assertEquals(helperTimeout, picked)

        val unauthorized = ConnectFailure(ConnectStage.TLS_HANDSHAKE, ConnectFailureReason.UNAUTHORIZED)
        assertEquals(unauthorized, pickMoreInformativeFailure(trailingRefused, unauthorized))
    }

    @Test
    fun boundedProcessRunnerDrainsLargeOutputAndKillsHungProcess() {
        val largePayload = ("line-of-output-0123456789\n").repeat(6_000) // > 150 KB
        val fastProcess = FakeProcess(
            stdoutBytes = largePayload.toByteArray(Charsets.UTF_8),
            exitsImmediately = true,
            exitCodeValue = 0,
        )
        val fastResult = MikaProcessRunner.runBounded(fastProcess, timeoutMs = 2_000L, maxOutputChars = 2_000)
        assertEquals(0, fastResult.exitCode)
        assertEquals(2_000, fastResult.output.length)

        val hungProcess = FakeProcess(
            stdoutBytes = ByteArray(0),
            exitsImmediately = false,
            exitCodeValue = 0,
        )
        val hungResult = MikaProcessRunner.runBounded(hungProcess, timeoutMs = 50L)
        assertNull(hungResult.exitCode)
        assertTrue("超时必须强杀子进程防止挂死", hungProcess.forciblyDestroyed.get())
    }

    private class FakeProcess(
        stdoutBytes: ByteArray,
        private val exitsImmediately: Boolean,
        private val exitCodeValue: Int,
    ) : java.lang.Process() {
        val forciblyDestroyed = AtomicBoolean(false)
        private val stdout = ByteArrayInputStream(stdoutBytes)
        private val stderr = ByteArrayInputStream(ByteArray(0))
        private val stdin = ByteArrayOutputStream()

        override fun getOutputStream(): OutputStream = stdin
        override fun getInputStream(): InputStream = if (exitsImmediately) stdout else BlockingInputStream(forciblyDestroyed)
        override fun getErrorStream(): InputStream = stderr
        override fun waitFor(): Int = exitCodeValue
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            if (!exitsImmediately) Thread.sleep(unit.toMillis(timeout).coerceAtMost(80L))
            return exitsImmediately
        }
        override fun exitValue(): Int = exitCodeValue
        override fun destroy() { forciblyDestroyed.set(true) }
        override fun destroyForcibly(): java.lang.Process {
            forciblyDestroyed.set(true)
            return this
        }
    }

    private class BlockingInputStream(private val released: AtomicBoolean) : InputStream() {
        override fun read(): Int {
            while (!released.get()) {
                Thread.sleep(10L)
            }
            return -1
        }
    }
}
