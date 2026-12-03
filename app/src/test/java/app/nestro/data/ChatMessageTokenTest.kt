package app.nestro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ChatMessageTokenTest {
    @Test
    fun tokensUsedDefaultsToNullAndSurvivesCopy() {
        val message = ChatMessage("m1", "assistant", "回答")
        assertNull(message.tokensUsed)
        assertEquals(1234, message.copy(tokensUsed = 1234).tokensUsed)
    }

    @Test
    fun attachesTurnTokensToLastAssistantMessageOnly() {
        val history = listOf(
            ChatMessage("u1", "user", "帮我点杯奶茶"),
            ChatMessage("a1", "assistant", "第一条"),
            ChatMessage("u2", "user", "再确认一下"),
            ChatMessage("a2", "assistant", "最后一条")
        )
        val attached = attachTurnTokensToLastAssistant(history, 1234)
        assertNull(attached[1].tokensUsed)
        assertEquals(1234, attached[3].tokensUsed)
        assertEquals("最后一条", attached[3].content)
    }

    @Test
    fun nullTokensOrNoAssistantLeavesHistoryUnchanged() {
        val history = listOf(
            ChatMessage("u1", "user", "你好"),
            ChatMessage("a1", "assistant", "你好呀")
        )
        assertSame(history, attachTurnTokensToLastAssistant(history, null))
        val userOnly = listOf(history[0])
        assertSame(userOnly, attachTurnTokensToLastAssistant(userOnly, 100))
        assertSame(emptyList<ChatMessage>(), attachTurnTokensToLastAssistant(emptyList(), 100))
    }
}
