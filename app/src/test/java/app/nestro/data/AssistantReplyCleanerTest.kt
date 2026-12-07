package app.nestro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮第 10 项：回复不含机械词与内部头，正常正文不误伤。 */
class AssistantReplyCleanerTest {
    @Test fun repeatedMechanicalWordIsRemoved() {
        val cleaned = cleanAssistantReplyText("信号信号\n我能帮你写东西、查资料、管日程。")
        assertFalse(cleaned.contains("信号"))
        assertTrue(cleaned.contains("我能帮你写东西"))
    }

    @Test fun standaloneMechanicalLineAndPrefixAreRemoved() {
        assertEquals("我能操作手机。", cleanAssistantReplyText("信号\n我能操作手机。"))
        assertEquals("我能操作手机。", cleanAssistantReplyText("信号：我能操作手机。"))
    }

    @Test fun normalSentenceWithSignalWordSurvives() {
        val text = "这里手机信号不好，换个地方试试。"
        assertEquals(text, cleanAssistantReplyText(text))
    }

    @Test fun internalHeaderStillStripped() {
        assertEquals("你好呀。", cleanAssistantReplyText("DIRECT\n你好呀。"))
    }

    @Test fun capabilityListStaysHuman() {
        val raw = "我能干这些：\n- 陪你聊天\n- 写东西\n- 操作手机办事"
        assertEquals(raw, cleanAssistantReplyText(raw))
    }
}
