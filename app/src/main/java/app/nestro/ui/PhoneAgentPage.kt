package app.nestro.ui

import app.nestro.NestroApplication
import app.nestro.phone.PhoneAgentExecutionEnvironmentProvider
import app.nestro.phone.PhoneAgentGrantStore
import app.nestro.phone.PairingStep
import app.nestro.phone.openDeveloperOptions
import app.nestro.phone.resolvePairingProgress
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
            Text(title, color = if (current && !done) Ink else Muted, style = MaterialTheme.typography.titleSmall)
            if (done) Text("已完成", color = Mint, style = MaterialTheme.typography.labelSmall)
        }
        if (current && !done) {
            Text(description, color = Muted, style = MaterialTheme.typography.bodySmall)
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
 * 一键授权 → 自动跳开发者选项 → 引导开无线调试 → 应用内输一次六位码 → 自动连上并返回对话页。
 */
@Composable
internal fun PhoneAgentPage(context: Context, onBack: () -> Unit) {
    val prefs = remember { context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val app = remember { context.applicationContext as NestroApplication }
    val displayController = remember { app.mikaVirtualDisplayController }
    val helperBinder by displayController.helperState().collectAsState()
    val helperConnected = helperBinder != null
    var pairingPorts by remember { mutableStateOf(emptyList<Int>()) }
    var pairingCode by remember { mutableStateOf("") }
    var virtualSession by remember { mutableStateOf(displayController.currentSession()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var rePairing by remember { mutableStateOf(false) }
    var silentReconnectTried by remember { mutableStateOf(false) }

    // 第 6 轮口径：配对与环境两项事实决定可派活；授权由配对成功时系统自动发。
    val environmentActive = PhoneAgentExecutionEnvironmentProvider.active != null
    val ready = helperConnected && environmentActive
    val devOptionsOpened = prefs.getBoolean("phone_pairing_dev_options_opened", false)
    val pairingProgress = resolvePairingProgress(
        helperConnected = helperConnected,
        pairingPortsFound = pairingPorts.isNotEmpty(),
        devOptionsOpened = devOptionsOpened,
    )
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

    // 配对端口自动发现：引导流开着时一直找，找到就停，不用用户点按钮。
    LaunchedEffect(showFlow) {
        if (!showFlow) return@LaunchedEffect
        while (true) {
            val found = runCatching { displayController.findPairingPorts() }.getOrDefault(emptyList())
            if (found.isNotEmpty()) {
                pairingPorts = found
                return@LaunchedEffect
            }
            delay(5_000)
        }
    }

    val statusText = when {
        ready -> "已就绪，可以直接派活"
        helperConnected -> "助手已连上，正在准备虚拟屏…"
        else -> "还没配对——点一下授权，跟着引导输一次配对码就能用"
    }

    fun pairAndConnect() {
        val port = pairingPorts.firstOrNull() ?: return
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
        Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("手机控制", color = Ink, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("返回对话", color = Mint) }
        }
        Surface(color = Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前状态", color = Ink, style = MaterialTheme.typography.titleMedium)
                Text(statusText, color = if (ready) Mint else Muted, style = MaterialTheme.typography.bodySmall)
                if (message.isNotBlank()) Text(message, color = Mint, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (showFlow) {
            Surface(color = Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("授权并配对", color = Ink, style = MaterialTheme.typography.titleMedium)
                    Text("跟着点就行，最后输一次配对码；端口、重连、虚拟屏都由系统自动处理。", color = Muted, style = MaterialTheme.typography.bodySmall)
                    PairingStepRow(
                        done = pairingProgress.devOptionsDone,
                        current = pairingProgress.currentStep == PairingStep.DEV_OPTIONS,
                        title = "第 1 步：打开开发者选项",
                        description = "点一下按钮，系统会打开开发者选项；打开后按返回回到这里。",
                    ) {
                        Button(
                            onClick = {
                                openDeveloperOptions(context)
                                prefs.edit().putBoolean("phone_pairing_dev_options_opened", true).apply()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                        ) { Text("打开开发者选项") }
                    }
                    PairingStepRow(
                        done = pairingProgress.wirelessDebugDone,
                        current = pairingProgress.currentStep == PairingStep.WIRELESS_DEBUG,
                        title = "第 2 步：打开无线调试",
                        description = "在开发者选项里打开「无线调试」，再点「使用配对码配对设备」，保持那个页面开着——这边会自动找到它。",
                    ) {
                        Text("正在找配对页…", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    PairingStepRow(
                        done = pairingProgress.pairedDone,
                        current = pairingProgress.currentStep == PairingStep.ENTER_CODE,
                        title = "第 3 步：输一次六位配对码",
                        description = "系统配对页上显示的六位码，输在这里就行，端口不用你管。",
                    ) {
                        if (pairingPorts.isEmpty()) {
                            Text("还没找到配对页，确认无线调试里的配对页还开着。", color = Muted, style = MaterialTheme.typography.bodySmall)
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
                            enabled = !busy && pairingCode.length == 6 && pairingPorts.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                        ) { Text(if (busy) "正在配对…" else "配对并连接") }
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
