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

    /** 已完成配对，但无线调试助手当前未连接。点横幅/重试只重连，不重输码。 */
    PAIRED_DISCONNECTED,

    /** 助手已连，但隔离虚拟屏环境未建立。点横幅去手机控制页。 */
    MISSING_ENVIRONMENT,
}

/**
 * 首页横幅判定（纯函数）：在首页或聊天页时，配对与环境缺任一项就显示；配对优先。
 * 第17轮④：操作中（operating=true）一律隐藏——用的时候不播报连接状态，
 * 重连进行中也不弹；状态只在手机控制/设置页看，异常真断由任务暂停文案说话。
 */
fun resolvePhoneAgentBanner(
    page: String,
    helperConnected: Boolean,
    environmentActive: Boolean,
    paired: Boolean = false,
    operating: Boolean = false,
): PhoneAgentBannerState {
    if (operating) return PhoneAgentBannerState.HIDDEN
    if (page != "home" && page != "chat") return PhoneAgentBannerState.HIDDEN
    if (!helperConnected) {
        return if (paired) PhoneAgentBannerState.PAIRED_DISCONNECTED else PhoneAgentBannerState.MISSING_PAIRING
    }
    if (!environmentActive) return PhoneAgentBannerState.MISSING_ENVIRONMENT
    return PhoneAgentBannerState.HIDDEN
}

/** 派活前置检查的结论：缺任一项就不入队、不静默失败。 */
enum class PhoneAgentDispatchGate {
    /** 配对、环境全齐，可以入队。 */
    READY,

    /** 无线调试助手未配对连接：一切的前提，先报这一项。 */
    MISSING_PAIRING,

    /** 助手已连，但隔离虚拟屏环境未建立。 */
    MISSING_ENVIRONMENT;

    /** 缺口的人话指引：告诉用户缺什么、去哪开、回来怎么办；READY 时为空。 */
    fun guidance(): String = when (this) {
        READY -> ""
        MISSING_PAIRING ->
            "无线调试助手还没配对，任务跑不起来：去手机控制页点一下授权，跟着引导输一次配对码，回来再派活。"
        MISSING_ENVIRONMENT ->
            "虚拟屏还没建好，任务跑不起来：回手机控制页看一眼，它会自动建好，回来再派活。"
    }
}

/**
 * 派活前置检查（纯函数）：按依赖顺序报第一道缺口——配对优先于环境。
 * 第 7 轮：授权不再是前置条件——配对成功时系统已自动发本次任务授权
 * （见 PhoneAgentGrantStore.grantSession），用户不用另点授权开关。
 */
fun resolvePhoneAgentDispatchGate(
    helperConnected: Boolean,
    environmentActive: Boolean,
): PhoneAgentDispatchGate = when {
    !helperConnected -> PhoneAgentDispatchGate.MISSING_PAIRING
    !environmentActive -> PhoneAgentDispatchGate.MISSING_ENVIRONMENT
    else -> PhoneAgentDispatchGate.READY
}

/** 配对引导的三步：开发者选项 → 无线调试配对页 → 通知里输配对码（分屏手动输入为兜底）。 */
enum class PairingStep {
    DEV_OPTIONS,
    WIRELESS_DEBUG,
    ENTER_CODE,
}

/**
 * 第 8 轮：配对引导先查的真实设备状态——每一条都是当时测到的事实，不是推测。
 * - developerOptionsEnabled：Settings.Global development_settings_enabled（系统公开信号）。
 * - wirelessDebuggingEnabled：Settings.Global adb_wifi_enabled（系统公开信号；个别 ROM 可能不准，
 *   只作快查信号，不作唯一依据）。
 * - pairingPorts：NSD 发现的 _adb-tls-pairing 端口；非空说明配对页正开着。
 * - connectPorts：NSD 发现的 _adb-tls-connect 端口；非空说明无线调试开着。
 * - adbReachable：对已发现的连接端口实际建连成功，说明 ADB 已连通。
 */
data class PairingDeviceState(
    val developerOptionsEnabled: Boolean = false,
    val wirelessDebuggingEnabled: Boolean = false,
    val pairingPorts: List<Int> = emptyList(),
    val connectPorts: List<Int> = emptyList(),
    val adbReachable: Boolean = false,
    val helperConnected: Boolean = false,
    val environmentActive: Boolean = false,
) {
    val pairingPageOpen: Boolean get() = pairingPorts.isNotEmpty()
    val connectServiceVisible: Boolean get() = connectPorts.isNotEmpty()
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
 * 由真实状态推导配对进度（第 8 轮重写：不再用「用户点过开发者选项按钮」这种
 * 记忆当作已开的证据）：
 * - 开发者选项已开：系统开关读到开，或无线调试/配对页/连接服务任一可见（这些都以开发者选项已开为前提），或助手已连；
 * - 无线调试已开：系统开关读到开，或配对页/连接服务可见（配对页只在无线调试开着时才公布；连接服务同理），或助手已连；
 * - 助手已连接说明三步全走完。
 * 核心原则：识别到已满足就必须自动往下走——无线调试已开直接落到输配对码那步，
 * 不许再把人跳去开发者选项页。
 */
fun resolvePairingProgress(state: PairingDeviceState): PairingProgress = PairingProgress(
    devOptionsDone = state.developerOptionsEnabled || state.wirelessDebuggingEnabled ||
        state.pairingPageOpen || state.connectServiceVisible || state.helperConnected,
    wirelessDebugDone = state.wirelessDebuggingEnabled || state.pairingPageOpen ||
        state.connectServiceVisible || state.helperConnected,
    pairedDone = state.helperConnected,
)

/** 第 1 步按钮：直达系统开发者选项。 */
fun openDeveloperOptions(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
