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
     * 第八轮第 2 项：识别/合成取配置的统一入口——分槽优先，旧单份配置兜底。
     * 实时通话不走这里，仍用 read()（实时模型只在旧单份配置里）。
     */
    fun readFor(kind: SpeechPresetKind): SpeechProviderConfig? = readSlot(kind) ?: read()

    private fun slotMetadataKey(kind: SpeechPresetKind): String = when (kind) {
        SpeechPresetKind.ASR -> METADATA_KEY_ASR
        SpeechPresetKind.TTS -> METADATA_KEY_TTS
    }

    private fun saveToKey(metadataKey: String, config: SpeechProviderConfig) {
        config.validateForRemoteProvider()
        val previousKeyId = readKeyIdFromKey(metadataKey)
        val nextKeyId = "speech-provider-${UUID.randomUUID()}"
        LocalVault.writeApiKey(appContext, nextKeyId, config.apiKey)
        val metadata = JSONObject()
            .put("providerId", config.providerId)
            .put("presetId", config.presetId)
            .put("keyId", nextKeyId)
            .put("baseUrl", config.baseUrl.trim().trimEnd('/'))
            .put("model", config.model.trim())
            .put("inputModel", config.inputModel.trim())
            .put("outputModel", config.outputModel.trim())
            .put("voice", config.voice?.trim().orEmpty())
        if (!preferences.edit().putString(metadataKey, metadata.toString()).commit()) {
            LocalVault.deleteApiKey(appContext, nextKeyId)
            error("语音服务配置保存失败")
        }
        previousKeyId?.takeIf { it != nextKeyId }?.let { LocalVault.deleteApiKey(appContext, it) }
    }

    private fun readFromKey(metadataKey: String): SpeechProviderConfig? {
        val raw = preferences.getString(metadataKey, null) ?: return null
        val metadata = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val providerId = metadata.optString("providerId")
        if (!providerId.matches(Regex("[a-zA-Z0-9._-]{1,80}"))) return null
        val keyId = metadata.optString("keyId").takeIf {
            it.matches(Regex("[A-Za-z0-9_.-]{1,120}"))
        } ?: "speech-provider-$providerId"
        val apiKey = runCatching { LocalVault.readApiKey(appContext, keyId) }.getOrDefault("")
        if (apiKey.isBlank()) return null
        return runCatching {
            SpeechProviderConfig(
                providerId = providerId,
                baseUrl = metadata.optString("baseUrl"),
                apiKey = apiKey,
                model = metadata.optString("model"),
                voice = metadata.optString("voice").ifBlank { null },
                inputModel = metadata.optString("inputModel").ifBlank { "whisper-1" },
                outputModel = metadata.optString("outputModel").ifBlank { "gpt-4o-mini-tts" },
                presetId = metadata.optString("presetId")
            ).also { it.validateForRemoteProvider() }
        }.getOrNull()
    }

    private fun deleteKey(metadataKey: String) {
        readKeyIdFromKey(metadataKey)?.let { LocalVault.deleteApiKey(appContext, it) }
        check(preferences.edit().remove(metadataKey).commit()) { "语音服务配置删除失败" }
    }

    private fun readKeyId(): String? = readKeyIdFromKey(METADATA_KEY)

    private fun readKeyIdFromKey(metadataKey: String): String? {
        val raw = preferences.getString(metadataKey, null) ?: return null
        return runCatching {
            val metadata = JSONObject(raw)
            metadata.optString("keyId").takeIf {
                it.matches(Regex("[A-Za-z0-9_.-]{1,120}"))
            } ?: metadata.optString("providerId")
                .takeIf { it.matches(Regex("[a-zA-Z0-9._-]{1,80}")) }
                ?.let { "speech-provider-$it" }
        }.getOrNull()
    }

    private companion object {
        const val METADATA_KEY = "provider_metadata"
        const val METADATA_KEY_ASR = "provider_metadata_asr"
        const val METADATA_KEY_TTS = "provider_metadata_tts"
    }
}
