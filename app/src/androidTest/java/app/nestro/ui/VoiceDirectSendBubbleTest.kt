package app.nestro.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.nestro.data.ChatMessage
import app.nestro.data.VoiceMessageMarker
import app.nestro.data.VoiceMessageState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/**
 * 第十一轮第 3 项：语音气泡定式——松手即出（pending 不等转写）、
 * done 气泡下转写+已读、failed 气泡保留+人话+重试入口可点。
 */
class VoiceDirectSendBubbleTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pendingBubbleShowsImmediatelyWithoutTranscript() {
        val message = ChatMessage(
            "voice-1", "user",
            VoiceMessageMarker.encode(8000, VoiceMessageState.PENDING, "voice-1.wav", "")
        )
        composeRule.setContent { MessageBubble(message) }
        composeRule.onNodeWithContentDescription("语音消息 00:08").assertIsDisplayed()
        composeRule.onNodeWithText("00:08", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("正在听…", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("已读", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun doneBubbleShowsTranscriptAndReadReceipt() {
        val message = ChatMessage(
            "voice-2", "user",
            VoiceMessageMarker.encode(5000, VoiceMessageState.DONE, "voice-2.wav", "明天开会")
        )
        composeRule.setContent { MessageBubble(message) }
        composeRule.onNodeWithText("明天开会", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("已读", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun failedBubbleKeepsHumanMessageAndRetry() {
        val retried = AtomicReference<String?>(null)
        val message = ChatMessage(
            "voice-3", "user",
            VoiceMessageMarker.encode(5000, VoiceMessageState.FAILED, "voice-3.wav", "", "no-asr")
        )
        composeRule.setContent {
            MessageBubble(message, onRetryVoice = { retried.set(it) })
        }
        composeRule.onNodeWithContentDescription("语音消息 00:05").assertIsDisplayed()
        composeRule.onNodeWithText("还没配置语音识别", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("重试识别", useUnmergedTree = true).assertIsDisplayed().performClick()
        assertEquals("voice-3", retried.get())
    }
}
