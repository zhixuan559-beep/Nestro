package app.nestro.media

import app.nestro.model.ModelConnectionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * 第十轮第 2 项：图片预置厂家的原生适配分支（2026-12-07，官方文档逐条核对，
 * 口径见 ImageProviderPresetCatalog 注释）。五家都是同步生图：
 * OpenAI / Gemini 返回 Base64，Ark / 百炼 / 硅基流动返回临时图片链接需下载。
 * 失败只说人话：状态码与异常一律走 ModelConnectionService 的人话映射，
 * 绝不把原始错误码、状态码、异常原文带给用户。
 */
data class ImageHttpResponse(val status: Int, val body: String, val contentType: String?)

/** 图片适配器的 HTTP 层：可注入，供单测用假实现挡住真实网络。 */
interface ImageHttpTransport {
    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int = 120_000
    ): ImageHttpResponse

    /** 把成品图片下载为字节；URL 安全检查由实现方负责。 */
    suspend fun downloadBytes(url: String, headers: Map<String, String>): ByteArray
    fun cancel()
}

/** 图片生成适配器：同步生成一张图，返回图片字节。 */
interface ImageGenerationAdapter {
    suspend fun generate(prompt: String): ByteArray
    fun cancel()
}

class HttpUrlConnectionImageTransport : ImageHttpTransport {
    private val active = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int
    ): ImageHttpResponse = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法建立图片服务连接")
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
                    require(output.size() + count <= MAX_JSON_BYTES) { "图片服务响应过大" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            ImageHttpResponse(status, bytes.toString(Charsets.UTF_8), connection.contentType)
        } finally {
            active.remove(connection)
            connection.disconnect()
        }
    }

    override suspend fun downloadBytes(url: String, headers: Map<String, String>): ByteArray =
        withContext(Dispatchers.IO) {
            val uri = URI(url)
            require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.userInfo == null && uri.rawFragment == null) { "图片成品地址必须是有效 HTTPS URL" }
            val host = uri.host.lowercase()
            require(host !in setOf("localhost", "localhost.localdomain")) { "图片成品地址不能指向本机地址" }
            val resolved = java.net.InetAddress.getAllByName(host)
            require(resolved.isNotEmpty() && resolved.none {
                it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                    it.isSiteLocalAddress || it.isMulticastAddress
            }) { "图片成品地址不能指向本地或内网地址" }
            val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法下载图片成品")
            active.add(connection)
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 120_000
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                connection.setRequestProperty("Accept", "image/*,application/octet-stream")
                val status = connection.responseCode
                require(status in 200..299) { "图片成品下载失败" }
                val mime = connection.contentType.orEmpty().substringBefore(';').lowercase()
                require(mime.startsWith("image/") || mime == "application/octet-stream") {
                    "图片服务返回的成品不是图片文件"
                }
                connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= MAX_IMAGE_BYTES) { "图片成品过大" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            } finally {
                active.remove(connection)
                connection.disconnect()
            }
        }

    override fun cancel() {
        active.forEach { runCatching { it.disconnect() } }
    }

    private companion object {
        // Base64 成品在 JSON 里，2K 图可达数 MB，给足上限。
        const val MAX_JSON_BYTES = 64 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 64 * 1024 * 1024
    }
}

/** 按预置 adapter 分发；未知预置返回 null。 */
object ImageGenerationAdapterFactory {
    fun adapterFor(
        config: ImageProviderConfig,
        transport: ImageHttpTransport = HttpUrlConnectionImageTransport()
    ): ImageGenerationAdapter? =
        when (ImageProviderPresetCatalog.byId(config.presetId)?.adapter) {
            ImageProviderAdapter.OPENAI_IMAGES -> OpenAiImageAdapter(config, transport)
            ImageProviderAdapter.ARK_SEEDREAM -> ArkSeedreamImageAdapter(config, transport)
            ImageProviderAdapter.DASHSCOPE_WAN -> DashscopeWanImageAdapter(config, transport)
            ImageProviderAdapter.GEMINI_NATIVE -> GeminiImageAdapter(config, transport)
            ImageProviderAdapter.SILICONFLOW_HOSTED -> SiliconFlowImageAdapter(config, transport)
            null -> null
        }

    /**
     * 图片类「测试连接」：真实生成一张最小图（提示词一个红点），验 Key、模型与字段全通。
     * 有真实计费但单张极小，界面文案如实注明。结果只说人话。
     */
    suspend fun testConnection(
        config: ImageProviderConfig,
        transport: ImageHttpTransport = HttpUrlConnectionImageTransport()
    ): String {
        val adapter = adapterFor(config, transport)
            ?: return "图片服务商配置不对，请重新选择厂家"
        return runCatching {
            val bytes = adapter.generate("a small red dot on a white background")
            check(bytes.isNotEmpty()) { "图片服务返回了空图片" }
            "连接成功，已真实生成一张小图"
        }.getOrElse { error ->
            val message = error.message.orEmpty()
            if (message.isBlank() || message.contains("HTTP")) {
                ModelConnectionService.humanizeTestError(error)
            } else {
                message
            }
        }
    }
}

private fun humanizeImageTransportError(error: Throwable): Throwable =
    if (error is IllegalStateException || error is IllegalArgumentException) error
    else IllegalStateException(ModelConnectionService.humanizeTestError(error))

private suspend fun submitImageTask(
    transport: ImageHttpTransport,
    url: String,
    headers: Map<String, String>,
    body: String
): JSONObject {
    val response = runCatching { transport.request("POST", url, headers, body) }
        .getOrElse { throw humanizeImageTransportError(it) }
    if (response.status !in 200..299) {
        throw IllegalStateException(ModelConnectionService.humanizeHttpStatus(response.status))
    }
    return runCatching { JSONObject(response.body) }
        .getOrElse { throw IllegalStateException("图片服务返回了看不懂的内容，请稍后再试") }
}

private fun requireValidImageTask(config: ImageProviderConfig, prompt: String) {
    config.validate()
    require(prompt.isNotBlank() && prompt.length <= 12_000) { "图片提示词为空或超过 12,000 字" }
}

/** 下载成品链接：临时链接不过 Key；只有同域才带认证头。 */
private suspend fun downloadImageResult(
    transport: ImageHttpTransport,
    imageUrl: String,
    config: ImageProviderConfig,
    authHeaders: Map<String, String>
): ByteArray {
    val apiHost = runCatching { URI(config.baseUrl).host }.getOrNull()
    val imageHost = runCatching { URI(imageUrl).host }.getOrNull()
    val headers = if (apiHost != null && apiHost.equals(imageHost, ignoreCase = true)) {
        authHeaders
    } else {
        emptyMap()
    }
    val bytes = runCatching { transport.downloadBytes(imageUrl, headers) }
        .getOrElse { throw humanizeImageTransportError(it) }
    require(bytes.isNotEmpty()) { "图片服务返回空文件" }
    return bytes
}

private fun decodeBase64Image(value: String): ByteArray {
    val bytes = runCatching { Base64.getDecoder().decode(value) }
        .getOrElse { throw IllegalStateException("图片服务返回了看不懂的内容，请稍后再试") }
    require(bytes.isNotEmpty()) { "图片服务返回空文件" }
    return bytes
}

/** OpenAI GPT Image：POST {base}/images/generations，响应 data[0].b64_json。 */
class OpenAiImageAdapter(
    private val config: ImageProviderConfig,
    private val transport: ImageHttpTransport = HttpUrlConnectionImageTransport()
) : ImageGenerationAdapter {
    override suspend fun generate(prompt: String): ByteArray = withContext(Dispatchers.IO) {
        requireValidImageTask(config, prompt)
        val base = config.baseUrl.trimEnd('/')
        val headers = mapOf("Authorization" to "Bearer ${config.apiKey}")
        val body = JSONObject()
            .put("model", config.model)
            .put("prompt", prompt)
            .put("n", 1)
            .put("size", "1024x1024")
            .toString()
        val json = submitImageTask(transport, "$base/images/generations", headers, body)
        val first = json.optJSONArray("data")?.optJSONObject(0)
            ?: throw IllegalStateException("图片生成失败，请换个提示词再试")
        val b64 = first.optString("b64_json")
        if (b64.isNotBlank()) return@withContext decodeBase64Image(b64)
        val url = first.optString("url")
        if (url.isNotBlank()) return@withContext downloadImageResult(transport, url, config, headers)
        throw IllegalStateException("图片生成失败，请换个提示词再试")
    }

    override fun cancel() = transport.cancel()
}

/** 火山 Ark 即梦 Seedream：POST {base}/images/generations，response_format=url，响应 data[0].url。 */
class ArkSeedreamImageAdapter(
    private val config: ImageProviderConfig,
    private val transport: ImageHttpTransport = HttpUrlConnectionImageTransport()
) : ImageGenerationAdapter {
    override suspend fun generate(prompt: String): ByteArray = withContext(Dispatchers.IO) {
        requireValidImageTask(config, prompt)
        val base = config.baseUrl.trimEnd('/')
        val headers = mapOf("Authorization" to "Bearer ${config.apiKey}")
        val body = JSONObject()
            .put("model", config.model)
            .put("prompt", prompt)
            .put("size", "1K")
            .put("output_format", "png")
            .put("response_format", "url")
            .put("watermark", true)
            .toString()
        val json = submitImageTask(transport, "$base/images/generations", headers, body)
        val first = json.optJSONArray("data")?.optJSONObject(0)
            ?: throw IllegalStateException("图片生成失败，请换个提示词再试")
        val url = first.optString("url")
        if (url.isNotBlank()) return@withContext downloadImageResult(transport, url, config, headers)
        val b64 = first.optString("b64_json")
        if (b64.isNotBlank()) return@withContext decodeBase64Image(b64)
        throw IllegalStateException("图片生成失败，请换个提示词再试")
    }

    override fun cancel() = transport.cancel()
}

/** 阿里百炼万相：原生 multimodal-generation，响应 output.choices[0].message.content[].image。 */
class DashscopeWanImageAdapter(
    private val config: ImageProviderConfig,
    private val transport: ImageHttpTransport = HttpUrlConnectionImageTransport()
) : ImageGenerationAdapter {
    override suspend fun generate(prompt: String): ByteArray = withContext(Dispatchers.IO) {
        requireValidImageTask(config, prompt)
        val base = config.baseUrl.trimEnd('/')
        val headers = mapOf("Authorization" to "Bearer ${config.apiKey}")
        val body = JSONObject()
            .put("model", config.model)
            .put(
                "input",
                JSONObject().put(
                    "messages",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", JSONArray().put(JSONObject().put("text", prompt)))
                    )
                )
            )
            .put(
                "parameters",
                JSONObject()
                    .put("n", 1)
                    .put("size", "1280*1280")
                    .put("prompt_extend", false)
                    .put("watermark", false)
            )
            .toString()
        val json = submitImageTask(
            transport,
            "$base/api/v1/services/aigc/multimodal-generation/generation",
            headers,
            body
        )
        val content = json.optJSONObject("output")
            ?.optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optJSONArray("content")
        var imageUrl = ""
        if (content != null) {
            for (i in 0 until content.length()) {
                val candidate = content.optJSONObject(i)?.optString("image").orEmpty()
                if (candidate.isNotBlank()) {
                    imageUrl = candidate
                    break
                }
            }
        }
        if (imageUrl.isBlank()) throw IllegalStateException("图片生成失败，请换个提示词再试")
        downloadImageResult(transport, imageUrl, config, headers)
    }

    override fun cancel() = transport.cancel()
}

/**
 * Google Gemini Nano Banana：POST {base}/interactions，
 * 头 x-goog-api-key + Api-Revision，成品 output_image.data（Base64）。
 * 原始 JSON 嵌套以官方 SDK 的 output_image 属性为准，解析时递归找该字段，
 * 兼容 interaction 包裹与 steps 形态，不凭单一猜测写死路径。
 */
class GeminiImageAdapter(
    private val config: ImageProviderConfig,
    private val transport: ImageHttpTransport = HttpUrlConnectionImageTransport()
) : ImageGenerationAdapter {
    override suspend fun generate(prompt: String): ByteArray = withContext(Dispatchers.IO) {
        requireValidImageTask(config, prompt)
        val base = config.baseUrl.trimEnd('/')
        val headers = mapOf(
            "x-goog-api-key" to config.apiKey,
            "Api-Revision" to "2026-05-20"
        )
        val body = JSONObject()
            .put("model", config.model)
            .put(
                "input",
                JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
            )
            .toString()
        val json = submitImageTask(transport, "$base/interactions", headers, body)
        val b64 = findGeminiImageData(json)
            ?: throw IllegalStateException("图片生成失败，请换个提示词再试")
        decodeBase64Image(b64)
    }

    override fun cancel() = transport.cancel()

    private fun findGeminiImageData(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val outputImage = node.optJSONObject("output_image")
                val direct = outputImage?.optString("data").orEmpty()
                if (direct.isNotBlank()) return direct
                val inline = node.optJSONObject("inlineData") ?: node.optJSONObject("inline_data")
                val inlineData = inline?.optString("data").orEmpty()
                if (inlineData.isNotBlank()) return inlineData
                if (node.optString("type") == "image") {
                    val data = node.optString("data")
                    if (data.isNotBlank()) return data
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val found = findGeminiImageData(node.opt(keys.next()))
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findGeminiImageData(node.opt(i))
                    if (found != null) return found
                }
            }
        }
        return null
    }
}

/** 硅基流动（平台托管）FLUX：POST {base}/images/generations，响应 images[0].url。 */
class SiliconFlowImageAdapter(
    private val config: ImageProviderConfig,
    private val transport: ImageHttpTransport = HttpUrlConnectionImageTransport()
) : ImageGenerationAdapter {
    override suspend fun generate(prompt: String): ByteArray = withContext(Dispatchers.IO) {
        requireValidImageTask(config, prompt)
        val base = config.baseUrl.trimEnd('/')
        val headers = mapOf("Authorization" to "Bearer ${config.apiKey}")
        val body = JSONObject()
            .put("model", config.model)
            .put("prompt", prompt)
            .put("image_size", "512x512")
            .toString()
        val json = submitImageTask(transport, "$base/images/generations", headers, body)
        val url = json.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty()
        if (url.isBlank()) throw IllegalStateException("图片生成失败，请换个提示词再试")
        downloadImageResult(transport, url, config, headers)
    }

    override fun cancel() = transport.cancel()
}
