package app.nestro.speech

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * OpenAI-compatible HTTPS speech endpoints. These providers are opt-in and send audio/text
 * only to the endpoint explicitly configured by the user.
 */
class OpenAiCompatibleSpeechOutputProvider(
    override val providerId: String = "openai-compatible"
) : SpeechOutputProvider {
    override suspend fun synthesize(text: String, config: SpeechProviderConfig): SpeechAudio =
        withContext(Dispatchers.IO) {
            config.validateForRemoteProvider()
            require(config.providerId == providerId) { "语音服务商标识不匹配" }
            val normalized = SpeechTextPolicy.normalize(text)
                ?: throw IllegalArgumentException("朗读文本为空或超过 4000 字符")
            // 第十一轮第 1 项：Groq Orpheus 只支持 wav、单次 ≤200 字符（官方文档），
            // 长文本分段合成后拼回一条 wav；其余厂家维持 mp3 单请求。
            val chunks = OpenAiSpeechPayload.chunksFor(config.outputModel, normalized)
            val audios = chunks.map { chunk -> synthesizeChunk(chunk, config) }
            if (audios.size == 1) return@withContext audios.single()
            val merged = OpenAiSpeechPayload.mergeWav(audios.map { it.bytes })
                ?: throw IllegalStateException("语音服务返回的分段音频无法拼接")
            SpeechAudio(merged, "audio/wav")
        }

    private fun synthesizeChunk(text: String, config: SpeechProviderConfig): SpeechAudio {
        val endpoint = SpeechHttpPolicy.endpoint(config.baseUrl, "audio/speech")
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "audio/mpeg, audio/*")
        }
        try {
            val payload = OpenAiSpeechPayload.build(config.outputModel, text, config.voice, config.presetId)
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException(SpeechHttpPolicy.readError(status))
            }
            val mime = connection.contentType?.substringBefore(';')?.takeIf { it.startsWith("audio/", ignoreCase = true) }
                ?: throw IllegalStateException("语音服务返回的不是音频数据")
            val bytes = BufferedInputStream(connection.inputStream).use {
                SpeechHttpPolicy.readBounded(it, SpeechHttpPolicy.MAX_AUDIO_BYTES)
            }
            require(bytes.isNotEmpty()) { "语音服务返回了空音频" }
            return SpeechAudio(bytes, mime)
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * 第十一轮第 1 项：OpenAI 兼容 TTS 请求拼装（纯函数，可单测）。
 * 音色原样带上用户所选（config.voice）；Groq Orpheus 官方只支持 wav 且单次 ≤200 字符。
 */
internal object OpenAiSpeechPayload {
    const val ORPHEUS_MAX_CHARS = 200

    fun isOrpheus(model: String): Boolean = model.startsWith("canopylabs/orpheus")

    fun responseFormat(model: String): String = if (isOrpheus(model)) "wav" else "mp3"

    fun resolveVoice(voice: String?, presetId: String = ""): String {
        val clean = voice?.trim()?.ifBlank { null }
        if (clean != null) return clean
        val presetDefault = presetId.takeIf { it.isNotBlank() }
            ?.let { SpeechProviderPresetCatalog.byId(it)?.voice }
        return presetDefault ?: "alloy"
    }

    fun build(model: String, input: String, voice: String?, presetId: String = ""): String = JSONObject()
        .put("model", model)
        .put("input", input)
        .put("voice", resolveVoice(voice, presetId))
        .put("response_format", responseFormat(model))
        .toString()

    /** Orpheus 长文本按句界切 ≤200 字符段；其余模型整段一次。 */
    fun chunksFor(model: String, text: String): List<String> {
        if (!isOrpheus(model) || text.length <= ORPHEUS_MAX_CHARS) return listOf(text)
        val chunks = mutableListOf<String>()
        var rest = text
        while (rest.length > ORPHEUS_MAX_CHARS) {
            val window = rest.take(ORPHEUS_MAX_CHARS)
            val cut = window.lastIndexOfAny(charArrayOf('。', '！', '？', '.', '!', '?', '；', ';', '，', ',', ' '))
                .takeIf { it >= ORPHEUS_MAX_CHARS / 2 }?.plus(1) ?: ORPHEUS_MAX_CHARS
            chunks += rest.take(cut).trim()
            rest = rest.drop(cut).trim()
        }
        if (rest.isNotBlank()) chunks += rest
        return chunks.filter { it.isNotBlank() }.ifEmpty { listOf(text.take(ORPHEUS_MAX_CHARS)) }
    }

    /** 拼接同格式 PCM wav 分段（fmt 块一致才拼）；不兼容返回 null，不硬凑坏音频。 */
    fun mergeWav(parts: List<ByteArray>): ByteArray? {
        if (parts.isEmpty()) return null
        if (parts.size == 1) return parts.single()
        val parsed = parts.map { parseWav(it) ?: return null }
        val fmt = parsed.first().first
        if (parsed.any { !it.first.contentEquals(fmt) }) return null
        val dataSize = parsed.sumOf { it.second.size }
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeIntLe(value: Int) { repeat(4) { out.write((value shr (it * 8)) and 0xff) } }
        out.write("RIFF".toByteArray(Charsets.US_ASCII)); writeIntLe(4 + (8 + fmt.size) + (8 + dataSize))
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII)); writeIntLe(fmt.size); out.write(fmt)
        out.write("data".toByteArray(Charsets.US_ASCII)); writeIntLe(dataSize)
        parsed.forEach { out.write(it.second) }
        return out.toByteArray()
    }

    /** 返回 (fmt 块内容, data 块内容)；非 RIFF/WAVE 或缺块返回 null。 */
    private fun parseWav(bytes: ByteArray): Pair<ByteArray, ByteArray>? {
        if (bytes.size < 44) return null
        fun tag(offset: Int) = String(bytes, offset, 4, Charsets.US_ASCII)
        fun intLe(offset: Int) = (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
        if (tag(0) != "RIFF" || tag(8) != "WAVE") return null
        var fmt: ByteArray? = null
        var data: ByteArray? = null
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val size = intLe(offset + 4)
            if (size < 0 || offset + 8 + size > bytes.size) return null
            when (tag(offset)) {
                "fmt " -> fmt = bytes.copyOfRange(offset + 8, offset + 8 + size)
                "data" -> data = bytes.copyOfRange(offset + 8, offset + 8 + size)
            }
            offset += 8 + size + (size % 2)
        }
        val f = fmt ?: return null
        val d = data ?: return null
        return f to d
    }
}

/** OpenAI-compatible /audio/transcriptions endpoint for an explicitly configured speech service. */
class OpenAiCompatibleSpeechInputProvider(
    override val providerId: String = "openai-compatible"
) : SpeechInputProvider {
    override suspend fun transcribe(
        audio: ByteArray,
        mimeType: String,
        config: SpeechProviderConfig
    ): SpeechTranscript = withContext(Dispatchers.IO) {
        config.validateForRemoteProvider()
        require(config.providerId == providerId) { "语音服务商标识不匹配" }
        require(audio.isNotEmpty() && audio.size <= SpeechHttpPolicy.MAX_INPUT_AUDIO_BYTES) { "录音为空或超过 25 MB" }
        require(mimeType.matches(Regex("audio/[a-zA-Z0-9.+-]{1,40}"))) { "录音格式无效" }
        val endpoint = SpeechHttpPolicy.endpoint(config.baseUrl, "audio/transcriptions")
        val boundary = "NestroSpeech-${UUID.randomUUID()}"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 120_000
            doOutput = true
            setChunkedStreamingMode(64 * 1024)
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }
        try {
            connection.outputStream.use { output ->
                fun field(name: String, value: String) {
                    output.write("--$boundary\r\n".toByteArray())
                    output.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
                    output.write(value.toByteArray(Charsets.UTF_8))
                    output.write("\r\n".toByteArray())
                }
                field("model", config.inputModel)
                output.write("--$boundary\r\n".toByteArray())
                val extension = when (mimeType.lowercase()) {
                    "audio/wav", "audio/x-wav" -> "wav"
                    "audio/mp4", "audio/m4a" -> "m4a"
                    "audio/ogg" -> "ogg"
                    "audio/flac" -> "flac"
                    else -> "webm"
                }
                output.write("Content-Disposition: form-data; name=\"file\"; filename=\"recording.$extension\"\r\n".toByteArray())
                output.write("Content-Type: $mimeType\r\n\r\n".toByteArray())
                output.write(audio)
                output.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException(SpeechHttpPolicy.readError(status))
            }
            val body = connection.inputStream.use { SpeechHttpPolicy.readBounded(it, SpeechHttpPolicy.MAX_RESPONSE_BYTES) }
            val transcript = JSONObject(String(body, Charsets.UTF_8)).optString("text").trim()
            require(transcript.isNotBlank()) { "语音服务未返回识别文本" }
            SpeechTranscript(transcript, true)
        } finally {
            connection.disconnect()
        }
    }
}

internal object SpeechHttpPolicy {
    fun endpoint(baseUrl: String, suffix: String): String {
        val base = baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://", ignoreCase = true)) { "语音服务必须使用 HTTPS" }
        require(suffix.matches(Regex("[a-zA-Z0-9/_-]{1,100}"))) { "语音服务路径无效" }
        return "$base/$suffix"
    }

    fun readError(status: Int): String {
        return "语音服务请求失败（HTTP $status）"
    }

    fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        require(maxBytes > 0) { "响应大小限制必须大于零" }
        val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "语音服务响应超过大小限制" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    const val MAX_AUDIO_BYTES = 20 * 1024 * 1024
    const val MAX_INPUT_AUDIO_BYTES = 25 * 1024 * 1024
    const val MAX_RESPONSE_BYTES = 64 * 1024
}
