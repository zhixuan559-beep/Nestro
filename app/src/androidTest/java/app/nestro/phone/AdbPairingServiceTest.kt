package app.nestro.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.nestro.phone.virtualdisplay.mika.adb.AdbPairingException
import app.nestro.ui.PhoneAgentPage
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 第13轮：输码后的完整下游链（pair -> connectHelper -> createSession -> activate -> 结果通知 -> 状态持久化 -> 重试入口）
 * 仪器化端到端模拟测试。使用可注入的假 backend 与短超时，不真等几十秒。
 */
class AdbPairingServiceTest {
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

    private fun submitCodeIntent(code: String, port: Int = 37123): Intent {
        val intent = Intent(context, AdbPairingService::class.java)
            .setAction(AdbPairingNotification.ACTION_SUBMIT_CODE)
            .putExtra(AdbPairingNotification.EXTRA_PORT, port)
        val remoteInput = RemoteInput.Builder(AdbPairingNotification.REMOTE_INPUT_KEY).build()
        val results = Bundle().apply { putCharSequence(AdbPairingNotification.REMOTE_INPUT_KEY, code) }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, results)
        return intent
    }

    @Before
    fun setUp() {
        // 已配对状态已持久化：每例开跑前清干净，不吃上一例/其它测试留下的状态。
        AdbPairingState.reset(context)
        NotificationManagerCompat.from(context)
            .cancel(AdbPairingNotification.NOTIFICATION_ID_RESULT)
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
    fun submitCodePairsAndConnectsAndPostsSuccessResultNotification() {
        grantNotificationsIfSupported()
        val steps = mutableListOf<String>()
        AdbPairingService.testTimeouts = AdbPairingService.PairingTimeouts(
            discoveryMs = 200L,
            pairMs = 500L,
            connectHelperMs = 500L,
            createSessionMs = 500L,
            activateMs = 500L,
            totalChainMs = 3_000L,
        )
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) {
                steps += "pair:$port:$code"
            }
            override suspend fun connectHelper(): Boolean {
                steps += "connect"
                return true
            }
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) {
                steps += "session"
            }
            override suspend fun activatePhoneAgent(): Boolean {
                steps += "activate"
                return true
            }
        }

        AdbPairingNotification.postCodeEntryNotification(context, 37123)
        ContextCompat.startForegroundService(context, submitCodeIntent("123456", 37123))

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("应发出配对成功结果通知 4103") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
        }
        val resultNotif = manager.activeNotifications
            .first { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
            .notification
        val title = resultNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = resultNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("成功通知标题应包含配对成功: $title", title.contains("配对成功"))
        assertTrue("成功通知正文应说明已连接: $text", text.contains("已连接"))
        // cancel 是系统侧异步的：等它真撤掉再断言，不与通知服务赛跑。
        waitUntil("配对成功后 4101 输码通知必须撤掉") {
            manager.activeNotifications.none { it.id == AdbPairingNotification.NOTIFICATION_ID_ENTRY }
        }
        assertEquals(listOf("pair:37123:123456", "connect", "session", "activate"), steps)
        assertTrue("配对后内存状态应为已配对", AdbPairingState.isPaired(context))
        AdbPairingState.reloadFromPrefsForTest(context)
        assertTrue("模拟重启后持久化已配对状态不得丢失", AdbPairingState.isPaired(context))
    }

    @Test(timeout = 60_000)
    fun pairSuccessButConnectHangsTimesOutKeepsPairedShowsRetryAndPostsFailureResult() {
        grantNotificationsIfSupported()
        val connectAttempts = AtomicInteger(0)
        AdbPairingService.testTimeouts = AdbPairingService.PairingTimeouts(
            discoveryMs = 200L,
            pairMs = 400L,
            connectHelperMs = 250L,
            createSessionMs = 250L,
            activateMs = 250L,
            totalChainMs = 2_000L,
        )
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) = Unit
            override suspend fun connectHelper(): Boolean {
                connectAttempts.incrementAndGet()
                delay(30_000L) // 模拟助手建连挂死
                return true
            }
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) = Unit
            override suspend fun activatePhoneAgent(): Boolean = true
        }

        ContextCompat.startForegroundService(context, submitCodeIntent("123456", 37123))

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("连接挂死超时后应发出失败结果通知 4103") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
        }
        val resultNotif = manager.activeNotifications
            .first { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
            .notification
        val title = resultNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = resultNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertNotNull(resultNotif)
        assertTrue("结果通知标题应表明已配对但连接没完成: $title", title.contains("已配对") && title.contains("连接没完成"))
        assertTrue("结果通知应说明卡在连接助手且告知点连接重试: $text", text.contains("连接无线调试助手超时") && text.contains("连接重试"))
        assertTrue("配对已成功，超时后状态仍必须保持已配对", AdbPairingState.isPaired(context))

        // 模拟重启恢复：从 SharedPreferences 重读仍然保留已配对。
        AdbPairingState.reloadFromPrefsForTest(context)
        assertTrue("重启后仍应保留已配对状态", AdbPairingState.isPaired(context))

        val retried = AtomicBoolean(false)
        composeRule.setContent {
            PhoneAgentPage(
                context = context,
                onBack = {},
                detectState = { PairingDeviceState(developerOptionsEnabled = true, wirelessDebuggingEnabled = true) },
                onReconnectRetry = { retried.set(true) },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("已配对，助手尚未连接", substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("还没配对", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("连接重试").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue("点击连接重试应直接重连而不要求重输配对码", retried.get())
    }

    @Test(timeout = 60_000)
    fun pairFailurePostsFailureResultNotificationAndRemainsUnpaired() {
        grantNotificationsIfSupported()
        AdbPairingService.testTimeouts = AdbPairingService.PairingTimeouts(
            discoveryMs = 200L,
            pairMs = 400L,
            connectHelperMs = 400L,
            createSessionMs = 400L,
            activateMs = 400L,
            totalChainMs = 2_000L,
        )
        AdbPairingService.testBackend = object : AdbPairingService.PairingBackend {
            override suspend fun findPairingPorts(timeoutMs: Long) = listOf(37123)
            override suspend fun pair(port: Int, code: String) {
                throw AdbPairingException(AdbPairingException.Reason.WRONG_CODE, "wrong pairing code")
            }
            override suspend fun connectHelper(): Boolean = true
            override suspend fun createSession(width: Int, height: Int, densityDpi: Int) = Unit
            override suspend fun activatePhoneAgent(): Boolean = true
        }

        ContextCompat.startForegroundService(context, submitCodeIntent("999999", 37123))

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("配对失败应发出结果通知 4103") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
        }
        val resultNotif = manager.activeNotifications
            .first { it.id == AdbPairingNotification.NOTIFICATION_ID_RESULT }
            .notification
        val title = resultNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = resultNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("失败通知标题应明确未配对成功: $title", title.contains("配对没成功"))
        assertTrue("失败通知正文应说清原因与下一步: $text", text.contains("配对码不对"))
        assertFalse("配对失败后状态仍应未配对", AdbPairingState.isPaired(context))
        AdbPairingState.reloadFromPrefsForTest(context)
        assertFalse("持久化状态也应保持未配对", AdbPairingState.isPaired(context))
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        assertTrue(message, condition())
    }
}
