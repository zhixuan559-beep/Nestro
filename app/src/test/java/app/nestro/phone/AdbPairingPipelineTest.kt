package app.nestro.phone

import app.nestro.phone.virtualdisplay.mika.adb.AdbConnectionException
import app.nestro.phone.virtualdisplay.mika.adb.AdbIdentity
import app.nestro.phone.virtualdisplay.mika.adb.AdbPairing
import app.nestro.phone.virtualdisplay.mika.adb.AdbPairingException
import app.nestro.phone.virtualdisplay.mika.adb.AdbTls
import app.nestro.phone.virtualdisplay.mika.adb.KeyingMaterialExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference

/** 第13轮：配对下游失败文案、阶段超时分类、以及 socket 超时/取消关闭不挂死的 JVM 单测。 */
class AdbPairingPipelineTest {

    @Test
    fun humanizePairingFailureExplainsStepAndNextAction() {
        val discoverTimeout = AdbPairingNotification.humanizePairingFailure(
            AdbPairingNotification.STAGE_DISCOVER_PORT,
            StepTimeoutException(AdbPairingNotification.STAGE_DISCOVER_PORT),
        )
        assertTrue(discoverTimeout.contains("查找配对端口超时"))
        assertTrue(discoverTimeout.contains("使用配对码配对设备"))

        val pairTimeout = AdbPairingNotification.humanizePairingFailure(
            AdbPairingNotification.STAGE_PAIR,
            StepTimeoutException(AdbPairingNotification.STAGE_PAIR),
        )
        assertTrue(pairTimeout.contains("配对请求超时"))
        assertTrue(pairTimeout.contains("新码"))

        val wrongCode = AdbPairingNotification.humanizePairingFailure(
            AdbPairingNotification.STAGE_PAIR,
            AdbPairingException(AdbPairingException.Reason.WRONG_CODE, "wrong"),
        )
        assertTrue(wrongCode.contains("配对码不对"))
    }

    @Test
    fun humanizeConnectionFailurePointsToExactStageAndRetryWithoutCode() {
        val connectTimeout = AdbPairingNotification.humanizeConnectionFailure(
            AdbPairingNotification.STAGE_CONNECT_HELPER,
            StepTimeoutException(AdbPairingNotification.STAGE_CONNECT_HELPER),
        )
        assertTrue(connectTimeout.contains("连接无线调试助手超时"))
        assertTrue(connectTimeout.contains("连接重试"))
        assertTrue(connectTimeout.contains("不用再输码"))

        val sessionTimeout = AdbPairingNotification.humanizeConnectionFailure(
            AdbPairingNotification.STAGE_CREATE_SESSION,
            StepTimeoutException(AdbPairingNotification.STAGE_CREATE_SESSION),
        )
        assertTrue(sessionTimeout.contains("创建虚拟屏超时"))
        assertTrue(sessionTimeout.contains("连接重试"))

        val activateTimeout = AdbPairingNotification.humanizeConnectionFailure(
            AdbPairingNotification.STAGE_ACTIVATE,
            StepTimeoutException(AdbPairingNotification.STAGE_ACTIVATE),
        )
        assertTrue(activateTimeout.contains("激活手机控制超时"))
        assertTrue(activateTimeout.contains("连接重试"))

        val unauthorized = AdbPairingNotification.humanizeConnectionFailure(
            AdbPairingNotification.STAGE_CONNECT_HELPER,
            java.io.IOException("wrapped", AdbConnectionException(AdbConnectionException.Reason.UNAUTHORIZED, "rejected")),
        )
        assertTrue(unauthorized.contains("重新配对"))
        assertTrue(unauthorized.contains("连接重试"))
    }

    @Test
    fun shortServiceChainBudgetIsStrictlyUnderThreeMinuteOsCeiling() {
        val defaults = AdbPairingService.PairingTimeouts()
        assertTrue("整链总时限必须小于 shortService 3 分钟 (180_000ms)", defaults.totalChainMs < 150_000L)
        assertTrue(defaults.pairMs in 1_000L..30_000L)
        assertTrue(defaults.connectHelperMs in 1_000L..30_000L)
        assertTrue(defaults.createSessionMs in 1_000L..30_000L)
        assertTrue(defaults.activateMs in 1_000L..15_000L)
    }

    @Test
    fun pairingAgainstSilentServerTimesOutFastAndInvokesSocketHook() {
        val server = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val port = server.localPort
        val openedSocket = AtomicReference<Closeable?>(null)
        val acceptThread = Thread {
            runCatching {
                server.accept().use {
                    // 故意不完成 TLS 握手，模拟假死端口。
                    Thread.sleep(2_000L)
                }
            }
        }.apply { start() }
        try {
            val tls = AdbTls(
                AdbIdentity.generate("test-timeout"),
                KeyingMaterialExporter { _, _, _ -> ByteArray(64) },
            )
            val err = assertThrows(AdbPairingException::class.java) {
                AdbPairing(tls).pair(
                    host = "127.0.0.1",
                    port = port,
                    code = "123456",
                    timeoutMs = 200,
                    onSocketOpened = { openedSocket.set(it) },
                )
            }
            assertNotNull("应在连接前登记 socket 以便取消时立刻关闭", openedSocket.get())
            assertEquals(AdbPairingException.Reason.CONNECT_FAILED, err.reason)
        } finally {
            runCatching { server.close() }
            acceptThread.join(3_000L)
        }
    }
}
