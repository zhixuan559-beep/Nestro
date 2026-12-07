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
import app.nestro.phone.openDeveloperOptions
import app.nestro.phone.resolvePairingProgress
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
) {
    val prefs = remember { context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val app = remember { context.applicationContext as NestroApplication }
    val displayController = remember { app.mikaVirtualDisplayController }
    val helperBinder by displayController.helperState().collectAsState()
    val helperConnected = helperBinder != null
    var deviceState by remember { mutableStateOf<PairingDeviceState?>(null) }
    var detectionTick by remember { mutableStateOf(0) }
    var pairingCode by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("") }
    var manualEntryExpanded by remember { mutableStateOf(false) }
    var notificationTick by remember { mutableStateOf(0) }
    var virtualSession by remember { mutableStateOf(displayController.currentSession()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var rePairing by remember { mutableStateOf(false) }
    var silentReconnectTried by remember { mutableStateOf(false) }

    // 从系统设置页返回应用时立即重新检测状态，再决定下一步。
    val lifecycleOwner = remember(context) { context as? LifecycleOwner }
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                detectionTick++
                notificationTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 第 6 轮口径：配对与环境两项事实决定可派活；授权由配对成功时系统自动发。
    val environmentActive = PhoneAgentExecutionEnvironmentProvider.active != null
    val ready = helperConnected && environmentActive
    val pairingPorts = deviceState?.pairingPorts.orEmpty()
    val pairingProgress = deviceState?.let(::resolvePairingProgress)
    val showFlow = !ready || rePairing

    // 助手在：虚拟屏没建好就自动建好，授权过期就自动续一次；都不问用户。
    LaunchedEffect(helperBinder) {
        if (helperBinder == null) {
            if (!silentReconnectTried) {
                silentReconnectTried = true
                // 之前配对过的设备：无线调试还开着就能直接连回来，不用再输码。
                runCatching { displayController.connectHelper() }
            }
            return@LaunchedEffect
        }
        if (!PhoneAgentGrantStore.hasValidGrant(prefs)) PhoneAgentGrantStore.grantSession(prefs)
        val session = displayController.currentSession()
            ?: runCatching { displayController.createSession(width = 540, height = 960, densityDpi = 420) }.getOrNull()
        if (session != null) {
            virtualSession = session
            if (PhoneAgentExecutionEnvironmentProvider.active == null) displayController.activatePhoneAgent()
        }
    }

    // 第 10 轮：发输码通知的职责整体移到看门前台服务（AdbPairingWatchdogService）——
    // 配对端口只在系统设置配对弹窗开着时广播，那时应用已退后台，UI 层发不出通知。
    // 页面只读状态显示；服务在点「打开配对页」那一刻（应用在前台）启动。
    val notificationsAllowed = remember(notificationTick) {
        notificationsEnabledOverride?.invoke()
            ?: AdbPairingNotification.notificationsEnabled(context)
    }
    // 已直达输码步（无线调试早已开着）且页面在前台时，也把看门服务起来守着。
    LaunchedEffect(pairingProgress?.currentStep, notificationsAllowed) {
        if (pairingProgress?.currentStep == PairingStep.ENTER_CODE &&
            notificationsAllowed && !AdbPairingWatchdogService.isRunning
        ) {
            AdbPairingWatchdogService.start(context)
        }
    }

    // 跳转前先要通知权限：没授权先在应用内申请，给了才启动看门服务并跳设置；
    // 不给就人话说明，不静默跳走（跳走了通知也发不出来）。
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationTick++
        if (granted) {
            AdbPairingWatchdogService.start(context)
            (openPairingPage ?: { openDeveloperOptions(context) })()
        } else {
            message = "通知没开就收不到输码通知：开一下通知，再点「打开配对页」。"
        }
    }
    fun openPairing() {
        val allowed = notificationsEnabledOverride?.invoke()
            ?: AdbPairingNotification.notificationsEnabled(context)
        if (allowed) {
            AdbPairingWatchdogService.start(context)
            (openPairingPage ?: { openDeveloperOptions(context) })()
        } else if (requestNotificationPermission != null) {
            requestNotificationPermission { granted ->
                notificationTick++
                if (granted) {
                    AdbPairingWatchdogService.start(context)
                    (openPairingPage ?: { openDeveloperOptions(context) })()
                } else {
                    message = "通知没开就收不到输码通知：开一下通知，再点「打开配对页」。"
                }
            }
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
        else -> "还没配对——点一下授权，跟着引导输一次配对码就能用"
    }

    fun pairAndConnect() {
        // 第12轮兜底：自动发现没找到端口时，用户手填配对页上显示的端口也能配。
        val port = pairingPorts.firstOrNull()
            ?: manualPort.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: AdbPairingState.discoveredPort
            ?: return
        if (pairingCode.length != 6 || busy) return
        busy = true
        message = "正在配对…"
        scope.launch {
            val ok = runCatching {
                displayController.pair(port, pairingCode)
                displayController.connectHelper()
                val session = displayController.createSession(width = 540, height = 960, densityDpi = 420)
                virtualSession = session
                displayController.activatePhoneAgent()
            }.isSuccess
            busy = false
            pairingCode = ""
            if (ok) {
                message = "已就绪，可以直接派活"
                rePairing = false
                delay(900)
                onBack()
            } else {
                message = "没连上，再看一眼配对页是不是还开着，码有没有输错"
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
                if (message.isNotBlank()) Text(message, color = Mint, style = NestroTypeScale.secondary)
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
                                Text("去无线调试里点「使用配对码配对设备」，保持那个页面开着；下拉通知栏，Nestro 的通知里就能输六位码。通知没看到就用下面手动输码。", color = Muted, style = NestroTypeScale.secondary)
                                Button(
                                    onClick = { openPairing() },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                ) { Text("打开配对页") }
                            } else if (!notificationsAllowed) {
                                Text("通知没开，收不到配对通知：点一下去开，回来这里会自动发一条配对通知。", color = Muted, style = NestroTypeScale.secondary)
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
                            } else {
                                Text("配对页保持开着，下拉通知栏，在配对通知里输六位码就行。", color = Muted, style = NestroTypeScale.secondary)
                                TextButton(
                                    onClick = { AdbPairingWatchdogService.stop(context) },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("不用了，取消配对", color = Muted) }
                            }
                            // 第12轮兜底常驻：不管自动发现成没成、通知弹没弹，
                            // 回到软件里永远有手动输码入口，不许对着配对码干等。
                            TextButton(
                                onClick = { manualEntryExpanded = !manualEntryExpanded },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("通知没看到？在这里手动输码", color = Muted) }
                            if (manualEntryExpanded) {
                                Text("把设置和 Nestro 分屏并排，配对页保持开着，在这里输码；端口填配对页上显示的那个。", color = Muted, style = NestroTypeScale.secondary)
                                if (pairingPorts.isEmpty()) {
                                    OutlinedTextField(
                                        value = manualPort,
                                        onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                                        label = { Text("配对端口") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                OutlinedTextField(
                                    value = pairingCode,
                                    onValueChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                                    label = { Text("六位配对码") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = { pairAndConnect() },
                                    enabled = !busy && pairingCode.length == 6 && (pairingPorts.isNotEmpty() || (manualPort.toIntOrNull() ?: 0) in 1..65535),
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
    virtualSession?.let { PhoneAgentPreviewWindow(it) }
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
): PairingDeviceState = coroutineScope {
    val resolver = context.contentResolver
    val devOptionsEnabled = runCatching {
        Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }.getOrDefault(false)
    val wirelessDebugEnabled = runCatching {
        Settings.Global.getInt(resolver, "adb_wifi_enabled", 0) == 1
    }.getOrDefault(false)
    // 第12轮命门：看门服务守着时页面绝不再跑 NSD——旧实现页面每 5 秒并发两路
    // findPorts，与看门长驻发现抢 NSD 名额/解析锁，用户在设置页时页面协程仍在
    // 后台跑，发现被挤失败、输码通知发不出来。看门在跑就只读它发布的端口。
    val watchdogRunning = AdbPairingWatchdogService.isRunning
    val pairingPortsDeferred = async {
        if (watchdogRunning) listOfNotNull(AdbPairingState.discoveredPort)
        else runCatching { displayController.findPairingPorts(DETECT_TIMEOUT_MS) }.getOrDefault(emptyList())
    }
    val connectPortsDeferred = async {
        if (watchdogRunning) emptyList()
        else runCatching { displayController.findConnectionPorts(DETECT_TIMEOUT_MS) }.getOrDefault(emptyList())
    }
    val pairingPorts = pairingPortsDeferred.await()
    val connectPorts = connectPortsDeferred.await()
    val adbReachable = connectPorts.any { port ->
        runCatching { displayController.probeAdbConnect(port) }.getOrDefault(false)
    }
    PairingDeviceState(
        developerOptionsEnabled = devOptionsEnabled,
        wirelessDebuggingEnabled = wirelessDebugEnabled,
        pairingPorts = pairingPorts,
        connectPorts = connectPorts,
        adbReachable = adbReachable,
        helperConnected = displayController.helperConnected,
        environmentActive = PhoneAgentExecutionEnvironmentProvider.active != null,
    )
}

private const val DETECT_TIMEOUT_MS = 2_500L
