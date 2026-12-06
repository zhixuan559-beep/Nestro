package app.nestro.media

import android.content.Context
import app.nestro.data.LocalVault
import org.json.JSONObject
import java.net.URI
import java.util.UUID

/**
 * 第十轮第 2 项：图片类独立配置槽。
 * 媒体配置（MediaProviderConfigStore）是「多条记录、一个 active」，视频预置保存时会抢 active；
 * 图片若照抄存进同一 store 就会把视频的已配置状态顶掉。故图片单独一份单槽配置
 * （当前选中的图片厂家一份，仿语音 ASR 槽），与视频互不干扰。
 * Key 进 Android Keystore 加密存储（LocalVault），元数据明文存 SharedPreferences。
 */
data class ImageProviderConfig(
    val presetId: String,
    val displayName: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String
) {
    fun validate() {
        require(presetId.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "图片服务商标识无效" }
        require(displayName.isNotBlank() && displayName.length <= 80) { "服务商名称无效" }
        require(apiKey.isNotBlank() && apiKey.length <= 4096 && apiKey.none { it.isISOControl() }) { "API Key 无效" }
        require(model.isNotBlank() && model.length <= 120 && model.none { it.isISOControl() }) { "图片模型名称无效" }
        val uri = URI(baseUrl.trim().trimEnd('/'))
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "图片服务地址必须使用 HTTPS，且不能包含 URL 凭据"
        }
        require(uri.rawQuery == null && uri.rawFragment == null &&
            uri.rawPath.orEmpty().split('/').none { it == "." || it == ".." }) { "图片服务地址包含不允许的路径参数" }
    }

    override fun toString(): String =
        "ImageProviderConfig(presetId=$presetId, displayName=$displayName, baseUrl=$baseUrl, model=$model, apiKey=<redacted>)"
}

class ImageProviderConfigStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("nestro_image_provider_v1", Context.MODE_PRIVATE)

    fun save(config: ImageProviderConfig) {
        config.validate()
        val previousKeyId = readKeyId()
        val nextKeyId = "image-provider-${UUID.randomUUID()}"
        LocalVault.writeApiKey(app, nextKeyId, config.apiKey)
        val metadata = JSONObject()
            .put("presetId", config.presetId)
            .put("displayName", config.displayName)
            .put("baseUrl", config.baseUrl.trim().trimEnd('/'))
            .put("model", config.model.trim())
            .put("keyId", nextKeyId)
        if (!prefs.edit().putString(METADATA_KEY, metadata.toString()).commit()) {
            LocalVault.deleteApiKey(app, nextKeyId)
            error("图片服务配置保存失败")
        }
        previousKeyId?.takeIf { it != nextKeyId }?.let { runCatching { LocalVault.deleteApiKey(app, it) } }
    }

    fun read(): ImageProviderConfig? {
        val raw = prefs.getString(METADATA_KEY, null) ?: return null
        val metadata = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val keyId = metadata.optString("keyId")
        if (!keyId.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) return null
        val key = runCatching { LocalVault.readApiKey(app, keyId) }.getOrDefault("")
        if (key.isBlank()) return null
        return runCatching {
            ImageProviderConfig(
                presetId = metadata.optString("presetId"),
                displayName = metadata.optString("displayName"),
                baseUrl = metadata.optString("baseUrl"),
                apiKey = key,
                model = metadata.optString("model")
            ).also { it.validate() }
        }.getOrNull()
    }

    fun delete() {
        readKeyId()?.let { runCatching { LocalVault.deleteApiKey(app, it) } }
        check(prefs.edit().remove(METADATA_KEY).commit()) { "图片服务配置删除失败" }
    }

    private fun readKeyId(): String? {
        val raw = prefs.getString(METADATA_KEY, null) ?: return null
        return runCatching {
            JSONObject(raw).optString("keyId").takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,120}")) }
        }.getOrNull()
    }

    private companion object {
        const val METADATA_KEY = "provider_metadata"
    }
}
