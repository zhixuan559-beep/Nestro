package app.nestro.phone

import android.app.NotificationManager
import android.app.PendingIntent
import app.nestro.phone.virtualdisplay.mika.adb.NsdWatchCoordinator
import app.nestro.phone.virtualdisplay.mika.adb.ResolveOutcome
import app.nestro.phone.virtualdisplay.mika.adb.nsdDiscoveryBackoffMs
import app.nestro.phone.virtualdisplay.mika.adb.resolveWithRetries
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮配对修复：NSD 发现失败指数退避，不空转撞限流；补充解析失败上报、端口追踪、渠道健康与端口优先级单测。 */
class NsdDiscoveryBackoffTest {
    @Test
    fun backoffGrowsAndCaps() {
        assertEquals(4_000L, nsdDiscoveryBackoffMs(0))
        assertEquals(8_000L, nsdDiscoveryBackoffMs(1))
        assertEquals(16_000L, nsdDiscoveryBackoffMs(2))
        assertEquals(30_000L, nsdDiscoveryBackoffMs(3))
        assertEquals(30_000L, nsdDiscoveryBackoffMs(10))
    }

    @Test
    fun resolveWithRetriesReportsFailureAfterFourAttempts() = runTest {
        var attempts = 0
        val outcome = resolveWithRetries(attempts = 4, retryDelayMs = 1L) {
            attempts++
            ResolveOutcome.Failed(errorCode = 3)
        }
        assertEquals(4, attempts)
        assertEquals(ResolveOutcome.Failed(3), outcome)
    }

    @Test
    fun resolveWithRetriesRecoversBeforeLimitAndStopsOnNonLocalHost() = runTest {
        var attempts = 0
        val recovered = resolveWithRetries(attempts = 4, retryDelayMs = 1L) {
            attempts++
            if (attempts < 4) ResolveOutcome.Failed() else ResolveOutcome.Resolved(37123)
        }
        assertEquals(4, attempts)
        assertEquals(ResolveOutcome.Resolved(37123), recovered)

        var nonLocalAttempts = 0
        val rejected = resolveWithRetries(attempts = 4, retryDelayMs = 1L) {
            nonLocalAttempts++
            ResolveOutcome.RejectedNonLocal
        }
        assertEquals(1, nonLocalAttempts)
        assertEquals(ResolveOutcome.RejectedNonLocal, rejected)
    }

    @Test
    fun watchCoordinatorReportsErrorAfterFourResolveFailuresInsteadOfHanging() = runTest {
        val reportedPorts = mutableListOf<List<Int>>()
        val reportedErrors = mutableListOf<Int>()
        var attempts = 0
        val coordinator = NsdWatchCoordinator<String>(
            scope = this,
            serviceNameOf = { it },
            onPorts = { reportedPorts += it },
            onError = { reportedErrors += it },
            resolveOnce = {
                attempts++
                ResolveOutcome.Failed(errorCode = 42)
            },
            resolveAttempts = 4,
            retryDelayMs = 1L,
        )

        coordinator.onServiceFound("adb-pairing-svc")
        testScheduler.advanceUntilIdle()

        assertEquals(4, attempts)
        assertTrue(reportedPorts.isEmpty())
        assertEquals(listOf(42), reportedErrors)
    }

    @Test
    fun watchPortTrackerUpdatesWhenNewPortAppendedAfterUnlostOldPort() {
        val tracker = AdbPairingWatchdogService.WatchPortTracker()

        val first = tracker.onPorts(listOf(23456))
        assertEquals(23456, first.discoveredPort)
        assertEquals(listOf(23456), first.portsToNotify)

        // 旧端口尚未 onServiceLost 时新端口追加进来，不得因 firstOrNull 被忽略。
        val second = tracker.onPorts(listOf(23456, 34567))
        assertEquals(34567, second.discoveredPort)
        assertEquals(listOf(34567), second.portsToNotify)

        // 旧端口终于 onServiceLost，当前已是 34567，不重复弹通知。
        val third = tracker.onPorts(listOf(34567))
        assertEquals(34567, third.discoveredPort)
        assertTrue(third.portsToNotify.isEmpty())

        // 清空后同一端口再出现应视为新发现重新触发通知。
        val cleared = tracker.onPorts(emptyList())
        assertNull(cleared.discoveredPort)
        val reopened = tracker.onPorts(listOf(34567))
        assertEquals(34567, reopened.discoveredPort)
        assertEquals(listOf(34567), reopened.portsToNotify)
    }

    @Test
    fun resolveInitialPairingPortPrefersHintedThenDiscovered() {
        assertEquals(12345, AdbPairingNotification.resolveInitialPairingPort(12345, 23456))
        assertEquals(23456, AdbPairingNotification.resolveInitialPairingPort(null, 23456))
        assertEquals(23456, AdbPairingNotification.resolveInitialPairingPort(-1, 23456))
        assertNull(AdbPairingNotification.resolveInitialPairingPort(null, null))
    }

    @Test
    fun notificationHealthAndChannelDegradationChecksAllSignals() {
        assertTrue(
            AdbPairingNotification.isNotificationsAndChannelHealthy(
                sdkInt = 35,
                hasPostPermission = true,
                areNotificationsEnabled = true,
                channelImportance = NotificationManager.IMPORTANCE_HIGH,
            )
        )
        assertFalse(
            AdbPairingNotification.isNotificationsAndChannelHealthy(
                sdkInt = 35,
                hasPostPermission = false,
                areNotificationsEnabled = true,
                channelImportance = NotificationManager.IMPORTANCE_HIGH,
            )
        )
        assertFalse(
            AdbPairingNotification.isNotificationsAndChannelHealthy(
                sdkInt = 35,
                hasPostPermission = true,
                areNotificationsEnabled = false,
                channelImportance = NotificationManager.IMPORTANCE_HIGH,
            )
        )
        assertFalse(
            AdbPairingNotification.isNotificationsAndChannelHealthy(
                sdkInt = 35,
                hasPostPermission = true,
                areNotificationsEnabled = true,
                channelImportance = NotificationManager.IMPORTANCE_NONE,
            )
        )
        assertTrue(
            AdbPairingNotification.isNotificationsAndChannelHealthy(
                sdkInt = 35,
                hasPostPermission = true,
                areNotificationsEnabled = true,
                channelImportance = NotificationManager.IMPORTANCE_LOW,
            )
        )

        assertFalse(AdbPairingNotification.isChannelDegraded(35, NotificationManager.IMPORTANCE_HIGH))
        assertFalse(AdbPairingNotification.isChannelDegraded(35, null))
        assertTrue(AdbPairingNotification.isChannelDegraded(35, NotificationManager.IMPORTANCE_DEFAULT))
        assertTrue(AdbPairingNotification.isChannelDegraded(35, NotificationManager.IMPORTANCE_LOW))
        assertTrue(AdbPairingNotification.isChannelDegraded(35, NotificationManager.IMPORTANCE_NONE))
    }

    @Test
    fun codeEntryPendingIntentUsesMutableOnApi31PlusAndNeverImmutable() {
        val flags35 = AdbPairingNotification.codeEntryPendingIntentFlags(sdkInt = 35)
        assertEquals(0, flags35 and PendingIntent.FLAG_IMMUTABLE)
        assertTrue((flags35 and PendingIntent.FLAG_MUTABLE) != 0)

        val flags30 = AdbPairingNotification.codeEntryPendingIntentFlags(sdkInt = 30)
        assertEquals(0, flags30 and PendingIntent.FLAG_IMMUTABLE)
    }
}
