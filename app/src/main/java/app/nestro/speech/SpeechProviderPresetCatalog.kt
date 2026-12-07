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
 * - Groq：ASR whisper-large-v3-turbo；TTS 原 playai-tts 已于 2025-12-31 关停（官方弃用页），
 *   第十一轮换官方替代 canopylabs/orpheus-v1-english（6 音色，只支持 wav、单次 ≤200 字符）。
 * - AssemblyAI TTS：assemblyai-tts-en，走 OpenAI 兼容 /audio/speech。第十一轮核实：alloy 等
 *   OpenAI 风格音色名全部映射到语言默认音色（假选择），真音色用 aai-* slug，默认 aai-kyla。
 * - DeepSeek 官方（第十轮第 2 项，2026-12-07 直读 api-docs.deepseek.com/guides/asr 与 /guides/tts）：
 *   ASR POST /v1/tools/asr（multipart file，21 种语言自动识别）；TTS POST /v1/tools/tts
 *   （voice_id stella 女声默认 / tide 男声，format wav）。与语言类同一个 Key、同一 base。
 * - 硅基流动 TTS（平台托管）：FunAudioLLM/CosyVoice2-0.5B，音色带模型前缀，走 OpenAI 兼容 /audio/speech。
 */
enum class SpeechPresetKind { ASR, TTS }

enum class SpeechPresetAdapter { OPENAI_COMPATIBLE, DASHSCOPE_NATIVE, DEEPSEEK_NATIVE }

/** 第十一轮第 1 项：一个可选音色。id 原样发给厂家，label 给用户看（名字+性别/口音）。 */
data class SpeechVoiceOption(val id: String, val label: String)

data class SpeechProviderPreset(
    val id: String,
    val kind: SpeechPresetKind,
    val displayName: String,
    val baseUrl: String,
    val model: String,
    val voice: String? = null,
    val adapter: SpeechPresetAdapter = SpeechPresetAdapter.OPENAI_COMPATIBLE,
    val description: String,
    /**
     * 第十一轮第 1 项：官方文档核实过的可选音色清单（2026-12-07，逐家官方文档）。
     * 只有 >1 个时配置页才显示音色选择；没有官方音色概念/清单核实不到的厂家留空，
     * 不凑假选项（火山 Ark 即此例：官方称 1000+ 音色但 id 清单未核实到，暂不设下拉）。
     */
    val voices: List<SpeechVoiceOption> = emptyList()
) {
    /** 当前选中音色（已存值优先，须在清单内；否则回落预置默认）。纯函数，可单测。 */
    fun effectiveVoice(savedVoice: String?): String? {
        val clean = savedVoice?.trim()?.ifBlank { null }
        return clean?.takeIf { saved -> voices.any { it.id == saved } } ?: voice
    }

    fun voiceLabel(voiceId: String?): String? {
        val clean = voiceId?.trim()?.ifBlank { null }
        return voices.firstOrNull { it.id == clean }?.label ?: clean
    }
}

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
            "assemblyai-tts-en", voice = "aai-kyla",
            description = "AssemblyAI 语音合成；OpenAI 兼容 /audio/speech，可选音色为官方音色库子集",
            voices = listOf(
                SpeechVoiceOption("aai-kyla", "Kyla（女 · 美式 · 默认）"),
                SpeechVoiceOption("aai-aaliyah", "Aaliyah（女 · 美式）"),
                SpeechVoiceOption("aai-annabelle", "Annabelle（女 · 美式）"),
                SpeechVoiceOption("aai-april", "April（女 · 美式）"),
                SpeechVoiceOption("aai-audrey", "Audrey（女 · 美式）"),
                SpeechVoiceOption("aai-carrie", "Carrie（女 · 英式）"),
                SpeechVoiceOption("aai-hailey", "Hailey（女 · 美式）"),
                SpeechVoiceOption("aai-lilla", "Lilla（女 · 英式）"),
                SpeechVoiceOption("aai-nancy", "Nancy（女 · 英式）"),
                SpeechVoiceOption("aai-sara", "Sara（女 · 美式）"),
                SpeechVoiceOption("aai-yasmin", "Yasmin（女 · 英式）"),
                SpeechVoiceOption("aai-abdiel", "Abdiel（男 · 苏格兰）"),
                SpeechVoiceOption("aai-cloyd", "Cloyd（男 · 英式）"),
                SpeechVoiceOption("aai-ernest", "Ernest（男 · 美式）"),
                SpeechVoiceOption("aai-ewald", "Ewald（男 · 美式）"),
                SpeechVoiceOption("aai-percival", "Percival（男 · 英式）"),
                SpeechVoiceOption("aai-peter", "Peter（男 · 美式）"),
                SpeechVoiceOption("aai-steven", "Steven（男 · 澳式）"),
                SpeechVoiceOption("aai-titus", "Titus（男 · 低音）"),
                SpeechVoiceOption("aai-troy", "Troy（男 · 苏格兰）")
            )
        ),
        SpeechProviderPreset(
            "ark-tts", SpeechPresetKind.TTS, "火山引擎 Ark", "https://ark.cn-beijing.volces.com/api/v3",
            "doubao-seed-tts-3.0", voice = "multi_female_tuanzi_v3_uranus_bigtts",
            // 第十一轮：火山官方音色 id 清单未能从可访问的官方文档核实（模型 ID 点/连字符
            // 写法亦待实测），不编造清单——本家暂不设音色下拉，只保留当前单音色。
            description = "火山 Ark 语音合成；OpenAI 兼容 /audio/speech，预置音色团子（女声）"
        ),
        SpeechProviderPreset(
            "dashscope-tts", SpeechPresetKind.TTS, "阿里云百炼", "https://dashscope.aliyuncs.com",
            "qwen3-tts-flash", voice = "Cherry", adapter = SpeechPresetAdapter.DASHSCOPE_NATIVE,
            description = "百炼语音合成；原生调用，成品为音频链接，一次最多读 600 字。官方共 48 个系统音色，这里列常用子集",
            voices = listOf(
                SpeechVoiceOption("Cherry", "Cherry 芊悦（女 · 阳光亲切）"),
                SpeechVoiceOption("Serena", "Serena 苏瑶（女 · 温柔）"),
                SpeechVoiceOption("Chelsie", "Chelsie 千雪（女 · 二次元）"),
                SpeechVoiceOption("Momo", "Momo 茉兔（女 · 撒娇搞怪）"),
                SpeechVoiceOption("Vivian", "Vivian（女）"),
                SpeechVoiceOption("Moon", "Moon（女）"),
                SpeechVoiceOption("Maia", "Maia（女）"),
                SpeechVoiceOption("Bella", "Bella（女）"),
                SpeechVoiceOption("Jennifer", "Jennifer 詹妮弗（女 · 美语）"),
                SpeechVoiceOption("Katerina", "Katerina（女 · 御姐音）"),
                SpeechVoiceOption("Nini", "Nini（女）"),
                SpeechVoiceOption("Seren", "Seren（女）"),
                SpeechVoiceOption("Bunny", "Bunny（女）"),
                SpeechVoiceOption("Stella", "Stella（女）"),
                SpeechVoiceOption("Ethan", "Ethan 晨煦（男 · 标准普通话）"),
                SpeechVoiceOption("Kai", "Kai（男）"),
                SpeechVoiceOption("Nofish", "Nofish 不吃鱼（男）"),
                SpeechVoiceOption("Ryan", "Ryan 甜茶（男 · 戏感）"),
                SpeechVoiceOption("Vincent", "Vincent（男）"),
                SpeechVoiceOption("Neil", "Neil（男）"),
                SpeechVoiceOption("Elias", "Elias（男）"),
                SpeechVoiceOption("Arthur", "Arthur（男）"),
                SpeechVoiceOption("Pip", "Pip（男）"),
                SpeechVoiceOption("Aiden", "Aiden（男）"),
                SpeechVoiceOption("Jada", "Jada（上海话）"),
                SpeechVoiceOption("Dylan", "Dylan（北京话）"),
                SpeechVoiceOption("Sunny", "Sunny（四川话）"),
                SpeechVoiceOption("Rocky", "Rocky（粤语）"),
                SpeechVoiceOption("Kiki", "Kiki（粤语）")
            )
        ),
        SpeechProviderPreset(
            "deepseek-tts", SpeechPresetKind.TTS, "DeepSeek", "https://api.deepseek.com",
            "deepseek-tts", voice = "stella", adapter = SpeechPresetAdapter.DEEPSEEK_NATIVE,
            description = "DeepSeek 官方语音合成；音色 stella（女声）/ tide（男声），与语言模型同一个 Key",
            voices = listOf(
                SpeechVoiceOption("stella", "stella（女声 · 默认）"),
                SpeechVoiceOption("tide", "tide（男声）")
            )
        ),
        SpeechProviderPreset(
            "siliconflow-tts", SpeechPresetKind.TTS, "硅基流动（平台托管）", "https://api.siliconflow.cn/v1",
            "FunAudioLLM/CosyVoice2-0.5B", voice = "FunAudioLLM/CosyVoice2-0.5B:anna",
            description = "硅基流动平台托管的 CosyVoice2 语音合成；OpenAI 兼容 /audio/speech，官方 8 个系统预置音色",
            voices = listOf(
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:anna", "anna（女 · 沉稳）"),
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:bella", "bella（女 · 激情）"),
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:claire", "claire（女 · 温柔）"),
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:diana", "diana（女 · 欢快）"),
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:alex", "alex（男 · 沉稳）"),
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:benjamin", "benjamin（男 · 低沉）"),
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:charles", "charles（男 · 磁性）"),
                SpeechVoiceOption("FunAudioLLM/CosyVoice2-0.5B:david", "david（男 · 欢快）")
            )
        ),
        SpeechProviderPreset(
            "groq-tts", SpeechPresetKind.TTS, "Groq", "https://api.groq.com/openai/v1",
            "canopylabs/orpheus-v1-english", voice = "autumn",
            description = "Groq 语音合成（Orpheus 英文）；OpenAI 兼容 /audio/speech，只支持 wav、单次最多 200 字符，长文本会自动分段合成",
            voices = listOf(
                SpeechVoiceOption("autumn", "autumn（女）"),
                SpeechVoiceOption("diana", "diana（女）"),
                SpeechVoiceOption("hannah", "hannah（女）"),
                SpeechVoiceOption("austin", "austin（男）"),
                SpeechVoiceOption("daniel", "daniel（男）"),
                SpeechVoiceOption("troy", "troy（男）")
            )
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
