package app.nestro.ui

import android.Manifest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import app.nestro.speech.AndroidSpeechRecognitionController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 第四轮语音回归：按「权限未授予」的初始状态验整条链。
 *
 * 覆盖：
 * - 已授权时长按 → 识别出字（假控制器锁定接线，不依赖真机麦克风）；
 * - 轻触（<300ms）→ 不识别、聚焦输入框（占位文案「轻触输入」）；
 * - CI 模拟器无系统识别服务 → 点按必须出现可见提示，绝不静默；
 * - 未授权点按钮 → 弹出系统权限申请 → 点允许后自动开始识别（无需第二按），
 *   随后因模拟器无识别服务而出现可见提示。
 */
class VoiceInputPermissionFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val grantPermissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    /** 只记调用、不跑真引擎的假控制器；resultText 非空时在 start 里立即交付结果。 */
    private class FakeSpeechController(
        private val resultText: String? = null
    ) : AndroidSpeechRecognitionController(
        InstrumentationRegistry.getInstrumentation().targetContext
    ) {
        val startCount = AtomicInteger(0)
        val cancelCount = AtomicInteger(0)

        override fun start(languageTag: String, listener: Listener) {
            startCount.incrementAndGet()
            listener.onListening()
            resultText?.let {
                listener.onPartialResult(it)
                listener.onResult(it)
            }
            listener.onIdle()
        }

        override fun stopListening() = Unit

        override fun cancel() {
            cancelCount.incrementAndGet()
        }
    }

    @Test
    fun grantedPermission_longPress_deliversRecognizedText() {
        val received = AtomicReference<String?>(null)
        val focusCalled = AtomicBoolean(false)
        val fake = FakeSpeechController(resultText = "你好")
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onResult = { received.set(it) },
                onTapToFocusInput = { focusCalled.set(true) },
                controllerFactory = { fake }
            )
        }

        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
            advanceEventTime(600)
            up()
        }
        composeRule.waitForIdle()

        assertEquals("你好", received.get())
        assertEquals(1, fake.startCount.get())
        assertTrue(!focusCalled.get())
    }

    @Test
    fun tapMic_cancelsRecognitionAndFocusesInput() {
        val received = AtomicReference<String?>(null)
        val focusCalled = AtomicBoolean(false)
        val fake = FakeSpeechController(resultText = null)
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onResult = { received.set(it) },
                onTapToFocusInput = { focusCalled.set(true) },
                controllerFactory = { fake }
            )
        }

        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
            advanceEventTime(80)
            up()
        }
        composeRule.waitForIdle()

        assertNull(received.get())
        assertTrue(focusCalled.get())
        assertEquals(1, fake.cancelCount.get())
    }

    @Test
    fun noRecognitionService_pressMic_reportsVisibleStatus() {
        // CI 模拟器是 API 30 default 镜像（无 Google 应用、无识别服务），
        // 用真控制器：点按必须出现可见提示，绝不允许回到「什么都没发生」。
        val lastStatus = AtomicReference<String?>(null)
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onResult = {},
                onStatus = { lastStatus.set(it) }
            )
        }

        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
            advanceEventTime(600)
            up()
        }
        composeRule.waitForIdle()

        assertTrue(
            lastStatus.get()?.contains("没有可用的语音识别服务") == true
        )
    }

    @Test
    fun deniedPermission_pressMic_showsSystemDialogAndAutoStartsAfterAllow() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.executeShellCommand("pm revoke app.nestro android.permission.RECORD_AUDIO")
        val lastStatus = AtomicReference<String?>(null)
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onResult = {},
                onStatus = { lastStatus.set(it) }
            )
        }

        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
            advanceEventTime(100)
            up()
        }

        clickAllowOnPermissionDialog(device)
        composeRule.waitForIdle()

        // 授权后自动开始识别，无需第二按；CI 模拟器无识别服务，应出现可见提示。
        assertTrue(
            lastStatus.get()?.contains("没有可用的语音识别服务") == true
        )
    }

    private fun clickAllowOnPermissionDialog(device: UiDevice) {
        val candidates = listOf(
            "While using the app",
            "Allow",
            "仅在使用该应用时",
            "仅在使用时",
            "允许"
        )
        for (text in candidates) {
            val node = device.findObject(UiSelector().textContains(text))
            if (node.waitForExists(5_000)) {
                node.click()
                return
            }
        }
        error("系统权限弹窗未出现允许按钮")
    }
}
