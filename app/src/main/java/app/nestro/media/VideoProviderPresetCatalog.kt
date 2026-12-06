package app.nestro.media

/**
 * 视频预置厂家目录（第八轮第 2 项，2026-12-06 逐条核对官方文档）：
 * 两家都要原生适配分支——通用视频客户端表达不了 Ark 的 content[] 请求体，
 * 也读不到百炼 output.task_id / output.video_url 嵌套路径。adapter 字段指明第 ④ 步的专用适配器，
 * 没适配器之前不许只填字段假装能跑。
 */
enum class VideoProviderAdapter { ARK_SEEDANCE, DASHSCOPE_WANXIANG }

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
        )
    )

    fun byId(id: String): VideoProviderPreset? = all.firstOrNull { it.id == id }

    /**
     * 配置下「测试连接」的只读探针路径（只验通不通、Key 对不对，不创建任务、不花钱）：
     * Ark 没有任务列表接口（官方只有按 id 查任务），故查 OpenAI 兼容的模型列表
     * GET {base}/models；百炼查可部署模型列表（官方 Model Deployment API Reference 在位）。
     * 纯函数，可单测。
     */
    fun probePath(adapter: VideoProviderAdapter): String = when (adapter) {
        VideoProviderAdapter.ARK_SEEDANCE -> "models"
        VideoProviderAdapter.DASHSCOPE_WANXIANG -> "api/v1/deployments/models?page_no=1&page_size=1"
    }
}
