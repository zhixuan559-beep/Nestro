package app.nestro.media

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 第十轮第 2 项：图片五家原生适配分支单测（假传输挡住真实网络）。
 * 断言请求形态/响应解析与官方文档一致；测试入口走真实最小生成路径；
 * 失败只说人话。图片配置独立槽位由仪器化测试覆盖（不顶掉视频）。
 */
class ImageGenerationAdaptersTest {

    private class FakeImageTransport(
        private val handler: (url: String, headers: Map<String, String>, body: String?) -> ImageHttpResponse
    ) : ImageHttpTransport {
        data class RecordedRequest(val url: String, val headers: Map<String, String>, val body: String?)

        val requests = mutableListOf<RecordedRequest>()
        val downloads = mutableListOf<Pair<String, Map<String, String>>>()

        override suspend fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?,
            timeoutMs: Int
        ): ImageHttpResponse {
            requests.add(RecordedRequest(url, headers, body))
            return handler(url, headers, body)
        }

        override suspend fun downloadBytes(url: String, headers: Map<String, String>): ByteArray {
            downloads.add(url to headers)
            return "fake-png-bytes".toByteArray(Charsets.UTF_8)
        }

        override fun cancel() = Unit
    }

    private fun config(presetId: String): ImageProviderConfig {
        val preset = ImageProviderPresetCatalog.byId(presetId)!!
        return ImageProviderConfig(
            presetId = preset.id,
            displayName = preset.displayName,
            baseUrl = preset.baseUrl,
            apiKey = "test-key",
            model = preset.suggestedModels.first()
        )
    }

    private fun b64(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    @Test
    fun openAiGeneratesAndDecodesBase64() = runBlocking {
        val transport = FakeImageTransport { _, _, _ ->
            ImageHttpResponse(200, """{"data":[{"b64_json":"${b64("openai-png")}"}]}""", "application/json")
        }
        val bytes = OpenAiImageAdapter(config("openai-image"), transport).generate("一只猫")
        assertEquals("openai-png", bytes.toString(Charsets.UTF_8))
        val request = transport.requests.single()
        assertTrue(request.url.endsWith("/v1/images/generations"))
        assertEquals("Bearer test-key", request.headers["Authorization"])
        val body = JSONObject(request.body!!)
        assertEquals("gpt-image-2.6-flare", body.getString("model"))
        assertEquals(1, body.getInt("n"))
        assertEquals("1024x1024", body.getString("size"))
    }

    @Test
    fun arkSeedreamDownloadsReturnedUrlWithoutKey() = runBlocking {
        val transport = FakeImageTransport { _, _, _ ->
            ImageHttpResponse(200, """{"data":[{"url":"https://example.invalid/seedream.png"}]}""", "application/json")
        }
        val bytes = ArkSeedreamImageAdapter(config("ark-seedream"), transport).generate("一只猫")
        assertEquals("fake-png-bytes", bytes.toString(Charsets.UTF_8))
        val body = JSONObject(transport.requests.single().body!!)
        assertEquals("doubao-seedream-5-5-261028", body.getString("model"))
        assertEquals("url", body.getString("response_format"))
        assertEquals("https://example.invalid/seedream.png", transport.downloads.single().first)
        assertFalse(transport.downloads.single().second.containsKey("Authorization"))
    }

    @Test
    fun dashscopeWanReadsNestedImageUrl() = runBlocking {
        val transport = FakeImageTransport { _, _, _ ->
            ImageHttpResponse(
                200,
                """{"output":{"choices":[{"message":{"content":[{"image":"https://example.invalid/wan.png","type":"image"}]}}]}}""",
                "application/json"
            )
        }
        val bytes = DashscopeWanImageAdapter(config("dashscope-wan-image"), transport).generate("一只猫")
        assertEquals("fake-png-bytes", bytes.toString(Charsets.UTF_8))
        val request = transport.requests.single()
        assertTrue(request.url.endsWith("api/v1/services/aigc/multimodal-generation/generation"))
        val body = JSONObject(request.body!!)
        assertEquals("wan2.6-t2i", body.getString("model"))
        assertEquals(1, body.getJSONObject("parameters").getInt("n"))
        assertEquals("https://example.invalid/wan.png", transport.downloads.single().first)
    }

    @Test
    fun geminiInteractionsReadsOutputImageData() = runBlocking {
        val transport = FakeImageTransport { _, _, _ ->
            ImageHttpResponse(
                200,
                """{"interaction":{"output_image":{"data":"${b64("gemini-png")}","mime_type":"image/png"}}}""",
                "application/json"
            )
        }
        val bytes = GeminiImageAdapter(config("gemini-image"), transport).generate("一只猫")
        assertEquals("gemini-png", bytes.toString(Charsets.UTF_8))
        val request = transport.requests.single()
        assertTrue(request.url.endsWith("/v1beta/interactions"))
        assertEquals("test-key", request.headers["x-goog-api-key"])
        assertEquals("2026-05-20", request.headers["Api-Revision"])
        val body = JSONObject(request.body!!)
        assertEquals("gemini-nano-banana-2.1", body.getString("model"))
        assertEquals("text", body.getJSONArray("input").getJSONObject(0).getString("type"))
    }

    @Test
    fun siliconFlowReadsImagesUrl() = runBlocking {
        val transport = FakeImageTransport { _, _, _ ->
            ImageHttpResponse(200, """{"images":[{"url":"https://example.invalid/flux.png"}]}""", "application/json")
        }
        val bytes = SiliconFlowImageAdapter(config("siliconflow-image"), transport).generate("一只猫")
        assertEquals("fake-png-bytes", bytes.toString(Charsets.UTF_8))
        val body = JSONObject(transport.requests.single().body!!)
        assertEquals("black-forest-labs/FLUX.2-pro", body.getString("model"))
        assertEquals("512x512", body.getString("image_size"))
        assertEquals("https://example.invalid/flux.png", transport.downloads.single().first)
    }

    @Test
    fun factoryRoutesAllPresetsAndTestPathIsRealGeneration() = runBlocking {
        val transport = FakeImageTransport { _, _, _ ->
            ImageHttpResponse(200, """{"data":[{"b64_json":"${b64("ok")}"}]}""", "application/json")
        }
        assertTrue(ImageGenerationAdapterFactory.adapterFor(config("openai-image"), transport) is OpenAiImageAdapter)
        assertTrue(ImageGenerationAdapterFactory.adapterFor(config("ark-seedream"), transport) is ArkSeedreamImageAdapter)
        assertTrue(ImageGenerationAdapterFactory.adapterFor(config("dashscope-wan-image"), transport) is DashscopeWanImageAdapter)
        assertTrue(ImageGenerationAdapterFactory.adapterFor(config("gemini-image"), transport) is GeminiImageAdapter)
        assertTrue(ImageGenerationAdapterFactory.adapterFor(config("siliconflow-image"), transport) is SiliconFlowImageAdapter)
        assertNull(
            ImageGenerationAdapterFactory.adapterFor(
                config("openai-image").copy(presetId = "unknown-image"), transport
            )
        )
        // 测试入口走真实最小生成：确实发了一次生图请求，结果说人话。
        val result = ImageGenerationAdapterFactory.testConnection(config("openai-image"), transport)
        assertTrue(result.startsWith("连接成功"))
        assertEquals(1, transport.requests.size)
        assertTrue(transport.requests.single().body!!.contains("red dot"))
    }

    @Test
    fun badKeyTestReportsHumanReason() = runBlocking {
        val transport = FakeImageTransport { _, _, _ ->
            ImageHttpResponse(401, """{"error":{"message":"Incorrect API key"}}""", "application/json")
        }
        val result = ImageGenerationAdapterFactory.testConnection(config("openai-image"), transport)
        assertEquals("Key 不对或已过期，请检查后重新填写", result)
        assertFalse(result.contains("401"))
    }
}
