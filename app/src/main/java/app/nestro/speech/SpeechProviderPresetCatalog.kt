package app.nestro.speech

/**
 * 语音预置厂家目录（第八轮第 2 项起，第九轮第 2 项补齐，逐条核对官方文档）：
 * ASR 与 TTS 分开选、全局生效。adapter 指明运行时走哪条客户端：
 * - OPENAI_COMPATIBLE：走现有 OpenAI 兼容客户端（/audio/transcriptions、/audio/speech）；
 * - DASHSCOPE_NATIVE：走百炼原生适配分支（DashscopeSpeechAdapters），与视频类原生适配器同一模式。
 * 没适配器之前不许只填字段假装能跑。
 *
 * 各家核对（2026-12-06/07，官方文档）：
 * - OpenAI ASR：gpt-transcribe（developers.openai.com Transcriptions 页响应体证实）；
 *   OpenAI TTS 不列：/v1/audio/speech 上全部模型 2027-01-06 下线。
 * - 火山 Ark：ASR doubao-seed-asr-1-0（POST {base}/audio/transcriptions）、
 *   TTS doubao-seed-tts-3.0（POST {base}/audio/speech），音色 multi_female_tuanzi_v3_uranus_bigtts（团子，官方示例同款）。
 * - 阿里百炼：ASR qwen3-asr-flash、TTS qwen3-tts-flash（音色 Cherry，官方示例同款），
 *   均走 DashScope 原生端点 POST {base}/api/v1/services/aigc/multimodal-generation/generation；
 *   兼容模式只支持 /chat/completions 与 /embeddings，语音一律走原生（help.aliyun.com Qwen-ASR/Qwen-TTS 页核对）。
 * - Groq：ASR whisper-large-v3-turbo、TTS playai-tts（音色 Fritz-PlayAI），走 OpenAI 兼容端点。
 * - AssemblyAI TTS：assemblyai-tts-en，走 OpenAI 兼容 /audio/speech（第八轮已在）。
 * - DeepSeek 官方（第十轮第 2 项，2026-12-07 直读 api-docs.deepseek.com/guides/asr 与 /guides/tts）：
 *   ASR POST /v1/tools/asr（multipart file，21 种语言自动识别）；TTS POST /v1/tools/tts
 *   （voice_id stella 女声默认 / tide 男声，format wav）。与语言类同一个 Key、同一 base。
 * - 硅基流动 TTS（平台托管）：FunAudioLLM/CosyVoice2-0.5B，音色带模型前缀，走 OpenAI 兼容 /audio/speech。
 */
enum class SpeechPresetKind { ASR, TTS }

enum class SpeechPresetAdapter { OPENAI_COMPATIBLE, DASHSCOPE_NATIVE, DEEPSEEK_NATIVE }

data class SpeechProviderPreset(
    val id: String,
    val kind: SpeechPresetKind,
    val displayName: String,
    val baseUrl: String,
    val model: String,
    val voice: String? = null,
    val adapter: SpeechPresetAdapter = SpeechPresetAdapter.OPENAI_COMPATIBLE,
    val description: String
)

object SpeechProviderPresetCatalog {
    val asrPresets: List<SpeechProviderPreset> = listOf(
        SpeechProviderPreset(
            "openai-asr", SpeechPresetKind.ASR, "OpenAI", "https://api.openai.com/v1",
            "gpt-transcribe", description = "OpenAI 语音识别；走 /audio/transcriptions"
        ),
        SpeechProviderPreset(
            "ark-asr", SpeechPresetKind.ASR, "火山引擎 Ark", "https://ark.cn-beijing.volces.com/api/v3",
            "doubao-seed-asr-1-0", description = "火山 Ark 语音识别；OpenAI 兼容 /audio/transcriptions"
        ),
        SpeechProviderPreset(
            "dashscope-asr", SpeechPresetKind.ASR, "阿里云百炼", "https://dashscope.aliyuncs.com",
            "qwen3-asr-flash", adapter = SpeechPresetAdapter.DASHSCOPE_NATIVE,
            description = "百炼语音识别；原生同步调用，录音 Base64 直传，最长 5 分钟"
        ),
        SpeechProviderPreset(
            "deepseek-asr", SpeechPresetKind.ASR, "DeepSeek", "https://api.deepseek.com",
            "deepseek-asr", adapter = SpeechPresetAdapter.DEEPSEEK_NATIVE,
            description = "DeepSeek 官方语音识别；21 种语言自动识别，与语言模型同一个 Key"
        ),
        SpeechProviderPreset(
            "groq-asr", SpeechPresetKind.ASR, "Groq", "https://api.groq.com/openai/v1",
            "whisper-large-v3-turbo", description = "Groq 语音识别；OpenAI 兼容 /audio/transcriptions"
        )
    )

    val ttsPresets: List<SpeechProviderPreset> = listOf(
        SpeechProviderPreset(
            "assemblyai-tts", SpeechPresetKind.TTS, "AssemblyAI", "https://tts.us.assemblyai.com/v1/openai",
            "assemblyai-tts-en", voice = "alloy",
            description = "AssemblyAI 语音合成；OpenAI 兼容 /audio/speech，音色名沿用 OpenAI 叫法"
        ),
        SpeechProviderPreset(
            "ark-tts", SpeechPresetKind.TTS, "火山引擎 Ark", "https://ark.cn-beijing.volces.com/api/v3",
            "doubao-seed-tts-3.0", voice = "multi_female_tuanzi_v3_uranus_bigtts",
            description = "火山 Ark 语音合成；OpenAI 兼容 /audio/speech，预置音色团子（女声）"
        ),
        SpeechProviderPreset(
            "dashscope-tts", SpeechPresetKind.TTS, "阿里云百炼", "https://dashscope.aliyuncs.com",
            "qwen3-tts-flash", voice = "Cherry", adapter = SpeechPresetAdapter.DASHSCOPE_NATIVE,
            description = "百炼语音合成；原生调用，成品为音频链接，一次最多读 600 字"
        ),
        SpeechProviderPreset(
            "deepseek-tts", SpeechPresetKind.TTS, "DeepSeek", "https://api.deepseek.com",
            "deepseek-tts", voice = "stella", adapter = SpeechPresetAdapter.DEEPSEEK_NATIVE,
            description = "DeepSeek 官方语音合成；音色 stella（女声）/ tide（男声），与语言模型同一个 Key"
        ),
        SpeechProviderPreset(
            "siliconflow-tts", SpeechPresetKind.TTS, "硅基流动（平台托管）", "https://api.siliconflow.cn/v1",
            "FunAudioLLM/CosyVoice2-0.5B", voice = "FunAudioLLM/CosyVoice2-0.5B:anna",
            description = "硅基流动平台托管的 CosyVoice2 语音合成；OpenAI 兼容 /audio/speech"
        ),
        SpeechProviderPreset(
            "groq-tts", SpeechPresetKind.TTS, "Groq", "https://api.groq.com/openai/v1",
            "playai-tts", voice = "Fritz-PlayAI",
            description = "Groq 语音合成；OpenAI 兼容 /audio/speech"
        )
    )

    val all: List<SpeechProviderPreset> = asrPresets + ttsPresets

    fun byId(id: String): SpeechProviderPreset? = all.firstOrNull { it.id == id }

    /**
     * 配置下「测试连接」的只读探针路径（只验通不通、Key 对不对，不创建任务、不花钱）：
     * OpenAI 兼容厂家查模型列表 GET {base}/models；
     * 百炼查可部署模型列表（与视频类同一探针，官方 Model Deployment API Reference 在位）。
     * 纯函数，可单测。
     */
    fun probePath(adapter: SpeechPresetAdapter): String = when (adapter) {
        SpeechPresetAdapter.OPENAI_COMPATIBLE -> "models"
        SpeechPresetAdapter.DASHSCOPE_NATIVE -> "api/v1/deployments/models?page_no=1&page_size=1"
        // DeepSeek 没有只读探针端点：测试走真实最小请求（见 ModelManagerPage 分流），此路径仅占位。
        SpeechPresetAdapter.DEEPSEEK_NATIVE -> "v1/tools/asr"
    }
}
