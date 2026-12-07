package app.nestro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮第 3 项：语音标记新旧格式、pending 不进模型、标题剥标记的锚点。 */
class VoiceMessageMarkerTest {

    @Test
    fun legacyFormatParsesAsDoneWithoutAudio() {
        val info = VoiceMessageMarker.parse("[NESTRO_VOICE:8000]你好")!!
        assertEquals(8000L, info.durationMs)
        assertEquals(VoiceMessageState.DONE, info.state)
        assertNull(info.audioFileName)
        assertEquals("你好", info.transcript)
        assertEquals("你好", VoiceMessageMarker.strip("[NESTRO_VOICE:8000]你好"))
    }

    @Test
    fun directSendStatesRoundTrip() {
        val pending = VoiceMessageMarker.encode(3200, VoiceMessageState.PENDING, "abc.wav", "")
        val parsedPending = VoiceMessageMarker.parse(pending)!!
        assertEquals(VoiceMessageState.PENDING, parsedPending.state)
        assertEquals("abc.wav", parsedPending.audioFileName)
        assertEquals("", VoiceMessageMarker.strip(pending))

        val done = VoiceMessageMarker.encode(3200, VoiceMessageState.DONE, "abc.wav", "明天开会")
        assertEquals("明天开会", VoiceMessageMarker.strip(done))
        assertEquals(VoiceMessageState.DONE, VoiceMessageMarker.parse(done)!!.state)

        val failed = VoiceMessageMarker.encode(
            3200, VoiceMessageState.FAILED, "abc.wav", "", "no-asr"
        )
        val parsedFailed = VoiceMessageMarker.parse(failed)!!
        assertEquals(VoiceMessageState.FAILED, parsedFailed.state)
        assertEquals("no-asr", parsedFailed.failureReason)
        assertEquals("", VoiceMessageMarker.strip(failed))
    }

    @Test
    fun pendingAndFailedVoiceDoNotEnterModelContext() {
        val pending = ChatMessage(
            "1", "user",
            VoiceMessageMarker.encode(1000, VoiceMessageState.PENDING, "a.wav", "")
        )
        val failed = ChatMessage(
            "2", "user",
            VoiceMessageMarker.encode(1000, VoiceMessageState.FAILED, "a.wav", "", "error")
        )
        val done = ChatMessage(
            "3", "user",
            VoiceMessageMarker.encode(1000, VoiceMessageState.DONE, "a.wav", "你好")
        )
        assertTrue(!ChatMessageContentSerializer.hasModelContent(pending))
        assertTrue(!ChatMessageContentSerializer.hasModelContent(failed))
        assertTrue(ChatMessageContentSerializer.hasModelContent(done))
        assertNull(VoiceMessageMarker.parse("普通文本"))
        assertEquals("普通文本", VoiceMessageMarker.strip("普通文本"))
    }
}
