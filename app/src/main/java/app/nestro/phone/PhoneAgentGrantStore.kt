package app.nestro.phone

import android.content.SharedPreferences

/**
 * 第 6 轮：操作授权与任务停止标志的 SharedPreferences 存取。
 * 原先挂在 PhoneAgentService（无障碍服务）上，随服务删除移到这里；
 * 语义不变：单次授权用一次即销，本次任务授权最长 2 小时（界面层写入）。
 */
object PhoneAgentGrantStore {
    /** 本次任务授权时长：配对成功时由系统自动发一次，与此前手动按钮一致。 */
    const val SESSION_GRANT_DURATION_MILLIS = 2 * 60 * 60 * 1000L

    fun hasValidGrant(prefs: SharedPreferences, nowMillis: Long = System.currentTimeMillis()): Boolean =
        prefs.getLong("phone_task_grant_until", 0L) > nowMillis ||
            prefs.getBoolean("phone_single_grant", false)

    /**
     * 第 7 轮：配对本身就是用户的明确授权——开开发者选项、开无线调试、输六位码，
     * 每一步都是用户亲手做的。配对成功后系统自动发一次本次任务授权（2 小时），
     * 不再让用户在页面上另点授权开关；支付、验证码、最终提交始终由用户接手，不受影响。
     */
    fun grantSession(prefs: SharedPreferences, nowMillis: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("phone_task_grant_until", nowMillis + SESSION_GRANT_DURATION_MILLIS).apply()
    }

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
