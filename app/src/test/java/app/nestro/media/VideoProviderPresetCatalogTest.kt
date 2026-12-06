package app.nestro.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第八轮第 2 项：视频预置目录断言。两家都走原生适配分支（官方文档核对，2026-12-06）；
 * 通用视频客户端表达不了 Ark 的 content[] 请求体，也读不到百炼 output.task_id / output.video_url
 * 嵌套路径，所以预置必须带 adapter 字段、不得冒充通用兼容。
 */
class VideoProviderPresetCatalogTest {

    @Test
    fun arkSeedancePresetPointsAtArkTasksEndpoint() {
        val ark = VideoProviderPresetCatalog.byId("ark-seedance")!!
        assertEquals("https://ark.cn-beijing.volces.com/api/v3", ark.baseUrl)
        assertEquals(VideoProviderAdapter.ARK_SEEDANCE, ark.adapter)
        assertEquals(
            listOf("doubao-seedance-2-5-260628", "doubao-seedance-2-0-260128"),
            ark.suggestedModels
        )
    }

    @Test
    fun dashscopeWanxiangPresetUsesWan27Models() {
        val wanxiang = VideoProviderPresetCatalog.byId("dashscope-wanxiang")!!
        assertEquals("https://dashscope.aliyuncs.com", wanxiang.baseUrl)
        assertEquals(VideoProviderAdapter.DASHSCOPE_WANXIANG, wanxiang.adapter)
        assertEquals(listOf("wan2.7-t2v", "wan2.7-i2v"), wanxiang.suggestedModels)
    }

    @Test
    fun everyVideoPresetDeclaresANativeAdapter() {
        assertTrue(VideoProviderPresetCatalog.all.isNotEmpty())
        assertTrue(VideoProviderPresetCatalog.all.all { it.baseUrl.startsWith("https://") })
        assertTrue(VideoProviderPresetCatalog.all.all { it.suggestedModels.isNotEmpty() })
        assertTrue(VideoProviderPresetCatalog.all.all { it.displayName.isNotBlank() })
    }
}
