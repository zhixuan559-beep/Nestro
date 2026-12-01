package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 第四轮回归：ASR 的错误/提示以前全进了 voiceStatus，而占位文案只认两个精确字符串，
 * 其余一律被吞掉——用户眼里就是「点了麦克风没反应」。路由规则是：
 * 只有聆听态字符串留在占位文案里，其余一律走 Snackbar 可见通道。
 */
class VoiceStatusRoutingTest {

    @Test
    fun listeningMessages_stayInPlaceholder() {
        assertEquals(VoiceStatusDisplay.PLACEHOLDER, voiceStatusDisplayFor("正在聆听，松开结束"))
        assertEquals(VoiceStatusDisplay.PLACEHOLDER, voiceStatusDisplayFor("正在聆听，点一下结束"))
        assertEquals(VoiceStatusDisplay.PLACEHOLDER, voiceStatusDisplayFor("正在识别语音…"))
    }

    @Test
    fun cancel_clearsPlaceholder() {
        assertEquals(VoiceStatusDisplay.CLEAR, voiceStatusDisplayFor("已取消语音输入"))
    }

    @Test
    fun engineErrors_goToSnackbar() {
        assertEquals(
            VoiceStatusDisplay.SNACKBAR,
            voiceStatusDisplayFor("当前设备没有可用的语音识别服务")
        )
        assertEquals(VoiceStatusDisplay.SNACKBAR, voiceStatusDisplayFor("没有识别到清晰语音"))
        assertEquals(VoiceStatusDisplay.SNACKBAR, voiceStatusDisplayFor("语音识别网络异常"))
        assertEquals(
            VoiceStatusDisplay.SNACKBAR,
            voiceStatusDisplayFor("麦克风权限已被拒绝，去系统设置里开启后可使用语音输入")
        )
        assertEquals(
            VoiceStatusDisplay.SNACKBAR,
            voiceStatusDisplayFor("需要麦克风权限才能使用语音输入")
        )
        assertEquals(VoiceStatusDisplay.SNACKBAR, voiceStatusDisplayFor("语音已转写并发送"))
    }
}
