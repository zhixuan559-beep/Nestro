package app.nestro.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 项3 通话跟随全局配置解析断言（JVM 单测）：
 * - 全局=DeepSeek（含音色 stella）-> 解析结果=DeepSeek+stella，且构造 DeepSeek ASR/TTS provider；
 * - 全局未配 -> 明确的 NotConfigured（绝不静默默认 OpenAI）；
 * - 全局部分配置 / Key 为空 / 不支持通话能力 -> 明确人话失败态，不回退 OpenAI。
 */
class CallVoiceConfigResolverTest {

    private fun deepSeekAsrConfig(apiKey: String = "sk-ds") = SpeechProviderConfig(
        providerId = "deepseek-native",
        baseUrl = "https://api.deepseek.com",
        apiKey = apiKey,
        model = "",
        voice = null,
        inputModel = "deepseek-asr",
        outputModel = "deepseek-asr",
        presetId = "deepseek-asr"
    )

    private fun deepSeekTtsConfig(voice: String? = "stella", apiKey: String = "sk-ds") = SpeechProviderConfig(
        providerId = "deepseek-native",
        baseUrl = "https://api.deepseek.com",
        apiKey = apiKey,
        model = "",
        voice = voice,
        inputModel = "deepseek-tts",
        outputModel = "deepseek-tts",
        presetId = "deepseek-tts"
    )

    @Test
    fun resolvesGlobalDeepSeekWithStellaAndBuildsDeepSeekProviders() {
        val resolution = CallVoiceConfigResolver.resolveConfigs(
            asrConfig = deepSeekAsrConfig(),
            ttsConfig = deepSeekTtsConfig(voice = "stella"),
            legacyConfig = null,
            hasChatModel = true
        )
        assertTrue(resolution is CallVoiceResolution.AsrTtsReady)
        val ready = resolution as CallVoiceResolution.AsrTtsReady
        assertEquals("deepseek-asr", ready.asrConfig.presetId)
        assertEquals("deepseek-tts", ready.ttsConfig.presetId)
        assertEquals("stella", ready.voice)
        assertEquals("stella", ready.ttsConfig.voice)

        val (inputProvider, outputProvider) = CallVoiceConfigResolver.buildAsrTtsProviders(ready)
        assertTrue(inputProvider is DeepSeekSpeechInputProvider)
        assertTrue(outputProvider is DeepSeekSpeechOutputProvider)
    }

    @Test
    fun resolvesGlobalDeepSeekTideVoicePreservingSelection() {
        val resolution = CallVoiceConfigResolver.resolveConfigs(
            asrConfig = deepSeekAsrConfig(),
            ttsConfig = deepSeekTtsConfig(voice = "tide"),
            legacyConfig = null,
            hasChatModel = true
        )
        val ready = resolution as CallVoiceResolution.AsrTtsReady
        assertEquals("tide", ready.voice)
        assertEquals("tide", ready.ttsConfig.voice)
    }

    @Test
    fun unconfiguredGlobalReturnsNotConfiguredWithoutOpenAiFallback() {
        val resolution = CallVoiceConfigResolver.resolve(
            asr = SpeechSlotDiagnostic.NotSet,
            tts = SpeechSlotDiagnostic.NotSet,
            legacy = SpeechSlotDiagnostic.NotSet,
            hasChatModel = true
        )
        assertTrue(resolution is CallVoiceResolution.NotConfigured)
        val msg = (resolution as CallVoiceResolution.NotConfigured).message
        assertTrue(msg.contains("语音模型"))
    }

    @Test
    fun missingApiKeyReportsExactMissingSlot() {
        val missingAsrKey = CallVoiceConfigResolver.resolve(
            asr = SpeechSlotDiagnostic.MissingKey("deepseek-asr", "deepseek-native", "DeepSeek"),
            tts = SpeechSlotDiagnostic.Ready(deepSeekTtsConfig("stella"))
        )
        assertTrue(missingAsrKey is CallVoiceResolution.MissingField)
        assertTrue((missingAsrKey as CallVoiceResolution.MissingField).message.contains("语音识别"))
        assertTrue(missingAsrKey.message.contains("API Key"))

        val missingTtsOnly = CallVoiceConfigResolver.resolve(
            asr = SpeechSlotDiagnostic.Ready(deepSeekAsrConfig()),
            tts = SpeechSlotDiagnostic.NotSet
        )
        assertTrue(missingTtsOnly is CallVoiceResolution.MissingField)
        assertTrue((missingTtsOnly as CallVoiceResolution.MissingField).message.contains("语音合成"))
    }

    @Test
    fun unsupportedCapabilityNeverFallsBackToOpenAi() {
        val unsupportedProvider = deepSeekTtsConfig("stella").copy(
            providerId = "unknown-vendor",
            presetId = ""
        )
        val resolution = CallVoiceConfigResolver.resolveConfigs(
            asrConfig = deepSeekAsrConfig(),
            ttsConfig = unsupportedProvider,
            hasChatModel = true
        )
        assertTrue(resolution is CallVoiceResolution.UnsupportedCapability)

        val missingChatModel = CallVoiceConfigResolver.resolveConfigs(
            asrConfig = deepSeekAsrConfig(),
            ttsConfig = deepSeekTtsConfig("stella"),
            hasChatModel = false
        )
        assertTrue(missingChatModel is CallVoiceResolution.UnsupportedCapability)
        assertTrue((missingChatModel as CallVoiceResolution.UnsupportedCapability).message.contains("语言模型"))
    }
}
