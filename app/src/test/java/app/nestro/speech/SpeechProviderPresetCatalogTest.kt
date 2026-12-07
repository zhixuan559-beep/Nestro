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
        assertEquals("aai-kyla", assemblyAi.voice)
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
        // 第十一轮：playai-tts 已关停，换官方替代 Orpheus。
        assertEquals("canopylabs/orpheus-v1-english", groq.model)
        assertEquals("autumn", groq.voice)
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

    /** 第十一轮第 1 项：音色清单只认官方文档；无清单厂家不凑假选项。 */
    @Test
    fun ttsVoiceOptionsComeFromOfficialLists() {
        val deepseek = SpeechProviderPresetCatalog.byId("deepseek-tts")!!
        assertEquals(listOf("stella", "tide"), deepseek.voices.map { it.id })
        assertEquals("tide", deepseek.effectiveVoice("tide"))
        assertEquals("stella", deepseek.effectiveVoice("不存在的音色"))
        assertEquals("stella", deepseek.effectiveVoice(null))

        val dashscope = SpeechProviderPresetCatalog.byId("dashscope-tts")!!
        assertTrue(dashscope.voices.size >= 20)
        assertEquals("Cherry", dashscope.voices.first().id)
        assertTrue(dashscope.description.contains("48"))

        val siliconflow = SpeechProviderPresetCatalog.byId("siliconflow-tts")!!
        assertEquals(8, siliconflow.voices.size)
        assertTrue(siliconflow.voices.all { it.id.startsWith("FunAudioLLM/CosyVoice2-0.5B:") })

        val assemblyAi = SpeechProviderPresetCatalog.byId("assemblyai-tts")!!
        assertTrue(assemblyAi.voices.size >= 10)
        assertTrue(assemblyAi.voices.all { it.id.startsWith("aai-") })
        // alloy 等 OpenAI 风格名是假选择，不许进清单。
        assertTrue(assemblyAi.voices.none { it.id == "alloy" })

        val groq = SpeechProviderPresetCatalog.byId("groq-tts")!!
        assertEquals(
            listOf("autumn", "diana", "hannah", "austin", "daniel", "troy"),
            groq.voices.map { it.id }
        )
        assertTrue(groq.description.contains("200"))

        // 火山 Ark 官方音色清单未核实到：不设下拉，只保留单音色。
        val ark = SpeechProviderPresetCatalog.byId("ark-tts")!!
        assertTrue(ark.voices.isEmpty())
        assertEquals("multi_female_tuanzi_v3_uranus_bigtts", ark.effectiveVoice("随便什么"))

        // ASR 预置没有音色概念。
        assertTrue(SpeechProviderPresetCatalog.asrPresets.all { it.voices.isEmpty() })
        // 每家默认音色都在自家清单里（有清单时）。
        assertTrue(
            SpeechProviderPresetCatalog.ttsPresets
                .filter { it.voices.isNotEmpty() }
                .all { preset -> preset.voices.any { it.id == preset.voice } }
        )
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
