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
    /** 不显示横幅：首开未完成、不在首页或聊天页，或环境与无障碍都就绪。 */
    HIDDEN,

    /** 环境未建立（虚拟屏未挂载），无障碍已开。点横幅去手机控制页。 */
    MISSING_ENVIRONMENT,

    /** 无障碍未开（无论环境是否挂载）。点横幅去系统无障碍设置。 */
    MISSING_ACCESSIBILITY,
}

/**
 * 首页横幅判定（纯函数）：首开完成且在首页或聊天页时，
 * 环境与无障碍缺任一项就显示；无障碍优先，它是前置条件。
 */
fun resolvePhoneAgentBanner(
    firstRunDone: Boolean,
    page: String,
    environmentActive: Boolean,
    accessibilityEnabled: Boolean,
): PhoneAgentBannerState {
    if (!firstRunDone || (page != "home" && page != "chat")) return PhoneAgentBannerState.HIDDEN
    if (!accessibilityEnabled) return PhoneAgentBannerState.MISSING_ACCESSIBILITY
    if (!environmentActive) return PhoneAgentBannerState.MISSING_ENVIRONMENT
    return PhoneAgentBannerState.HIDDEN
}
