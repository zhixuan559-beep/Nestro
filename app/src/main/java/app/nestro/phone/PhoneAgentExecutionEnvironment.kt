package app.nestro.phone

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Host-independent execution surface for Phone Agent actions.
 *
 * The isolated VirtualDisplay adapter is the only execution environment.
 * Screen reading and input go through the Mika wireless-debugging channel
 * (shell `uiautomator dump` + helper input injection); nothing here depends
 * on an AccessibilityService, and the real screen is never taken over.
 */
interface PhoneAgentExecutionEnvironment {
    fun hasValidGrant(): Boolean
    fun isTaskStopped(taskId: String): Boolean
    fun requestTaskStop(taskId: String)
    fun captureVisibleText(): String
    fun clickVisibleText(exactText: String): Boolean
    /** 按千分比坐标（0..1000）点按：用于无文字的图标控件，或多个同名目标中点指定的一个。 */
    fun clickAt(xPermille: Int, yPermille: Int): Boolean
    fun setTextOnVisibleField(label: String, value: String): Boolean
    fun scroll(direction: String): Boolean
    fun openUrl(rawUrl: String): Boolean
    fun launchPackage(packageName: String): Boolean

    /**
     * 第17轮③：带人话原因的启动结果。失败时 humanDetail 是给用户看的
     * 下一步（如「微信正在你手机主屏上开着，先切走或关掉它，再点继续」），
     * 执行器原样透传，不再只报「目标未匹配或动作未成功」。
     */
    fun launchPackageResult(packageName: String): LaunchResult =
        if (launchPackage(packageName)) LaunchResult(success = true)
        else LaunchResult(success = false, humanDetail = "这个应用没打开成功，点继续重试")

    data class LaunchResult(val success: Boolean, val humanDetail: String = "")
    fun pressBack(): Boolean
    fun verifyVisibleText(expected: String): Boolean
    fun activePackageName(): String?
    fun screenTextChanged(before: String): Boolean
    /** Download a public media URL and import it into the task's isolated project. */
    fun downloadAsset(taskId: String, projectId: String, url: String, displayName: String, sourceUrl: String, licenseLabel: String): String? = null

    /** Whether the last safe text fill can be undone (page unchanged since the fill). */
    fun canUndoLastTextEdit(): Boolean = false

    /** Restore the previous value of the last safe text fill; false when the page changed. */
    fun undoLastTextEdit(): Boolean = false

    /** Latest virtual-display frame as PNG bytes; null when no frame has arrived. */
    fun latestFrameBytes(): ByteArray? = null

    /** Explicitly move the current app task to the real display for user takeover. */
    fun handoffToUser(taskId: String, reason: String): Boolean = true

    /** Return a handed-off task to the selected execution display after user confirmation. */
    fun resumeAfterUserHandoff(taskId: String): Boolean = true

    /**
     * 第16轮操作整链：执行前/执行中确保通道可用。助手掉线时自动重连
     * （已配对免输码、多策略退避）、虚拟屏无首帧时重建会话一次。
     * 返回 null 表示已就绪可继续当前步；非 null 是给用户看的人话原因（任务暂停等重试）。
     */
    suspend fun ensureChannelReady(): String? = null
}

/**
 * Exactly one execution environment is active at a time. No automatic fallback
 * is performed: if the selected isolated environment detaches, the task pauses
 * instead of silently taking control of the user's real screen.
 */
object PhoneAgentExecutionEnvironmentProvider {
    private val _activeState = MutableStateFlow<PhoneAgentExecutionEnvironment?>(null)
    val activeState: StateFlow<PhoneAgentExecutionEnvironment?> = _activeState.asStateFlow()

    @Volatile
    var active: PhoneAgentExecutionEnvironment? = null
        private set

    fun attach(environment: PhoneAgentExecutionEnvironment) {
        active = environment
        _activeState.value = environment
    }

    fun detach(environment: PhoneAgentExecutionEnvironment) {
        if (active === environment) {
            active = null
            _activeState.value = null
        }
    }

    /**
     * 第16轮：环境已脱落（无线调试断开）时，执行器派活前先经此自动重连再取环境，
     * 不再直接报「尚未连接」卡死。由虚拟屏控制器在初始化时注册；重连成功返回新环境，
     * 仍失败返回 null（执行器暂停并说人话）。绝不回退到主屏操作。
     */
    @Volatile
    var recoverer: (suspend () -> PhoneAgentExecutionEnvironment?)? = null
}
