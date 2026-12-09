package app.nestro.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round16RecoveryPolicyTest {

    @Test
    fun screenUnreadableTrue() {
        assertTrue(PhoneAgentRecoveryPolicy.isScreenUnreadable("虚拟屏界面暂时无法读取，请稍候"))
    }

    @Test
    fun screenUnreadableFalse() {
        assertFalse(PhoneAgentRecoveryPolicy.isScreenUnreadable("正常的界面快照"))
    }

    @Test
    fun pauseMessageContent() {
        val m = PhoneAgentRecoveryPolicy.pauseMessage(2, 5, "点击确认")
        assertTrue(m.contains("3/5"))
        assertFalse(m.contains("无线调试"))
        assertTrue(m.contains("继续"))
        assertFalse(m.contains("status="))
    }

    @Test
    fun humanDetailEnglishFallsBack() {
        assertEquals("详情暂不可用", PhoneAgentRecoveryPolicy.humanDetail("Prepare failed", "详情暂不可用"))
        assertEquals("详情暂不可用", PhoneAgentRecoveryPolicy.humanDetail(null, "详情暂不可用"))
    }

    @Test
    fun humanDetailChinesePasses() {
        assertEquals("界面连接中断", PhoneAgentRecoveryPolicy.humanDetail("界面连接中断", "兜底"))
    }

    @Test
    fun shouldShowPreviewCombos() {
        assertTrue(PhoneAgentRecoveryPolicy.shouldShowPreview(hasSession = true, operating = true))
        assertFalse(PhoneAgentRecoveryPolicy.shouldShowPreview(hasSession = true, operating = false))
        assertFalse(PhoneAgentRecoveryPolicy.shouldShowPreview(hasSession = false, operating = true))
        assertFalse(PhoneAgentRecoveryPolicy.shouldShowPreview(hasSession = false, operating = false))
    }
}
