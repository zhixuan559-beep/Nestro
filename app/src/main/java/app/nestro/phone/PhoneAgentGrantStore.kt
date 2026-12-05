package app.nestro.phone

import android.content.SharedPreferences

/**
 * 第 6 轮：操作授权与任务停止标志的 SharedPreferences 存取。
 * 原先挂在 PhoneAgentService（无障碍服务）上，随服务删除移到这里；
 * 语义不变：单次授权用一次即销，本次任务授权最长 2 小时（界面层写入）。
 */
object PhoneAgentGrantStore {
    fun hasValidGrant(prefs: SharedPreferences, nowMillis: Long = System.currentTimeMillis()): Boolean =
        prefs.getLong("phone_task_grant_until", 0L) > nowMillis ||
            prefs.getBoolean("phone_single_grant", false)

    fun isTaskStopped(prefs: SharedPreferences, taskId: String): Boolean =
        prefs.getBoolean(PhoneAgentWorkScheduler.stopKey(taskId), false)

    fun requestTaskStop(prefs: SharedPreferences, taskId: String) {
        prefs.edit().putBoolean(PhoneAgentWorkScheduler.stopKey(taskId), true).apply()
    }

    fun clearTaskStop(prefs: SharedPreferences, taskId: String) {
        prefs.edit().remove(PhoneAgentWorkScheduler.stopKey(taskId)).apply()
    }

    /** 单次授权只抵一次动作：本次任务授权未过期时不消耗单次授权。 */
    fun consumeSingleGrantIfNeeded(prefs: SharedPreferences, nowMillis: Long = System.currentTimeMillis()) {
        if (prefs.getLong("phone_task_grant_until", 0L) <= nowMillis &&
            prefs.getBoolean("phone_single_grant", false)
        ) {
            prefs.edit().remove("phone_single_grant").apply()
        }
    }
}
