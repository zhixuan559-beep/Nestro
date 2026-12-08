package app.nestro.phone

object PhoneAgentRecoveryPolicy {

    const val SCREEN_UNREADABLE_PREFIX = "虚拟屏界面暂时无法读取"

    private val cjk = Regex("[\u4e00-\u9fff]")

    fun isScreenUnreadable(snapshot: String): Boolean {
        return snapshot.startsWith(SCREEN_UNREADABLE_PREFIX)
    }

    // 生成人话暂停提示
    fun pauseMessage(stepIndex: Int, totalSteps: Int, actionLabel: String): String {
        val step = stepIndex + 1
        val label = actionLabel.trim().ifEmpty { "当前操作" }
        return "第 $step/$totalSteps 步（$label）时读不到虚拟屏界面，" +
            "已自动重连仍未恢复。请确认无线调试已开启，然后点击继续重试。"
    }

    // 中文原样，英文/空回退
    fun humanDetail(detail: String?, fallback: String): String {
        val raw = detail?.trim()
        if (raw.isNullOrEmpty()) return fallback
        if (!cjk.containsMatchIn(raw)) return fallback
        return raw
    }

    // 有会话且运行中才显示预览
    fun shouldShowPreview(hasSession: Boolean, operating: Boolean): Boolean {
        return hasSession && operating
    }
}
