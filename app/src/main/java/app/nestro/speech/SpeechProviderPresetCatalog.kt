package app.nestro.speech

/**
 * 语音预置厂家目录（第八轮第 2 项，2026-12-06 逐条核对官方文档）：
 * ASR 与 TTS 分开选、全局生效。只列能在应用现有 OpenAI 兼容客户端上真跑的厂家；
 * 百炼/火山原生语音需新适配器，本轮不列（记为后续工作），不许只填字段假装预置。
 * OpenAI TTS 不列：/v1/audio/speech 上全部模型 2027-01-06 下线，替代品走 Realtime API，
 * 不在该端点上支持。
 */
enum class SpeechPresetKind { ASR, TTS }

data class SpeechProviderPreset(
    val id: String,
    val kind: SpeechPresetKind,
    val displayName: String,
    val baseUrl: String,
    val model: String,
    val voice: String? = null,
    val description: String
)

object SpeechProviderPresetCatalog {
    val asrPresets: List<SpeechProviderPreset> = listOf(
        SpeechProviderPreset(
            "openai-asr", SpeechPresetKind.ASR, "OpenAI", "https://api.openai.com/v1",
            "gpt-transcribe", description = "OpenAI 语音识别；走 /audio/transcriptions"
        )
    )

    val ttsPresets: List<SpeechProviderPreset> = listOf(
        SpeechProviderPreset(
            "assemblyai-tts", SpeechPresetKind.TTS, "AssemblyAI", "https://tts.us.assemblyai.com/v1/openai",
            "assemblyai-tts-en", voice = "alloy",
            description = "AssemblyAI 语音合成；OpenAI 兼容 /audio/speech，音色名沿用 OpenAI 叫法"
        )
    )

    val all: List<SpeechProviderPreset> = asrPresets + ttsPresets

    fun byId(id: String): SpeechProviderPreset? = all.firstOrNull { it.id == id }
}
