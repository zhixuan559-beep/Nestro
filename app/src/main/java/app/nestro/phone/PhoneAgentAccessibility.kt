package app.nestro.phone

import android.content.Context
import android.provider.Settings

/**
 * 系统无障碍开关里是否已开启 Nestro 的 Phone Agent 无障碍服务。
 *
 * 与 PhoneAgentPage、首页横幅共用：不要在各处手写包名加服务类名的字符串，
 * 否则服务改名或移包时两处会漂移（P1-7(b) 验收补）。
 */
fun isPhoneAgentAccessibilityEnabled(context: Context): Boolean {
    val enabledServices = Settings.Secure.getString(
        context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ).orEmpty()
    return enabledServices.contains(
        context.packageName + "/app.nestro.phone.PhoneAgentService",
        ignoreCase = true
    )
}

/** 首页 Phone Agent 横幅的显示状态。 */
enum class PhoneAgentBannerState {
    /** 不显示横幅：不在首页或聊天页，或环境与无障碍都就绪。 */
    HIDDEN,

    /** 环境未建立（虚拟屏未挂载），无障碍已开。点横幅去手机控制页。 */
    MISSING_ENVIRONMENT,

    /** 无障碍未开（无论环境是否挂载）。点横幅去系统无障碍设置。 */
    MISSING_ACCESSIBILITY,
}

/**
 * 首页横幅判定（纯函数）：在首页或聊天页时，
 * 环境与无障碍缺任一项就显示；无障碍优先，它是前置条件。
 */
fun resolvePhoneAgentBanner(
    page: String,
    environmentActive: Boolean,
    accessibilityEnabled: Boolean,
): PhoneAgentBannerState {
    if (page != "home" && page != "chat") return PhoneAgentBannerState.HIDDEN
    if (!accessibilityEnabled) return PhoneAgentBannerState.MISSING_ACCESSIBILITY
    if (!environmentActive) return PhoneAgentBannerState.MISSING_ENVIRONMENT
    return PhoneAgentBannerState.HIDDEN
}

/** 派活前置检查的结论（第 4 轮第 2 项①）：缺任一项就不入队、不静默失败。 */
enum class PhoneAgentDispatchGate {
    /** 无障碍、环境、授权全齐，可以入队。 */
    READY,

    /** 无障碍桥接未开：一切的前提，先报这一项。 */
    MISSING_ACCESSIBILITY,

    /** 无障碍已开，但隔离虚拟屏环境未连上。 */
    MISSING_ENVIRONMENT,

    /** 环境已连，但这次任务没有有效的操作授权。 */
    MISSING_GRANT;

    /** 缺口的人话指引：告诉用户缺什么、去哪开、回来怎么办；READY 时为空。 */
    fun guidance(): String = when (this) {
        READY -> ""
        MISSING_ACCESSIBILITY ->
            "无障碍桥接还没开，任务跑不起来：点首页横幅「立即授权」去系统设置里开启，回来再派活。"
        MISSING_ENVIRONMENT ->
            "隔离虚拟屏还没连上，任务跑不起来：去手机控制页建立虚拟屏环境，回来再派活。"
        MISSING_GRANT ->
            "这次任务还没给操作授权，授权后才能入队执行。"
    }
}

/**
 * 派活前置检查（纯函数）：按依赖顺序报第一道缺口——
 * 无障碍是执行桥接的前提，优先于环境；环境优先于授权。
 */
fun resolvePhoneAgentDispatchGate(
    accessibilityEnabled: Boolean,
    environmentActive: Boolean,
    hasValidGrant: Boolean,
): PhoneAgentDispatchGate = when {
    !accessibilityEnabled -> PhoneAgentDispatchGate.MISSING_ACCESSIBILITY
    !environmentActive -> PhoneAgentDispatchGate.MISSING_ENVIRONMENT
    !hasValidGrant -> PhoneAgentDispatchGate.MISSING_GRANT
    else -> PhoneAgentDispatchGate.READY
}
