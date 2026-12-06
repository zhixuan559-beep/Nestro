package app.nestro.media

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第八轮第 2 项第 ④ 步：两路视频原生适配分支单测（假传输挡住真实网络）。
 * 断言：请求体/响应路径与官方文档一致；失败只说人话，不含原始错误码与状态码；
 * 预置走原生分支，自定义配置仍走通用客户端。
 */
class VideoProviderAdaptersTest {

    private val forbiddenFragments = listOf(
        "HTTP", "401", "403", "404", "429", "500", "502", "503", "504",
        "UnknownHost", "SocketTimeout", "IllegalStateException"
    )

    private fun assertHumanReadable(result: String) {
        assertTrue("结果不能为空", result.isNotBlank())
        forbiddenFragments.forEach { fragment ->
            assertFalse("人话结果里不许出现原始错误码/异常名：$fragment（结果：$result）", result.contains(fragment))
        }
    }

    private class FakeVideoTransport(
        private val handler: (method: String, url: String, headers: Map<String, String>, body: String?) -> VideoHttpResponse,
        private val downloadBytes: ByteArray = "fake-mp4-bytes".toByteArray(Charsets.UTF_8)
    ) : VideoHttpTransport {
        data class RecordedRequest(
            val method: String,
            val url: String,
            val headers: Map<String, String>,
            val body: String?
        )

        val requests = mutableListOf<RecordedRequest>()
        val downloads = mutableListOf<Pair<String, Map<String, String>>>()

        override suspend fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?,
            timeoutMs: Int
        ): VideoHttpResponse {
            requests.add(RecordedRequest(method, url, headers, body))
            return handler(method, url, headers, body)
        }

        override suspend fun download(url: String, headers: Map<String, String>, outputFile: File): String? {
            downloads.add(url to headers)
            outputFile.writeBytes(downloadBytes)
            return "video/mp4"
        }

        override fun cancel() = Unit
    }

    private fun arkConfig() = MediaProviderConfig(
        providerId = "ark-seedance",
        displayName = "火山引擎 Ark · 即梦 Seedance",
        baseUrl = "https://ark.cn-beijing.volces.com/api/v3",
        apiKey = "test-key",
        videoGenerationModel = "doubao-seedance-2-5-260628"
    )

    private fun wanxiangConfig() = MediaProviderConfig(
        providerId = "dashscope-wanxiang",
        displayName = "阿里云百炼 · 万相",
        baseUrl = "https://dashscope.aliyuncs.com",
        apiKey = "test-key",
        videoGenerationModel = "wan2.7-t2v"
    )

    private fun genericConfig() = MediaProviderConfig(
        providerId = "openai-compatible-media",
        displayName = "自定义兼容服务",
        baseUrl = "https://example.invalid",
        apiKey = "test-key",
        videoGenerationModel = "some-video-model"
    )

    @Test
    fun arkSubmitUsesContentArrayAndPollsTaskToVideoUrl() = runBlocking {
        var polls = 0
        val transport = FakeVideoTransport { method, url, _, body ->
            when {
                method == "POST" && url.endsWith("contents/generations/tasks") ->
                    VideoHttpResponse(200, """{"id":"task-123","status":"queued"}""", "application/json")
                method == "GET" && url.endsWith("contents/generations/tasks/task-123") -> {
                    polls++
                    if (polls == 1) {
                        VideoHttpResponse(200, """{"id":"task-123","status":"running"}""", "application/json")
                    } else {
                        VideoHttpResponse(
                            200,
                            """{"id":"task-123","status":"succeeded","content":{"video_url":"https://example.invalid/clip.mp4"}}""",
                            "application/json"
                        )
                    }
                }
                else -> VideoHttpResponse(404, "{}", "application/json")
            }
        }
        val progress = mutableListOf<Int>()
        val output = ArkSeedanceVideoAdapter(arkConfig(), transport).generate("一只猫在月光下奔跑") { progress.add(it) }
        try {
            assertEquals("fake-mp4-bytes", output.readText(Charsets.UTF_8))
            assertEquals(100, progress.last())
            // 提交请求体：content[] 数组 + 文本提示词 + 预置默认值。
            val submit = transport.requests.first()
            assertEquals("POST", submit.method)
            assertTrue(submit.url.endsWith("contents/generations/tasks"))
            val submitJson = JSONObject(submit.body!!)
            assertEquals("doubao-seedance-2-5-260628", submitJson.getString("model"))
            val content = submitJson.getJSONArray("content")
            assertEquals(1, content.length())
            assertEquals("text", content.getJSONObject(0).getString("type"))
            assertEquals("一只猫在月光下奔跑", content.getJSONObject(0).getString("text"))
            assertEquals("720p", submitJson.getString("resolution"))
            assertEquals("16:9", submitJson.getString("ratio"))
            assertEquals(5, submitJson.getInt("duration"))
            // 轮询走了任务 id 路径；成品地址即 content.video_url。
            assertTrue(transport.requests.any { it.method == "GET" && it.url.endsWith("contents/generations/tasks/task-123") })
            assertEquals("https://example.invalid/clip.mp4", transport.downloads.single().first)
            // 成品是外域临时链接，不带 Key。
            assertFalse(transport.downloads.single().second.containsKey("Authorization"))
        } finally {
            output.delete()
        }
    }

    @Test
    fun arkSubmitWithBadKeyReportsHumanReason() {
        val transport = FakeVideoTransport { _, _, _, _ ->
            VideoHttpResponse(401, """{"error":{"message":"Incorrect API key"}}""", "application/json")
        }
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { ArkSeedanceVideoAdapter(arkConfig(), transport).generate("一只猫") }
        }
        assertEquals("Key 不对或已过期，请检查后重新填写", error.message)
        assertHumanReadable(error.message!!)
    }

    @Test
    fun arkFailedTaskReportsHumanReason() {
        val transport = FakeVideoTransport { method, _, _, _ ->
            if (method == "POST") {
                VideoHttpResponse(200, """{"id":"task-9","status":"queued"}""", "application/json")
            } else {
                VideoHttpResponse(200, """{"id":"task-9","status":"failed","error":{"message":"content policy"}}""", "application/json")
            }
        }
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { ArkSeedanceVideoAdapter(arkConfig(), transport).generate("一只猫") }
        }
        assertEquals("视频生成失败，请换个提示词再试", error.message)
        assertHumanReadable(error.message!!)
    }

    @Test
    fun wanxiangSubmitSendsAsyncHeaderAndReadsOutputVideoUrl() = runBlocking {
        var polls = 0
        val transport = FakeVideoTransport { method, url, _, body ->
            when {
                method == "POST" && url.endsWith("api/v1/services/aigc/video-generation/video-synthesis") ->
                    VideoHttpResponse(200, """{"output":{"task_id":"task-abc","task_status":"PENDING"},"request_id":"r-1"}""", "application/json")
                method == "GET" && url.endsWith("api/v1/tasks/task-abc") -> {
                    polls++
                    if (polls == 1) {
                        VideoHttpResponse(200, """{"output":{"task_id":"task-abc","task_status":"RUNNING"}}""", "application/json")
                    } else {
                        VideoHttpResponse(
                            200,
                            """{"output":{"task_id":"task-abc","task_status":"SUCCEEDED","video_url":"https://example.invalid/wan.mp4"}}""",
                            "application/json"
                        )
                    }
                }
                else -> VideoHttpResponse(404, "{}", "application/json")
            }
        }
        val progress = mutableListOf<Int>()
        val output = DashscopeWanxiangVideoAdapter(wanxiangConfig(), transport).generate("一只猫在月光下奔跑") { progress.add(it) }
        try {
            assertEquals("fake-mp4-bytes", output.readText(Charsets.UTF_8))
            assertEquals(100, progress.last())
            val submit = transport.requests.first()
            assertEquals("POST", submit.method)
            // 百炼异步调用必须带 X-DashScope-Async: enable，否则服务商直接拒同步调用。
            assertEquals("enable", submit.headers["X-DashScope-Async"])
            val submitJson = JSONObject(submit.body!!)
            assertEquals("wan2.7-t2v", submitJson.getString("model"))
            assertEquals("一只猫在月光下奔跑", submitJson.getJSONObject("input").getString("prompt"))
            assertEquals("720P", submitJson.getJSONObject("parameters").getString("resolution"))
            assertEquals("16:9", submitJson.getJSONObject("parameters").getString("ratio"))
            assertEquals(5, submitJson.getJSONObject("parameters").getInt("duration"))
            assertTrue(transport.requests.any { it.method == "GET" && it.url.endsWith("api/v1/tasks/task-abc") })
            assertEquals("https://example.invalid/wan.mp4", transport.downloads.single().first)
            assertFalse(transport.downloads.single().second.containsKey("Authorization"))
        } finally {
            output.delete()
        }
    }

    @Test
    fun wanxiangFailedTaskReportsHumanReason() {
        val transport = FakeVideoTransport { method, _, _, _ ->
            if (method == "POST") {
                VideoHttpResponse(200, """{"output":{"task_id":"task-7","task_status":"PENDING"}}""", "application/json")
            } else {
                VideoHttpResponse(200, """{"output":{"task_id":"task-7","task_status":"FAILED"}}""", "application/json")
            }
        }
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { DashscopeWanxiangVideoAdapter(wanxiangConfig(), transport).generate("一只猫") }
        }
        assertEquals("视频生成失败，请换个提示词再试", error.message)
        assertHumanReadable(error.message!!)
    }

    @Test
    fun wanxiangMissingTaskIdReportsHumanReason() {
        val transport = FakeVideoTransport { _, _, _, _ ->
            VideoHttpResponse(200, """{"output":{}}""", "application/json")
        }
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { DashscopeWanxiangVideoAdapter(wanxiangConfig(), transport).generate("一只猫") }
        }
        assertEquals("视频服务没有返回有效任务 ID", error.message)
        assertHumanReadable(error.message!!)
    }

    @Test
    fun factoryRoutesPresetAdaptersAndLeavesGenericAlone() {
        val transport = FakeVideoTransport { _, _, _, _ -> VideoHttpResponse(200, "{}", "application/json") }
        assertTrue(VideoGenerationAdapterFactory.adapterFor(arkConfig(), transport) is ArkSeedanceVideoAdapter)
        assertTrue(VideoGenerationAdapterFactory.adapterFor(wanxiangConfig(), transport) is DashscopeWanxiangVideoAdapter)
        assertNull(VideoGenerationAdapterFactory.adapterFor(genericConfig(), transport))
        assertNull(VideoGenerationAdapterFactory.adapterFor(genericConfig().copy(providerId = "some-unknown-preset"), transport))
    }

    @Test
    fun clientDispatchUsesNativeAdapterForArkPreset() = runBlocking {
        val transport = FakeVideoTransport { method, url, _, _ ->
            when {
                method == "POST" -> VideoHttpResponse(200, """{"id":"task-1","status":"queued"}""", "application/json")
                method == "GET" -> VideoHttpResponse(
                    200,
                    """{"id":"task-1","status":"succeeded","content":{"video_url":"https://example.invalid/c.mp4"}}""",
                    "application/json"
                )
                else -> VideoHttpResponse(404, "{}", "application/json")
            }
        }
        val output = MediaVideoGenerationClient(arkConfig(), transport).generate("一只猫")
        try {
            assertEquals("fake-mp4-bytes", output.readText(Charsets.UTF_8))
            // 走的是原生分支：提交命中了 Ark 任务接口，而非通用 video/generations 路径。
            assertTrue(transport.requests.any { it.url.endsWith("contents/generations/tasks") })
            assertFalse(transport.requests.any { it.url.contains("video/generations") })
        } finally {
            output.delete()
        }
    }

    @Test
    fun videoProbePathUsesRealListEndpoints() {
        // Ark 没有任务列表接口，探针改查 OpenAI 兼容的模型列表；百炼查可部署模型列表（官方在位）。
        assertEquals("models", VideoProviderPresetCatalog.probePath(VideoProviderAdapter.ARK_SEEDANCE))
        assertEquals(
            "api/v1/deployments/models?page_no=1&page_size=1",
            VideoProviderPresetCatalog.probePath(VideoProviderAdapter.DASHSCOPE_WANXIANG)
        )
    }
}
