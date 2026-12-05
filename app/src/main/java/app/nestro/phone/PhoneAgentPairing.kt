package app.nestro.phone

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * 第 6 轮：授权主路线是米卡无线配对引导流，无障碍整套已删除。
 * 首页横幅与派活前置检查只看两项事实：无线调试助手是否已配对连接、
 * 虚拟屏会话是否可用。检查项里彻底没有无障碍。
 */

/** 首页 Phone Agent 横幅的显示状态。 */
enum class PhoneAgentBannerState {
    /** 不显示横幅：不在首页或聊天页，或配对与环境都就绪。 */
    HIDDEN,

    /** 无线调试助手未配对连接。点横幅去手机控制页走三步配对。 */
    MISSING_PAIRING,

    /** 助手已连，但隔离虚拟屏环境未建立。点横幅去手机控制页。 */
    MISSING_ENVIRONMENT,
}

/** 首页横幅判定（纯函数）：在首页或聊天页时，配对与环境缺任一项就显示；配对优先。 */
fun resolvePhoneAgentBanner(
    page: String,
    helperConnected: Boolean,
    environmentActive: Boolean,
): PhoneAgentBannerState {
    if (page != "home" && page != "chat") return PhoneAgentBannerState.HIDDEN
    if (!helperConnected) return PhoneAgentBannerState.MISSING_PAIRING
    if (!environmentActive) return PhoneAgentBannerState.MISSING_ENVIRONMENT
    return PhoneAgentBannerState.HIDDEN
}

/** 派活前置检查的结论：缺任一项就不入队、不静默失败。 */
enum class PhoneAgentDispatchGate {
    /** 配对、环境、授权全齐，可以入队。 */
    READY,

    /** 无线调试助手未配对连接：一切的前提，先报这一项。 */
    MISSING_PAIRING,

    /** 助手已连，但隔离虚拟屏环境未建立。 */
    MISSING_ENVIRONMENT,

    /** 环境已连，但这次任务没有有效的操作授权。 */
    MISSING_GRANT;

    /** 缺口的人话指引：告诉用户缺什么、去哪开、回来怎么办；READY 时为空。 */
    fun guidance(): String = when (this) {
        READY -> ""
        MISSING_PAIRING ->
            "无线调试助手还没配对，任务跑不起来：去手机控制页按三步配对——打开开发者选项、开无线调试、填配对码，回来再派活。"
        MISSING_ENVIRONMENT ->
            "隔离虚拟屏还没连上，任务跑不起来：去手机控制页建立虚拟屏环境，回来再派活。"
        MISSING_GRANT ->
            "这次任务还没给操作授权，授权后才能入队执行。"
    }
}

/** 派活前置检查（纯函数）：按依赖顺序报第一道缺口——配对优先于环境，环境优先于授权。 */
fun resolvePhoneAgentDispatchGate(
    helperConnected: Boolean,
    environmentActive: Boolean,
    hasValidGrant: Boolean,
): PhoneAgentDispatchGate = when {
    !helperConnected -> PhoneAgentDispatchGate.MISSING_PAIRING
    !environmentActive -> PhoneAgentDispatchGate.MISSING_ENVIRONMENT
    !hasValidGrant -> PhoneAgentDispatchGate.MISSING_GRANT
    else -> PhoneAgentDispatchGate.READY
}

/** 配对引导的三步：开发者选项 → 无线调试配对页 → 应用内填端口 + 配对码。 */
enum class PairingStep {
    DEV_OPTIONS,
    WIRELESS_DEBUG,
    ENTER_CODE,
}

/** 三步配对的完成状态：每一步都由可观测的事实推导，不靠用户口头确认。 */
data class PairingProgress(
    val devOptionsDone: Boolean,
    val wirelessDebugDone: Boolean,
    val pairedDone: Boolean,
) {
    /** 当前该做的一步；全做完时仍停在最后一步（显示已完成）。 */
    val currentStep: PairingStep get() = when {
        !devOptionsDone -> PairingStep.DEV_OPTIONS
        !wirelessDebugDone -> PairingStep.WIRELESS_DEBUG
        else -> PairingStep.ENTER_CODE
    }
    val allDone: Boolean get() = pairedDone
}

/**
 * 由事实推导配对进度：
 * - 发现配对端口（NSD 播出 _adb-tls-pairing 服务）说明开发者选项已开且配对页正开着，
 *   第 1、2 步同时算完成；
 * - 助手已连接说明三步全走完。
 */
fun resolvePairingProgress(
    helperConnected: Boolean,
    pairingPortsFound: Boolean,
    devOptionsOpened: Boolean,
): PairingProgress = PairingProgress(
    devOptionsDone = devOptionsOpened || pairingPortsFound || helperConnected,
    wirelessDebugDone = pairingPortsFound || helperConnected,
    pairedDone = helperConnected,
)

/** 第 1 步按钮：直达系统开发者选项。 */
fun openDeveloperOptions(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
