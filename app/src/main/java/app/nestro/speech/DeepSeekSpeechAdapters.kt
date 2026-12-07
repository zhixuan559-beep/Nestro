package app.nestro.speech

import app.nestro.model.ModelConnectionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 第十轮第 2 项：DeepSeek 官方语音适配分支（2026-12-07 直读官方文档
 * api-docs.deepseek.com/guides/asr 与 /guides/tts，逐字段核对）。
 *
 * - ASR：POST {base}/v1/tools/asr，multipart 字段 file（16 位 PCM WAV 或 Ogg Opus，
 *   ≤8 MiB、≤120 秒，21 种语言自动识别，无 model/language 参数），
 *   响应 JSON {request_id, text, duration_ms}。现有录音正是 16 kHz 单声道 PCM16 WAV，零转码。
 * - TTS：POST {base}/v1/tools/tts，JSON {text, voice_id=stella（女声默认）/tide（男声）,
 *   format=wav, filter_markdown=true}，响应体直接是 audio/wav 字节流。
 * - 与语言类 DeepSeek 同一个 Key、同一 base（https://api.deepseek.com）。
 * - 失败只说人话：状态码与异常一律走 ModelConnectionService 的人话映射。
 */
data class DeepSeekSpeechHttpResponse(val status: Int, val body: String)

data class DeepSeekSpeechAudioResponse(val status: Int, val bytes: ByteArray, val contentType: String?)

/** DeepSeek 语音的 HTTP 层：可注入，供单测用假实现挡住真实网络。 */
interface DeepSeekSpeechTransport {
    suspend fun postMultipart(
        url: String,
        headers: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        mimeType: String,
        fileBytes: ByteArray,
        timeoutMs: Int = 120_000
    ): DeepSeekSpeechHttpResponse

    suspend fun postJsonForAudio(
        url: String,
        headers: Map<String, String>,
        jsonBody: String,
        timeoutMs: Int = 90_000
    ): DeepSeekSpeechAudioResponse

    fun cancel()
}

class HttpUrlConnectionDeepSeekSpeechTransport : DeepSeekSpeechTransport {
    private val active = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    override suspend fun postMultipart(
        url: String,
        headers: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        mimeType: String,
        fileBytes: ByteArray,
        timeoutMs: Int
    ): DeepSeekSpeechHttpResponse = withContext(Dispatchers.IO) {
        require(url.startsWith("https://", ignoreCase = true)) { "语音服务地址必须使用 HTTPS" }
        val boundary = "NestroDeepSeek-${UUID.randomUUID()}"
        val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法建立语音服务连接")
        active.add(connection)
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = timeoutMs
            connection.doOutput = true
            connection.setChunkedStreamingMode(64 * 1024)
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.setRequestProperty("Accept", "application/json")
            connection.outputStream.use { output ->
                output.write("--$boundary\r\n".toByteArray())
                output.write(
                    "Content-Disposition: form-data; name=\"$fileFieldName\"; filename=\"$fileName\"\r\n"
                        .toByteArray()
                )
                output.write("Content-Type: $mimeType\r\n\r\n".toByteArray())
                output.write(fileBytes)
                output.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { SpeechHttpPolicy.readBounded(it, MAX_JSON_BYTES) } ?: ByteArray(0)
            DeepSeekSpeechHttpResponse(status, bytes.toString(Charsets.UTF_8))
        } finally {
            active.remove(connection)
            connection.disconnect()
        }
    }

    override suspend fun postJsonForAudio(
        url: String,
        headers: Map<String, String>,
        jsonBody: String,
        timeoutMs: Int
    ): DeepSeekSpeechAudioResponse = withContext(Dispatchers.IO) {
        require(url.startsWith("https://", ignoreCase = true)) { "语音服务地址必须使用 HTTPS" }
        val connection = (URL(url).openConnection() as? HttpURLConnection) ?: error("无法建立语音服务连接")
        active.add(connection)
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = timeoutMs
            connection.doOutput = true
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "audio/wav, audio/*")
            connection.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val bytes = if (status in 200..299) {
                BufferedInputStream(connection.inputStream).use {
                    SpeechHttpPolicy.readBounded(it, SpeechHttpPolicy.MAX_AUDIO_BYTES)
                }
            } else {
                connection.errorStream?.use { SpeechHttpPolicy.readBounded(it, MAX_JSON_BYTES) }
                    ?: ByteArray(0)
            }
            DeepSeekSpeechAudioResponse(status, bytes, connection.contentType)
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

private fun humanizeDeepSeekTransportError(error: Throwable): Throwable =
    if (error is IllegalStateException || error is IllegalArgumentException) error
    else IllegalStateException(ModelConnectionService.humanizeTestError(error))

/** DeepSeek 官方 ASR：录音文件直传，一次请求返回完整文本。 */
class DeepSeekSpeechInputProvider(
    override val providerId: String = "deepseek-native",
    private val transport: DeepSeekSpeechTransport = HttpUrlConnectionDeepSeekSpeechTransport()
) : SpeechInputProvider {
    override suspend fun transcribe(
        audio: ByteArray,
        mimeType: String,
        config: SpeechProviderConfig
    ): SpeechTranscript = withContext(Dispatchers.IO) {
        config.validateForRemoteProvider()
        require(audio.isNotEmpty() && audio.size <= MAX_ASR_BYTES) {
            "录音为空或太长（DeepSeek 识别一次最多 2 分钟），请分段再试"
        }
        val normalizedMime = mimeType.lowercase().substringBefore(';').trim()
        val fileName = when (normalizedMime) {
            "audio/wav", "audio/x-wav" -> "speech.wav"
            "audio/ogg" -> "speech.ogg"
            else -> throw IllegalArgumentException("DeepSeek 识别只支持 WAV 或 Ogg 录音")
        }
        val base = config.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://", ignoreCase = true)) { "语音服务地址必须使用 HTTPS" }
        val response = runCatching {
            transport.postMultipart(
                url = "$base/v1/tools/asr",
                headers = mapOf("Authorization" to "Bearer ${config.apiKey}"),
                fileFieldName = "file",
                fileName = fileName,
                mimeType = normalizedMime,
                fileBytes = audio
            )
        }.getOrElse { throw humanizeDeepSeekTransportError(it) }
        if (response.status !in 200..299) {
            throw IllegalStateException(ModelConnectionService.humanizeHttpStatus(response.status))
        }
        val transcript = runCatching { JSONObject(response.body).optString("text").trim() }
            .getOrElse { throw IllegalStateException("语音服务返回了看不懂的内容，请稍后再试") }
        require(transcript.isNotBlank()) { "语音服务未返回识别文本" }
        SpeechTranscript(transcript, true)
    }

    private companion object {
        const val MAX_ASR_BYTES = 8 * 1024 * 1024
    }
}

/**
 * DeepSeek 官方 TTS 请求拼装（纯函数，可直接 JVM 单测）：
 * 已知目录映射 stella=女声（默认）、tide=男声。
 */
internal object DeepSeekSpeechPayload {
    const val DEFAULT_VOICE_ID = "stella"

    fun resolveVoice(config: SpeechProviderConfig): String {
        val voice = config.voice?.trim().orEmpty().ifBlank { DEFAULT_VOICE_ID }
        require(voice == "stella" || voice == "tide") {
            "DeepSeek 音色只有 stella（女声）和 tide（男声）"
        }
        return voice
    }

    fun buildTtsBody(text: String, config: SpeechProviderConfig): String {
        val normalized = SpeechTextPolicy.normalize(text)
            ?: throw IllegalArgumentException("朗读文本为空或超过 4000 字符")
        val voice = resolveVoice(config)
        return JSONObject()
            .put("text", normalized)
            .put("voice_id", voice)
            .put("format", "wav")
            .put("filter_markdown", true)
            .toString()
    }
}

/** DeepSeek 官方 TTS：一次请求，响应体即 WAV 音频。 */
class DeepSeekSpeechOutputProvider(
    override val providerId: String = "deepseek-native",
    private val transport: DeepSeekSpeechTransport = HttpUrlConnectionDeepSeekSpeechTransport()
) : SpeechOutputProvider {
    override suspend fun synthesize(text: String, config: SpeechProviderConfig): SpeechAudio =
        withContext(Dispatchers.IO) {
            config.validateForRemoteProvider()
            val base = config.baseUrl.trim().trimEnd('/')
            require(base.startsWith("https://", ignoreCase = true)) { "语音服务地址必须使用 HTTPS" }
            val body = DeepSeekSpeechPayload.buildTtsBody(text, config)
            val response = runCatching {
                transport.postJsonForAudio(
                    url = "$base/v1/tools/tts",
                    headers = mapOf("Authorization" to "Bearer ${config.apiKey}"),
                    jsonBody = body
                )
            }.getOrElse { throw humanizeDeepSeekTransportError(it) }
            if (response.status !in 200..299) {
                throw IllegalStateException(ModelConnectionService.humanizeHttpStatus(response.status))
            }
            require(response.bytes.isNotEmpty()) { "语音服务返回了空音频" }
            SpeechAudio(response.bytes, "audio/wav")
        }
}
