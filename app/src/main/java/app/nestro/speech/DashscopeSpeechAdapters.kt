package app.nestro.speech

import app.nestro.model.ModelConnectionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * 第九轮第 2 项：阿里百炼原生语音适配分支（2026-12-07，help.aliyun.com 官方文档逐字段核对）。
 *
 * - 兼容模式走不通：DashScope 的 /compatible-mode/v1/ 只支持 /chat/completions 与 /embeddings，
 *   TTS 与 ASR 一律走原生端点（Qwen-ASR、Qwen-TTS 两页原文一致）。
 * - ASR（qwen3-asr-flash，同步）：POST {base}/api/v1/services/aigc/multimodal-generation/generation，
 *   body {model, input:{messages:[{role:"user", content:[{audio:"data:<mime>;base64,<data>"}]}]},
 *   parameters:{asr_options:{enable_itn:false}}}；
 *   响应 output.choices[0].message.content[0].text 即识别结果；音频 Base64 后不超 10 MB、最长 5 分钟。
 * - TTS（qwen3-tts-flash）：POST 同一端点，
 *   body {model, input:{text, voice}}；响应 output.audio.url（WAV，24 小时有效），需另行下载；
 *   文本一次最多 600 字符，超了只说人话、不替用户切分。
 * - 失败只说人话：状态码与异常一律走 ModelConnectionService 的人话映射，
 *   绝不把原始错误码、状态码、异常原文带给用户。
 * GitHub 现成实现核查：官方只有 Python/Java SDK，无 Kotlin/Android 原生客户端可借；
 * 故按官方 HTTP 契约手写本文件（与视频类 VideoProviderAdapters.kt 同一模式）。
 */
data class DashscopeSpeechHttpResponse(val status: Int, val body: String, val contentType: String?)

/**
 * 百炼语音的 HTTP 层：可注入，供单测用假实现挡住真实网络。
 * request 一律返回状态码与响应体原文（不抛错、不判 2xx），由调用方按状态码给人话。
 */
interface DashscopeSpeechTransport {
    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int = 30_000
    ): DashscopeSpeechHttpResponse

    /** 下载成品音频；返回字节与 MIME。URL 安全检查由实现方负责。 */
    suspend fun downloadAudio(url: String, headers: Map<String, String>): SpeechAudio
    fun cancel()
}

class HttpUrlConnectionDashscopeSpeechTransport : DashscopeSpeechTransport {
    private val active = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int
    ): DashscopeSpeechHttpResponse = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法建立语音服务连接")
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
                    require(output.size() + count <= MAX_JSON_BYTES) { "语音服务响应超过 2 MB" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            DashscopeSpeechHttpResponse(status, bytes.toString(Charsets.UTF_8), connection.contentType)
        } finally {
            active.remove(connection)
            connection.disconnect()
        }
    }

    override suspend fun downloadAudio(url: String, headers: Map<String, String>): SpeechAudio =
        withContext(Dispatchers.IO) {
            val uri = URI(url)
            require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.userInfo == null && uri.rawFragment == null) { "语音成品地址必须是有效 HTTPS URL" }
            val host = uri.host.lowercase()
            require(host !in setOf("localhost", "localhost.localdomain")) { "语音成品地址不能指向本机地址" }
            val resolved = java.net.InetAddress.getAllByName(host)
            require(resolved.isNotEmpty() && resolved.none {
                it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                    it.isSiteLocalAddress || it.isMulticastAddress
            }) { "语音成品地址不能指向本地或内网地址" }
            val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法下载语音成品")
            active.add(connection)
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 120_000
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                connection.setRequestProperty("Accept", "audio/*, application/octet-stream")
                val status = connection.responseCode
                if (status !in 200..299) {
                    throw IllegalStateException(ModelConnectionService.humanizeHttpStatus(status))
                }
                val mime = connection.contentType.orEmpty().substringBefore(';').lowercase()
                require(mime.startsWith("audio/") || mime == "application/octet-stream") {
                    "语音服务返回的成品不是音频数据"
                }
                val bytes = BufferedInputStream(connection.inputStream).use {
                    SpeechHttpPolicy.readBounded(it, SpeechHttpPolicy.MAX_AUDIO_BYTES)
                }
                require(bytes.isNotEmpty()) { "语音服务返回了空音频" }
                SpeechAudio(bytes, mime)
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
    }
}

/** 按预置 adapter 分发：百炼原生走本文件分支，其余（OpenAI 兼容预置与手动配置）走通用客户端。 */
object SpeechProviderFactory {
    fun inputProvider(
        config: SpeechProviderConfig,
        transport: DashscopeSpeechTransport = HttpUrlConnectionDashscopeSpeechTransport(),
        deepSeekTransport: DeepSeekSpeechTransport = HttpUrlConnectionDeepSeekSpeechTransport()
    ): SpeechInputProvider =
        when (SpeechProviderPresetCatalog.byId(config.presetId)?.adapter) {
            SpeechPresetAdapter.DASHSCOPE_NATIVE -> DashscopeSpeechInputProvider(transport = transport)
            SpeechPresetAdapter.DEEPSEEK_NATIVE -> DeepSeekSpeechInputProvider(transport = deepSeekTransport)
            else -> OpenAiCompatibleSpeechInputProvider()
        }

    fun outputProvider(
        config: SpeechProviderConfig,
        transport: DashscopeSpeechTransport = HttpUrlConnectionDashscopeSpeechTransport(),
        deepSeekTransport: DeepSeekSpeechTransport = HttpUrlConnectionDeepSeekSpeechTransport()
    ): SpeechOutputProvider =
        when (SpeechProviderPresetCatalog.byId(config.presetId)?.adapter) {
            SpeechPresetAdapter.DASHSCOPE_NATIVE -> DashscopeSpeechOutputProvider(transport = transport)
            SpeechPresetAdapter.DEEPSEEK_NATIVE -> DeepSeekSpeechOutputProvider(transport = deepSeekTransport)
            else -> OpenAiCompatibleSpeechOutputProvider()
        }
}

/** 一次百炼语音 JSON 调用：非 2xx 一律按状态码说人话；响应不是 JSON 也只说人话。 */
private suspend fun submitDashscopeSpeechTask(
    transport: DashscopeSpeechTransport,
    url: String,
    headers: Map<String, String>,
    body: String,
    timeoutMs: Int
): JSONObject {
    val response = runCatching { transport.request("POST", url, headers, body, timeoutMs) }
        .getOrElse { throw humanizeSpeechTransportError(it) }
    if (response.status !in 200..299) {
        throw IllegalStateException(ModelConnectionService.humanizeHttpStatus(response.status))
    }
    return runCatching { JSONObject(response.body) }
        .getOrElse { throw IllegalStateException("语音服务返回了看不懂的内容，请稍后再试") }
}

/**
 * 传输层异常转人话：require/error 抛出的已是定好的人话原文，直接放行；
 * 其余（网络异常等）才走人话映射，避免把准话换成错话。
 */
private fun humanizeSpeechTransportError(error: Throwable): Throwable =
    if (error is IllegalStateException || error is IllegalArgumentException) error
    else IllegalStateException(ModelConnectionService.humanizeTestError(error))

/**
 * 百炼原生 ASR（qwen3-asr-flash，同步）：录音 Base64 直传，一次请求、立即返回结果。
 * 原音频不超 7 MB（Base64 后约 9.3 MB，官方上限 10 MB）、最长 5 分钟。
 */
class DashscopeSpeechInputProvider(
    override val providerId: String = "dashscope-native",
    private val transport: DashscopeSpeechTransport = HttpUrlConnectionDashscopeSpeechTransport()
) : SpeechInputProvider {
    override suspend fun transcribe(
        audio: ByteArray,
        mimeType: String,
        config: SpeechProviderConfig
    ): SpeechTranscript = withContext(Dispatchers.IO) {
        config.validateForRemoteProvider()
        require(audio.isNotEmpty() && audio.size <= MAX_RAW_AUDIO_BYTES) { "录音为空或太长（超过 5 分钟），请分段再试" }
        require(mimeType.matches(Regex("audio/[a-zA-Z0-9.+-]{1,40}"))) { "录音格式无效" }
        val base = config.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://", ignoreCase = true)) { "语音服务地址必须使用 HTTPS" }
        val dataUri = "data:$mimeType;base64," + Base64.getEncoder().encodeToString(audio)
        val body = JSONObject()
            .put("model", config.inputModel)
            .put(
                "input",
                JSONObject().put(
                    "messages",
                    org.json.JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put(
                                "content",
                                org.json.JSONArray().put(
                                    JSONObject().put("audio", dataUri)
                                )
                            )
                    )
                )
            )
            .put(
                "parameters",
                JSONObject().put(
                    "asr_options",
                    JSONObject().put("enable_itn", false)
                )
            )
            .toString()
        val headers = mapOf("Authorization" to "Bearer ${config.apiKey}")
        val json = submitDashscopeSpeechTask(
            transport,
            "$base/api/v1/services/aigc/multimodal-generation/generation",
            headers,
            body,
            timeoutMs = 120_000
        )
        val transcript = json.optJSONObject("output")
            ?.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optJSONArray("content")
            ?.optJSONObject(0)
            ?.optString("text")
            .orEmpty().trim()
        require(transcript.isNotBlank()) { "语音服务未返回识别文本" }
        SpeechTranscript(transcript, true)
    }

    private companion object {
        const val MAX_RAW_AUDIO_BYTES = 7 * 1024 * 1024
    }
}

/** 百炼原生 TTS 请求拼装（纯函数，可单测）。 */
internal object DashscopeSpeechPayload {
    const val MAX_TTS_CHARACTERS = 600
    const val DEFAULT_VOICE = "Cherry"

    fun resolveVoice(config: SpeechProviderConfig): String =
        config.voice?.trim()?.ifBlank { null } ?: DEFAULT_VOICE

    fun buildTtsBody(text: String, config: SpeechProviderConfig): String {
        val normalized = SpeechTextPolicy.normalize(text)
            ?: throw IllegalArgumentException("朗读文本为空或超过 4000 字符")
        require(normalized.length <= MAX_TTS_CHARACTERS) { "这段文字太长了，百炼语音一次最多读 600 字，请分段再试" }
        return JSONObject()
            .put("model", config.outputModel)
            .put(
                "input",
                JSONObject()
                    .put("text", normalized)
                    .put("voice", resolveVoice(config))
            )
            .toString()
    }
}

/**
 * 百炼原生 TTS（qwen3-tts-flash）：一次请求拿音频链接，再下载成品。
 * 文本一次最多 600 字符（官方上限），超了只说人话、不替用户切分；
 * 成品是服务商签发的临时链接，不过 Key。
 */
class DashscopeSpeechOutputProvider(
    override val providerId: String = "dashscope-native",
    private val transport: DashscopeSpeechTransport = HttpUrlConnectionDashscopeSpeechTransport()
) : SpeechOutputProvider {
    override suspend fun synthesize(text: String, config: SpeechProviderConfig): SpeechAudio =
        withContext(Dispatchers.IO) {
            config.validateForRemoteProvider()
            val base = config.baseUrl.trim().trimEnd('/')
            require(base.startsWith("https://", ignoreCase = true)) { "语音服务地址必须使用 HTTPS" }
            val body = DashscopeSpeechPayload.buildTtsBody(text, config)
            val headers = mapOf("Authorization" to "Bearer ${config.apiKey}")
            val json = submitDashscopeSpeechTask(
                transport,
                "$base/api/v1/services/aigc/multimodal-generation/generation",
                headers,
                body,
                timeoutMs = 90_000
            )
            val audioUrl = json.optJSONObject("output")
                ?.optJSONObject("audio")
                ?.optString("url")
                .orEmpty().trim()
            require(audioUrl.isNotBlank()) { "语音服务没有返回音频地址" }
            runCatching { transport.downloadAudio(audioUrl, emptyMap()) }
                .getOrElse { throw humanizeSpeechTransportError(it) }
        }
}
