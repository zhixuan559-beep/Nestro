package app.nestro.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.nestro.phone.virtualdisplay.mika.ConnectFailure
import app.nestro.phone.virtualdisplay.mika.ConnectFailureReason
import app.nestro.phone.virtualdisplay.mika.ConnectOutcome
import app.nestro.phone.virtualdisplay.mika.ConnectRetryPolicy
import app.nestro.phone.virtualdisplay.mika.ConnectStage
import app.nestro.ui.PhoneAgentPage
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 第14轮：连接段各失败分支（端口未发现、TLS 握手失败、助手拉起失败、createSession 失败、activate 失败）、
 * 多策略自动重试成功、StateFlow 同步以及手动连接端口入口校验的仪器化断言。
 */
class ConnectChainInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val uiAutomation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    private fun grantNotificationsIfSupported() {
        if (Build.VERSION.SDK_INT >= 33) {
            uiAutomation.grantRuntimePermission(
                context.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
        }
    }

    private fun submitCodeIntent(code: String = "123456", port: Int = 37123): Intent {
        val intent = Intent(context, AdbPairingService::class.java)
            .setAction(AdbPairingNotification.ACTION_SUBMIT_CODE)
            .putExtra(AdbPairingNotification.EXTRA_PORT, port)
        val remoteInput = RemoteInput.Builder(AdbPairingNotification.REMOTE_INPUT_KEY).build()
        val results = Bundle().apply { putCharSequence(AdbPairingNotification.REMOTE_INPUT_KEY, code) }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, results)
        return intent
    }

    private fun shortTimeouts() = AdbPairingService.PairingTimeouts(
        discoveryMs = 200L,
        pairMs = 500L,
        connectHelperMs = 500L,
        createSessionMs = 500L,
        activateMs = 500L,
        totalChainMs = 3_000L,
    )

    @Before
    fun setUp() {
        AdbPairingState.reset(context)
        NotificationManagerCompat.from(context).cancel(AdbPairingNotification.NOTIFICATION_ID_RESULT)
    }

    @After
    fun tearDown() {
        AdbPairingService.testBackend = null
        AdbPairingService.testTimeouts = null
        AdbPairingWatchdogService.testDiscoveryStarter = null
        AdbPairingWatchdogService.stop(context)
        runCatching { context.stopService(Intent(context, AdbPairingService::class.java)) }
        waitUntil("看门服务应停止") { !AdbPairingWatchdogService.isRunning }
        AdbPairingState.reset(context)
        val manager = NotificationManagerCompat.from(context)
        manager.cancel(AdbPairingNotification.NOTIFICATION_ID_ENTRY)
        manager.cancel(AdbPairingNotification.NOTIFICATION_ID_PROGRESS)
        manager.cancel(AdbPairingNotification.NOTIFICATION_ID_RESULT)
    }

    @Test(timeout = 60_000)
    fun portNotFoundFailureExplainsReasonKeepsPairedAndAutoExpandsManualConnectPort() {
        grantNotificationsIfSupported()
        AdbPairingService.testTimeouts = shortTimeouts()
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) = Unit
            override suspend fun connectHelper() = false
            override suspend fun connectHelperResult() = ConnectOutcome.Failure(
                ConnectFailure(ConnectStage.DISCOVER_PORT, ConnectFailureReason.PORT_NOT_FOUND)
            )
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) = Unit
            override suspend fun activatePhoneAgent() = true
        }

        ContextCompat.startForegroundService(context, submitCodeIntent())

        val (title, text) = awaitResultNotification()
        assertTrue(title.contains("已配对") && title.contains("连接没完成"))
        assertTrue("应说明没找到连接端口: $text", text.contains("没找到无线调试连接端口"))
        assertTrue("应提示查看无线调试页 IP 地址和端口: $text", text.contains("IP 地址和端口"))
        assertTrue(AdbPairingState.isPaired(context))
        AdbPairingState.reloadFromPrefsForTest(context)
        assertTrue("重启后仍保留已配对状态", AdbPairingState.isPaired(context))
        assertEquals(ConnectStage.DISCOVER_PORT.id, AdbPairingState.snapshot.value.failedStage)

        composeRule.setContent {
            PhoneAgentPage(
                context = context,
                onBack = {},
                detectState = { PairingDeviceState(developerOptionsEnabled = true, wirelessDebuggingEnabled = true) },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("没找到无线调试连接端口", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("去系统设置 › 开发者选项 › 无线调试页面查看「IP 地址和端口」", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("连接端口").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("用此端口连接").performScrollTo().assertIsDisplayed()
    }

    @Test(timeout = 60_000)
    fun tlsHandshakeFailureExplainsReasonAndPreservesPairedState() {
        grantNotificationsIfSupported()
        AdbPairingService.testTimeouts = shortTimeouts()
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) = Unit
            override suspend fun connectHelper() = false
            override suspend fun connectHelperResult() = ConnectOutcome.Failure(
                ConnectFailure(ConnectStage.TLS_HANDSHAKE, ConnectFailureReason.TLS_HANDSHAKE_FAILED)
            )
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) = Unit
            override suspend fun activatePhoneAgent() = true
        }

        ContextCompat.startForegroundService(context, submitCodeIntent())

        val (title, text) = awaitResultNotification()
        assertTrue(title.contains("已配对") && title.contains("连接没完成"))
        assertTrue("应说明安全连接握手失败: $text", text.contains("安全连接握手"))
        assertTrue(AdbPairingState.isPaired(context))
        assertEquals(ConnectStage.TLS_HANDSHAKE.id, AdbPairingState.snapshot.value.failedStage)
    }

    @Test(timeout = 60_000)
    fun helperLaunchFailureExplainsReasonAndPreservesPairedState() {
        grantNotificationsIfSupported()
        AdbPairingService.testTimeouts = shortTimeouts()
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) = Unit
            override suspend fun connectHelper() = false
            override suspend fun connectHelperResult() = ConnectOutcome.Failure(
                ConnectFailure(ConnectStage.LAUNCH_HELPER, ConnectFailureReason.HELPER_ATTACH_TIMEOUT)
            )
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) = Unit
            override suspend fun activatePhoneAgent() = true
        }

        ContextCompat.startForegroundService(context, submitCodeIntent())

        val (title, text) = awaitResultNotification()
        assertTrue(title.contains("已配对") && title.contains("连接没完成"))
        assertTrue("应说明助手拉起/回应超时: $text", text.contains("等待助手回应超时"))
        assertTrue(AdbPairingState.isPaired(context))
        assertEquals(ConnectStage.LAUNCH_HELPER.id, AdbPairingState.snapshot.value.failedStage)
    }

    @Test(timeout = 60_000)
    fun createSessionFailureExplainsReasonAndPreservesPairedState() {
        grantNotificationsIfSupported()
        AdbPairingService.testTimeouts = shortTimeouts()
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) = Unit
            override suspend fun connectHelper() = true
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) = Unit
            override suspend fun createSessionResult(width: Int, height: Int, densityDpi: Int) =
                ConnectOutcome.Failure(
                    ConnectFailure(ConnectStage.CREATE_SESSION, ConnectFailureReason.SESSION_DISPLAY_FAILED)
                )
            override suspend fun activatePhoneAgent() = true
        }

        ContextCompat.startForegroundService(context, submitCodeIntent())

        val (title, text) = awaitResultNotification()
        assertTrue(title.contains("已配对") && title.contains("连接没完成"))
        assertTrue("应说明创建虚拟屏失败: $text", text.contains("创建虚拟屏失败"))
        assertTrue(AdbPairingState.isPaired(context))
        assertEquals(ConnectStage.CREATE_SESSION.id, AdbPairingState.snapshot.value.failedStage)
    }

    @Test(timeout = 60_000)
    fun activateFailureExplainsReasonAndPreservesPairedState() {
        grantNotificationsIfSupported()
        AdbPairingService.testTimeouts = shortTimeouts()
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) = Unit
            override suspend fun connectHelper() = true
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) = Unit
            override suspend fun activatePhoneAgent() = false
        }

        ContextCompat.startForegroundService(context, submitCodeIntent())

        val (title, text) = awaitResultNotification()
        assertTrue(title.contains("已配对") && title.contains("连接没完成"))
        assertTrue("应说明激活手机控制失败: $text", text.contains("激活手机控制失败"))
        assertTrue(AdbPairingState.isPaired(context))
        assertEquals(ConnectStage.ACTIVATE.id, AdbPairingState.snapshot.value.failedStage)
    }

    @Test(timeout = 60_000)
    fun manualConnectPortValidatesRangeAndEntersConnectPath() {
        val failure = ConnectFailure(ConnectStage.DISCOVER_PORT, ConnectFailureReason.PORT_NOT_FOUND)
        AdbPairingState.markConnectionFailed(
            context,
            failure.stage.id,
            failure.toUserMessage(),
            failure.reason.name,
        )
        val submittedPorts = CopyOnWriteArrayList<Int?>()

        composeRule.setContent {
            PhoneAgentPage(
                context = context,
                onBack = {},
                detectState = { PairingDeviceState(developerOptionsEnabled = true, wirelessDebuggingEnabled = true) },
                onReconnectRetryWithPort = { port -> submittedPorts += port },
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("连接端口").performScrollTo().performTextInput("0")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 到 65535", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("用此端口连接").performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithText("连接端口").performScrollTo().performTextReplacement("70000")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 到 65535", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("用此端口连接").performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithText("连接端口").performScrollTo().performTextReplacement("41234")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("用此端口连接").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(41234), submittedPorts.toList())
    }

    @Test(timeout = 60_000)
    fun retryShowsAttemptProgressThenTransitionsToConnectedState() {
        val initialFailure = ConnectFailure(ConnectStage.LAUNCH_HELPER, ConnectFailureReason.HELPER_ATTACH_TIMEOUT)
        AdbPairingState.markConnectionFailed(
            context,
            initialFailure.stage.id,
            initialFailure.toUserMessage(),
            initialFailure.reason.name,
        )
        val attempts = AtomicInteger(0)
        val completed = AtomicBoolean(false)
        val retryOutcome = java.util.concurrent.atomic.AtomicReference<Boolean?>(null)

        composeRule.setContent {
            PhoneAgentPage(
                context = context,
                onBack = {},
                detectState = { PairingDeviceState(developerOptionsEnabled = true, wirelessDebuggingEnabled = true) },
                onReconnectRetryWithPort = { _ ->
                    val outcome = ConnectRetryPolicy.execute(
                        maxAttempts = 3,
                        backoffDelayMs = { 30L },
                        sleep = { ms -> delay(ms) },
                    ) { plan ->
                        attempts.set(plan.attemptNumber)
                        AdbPairingState.markInProgress(
                            stageMessage = "第 ${plan.attemptNumber}/${plan.totalAttempts} 次：正在连接无线调试助手…",
                            attempt = plan.attemptNumber,
                            maxAttempts = plan.totalAttempts,
                        )
                        delay(40L)
                        if (plan.attemptNumber < 3) {
                            null to ConnectFailure(ConnectStage.DISCOVER_PORT, ConnectFailureReason.PORT_NOT_FOUND)
                        } else {
                            AdbPairingState.markConnected(context)
                            true to null
                        }
                    }
                    retryOutcome.set(outcome.value)
                    completed.set(true)
                },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("连接重试").performScrollTo().performClick()

        // hook 里的 delay/退避跑在组合作用域上，受 Compose 主时钟驱动：
        // 必须用 composeRule.waitUntil 推进时钟等待，裸 SystemClock.sleep 不推进时钟，
        // 协程会永远卡在第一次 delay 上（CI #2224 超时根因）。
        composeRule.waitUntil(timeoutMillis = 20_000L) {
            completed.get() && attempts.get() == 3 && !AdbPairingState.snapshot.value.inProgress
        }
        composeRule.waitForIdle()
        assertTrue("重试应自动推进到第 3 次并成功", retryOutcome.get() == true)

        assertTrue(AdbPairingState.isPaired(context))
        assertNull(AdbPairingState.snapshot.value.lastError)
        assertNull(AdbPairingState.snapshot.value.failedStage)
        composeRule.onNodeWithText("已就绪，可以直接派活").performScrollTo().assertIsDisplayed()
    }

    @Test(timeout = 60_000)
    fun foregroundServiceWithUnexpectedActionStillEntersForegroundAndStops() {
        grantNotificationsIfSupported()
        // 以 startForegroundService 启动但 action 不对：服务必须先 startForeground 再早退，
        // 否则 5 秒义务无人满足，系统以 RemoteServiceException 崩掉整个进程（CI #2224）。
        ContextCompat.startForegroundService(
            context,
            Intent(context, AdbPairingService::class.java).setAction("app.nestro.action.UNEXPECTED"),
        )
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("异常 action 时进度通知应被清理、服务自停") {
            manager.activeNotifications.none {
                it.id == AdbPairingNotification.NOTIFICATION_ID_PROGRESS
            }
        }
        // 跨过 5 秒义务窗口：进程还活着即证明义务已满足。
        SystemClock.sleep(5_500L)
        assertTrue(true)
    }

    private fun awaitResultNotification(): Pair<String, String> {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("应发出连接结果通知 4103") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
        }
        val notif = manager.activeNotifications
            .first { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
            .notification
        val title = notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        return title to text
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(100L)
        }
        assertTrue(message, condition())
    }
}
