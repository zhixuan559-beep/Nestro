package app.nestro.ui
import androidx.compose.foundation.background

import app.nestro.ui.theme.NestroTypeScale

import app.nestro.NestroApplication
import app.nestro.phone.AdbPairingNotification
import app.nestro.phone.AdbPairingState
import app.nestro.phone.AdbPairingWatchdogService
import app.nestro.phone.PhoneAgentExecutionEnvironmentProvider
import app.nestro.phone.PhoneAgentGrantStore
import app.nestro.phone.PairingDeviceState
import app.nestro.phone.PairingStep
import app.nestro.phone.StepTimeoutException
import app.nestro.phone.openDeveloperOptions
import app.nestro.phone.resolvePairingProgress
import app.nestro.phone.virtualdisplay.mika.ConnectFailureReason
import app.nestro.phone.virtualdisplay.mika.ConnectStage
import app.nestro.phone.virtualdisplay.mika.MikaVirtualDisplayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun PairingStepRow(
    done: Boolean,
    current: Boolean,
    title: String,
    description: String,
    action: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (done) "●" else "○", color = if (done) Mint else Muted)
            Text(title, color = if (current && !done) Ink else Muted, style = NestroTypeScale.rowTitle)
            if (done) Text("已完成", color = Mint, style = NestroTypeScale.groupLabel)
        }
        if (current && !done) {
            Text(description, color = Muted, style = NestroTypeScale.secondary)
            action()
        }
    }
}

/**
 * 第 7 轮：手机控制页极简重构（2026-12-05 真机回归第 6 轮问题一）。
 * 页面只留「当前状态 + 一个授权按钮」：未配对时直接就是引导流，每一刻只有一个
 * 主按钮；配对端口自动发现、助手重连、虚拟屏创建、授权发放全部由系统自动执行，
 * 不再让用户在页面上点技术控件、填端口、开关授权、翻任务日志。
 * 任务的查看与取消在任务中心；引导顺序照 Mika setup-guide 与 Adrian 的描述：
 * 一键授权 → 自动跳开发者选项 → 引导开无线调试 → 通知里输一次六位码（配对页不关）→ 自动连上并返回对话页。
 *
 * 第 9 轮：输码不离开系统配对页（2026-12-06 真机回归第 8 轮问题 1，命门）——
 * 第 3 步不再是应用内输码框：配对页开着时，页面发一条带 RemoteInput 的配对通知，
 * 用户下拉通知栏输码，配对在 AdbPairingService 后台完成，全程不用切回应用。
 * 通知没权限或没收到时，兜底是分屏手动输入（展开后才露输码框）。
 *
 * 第 8 轮：引导流进门先查真实状态（见 detectPairingDeviceState），已满足的步骤
 * 整步跳过，把人落在第一个真正需要他动手的步骤上；无线调试已开就直达输配对码
 * 那步。从系统设置页返回时（onResume）与引导流开着时每 5 秒都重新检测，
 * 不许凭「刚才跳过去过」假设已开。检测到已满足必须自动往下走，卡住比多跳一步更糟。
 */
@Composable
internal fun PhoneAgentPage(
    context: Context,
    onBack: () -> Unit,
    /**
     * 第 8 轮：状态检测的可注入点——默认走真检测；仪器化测试传假状态，
     * 只验「状态 → 界面步骤」的推导，不依赖模拟器里开发者选项的真实开关。
     */
    detectState: (suspend () -> PairingDeviceState)? = null,
    /**
     * 第 10 轮：通知权限申请与跳转的可注入点——仪器化测试注入假实现，
     * 断言「未授权先申请、不跳转」；默认走系统权限弹窗与开发者选项跳转。
     */
    requestNotificationPermission: ((onResult: (Boolean) -> Unit) -> Unit)? = null,
    openPairingPage: (() -> Unit)? = null,
    /**
     * 第 10 轮：通知是否已授权的可注入点——CI 模拟器是 API 30，
     * POST_NOTIFICATIONS（Android 13+）在该系统上不存在、默认视为已授权，
     * 测试靠注入 false 才能在低版本模拟器上断言「未授权先申请」。
     */
    notificationsEnabledOverride: (() -> Boolean)? = null,
    channelDegradedOverride: (() -> Boolean)? = null,
    onReconnectRetry: (suspend () -> Unit)? = null,
    onReconnectRetryWithPort: (suspend (Int?) -> Unit)? = null,
) {
    val prefs = remember { context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val app = remember { context.applicationContext as NestroApplication }
    val displayController = remember { app.mikaVirtualDisplayController }
    val pairingSnapshot by AdbPairingState.snapshot.collectAsState()
    val helperBinder by displayController.helperState().collectAsState()
    val controllerSession by displayController.sessionState.collectAsState()
    val activeEnvironment by PhoneAgentExecutionEnvironmentProvider.activeState.collectAsState()
    val helperConnected = helperBinder != null
    var deviceState by remember { mutableStateOf<PairingDeviceState?>(null) }
    var detectionTick by remember { mutableStateOf(0) }
    var pairingCode by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("") }
    var manualPortEdited by remember { mutableStateOf(false) }
    var manualEntryExpanded by remember { mutableStateOf(false) }
    var manualConnectPort by remember { mutableStateOf("") }
    var manualConnectExpanded by remember { mutableStateOf(false) }
    var notificationTick by remember { mutableStateOf(0) }
    var virtualSession by remember { mutableStateOf(displayController.currentSession()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var rePairing by remember { mutableStateOf(false) }
    var silentReconnectTried by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) { AdbPairingState.ensureLoaded(context) }
    }

    // 从系统设置页返回应用时立即重新检测状态与已保存配对状态，再决定下一步。
    val lifecycleOwner = remember(context) { context as? LifecycleOwner }
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                AdbPairingState.ensureLoaded(context)
                detectionTick++
                notificationTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 第 6 轮口径：配对与环境两项事实决定可派活；授权由配对成功时系统自动发。
    val environmentActive = activeEnvironment != null
    val ready = helperConnected && environmentActive
    val isPaired = pairingSnapshot.paired || helperConnected
    val pairingPorts = deviceState?.pairingPorts.orEmpty()
    val pairingProgress = deviceState?.let(::resolvePairingProgress)
    val showFlow = (!ready && !isPaired) || rePairing
    val showReconnectCard = !ready && isPaired && !rePairing
    val discoveredPortCandidate = pairingPorts.lastOrNull() ?: pairingSnapshot.discoveredPort

    LaunchedEffect(discoveredPortCandidate) {
        if (!manualPortEdited && discoveredPortCandidate != null && discoveredPortCandidate in 1..65535) {
            manualPort = discoveredPortCandidate.toString()
        }
    }

    val portDiscoveryFailed = pairingSnapshot.failedStage == ConnectStage.DISCOVER_PORT.id ||
        pairingSnapshot.failureReason in setOf(
            ConnectFailureReason.PORT_NOT_FOUND.name,
            ConnectFailureReason.NSD_DISCOVERY_ERROR.name,
            ConnectFailureReason.TCP_CONNECT_FAILED.name,
        )
    LaunchedEffect(portDiscoveryFailed) {
        if (portDiscoveryFailed) manualConnectExpanded = true
    }

    // 助手在：虚拟屏没建好就自动建好，授权过期就自动续一次；都不问用户。
    // 已配对但助手断连且尚无失败记录时：进页自动无感重连一次（内部多策略重试，不重输码）；若刚失败过则留给用户点「连接重试」或填连接端口。
    LaunchedEffect(helperBinder, pairingSnapshot.inProgress, isPaired) {
        if (helperBinder == null) {
            val hasTestRetryHook = onReconnectRetry != null || onReconnectRetryWithPort != null
            if (!hasTestRetryHook && isPaired && !pairingSnapshot.inProgress && pairingSnapshot.lastError == null && !silentReconnectTried) {
                silentReconnectTried = true
                runCatching { displayController.connectAndActivateWithRetry() }
            }
            return@LaunchedEffect
        }
        if (pairingSnapshot.inProgress) return@LaunchedEffect
        val session = runCatching { displayController.ensureSessionAndActivate() }.getOrNull()
        if (session != null) virtualSession = session
    }

    // 第 10 轮：发输码通知的职责整体移到看门前台服务（AdbPairingWatchdogService）——
    // 配对端口只在系统设置配对弹窗开着时广播，那时应用已退后台，UI 层发不出通知。
    // 页面只读状态显示；服务在点「打开配对页」那一刻（应用在前台）主动发/更新高优 4101 通知。
    val notificationsAllowed = remember(notificationTick) {
        notificationsEnabledOverride?.invoke()
            ?: AdbPairingNotification.notificationsEnabled(context)
    }
    val channelDegraded = remember(notificationTick) {
        channelDegradedOverride?.invoke()
            ?: AdbPairingNotification.isPairingChannelDegraded(context)
    }
    val needAppNotificationSettings = !notificationsAllowed && (
        notificationsEnabledOverride != null ||
            !AdbPairingNotification.hasNotificationPermission(context) ||
            !NotificationManagerCompat.from(context).areNotificationsEnabled()
        )
    // 已直达输码步（无线调试早已开着）且页面在前台时，也把看门服务起来守着。
    LaunchedEffect(pairingProgress?.currentStep, notificationsAllowed) {
        if (pairingProgress?.currentStep == PairingStep.ENTER_CODE &&
            notificationsAllowed && !AdbPairingWatchdogService.isRunning
        ) {
            AdbPairingWatchdogService.start(context)
        }
    }

    // 跳转前先要通知权限：没授权先在应用内申请，给了才启动看门服务+发高优输码通知并跳设置；
    // 不给或被系统开关/渠道屏蔽就人话说明，不静默跳走（跳走了通知也发不出来）。
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationTick++
        val nowAllowed = notificationsEnabledOverride?.invoke()
            ?: AdbPairingNotification.notificationsEnabled(context)
        val channelOk = !(channelDegradedOverride?.invoke()
            ?: AdbPairingNotification.isPairingChannelDegraded(context))
        if (granted && nowAllowed && channelOk) {
            AdbPairingWatchdogService.start(context, promptCodeEntry = true)
            (openPairingPage ?: { openDeveloperOptions(context) })()
        } else {
            message = "通知没开或配对渠道被关闭就收不到输码通知：请先开启通知/配对通知渠道，再点「打开配对页」。"
        }
    }
    fun openPairing() {
        val allowed = notificationsEnabledOverride?.invoke()
            ?: AdbPairingNotification.notificationsEnabled(context)
        val channelDegradedNow = channelDegradedOverride?.invoke()
            ?: AdbPairingNotification.isPairingChannelDegraded(context)
        if (allowed && channelDegradedNow) {
            // 渠道被降级时 4101 发了也不会弹横幅：不静默跳走，先引导开渠道（婉儿审毛毛稿补）。
            notificationTick++
            message = "「配对通知」渠道被降级或关闭，输码通知弹不出来：点下面「去开配对通知渠道」开启后再试。"
        } else if (allowed) {
            AdbPairingWatchdogService.start(context, promptCodeEntry = true)
            (openPairingPage ?: { openDeveloperOptions(context) })()
        } else if (requestNotificationPermission != null) {
            requestNotificationPermission { granted ->
                notificationTick++
                if (granted) {
                    AdbPairingWatchdogService.start(context, promptCodeEntry = true)
                    (openPairingPage ?: { openDeveloperOptions(context) })()
                } else {
                    message = "通知没开就收不到输码通知：开一下通知，再点「打开配对页」。"
                }
            }
        } else if (notificationsEnabledOverride == null && AdbPairingNotification.hasNotificationPermission(context)) {
            // 运行时权限已给，说明是系统总开关或配对通知渠道被关闭：引导点下面的设置按钮。
            notificationTick++
            message = "系统通知开关或「配对通知」渠道被关闭：点下面按钮开启后再试。"
        } else {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 状态检测：进引导流、从设置页返回、以及引导流开着时每 5 秒都重新测。
    // Settings.Global 两项是快查信号；mDNS 发现是地面真相；建连探测是最终证明。
    // 检测失败（例如 NSD 异常）时保留上一次状态，不把人踢回第 1 步。
    LaunchedEffect(showFlow, detectionTick) {
        if (!showFlow) return@LaunchedEffect
        while (true) {
            val detected = runCatching {
                detectState?.invoke() ?: detectPairingDeviceState(context, displayController)
            }.getOrNull()
            // 检测到什么就信什么（助手/环境状态由检测函数当场从 controller 读）；
            // 检测失败保留上一次状态，不把人踢回第 1 步。
            if (detected != null) deviceState = detected
            delay(5_000)
        }
    }

    val statusText = when {
        ready -> "已就绪，可以直接派活"
        helperConnected -> "助手已连上，正在准备虚拟屏…"
        isPaired && pairingSnapshot.inProgress ->
            if (pairingSnapshot.attempt > 0 && pairingSnapshot.maxAttempts > 0) {
                "已配对，正在重连助手（第 ${pairingSnapshot.attempt}/${pairingSnapshot.maxAttempts} 次）…"
            } else {
                "已配对，正在连接无线调试助手…"
            }
        isPaired -> "已配对，助手尚未连接"
        pairingSnapshot.inProgress ->
            pairingSnapshot.stageMessage.ifBlank { "正在配对…" }
        else -> "还没配对——点一下授权，跟着引导输一次配对码就能用"
    }
    val statusDetailMessage = when {
        ready -> if (message == "已就绪，可以直接派活") message else ""
        pairingSnapshot.inProgress -> pairingSnapshot.stageMessage
        else -> pairingSnapshot.lastError?.takeIf { it.isNotBlank() } ?: message
    }

    fun retryConnection(connectPort: Int? = null) {
        if (busy || pairingSnapshot.inProgress) return
        silentReconnectTried = true
        busy = true
        message = ""
        scope.launch {
            var hookFailure: Throwable? = null
            var connectResult: MikaVirtualDisplayController.ControllerConnectResult? = null
            if (onReconnectRetryWithPort != null) {
                hookFailure = runCatching { onReconnectRetryWithPort(connectPort) }.exceptionOrNull()
            } else if (connectPort == null && onReconnectRetry != null) {
                hookFailure = runCatching { onReconnectRetry() }.exceptionOrNull()
            } else {
                val result = displayController.connectAndActivateWithRetry(manualPort = connectPort)
                connectResult = result
                if (result is MikaVirtualDisplayController.ControllerConnectResult.Connected) {
                    virtualSession = result.session
                }
            }
            busy = false
            val latestSnapshot = AdbPairingState.snapshot.value
            message = when {
                hookFailure == null && (connectResult == null || connectResult is MikaVirtualDisplayController.ControllerConnectResult.Connected) ->
                    "已就绪，可以直接派活"
                connectResult is MikaVirtualDisplayController.ControllerConnectResult.Failed ->
                    connectResult.failure.toUserMessage()
                else ->
                    latestSnapshot.lastError?.takeIf { it.isNotBlank() }
                        ?: "连接没成功，确认「无线调试」开着后再点「连接重试」"
            }
        }
    }

    fun pairAndConnect() {
        // 第12轮兜底：手动端口常驻可改（预填发现到的端口），优先按输入框端口配对。
        val port = manualPort.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: discoveredPortCandidate
            ?: return
        if (pairingCode.length != 6 || busy) return
        busy = true
        message = "正在配对…"
        scope.launch {
            val pairFailure = runCatching {
                AdbPairingState.markInProgress("正在与本机无线调试配对（端口 $port）…")
                withTimeoutOrNull(12_000L) {
                    displayController.pair(port, pairingCode)
                    true
                } ?: throw StepTimeoutException(AdbPairingNotification.STAGE_PAIR)
            }.exceptionOrNull()
            if (pairFailure != null) {
                val msg = AdbPairingNotification.humanizePairingFailure(
                    AdbPairingNotification.STAGE_PAIR,
                    pairFailure,
                )
                AdbPairingState.markPairingFailed(context, AdbPairingNotification.STAGE_PAIR, msg)
                busy = false
                pairingCode = ""
                message = msg
                return@launch
            }
            AdbPairingState.markPaired(context, port)
            silentReconnectTried = true
            AdbPairingNotification.cancelCodeEntry(context)
            AdbPairingWatchdogService.stop(context)
            val connectResult = displayController.connectAndActivateWithRetry()
            busy = false
            pairingCode = ""
            when (connectResult) {
                is MikaVirtualDisplayController.ControllerConnectResult.Connected -> {
                    virtualSession = connectResult.session
                    message = "已就绪，可以直接派活"
                    rePairing = false
                    delay(900)
                    onBack()
                }
                is MikaVirtualDisplayController.ControllerConnectResult.Failed -> {
                    // 配对已成功但连接失败：保留已配对状态并切回连接重试卡片，不要求重输码。
                    rePairing = false
                    message = connectResult.failure.toUserMessage()
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().background(Card2).padding(horizontal = 16.dp, vertical = 8.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("手机控制", color = Ink, style = NestroTypeScale.pageTitle, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("返回对话", color = Mint) }
        }
        Surface(color = Card, shape = RoundedCornerShape(12.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前状态", color = Ink, style = NestroTypeScale.rowTitle)
                Text(statusText, color = if (ready) Mint else Muted, style = NestroTypeScale.secondary)
                if (statusDetailMessage.isNotBlank()) Text(statusDetailMessage, color = Mint, style = NestroTypeScale.secondary)
            }
        }
        if (showReconnectCard) {
            val trimmedConnectPort = manualConnectPort.trim()
            val parsedConnectPort = trimmedConnectPort.toIntOrNull()?.takeIf { it in 1..65535 }
            val connectPortInvalid = trimmedConnectPort.isNotEmpty() && parsedConnectPort == null
            val retryInProgress = busy || pairingSnapshot.inProgress
            val retryButtonLabel = when {
                pairingSnapshot.inProgress && pairingSnapshot.attempt > 0 && pairingSnapshot.maxAttempts > 0 ->
                    "正在第 ${pairingSnapshot.attempt}/${pairingSnapshot.maxAttempts} 次重连…"
                retryInProgress -> "正在连接…"
                else -> "连接重试"
            }
            Surface(color = Card, shape = RoundedCornerShape(12.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("连接无线调试助手", color = Ink, style = NestroTypeScale.rowTitle)
                    Text(
                        "已完成配对，不用再输配对码；点一次「连接重试」会自动重新找端口、换本机地址并重试连接。",
                        color = Muted,
                        style = NestroTypeScale.secondary,
                    )
                    Button(
                        onClick = { retryConnection() },
                        enabled = !retryInProgress,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg),
                    ) { Text(retryButtonLabel) }
                    TextButton(
                        onClick = { manualConnectExpanded = !manualConnectExpanded },
                        enabled = !retryInProgress,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (manualConnectExpanded) "收起手动连接端口" else "发现不到端口？手动填连接端口",
                            color = Muted,
                        )
                    }
                    if (manualConnectExpanded) {
                        Text(
                            "去系统设置 › 开发者选项 › 无线调试页面查看「IP 地址和端口」（不是配对弹窗里的端口），把冒号后面的数字填在下面：",
                            color = Muted,
                            style = NestroTypeScale.secondary,
                        )
                        OutlinedTextField(
                            value = manualConnectPort,
                            onValueChange = { manualConnectPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("连接端口") },
                            placeholder = { Text("1-65535，例如 38901") },
                            singleLine = true,
                            isError = connectPortInvalid,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (connectPortInvalid) {
                            Text(
                                "连接端口必须是 1 到 65535 之间的数字",
                                color = Ink,
                                style = NestroTypeScale.secondary,
                            )
                        }
                        Button(
                            onClick = { retryConnection(connectPort = parsedConnectPort) },
                            enabled = !retryInProgress && parsedConnectPort != null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg),
                        ) { Text("用此端口连接") }
                    }
                    TextButton(
                        onClick = {
                            rePairing = true
                            message = ""
                        },
                        enabled = !retryInProgress,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("重新配对", color = Muted) }
                }
            }
        }
        if (showFlow) {
            Surface(color = Card, shape = RoundedCornerShape(12.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("授权并配对", color = Ink, style = NestroTypeScale.rowTitle)
                    Text("跟着点就行，最后输一次配对码；端口、重连、虚拟屏都由系统自动处理。", color = Muted, style = NestroTypeScale.secondary)
                    if (pairingProgress == null) {
                        Text("正在确认手机状态…", color = Muted, style = NestroTypeScale.secondary)
                    } else {
                        PairingStepRow(
                            done = pairingProgress.devOptionsDone,
                            current = pairingProgress.currentStep == PairingStep.DEV_OPTIONS,
                            title = "第 1 步：打开开发者选项",
                            description = "点一下按钮，系统会打开开发者选项；打开后按返回回到这里。",
                        ) {
                            Button(
                                onClick = { openDeveloperOptions(context) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                            ) { Text("打开开发者选项") }
                        }
                        PairingStepRow(
                            done = pairingProgress.wirelessDebugDone,
                            current = pairingProgress.currentStep == PairingStep.WIRELESS_DEBUG,
                            title = "第 2 步：打开无线调试",
                            description = "开发者选项已经开了，在里面打开「无线调试」就行，回来这里会自动往下走。",
                        ) {
                            Button(
                                onClick = { openDeveloperOptions(context) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                            ) { Text("打开开发者选项去开无线调试") }
                        }
                        PairingStepRow(
                            done = pairingProgress.pairedDone,
                            current = pairingProgress.currentStep == PairingStep.ENTER_CODE,
                            title = "第 3 步：在通知里输六位配对码",
                            description = "配对页保持开着别关，下拉通知栏，在「Nestro 配对」通知里输入六位码，不用切回这里；配对在后台自己完成。",
                        ) {
                            if (pairingPorts.isEmpty()) {
                                Text("去无线调试里点「使用配对码配对设备」，保持那个页面开着；下拉通知栏，Nestro 的通知里就能输六位码。通知没看到可点通知直接回复或用下面分屏手动输码。", color = Muted, style = NestroTypeScale.secondary)
                                Button(
                                    onClick = { openPairing() },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                ) { Text("打开配对页") }
                            } else if (notificationsAllowed && !channelDegraded) {
                                Text("配对页保持开着，下拉通知栏，在配对通知里输六位码就行。", color = Muted, style = NestroTypeScale.secondary)
                                TextButton(
                                    onClick = { AdbPairingWatchdogService.stop(context) },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("不用了，取消配对", color = Muted) }
                            }
                            if (needAppNotificationSettings) {
                                Text("通知没开，收不到配对通知：点一下去开，回来这里会自动发配对通知。", color = Muted, style = NestroTypeScale.secondary)
                                Button(
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                ) { Text("去开通知权限") }
                            }
                            if (channelDegraded) {
                                Text("「配对通知」渠道被降级或关闭，横幅弹不出来：点下面开启高优弹出。", color = Muted, style = NestroTypeScale.secondary)
                                Button(
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            putExtra(Settings.EXTRA_CHANNEL_ID, AdbPairingNotification.CHANNEL_ID)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                ) { Text("去开配对通知渠道") }
                            }
                            // 第12轮兜底常驻：不管自动发现成没成、通知弹没弹，
                            // 回到软件里永远有手动输码入口，且端口框常驻可改（预填发现端口）。
                            TextButton(
                                onClick = { manualEntryExpanded = !manualEntryExpanded },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("通知没看到？在这里手动输码", color = Muted) }
                            if (manualEntryExpanded) {
                                Text("把设置和 Nestro 分屏并排，配对页保持开着，在这里输码；端口已尽量预填，可直接修改。", color = Muted, style = NestroTypeScale.secondary)
                                OutlinedTextField(
                                    value = manualPort,
                                    onValueChange = {
                                        manualPortEdited = true
                                        manualPort = it.filter(Char::isDigit).take(5)
                                    },
                                    label = { Text("配对端口") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = pairingCode,
                                    onValueChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                                    label = { Text("六位配对码") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = { pairAndConnect() },
                                    enabled = !busy && pairingCode.length == 6 && ((manualPort.toIntOrNull() ?: 0) in 1..65535),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                ) { Text(if (busy) "正在配对…" else "配对并连接") }
                            }
                        }
                    }
                }
            }
        }
        if (ready && !rePairing) {
            TextButton(
                onClick = { rePairing = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text("重新配对", color = Muted) }
        }
    }
    (controllerSession ?: virtualSession)?.let { PhoneAgentPreviewWindow(it) }
}
}

/**
 * 第 8 轮：进引导流先查的真实状态。信号优先级：系统公开信号快查
 * （Settings.Global development_settings_enabled / adb_wifi_enabled）→
 * mDNS 发现 _adb-tls-pairing（配对页开着）与 _adb-tls-connect（无线调试开着）→
 * 对已发现的连接端口实际建连探测。两路 mDNS 并行查；任一信号失败不推翻整轮，
 * 只当该项未满足（个别 ROM 的 adb_wifi_enabled 可能不准，mDNS 与建连探测兜底）。
 * 调用方是 UI 层（已有 controller）；纯的状态推导在 PhoneAgentPairing.resolvePairingProgress。
 */
internal suspend fun detectPairingDeviceState(
    context: Context,
    displayController: app.nestro.phone.virtualdisplay.mika.MikaVirtualDisplayController,
): PairingDeviceState {
    val resolver = context.contentResolver
    val devOptionsEnabled = runCatching {
        Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }.getOrDefault(false)
    val wirelessDebugEnabled = runCatching {
        Settings.Global.getInt(resolver, "adb_wifi_enabled", 0) == 1
    }.getOrDefault(false)
    // 第12/14轮命门：看门服务守着时页面绝不再跑 NSD；未跑看门时也顺序查两路，
    // 不在同一 NsdManager 上同时并发两个 discoverServices，避免撞 FAILURE_MAX_LIMIT 或解析锁抢占。
    val watchdogRunning = AdbPairingWatchdogService.isRunning
    val pairingPorts = if (watchdogRunning) {
        listOfNotNull(AdbPairingState.discoveredPort)
    } else {
        runCatching { displayController.findPairingPorts(DETECT_TIMEOUT_MS) }.getOrDefault(emptyList())
    }
    val connectPorts = if (watchdogRunning) {
        emptyList()
    } else {
        runCatching { displayController.findConnectionPorts(DETECT_TIMEOUT_MS) }.getOrDefault(emptyList())
    }
    val adbReachable = connectPorts.any { port ->
        runCatching { displayController.probeAdbConnect(port) }.getOrDefault(false)
    }
    return PairingDeviceState(
        developerOptionsEnabled = devOptionsEnabled,
        wirelessDebuggingEnabled = wirelessDebugEnabled,
        pairingPorts = pairingPorts,
        connectPorts = connectPorts,
        adbReachable = adbReachable,
        helperConnected = displayController.helperConnected,
        environmentActive = PhoneAgentExecutionEnvironmentProvider.active != null,
    )
}

private const val DETECT_TIMEOUT_MS = 1_800L
