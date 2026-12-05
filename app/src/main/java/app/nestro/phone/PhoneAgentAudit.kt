package app.nestro.phone

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 第 6 轮：Phone Agent 操作审计（最近 100 条，存本机）。
 * 原先是 PhoneAgentService 的私有方法，随服务删除移到这里；格式不变。
 */
object PhoneAgentAudit {
    fun record(prefs: SharedPreferences, action: String, detail: String) {
        val old = runCatching { JSONArray(prefs.getString("phone_audit", "[]")) }.getOrDefault(JSONArray())
        old.put(JSONObject().put("at", System.currentTimeMillis()).put("action", action).put("detail", detail.take(180)))
        val trimmed = JSONArray()
        for (i in (old.length() - 100).coerceAtLeast(0) until old.length()) trimmed.put(old.getJSONObject(i))
        prefs.edit().putString("phone_audit", trimmed.toString()).apply()
    }
}
