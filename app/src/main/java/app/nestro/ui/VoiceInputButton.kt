package app.nestro.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import app.nestro.speech.SpeechRecordingController
import app.nestro.speech.VoiceRecorder
import app.nestro.speech.voiceDurationMsFromWav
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class VoicePhase { IDLE, LISTENING }

/** 轻触与长按的分界：短于此时长的按下视为「轻触输入」，不录音。 */
private const val TAP_THRESHOLD_MS = 300L

/**
 * 语音状态文案的可见去向：只有聆听态留在占位文案里，其余一律走 Snackbar 可见通道，
 * 不许出现「点了没反应」。
 */
internal enum class VoiceStatusDisplay { PLACEHOLDER, SNACKBAR, CLEAR }

internal fun voiceStatusDisplayFor(message: String): VoiceStatusDisplay = when (message) {
    "正在聆听，松开结束", "正在聆听，点一下结束", "正在识别语音…" -> VoiceStatusDisplay.PLACEHOLDER
    "已取消语音输入" -> VoiceStatusDisplay.CLEAR
    else -> VoiceStatusDisplay.SNACKBAR
}

/**
 * 第十一轮第 3 项（语音直发定式）：本按钮只录音、不识别。
 * 长按录音、松手立刻回调 [onVoiceRecorded]（WAV + 录音时长），调用方当帧出语音气泡，
 * 转写在后台异步回填——用户侧零转文字步骤。旧链（系统 ASR 优先、识别出字才出气泡、
 * 中间文本污染草稿）作废：系统识别给不了音频文件，真机上还会卡死无结果。
 * 权限流程保留原样：按下申请、永久拒绝领去系统设置、授权后自动开始录音（点一下结束）。
 */
@Composable
fun VoiceInputButton(
    enabled: Boolean,
    onVoiceRecorded: (wav: ByteArray, durationMs: Long) -> Unit,
    onStatus: (String) -> Unit = {},
    compact: Boolean = false,
    onTapToFocusInput: () -> Unit = {},
    // 可注入录音器，供 instrumented 测试用假录音器锁定直发链路（不依赖真麦克风）。
    recorderFactory: (Context) -> VoiceRecorder = { SpeechRecordingController(it) }
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = context as? LifecycleOwner
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestRecorded = rememberUpdatedState(onVoiceRecorded)
    val latestStatus = rememberUpdatedState(onStatus)
    val latestTapToFocus = rememberUpdatedState(onTapToFocusInput)
    var phase by remember { mutableStateOf(VoicePhase.IDLE) }
    var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    val micPrefs = remember(context) {
        context.getSharedPreferences("voice_input", Context.MODE_PRIVATE)
    }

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

    fun startRecording(listeningMessage: String): Boolean {
        return try {
            val next = recorderFactory(context)
            next.start()
            recorder = next
            phase = VoicePhase.LISTENING
            latestStatus.value(listeningMessage)
            true
        } catch (error: Throwable) {
            latestStatus.value(error.message ?: "无法启动录音")
            phase = VoicePhase.IDLE
            false
        }
    }

    /** 松手直发：停录音、算时长（只算录音本身）、立刻回调，气泡当帧出现。 */
    fun finishRecording() {
        val current = recorder ?: return
        recorder = null
        phase = VoicePhase.IDLE
        scope.launch {
            try {
                val wav = withContext(Dispatchers.IO) { current.stopAndGetWav() }
                latestStatus.value("")
                latestRecorded.value(wav, voiceDurationMsFromWav(wav))
            } catch (error: Throwable) {
                latestStatus.value(error.message ?: "录音失败，请重试")
            } finally {
                current.close()
            }
        }
    }

    fun cancelRecording() {
        recorder?.close()
        recorder = null
        phase = VoicePhase.IDLE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            hasPermission = true
            // 授权后直接开始录音，不用用户无提示地再按一次；点一下结束。
            startRecording("正在聆听，点一下结束")
        } else {
            micPrefs.edit().putBoolean("denied_before", true).apply()
            latestStatus.value("需要麦克风权限才能使用语音输入")
        }
    }

    val scale by animateFloatAsState(if (phase == VoicePhase.LISTENING) 1.12f else 1f, label = "voice-button-scale")
    val buttonColor by animateColorAsState(
        when (phase) {
            VoicePhase.LISTENING -> MaterialTheme.colorScheme.error
            VoicePhase.IDLE -> MaterialTheme.colorScheme.primary
        },
        label = "voice-button-color"
    )

    DisposableEffect(Unit) {
        onDispose { recorder?.close() }
    }

    Box(
        modifier = Modifier.size(if (compact) 40.dp else 52.dp).scale(scale)
            .semantics {
                contentDescription = when (phase) {
                    VoicePhase.LISTENING -> "正在录音，松开结束"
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
                        // 授权后自动开始的录音：本次按下即结束并直发。
                        finishRecording()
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
                    if (!startRecording("正在聆听，松开结束")) return@detectTapGestures
                    val released = tryAwaitRelease()
                    val heldMs = SystemClock.uptimeMillis() - downAt
                    if (!released) {
                        latestStatus.value("已取消语音输入")
                        cancelRecording()
                    } else if (heldMs < TAP_THRESHOLD_MS) {
                        // 轻触（<300ms）：不录音，聚焦输入框——与占位文案「轻触输入」一致。
                        cancelRecording()
                        latestStatus.value("")
                        latestTapToFocus.value()
                    } else {
                        finishRecording()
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
                    VoicePhase.IDLE -> Ink
                }
            } else {
                when (phase) {
                    VoicePhase.IDLE -> MaterialTheme.colorScheme.onPrimary
                    VoicePhase.LISTENING -> MaterialTheme.colorScheme.onError
                }
            },
            modifier = Modifier.size(if (compact) 21.dp else 24.dp)
        )
    }
}
