package app.nestro.speech

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第九轮第 2 项：百炼原生语音适配分支单测（假传输挡住真实网络）。
 * 断言：请求体/响应路径与官方文档一致（Qwen-ASR、Qwen-TTS，help.aliyun.com，2026-12-07）；
 * 失败只说人话，不含原始错误码与状态码；分发工厂按预置 adapter 选客户端。
 */
class DashscopeSpeechAdaptersTest {

    private val forbiddenFragments = listOf(
        "HTTP", "401", "403", "404", "429", "500", "502", "503", "504",
        "UnknownHost", "SocketTimeout", "IllegalStateException"
    )

    private fun assertHumanReadable(message: String?) {
        assertTrue("人话结果不能为空", !message.isNullOrBlank())
        forbiddenFragments.forEach { fragment ->
            assertFalse("人话结果里不许出现原始错误码/异常名：$fragment（结果：$message）", message!!.contains(fragment))
        }
    }

    private class FakeDashscopeTransport(
        private val audioBytes: ByteArray = "fake-wav-bytes".toByteArray(Charsets.UTF_8),
        private val handler: (method: String, url: String, headers: Map<String, String>, body: String?) -> DashscopeSpeechHttpResponse
    ) : DashscopeSpeechTransport {
        data class RecordedRequest(
            val method: String,
            val url: String,
            val headers: Map<String, String>,
            val body: String?
        )

        val requests = mutableListOf<RecordedRequest>()
        val downloads = mutableListOf<String>()

        override suspend fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?,
            timeoutMs: Int
        ): DashscopeSpeechHttpResponse {
            requests.add(RecordedRequest(method, url, headers, body))
            return handler(method, url, headers, body)
        }

        override suspend fun downloadAudio(url: String, headers: Map<String, String>): SpeechAudio {
            downloads.add(url)
            return SpeechAudio(audioBytes, "audio/wav")
        }

        override fun cancel() = Unit
    }

    private fun dashscopeAsrConfig() = SpeechProviderConfig(
        providerId = "dashscope-native",
        baseUrl = "https://dashscope.aliyuncs.com",
        apiKey = "sk-test",
        model = "",
        inputModel = "qwen3-asr-flash",
        outputModel = "qwen3-asr-flash",
        presetId = "dashscope-asr"
    )

    private fun dashscopeTtsConfig() = SpeechProviderConfig(
        providerId = "dashscope-native",
        baseUrl = "https://dashscope.aliyuncs.com",
        apiKey = "sk-test",
        model = "",
        voice = "Cherry",
        inputModel = "qwen3-tts-flash",
        outputModel = "qwen3-tts-flash",
        presetId = "dashscope-tts"
    )

    private fun asrSuccessBody(text: String): String = JSONObject()
        .put(
            "output",
            JSONObject().put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().put(
                        "message",
                        JSONObject().put(
                            "content",
                            org.json.JSONArray().put(JSONObject().put("text", text))
                        )
                    )
                )
            )
        ).toString()

    private fun ttsSuccessBody(audioUrl: String): String = JSONObject()
        .put(
            "output",
            JSONObject().put(
                "audio",
                JSONObject().put("url", audioUrl)
            )
        ).toString()

    @Test
    fun asrPostsBase64AudioAndParsesTranscript() = runBlocking {
        val transport = FakeDashscopeTransport { _, _, _, _ ->
            DashscopeSpeechHttpResponse(200, asrSuccessBody("你好世界"), "application/json")
        }
        val provider = DashscopeSpeechInputProvider(transport = transport)
        val audio = "fake-wav".toByteArray(Charsets.UTF_8)
        val result = provider.transcribe(audio, "audio/wav", dashscopeAsrConfig())
        assertEquals("你好世界", result.text)
        assertTrue(result.isFinal)
        assertEquals(1, transport.requests.size)
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation",
            request.url
        )
        assertEquals("Bearer sk-test", request.headers["Authorization"])
        val body = JSONObject(request.body!!)
        assertEquals("qwen3-asr-flash", body.getString("model"))
        val audioValue = body.getJSONObject("input")
            .getJSONArray("messages").getJSONObject(0)
            .getJSONArray("content").getJSONObject(0)
            .getString("audio")
        assertTrue(audioValue.startsWith("data:audio/wav;base64,"))
    }

    @Test
    fun asrFailureIsHumanReadableWithoutStatusCode() = runBlocking {
        val transport = FakeDashscopeTransport { _, _, _, _ ->
            DashscopeSpeechHttpResponse(401, """{"code":"InvalidApiKey","message":"Invalid API-key provided."}""", "application/json")
        }
        val provider = DashscopeSpeechInputProvider(transport = transport)
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { provider.transcribe("x".toByteArray(), "audio/wav", dashscopeAsrConfig()) }
        }
        assertHumanReadable(error.message)
    }

    @Test
    fun asrBlankTranscriptIsHumanError() = runBlocking {
        val transport = FakeDashscopeTransport { _, _, _, _ ->
            DashscopeSpeechHttpResponse(200, asrSuccessBody("   "), "application/json")
        }
        val provider = DashscopeSpeechInputProvider(transport = transport)
        val error = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { provider.transcribe("x".toByteArray(), "audio/wav", dashscopeAsrConfig()) }
        }
        assertHumanReadable(error.message)
    }

    @Test
    fun ttsPostsTextAndDownloadsAudioUrl() = runBlocking {
        val audioUrl = "https://dashscope-result-bj.oss-cn-beijing.aliyuncs.com/test.wav"
        val transport = FakeDashscopeTransport { _, _, _, _ ->
            DashscopeSpeechHttpResponse(200, ttsSuccessBody(audioUrl), "application/json")
        }
        val provider = DashscopeSpeechOutputProvider(transport = transport)
        val result = provider.synthesize("你好", dashscopeTtsConfig())
        assertEquals("fake-wav-bytes", String(result.bytes, Charsets.UTF_8))
        assertEquals("audio/wav", result.mimeType)
        assertEquals(listOf(audioUrl), transport.downloads)
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        val body = JSONObject(request.body!!)
        assertEquals("qwen3-tts-flash", body.getString("model"))
        assertEquals("你好", body.getJSONObject("input").getString("text"))
        assertEquals("Cherry", body.getJSONObject("input").getString("voice"))
    }

    @Test
    fun ttsTooLongTextIsHumanError() = runBlocking {
        val transport = FakeDashscopeTransport { _, _, _, _ ->
            DashscopeSpeechHttpResponse(200, ttsSuccessBody("https://example.com/a.wav"), "application/json")
        }
        val provider = DashscopeSpeechOutputProvider(transport = transport)
        val error = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { provider.synthesize("字".repeat(601), dashscopeTtsConfig()) }
        }
        assertTrue(error.message!!.contains("600"))
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun ttsMissingAudioUrlIsHumanError() = runBlocking {
        val transport = FakeDashscopeTransport { _, _, _, _ ->
            DashscopeSpeechHttpResponse(200, JSONObject().put("output", JSONObject()).toString(), "application/json")
        }
        val provider = DashscopeSpeechOutputProvider(transport = transport)
        val error = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { provider.synthesize("你好", dashscopeTtsConfig()) }
        }
        assertHumanReadable(error.message)
    }

    @Test
    fun factoryRoutesByPresetAdapter() {
        val dashscopeAsr = SpeechProviderFactory.inputProvider(dashscopeAsrConfig())
        assertTrue(dashscopeAsr is DashscopeSpeechInputProvider)
        val dashscopeTts = SpeechProviderFactory.outputProvider(dashscopeTtsConfig())
        assertTrue(dashscopeTts is DashscopeSpeechOutputProvider)
        val openAiAsr = SpeechProviderFactory.inputProvider(
            SpeechProviderConfig(
                providerId = "openai-compatible",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-test",
                model = "",
                inputModel = "gpt-transcribe",
                outputModel = "gpt-transcribe",
                presetId = "openai-asr"
            )
        )
        assertTrue(openAiAsr is OpenAiCompatibleSpeechInputProvider)
        val manualTts = SpeechProviderFactory.outputProvider(
            SpeechProviderConfig(
                providerId = "openai-compatible",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-test",
                model = "",
                inputModel = "gpt-transcribe",
                outputModel = "gpt-4o-mini-tts",
                presetId = ""
            )
        )
        assertTrue(manualTts is OpenAiCompatibleSpeechOutputProvider)
    }
}
