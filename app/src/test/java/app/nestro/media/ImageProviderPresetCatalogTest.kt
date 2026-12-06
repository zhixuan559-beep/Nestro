package app.nestro.media

import app.nestro.model.ModelProviderPresetCatalog
import app.nestro.speech.SpeechProviderPresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第十轮第 2 项：四类模型预置厂家数与预填完整性断言。
 * 语言/语音（识别+合成）/视频/图片每类至少 4–5 家核实过的厂家，
 * 每家地址 https、模型预填、id 唯一；语音含 DeepSeek 官方，图片类存在。
 */
class ImageProviderPresetCatalogTest {

    @Test
    fun fourCategoriesEachCoverAtLeastFourVendors() {
        assertTrue("语言类厂家数", ModelProviderPresetCatalog.all.size >= 5)
        assertTrue("语音识别厂家数", SpeechProviderPresetCatalog.asrPresets.size >= 5)
        assertTrue("语音合成厂家数", SpeechProviderPresetCatalog.ttsPresets.size >= 5)
        assertTrue("视频类厂家数", VideoProviderPresetCatalog.all.size >= 5)
        assertTrue("图片类厂家数", ImageProviderPresetCatalog.all.size >= 5)
    }

    @Test
    fun everyPresetIsPrefilledWithHttpsAndModel() {
        assertTrue(ModelProviderPresetCatalog.all.all { it.baseUrl.startsWith("https://") && it.displayName.isNotBlank() })
        assertTrue(SpeechProviderPresetCatalog.all.all {
            it.baseUrl.startsWith("https://") && it.displayName.isNotBlank() && it.model.isNotBlank()
        })
        assertTrue(VideoProviderPresetCatalog.all.all {
            it.baseUrl.startsWith("https://") && it.displayName.isNotBlank() && it.suggestedModels.isNotEmpty()
        })
        assertTrue(ImageProviderPresetCatalog.all.all {
            it.baseUrl.startsWith("https://") && it.displayName.isNotBlank() && it.suggestedModels.isNotEmpty()
        })
        // id 全局唯一，避免配置槽串厂家。
        val ids = ModelProviderPresetCatalog.all.map { it.id } +
            SpeechProviderPresetCatalog.all.map { it.id } +
            VideoProviderPresetCatalog.all.map { it.id } +
            ImageProviderPresetCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun speechIncludesDeepSeekOfficialPresets() {
        val asr = SpeechProviderPresetCatalog.byId("deepseek-asr")!!
        assertEquals("https://api.deepseek.com", asr.baseUrl)
        val tts = SpeechProviderPresetCatalog.byId("deepseek-tts")!!
        assertEquals("https://api.deepseek.com", tts.baseUrl)
        assertEquals("stella", tts.voice)
    }

    @Test
    fun imagePresetsCoverFiveVerifiedVendors() {
        val openAi = ImageProviderPresetCatalog.byId("openai-image")!!
        assertEquals("https://api.openai.com/v1", openAi.baseUrl)
        assertEquals(ImageProviderAdapter.OPENAI_IMAGES, openAi.adapter)
        assertEquals("gpt-image-2.6-flare", openAi.suggestedModels.first())

        val ark = ImageProviderPresetCatalog.byId("ark-seedream")!!
        assertEquals("https://ark.cn-beijing.volces.com/api/v3", ark.baseUrl)
        assertEquals(ImageProviderAdapter.ARK_SEEDREAM, ark.adapter)
        assertEquals("doubao-seedream-5-5-261028", ark.suggestedModels.first())

        val dashscope = ImageProviderPresetCatalog.byId("dashscope-wan-image")!!
        assertEquals("https://dashscope.aliyuncs.com", dashscope.baseUrl)
        assertEquals(ImageProviderAdapter.DASHSCOPE_WAN, dashscope.adapter)
        assertEquals("wan2.6-t2i", dashscope.suggestedModels.first())

        val gemini = ImageProviderPresetCatalog.byId("gemini-image")!!
        assertEquals("https://generativelanguage.googleapis.com/v1beta", gemini.baseUrl)
        assertEquals(ImageProviderAdapter.GEMINI_NATIVE, gemini.adapter)
        assertEquals("gemini-nano-banana-2.1", gemini.suggestedModels.first())

        val siliconFlow = ImageProviderPresetCatalog.byId("siliconflow-image")!!
        assertEquals("https://api.siliconflow.cn/v1", siliconFlow.baseUrl)
        assertEquals(ImageProviderAdapter.SILICONFLOW_HOSTED, siliconFlow.adapter)
        assertTrue(siliconFlow.displayName.contains("平台托管"))
        assertEquals("black-forest-labs/FLUX.2-pro", siliconFlow.suggestedModels.first())
    }
}
