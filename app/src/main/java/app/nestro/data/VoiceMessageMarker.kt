package app.nestro.data

/**
 * 语音消息标记：用户消息内容前缀，展示层据此画蓝色语音气泡，模型前剥掉只留转写文本。
 *
 * 第十一轮第 3 项（语音直发定式）：新格式
 * `[NESTRO_VOICE:<毫秒>:<pending|done|failed>:<音频文件名>[:<失败原因>]]<转写文本>`
 * 松手即出气泡（pending），后台转写回填（done）或失败保留气泡可重试（failed）。
 * 旧格式 `[NESTRO_VOICE:<毫秒>]<转写文本>` 向后兼容，解析为 done、无音频文件。
 * 标记进 content 是免 Room 迁移的既有做法，状态也走这条。
 */
internal enum class VoiceMessageState { PENDING, DONE, FAILED }

internal data class VoiceMessageInfo(
    val durationMs: Long,
    val state: VoiceMessageState,
    val audioFileName: String?,
    val transcript: String,
    /** failed 时的原因码：no-asr（还没配置语音识别）/ error（识别失败）。 */
    val failureReason: String? = null
)

internal object VoiceMessageMarker {
    private val PREFIX = Regex(
        """^\[NESTRO_VOICE:(\d+)(?::(pending|done|failed):([A-Za-z0-9._-]*)(?::([a-z-]+))?)?\]"""
    )

    fun encode(durationMs: Long, transcript: String): String =
        "[NESTRO_VOICE:${durationMs.coerceAtLeast(0L)}]$transcript"

    fun encode(
        durationMs: Long,
        state: VoiceMessageState,
        audioFileName: String?,
        transcript: String,
        failureReason: String? = null
    ): String {
        val stateText = state.name.lowercase()
        val file = audioFileName.orEmpty()
        val reason = failureReason?.takeIf { state == VoiceMessageState.FAILED }
        val suffix = if (reason != null) ":$reason" else ""
        return "[NESTRO_VOICE:${durationMs.coerceAtLeast(0L)}:$stateText:$file$suffix]$transcript"
    }

    fun parse(content: String): VoiceMessageInfo? {
        val match = PREFIX.find(content) ?: return null
        val durationMs = match.groupValues[1].toLongOrNull() ?: return null
        val state = when (match.groupValues[2]) {
            "pending" -> VoiceMessageState.PENDING
            "failed" -> VoiceMessageState.FAILED
            else -> VoiceMessageState.DONE
        }
        return VoiceMessageInfo(
            durationMs = durationMs,
            state = state,
            audioFileName = match.groupValues[3].takeIf { it.isNotBlank() },
            transcript = content.substring(match.range.last + 1),
            failureReason = match.groupValues[4].takeIf { it.isNotBlank() }
        )
    }

    /** 剥掉语音前缀，只留转写文本；不是语音消息时原样返回。pending/failed 剥后为空。 */
    fun strip(content: String): String = parse(content)?.transcript ?: content
}
