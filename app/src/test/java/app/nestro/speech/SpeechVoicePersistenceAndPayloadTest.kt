package app.nestro.speech

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 项2 音色整链断言（JVM 单测）：
 * UI 音色选项 ID -> SpeechProviderConfigCodec 持久化编解码 -> config.voice -> 各家 TTS 请求体构造。
 */
class SpeechVoicePersistenceAndPayloadTest {

    private fun deepSeekTtsConfig(voice: String?): SpeechProviderConfig = SpeechProviderConfig(
        providerId = "deepseek-native",
        baseUrl = "https://api.deepseek.com",
        apiKey = "sk-deepseek-test",
        model = "",
        voice = voice,
        inputModel = "deepseek-tts",
        outputModel = "deepseek-tts",
        presetId = "deepseek-tts"
    )

    @Test
    fun deepSeekFemaleVoiceStellaPersistsAndBuildsStellaVoiceId() {
        val preset = SpeechProviderPresetCatalog.byId("deepseek-tts")!!
        val selectedId = preset.voices.first { it.label.contains("女声") }.id
        assertEquals("stella", selectedId)

        val storedJson = SpeechProviderConfigCodec.encodeMetadataJson(
            deepSeekTtsConfig(preset.effectiveVoice(selectedId)),
            keyId = "k-1"
        )
        val restored = SpeechProviderConfigCodec.decodeMetadataJson(storedJson, "sk-deepseek-test")!!
        assertEquals("stella", restored.voice)

        val requestJson = JSONObject(DeepSeekSpeechPayload.buildTtsBody("你好", restored))
        assertEquals("stella", requestJson.getString("voice_id"))
        assertEquals("wav", requestJson.getString("format"))
    }

    @Test
    fun deepSeekMaleVoiceTidePersistsAndBuildsTideVoiceId() {
        val preset = SpeechProviderPresetCatalog.byId("deepseek-tts")!!
        val selectedId = preset.voices.first { it.label.contains("男声") }.id
        assertEquals("tide", selectedId)

        val storedJson = SpeechProviderConfigCodec.encodeMetadataJson(
            deepSeekTtsConfig(preset.effectiveVoice(selectedId)),
            keyId = "k-2"
        )
        val restored = SpeechProviderConfigCodec.decodeMetadataJson(storedJson, "sk-deepseek-test")!!
        assertEquals("tide", restored.voice)

        val requestJson = JSONObject(DeepSeekSpeechPayload.buildTtsBody("你好", restored))
        assertEquals("tide", requestJson.getString("voice_id"))
    }

    @Test
    fun deepSeekUnselectedVoiceDefaultsToStellaConsistentlyWithUi() {
        val preset = SpeechProviderPresetCatalog.byId("deepseek-tts")!!
        val uiDefault = preset.effectiveVoice(null)
        assertEquals("stella", uiDefault)

        // 旧配置或未显式选音色（null/空串）写盘后重读，也与 UI 默认一致为 stella
        val storedJson = SpeechProviderConfigCodec.encodeMetadataJson(
            deepSeekTtsConfig(null),
            keyId = "k-3"
        )
        val restored = SpeechProviderConfigCodec.decodeMetadataJson(storedJson, "sk-deepseek-test")!!
        assertEquals(uiDefault, restored.voice)

        val requestJson = JSONObject(DeepSeekSpeechPayload.buildTtsBody("你好", restored))
        assertEquals("stella", requestJson.getString("voice_id"))
    }

    @Test
    fun deepSeekRejectsUnknownVoiceInsteadOfSilentlySwapping() {
        assertThrows(IllegalArgumentException::class.java) {
            DeepSeekSpeechPayload.resolveVoice(deepSeekTtsConfig("alloy"))
        }
    }

    @Test
    fun otherTtsPresetsPersistSelectedVoiceAndAvoidAlloyFallbackWhenUnselected() {
        // 百炼 Qwen-TTS
        val dashscopePreset = SpeechProviderPresetCatalog.byId("dashscope-tts")!!
        val dashscopeStored = SpeechProviderConfigCodec.encodeMetadataJson(
            SpeechProviderConfig(
                providerId = "dashscope-native",
                baseUrl = dashscopePreset.baseUrl,
                apiKey = "sk-dash",
                model = "",
                voice = "Ethan",
                inputModel = dashscopePreset.model,
                outputModel = dashscopePreset.model,
                presetId = dashscopePreset.id
            ),
            keyId = "k-dash"
        )
        val dashscopeRestored = SpeechProviderConfigCodec.decodeMetadataJson(dashscopeStored, "sk-dash")!!
        assertEquals("Ethan", dashscopeRestored.voice)
        val dashBody = JSONObject(DashscopeSpeechPayload.buildTtsBody("你好", dashscopeRestored))
        assertEquals("Ethan", dashBody.getJSONObject("input").getString("voice"))

        val dashDefaultBody = JSONObject(
            DashscopeSpeechPayload.buildTtsBody("你好", dashscopeRestored.copy(voice = null))
        )
        assertEquals("Cherry", dashDefaultBody.getJSONObject("input").getString("voice"))

        // Groq Orpheus / AssemblyAI / 硅基流动 / 火山 Ark
        val openAiCompatExpectations = listOf(
            "groq-tts" to ("daniel" to "autumn"),
            "assemblyai-tts" to ("aai-peter" to "aai-kyla"),
            "siliconflow-tts" to ("FunAudioLLM/CosyVoice2-0.5B:claire" to "FunAudioLLM/CosyVoice2-0.5B:anna"),
            "ark-tts" to ("multi_female_tuanzi_v3_uranus_bigtts" to "multi_female_tuanzi_v3_uranus_bigtts")
        )
        openAiCompatExpectations.forEach { (presetId, voices) ->
            val (chosenVoice, defaultVoice) = voices
            val preset = SpeechProviderPresetCatalog.byId(presetId)!!
            val encoded = SpeechProviderConfigCodec.encodeMetadataJson(
                SpeechProviderConfig(
                    providerId = "openai-compatible",
                    baseUrl = preset.baseUrl,
                    apiKey = "sk-compat",
                    model = "",
                    voice = chosenVoice,
                    inputModel = preset.model,
                    outputModel = preset.model,
                    presetId = preset.id
                ),
                keyId = "k-$presetId"
            )
            val decoded = SpeechProviderConfigCodec.decodeMetadataJson(encoded, "sk-compat")!!
            assertEquals(chosenVoice, decoded.voice)

            val chosenPayload = JSONObject(
                OpenAiSpeechPayload.build(decoded.outputModel, "hello", decoded.voice, decoded.presetId)
            )
            assertEquals(chosenVoice, chosenPayload.getString("voice"))

            val defaultPayload = JSONObject(
                OpenAiSpeechPayload.build(decoded.outputModel, "hello", null, decoded.presetId)
            )
            assertEquals(defaultVoice, defaultPayload.getString("voice"))
        }
    }
}
