package app.nestro.speech

/**
 * 全局语音配置分槽的诊断结果（供纯函数解析与 UI 状态反馈使用，不回退到任何隐式默认厂家）。
 */
sealed interface SpeechSlotDiagnostic {
    data object NotSet : SpeechSlotDiagnostic
    data class MissingKey(val presetId: String, val providerId: String, val displayName: String) : SpeechSlotDiagnostic
    data class Invalid(val reason: String) : SpeechSlotDiagnostic
    data class Ready(val config: SpeechProviderConfig) : SpeechSlotDiagnostic
}

/**
 * 通话配置解析结果：直接跟随全局语音配置（SpeechProviderConfigStore 的 ASR/TTS 分槽或手动配置），
 * 绝不静默默认 OpenAI。
 */
sealed interface CallVoiceResolution {
    data class AsrTtsReady(
        val asrConfig: SpeechProviderConfig,
        val ttsConfig: SpeechProviderConfig,
        val voice: String?
    ) : CallVoiceResolution

    data class RealtimeReady(
        val config: SpeechProviderConfig,
        val voice: String?
    ) : CallVoiceResolution

    data class NotConfigured(val message: String) : CallVoiceResolution
    data class MissingField(val message: String) : CallVoiceResolution
    data class UnsupportedCapability(val message: String) : CallVoiceResolution
}

object CallVoiceConfigResolver {
    private val supportedProviderIds = setOf("openai-compatible", "deepseek-native", "dashscope-native")

    fun resolveFromStore(
        store: SpeechProviderConfigStore,
        hasChatModel: Boolean = true
    ): CallVoiceResolution = resolve(
        asr = store.inspectSlot(SpeechPresetKind.ASR),
        tts = store.inspectSlot(SpeechPresetKind.TTS),
        legacy = store.inspectLegacy(),
        hasChatModel = hasChatModel
    )

    fun resolveConfigs(
        asrConfig: SpeechProviderConfig?,
        ttsConfig: SpeechProviderConfig?,
        legacyConfig: SpeechProviderConfig? = null,
        hasChatModel: Boolean = true
    ): CallVoiceResolution = resolve(
        asr = asrConfig?.let { SpeechSlotDiagnostic.Ready(it) } ?: SpeechSlotDiagnostic.NotSet,
        tts = ttsConfig?.let { SpeechSlotDiagnostic.Ready(it) } ?: SpeechSlotDiagnostic.NotSet,
        legacy = legacyConfig?.let { SpeechSlotDiagnostic.Ready(it) } ?: SpeechSlotDiagnostic.NotSet,
        hasChatModel = hasChatModel
    )

    fun resolve(
        asr: SpeechSlotDiagnostic,
        tts: SpeechSlotDiagnostic,
        legacy: SpeechSlotDiagnostic = SpeechSlotDiagnostic.NotSet,
        hasChatModel: Boolean = true
    ): CallVoiceResolution {
        if (asr is SpeechSlotDiagnostic.NotSet &&
            tts is SpeechSlotDiagnostic.NotSet &&
            legacy is SpeechSlotDiagnostic.NotSet
        ) {
            return CallVoiceResolution.NotConfigured(
                "未配置全局语音服务，请前往「设置 › 模型 › 语音模型」配置语音识别与语音合成"
            )
        }

        if (asr is SpeechSlotDiagnostic.MissingKey && tts is SpeechSlotDiagnostic.MissingKey) {
            return CallVoiceResolution.MissingField("全局语音识别和语音合成的 API Key 均未填写")
        }
        if (asr is SpeechSlotDiagnostic.MissingKey) {
            return CallVoiceResolution.MissingField("全局语音识别（${asr.displayName}）API Key 未填写")
        }
        if (tts is SpeechSlotDiagnostic.MissingKey) {
            return CallVoiceResolution.MissingField("全局语音合成（${tts.displayName}）API Key 未填写")
        }
        if (asr is SpeechSlotDiagnostic.Invalid) {
            return CallVoiceResolution.MissingField("全局语音识别配置无效：${asr.reason}")
        }
        if (tts is SpeechSlotDiagnostic.Invalid) {
            return CallVoiceResolution.MissingField("全局语音合成配置无效：${tts.reason}")
        }

        if (asr is SpeechSlotDiagnostic.NotSet && tts is SpeechSlotDiagnostic.NotSet) {
            when (legacy) {
                is SpeechSlotDiagnostic.MissingKey ->
                    return CallVoiceResolution.MissingField("全局语音服务（${legacy.displayName}）API Key 未填写")
                is SpeechSlotDiagnostic.Invalid ->
                    return CallVoiceResolution.MissingField("全局语音服务配置无效：${legacy.reason}")
                is SpeechSlotDiagnostic.Ready -> {
                    if (legacy.config.model.isNotBlank()) {
                        if (!supportsRealtime(legacy.config)) {
                            return CallVoiceResolution.UnsupportedCapability(
                                "当前语音服务商不支持实时语音通话能力，请改用兼容实时协议的服务或在语音模型中配置识别与合成"
                            )
                        }
                        val voice = SpeechProviderConfigCodec.resolveEffectiveVoice(legacy.config)
                        return CallVoiceResolution.RealtimeReady(legacy.config.copy(voice = voice), voice)
                    }
                }
                SpeechSlotDiagnostic.NotSet -> Unit
            }
        }

        val readyLegacy = legacy as? SpeechSlotDiagnostic.Ready
        val readyAsr = (asr as? SpeechSlotDiagnostic.Ready)?.config ?: readyLegacy?.config
        val readyTts = (tts as? SpeechSlotDiagnostic.Ready)?.config ?: readyLegacy?.config

        if (readyAsr == null) {
            return CallVoiceResolution.MissingField(
                "全局语音识别未配置，请前往「设置 › 模型 › 语音模型」配置语音识别"
            )
        }
        if (readyTts == null) {
            return CallVoiceResolution.MissingField(
                "全局语音合成未配置，请前往「设置 › 模型 › 语音模型」配置语音合成"
            )
        }

        if (!supportsAsr(readyAsr)) {
            return CallVoiceResolution.UnsupportedCapability(
                "当前语音识别服务商不支持通话语音识别能力，请检查全局语音模型配置"
            )
        }
        if (!supportsTts(readyTts)) {
            return CallVoiceResolution.UnsupportedCapability(
                "当前语音合成服务商不支持通话语音合成能力，请检查全局语音模型配置"
            )
        }
        if (!hasChatModel) {
            return CallVoiceResolution.UnsupportedCapability(
                "尚未配置语言模型，通话无法生成回复；请先在模型设置里配置语言模型"
            )
        }

        val effectiveVoice = SpeechProviderConfigCodec.resolveEffectiveVoice(readyTts)
        return CallVoiceResolution.AsrTtsReady(
            asrConfig = readyAsr,
            ttsConfig = readyTts.copy(voice = effectiveVoice),
            voice = effectiveVoice
        )
    }

    fun buildAsrTtsProviders(
        resolution: CallVoiceResolution.AsrTtsReady,
        dashscopeTransport: DashscopeSpeechTransport = HttpUrlConnectionDashscopeSpeechTransport(),
        deepSeekTransport: DeepSeekSpeechTransport = HttpUrlConnectionDeepSeekSpeechTransport()
    ): Pair<SpeechInputProvider, SpeechOutputProvider> {
        val inputProvider = SpeechProviderFactory.inputProvider(
            resolution.asrConfig,
            transport = dashscopeTransport,
            deepSeekTransport = deepSeekTransport
        )
        val outputProvider = SpeechProviderFactory.outputProvider(
            resolution.ttsConfig,
            transport = dashscopeTransport,
            deepSeekTransport = deepSeekTransport
        )
        return inputProvider to outputProvider
    }

    private fun supportsRealtime(config: SpeechProviderConfig): Boolean {
        if (runCatching { config.validateForRemoteProvider() }.isFailure) return false
        if (config.model.isBlank()) return false
        if (config.providerId != "openai-compatible") return false
        val preset = config.presetId.takeIf { it.isNotBlank() }?.let { SpeechProviderPresetCatalog.byId(it) }
        return preset == null || preset.adapter == SpeechPresetAdapter.OPENAI_COMPATIBLE
    }

    private fun supportsAsr(config: SpeechProviderConfig): Boolean {
        if (runCatching { config.validateForRemoteProvider() }.isFailure) return false
        if (config.inputModel.isBlank()) return false
        val preset = config.presetId.takeIf { it.isNotBlank() }?.let { SpeechProviderPresetCatalog.byId(it) }
        if (preset != null && preset.kind != SpeechPresetKind.ASR) return false
        return config.providerId in supportedProviderIds
    }

    private fun supportsTts(config: SpeechProviderConfig): Boolean {
        if (runCatching { config.validateForRemoteProvider() }.isFailure) return false
        if (config.outputModel.isBlank()) return false
        val preset = config.presetId.takeIf { it.isNotBlank() }?.let { SpeechProviderPresetCatalog.byId(it) }
        if (preset != null && preset.kind != SpeechPresetKind.TTS) return false
        return config.providerId in supportedProviderIds
    }
}
