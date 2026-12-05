package app.nestro.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import app.nestro.speech.AndroidSpeechRecognitionController
import app.nestro.speech.OpenAiCompatibleSpeechInputProvider
import app.nestro.speech.SpeechPresetKind
import app.nestro.speech.SpeechProviderConfigStore
import app.nestro.speech.SpeechRecordingController
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class VoicePhase { IDLE, LISTENING, PROCESSING }

/** 轻触与长按的分界：短于此时长的按下视为「轻触输入」，不启动识别。 */
private const val TAP_THRESHOLD_MS = 300L

/**
 * 语音状态文案的可见去向（第四轮：ASR 的错误/提示以前全进了 voiceStatus，
 * 而占位文案只认两个精确字符串，其余一律被吞掉——用户眼里就是「点了没反应」）。
 * 只有两个聆听态字符串留在占位文案里，其余一律走 Snackbar 可见通道。
 */
internal enum class VoiceStatusDisplay { PLACEHOLDER, SNACKBAR, CLEAR }

internal fun voiceStatusDisplayFor(message: String): VoiceStatusDisplay = when (message) {
    "正在聆听，松开结束", "正在聆听，点一下结束", "正在识别语音…" -> VoiceStatusDisplay.PLACEHOLDER
    "已取消语音输入" -> VoiceStatusDisplay.CLEAR
    else -> VoiceStatusDisplay.SNACKBAR
}

@Composable
fun VoiceInputButton(
    enabled: Boolean,
    onResult: (String) -> Unit,
    onPartialResult: (String) -> Unit = {},
    onStatus: (String) -> Unit = {},
    // 改版新 a 步：compact = 胶囊内嵌形态——无彩色圆底，只一个素麦克风图标（设计图 01 右端）；
    // onRecordingStarted 供调用方计时长，语音消息气泡要显示 00:08 这类时长。
    compact: Boolean = false,
    onRecordingStarted: () -> Unit = {},
    // 第四轮：轻触麦克风 = 聚焦输入框（占位文案「轻触输入」），不启动识别。
    onTapToFocusInput: () -> Unit = {},
    // 第四轮：可注入控制器，供 instrumented 测试用假控制器锁定链路行为。
    controllerFactory: (Context) -> AndroidSpeechRecognitionController =
        { AndroidSpeechRecognitionController(it) }
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = context as? LifecycleOwner
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val latestPartial = rememberUpdatedState(onPartialResult)
    val latestStatus = rememberUpdatedState(onStatus)
    val latestRecordingStarted = rememberUpdatedState(onRecordingStarted)
    val latestTapToFocus = rememberUpdatedState(onTapToFocusInput)
    var phase by remember { mutableStateOf(VoicePhase.IDLE) }
    // 第四轮：远程兜底（系统识别服务不可用时）用的录音器与状态。
    var remoteRecorder by remember { mutableStateOf<SpeechRecordingController?>(null) }
    var remoteActive by remember { mutableStateOf(false) }
    val controller = remember(context) { controllerFactory(context) }
    val providerStore = remember(context) { SpeechProviderConfigStore(context) }
    val micPrefs = remember(context) {
        context.getSharedPreferences("voice_input", Context.MODE_PRIVATE)
    }

    // 第四轮：hasPermission 是状态，随生命周期刷新——从系统设置页开完权限回来，
    // 按钮不再认旧值（以前是组合时读一次的普通 val）。
    var hasPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    /** 永久拒绝（用户勾过「不再询问」又拒绝）：应直接领去系统设置页，不再弹申请。 */
    fun isPermanentlyDenied(): Boolean {
        if (hasPermission) return false
        if (activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true) {
            return false
        }
        return micPrefs.getBoolean("denied_before", false)
    }

    fun appSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /** 远程兜底：系统识别服务不可用时，用已配置的远程语音服务转写。未配置则明说。 */
    fun startRemoteRecognition(listeningMessage: String): Boolean {
        return try {
            val recorder = SpeechRecordingController(context)
            recorder.start()
            remoteRecorder = recorder
            remoteActive = true
            phase = VoicePhase.LISTENING
            latestRecordingStarted.value()
            latestStatus.value(listeningMessage)
            true
        } catch (error: Throwable) {
            latestStatus.value(error.message ?: "无法启动录音")
            false
        }
    }

    fun finishRemoteRecording() {
        val recorder = remoteRecorder ?: return
        remoteRecorder = null
        remoteActive = false
        phase = VoicePhase.PROCESSING
        latestStatus.value("正在识别语音…")
        scope.launch {
            try {
                val wav = withContext(Dispatchers.IO) { recorder.stopAndGetWav() }
                val config = providerStore.readFor(SpeechPresetKind.ASR) ?: error("请先保存远程语音服务配置")
                val transcript = OpenAiCompatibleSpeechInputProvider()
                    .transcribe(wav, "audio/wav", config)
                val text = transcript.text.trim()
                if (text.isBlank()) {
                    latestStatus.value("没有识别到语音内容")
                    phase = VoicePhase.IDLE
                } else {
                    latestPartial.value(text)
                    latestResult.value(text)
                    latestStatus.value("语音已转写并发送")
                    phase = VoicePhase.IDLE
                }
            } catch (error: Throwable) {
                latestStatus.value(error.message ?: "远程语音识别失败")
                phase = VoicePhase.IDLE
            } finally {
                recorder.close()
            }
        }
    }

    fun cancelRemoteRecording() {
        remoteRecorder?.close()
        remoteRecorder = null
        remoteActive = false
        phase = VoicePhase.IDLE
    }

    fun stopCurrentRecognition() {
        if (remoteActive) {
            finishRemoteRecording()
        } else {
            phase = VoicePhase.PROCESSING
            latestStatus.value("正在识别语音…")
            controller.stopListening()
        }
    }

    fun cancelCurrentRecognition() {
        if (remoteActive) {
            cancelRemoteRecording()
        } else {
            controller.cancel()
        }
        phase = VoicePhase.IDLE
    }

    /**
     * 开始一次识别。返回是否真的启动了引擎：
     * 系统服务可用走系统 ASR；不可用时走已配置的远程服务；两者都没有则发可见提示并返回 false，
     * 调用方不得再等松开/再调 stop——不许出现「亮着聆听但没在听」的窗口。
     */
    fun startRecognition(listeningMessage: String = "正在聆听，松开结束"): Boolean {
        // 第四轮修正（#1943）：查控制器自身的 isAvailable()，不查系统静态检查——
        // 真控制器同样查系统服务（行为不变）；注入的假控制器/第三方控制器按自身可用性走，
        // 否则假控制器永远启动不了，测试与自定义控制器都被这道门拦死。
        if (!controller.isAvailable()) {
            if (providerStore.readFor(SpeechPresetKind.ASR) == null) {
                latestStatus.value("当前设备没有可用的语音识别服务，请在设置 › 语音模型里配置远程语音识别")
                return false
            }
            return startRemoteRecognition(listeningMessage)
        }
        phase = VoicePhase.LISTENING
        latestRecordingStarted.value()
        latestStatus.value(listeningMessage)
        controller.start(Locale.getDefault().toLanguageTag(), object : AndroidSpeechRecognitionController.Listener {
            override fun onListening() { phase = VoicePhase.LISTENING }
            override fun onProcessing() { phase = VoicePhase.PROCESSING }
            override fun onIdle() { phase = VoicePhase.IDLE }
            override fun onPartialResult(text: String) { latestPartial.value(text) }
            override fun onResult(text: String) { latestResult.value(text) }
            override fun onStatus(message: String) { latestStatus.value(message) }
        })
        return true
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            hasPermission = true
            // 第四轮：授权后直接开始识别，不用用户无提示地再按一次；
            // 自动开始的聆听按「点一下结束」，不再是「松开结束」。
            startRecognition("正在聆听，点一下结束")
        } else {
            micPrefs.edit().putBoolean("denied_before", true).apply()
            latestStatus.value("需要麦克风权限才能使用语音输入")
        }
    }

    val scale by animateFloatAsState(if (phase == VoicePhase.LISTENING) 1.12f else 1f, label = "voice-button-scale")
    val buttonColor by animateColorAsState(
        when (phase) {
            VoicePhase.LISTENING -> MaterialTheme.colorScheme.error
            VoicePhase.PROCESSING -> MaterialTheme.colorScheme.surfaceVariant
            VoicePhase.IDLE -> MaterialTheme.colorScheme.primary
        },
        label = "voice-button-color"
    )

    DisposableEffect(Unit) {
        onDispose {
            controller.close()
            remoteRecorder?.close()
        }
    }

    Box(
        modifier = Modifier.size(if (compact) 40.dp else 52.dp).scale(scale)
            .semantics {
                contentDescription = when (phase) {
                    VoicePhase.LISTENING -> "正在录音，松开结束"
                    VoicePhase.PROCESSING -> "正在识别语音"
                    VoicePhase.IDLE -> "按住说话"
                }
                role = Role.Button
                if (!enabled) disabled()
            }
            .then(if (compact) Modifier else Modifier.background(buttonColor, CircleShape))
            .pointerInput(enabled, hasPermission) {
                detectTapGestures(onPress = {
                    if (!enabled) return@detectTapGestures
                    if (phase == VoicePhase.LISTENING) {
                        // 授权后自动开始的聆听：本次按下即结束识别。
                        stopCurrentRecognition()
                        return@detectTapGestures
                    }
                    if (!hasPermission) {
                        if (isPermanentlyDenied()) {
                            latestStatus.value("麦克风权限已被拒绝，去系统设置里开启后可使用语音输入")
                            context.startActivity(appSettingsIntent())
                        } else {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                        return@detectTapGestures
                    }
                    val downAt = SystemClock.uptimeMillis()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (!startRecognition()) return@detectTapGestures
                    val released = tryAwaitRelease()
                    val heldMs = SystemClock.uptimeMillis() - downAt
                    if (!released) {
                        latestStatus.value("已取消语音输入")
                        cancelCurrentRecognition()
                    } else if (heldMs < TAP_THRESHOLD_MS) {
                        // 轻触（<300ms）：不识别，聚焦输入框——与占位文案「轻触输入」一致。
                        // 以前是按下即识别、松开即停，一次普通点按 100ms 就自杀，还无反馈。
                        cancelCurrentRecognition()
                        latestStatus.value("")
                        latestTapToFocus.value()
                    } else {
                        stopCurrentRecognition()
                    }
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (phase == VoicePhase.LISTENING) Icons.Outlined.MicOff else Icons.Outlined.Mic,
            contentDescription = null,
            tint = if (compact) {
                when (phase) {
                    VoicePhase.LISTENING -> ColorStop
                    VoicePhase.PROCESSING -> Muted
                    VoicePhase.IDLE -> Ink
                }
            } else {
                when (phase) {
                    VoicePhase.IDLE -> MaterialTheme.colorScheme.onPrimary
                    VoicePhase.LISTENING -> MaterialTheme.colorScheme.onError
                    VoicePhase.PROCESSING -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            },
            modifier = Modifier.size(if (compact) 21.dp else 24.dp)
        )
    }
}
