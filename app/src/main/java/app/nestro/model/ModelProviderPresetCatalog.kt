package app.nestro.model

/**
 * First-party provider presets. Presets remove endpoint/protocol guesswork;
 * users still own their credentials and provider billing relationship.
 */
enum class ModelApiProtocol {
    OPENAI_CHAT_COMPLETIONS,
    ANTHROPIC_MESSAGES,
    GEMINI_GENERATE_CONTENT,
    CUSTOM
}

data class ModelProviderPreset(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val protocol: ModelApiProtocol,
    val description: String,
    val credentialLabel: String = "API Key",
    val accountUrl: String? = null,
    val suggestedModels: List<String> = emptyList()
)

object ModelProviderPresetCatalog {
    /**
     * 预置表定稿（2026-12-06 第八轮第 5 轮逐条核对官方文档）：
     * OpenAI 用仍支持 Chat Completions + 工具调用的 gpt-5.6 系（GPT-6 系走 Responses API，
     * 现有客户端是 Chat Completions，不列）；DeepSeek 只有 v4 两名（chat/reasoner 已于
     * 2026-07-24 退役）；Anthropic 4-5 系已退役，改 5.5 系；Gemini 2.5 系已弃用，改 3.8/4 系；
     * 百炼 qwen-turbo 现行与否未核实，不列。写死前以官方文档为准，不凭记忆编地址与模型名。
     */
    val all: List<ModelProviderPreset> = listOf(
        ModelProviderPreset(
            "openai", "OpenAI", "https://api.openai.com/v1",
            ModelApiProtocol.OPENAI_CHAT_COMPLETIONS, "官方 OpenAI API",
            suggestedModels = listOf("gpt-5.6-sol", "gpt-5.6-terra", "gpt-5.6-luna")
        ),
        ModelProviderPreset(
            "deepseek", "DeepSeek", "https://api.deepseek.com",
            ModelApiProtocol.OPENAI_CHAT_COMPLETIONS, "兼容 OpenAI；可使用 DeepSeek 官方模型",
            suggestedModels = listOf("deepseek-v4-flash", "deepseek-v4-pro")
        ),
        ModelProviderPreset(
            "anthropic", "Anthropic Claude", "https://api.anthropic.com",
            ModelApiProtocol.ANTHROPIC_MESSAGES, "原生 Claude Messages 协议",
            suggestedModels = listOf("claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5", "claude-fable-5-2")
        ),
        ModelProviderPreset(
            "ark", "火山引擎 Ark", "https://ark.cn-beijing.volces.com/api/v3",
            ModelApiProtocol.OPENAI_CHAT_COMPLETIONS, "火山引擎方舟；OpenAI 兼容接口，模型需在控制台开通后可用",
            suggestedModels = listOf("doubao-seed-2-1-pro-260628", "doubao-seed-evolving", "doubao-seed-2-0-mini-260428")
        ),
        ModelProviderPreset(
            "siliconflow", "硅基流动", "https://api.siliconflow.cn/v1",
            ModelApiProtocol.OPENAI_CHAT_COMPLETIONS, "官方 OpenAI 兼容 API；模型与价格以实时目录为准",
            accountUrl = "https://cloud.siliconflow.cn/account/ak",
            suggestedModels = listOf("deepseek-ai/DeepSeek-V3", "Qwen/Qwen3-8B")
        ),
        ModelProviderPreset(
            "modelscope", "魔搭社区", "https://api-inference.modelscope.cn/v1",
            ModelApiProtocol.OPENAI_CHAT_COMPLETIONS, "ModelScope API-Inference；额度以账户页面为准",
            credentialLabel = "魔搭访问令牌",
            accountUrl = "https://modelscope.cn/my/myaccesstoken",
            suggestedModels = emptyList()
        ),
        ModelProviderPreset(
            "gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta",
            ModelApiProtocol.GEMINI_GENERATE_CONTENT, "Google Gemini 原生 API",
            suggestedModels = listOf("gemini-3.8-flash", "gemini-4-hydrogen")
        ),
        ModelProviderPreset(
            "dashscope", "阿里云百炼 / 通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1",
            ModelApiProtocol.OPENAI_CHAT_COMPLETIONS, "兼容 OpenAI 的百炼接口",
            suggestedModels = listOf("qwen3.7-plus", "qwen-plus", "qwen-max")
        )
    )

    fun byId(id: String): ModelProviderPreset? = all.firstOrNull { it.id == id }
}
