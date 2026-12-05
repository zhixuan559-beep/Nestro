package app.nestro.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第八轮第 2 项：语音预置目录断言。ASR 与 TTS 分开选；只列能在现有 OpenAI 兼容客户端上
 * 真跑的厂家（官方文档核对，2026-12-06）；百炼/火山原生语音需新适配器，本轮不列。
 */
class SpeechProviderPresetCatalogTest {

    @Test
    fun asrPresetUsesOpenAiTranscribeModel() {
        assertTrue(SpeechProviderPresetCatalog.asrPresets.isNotEmpty())
        val openAi = SpeechProviderPresetCatalog.byId("openai-asr")!!
        assertEquals(SpeechPresetKind.ASR, openAi.kind)
        assertEquals("https://api.openai.com/v1", openAi.baseUrl)
        assertEquals("gpt-transcribe", openAi.model)
        // 已下线/将下线的识别模型不许进预置。
        assertTrue(SpeechProviderPresetCatalog.asrPresets.none { it.model == "whisper-1" })
    }

    @Test
    fun ttsPresetUsesAssemblyAiWithOpenAiCompatibleEndpoint() {
        assertTrue(SpeechProviderPresetCatalog.ttsPresets.isNotEmpty())
        val assemblyAi = SpeechProviderPresetCatalog.byId("assemblyai-tts")!!
        assertEquals(SpeechPresetKind.TTS, assemblyAi.kind)
        assertEquals("https://tts.us.assemblyai.com/v1/openai", assemblyAi.baseUrl)
        assertEquals("assemblyai-tts-en", assemblyAi.model)
        assertEquals("alloy", assemblyAi.voice)
        // OpenAI TTS 在 /v1/audio/speech 上 2027-01-06 下线，不预置。
        assertTrue(SpeechProviderPresetCatalog.ttsPresets.none { it.id.startsWith("openai") })
    }

    @Test
    fun allSpeechPresetsUseHttpsAndHaveDisplayNames() {
        assertTrue(SpeechProviderPresetCatalog.all.all { it.baseUrl.startsWith("https://") })
        assertTrue(SpeechProviderPresetCatalog.all.all { it.displayName.isNotBlank() && it.model.isNotBlank() })
        assertEquals(
            SpeechProviderPresetCatalog.asrPresets.size + SpeechProviderPresetCatalog.ttsPresets.size,
            SpeechProviderPresetCatalog.all.size
        )
    }
}
