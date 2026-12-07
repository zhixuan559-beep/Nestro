package app.nestro.speech

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 第十轮第 2 项：DeepSeek 官方语音适配断言（官方文档 2026-12-07 直读核对）。
 * ASR 走 POST /v1/tools/asr（multipart file、无 model 字段），
 * TTS 走 POST /v1/tools/tts（text/voice_id=stella/format=wav），与语言类同一个 Key。
 */
class DeepSeekSpeechAdaptersTest {

    private class FakeTransport(
        var asrStatus: Int = 200,
        var asrBody: String = """{"request_id":"r1","text":"你好世界","duration_ms":1200}""",
        var ttsStatus: Int = 200,
        var ttsBytes: ByteArray = byteArrayOf(1, 2, 3)
    ) : DeepSeekSpeechTransport {
        var lastUrl: String = ""
        var lastField: String = ""
        var lastFileName: String = ""
        var lastMime: String = ""
        var lastBytes: ByteArray = ByteArray(0)
        var lastJson: String = ""
        var lastHeaders: Map<String, String> = emptyMap()

        override suspend fun postMultipart(
            url: String, headers: Map<String, String>, fileFieldName: String,
            fileName: String, mimeType: String, fileBytes: ByteArray, timeoutMs: Int
        ): DeepSeekSpeechHttpResponse {
            lastUrl = url; lastHeaders = headers; lastField = fileFieldName
            lastFileName = fileName; lastMime = mimeType; lastBytes = fileBytes
            return DeepSeekSpeechHttpResponse(asrStatus, asrBody)
        }

        override suspend fun postJsonForAudio(
            url: String, headers: Map<String, String>, jsonBody: String, timeoutMs: Int
        ): DeepSeekSpeechAudioResponse {
            lastUrl = url; lastHeaders = headers; lastJson = jsonBody
            return DeepSeekSpeechAudioResponse(ttsStatus, ttsBytes, "audio/wav")
        }

        override fun cancel() = Unit
    }

    private fun config(presetId: String) = SpeechProviderConfig(
        providerId = "deepseek-native",
        baseUrl = "https://api.deepseek.com",
        apiKey = "test-key",
        model = presetId,
        voice = "stella",
        inputModel = presetId,
        outputModel = presetId,
        presetId = presetId
    )

    @Test
    fun asrPostsFileFieldToOfficialEndpointAndParsesText() = runBlocking {
        val transport = FakeTransport()
        val provider = DeepSeekSpeechInputProvider(transport = transport)
        val audio = byteArrayOf(9, 8, 7)
        val result = provider.transcribe(audio, "audio/wav", config("deepseek-asr"))
        assertEquals("你好世界", result.text)
        assertTrue(result.isFinal)
        assertEquals("https://api.deepseek.com/v1/tools/asr", transport.lastUrl)
        assertEquals("file", transport.lastField)
        assertEquals("speech.wav", transport.lastFileName)
        assertEquals("audio/wav", transport.lastMime)
        assertTrue(audio.contentEquals(transport.lastBytes))
        assertEquals("Bearer test-key", transport.lastHeaders["Authorization"])
    }

    @Test
    fun ttsPostsOfficialJsonAndReturnsWav() = runBlocking {
        val transport = FakeTransport()
        val provider = DeepSeekSpeechOutputProvider(transport = transport)
        val audio = provider.synthesize("你好", config("deepseek-tts"))
        assertEquals("audio/wav", audio.mimeType)
        assertTrue(byteArrayOf(1, 2, 3).contentEquals(audio.bytes))
        assertEquals("https://api.deepseek.com/v1/tools/tts", transport.lastUrl)
        val json = JSONObject(transport.lastJson)
        assertEquals("你好", json.getString("text"))
        assertEquals("stella", json.getString("voice_id"))
        assertEquals("wav", json.getString("format"))
        assertFalse(json.has("model"))

        provider.synthesize("你好", config("deepseek-tts").copy(voice = "tide"))
        assertEquals("tide", JSONObject(transport.lastJson).getString("voice_id"))
    }

    @Test
    fun httpErrorIsHumanizedWithoutStatusCode() = runBlocking {
        val transport = FakeTransport(asrStatus = 401, asrBody = "{}")
        val provider = DeepSeekSpeechInputProvider(transport = transport)
        try {
            provider.transcribe(byteArrayOf(1), "audio/wav", config("deepseek-asr"))
            fail("应抛人话错误")
        } catch (error: IllegalStateException) {
            assertFalse(error.message.orEmpty().contains("401"))
            assertTrue(error.message.orEmpty().contains("Key"))
        }
    }

    @Test
    fun catalogHasDeepSeekOfficialAndSiliconFlowHosted() {
        assertTrue(SpeechProviderPresetCatalog.asrPresets.size >= 5)
        assertTrue(SpeechProviderPresetCatalog.ttsPresets.size >= 5)
        val asr = SpeechProviderPresetCatalog.byId("deepseek-asr")!!
        assertEquals("https://api.deepseek.com", asr.baseUrl)
        assertEquals(SpeechPresetAdapter.DEEPSEEK_NATIVE, asr.adapter)
        val tts = SpeechProviderPresetCatalog.byId("deepseek-tts")!!
        assertEquals("https://api.deepseek.com", tts.baseUrl)
        assertEquals("stella", tts.voice)
        assertEquals(SpeechPresetAdapter.DEEPSEEK_NATIVE, tts.adapter)
        val silicon = SpeechProviderPresetCatalog.byId("siliconflow-tts")!!
        assertTrue(silicon.displayName.contains("平台托管"))
        assertEquals("FunAudioLLM/CosyVoice2-0.5B:anna", silicon.voice)
        // 工厂按预置分发到 DeepSeek 原生分支。
        assertTrue(
            SpeechProviderFactory.inputProvider(config("deepseek-asr")) is DeepSeekSpeechInputProvider
        )
        assertTrue(
            SpeechProviderFactory.outputProvider(config("deepseek-tts")) is DeepSeekSpeechOutputProvider
        )
    }
}
