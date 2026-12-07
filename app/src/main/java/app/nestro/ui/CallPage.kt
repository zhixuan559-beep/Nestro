package app.nestro.ui

import app.nestro.ui.theme.NestroTypeScale

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import app.nestro.speech.CallVoiceConfigResolver
import app.nestro.speech.CallVoiceResolution
import app.nestro.speech.OpenAiRealtimeVoiceProvider
import app.nestro.speech.RealtimeVoiceAudioController
import app.nestro.speech.RealtimeVoiceListener
import app.nestro.speech.RealtimeVoiceSession
import app.nestro.speech.SpeechAudio
import app.nestro.speech.SpeechProviderConfigStore
import app.nestro.speech.TurnVoiceCallController
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/** 通话时长 mm:ss（纯函数，便于单测）。 */
internal fun formatCallDuration(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return "%02d:%02d".format(Locale.ROOT, safe / 60, safe % 60)
}

/** 通话副标题（纯函数，便于单测）：未接通时不显示时长、不谎称「正在通话」（P0 #2）。 */
internal fun callSubtitle(
    status: CallConnectionStatus,
    durationText: String,
    audioStateText: String,
    error: String,
): String = when (status) {
    CallConnectionStatus.NOT_CONFIGURED -> "未配置语音服务"
    CallConnectionStatus.CONNECTING -> "正在连接语音服务…"
    CallConnectionStatus.CONNECTED -> "正在通话 · $durationText · $audioStateText"
    CallConnectionStatus.DISCONNECTED -> "语音连接已断开 · $durationText"
    CallConnectionStatus.ERROR -> error.ifBlank { "语音连接失败" }
}

internal enum class CallConnectionStatus {
    NOT_CONFIGURED, CONNECTING, CONNECTED, DISCONNECTED, ERROR
}

/**
 * 通话页（改版第 e 步，设计图 09/10/11）：
 * 聊天顶栏电话键进入；头像是卡皮巴拉本尊（圆框）；三键——音频（静音/免提合一：点按静音，通话默认免提）、挂断、视频；
 * 视频界面去框——虚拟形象直接落画面里不加卡片框，用户小窗浮在右上，点小窗互换大小。
 * 语音通话走既有实时语音通道（OpenAiRealtimeVoiceProvider + RealtimeVoiceAudioController），
 * 未配置语音服务时只显示界面并引导去配置，不编造已接通的假状态。
 * 视频自拍走 CameraX 前置摄像头（P0 #2）：点视频键才开摄像头，无权限/无摄像头时如实提示，
 * 不拿占位文字冒充画面；通话计时只在真正接通后走。
 */
@Composable
fun CallPage(
    calleeName: String,
    onHangup: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    // 改版第 f 步：通话页的吉祥物与顶栏/小窗是同一只、同一状态；用户上传的造型图也传进来。
    customImage: ImageBitmap? = null,
    hasChatModel: Boolean = true,
    onReplyTurn: (suspend (userTranscript: String, history: List<Pair<String, String>>) -> String)? = null,
) {
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val providerStore = remember(context) { SpeechProviderConfigStore(context) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val sessionRef = remember { AtomicReference<RealtimeVoiceSession?>(null) }
    val pendingSessionRef = remember { AtomicReference<RealtimeVoiceSession?>(null) }
    val audioRef = remember { AtomicReference<RealtimeVoiceAudioController?>(null) }
    val turnCallRef = remember { AtomicReference<TurnVoiceCallController?>(null) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var muted by remember { mutableStateOf(false) }
    var videoEnabled by remember { mutableStateOf(false) }
    var swapped by remember { mutableStateOf(false) }
    var connectionStatus by remember { mutableStateOf(CallConnectionStatus.NOT_CONFIGURED) }
    var connectionError by remember { mutableStateOf("") }
    var showSettingsAction by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf("") }
    // 第十一轮第 8 项：真实电平驱动吉祥物——用户出声它聆听、它出声它张嘴说话。
    var userSpeaking by remember { mutableStateOf(false) }
    var assistantSpeaking by remember { mutableStateOf(false) }
    // P0 #2：视频自拍摄像头状态。cameraAvailable：null=未探查、true=有前置摄像头、false=无可用摄像头。
    var cameraPermissionGranted by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraAvailable by remember { mutableStateOf<Boolean?>(null) }
    var cameraReady by remember { mutableStateOf(false) }
    val cameraController = remember { LifecycleCameraController(context) }

    fun connectWithGlobalConfig() {
        turnCallRef.getAndSet(null)?.close()
        audioRef.getAndSet(null)?.close()
        sessionRef.getAndSet(null)?.close()
        pendingSessionRef.getAndSet(null)?.close()
        when (val resolution = CallVoiceConfigResolver.resolveFromStore(providerStore, hasChatModel = hasChatModel)) {
            is CallVoiceResolution.NotConfigured -> {
                showSettingsAction = true
                connectionError = ""
                connectionStatus = CallConnectionStatus.NOT_CONFIGURED
            }
            is CallVoiceResolution.MissingField -> {
                showSettingsAction = true
                connectionError = resolution.message
                connectionStatus = CallConnectionStatus.ERROR
            }
            is CallVoiceResolution.UnsupportedCapability -> {
                showSettingsAction = true
                connectionError = resolution.message
                connectionStatus = CallConnectionStatus.ERROR
            }
            is CallVoiceResolution.AsrTtsReady -> {
                showSettingsAction = false
                connectionError = ""
                connectionStatus = CallConnectionStatus.CONNECTING
                try {
                    val (inputProvider, outputProvider) = CallVoiceConfigResolver.buildAsrTtsProviders(resolution)
                    val controller = TurnVoiceCallController(
                        context = context,
                        asrConfig = resolution.asrConfig,
                        ttsConfig = resolution.ttsConfig,
                        inputProvider = inputProvider,
                        outputProvider = outputProvider,
                        onReplyTurn = onReplyTurn ?: { _, _ -> "" },
                        onTranscript = { text, isFinal ->
                            mainHandler.post {
                                if (isFinal) transcript = (transcript + text + "\n").takeLast(500)
                            }
                        },
                        onError = { message ->
                            turnCallRef.getAndSet(null)?.close()
                            mainHandler.post {
                                connectionError = message
                                connectionStatus = CallConnectionStatus.ERROR
                            }
                        }
                    )
                    controller.onAudioLevels = { micLevel, speakerLevel ->
                        mainHandler.post {
                            userSpeaking = micLevel > RealtimeVoiceAudioController.SPEAKING_LEVEL_THRESHOLD
                            assistantSpeaking = speakerLevel > RealtimeVoiceAudioController.SPEAKING_LEVEL_THRESHOLD
                        }
                    }
                    controller.start()
                    controller.setMicrophoneMuted(muted)
                    turnCallRef.set(controller)
                    connectionStatus = CallConnectionStatus.CONNECTED
                } catch (error: Throwable) {
                    turnCallRef.getAndSet(null)?.close()
                    connectionError = error.message ?: "语音通话启动失败"
                    connectionStatus = CallConnectionStatus.ERROR
                }
            }
            is CallVoiceResolution.RealtimeReady -> {
                showSettingsAction = false
                connectionError = ""
                connectionStatus = CallConnectionStatus.CONNECTING
                try {
                    val session = OpenAiRealtimeVoiceProvider().connect(resolution.config, object : RealtimeVoiceListener {
                        override fun onConnected(activeSession: RealtimeVoiceSession) {
                            try {
                                val audio = RealtimeVoiceAudioController(context, activeSession) { message ->
                                    activeSession.close()
                                    mainHandler.post {
                                        connectionError = message
                                        connectionStatus = CallConnectionStatus.ERROR
                                    }
                                }
                                audio.onAudioLevels = { micLevel, speakerLevel ->
                                    mainHandler.post {
                                        userSpeaking = micLevel > RealtimeVoiceAudioController.SPEAKING_LEVEL_THRESHOLD
                                        assistantSpeaking = speakerLevel > RealtimeVoiceAudioController.SPEAKING_LEVEL_THRESHOLD
                                    }
                                }
                                audio.start()
                                audio.setMicrophoneMuted(muted)
                                audioRef.set(audio)
                                sessionRef.set(activeSession)
                                mainHandler.post { connectionStatus = CallConnectionStatus.CONNECTED }
                            } catch (error: Throwable) {
                                activeSession.close()
                                mainHandler.post {
                                    connectionError = error.message ?: "实时音频设备启动失败"
                                    connectionStatus = CallConnectionStatus.ERROR
                                }
                            }
                        }

                        override fun onTranscript(text: String, isFinal: Boolean) {
                            mainHandler.post {
                                if (isFinal) transcript = (transcript + text + "\n").takeLast(500)
                            }
                        }

                        override fun onAudio(audio: SpeechAudio) {
                            runCatching { audioRef.get()?.play(audio) }.onFailure {
                                sessionRef.get()?.close()
                                mainHandler.post {
                                    connectionError = "实时音频播放失败"
                                    connectionStatus = CallConnectionStatus.ERROR
                                }
                            }
                        }

                        override fun onError(message: String) {
                            mainHandler.post {
                                connectionError = message
                                connectionStatus = CallConnectionStatus.ERROR
                            }
                        }

                        override fun onClosed() {
                            audioRef.getAndSet(null)?.close()
                            mainHandler.post {
                                if (connectionStatus == CallConnectionStatus.CONNECTED ||
                                    connectionStatus == CallConnectionStatus.CONNECTING
                                ) {
                                    connectionStatus = CallConnectionStatus.DISCONNECTED
                                }
                            }
                        }
                    })
                    pendingSessionRef.set(session)
                } catch (error: Throwable) {
                    connectionError = error.message ?: "实时语音连接失败"
                    connectionStatus = CallConnectionStatus.ERROR
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            connectWithGlobalConfig()
        } else {
            showSettingsAction = false
            connectionError = "需要麦克风权限才能通话"
            connectionStatus = CallConnectionStatus.ERROR
        }
    }

    // P0 #2：摄像头权限只在用户点「允许摄像头」时申请，不进视频模式就弹系统框。
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraPermissionGranted = granted
    }

    // P0 #2：进视频模式且有权限时，先探查前置摄像头是否存在（无摄像头设备不硬绑）。
    LaunchedEffect(videoEnabled, cameraPermissionGranted) {
        if (!videoEnabled || !cameraPermissionGranted) {
            cameraAvailable = null
            return@LaunchedEffect
        }
        cameraAvailable = withContext(Dispatchers.IO) {
            runCatching {
                ProcessCameraProvider.getInstance(context).get()
                    .hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
            }.getOrDefault(false)
        }
    }

    // P0 #2：有前置摄像头时把控制器绑到当前 Lifecycle；离视频模式即解绑，离开页面也解绑。
    DisposableEffect(videoEnabled, cameraPermissionGranted, cameraAvailable) {
        var bound = false
        if (videoEnabled && cameraPermissionGranted && cameraAvailable == true) {
            val owner = context as? LifecycleOwner
            if (owner != null &&
                context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            ) {
                cameraController.cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                try {
                    cameraController.bindToLifecycle(owner)
                    cameraReady = true
                    bound = true
                } catch (error: Throwable) {
                    cameraAvailable = false
                }
            }
        }
        onDispose {
            cameraReady = false
            if (bound) runCatching { cameraController.unbind() }
        }
    }

    fun requestConnect() {
        when (val resolution = CallVoiceConfigResolver.resolveFromStore(providerStore, hasChatModel = hasChatModel)) {
            is CallVoiceResolution.NotConfigured -> {
                showSettingsAction = true
                connectionError = ""
                connectionStatus = CallConnectionStatus.NOT_CONFIGURED
            }
            is CallVoiceResolution.MissingField -> {
                showSettingsAction = true
                connectionError = resolution.message
                connectionStatus = CallConnectionStatus.ERROR
            }
            is CallVoiceResolution.UnsupportedCapability -> {
                showSettingsAction = true
                connectionError = resolution.message
                connectionStatus = CallConnectionStatus.ERROR
            }
            is CallVoiceResolution.AsrTtsReady,
            is CallVoiceResolution.RealtimeReady -> {
                showSettingsAction = false
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    connectWithGlobalConfig()
                } else {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    LaunchedEffect("call-connect") {
        requestConnect()
    }
    // P0 #2：计时器只在真正接通后走——未配置/连接中不计时，不编造已接通的时长。
    LaunchedEffect(connectionStatus) {
        while (connectionStatus == CallConnectionStatus.CONNECTED) {
            delay(1_000)
            callSeconds++
        }
    }
    LaunchedEffect(muted) {
        audioRef.get()?.setMicrophoneMuted(muted)
        turnCallRef.get()?.setMicrophoneMuted(muted)
    }
    DisposableEffect(Unit) {
        val previousMode = audioManager.mode
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = true
        onDispose {
            audioManager.isSpeakerphoneOn = false
            audioManager.mode = previousMode
            turnCallRef.getAndSet(null)?.close()
            audioRef.getAndSet(null)?.close()
            sessionRef.getAndSet(null)?.close()
            pendingSessionRef.getAndSet(null)?.close()
        }
    }

    fun hangup() {
        turnCallRef.getAndSet(null)?.close()
        audioRef.getAndSet(null)?.close()
        sessionRef.getAndSet(null)?.close()
        pendingSessionRef.getAndSet(null)?.close()
        onHangup()
    }

    val audioStateText = if (muted) "已静音" else "免提中"
    val durationText = formatCallDuration(callSeconds)
    val subtitle = callSubtitle(connectionStatus, durationText, audioStateText, connectionError)

    // 第十一轮第 8 项：通话吉祥物与真实音频绑定——此前接通恒为 Speaking 是假动；
    // 现在用户说话它聆听、它出声才张嘴+手势、都没出声待听、连接中思考。
    val callMascotState = deriveCallMascotState(
        connected = connectionStatus == CallConnectionStatus.CONNECTED,
        connecting = connectionStatus == CallConnectionStatus.CONNECTING,
        userSpeaking = userSpeaking,
        assistantSpeaking = assistantSpeaking,
        muted = muted,
    )

    Column(
        modifier = Modifier.fillMaxSize().background(Bg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (videoEnabled) {
            // 视频模式（设计图 10/11）：去框大窗 + 右上小窗，点小窗互换大小。
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (!swapped) {
                    MascotFullscreenImage(
                        state = callMascotState,
                        customImage = customImage,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0x8A000000)
                    ) {
                        Text(
                            "虚拟头像",
                            color = Color.White,
                            style = NestroTypeScale.groupLabel,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    // 互换后：大窗是用户自己的摄像头画面（P0 #2，真实预览，非占位文字）。
                    SelfCameraView(
                        controller = cameraController,
                        cameraReady = cameraReady,
                        cameraPermissionGranted = cameraPermissionGranted,
                        cameraAvailable = cameraAvailable,
                        modifier = Modifier.fillMaxSize().background(Color(0xFFECECEE)),
                    )
                }
                // 用户小窗（右上），点按互换大小；未互换时小窗是摄像头画面。
                // 通话页全屏也要吃系统 insets（真机回归第 6 项同款）：之前只有 16dp 顶垫，
                // 全面屏下小窗顶缘会压进状态栏区（设计图 10 是状态栏＋16dp 间隙）；现吃
                // statusBarsPadding 再加 16dp，顶缘＝状态栏高＋16dp。
                Box(
                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 16.dp, end = 16.dp)
                        .size(92.dp, 128.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFFE9E9EA))
                        .border(2.dp, Color.White, RoundedCornerShape(16.dp))
                        .clickable { swapped = !swapped }
                        .semantics { contentDescription = "切换大小" },
                    contentAlignment = Alignment.Center
                ) {
                    if (!swapped) {
                        SelfCameraView(
                            controller = cameraController,
                            cameraReady = cameraReady,
                            cameraPermissionGranted = cameraPermissionGranted,
                            cameraAvailable = cameraAvailable,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        MascotFullscreenImage(
                            state = callMascotState,
                            customImage = customImage,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0x8A000000)
                        ) {
                            Text(
                                "点我互换",
                                color = Color.White,
                                style = NestroTypeScale.groupLabel,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        } else {
            // 语音模式（设计图 09）：卡皮巴拉本尊住圆框。
            // 顶部间距从系统 insets 派生（真机回归第 6 项同款，不靠目测硬编码）：
            // 之前是 66dp 固定垫，全面屏下仍在状态栏下方但不是从安全区算出来的；
            // 现吃 statusBarsPadding 再加 42dp——标准机状态栏约 24dp，合计 66dp，
            // 与设计图 09 一致；状态栏更高的机器自动往下让。
            Spacer(Modifier.statusBarsPadding().height(42.dp))
            Box(Modifier.shadow(18.dp, CircleShape).semantics { contentDescription = "通话头像" }) {
                MascotAvatar(mascot = "capybara", avatar = "✦", name = calleeName, size = 150.dp, state = callMascotState, customImage = customImage)
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(
            calleeName,
            color = Ink,
            style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold)
        )
        Spacer(Modifier.height(7.dp))
        Text(subtitle, color = Muted, style = NestroTypeScale.secondary)
        Spacer(Modifier.height(22.dp))
        CallWaveform(active = connectionStatus == CallConnectionStatus.CONNECTED && !muted)
        if (transcript.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(
                transcript.trim().takeLast(200),
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(horizontal = 24.dp),
                maxLines = 3
            )
        }
        if (videoEnabled && !cameraPermissionGranted) {
            Spacer(Modifier.height(16.dp))
            Text(
                "视频模式已开，但还没有摄像头权限：允许后小窗显示你的真实画面",
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }) {
                Text("允许摄像头")
            }
        }
        if (connectionStatus == CallConnectionStatus.NOT_CONFIGURED) {
            Spacer(Modifier.height(16.dp))
            Text(
                "未配置全局语音服务：去设置 › 模型 › 语音模型配好后即可通话",
                color = Muted,
                style = NestroTypeScale.secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenVoiceSettings) { Text("去配置语音服务") }
        }
        if (connectionStatus == CallConnectionStatus.ERROR ||
            connectionStatus == CallConnectionStatus.DISCONNECTED
        ) {
            Spacer(Modifier.height(16.dp))
            if (showSettingsAction) {
                OutlinedButton(onClick = onOpenVoiceSettings) { Text("去配置语音服务") }
            } else {
                OutlinedButton(onClick = { requestConnect() }) { Text("重新连接") }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(36.dp),
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(bottom = 60.dp)
        ) {
            CallButton(
                icon = if (muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                label = "音频 · $audioStateText",
                contentDescription = "音频",
                onClick = { muted = !muted }
            )
            CallButton(
                icon = Icons.Outlined.CallEnd,
                label = "挂断",
                contentDescription = "挂断",
                red = true,
                onClick = { hangup() }
            )
            CallButton(
                icon = if (videoEnabled) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                label = if (videoEnabled) "关视频" else "视频",
                contentDescription = "视频",
                onClick = {
                    videoEnabled = !videoEnabled
                    swapped = false
                }
            )
        }
    }
}

/**
 * 自拍画面（P0 #2）：有权限且有前置摄像头时显示 CameraX 真实预览；
 * 无权限/无摄像头/启动中时如实显示文字状态，不拿占位文字冒充画面。
 * 大窗与小窗共用这一个实现，互换时只是换位置。
 */
@Composable
private fun SelfCameraView(
    controller: LifecycleCameraController,
    cameraReady: Boolean,
    cameraPermissionGranted: Boolean,
    cameraAvailable: Boolean?,
    modifier: Modifier = Modifier,
) {
    if (cameraReady) {
        AndroidView(
            factory = { context ->
                PreviewView(context).apply {
                    this.controller = controller
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
            },
            modifier = modifier,
        )
        return
    }
    val fallbackText = when {
        !cameraPermissionGranted -> "需要摄像头权限"
        cameraAvailable == false -> "摄像头不可用"
        else -> "正在启动摄像头…"
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            fallbackText,
            color = Muted,
            style = NestroTypeScale.groupLabel,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(6.dp),
        )
    }
}

/** 通话波形条：接通且未静音时起伏，未接通时静止。 */
@Composable
private fun CallWaveform(active: Boolean) {
    val barHeights = listOf(10, 18, 26, 14, 22, 28, 16, 24, 12, 20, 27, 15, 21, 11, 19, 25, 13)
    val transition = rememberInfiniteTransition(label = "call-wave")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "call-wave-progress"
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(30.dp)
    ) {
        barHeights.forEachIndexed { index, base ->
            val factor = if (active) {
                val phase = (progress.toDouble() + index * 0.09) * 2.0 * PI
                0.55f + 0.45f * sin(phase).toFloat()
            } else {
                1f
            }
            Box(
                Modifier.width(4.dp).height((base * factor).dp)
                    .background(Ink, RoundedCornerShape(2.dp))
            )
        }
    }
}

@Composable
private fun CallButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    red: Boolean = false,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            modifier = Modifier.size(64.dp),
            shape = CircleShape,
            color = if (red) Color(0xFFE5484D) else Color(0xFF262626)
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // 描述挂在 Icon 上，由 Surface 的 clickable 并进可点击节点（与顶栏电话键、抽屉菜单键同款）。
                // 之前描述挂在 Surface 自身 modifier 上，是 clickable 外面一个没有 onClick 的独立节点，
                // 经该描述点按的三处点击在 #1780/#1781/#1784 三轮里全部失效。
                Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(23.dp))
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(label, color = Muted, style = NestroTypeScale.groupLabel)
    }
}
