package app.nestro.phone

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 9 轮：配对输码入口是覆盖在系统设置之上的通知输入，不是应用内页面跳转。
 * 断言通知本身带 RemoteInput（码在通知栏里输）、PendingIntent 可变、4100/4101 隔离且码只认六位纯数字。
 */
class AdbPairingNotificationTest {

    @Test
    fun codeEntryNotificationCarriesRemoteInputForPairingCode() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notification = AdbPairingNotification.buildCodeEntryNotification(context, 12345)

        assertEquals(AdbPairingNotification.CHANNEL_ID, notification.channelId)
        val actions = notification.actions
        assertNotNull(actions)
        assertTrue(actions!!.isNotEmpty())
        val remoteInputs = actions.flatMap { it.remoteInputs?.toList().orEmpty() }
        assertTrue(remoteInputs.any { it.resultKey == AdbPairingNotification.REMOTE_INPUT_KEY })
        assertTrue(remoteInputs.any { (it.label ?: "").contains("配对码") })
    }

    @Test
    fun remoteInputPendingIntentIsMutableAndIsolatedBetween4100And4101() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entry = AdbPairingNotification.buildCodeEntryNotification(context, 45678)
        val searching = AdbPairingNotification.buildSearchingNotification(context)

        val entryIntent = entry.actions?.firstOrNull()?.actionIntent
        val searchingIntent = searching.actions?.firstOrNull()?.actionIntent
        assertNotNull(entryIntent)
        assertNotNull(searchingIntent)
        // 不同 requestCode（4101 vs 4100）保证 4100 刷新不会覆盖 4101 的 EXTRA_PORT。
        assertNotEquals(entryIntent, searchingIntent)

        val flags = AdbPairingNotification.codeEntryPendingIntentFlags()
        assertEquals(0, flags and PendingIntent.FLAG_IMMUTABLE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertTrue((flags and PendingIntent.FLAG_MUTABLE) != 0)
            assertFalse("4101 RemoteInput PendingIntent 必须可变", entryIntent!!.isImmutable)
            assertFalse("4100 RemoteInput PendingIntent 必须可变", searchingIntent!!.isImmutable)
        }
    }

    @Test
    fun searchingNotificationIsQuietKeepaliveWithImmediateFgsBehavior() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val searching = AdbPairingNotification.buildSearchingNotification(context)
        assertEquals(AdbPairingNotification.STATUS_CHANNEL_ID, searching.channelId)
        assertEquals(0, searching.flags and Notification.FLAG_ONGOING_EVENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertEquals(
                Notification.FOREGROUND_SERVICE_IMMEDIATE,
                searching.foregroundServiceBehavior
            )
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val statusChannel = manager.getNotificationChannel(AdbPairingNotification.STATUS_CHANNEL_ID)
        assertNotNull(statusChannel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, statusChannel!!.importance)
    }

    @Test
    fun codeEntryNotificationIsOngoingUntilPaired() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notification = AdbPairingNotification.buildCodeEntryNotification(context, 12345)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test
    fun normalizePairingCodeAcceptsSixDigitsOnly() {
        assertEquals("123456", AdbPairingNotification.normalizePairingCode("123456"))
        assertEquals("123456", AdbPairingNotification.normalizePairingCode("123 456"))
        assertNull(AdbPairingNotification.normalizePairingCode("12345"))
        assertNull(AdbPairingNotification.normalizePairingCode("1234567"))
        assertNull(AdbPairingNotification.normalizePairingCode("abcdef"))
        assertNull(AdbPairingNotification.normalizePairingCode(null))
        assertNull(AdbPairingNotification.normalizePairingCode(""))
    }
}
