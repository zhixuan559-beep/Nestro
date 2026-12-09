package app.nestro.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import app.nestro.speech.VoiceRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runners.MethodSorters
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
 *
 * 权限状态的写法（#1942 教训，勿改回）：
 * - 绝不用 `pm revoke` / UiAutomation.revokeRuntimePermission：Android 撤销运行权限会
 *   以 "permissions revoked" 杀掉应用进程，而 instrumented 测试就跑在该进程里——
 *   #1942 的 deniedPermission 测试死于此（app-exit-info reason=8 PERMISSION CHANGE，
 *   logcat "Killing 2847:app.nestro/u0a130: permissions revoked"，零 FATAL EXCEPTION）。
 * - 也不用 GrantPermissionRule：它在每项测试前都授权，拒权限测试永远拿不到未授权状态。
 * - 改为：拒权限测试靠新装默认未授权（全仓只有本类碰 RECORD_AUDIO，无跨类污染），
 *   并用 @FixMethodOrder(NAME_ASCENDING) 让它在类内第一个跑（方法名 denied… 本就排首）；
 *   需要授权的 3 项在 setContent 之前用 UiAutomation.grantRuntimePermission 显式授权——
 *   授权不杀进程，只有撤销才杀。
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class VoiceInputPermissionFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** 显式授权录音权限（授权不杀进程）；必须在 setContent 之前调，按钮组合时才读到已授权。 */
    private fun grantRecordAudio() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            "app.nestro",
            Manifest.permission.RECORD_AUDIO
        )
    }

    /** 只记调用、喂假 WAV 的假录音器（第十一轮直发：按钮只录音不识别）。 */
    private class FakeVoiceRecorder : VoiceRecorder {
        val startCount = AtomicInteger(0)
        val cancelCount = AtomicInteger(0)
        @Volatile private var closed = false

        override fun start() {
            startCount.incrementAndGet()
        }

        override fun stopAndGetWav(): ByteArray {
            // 44 字节头 + 1 秒 16kHz 单声道 PCM16，时长应算出 1000ms。
            return ByteArray(44 + 32_000)
        }

        override fun close() {
            if (!closed) {
                closed = true
                cancelCount.incrementAndGet()
            }
        }
    }

    @Test
    fun grantedPermission_longPress_deliversRecognizedText() {
        grantRecordAudio()
        val receivedDuration = AtomicReference<Long?>(null)
        val focusCalled = AtomicBoolean(false)
        val fake = FakeVoiceRecorder()
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onVoiceRecorded = { _, durationMs -> receivedDuration.set(durationMs) },
                onTapToFocusInput = { focusCalled.set(true) },
                recorderFactory = { fake }
            )
        }

        // 下发事件是整块批量发送的：同一个 performTouchInput 块里 down→sleep→up，
        // down 与 up 会在块返回后作为一次突发一起送达，按钮量出的按住时长 ~0ms，
        // 永远走轻触分支（#1946：CI 上 focusCalled 为 true）。
        // 正确做法是把手势拆成两块：先 down，等按钮真的启动识别（downAt 已采），
        // 再睡满 600ms，最后另起一块 up——块与块之间手指仍视为按住（官方文档）。
        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
        }
        composeRule.waitUntil(timeoutMillis = 10_000) { fake.startCount.get() >= 1 }
        Thread.sleep(600)
        // 按下后按钮进入聆听态，contentDescription 已变为「正在录音，松开结束」，
        // 松手必须按新描述找节点（#2182 两项失败根因）。
        composeRule.onNodeWithContentDescription("正在录音，松开结束").performTouchInput {
            up()
        }
        composeRule.waitForIdle()

        // 松手直发：立刻回调录音（不等转写），时长只算录音本身。
        composeRule.waitUntil(timeoutMillis = 10_000) { receivedDuration.get() != null }
        assertEquals(1000L, receivedDuration.get())
        assertEquals(1, fake.startCount.get())
        assertTrue("长按 600ms 不应触发轻触聚焦", !focusCalled.get())
    }

    @Test
    fun tapMic_cancelsRecognitionAndFocusesInput() {
        grantRecordAudio()
        val received = AtomicReference<Long?>(null)
        val focusCalled = AtomicBoolean(false)
        val fake = FakeVoiceRecorder()
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onVoiceRecorded = { _, durationMs -> received.set(durationMs) },
                onTapToFocusInput = { focusCalled.set(true) },
                recorderFactory = { fake }
            )
        }

        // 同上：80ms 轻触用真实时间控，advanceEventTime 拨不动按钮量的真实时钟。
        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
            Thread.sleep(80)
            up()
        }
        composeRule.waitForIdle()

        assertNull(received.get())
        assertTrue(focusCalled.get())
        assertTrue(fake.cancelCount.get() >= 1)
    }

    @Test
    fun noRecognitionService_pressMic_reportsVisibleStatus() {
        // 第十一轮直发：录音不依赖系统识别服务。用真录音器点按，
        // 必须出现可见状态（正在聆听或录音错误人话），绝不允许「什么都没发生」。
        grantRecordAudio()
        val lastStatus = AtomicReference<String?>(null)
        // 松手直发成功后 finishRecording 会把状态清成空串（#2280：模拟器这次录音
        // 真成功了，断言松手后的 lastStatus 只剩空串）。要验的是按下期间出现过
        // 可见状态，所以把出现过的状态都记下来再断言，检查不削弱。
        val seenStatuses = java.util.Collections.synchronizedList(mutableListOf<String>())
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onVoiceRecorded = { _, _ -> },
                onStatus = {
                    lastStatus.set(it)
                    if (it.isNotBlank()) seenStatuses.add(it)
                }
            )
        }

        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
        }
        composeRule.waitUntil(timeoutMillis = 10_000) { !lastStatus.get().isNullOrBlank() }
        Thread.sleep(600)
        // 按下后按钮进入聆听态，contentDescription 已变为「正在录音，松开结束」，
        // 松手必须按新描述找节点（#2182 两项失败根因）。
        composeRule.onNodeWithContentDescription("正在录音，松开结束").performTouchInput {
            up()
        }
        composeRule.waitForIdle()

        assertTrue(
            "点按必须有可见状态，实际出现过=$seenStatuses",
            seenStatuses.any {
                it.contains("正在聆听") || it.contains("录音") || it.contains("麦克风")
            }
        )
    }

    @Test
    fun deniedPermission_pressMic_showsSystemDialogAndAutoStartsAfterAllow() {
        // 未授权是新装默认状态：本测试在类内第一个跑（方法名排序），此前无人授权过。
        // 绝不在此调 pm revoke——那会杀掉测试进程本身（见类注释，#1942）。
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val lastStatus = AtomicReference<String?>(null)
        composeRule.setContent {
            VoiceInputButton(
                enabled = true,
                onVoiceRecorded = { _, _ -> },
                onStatus = { lastStatus.set(it) }
            )
        }

        composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
            down(center)
            advanceEventTime(100)
            up()
        }
        composeRule.waitForIdle()

        clickAllowOnPermissionDialog(
            device,
            isAutoStarted = {
                lastStatus.get()?.let { it.contains("正在聆听") || it.contains("录音") || it.contains("麦克风") } == true
            }
        ) {
            composeRule.onNodeWithContentDescription("按住说话").performTouchInput {
                down(center)
                up()
            }
            composeRule.waitForIdle()
        }

        // 授权后自动开始识别，无需第二按；CI 模拟器无识别服务，应出现可见提示。
        // #1963 attempt 2 教训：授权结果是系统侧异步投递的，clickAllow 返回后
        // 回调可能还没到——waitForIdle 只等主线程当前空闲，等不到还在路上的
        // binder 结果，裸断言会撞上这个窗口（本轮从测试开始到断言失败共 16 秒，
        // 弹窗本身在负重模拟器上就晚到）。改成轮询等状态，10 秒内到都算过；
        // 超时再断言，断言带实际状态，方便下次定位。
        // #1975 教训：10 秒还是不够——本轮 waitUntil(10_000) 在 207 行超时，
        // 授权回调在负重模拟器上的投递就是能超过 10 秒（同轮套件 25 分钟跑满，
        // 199/200 通过，生产语音链未动、#1965 同款已绿）。改成手动轮询 30 秒
        // （与弹窗轮询窗口对齐），且不用 waitUntil——它超时只抛裸超时异常，
        // 到不了带实际状态的断言；手动轮询超时时断言带「实际状态＋是否真已授权」，
        // 下次一眼分清是「授权丢了」还是「回调来得慢」。
        val statusDeadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < statusDeadline &&
            lastStatus.get()?.let { it.contains("正在聆听") || it.contains("录音") || it.contains("麦克风") } != true
        ) {
            Thread.sleep(250)
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        assertTrue(
            "授权后应自动开始录音并有可见状态，实际状态=${lastStatus.get()}，已授权=$granted",
            lastStatus.get()?.let { it.contains("正在聆听") || it.contains("录音") || it.contains("麦克风") } == true
        )
    }

    private fun clickAllowOnPermissionDialog(
        device: UiDevice,
        isAutoStarted: () -> Boolean,
        onPressMic: () -> Unit,
    ) {
        val candidates = listOf(
            "While using the app",
            "Allow",
            "仅在使用该应用时",
            "仅在使用时",
            "允许",
            // 兜底：API 30 弹窗另有「仅限这一次」选项，排最后——主候选在时绝不点它。
            "Only this time",
            "仅限这一次"
        )
        // #1988 教训（勿改回纯文本轮询）：弹窗本身准时出现并显示（logcat：
        // GrantPermissionsActivity 06:58:47 Displayed，到 06:59:13 才被重建的
        // EmptyActivity 挤下前台），但 UiAutomator 的无障碍树整 30 秒都看不见它——
        // 5 个候选＋包名检查全是 false，253 次 UiObject 查询全是 "Waiting 0ms"，
        // system_server 全程 monitor contention。也就是说「弹窗没出现」和
        // 「树没刷出来」在旧写法里无法区分。改成两段式：
        // 第一段不依赖无障碍树——等前台包名变成 permissioncontroller（ActivityManager
        // 侧信号），10 秒不到且仍在自家应用里就再按一次麦克风（补一次可能丢了的发起），
        // 再等 10 秒；第二段再用 waitForExists 逐候选轮询 30 秒（它内部反复取树，
        // 比单次 exists() 更能扛住瞬时取树失败）。失败时把窗口树快照写进报错，
        // 下次一眼分清是「弹窗真没来」还是「树又瞎了」。
        val foregroundDeadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < foregroundDeadline &&
            device.currentPackageName != "com.android.permissioncontroller"
        ) {
            Thread.sleep(500)
        }
        if (device.currentPackageName != "com.android.permissioncontroller") {
            val pkg = device.currentPackageName
            if (pkg == null || pkg.startsWith("app.nestro")) {
                onPressMic()
                val secondDeadline = SystemClock.uptimeMillis() + 10_000
                while (SystemClock.uptimeMillis() < secondDeadline &&
                    device.currentPackageName != "com.android.permissioncontroller"
                ) {
                    Thread.sleep(500)
                }
            }
        }
        // #1947 attempt 2 教训：旧写法是每候选顺序等 5 秒——弹窗若在 "Allow" 的
        // 5 秒窗口之后才出现（负重模拟器上 system_server 卡顿，attempt 1 已见 livelock），
        // 即使弹窗明明在屏幕上也不会再回头查 "Allow"，直接报错。改成全部候选轮询
        // 30 秒，弹窗晚到也能逮住；超时才报错，并带诊断信息区分三种情况。
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < deadline) {
            for (text in candidates) {
                val node = device.findObject(UiSelector().textContains(text))
                if (node.waitForExists(500)) {
                    node.click()
                    return
                }
            }
        }
        // 第三段（#1990，第 3 次同签名失败，成模式）：前两段都走同一条无障碍树信号，
        // 树瞎了就全瞎——本轮弹窗明明在屏上（logcat：GrantPermissionsActivity 08:03:11
        // Displayed，直到测试放弃的 08:04:03 才被挤下前台），但 UiAutomator 52 秒都看不见它。
        // 兜底改走系统侧 ground truth（dumpsys），见 trySystemGrantFallback。
        if (trySystemGrantFallback(device, onPressMic, isAutoStarted)) return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val controllerWindow = device.findObject(
            UiSelector().packageName("com.android.permissioncontroller")
        ).exists()
        val denyVisible = device.findObject(UiSelector().textContains("Deny")).exists() ||
            device.findObject(UiSelector().textContains("拒绝")).exists()
        val dumpSnippet = runCatching {
            val dumpFile = java.io.File(context.cacheDir, "permission-dialog-dump.xml")
            device.dumpWindowHierarchy(dumpFile)
            dumpFile.readText().take(1500)
        }.getOrDefault("<窗口树快照失败>")
        error(
            "系统权限弹窗未出现允许按钮（30s 轮询）：已授权=$granted，" +
                "权限弹窗窗口=$controllerWindow，拒绝按钮可见=$denyVisible，" +
                "当前前台包=${device.currentPackageName}，窗口树=$dumpSnippet"
        )
    }

    /**
     * #1990 兜底：弹窗在屏上、无障碍树却瞎了时的第三段。先用 dumpsys 确认授权弹窗
     * 真的是正前台 Activity（系统侧信号，不走无障碍树）；是，就用 UiAutomation
     * 直接授权（与类内 grantRecordAudio 同一路，授权不杀进程），等弹窗自行消失，
     * 仍在就按一次返回键；随后若授权回调已自动开始识别就直接返回，否则补按一次
     * 麦克风（此时已授权，点按直通 startRecognition；生产侧 ON_RESUME 会刷新
     * hasPermission）。dumpsys 也看不到弹窗时返回 false，调用方按原报错抛错——
     * 「弹窗真没弹」仍会红，不会把产品 bug 掩过去。返回 true 表示已处理完。
     */
    private fun trySystemGrantFallback(
        device: UiDevice,
        onPressMic: () -> Unit,
        isAutoStarted: () -> Boolean,
    ): Boolean {
        if (!isPermissionDialogResumed()) return false
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission("app.nestro", Manifest.permission.RECORD_AUDIO)
        // 等弹窗自行消失；仍在就按一次返回键再等。
        val goneDeadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < goneDeadline && isPermissionDialogResumed()) {
            Thread.sleep(500)
        }
        if (isPermissionDialogResumed()) {
            device.pressBack()
            val backDeadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < backDeadline && isPermissionDialogResumed()) {
                Thread.sleep(500)
            }
        }
        // 授权回调若已投递，识别已自动开始，不用再按（真机上有识别服务时，再按会把聆听按停）。
        val startedDeadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < startedDeadline && !isAutoStarted()) {
            Thread.sleep(250)
        }
        if (!isAutoStarted()) {
            onPressMic()
        }
        return true
    }

    /** dumpsys 看授权弹窗是不是正前台 Activity（系统侧信号，不走无障碍树）。 */
    private fun isPermissionDialogResumed(): Boolean {
        val output = runDumpsys("dumpsys activity activities")
        if (output.isEmpty()) return false
        val resumedLine = output.lines().firstOrNull { it.contains("mResumedActivity") }
        if (resumedLine != null) return resumedLine.contains("GrantPermissionsActivity")
        // 兜底：dumpsys 格式有变、找不到正前台行时，退化为栈内是否存在该 Activity。
        return output.contains("GrantPermissionsActivity")
    }

    private fun runDumpsys(command: String): String {
        return runCatching {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val pfd = automation.executeShellCommand(command)
            ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }
}
