package app.nestro.media

/**
 * 视频预置厂家目录（第八轮第 2 项起，第十轮第 2 项补到 5 家，逐条核对官方文档）：
 * 每家都要原生适配分支——通用视频客户端表达不了各家的请求体/响应嵌套路径。
 * adapter 字段指明专用适配器，没适配器之前不许只填字段假装能跑。
 *
 * 核对记录（2026-12-07 直读官方页）：
 * - 火山 Ark 即梦 Seedance、阿里百炼万相：第八轮已核（见 VideoProviderAdapters 注释）。
 * - MiniMax 海螺：platform.minimax.io 官方 Create/Query Task 页原文——
 *   POST https://api.minimax.io/v2/video_generation，content[] 多模态输入
 *   （文生视频只放一个 text 元素），resolution/duration/ratio 口径，
 *   模型 MiniMax-H3 / -Highspeed / -Lite 等；查询 GET /v2/query/video_generation/{task_id}，
 *   成品 task.content.url；任务列表 GET /v2/query/video_generation（官方文档索引载明）。
 * - Runway：docs.dev.runwayml.com 官方 Using the API 与 Models 页原文——
 *   文生视频 POST /v1/text_to_video（promptText/ratio/duration），自有旗舰 gen4.5；
 *   base https://api.dev.runwayml.com/v1，Bearer + X-Runway-Version 头，
 *   任务 GET /v1/tasks/{id}、成品 output[0]、只读探针 GET /v1/organization
 *   （版本头值 2024-11-06 与探针路径经官方 OpenAPI 引述多源一致）。
 *   平台也托管他人模型，预置只用自有 gen4.5，不冒充。
 * - 硅基流动（平台托管）：docs.siliconflow.com 官方 OpenAPI 原文——
 *   POST /video/submit（model/prompt/image_size，返回 requestId）、
 *   POST /video/status（requestId，status Succeed/InQueue/InProgress/Failed，
 *   成品 results.videos[0].url，链接 1 小时有效）；模型 Wan-AI/Wan2.2-T2V-A14B 等。
 *   界面如实标注平台托管，不冒充官方。
 */
enum class VideoProviderAdapter {
    ARK_SEEDANCE, DASHSCOPE_WANXIANG, MINIMAX_HAILUO, RUNWAY, SILICONFLOW_WAN
}

data class VideoProviderPreset(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val adapter: VideoProviderAdapter,
    val description: String,
    val suggestedModels: List<String> = emptyList()
)

object VideoProviderPresetCatalog {
    val all: List<VideoProviderPreset> = listOf(
        VideoProviderPreset(
            "ark-seedance", "火山引擎 Ark · 即梦 Seedance", "https://ark.cn-beijing.volces.com/api/v3",
            VideoProviderAdapter.ARK_SEEDANCE, "即梦 Seedance 视频生成；异步任务，成品链接 24 小时有效",
            suggestedModels = listOf("doubao-seedance-2-5-260628", "doubao-seedance-2-0-260128")
        ),
        VideoProviderPreset(
            "dashscope-wanxiang", "阿里云百炼 · 万相", "https://dashscope.aliyuncs.com",
            VideoProviderAdapter.DASHSCOPE_WANXIANG, "万相视频生成；异步任务，默认走 dashscope.aliyuncs.com，有专属 workspace 域名可在高级里改",
            suggestedModels = listOf("wan2.7-t2v", "wan2.7-i2v")
        ),
        VideoProviderPreset(
            "minimax-hailuo", "MiniMax · 海螺", "https://api.minimax.io",
            VideoProviderAdapter.MINIMAX_HAILUO, "MiniMax 海螺视频生成；异步任务，成品链接有时效，生成后尽快保存",
            suggestedModels = listOf("MiniMax-H3", "MiniMax-H3-Highspeed", "MiniMax-H3-Lite")
        ),
        VideoProviderPreset(
            "runway", "Runway", "https://api.dev.runwayml.com/v1",
            VideoProviderAdapter.RUNWAY, "Runway Gen-4.5 视频生成；异步任务，成品链接 24–48 小时有效",
            suggestedModels = listOf("gen4.5")
        ),
        VideoProviderPreset(
            "siliconflow-wan", "硅基流动（平台托管）· 万相", "https://api.siliconflow.cn/v1",
            VideoProviderAdapter.SILICONFLOW_WAN, "硅基流动平台托管的万相视频生成；异步任务，成品链接 1 小时有效",
            suggestedModels = listOf(
                "Wan-AI/Wan2.2-T2V-A14B",
                "Wan-AI/Wan2.1-T2V-14B-720P-Turbo",
                "Wan-AI/Wan2.1-T2V-14B-720P"
            )
        )
    )

    fun byId(id: String): VideoProviderPreset? = all.firstOrNull { it.id == id }

    /**
     * 配置下「测试连接」的只读探针路径（只验通不通、Key 对不对，不创建任务、不花钱）：
     * 视频真实生成要花钱且耗时分钟级，不适合做测试，故维持只读探针并在界面如实说明。
     * Ark 查模型列表；百炼查可部署模型列表；MiniMax 查近 7 天任务列表；
     * Runway 查组织信息（须带版本头，见 probeHeaders）；硅基流动查模型列表。
     * 纯函数，可单测。
     */
    fun probePath(adapter: VideoProviderAdapter): String = when (adapter) {
        VideoProviderAdapter.ARK_SEEDANCE -> "models"
        VideoProviderAdapter.DASHSCOPE_WANXIANG -> "api/v1/deployments/models?page_no=1&page_size=1"
        VideoProviderAdapter.MINIMAX_HAILUO -> "v2/query/video_generation?page_num=1&page_size=1"
        VideoProviderAdapter.RUNWAY -> "organization"
        VideoProviderAdapter.SILICONFLOW_WAN -> "models"
    }

    /** 探针的额外请求头：只有 Runway 要求版本头，其余为空。纯函数，可单测。 */
    fun probeHeaders(adapter: VideoProviderAdapter): Map<String, String> = when (adapter) {
        VideoProviderAdapter.RUNWAY -> mapOf("X-Runway-Version" to RUNWAY_API_VERSION)
        else -> emptyMap()
    }

    const val RUNWAY_API_VERSION = "2024-11-06"
}
