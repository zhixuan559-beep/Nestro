package app.nestro.media

/**
 * 图片预置厂家目录（第十轮第 2 项新增类目，2026-12-07 逐条核对官方文档）：
 * 与语言/语音/视频同构——选厂家、只填 Key，地址与模型已预置。
 * adapter 指明专用适配分支（ImageGenerationAdapters），没适配器不许只填字段假装能跑。
 *
 * 核对记录（2026-12-07 直读官方页）：
 * - OpenAI：developers.openai.com Create image 参考原文——POST https://api.openai.com/v1/images/generations
 *   {model, prompt, n, size}，响应 data[].b64_json；gpt-image-2.6-flare / gpt-image-2.5-sunburst
 *   在官方支持表内（gpt-image-1 已于 2026-10-23 关停、dall-e 系 2026-05-12 退役，不列）。
 * - 火山 Ark 即梦 Seedream：ark.volcengine.com Seedream 5.5 教程原文——
 *   POST https://ark.cn-beijing.volces.com/api/v3/images/generations
 *   {model, prompt, size(1K/1.5K/2K), output_format, response_format:"url", watermark}，
 *   模型 doubao-seedream-5-5-261028 / 5-0-flash-260915，响应 data[].url。
 * - 阿里百炼万相：alibabacloud.com Wan text-to-image V2 参考原文——
 *   POST {base}/api/v1/services/aigc/multimodal-generation/generation
 *   {model:"wan2.6-t2i", input:{messages:[{role:"user",content:[{text}]}]},
 *    parameters:{n, size:"1280*1280", prompt_extend, watermark}}，
 *   响应 output.choices[0].message.content[].image（链接 24 小时有效）；
 *   旧域名 dashscope.aliyuncs.com 仍可用（官方原文），专属 workspace 域名不预置。
 * - Google Gemini（Nano Banana）：ai.google.dev image-generation 页 REST 原文——
 *   POST https://generativelanguage.googleapis.com/v1beta/interactions，
 *   头 x-goog-api-key + Api-Revision: 2026-05-20，body {model, input:[{type:"text",text}]}，
 *   模型 gemini-nano-banana-2.1 / gemini-3.1-flash-lite-image，成品 output_image.data（Base64）。
 * - 硅基流动（平台托管）：docs.siliconflow.com 官方 OpenAPI 原文——
 *   POST /images/generations {model, prompt, image_size}，响应 images[].url（链接 1 小时有效）；
 *   模型 black-forest-labs/FLUX.2-pro / FLUX.2-flex。界面如实标注平台托管。
 */
enum class ImageProviderAdapter {
    OPENAI_IMAGES, ARK_SEEDREAM, DASHSCOPE_WAN, GEMINI_NATIVE, SILICONFLOW_HOSTED
}

data class ImageProviderPreset(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val adapter: ImageProviderAdapter,
    val description: String,
    val suggestedModels: List<String> = emptyList()
)

object ImageProviderPresetCatalog {
    val all: List<ImageProviderPreset> = listOf(
        ImageProviderPreset(
            "openai-image", "OpenAI", "https://api.openai.com/v1",
            ImageProviderAdapter.OPENAI_IMAGES, "OpenAI GPT Image 生图；同步返回图片",
            suggestedModels = listOf("gpt-image-2.6-flare", "gpt-image-2.5-sunburst")
        ),
        ImageProviderPreset(
            "ark-seedream", "火山引擎 Ark · 即梦 Seedream", "https://ark.cn-beijing.volces.com/api/v3",
            ImageProviderAdapter.ARK_SEEDREAM, "即梦 Seedream 生图；同步返回图片链接，生成后尽快保存",
            suggestedModels = listOf("doubao-seedream-5-5-261028", "doubao-seedream-5-0-flash-260915")
        ),
        ImageProviderPreset(
            "dashscope-wan-image", "阿里云百炼 · 万相", "https://dashscope.aliyuncs.com",
            ImageProviderAdapter.DASHSCOPE_WAN, "万相文生图；同步返回图片链接（24 小时有效）",
            suggestedModels = listOf("wan2.6-t2i", "wan2.6-image")
        ),
        ImageProviderPreset(
            "gemini-image", "Google Gemini · Nano Banana", "https://generativelanguage.googleapis.com/v1beta",
            ImageProviderAdapter.GEMINI_NATIVE, "Gemini Nano Banana 生图；同步返回图片，与语言模型同一个 Key",
            suggestedModels = listOf("gemini-nano-banana-2.1", "gemini-3.1-flash-lite-image")
        ),
        ImageProviderPreset(
            "siliconflow-image", "硅基流动（平台托管）· FLUX", "https://api.siliconflow.cn/v1",
            ImageProviderAdapter.SILICONFLOW_HOSTED, "硅基流动平台托管的 FLUX 生图；同步返回图片链接（1 小时有效）",
            suggestedModels = listOf("black-forest-labs/FLUX.2-pro", "black-forest-labs/FLUX.2-flex")
        )
    )

    fun byId(id: String): ImageProviderPreset? = all.firstOrNull { it.id == id }
}
