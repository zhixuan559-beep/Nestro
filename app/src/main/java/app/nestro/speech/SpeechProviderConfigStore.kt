package app.nestro.speech

import android.content.Context
import app.nestro.data.LocalVault
import org.json.JSONObject
import java.util.UUID

/**
 * Stores non-secret provider metadata in preferences and the API key in Android Keystore-backed
 * encrypted storage. Each save rotates the encrypted-key record so a failed metadata write
 * cannot destroy the previously saved working configuration.
 *
 * 第八轮第 2 项：ASR 与 TTS 分开选、全局生效——两个分槽（asr/tts）各存一份配置与 Key，
 * 各自对应一个预置厂家。旧的单份配置（provider_metadata）原样保留：实时通话仍走它，
 * 分槽没配时识别/合成也回退到它，老用户不受影响。
 */
class SpeechProviderConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("nestro_voice_provider_v1", Context.MODE_PRIVATE)

    fun save(config: SpeechProviderConfig) {
        saveToKey(METADATA_KEY, config)
    }

    fun read(): SpeechProviderConfig? = readFromKey(METADATA_KEY)

    fun delete() {
        deleteKey(METADATA_KEY)
    }

    /** 第八轮第 2 项：按 ASR/TTS 分槽保存一份预置配置（厂家地址与模型已预填，只存用户 Key）。 */
    fun saveSlot(kind: SpeechPresetKind, config: SpeechProviderConfig) {
        saveToKey(slotMetadataKey(kind), config)
    }

    /** 第八轮第 2 项：读某分槽的预置配置；没配返回 null，调用方再回退到旧单份配置。 */
    fun readSlot(kind: SpeechPresetKind): SpeechProviderConfig? = readFromKey(slotMetadataKey(kind))

    fun deleteSlot(kind: SpeechPresetKind) {
        deleteKey(slotMetadataKey(kind))
    }

    /**
     * 识别/合成取配置的统一入口——分槽优先，旧单份配置兜底；
     * 第16轮：本槽与旧单份都空时，从另一槽同厂家配置跨槽推导（同 Key 互通，
     * 只配了 DeepSeek TTS 槽也能直接识别，不再误报未配）。推导规则见 SpeechCrossSlotPolicy。
     */
    fun readFor(kind: SpeechPresetKind): SpeechProviderConfig? {
        val otherKind = when (kind) {
            SpeechPresetKind.ASR -> SpeechPresetKind.TTS
            SpeechPresetKind.TTS -> SpeechPresetKind.ASR
        }
        return SpeechCrossSlotPolicy.resolve(
            kind = kind,
            slot = readSlot(kind),
            legacy = read(),
            otherSlot = readSlot(otherKind)
        )
    }

    fun inspectSlot(kind: SpeechPresetKind): SpeechSlotDiagnostic = inspectKey(slotMetadataKey(kind))

    fun inspectLegacy(): SpeechSlotDiagnostic = inspectKey(METADATA_KEY)

    private fun slotMetadataKey(kind: SpeechPresetKind): String = when (kind) {
        SpeechPresetKind.ASR -> METADATA_KEY_ASR
        SpeechPresetKind.TTS -> METADATA_KEY_TTS
    }

    private fun saveToKey(metadataKey: String, config: SpeechProviderConfig) {
        config.validateForRemoteProvider()
        val previousKeyId = readKeyIdFromKey(metadataKey)
        val nextKeyId = "speech-provider-${UUID.randomUUID()}"
        LocalVault.writeApiKey(appContext, nextKeyId, config.apiKey)
        val metadataJson = SpeechProviderConfigCodec.encodeMetadataJson(config, nextKeyId)
        if (!preferences.edit().putString(metadataKey, metadataJson).commit()) {
            LocalVault.deleteApiKey(appContext, nextKeyId)
            error("语音服务配置保存失败")
        }
        previousKeyId?.takeIf { it != nextKeyId }?.let { LocalVault.deleteApiKey(appContext, it) }
    }

    private fun readFromKey(metadataKey: String): SpeechProviderConfig? =
        (inspectKey(metadataKey) as? SpeechSlotDiagnostic.Ready)?.config

    private fun inspectKey(metadataKey: String): SpeechSlotDiagnostic {
        val raw = preferences.getString(metadataKey, null) ?: return SpeechSlotDiagnostic.NotSet
        return SpeechProviderConfigCodec.inspectMetadataJson(raw) { keyId ->
            runCatching { LocalVault.readApiKey(appContext, keyId) }.getOrDefault("")
        }
    }

    private fun deleteKey(metadataKey: String) {
        readKeyIdFromKey(metadataKey)?.let { LocalVault.deleteApiKey(appContext, it) }
        check(preferences.edit().remove(metadataKey).commit()) { "语音服务配置删除失败" }
    }

    private fun readKeyId(): String? = readKeyIdFromKey(METADATA_KEY)

    private fun readKeyIdFromKey(metadataKey: String): String? {
        val raw = preferences.getString(metadataKey, null) ?: return null
        return SpeechProviderConfigCodec.extractKeyId(raw)
    }

    private companion object {
        const val METADATA_KEY = "provider_metadata"
        const val METADATA_KEY_ASR = "provider_metadata_asr"
        const val METADATA_KEY_TTS = "provider_metadata_tts"
    }
}

/**
 * 语音配置元数据编解码与音色解析（纯函数，不依赖 Android Context，可直接 JVM 单测）。
 * 存/读使用一致字段名（voice 存音色 ID），避免显示名与 ID 混淆或默认值冲掉已选值。
 */
internal object SpeechProviderConfigCodec {
    fun encodeMetadataJson(config: SpeechProviderConfig, keyId: String): String =
        JSONObject()
            .put("providerId", config.providerId)
            .put("presetId", config.presetId)
            .put("keyId", keyId)
            .put("baseUrl", config.baseUrl.trim().trimEnd('/'))
            .put("model", config.model.trim())
            .put("inputModel", config.inputModel.trim())
            .put("outputModel", config.outputModel.trim())
            .put("voice", config.voice?.trim().orEmpty())
            .toString()

    fun decodeMetadataJson(raw: String, apiKey: String): SpeechProviderConfig? =
        (inspectMetadataJson(raw) { apiKey } as? SpeechSlotDiagnostic.Ready)?.config

    fun extractKeyId(raw: String): String? = runCatching {
        val metadata = JSONObject(raw)
        metadata.optString("keyId").takeIf {
            it.matches(Regex("[A-Za-z0-9_.-]{1,120}"))
        } ?: metadata.optString("providerId")
            .takeIf { it.matches(Regex("[a-zA-Z0-9._-]{1,80}")) }
            ?.let { "speech-provider-$it" }
    }.getOrNull()

    fun resolveEffectiveVoice(config: SpeechProviderConfig): String? {
        val clean = config.voice?.trim()?.ifBlank { null }
        val preset = config.presetId.takeIf { it.isNotBlank() }?.let { SpeechProviderPresetCatalog.byId(it) }
        return if (preset != null) preset.effectiveVoice(clean) else clean
    }

    fun inspectMetadataJson(raw: String, readApiKey: (keyId: String) -> String): SpeechSlotDiagnostic {
        val metadata = runCatching { JSONObject(raw) }.getOrNull()
            ?: return SpeechSlotDiagnostic.Invalid("语音配置格式损坏")
        val providerId = metadata.optString("providerId")
        if (!providerId.matches(Regex("[a-zA-Z0-9._-]{1,80}"))) {
            return SpeechSlotDiagnostic.Invalid("语音服务商标识无效")
        }
        val presetId = metadata.optString("presetId").trim()
        val preset = presetId.takeIf { it.isNotBlank() }?.let { SpeechProviderPresetCatalog.byId(it) }
        val displayName = preset?.displayName ?: providerId
        val keyId = metadata.optString("keyId").takeIf {
            it.matches(Regex("[A-Za-z0-9_.-]{1,120}"))
        } ?: "speech-provider-$providerId"
        val apiKey = runCatching { readApiKey(keyId) }.getOrDefault("")
        if (apiKey.isBlank()) {
            return SpeechSlotDiagnostic.MissingKey(presetId = presetId, providerId = providerId, displayName = displayName)
        }
        val storedInputModel = metadata.optString("inputModel").trim()
        val storedOutputModel = metadata.optString("outputModel").trim()
        val resolvedInputModel = storedInputModel.ifBlank { preset?.model.orEmpty() }
        val resolvedOutputModel = storedOutputModel.ifBlank { preset?.model.orEmpty() }
        val storedVoice = metadata.optString("voice").trim().ifBlank { null }
        val resolvedVoice = if (preset != null) preset.effectiveVoice(storedVoice) else storedVoice
        return runCatching {
            SpeechProviderConfig(
                providerId = providerId,
                baseUrl = metadata.optString("baseUrl"),
                apiKey = apiKey,
                model = metadata.optString("model"),
                voice = resolvedVoice,
                inputModel = resolvedInputModel,
                outputModel = resolvedOutputModel,
                presetId = presetId
            ).also { it.validateForRemoteProvider() }
        }.fold(
            onSuccess = { SpeechSlotDiagnostic.Ready(it) },
            onFailure = { SpeechSlotDiagnostic.Invalid(it.message ?: "语音服务配置无效") }
        )
    }
}
