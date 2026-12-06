package app.nestro.media

import app.nestro.model.ModelConnectionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * 第八轮第 2 项第 ④ 步：视频预置厂家的原生适配分支（2026-12-06，官方文档逐条核对）。
 *
 * - 火山 Ark 即梦 Seedance：POST {base}/contents/generations/tasks，
 *   body {model, content:[{type:"text", text}], resolution, ratio, duration, watermark}；
 *   任务对象取 .id；GET .../tasks/{id} 轮询 status（queued/running/succeeded/failed/expired/cancelled），
 *   成品 content.video_url（24 小时有效）。来源：火山方舟官方文档（2026-12-03 核对）
 *   ＋ Seedance 2.5 API 实测文（status 与 content.video_url 字段一致）。
 * - 阿里百炼万相 Wan2.7-T2V：POST {base}/api/v1/services/aigc/video-generation/video-synthesis，
 *   头 X-DashScope-Async: enable，body {model, input:{prompt}, parameters:{...}}；
 *   返回 output.task_id；GET .../api/v1/tasks/{task_id} 轮询 output.task_status
 *   （PENDING/RUNNING/SUCCEEDED/FAILED/CANCELED/UNKNOWN），成品 output.video_url（24 小时有效）。
 *   来源：阿里云 Model Studio Wan2.7-T2V API Reference（2026-12-06 直读官方页）。
 *   注意：旧域名 https://dashscope.aliyuncs.com 仍可用（官方 Base URL 文档原文）。
 *
 * 通用视频客户端（MediaVideoGenerationClient）表达不了 Ark 的 content[] 请求体、
 * 读不到百炼 output.task_id / output.video_url 嵌套路径、发不了 X-DashScope-Async 头，
 * 所以两家各走专用适配器；通用客户端只留给自定义 OpenAI 兼容配置。
 * 失败只说人话：状态码与异常一律走 ModelConnectionService 的人话映射，
 * 绝不把原始错误码、状态码、异常原文带给用户。
 * 第十轮第 2 项新增三家（2026-12-07 直读官方文档，口径见 VideoProviderPresetCatalog 注释）：
 * MiniMax 海螺 content[] 提交 + task.content.url；Runway text_to_video + 版本头 + output[0]；
 * 硅基流动（平台托管）video/submit + POST video/status + results.videos[0].url。
 * GitHub 现成实现核查（2026-12-06）：官方只有 Python SDK（volcenginesdkarkruntime、
 * dashscope），无 Kotlin/Android 原生客户端可借；故按官方 HTTP 契约手写本文件。
 */
data class VideoHttpResponse(val status: Int, val body: String, val contentType: String?)

/**
 * 视频适配器的 HTTP 层：可注入，供单测用假实现挡住真实网络。
 * request 一律返回状态码与响应体原文（不抛错、不判 2xx），由调用方按状态码给人话。
 */
interface VideoHttpTransport {
    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int = 30_000
    ): VideoHttpResponse

    /** 把成品下载到 outputFile；返回响应 Content-Type。URL 安全检查由实现方负责。 */
    suspend fun download(url: String, headers: Map<String, String>, outputFile: File): String?
    fun cancel()
}

/** 视频生成适配器：提交任务 → 轮询 → 下载成品，全程异步。 */
interface VideoGenerationAdapter {
    suspend fun generate(prompt: String, onProgress: (Int) -> Unit = {}): File
    fun cancel()
}

class HttpUrlConnectionVideoTransport : VideoHttpTransport {
    private val active = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int
    ): VideoHttpResponse = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法建立视频服务连接")
        active.add(connection)
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = timeoutMs
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_JSON_BYTES) { "视频服务响应超过 2 MB" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            VideoHttpResponse(status, bytes.toString(Charsets.UTF_8), connection.contentType)
        } finally {
            active.remove(connection)
            connection.disconnect()
        }
    }

    override suspend fun download(url: String, headers: Map<String, String>, outputFile: File): String? =
        withContext(Dispatchers.IO) {
            val uri = URI(url)
            require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.userInfo == null && uri.rawFragment == null) { "视频成品地址必须是有效 HTTPS URL" }
            val host = uri.host.lowercase()
            require(host !in setOf("localhost", "localhost.localdomain")) { "视频成品地址不能指向本机地址" }
            val resolved = java.net.InetAddress.getAllByName(host)
            require(resolved.isNotEmpty() && resolved.none {
                it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                    it.isSiteLocalAddress || it.isMulticastAddress
            }) { "视频成品地址不能指向本地或内网地址" }
            val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法下载视频成品")
            active.add(connection)
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 120_000
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                connection.setRequestProperty("Accept", "video/mp4,video/*,application/octet-stream")
                val status = connection.responseCode
                require(status in 200..299) { "视频成品下载失败" }
                val mime = connection.contentType.orEmpty().substringBefore(';').lowercase()
                require(mime.startsWith("video/") || mime == "application/octet-stream") {
                    "视频服务返回的成品不是视频文件"
                }
                val declared = connection.contentLengthLong
                require(declared <= MAX_VIDEO_BYTES) { "视频成品超过 1 GB 限制" }
                connection.inputStream.use { input ->
                    outputFile.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_VIDEO_BYTES) { "视频成品超过 1 GB 限制" }
                            out.write(buffer, 0, count)
                        }
                        out.fd.sync()
                    }
                }
                mime
            } finally {
                active.remove(connection)
                connection.disconnect()
            }
        }

    override fun cancel() {
        active.forEach { runCatching { it.disconnect() } }
    }

    private companion object {
        const val MAX_JSON_BYTES = 2 * 1024 * 1024
        const val MAX_VIDEO_BYTES = 1_000_000_000L
    }
}

/** 按预置 adapter 分发：预置厂家走原生分支，其余（自定义兼容配置）返回 null，走通用客户端。 */
object VideoGenerationAdapterFactory {
    fun adapterFor(
        config: MediaProviderConfig,
        transport: VideoHttpTransport = HttpUrlConnectionVideoTransport()
    ): VideoGenerationAdapter? =
        when (VideoProviderPresetCatalog.byId(config.providerId)?.adapter) {
            VideoProviderAdapter.ARK_SEEDANCE -> ArkSeedanceVideoAdapter(config, transport)
            VideoProviderAdapter.DASHSCOPE_WANXIANG -> DashscopeWanxiangVideoAdapter(config, transport)
            VideoProviderAdapter.MINIMAX_HAILUO -> MiniMaxHailuoVideoAdapter(config, transport)
            VideoProviderAdapter.RUNWAY -> RunwayVideoAdapter(config, transport)
            VideoProviderAdapter.SILICONFLOW_WAN -> SiliconFlowWanVideoAdapter(config, transport)
            null -> null
        }
}

/** 轮询结果：等着 / 成了（带成品地址）/ 败了（带人话原因）。 */
private sealed interface VideoPollResult {
    data object Pending : VideoPollResult
    data class Succeeded(val videoUrl: String) : VideoPollResult
    data class Failed(val reason: String) : VideoPollResult
}

private const val MAX_STATUS_POLLS = 120
private const val POLL_INTERVAL_MS = 5_000L

/** 提交一次视频任务：非 2xx 一律按状态码说人话；响应不是 JSON 也只说人话。 */
private suspend fun submitVideoTask(
    transport: VideoHttpTransport,
    url: String,
    headers: Map<String, String>,
    body: String
): JSONObject {
    val response = runCatching { transport.request("POST", url, headers, body) }
        .getOrElse { throw humanizeTransportError(it) }
    if (response.status !in 200..299) {
        throw IllegalStateException(ModelConnectionService.humanizeHttpStatus(response.status))
    }
    return runCatching { JSONObject(response.body) }
        .getOrElse { throw IllegalStateException("视频服务返回了看不懂的内容，请稍后再试") }
}

/**
 * 传输层异常转人话：require/error 抛出的已是定好的人话原文，直接放行；
 * 其余（网络异常等）才走人话映射，避免把准话换成错话。
 */
private fun humanizeTransportError(error: Throwable): Throwable =
    if (error is IllegalStateException || error is IllegalArgumentException) error
    else IllegalStateException(ModelConnectionService.humanizeTestError(error))

/** 轮询任务直到出成品或失败；120 次 × 5 秒约 10 分钟上限（万相官方称通常 1–5 分钟）。 */
private suspend fun pollVideoResult(
    transport: VideoHttpTransport,
    pollUrl: String,
    headers: Map<String, String>,
    onProgress: (Int) -> Unit,
    method: String = "GET",
    body: String? = null,
    interpret: (JSONObject) -> VideoPollResult
): String {
    for (attempt in 0 until MAX_STATUS_POLLS) {
        val response = runCatching { transport.request(method, pollUrl, headers, body, 25_000) }
            .getOrElse { throw humanizeTransportError(it) }
        if (response.status !in 200..299) {
            throw IllegalStateException(ModelConnectionService.humanizeHttpStatus(response.status))
        }
        val json = runCatching { JSONObject(response.body) }
            .getOrElse { throw IllegalStateException("视频服务返回了看不懂的内容，请稍后再试") }
        when (val outcome = interpret(json)) {
            is VideoPollResult.Succeeded -> return outcome.videoUrl
            is VideoPollResult.Failed -> throw IllegalStateException(outcome.reason)
            VideoPollResult.Pending -> { /* 继续等 */ }
        }
        onProgress((8 + ((attempt + 1).toFloat() / MAX_STATUS_POLLS * 78f)).toInt())
        if (attempt < MAX_STATUS_POLLS - 1) delay(POLL_INTERVAL_MS)
    }
    error("视频生成时间太长，请稍后再试")
}

/** 下载成品：成品地址是服务商签发的临时链接，不过 Key；只有同域才带认证头。 */
private suspend fun downloadVideoResult(
    transport: VideoHttpTransport,
    videoUrl: String,
    config: MediaProviderConfig
): File {
    val output = File.createTempFile("nestro-generated-", ".mp4")
    try {
        val apiHost = runCatching { URI(config.baseUrl).host }.getOrNull()
        val videoHost = runCatching { URI(videoUrl).host }.getOrNull()
        val headers = if (apiHost != null && apiHost.equals(videoHost, ignoreCase = true)) {
            mapOf(config.videoAuthHeader to config.videoAuthPrefix + config.apiKey)
        } else {
            emptyMap()
        }
        runCatching { transport.download(videoUrl, headers, output) }
            .getOrElse { e -> throw humanizeTransportError(e) }
        require(output.isFile && output.length() > 0) { "视频服务返回空文件" }
        return output
    } catch (error: Throwable) {
        output.delete()
        throw error
    }
}

private fun encodePathSegment(value: String): String =
    java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

private fun requireValidVideoTask(
    config: MediaProviderConfig,
    prompt: String
) {
    config.validate()
    require(config.videoGenerationModel.isNotBlank()) { "当前服务商尚未配置视频生成模型 ID" }
    require(prompt.isNotBlank() && prompt.length <= 12_000) { "视频提示词为空或超过 12,000 字" }
}

/**
 * 火山 Ark 即梦 Seedance 原生适配。
 * 文生视频只发 content:[{type:"text", text}] 一项；720p / 16:9 / 5 秒 / 带水印是预置默认值。
 */
class ArkSeedanceVideoAdapter(
    private val config: MediaProviderConfig,
    private val transport: VideoHttpTransport = HttpUrlConnectionVideoTransport()
) : VideoGenerationAdapter {
    override suspend fun generate(prompt: String, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            requireValidVideoTask(config, prompt)
            onProgress(3)
            val base = config.baseUrl.trimEnd('/')
            val headers = mapOf(config.videoAuthHeader to config.videoAuthPrefix + config.apiKey)
            val body = JSONObject()
                .put("model", config.videoGenerationModel)
                .put(
                    "content",
                    JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
                )
                .put("resolution", "720p")
                .put("ratio", "16:9")
                .put("duration", 5)
                .put("watermark", true)
                .toString()
            val created = submitVideoTask(transport, "$base/contents/generations/tasks", headers, body)
            val taskId = created.optString("id").trim()
            if (!taskId.matches(Regex("[A-Za-z0-9._~-]{1,240}"))) {
                throw IllegalStateException("视频服务没有返回有效任务 ID")
            }
            val videoUrl = pollVideoResult(
                transport,
                "$base/contents/generations/tasks/${encodePathSegment(taskId)}",
                headers,
                onProgress
            ) { json ->
                when (json.optString("status").lowercase()) {
                    "succeeded" -> {
                        val url = json.optJSONObject("content")?.optString("video_url").orEmpty()
                        if (url.isNotBlank()) VideoPollResult.Succeeded(url)
                        else VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    }
                    "failed", "expired", "cancelled" -> VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    else -> VideoPollResult.Pending
                }
            }
            val output = downloadVideoResult(transport, videoUrl, config)
            onProgress(100)
            output
        }

    override fun cancel() {
        transport.cancel()
    }
}

/**
 * 阿里百炼万相 Wan2.7-T2V 原生适配。
 * 提交必须带 X-DashScope-Async: enable（否则服务商直接拒同步调用）；
 * 720P / 16:9 / 5 秒是预置默认值，prompt_extend 沿用官方默认开启。
 */
class DashscopeWanxiangVideoAdapter(
    private val config: MediaProviderConfig,
    private val transport: VideoHttpTransport = HttpUrlConnectionVideoTransport()
) : VideoGenerationAdapter {
    override suspend fun generate(prompt: String, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            requireValidVideoTask(config, prompt)
            onProgress(3)
            val base = config.baseUrl.trimEnd('/')
            val headers = mapOf(
                config.videoAuthHeader to config.videoAuthPrefix + config.apiKey,
                "X-DashScope-Async" to "enable"
            )
            val body = JSONObject()
                .put("model", config.videoGenerationModel)
                .put("input", JSONObject().put("prompt", prompt))
                .put(
                    "parameters",
                    JSONObject()
                        .put("resolution", "720P")
                        .put("ratio", "16:9")
                        .put("duration", 5)
                        .put("prompt_extend", true)
                        .put("watermark", false)
                )
                .toString()
            val created = submitVideoTask(
                transport,
                "$base/api/v1/services/aigc/video-generation/video-synthesis",
                headers,
                body
            )
            val taskId = created.optJSONObject("output")?.optString("task_id").orEmpty().trim()
            if (!taskId.matches(Regex("[A-Za-z0-9._~-]{1,240}"))) {
                throw IllegalStateException("视频服务没有返回有效任务 ID")
            }
            val videoUrl = pollVideoResult(
                transport,
                "$base/api/v1/tasks/${encodePathSegment(taskId)}",
                headers,
                onProgress
            ) { json ->
                val output = json.optJSONObject("output")
                if (output == null) {
                    VideoPollResult.Pending
                } else when (output.optString("task_status")) {
                    "SUCCEEDED" -> {
                        val url = output.optString("video_url")
                        if (url.isNotBlank()) VideoPollResult.Succeeded(url)
                        else VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    }
                    "FAILED", "CANCELED" -> VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    "UNKNOWN" -> VideoPollResult.Failed("视频任务找不到了，请重新生成")
                    else -> VideoPollResult.Pending
                }
            }
            val output = downloadVideoResult(transport, videoUrl, config)
            onProgress(100)
            output
        }

    override fun cancel() {
        transport.cancel()
    }
}

/**
 * 第十轮第 2 项：MiniMax 海螺原生适配（官方 Create/Query Task 页，2026-12-07 直读）。
 * 文生视频只发 content:[{type:"text", text}] 一项；768P / 16:9 / 5 秒是预置默认值
 * （文生视频 ratio 必填且不能 adaptive）。提交返回 task_id，轮询 task.status，
 * 成品 task.content.url；响应也兼容 flat 形态（字段在顶层）。
 */
class MiniMaxHailuoVideoAdapter(
    private val config: MediaProviderConfig,
    private val transport: VideoHttpTransport = HttpUrlConnectionVideoTransport()
) : VideoGenerationAdapter {
    override suspend fun generate(prompt: String, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            requireValidVideoTask(config, prompt)
            onProgress(3)
            val base = config.baseUrl.trimEnd('/')
            val headers = mapOf(config.videoAuthHeader to config.videoAuthPrefix + config.apiKey)
            val body = JSONObject()
                .put("model", config.videoGenerationModel)
                .put(
                    "content",
                    JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
                )
                .put("resolution", "768P")
                .put("duration", 5)
                .put("ratio", "16:9")
                .toString()
            val created = submitVideoTask(transport, "$base/v2/video_generation", headers, body)
            val taskId = created.optString("task_id").trim()
                .ifBlank { created.optJSONObject("task")?.optString("id").orEmpty().trim() }
            if (!taskId.matches(Regex("[A-Za-z0-9._~-]{1,240}"))) {
                throw IllegalStateException("视频服务没有返回有效任务 ID")
            }
            val videoUrl = pollVideoResult(
                transport,
                "$base/v2/query/video_generation/${encodePathSegment(taskId)}",
                headers,
                onProgress
            ) { json ->
                val task = json.optJSONObject("task") ?: json
                when (task.optString("status").lowercase()) {
                    "succeeded" -> {
                        val url = task.optJSONObject("content")?.optString("url").orEmpty()
                        if (url.isNotBlank()) VideoPollResult.Succeeded(url)
                        else VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    }
                    "failed", "cancelled" -> VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    else -> VideoPollResult.Pending
                }
            }
            val output = downloadVideoResult(transport, videoUrl, config)
            onProgress(100)
            output
        }

    override fun cancel() {
        transport.cancel()
    }
}

/**
 * 第十轮第 2 项：Runway 原生适配（官方 Using the API / Models 页，2026-12-07 直读）。
 * 文生视频 POST {base}/text_to_video {model, promptText, ratio, duration}，
 * 每请求带 X-Runway-Version 头；轮询 GET {base}/tasks/{id}，
 * status SUCCEEDED 时成品 output[0]。1280:720 / 5 秒是预置默认值。
 */
class RunwayVideoAdapter(
    private val config: MediaProviderConfig,
    private val transport: VideoHttpTransport = HttpUrlConnectionVideoTransport()
) : VideoGenerationAdapter {
    override suspend fun generate(prompt: String, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            requireValidVideoTask(config, prompt)
            onProgress(3)
            val base = config.baseUrl.trimEnd('/')
            val headers = mapOf(
                config.videoAuthHeader to config.videoAuthPrefix + config.apiKey,
                "X-Runway-Version" to VideoProviderPresetCatalog.RUNWAY_API_VERSION
            )
            val body = JSONObject()
                .put("model", config.videoGenerationModel)
                .put("promptText", prompt)
                .put("ratio", "1280:720")
                .put("duration", 5)
                .toString()
            val created = submitVideoTask(transport, "$base/text_to_video", headers, body)
            val taskId = created.optString("id").trim()
            if (!taskId.matches(Regex("[A-Za-z0-9._~-]{1,240}"))) {
                throw IllegalStateException("视频服务没有返回有效任务 ID")
            }
            val videoUrl = pollVideoResult(
                transport,
                "$base/tasks/${encodePathSegment(taskId)}",
                headers,
                onProgress
            ) { json ->
                when (json.optString("status").uppercase()) {
                    "SUCCEEDED" -> {
                        val url = json.optJSONArray("output")?.optString(0).orEmpty()
                        if (url.isNotBlank()) VideoPollResult.Succeeded(url)
                        else VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    }
                    "FAILED", "CANCELLED" -> VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    else -> VideoPollResult.Pending
                }
            }
            val output = downloadVideoResult(transport, videoUrl, config)
            onProgress(100)
            output
        }

    override fun cancel() {
        transport.cancel()
    }
}

/**
 * 第十轮第 2 项：硅基流动（平台托管）万相适配（官方 OpenAPI，2026-12-07 直读）。
 * POST {base}/video/submit {model, prompt, image_size} 返回 requestId；
 * 状态用 POST {base}/video/status {requestId} 轮询（与别家 GET 不同），
 * status Succeed 时成品 results.videos[0].url（链接 1 小时有效）。
 */
class SiliconFlowWanVideoAdapter(
    private val config: MediaProviderConfig,
    private val transport: VideoHttpTransport = HttpUrlConnectionVideoTransport()
) : VideoGenerationAdapter {
    override suspend fun generate(prompt: String, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            requireValidVideoTask(config, prompt)
            onProgress(3)
            val base = config.baseUrl.trimEnd('/')
            val headers = mapOf(config.videoAuthHeader to config.videoAuthPrefix + config.apiKey)
            val body = JSONObject()
                .put("model", config.videoGenerationModel)
                .put("prompt", prompt)
                .put("image_size", "1280x720")
                .toString()
            val created = submitVideoTask(transport, "$base/video/submit", headers, body)
            val requestId = created.optString("requestId").trim()
            if (!requestId.matches(Regex("[A-Za-z0-9._~-]{1,240}"))) {
                throw IllegalStateException("视频服务没有返回有效任务 ID")
            }
            val statusBody = JSONObject().put("requestId", requestId).toString()
            val videoUrl = pollVideoResult(
                transport,
                "$base/video/status",
                headers,
                onProgress,
                method = "POST",
                body = statusBody
            ) { json ->
                when (json.optString("status")) {
                    "Succeed" -> {
                        val url = json.optJSONObject("results")
                            ?.optJSONArray("videos")?.optJSONObject(0)?.optString("url").orEmpty()
                        if (url.isNotBlank()) VideoPollResult.Succeeded(url)
                        else VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    }
                    "Failed" -> VideoPollResult.Failed("视频生成失败，请换个提示词再试")
                    else -> VideoPollResult.Pending
                }
            }
            val output = downloadVideoResult(transport, videoUrl, config)
            onProgress(100)
            output
        }

    override fun cancel() {
        transport.cancel()
    }
}
