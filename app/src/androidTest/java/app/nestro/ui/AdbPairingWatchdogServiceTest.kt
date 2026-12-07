package app.nestro.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.net.nsd.NsdManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.nestro.phone.AdbPairingNotification
import app.nestro.phone.AdbPairingState
import app.nestro.phone.AdbPairingWatchdogService
import app.nestro.phone.PairingDeviceState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 第 10 轮：配对看门服务仪器化断言（2026-12-07 真机回归第 9 轮，命门）。
 * 第 9 轮全绿却真机发不出通知，是因为测试注入假状态绕过了真实发现路径；
 * 本类断言真实链路：服务启动 → 后台发现端口 → 服务发输码通知；
 * 以及跳转前先要通知权限、未授权不跳转。
 */
class AdbPairingWatchdogServiceTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val uiAutomation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    // POST_NOTIFICATIONS 是 Android 13+ 运行时权限；CI 模拟器 API 30 上该权限不存在，
    // grant/revoke 会抛 SecurityException: Unknown permission，低版本直接跳过
    // （该系统通知默认可发，与生产 notificationsEnabled 的 SDK<33 分支一致）。
    private fun grantNotificationsIfSupported() {
        if (Build.VERSION.SDK_INT >= 33) {
            uiAutomation.grantRuntimePermission(
                context.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
        }
    }

    private fun revokeNotificationsIfSupported() {
        if (Build.VERSION.SDK_INT >= 33) {
            uiAutomation.revokeRuntimePermission(
                context.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
        }
    }

    @After
    fun tearDown() {
        AdbPairingWatchdogService.testDiscoveryStarter = null
        AdbPairingWatchdogService.stop(context)
        // stop 是异步的：等服务真停了再放行下一用例，不许带着半死服务进下一轮 start
        // （CI #2180：上一轮服务未停净又 startForegroundService，义务未满足崩进程）。
        waitUntil("看门服务应已停止") { !AdbPairingWatchdogService.isRunning }
        AdbPairingState.paired = false
        AdbPairingState.discoveredPort = null
        AdbPairingNotification.cancelCodeEntry(context)
    }

    @Test(timeout = 120_000)
    fun watchdogDiscoversPortInBackgroundAndPostsCodeEntryNotification() {
        grantNotificationsIfSupported()
        // 喂一个假配对端口，模拟用户在系统设置里开着配对弹窗（应用已退后台的场景）。
        // 第十一轮：长驻单次发现——启动次数必须恒为 1，不许每约 4 秒重启撞限流。
        val discoveryStarts = java.util.concurrent.atomic.AtomicInteger(0)
        AdbPairingWatchdogService.testDiscoveryStarter = { onPorts, _ ->
            discoveryStarts.incrementAndGet()
            onPorts(listOf(23456))
            AutoCloseable { }
        }

        AdbPairingWatchdogService.start(context)

        // 服务在跳转前已启动（页面点「打开配对页」那一刻调用 start）。
        waitUntil("看门服务应已启动") { AdbPairingWatchdogService.isRunning }
        // 输码通知由服务发出（通知栏里出现带 RemoteInput 的那条，id=4101）。
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("服务应发出输码通知") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_ENTRY }
        }
        // 正在等配对页的前台通知也在（id=4100）。
        assertTrue(
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_SEARCHING }
        )
        // 等超过旧实现的重启周期，发现仍只启动过一次。
        Thread.sleep(5_000)
        assertTrue(
            "长驻发现只应启动一次，实际 ${discoveryStarts.get()} 次",
            discoveryStarts.get() == 1
        )
    }

    @Test(timeout = 120_000)
    fun openPairingPageRequestsNotificationPermissionBeforeJumping() {
        revokeNotificationsIfSupported()
        var permissionCallback: ((Boolean) -> Unit)? = null
        var jumped = false
        composeRule.setContent {
            PhoneAgentPage(
                context,
                {},
                detectState = {
                    PairingDeviceState(
                        developerOptionsEnabled = true,
                        wirelessDebuggingEnabled = true,
                        pairingPorts = emptyList(),
                    )
                },
                requestNotificationPermission = { onResult -> permissionCallback = onResult },
                openPairingPage = { jumped = true },
                // API 30 模拟器上通知默认已授权，注入未授权状态断言先申请不跳转。
                notificationsEnabledOverride = { false },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("打开配对页").performClick()
        composeRule.waitForIdle()

        // 未授权：先申请，不跳转。
        assertTrue("应先申请通知权限", permissionCallback != null)
        assertFalse("未授权不得跳转", jumped)

        // 用户拒绝：仍不跳转。
        permissionCallback?.invoke(false)
        composeRule.waitForIdle()
        assertFalse("拒绝后不得跳转", jumped)

        // 再次点击并授权：启动看门服务并跳转。
        composeRule.onNodeWithText("打开配对页").performClick()
        composeRule.waitForIdle()
        grantNotificationsIfSupported()
        permissionCallback?.invoke(true)
        composeRule.waitForIdle()
        assertTrue("授权后应跳转", jumped)
        waitUntil("授权后看门服务应已启动") { AdbPairingWatchdogService.isRunning }
        // 等「正在等配对页」前台通知真挂上（startForeground 已执行）再结束用例，
        // 不许在 FGS 义务未满足时就进 tearDown stop。
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("看门服务前台通知应已挂上") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_SEARCHING }
        }
    }

    /**
     * 第12轮：等待通知一挂上就带输码入口（不等发现成功），且渠道重要性为 HIGH
     * 能弹横幅——真机「配对码出了、上面没弹」的直接回归断言。
     */
    @Test(timeout = 120_000)
    fun searchingNotificationAlreadyCarriesCodeEntryAndChannelIsHigh() {
        grantNotificationsIfSupported()
        val searching = AdbPairingNotification.buildSearchingNotification(context)
        assertTrue(
            "等待通知必须带 RemoteInput 输码入口",
            searching.actions?.any { it.remoteInputs?.isNotEmpty() == true } == true
        )
        val entry = AdbPairingNotification.buildCodeEntryNotification(context, 23456)
        assertTrue(entry.actions?.any { it.remoteInputs?.isNotEmpty() == true } == true)
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = manager.getNotificationChannel(AdbPairingNotification.CHANNEL_ID)
            assertTrue("配对渠道重要性必须 HIGH 才能弹横幅", channel != null &&
                channel.importance >= NotificationManager.IMPORTANCE_HIGH)
        }
    }

    /**
     * 第12轮兜底：自动发现还没找到端口时，回到软件里手动输码入口必须可达，
     * 且能填端口+六位码（不许对着配对码干等）。
     */
    @Test(timeout = 120_000)
    fun manualCodeEntryReachableEvenWhenNoPortDiscovered() {
        composeRule.setContent {
            PhoneAgentPage(
                context, {},
                detectState = {
                    PairingDeviceState(
                        developerOptionsEnabled = true,
                        wirelessDebuggingEnabled = true,
                        pairingPorts = emptyList(),
                    )
                },
                notificationsEnabledOverride = { true },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("通知没看到？在这里手动输码")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("配对端口").performScrollTo()
        composeRule.onNodeWithText("六位配对码").performScrollTo()
        composeRule.onNodeWithText("配对并连接").performScrollTo()
    }

    /**
     * 点「打开配对页」那一刻，即使看门服务早已因无线调试开启而启动、且 NSD 尚未发现端口，
     * 也必须立刻发出高优 4101 输码通知（不被 enterForeground 幂等跳过吞掉）。
     */
    @Test(timeout = 120_000)
    fun clickingOpenPairingPageImmediatelyPostsCodeEntryNotificationEvenWhenWatchdogRunning() {
        grantNotificationsIfSupported()
        AdbPairingWatchdogService.testDiscoveryStarter = { _, _ -> AutoCloseable { } }
        var jumped = false
        composeRule.setContent {
            PhoneAgentPage(
                context,
                {},
                detectState = {
                    PairingDeviceState(
                        developerOptionsEnabled = true,
                        wirelessDebuggingEnabled = true,
                        pairingPorts = emptyList(),
                    )
                },
                openPairingPage = { jumped = true },
                notificationsEnabledOverride = { true },
            )
        }
        composeRule.waitForIdle()
        waitUntil("进入第 3 步后看门服务应已在运行") { AdbPairingWatchdogService.isRunning }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("4100 前台保活通知应已挂上") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_SEARCHING }
        }
        assertFalse(
            "未点打开配对页且未发现端口前不应提前挂出 4101",
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_ENTRY }
        )

        composeRule.onNodeWithText("打开配对页").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue("点打开配对页后应触发跳转", jumped)
        waitUntil("点打开配对页当刻必须立刻发出 4101 输码通知") {
            manager.activeNotifications.any { status ->
                status.id == AdbPairingNotification.NOTIFICATION_ID_ENTRY &&
                    status.notification.actions?.any { it.remoteInputs?.isNotEmpty() == true } == true
            }
        }
    }

    /**
     * NSD 上报 onError 后看门服务必须退避重启发现（不静默挂死），
     * 且旧端口未 onServiceLost 时新端口追加也能更新 discoveredPort 与 4101。
     */
    @Test(timeout = 120_000)
    fun watchdogRestartsDiscoveryAfterErrorAndTracksAppendedNewPort() {
        grantNotificationsIfSupported()
        val discoveryStarts = java.util.concurrent.atomic.AtomicInteger(0)
        AdbPairingWatchdogService.testDiscoveryStarter = { onPorts, onError ->
            val attempt = discoveryStarts.incrementAndGet()
            if (attempt == 1) {
                onError(NsdManager.FAILURE_MAX_LIMIT)
            } else {
                onPorts(listOf(23456))
                onPorts(listOf(23456, 34567))
            }
            AutoCloseable { }
        }

        AdbPairingWatchdogService.start(context)

        waitUntil("onError 后看门服务必须重启发现") { discoveryStarts.get() >= 2 }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntil("重启发现后应发出 4101 输码通知") {
            manager.activeNotifications.any { it.id == AdbPairingNotification.NOTIFICATION_ID_ENTRY }
        }
        waitUntil("应更新为最新追加的新端口而非卡在 firstOrNull") {
            AdbPairingState.discoveredPort == 34567
        }
        assertEquals(34567, AdbPairingState.discoveredPort)
    }

    /** P1：权限永久拒绝且 pairingPorts 为空时，「去开通知权限」按钮也必须渲染。 */
    @Test(timeout = 120_000)
    fun notificationPermissionButtonRenderedWhenDeniedAndPairingPortsEmpty() {
        composeRule.setContent {
            PhoneAgentPage(
                context,
                {},
                detectState = {
                    PairingDeviceState(
                        developerOptionsEnabled = true,
                        wirelessDebuggingEnabled = true,
                        pairingPorts = emptyList(),
                    )
                },
                notificationsEnabledOverride = { false },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("打开配对页").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("去开通知权限").performScrollTo().assertIsDisplayed()
    }

    /** P1：配对通知渠道被降级/关闭时，UI 必须渲染跳渠道设置按钮。 */
    @Test(timeout = 120_000)
    fun channelSettingsButtonRenderedWhenChannelDegraded() {
        composeRule.setContent {
            PhoneAgentPage(
                context,
                {},
                detectState = {
                    PairingDeviceState(
                        developerOptionsEnabled = true,
                        wirelessDebuggingEnabled = true,
                        pairingPorts = emptyList(),
                    )
                },
                notificationsEnabledOverride = { true },
                channelDegradedOverride = { true },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("去开配对通知渠道").performScrollTo().assertIsDisplayed()
    }

    /** P1：手动输码端口框在已有发现端口时依然常驻可改，且预填发现到的端口。 */
    @Test(timeout = 120_000)
    fun manualPortFieldRemainsVisibleAndPrefilledWhenPortDiscovered() {
        composeRule.setContent {
            PhoneAgentPage(
                context,
                {},
                detectState = {
                    PairingDeviceState(
                        developerOptionsEnabled = true,
                        wirelessDebuggingEnabled = true,
                        pairingPorts = listOf(23456),
                    )
                },
                notificationsEnabledOverride = { true },
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("通知没看到？在这里手动输码")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("配对端口").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("23456").performScrollTo().assertIsDisplayed()
    }

    /** 第12轮：版本号规则——本轮 1.1，关于页显示当前版本号。 */
    @Test(timeout = 120_000)
    fun aboutPageShowsCurrentVersion() {
        assertTrue(app.nestro.BuildConfig.VERSION_NAME == "1.1")
        composeRule.setContent { AboutPage({}, {}) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("版本 ${app.nestro.BuildConfig.VERSION_NAME}")
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(250)
        }
        assertTrue(message, condition())
    }
}
