package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** P0 #2：通话副标题——未接通时不显示时长、不谎称「正在通话」。 */
class CallSubtitleTest {
    @Test
    fun notConfiguredShowsNoDurationAndNoFakeConnected() {
        val subtitle = callSubtitle(CallConnectionStatus.NOT_CONFIGURED, "03:12", "免提中", "")
        assertEquals("未配置语音服务", subtitle)
        assertFalse(subtitle.contains("正在通话"))
        assertFalse(subtitle.contains("03:12"))
    }

    @Test
    fun connectingShowsNoDuration() {
        val subtitle = callSubtitle(CallConnectionStatus.CONNECTING, "03:12", "免提中", "")
        assertEquals("正在连接语音服务…", subtitle)
        assertFalse(subtitle.contains("03:12"))
    }

    @Test
    fun connectedShowsDurationAndAudioState() {
        assertEquals(
            "正在通话 · 01:05 · 免提中",
            callSubtitle(CallConnectionStatus.CONNECTED, "01:05", "免提中", "")
        )
        assertEquals(
            "正在通话 · 00:00 · 已静音",
            callSubtitle(CallConnectionStatus.CONNECTED, "00:00", "已静音", "")
        )
    }

    @Test
    fun disconnectedKeepsFrozenDuration() {
        assertEquals(
            "语音连接已断开 · 02:00",
            callSubtitle(CallConnectionStatus.DISCONNECTED, "02:00", "免提中", "")
        )
    }

    @Test
    fun errorShowsMessageOrFallback() {
        assertEquals(
            "需要麦克风权限才能通话",
            callSubtitle(CallConnectionStatus.ERROR, "00:00", "免提中", "需要麦克风权限才能通话")
        )
        assertEquals(
            "语音连接失败",
            callSubtitle(CallConnectionStatus.ERROR, "00:00", "免提中", "")
        )
    }
}
