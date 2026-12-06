package app.nestro.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第九轮第 2 项：语音预置目录断言。ASR 与 TTS 各 ≥3 家、分开选、全局生效；
 * 每家都预填地址/模型/音色，百炼两家走原生适配分支（官方文档核对，2026-12-07），
 * 其余走 OpenAI 兼容客户端。测试入口的探针路径按适配器分（见 probePath）。
 */
class SpeechProviderPresetCatalogTest {

    @Test
    fun asrPresetsCoverAtLeastThreeVendors() {
        assertTrue(SpeechProviderPresetCatalog.asrPresets.size >= 3)
        val openAi = SpeechProviderPresetCatalog.byId("openai-asr")!!
        assertEquals(SpeechPresetKind.ASR, openAi.kind)
        assertEquals("https://api.openai.com/v1", openAi.baseUrl)
        assertEquals("gpt-transcribe", openAi.model)
        val ark = SpeechProviderPresetCatalog.byId("ark-asr")!!
        assertEquals(SpeechPresetKind.ASR, ark.kind)
        assertEquals("https://ark.cn-beijing.volces.com/api/v3", ark.baseUrl)
        assertEquals("doubao-seed-asr-1-0", ark.model)
        val dashscope = SpeechProviderPresetCatalog.byId("dashscope-asr")!!
        assertEquals(SpeechPresetKind.ASR, dashscope.kind)
        assertEquals("https://dashscope.aliyuncs.com", dashscope.baseUrl)
        assertEquals("qwen3-asr-flash", dashscope.model)
        assertEquals(SpeechPresetAdapter.DASHSCOPE_NATIVE, dashscope.adapter)
        val groq = SpeechProviderPresetCatalog.byId("groq-asr")!!
        assertEquals(SpeechPresetKind.ASR, groq.kind)
        assertEquals("https://api.groq.com/openai/v1", groq.baseUrl)
        assertEquals("whisper-large-v3-turbo", groq.model)
        // 已下线/将下线的识别模型不许进预置。
        assertTrue(SpeechProviderPresetCatalog.asrPresets.none { it.model == "whisper-1" })
    }

    @Test
    fun ttsPresetsCoverAtLeastThreeVendors() {
        assertTrue(SpeechProviderPresetCatalog.ttsPresets.size >= 3)
        val assemblyAi = SpeechProviderPresetCatalog.byId("assemblyai-tts")!!
        assertEquals(SpeechPresetKind.TTS, assemblyAi.kind)
        assertEquals("https://tts.us.assemblyai.com/v1/openai", assemblyAi.baseUrl)
        assertEquals("assemblyai-tts-en", assemblyAi.model)
        assertEquals("alloy", assemblyAi.voice)
        val ark = SpeechProviderPresetCatalog.byId("ark-tts")!!
        assertEquals(SpeechPresetKind.TTS, ark.kind)
        assertEquals("https://ark.cn-beijing.volces.com/api/v3", ark.baseUrl)
        assertEquals("doubao-seed-tts-3.0", ark.model)
        assertEquals("multi_female_tuanzi_v3_uranus_bigtts", ark.voice)
        val dashscope = SpeechProviderPresetCatalog.byId("dashscope-tts")!!
        assertEquals(SpeechPresetKind.TTS, dashscope.kind)
        assertEquals("https://dashscope.aliyuncs.com", dashscope.baseUrl)
        assertEquals("qwen3-tts-flash", dashscope.model)
        assertEquals("Cherry", dashscope.voice)
        assertEquals(SpeechPresetAdapter.DASHSCOPE_NATIVE, dashscope.adapter)
        val groq = SpeechProviderPresetCatalog.byId("groq-tts")!!
        assertEquals(SpeechPresetKind.TTS, groq.kind)
        assertEquals("https://api.groq.com/openai/v1", groq.baseUrl)
        assertEquals("playai-tts", groq.model)
        assertEquals("Fritz-PlayAI", groq.voice)
        // OpenAI TTS 在 /v1/audio/speech 上 2027-01-06 下线，不预置。
        assertTrue(SpeechProviderPresetCatalog.ttsPresets.none { it.id.startsWith("openai") })
    }

    @Test
    fun allSpeechPresetsUseHttpsAndHaveDisplayNamesAndModels() {
        assertTrue(SpeechProviderPresetCatalog.all.all { it.baseUrl.startsWith("https://") })
        assertTrue(SpeechProviderPresetCatalog.all.all { it.displayName.isNotBlank() && it.model.isNotBlank() })
        assertEquals(
            SpeechProviderPresetCatalog.asrPresets.size + SpeechProviderPresetCatalog.ttsPresets.size,
            SpeechProviderPresetCatalog.all.size
        )
        // 每家都有预填地址与模型，Key 页只填 Key、不手填地址。
        assertTrue(SpeechProviderPresetCatalog.all.all { it.baseUrl.length > "https://".length && it.model.isNotBlank() })
    }

    @Test
    fun probePathDependsOnAdapter() {
        assertEquals("models", SpeechProviderPresetCatalog.probePath(SpeechPresetAdapter.OPENAI_COMPATIBLE))
        assertEquals(
            "api/v1/deployments/models?page_no=1&page_size=1",
            SpeechProviderPresetCatalog.probePath(SpeechPresetAdapter.DASHSCOPE_NATIVE)
        )
        assertTrue(
            SpeechProviderPresetCatalog.all
                .filter { it.adapter == SpeechPresetAdapter.DASHSCOPE_NATIVE }
                .all { it.id.startsWith("dashscope-") }
        )
    }
}
