package app.nestro.phone

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 9 轮：配对输码入口是覆盖在系统设置之上的通知输入，不是应用内页面跳转。
 * 断言通知本身带 RemoteInput（码在通知栏里输）、码只认六位纯数字。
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
    fun codeEntryNotificationIsOngoingUntilPaired() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notification = AdbPairingNotification.buildCodeEntryNotification(context, 12345)
        assertTrue(notification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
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
