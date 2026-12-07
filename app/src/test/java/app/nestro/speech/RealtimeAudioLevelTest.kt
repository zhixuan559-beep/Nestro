package app.nestro.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮第 8 项：通话电平纯函数——吉祥物听/说判定靠它，必须测准。 */
class RealtimeAudioLevelTest {
    @Test fun silenceIsZeroAndLoudToneCrossesSpeakingThreshold() {
        assertEquals(0f, RealtimeVoiceAudioController.pcm16RmsLevel(ByteArray(4800), 4800), 0.0001f)
        // 满幅方波：样本交替 +16384/-16384，RMS 应约 0.5。
        val loud = ByteArray(4800)
        for (i in 0 until 2400) {
            val sample = if (i % 2 == 0) 16384 else -16384
            loud[i * 2] = (sample and 0xFF).toByte()
            loud[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        val level = RealtimeVoiceAudioController.pcm16RmsLevel(loud, loud.size)
        assertEquals(0.5f, level, 0.01f)
        assertTrue(level > RealtimeVoiceAudioController.SPEAKING_LEVEL_THRESHOLD)
    }

    @Test fun emptyFrameIsZero() {
        assertEquals(0f, RealtimeVoiceAudioController.pcm16RmsLevel(ByteArray(0), 0), 0.0001f)
        assertEquals(0f, RealtimeVoiceAudioController.pcm16RmsLevel(ByteArray(1), 1), 0.0001f)
    }
}
