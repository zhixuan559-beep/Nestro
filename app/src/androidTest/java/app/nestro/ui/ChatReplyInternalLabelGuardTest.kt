package app.nestro.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import app.nestro.data.ChatResponseFinalizer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatReplyInternalLabelGuardTest {
    @get:Rule
    val composeRule = createComposeRule()

    /**
     * 第 7 轮：2026-12-05 真机截图里小轩回复上方漏出内部执行模式名「DIRECT」。
     * 守住聊天回复区：模型原文带 DIRECT/TOOL 行首标记时，最终进气泡的文本必须已剥干净，
     * 气泡里一个内部标签都不许出现。
     */
    @Test(timeout = 120_000)
    fun chatReplyAreaNeverShowsInternalModeLabels() {
        val leaked = "DIRECT\n你好呀，今天天气不错。"
        val finalization = ChatResponseFinalizer.build(
            result = Result.success(leaked),
            partialAnswer = "",
            stopRequested = false,
            previousAssistant = null,
            requestHistory = emptyList(),
            assistantId = "xiao-xuan"
        )
        assertEquals("你好呀，今天天气不错。", finalization.finalText)
        val message = finalization.completedHistory.last()
        composeRule.setContent { MessageBubble(message) }
        composeRule.onAllNodesWithText("DIRECT").assertCountEquals(0)
        composeRule.onAllNodesWithText("TOOL").assertCountEquals(0)
        composeRule.onNodeWithText("你好呀，今天天气不错。").assertIsDisplayed()
    }

    /**
     * 第十一轮第 10 项：机械词与 Markdown 星号不许进气泡——
     * 「信号信号」清洗掉，**粗体**渲染成粗体而不是裸星号。
     */
    @Test(timeout = 120_000)
    fun chatReplyAreaNeverShowsMechanicalWordsOrRawMarkdown() {
        val leaked = "信号信号\n我能**写东西**、查资料。"
        val finalization = ChatResponseFinalizer.build(
            result = Result.success(leaked),
            partialAnswer = "",
            stopRequested = false,
            previousAssistant = null,
            requestHistory = emptyList(),
            assistantId = "xiao-xuan"
        )
        assertEquals("我能**写东西**、查资料。", finalization.finalText)
        composeRule.setContent { MessageBubble(finalization.completedHistory.last()) }
        composeRule.onAllNodesWithText("信号", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("**", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("我能写东西、查资料。").assertIsDisplayed()
    }
}
