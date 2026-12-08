package app.nestro.speech

object SpeechCrossSlotPolicy {

    // 从 source 槽派生目标 kind 的配置
    fun derive(source: SpeechProviderConfig?, targetKind: SpeechPresetKind): SpeechProviderConfig? {
        if (source == null) return null
        val sourcePreset = SpeechProviderPresetCatalog.byId(source.presetId) ?: return null
        if (sourcePreset.kind == targetKind) return null

        val sourceVendor = vendorPrefix(sourcePreset.id) ?: return null
        val candidates = when (targetKind) {
            SpeechPresetKind.ASR -> SpeechProviderPresetCatalog.asrPresets
            SpeechPresetKind.TTS -> SpeechProviderPresetCatalog.ttsPresets
        }
        val targetPreset = candidates.firstOrNull { p ->
            val vendor = vendorPrefix(p.id) ?: return@firstOrNull false
            if (vendor != sourceVendor) return@firstOrNull false
            val sameNativeAdapter = p.adapter == sourcePreset.adapter &&
                (p.adapter == SpeechPresetAdapter.DASHSCOPE_NATIVE ||
                    p.adapter == SpeechPresetAdapter.DEEPSEEK_NATIVE)
            val sameBase = p.baseUrl == sourcePreset.baseUrl
            sameNativeAdapter || sameBase
        } ?: return null

        return SpeechProviderConfig(
            providerId = source.providerId,
            baseUrl = targetPreset.baseUrl,
            apiKey = source.apiKey,
            model = "",
            voice = targetPreset.effectiveVoice(null),
            inputModel = targetPreset.model,
            outputModel = targetPreset.model,
            presetId = targetPreset.id
        )
    }

    // 优先级：当前槽 > 旧槽 > 从另一槽派生
    fun resolve(
        kind: SpeechPresetKind,
        slot: SpeechProviderConfig?,
        legacy: SpeechProviderConfig?,
        otherSlot: SpeechProviderConfig?
    ): SpeechProviderConfig? {
        return slot ?: legacy ?: derive(otherSlot, kind)
    }

    // 取厂家前缀：去掉 -asr / -tts 后缀
    private fun vendorPrefix(id: String): String? {
        return when {
            id.endsWith("-asr") -> id.removeSuffix("-asr")
            id.endsWith("-tts") -> id.removeSuffix("-tts")
            else -> null
        }
    }
}
