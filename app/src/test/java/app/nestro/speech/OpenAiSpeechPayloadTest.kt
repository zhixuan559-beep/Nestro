package app.nestro.speech

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮第 1 项：TTS 请求带所选音色；Groq Orpheus 只发 wav、单次 ≤200 字符分段。 */
class OpenAiSpeechPayloadTest {

    @Test
    fun payloadCarriesSelectedVoice() {
        val payload = JSONObject(
            OpenAiSpeechPayload.build("canopylabs/orpheus-v1-english", "hello", "daniel")
        )
        assertEquals("daniel", payload.getString("voice"))
        assertEquals("wav", payload.getString("response_format"))
        assertEquals("canopylabs/orpheus-v1-english", payload.getString("model"))

        val other = JSONObject(
            OpenAiSpeechPayload.build("FunAudioLLM/CosyVoice2-0.5B", "你好", "FunAudioLLM/CosyVoice2-0.5B:claire")
        )
        assertEquals("FunAudioLLM/CosyVoice2-0.5B:claire", other.getString("voice"))
        assertEquals("mp3", other.getString("response_format"))
    }

    @Test
    fun orpheusLongTextChunksWithin200Chars() {
        val text = "这是一个句子。".repeat(60)
        val chunks = OpenAiSpeechPayload.chunksFor("canopylabs/orpheus-v1-english", text)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 200 && it.isNotBlank() })
        assertEquals(text, chunks.joinToString(""))
        // 非 Orpheus 不分段。
        assertEquals(
            listOf(text),
            OpenAiSpeechPayload.chunksFor("assemblyai-tts-en", text)
        )
    }

    @Test
    fun mergeWavConcatenatesPcmData() {
        fun wav(pcm: ByteArray): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            fun intLe(v: Int) { repeat(4) { out.write((v shr (it * 8)) and 0xff) } }
            fun shortLe(v: Int) { repeat(2) { out.write((v shr (it * 8)) and 0xff) } }
            out.write("RIFF".toByteArray()); intLe(36 + pcm.size); out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray()); intLe(16); shortLe(1); shortLe(1)
            intLe(24000); intLe(48000); shortLe(2); shortLe(16)
            out.write("data".toByteArray()); intLe(pcm.size); out.write(pcm)
            return out.toByteArray()
        }
        val merged = OpenAiSpeechPayload.mergeWav(listOf(wav(ByteArray(100)), wav(ByteArray(60))))
        assertNotNull(merged)
        assertEquals(44 + 160, merged!!.size)
    }
}
