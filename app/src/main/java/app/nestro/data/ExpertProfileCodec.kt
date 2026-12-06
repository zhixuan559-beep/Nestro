package app.nestro.data

import org.json.JSONArray
import org.json.JSONObject

data class ExpertProfile(
    val group: String = "默认",
    val avatar: String = "✦",
    val enabled: Boolean = true,
    val skillNames: List<String> = emptyList(),
    val temperature: Double? = null,
    val maxTokens: Int? = null,
    val description: String = "",
    val version: String = "1.0.0",
    val source: String = "Nestro 本地 Agent",
    // 吉祥物形象 key：改版第 b 步新增（"capybara" = 卡皮巴拉，"" = 无吉祥物、只用头像）。
    // 第 f 步的虚拟形象系统复用同一字段；旧数据缺省按 "capybara" 解码。
    val mascot: String = "capybara",
    // 第十轮第 3 项：单 Agent 项全部收进资料页——该 Agent 自己的模型（空 = 跟随全局当前模型）、
    // 吉祥物大小（空 = 默认中，取值见 MascotDisplaySize.key）、该 Agent 自己的造型图路径（空 = 无）。
    // 旧数据缺省兼容：三个字段缺省都解码为空，不丢已有设置。
    val modelProfileId: String = "",
    val mascotSize: String = "",
    val customMascotPath: String = ""
)

object ExpertProfileCodec {
    fun decode(raw: String): Map<String, ExpertProfile> = runCatching {
        val root = JSONObject(raw)
        buildMap {
            val keys = root.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val item = root.optJSONObject(name) ?: continue
                val skills = item.optJSONArray("skills") ?: JSONArray()
                val temperature = if (item.has("temperature") && !item.isNull("temperature")) item.optDouble("temperature") else null
                val maxTokens = if (item.has("maxTokens") && !item.isNull("maxTokens")) item.optInt("maxTokens") else null
                put(name, ExpertProfile(
                    group = item.optString("group", "默认").take(30).ifBlank { "默认" },
                    avatar = item.optString("avatar", "✦").take(8).ifBlank { "✦" },
                    enabled = item.optBoolean("enabled", true),
                    skillNames = (0 until skills.length()).map { skills.optString(it) }.filter { it.isNotBlank() }.distinct().take(20),
                    temperature = temperature?.takeIf { it.isFinite() && it in 0.0..2.0 },
                    maxTokens = maxTokens?.takeIf { it in 1..32768 },
                    description = item.optString("description").take(300),
                    version = item.optString("version", "1.0.0").take(40),
                    source = item.optString("source", "Nestro 本地 Agent").take(200),
                    mascot = item.optString("mascot", "capybara").take(20).takeIf { it.isBlank() || it == "capybara" } ?: "capybara",
                    modelProfileId = item.optString("modelProfileId").take(120),
                    mascotSize = item.optString("mascotSize").take(20)
                        .takeIf { it in setOf("", "small", "medium", "large", "max", "off") } ?: "",
                    customMascotPath = item.optString("customMascotPath").take(1024)
                ))
            }
        }
    }.getOrDefault(emptyMap())

    fun encode(profiles: Map<String, ExpertProfile>): String = JSONObject().apply {
        profiles.forEach { (name, profile) ->
            put(name, JSONObject()
                .put("group", profile.group)
                .put("avatar", profile.avatar)
                .put("enabled", profile.enabled)
                .put("skills", JSONArray(profile.skillNames.distinct().take(20)))
                .put("temperature", profile.temperature)
                .put("maxTokens", profile.maxTokens)
                .put("description", profile.description)
                .put("version", profile.version)
                .put("source", profile.source)
                .put("mascot", profile.mascot)
                .put("modelProfileId", profile.modelProfileId)
                .put("mascotSize", profile.mascotSize)
                .put("customMascotPath", profile.customMascotPath))
        }
    }.toString()

    fun validate(profile: ExpertProfile, availableSkills: Set<String>): String? {
        if (profile.group.isBlank() || profile.group.length > 30) return "Agent 分组必须为 1 到 30 个字符"
        if (!profile.version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+([+-][A-Za-z0-9.-]+)?")) || profile.source.length > 200) return "Agent 版本或来源信息无效"
        if (profile.avatar.isBlank() || profile.avatar.length > 8) return "头像标识无效"
        if (profile.mascot.isNotBlank() && profile.mascot != "capybara") return "吉祥物选择无效"
        if (profile.modelProfileId.length > 120) return "该 Agent 的模型选择无效"
        if (profile.mascotSize !in setOf("", "small", "medium", "large", "max", "off")) return "吉祥物大小选择无效"
        if (profile.customMascotPath.length > 1024) return "造型图路径无效"
        if (profile.skillNames.size > 20 || profile.skillNames.any { it !in availableSkills }) return "挂载技能不存在，请重新选择"
        if (profile.temperature != null && (!profile.temperature.isFinite() || profile.temperature !in 0.0..2.0)) return "Temperature 必须在 0 到 2 之间"
        if (profile.maxTokens != null && profile.maxTokens !in 1..32768) return "最大输出 Token 必须在 1 到 32768 之间"
        if (profile.description.length > 300) return "Agent 描述不能超过 300 个字符"
        return null
    }

    fun skillContext(
        profile: ExpertProfile?,
        skills: Map<String, String>,
        disabledSkills: Set<String>,
        skillMetadata: Map<String, String> = emptyMap()
    ): String {
        val activeProfile = profile?.takeIf { it.enabled } ?: return ""
        val runnableSkills = SkillDependencyResolver.filterSatisfiedSkills(skills, skillMetadata, disabledSkills)
        return activeProfile.skillNames.mapNotNull { name ->
            runnableSkills[name]?.takeIf { it.isNotBlank() }?.let { "Agent 挂载技能「$name」：\n$it" }
        }.joinToString("\n\n")
    }
}
