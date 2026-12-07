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
}
