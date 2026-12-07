package app.nestro.mcp

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nestro.NestroApplication
import app.nestro.agent.AgentTaskState
import app.nestro.agent.AgentTaskStatus
import app.nestro.data.CapabilityRegistryStore
import app.nestro.ui.Bg
import app.nestro.ui.ColorStop
import app.nestro.ui.Ink
import app.nestro.ui.Mint
import app.nestro.ui.Muted
import app.nestro.ui.SettingsGroupCard
import app.nestro.ui.SettingsGroupDivider
import app.nestro.ui.SettingsGroupLabel
import app.nestro.ui.SettingsPageScaffold
import app.nestro.ui.SettingsValueRow
import app.nestro.ui.theme.NestroTypeScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@Composable
fun McpToolCenterPage(
    app: NestroApplication,
    projectId: String = "default",
    onBack: (() -> Unit)? = null
) {
    val repository = remember(app) { app.mcpToolCenterRepository }
    val service = remember(app) { app.mcpToolCenterService }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE) }

    var servers by remember { mutableStateOf(repository.listServers()) }
    var tools by remember { mutableStateOf(repository.listTools()) }
    var audits by remember { mutableStateOf(repository.listAudits()) }
    var recoverableTasks by remember { mutableStateOf(emptyList<AgentTaskState>()) }
    var connectionStates by remember {
        mutableStateOf(McpConnectionStateMachine.initialStates(servers, tools))
    }

    var serverName by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var bearerToken by remember { mutableStateOf("") }
    var addAdvancedExpanded by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }

    var credentialDrafts by remember { mutableStateOf(emptyMap<String, String>()) }
    var toolSearch by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf("") }
    var actionStatus by remember { mutableStateOf("") }
    var busyServerId by remember { mutableStateOf<String?>(null) }
    var selectedTool by remember { mutableStateOf<McpToolDescriptor?>(null) }
    var argumentsJson by remember { mutableStateOf("{}") }
    var deleteServer by remember { mutableStateOf<McpServerRecord?>(null) }
    var projectGrantRefresh by remember { mutableIntStateOf(0) }

    fun reload(syncStates: Boolean = true) {
        val nextServers = repository.listServers()
        val nextTools = repository.listTools()
        servers = nextServers
        tools = nextTools
        audits = repository.listAudits()
        if (syncStates) {
            val toolCounts = nextTools.groupingBy { it.serverId }.eachCount()
            connectionStates = nextServers.associate { server ->
                val current = connectionStates[server.id]
                val count = toolCounts[server.id] ?: 0
                val mapped = when {
                    current?.status == McpConnectionStatus.CONNECTING -> current
                    server.enabled && count > 0 -> McpServerConnectionState(McpConnectionStatus.CONNECTED, toolCount = count)
                    current?.status == McpConnectionStatus.FAILED -> current.copy(toolCount = count)
                    else -> McpServerConnectionState(McpConnectionStatus.DISCONNECTED, toolCount = count)
                }
                server.id to mapped
            }
        }
    }

    fun connectServer(serverId: String) {
        if (busyServerId != null) return
        actionError = ""
        busyServerId = serverId
        connectionStates = McpConnectionStateMachine.onConnecting(connectionStates, serverId)
        scope.launch {
            try {
                val found = service.connect(serverId)
                connectionStates = McpConnectionStateMachine.onConnected(connectionStates, serverId, found.size)
                reload(syncStates = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = McpErrorMapper.humanize(error)
                connectionStates = McpConnectionStateMachine.onFailed(connectionStates, serverId, reason)
                reload(syncStates = false)
            } finally {
                busyServerId = null
            }
        }
    }

    LaunchedEffect(Unit) {
        reload()
    }

    LaunchedEffect(app, advancedExpanded) {
        if (!advancedExpanded) return@LaunchedEffect
        while (true) {
            recoverableTasks = withContext(Dispatchers.IO) {
                app.agentTaskCoordinator.recoverableTasks().filter {
                    it.kind == "mcp_tool" &&
                        it.status in setOf(
                            AgentTaskStatus.WAITING_FOR_USER,
                            AgentTaskStatus.WAITING_FOR_TASK,
                            AgentTaskStatus.PAUSED
                        )
                }
            }
            delay(1_500)
        }
    }

    val enabledServerIds = remember(servers) { servers.filter { it.enabled }.map { it.id }.toSet() }
    val projectGrantStates = remember(tools, projectId, projectGrantRefresh) {
        tools.associate { tool ->
            tool.id to CapabilityRegistryStore.isToolGranted(
                prefs, projectId, tool.serverId, tool.name, defaultGranted = tool.granted
            )
        }
    }

    val endpointValidation = remember(endpoint) {
        if (endpoint.isBlank()) null else McpEndpointPolicy.validate(endpoint.trim())
    }

    SettingsPageScaffold(
        title = "MCP 工具中心",
        subtitle = "填写名称和 HTTPS 地址，一键连接远程 MCP 服务。",
        scrollKey = "mcp",
        onBack = onBack
    ) {
        if (actionError.isNotBlank()) {
            SettingsGroupCard {
                Text(
                    actionError,
                    color = ColorStop,
                    style = NestroTypeScale.secondary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
        if (actionStatus.isNotBlank()) {
            SettingsGroupCard {
                Text(
                    actionStatus,
                    color = Ink,
                    style = NestroTypeScale.secondary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }

        SettingsGroupLabel("添加服务")
        SettingsGroupCard {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = serverName,
                    onValueChange = { serverName = it.take(80); actionError = "" },
                    label = { Text("名称") },
                    placeholder = { Text("例如：文档助手") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it.take(2048); actionError = "" },
                    label = { Text("地址（URL）") },
                    placeholder = { Text("https://example.com/mcp") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (endpointValidation != null) {
                    Text(
                        McpErrorMapper.humanizeMessage(endpointValidation),
                        color = ColorStop,
                        style = NestroTypeScale.secondary
                    )
                }
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { addAdvancedExpanded = !addAdvancedExpanded }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("高级选项", color = Muted, style = NestroTypeScale.secondary)
                    Text(if (addAdvancedExpanded) "收起 ▴" else "展开 ▾", color = Muted, style = NestroTypeScale.value)
                }
                if (addAdvancedExpanded) {
                    OutlinedTextField(
                        value = bearerToken,
                        onValueChange = { bearerToken = it },
                        label = { Text("Bearer Token（可选）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
                Button(
                    enabled = busyServerId == null &&
                        serverName.isNotBlank() &&
                        endpoint.isNotBlank() &&
                        endpointValidation == null,
                    onClick = {
                        val id = UUID.randomUUID().toString()
                        val name = serverName.trim()
                        val url = endpoint.trim()
                        val token = bearerToken.trim()
                        actionError = ""
                        busyServerId = id
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching {
                                    repository.saveServer(McpServerRecord(id, name, url, enabled = false))
                                    if (token.isNotBlank()) repository.saveCredential(id, token)
                                }
                            }
                            if (saved.isFailure) {
                                runCatching { withContext(Dispatchers.IO) { repository.deleteServer(id) } }
                                actionError = McpErrorMapper.humanize(saved.exceptionOrNull() ?: IllegalStateException("保存失败"))
                                busyServerId = null
                                reload(syncStates = false)
                                return@launch
                            }
                            serverName = ""
                            endpoint = ""
                            bearerToken = ""
                            reload(syncStates = false)
                            connectionStates = McpConnectionStateMachine.onConnecting(connectionStates, id)
                            try {
                                val found = service.connect(id)
                                connectionStates = McpConnectionStateMachine.onConnected(connectionStates, id, found.size)
                                reload(syncStates = false)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                val reason = McpErrorMapper.humanize(error)
                                connectionStates = McpConnectionStateMachine.onFailed(connectionStates, id, reason)
                                reload(syncStates = false)
                            } finally {
                                busyServerId = null
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg)
                ) {
                    Text(if (busyServerId != null) "连接中…" else "一键连接")
                }
            }
        }

        SettingsGroupLabel("已添加的服务（${servers.size}）")
        if (servers.isEmpty()) {
            SettingsGroupCard {
                Text(
                    "还没有添加 MCP 服务。",
                    color = Muted,
                    style = NestroTypeScale.secondary,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            servers.forEach { server ->
                val serverTools = tools.filter { it.serverId == server.id }
                val state = connectionStates[server.id] ?: if (server.enabled && serverTools.isNotEmpty()) {
                    McpServerConnectionState(McpConnectionStatus.CONNECTED, toolCount = serverTools.size)
                } else {
                    McpServerConnectionState(McpConnectionStatus.DISCONNECTED, toolCount = serverTools.size)
                }
                val isConnecting = state.status == McpConnectionStatus.CONNECTING
                val isConnected = state.status == McpConnectionStatus.CONNECTED && server.enabled

                SettingsGroupCard {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(server.name, color = Ink, style = NestroTypeScale.rowTitle)
                        Text(
                            server.endpoint,
                            color = Muted,
                            style = NestroTypeScale.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            state.displayText(),
                            color = when (state.status) {
                                McpConnectionStatus.FAILED -> ColorStop
                                McpConnectionStatus.CONNECTED -> Ink
                                else -> Muted
                            },
                            style = NestroTypeScale.secondary
                        )
                        if (isConnecting) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isConnected) {
                                OutlinedButton(
                                    enabled = busyServerId == null,
                                    onClick = {
                                        actionError = ""
                                        busyServerId = server.id
                                        scope.launch {
                                            try {
                                                withContext(Dispatchers.IO) { service.disconnect(server.id) }
                                                connectionStates = McpConnectionStateMachine.onDisconnected(connectionStates, server.id)
                                                reload(syncStates = false)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (error: Exception) {
                                                actionError = McpErrorMapper.humanize(error)
                                            } finally {
                                                busyServerId = null
                                            }
                                        }
                                    }
                                ) { Text("断开") }
                            } else {
                                Button(
                                    enabled = busyServerId == null,
                                    onClick = { connectServer(server.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg)
                                ) { Text(if (isConnecting) "连接中…" else "连接") }
                            }
                            TextButton(
                                enabled = busyServerId == null,
                                onClick = { deleteServer = server }
                            ) { Text("删除", color = ColorStop) }
                        }
                        if (isConnected) {
                            SettingsGroupDivider()
                            if (serverTools.isEmpty()) {
                                Text("已连接，服务端暂无工具。", color = Muted, style = NestroTypeScale.secondary)
                            } else {
                                Text(
                                    "工具（${serverTools.size}）：" +
                                        serverTools.take(12).joinToString("、") { it.name } +
                                        if (serverTools.size > 12) " 等 ${serverTools.size} 个" else "",
                                    color = Muted,
                                    style = NestroTypeScale.secondary
                                )
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("允许在对话中使用", color = Ink, style = NestroTypeScale.secondary)
                                    Switch(
                                        checked = serverTools.all { it.granted },
                                        enabled = busyServerId == null,
                                        onCheckedChange = { grantAll ->
                                            actionError = ""
                                            busyServerId = server.id
                                            scope.launch {
                                                try {
                                                    withContext(Dispatchers.IO) {
                                                        serverTools.forEach { tool ->
                                                            if (tool.granted != grantAll) {
                                                                service.setToolGrantedWithRecovery(tool.id, grantAll)
                                                            }
                                                        }
                                                    }
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    actionError = McpErrorMapper.humanize(error)
                                                } finally {
                                                    busyServerId = null
                                                    reload(syncStates = false)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SettingsGroupCard {
            SettingsValueRow(
                title = "高级",
                subtitle = "凭据、工具授权、调用预览与记录",
                value = if (advancedExpanded) "收起" else "展开",
                onClick = { advancedExpanded = !advancedExpanded }
            )
            if (advancedExpanded) {
                SettingsGroupDivider()
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("服务凭据", color = Ink, style = NestroTypeScale.rowTitle)
                    if (servers.isEmpty()) {
                        Text("暂无已添加的服务。", color = Muted, style = NestroTypeScale.secondary)
                    } else {
                        servers.forEach { server ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "${server.name} · ${if (repository.hasCredential(server.id)) "已配置 Token" else "未配置 Token"}",
                                    color = Ink,
                                    style = NestroTypeScale.secondary
                                )
                                OutlinedTextField(
                                    value = credentialDrafts[server.id].orEmpty(),
                                    onValueChange = { credentialDrafts = credentialDrafts + (server.id to it) },
                                    label = { Text("更新 Bearer Token") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        enabled = busyServerId == null && credentialDrafts[server.id].orEmpty().isNotBlank(),
                                        onClick = {
                                            val token = credentialDrafts[server.id].orEmpty().trim()
                                            scope.launch {
                                                runCatching { withContext(Dispatchers.IO) { repository.saveCredential(server.id, token) } }
                                                    .onSuccess {
                                                        credentialDrafts = credentialDrafts - server.id
                                                        reload(syncStates = false)
                                                    }
                                                    .onFailure { actionError = McpErrorMapper.humanize(it) }
                                            }
                                        }
                                    ) { Text("保存凭据", color = Mint) }
                                    if (repository.hasCredential(server.id)) {
                                        TextButton(
                                            enabled = busyServerId == null,
                                            onClick = {
                                                scope.launch {
                                                    runCatching { withContext(Dispatchers.IO) { repository.clearCredential(server.id) } }
                                                        .onSuccess { reload(syncStates = false) }
                                                        .onFailure { actionError = McpErrorMapper.humanize(it) }
                                                }
                                            }
                                        ) { Text("清除凭据", color = ColorStop) }
                                    }
                                }
                            }
                            SettingsGroupDivider()
                        }
                    }

                    Text("工具授权与调用（${tools.size}）", color = Ink, style = NestroTypeScale.rowTitle)
                    OutlinedTextField(
                        value = toolSearch,
                        onValueChange = { toolSearch = it },
                        label = { Text("搜索工具名称或服务") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    val visibleTools = tools.filter {
                        toolSearch.isBlank() || it.name.contains(toolSearch, true) ||
                            it.description.contains(toolSearch, true) || it.serverName.contains(toolSearch, true)
                    }
                    if (visibleTools.isEmpty()) {
                        Text("暂无已发现的工具。", color = Muted, style = NestroTypeScale.secondary)
                    } else {
                        visibleTools.forEach { tool ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(tool.name, color = Ink, style = NestroTypeScale.rowTitle)
                                        Text(
                                            tool.serverName + " · " + if (tool.readOnlyHint) "只读" else "写入/外部操作",
                                            color = Muted,
                                            style = NestroTypeScale.groupLabel
                                        )
                                    }
                                    Switch(
                                        checked = tool.granted,
                                        enabled = busyServerId == null && (tool.granted || tool.serverId in enabledServerIds),
                                        onCheckedChange = { enabled ->
                                            scope.launch {
                                                runCatching {
                                                    withContext(Dispatchers.IO) { service.setToolGrantedWithRecovery(tool.id, enabled) }
                                                }.onFailure { actionError = McpErrorMapper.humanize(it) }
                                                reload(syncStates = false)
                                            }
                                        }
                                    )
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("当前项目可用", color = Muted, style = NestroTypeScale.secondary)
                                    Switch(
                                        checked = projectGrantStates[tool.id] == true,
                                        enabled = tool.granted,
                                        onCheckedChange = { enabled ->
                                            runCatching {
                                                CapabilityRegistryStore.setToolGranted(prefs, projectId, tool.serverId, tool.name, enabled)
                                            }.onSuccess { projectGrantRefresh++ }
                                                .onFailure { actionError = McpErrorMapper.humanize(it) }
                                        }
                                    )
                                }
                                OutlinedButton(
                                    enabled = tool.granted && busyServerId == null,
                                    onClick = { selectedTool = tool; argumentsJson = "{}" },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("调用预览") }
                            }
                            SettingsGroupDivider()
                        }
                    }

                    if (recoverableTasks.isNotEmpty()) {
                        Text("待恢复调用（${recoverableTasks.size}）", color = Ink, style = NestroTypeScale.rowTitle)
                        recoverableTasks.forEach { task ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(task.title.ifBlank { task.capabilityId }, color = Ink, style = NestroTypeScale.rowTitle)
                                Text(
                                    if (task.status == AgentTaskStatus.WAITING_FOR_USER) "等待用户审批"
                                    else "任务状态：${task.status}",
                                    color = Muted,
                                    style = NestroTypeScale.secondary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        enabled = busyServerId == null,
                                        onClick = {
                                            scope.launch {
                                                runCatching { service.resume(task.taskId) }
                                                    .onFailure { actionError = McpErrorMapper.humanize(it) }
                                                reload(syncStates = false)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg)
                                    ) { Text("恢复审批") }
                                    OutlinedButton(
                                        enabled = busyServerId == null,
                                        onClick = {
                                            scope.launch {
                                                runCatching {
                                                    withContext(Dispatchers.IO) { service.cancelPending(task.taskId) }
                                                }.onFailure { actionError = McpErrorMapper.humanize(it) }
                                                reload(syncStates = false)
                                            }
                                        }
                                    ) { Text("终止任务") }
                                }
                            }
                            SettingsGroupDivider()
                        }
                    }

                    Text("最近调用记录（${audits.size}）", color = Ink, style = NestroTypeScale.rowTitle)
                    if (audits.isEmpty()) {
                        Text("暂无调用记录。", color = Muted, style = NestroTypeScale.secondary)
                    } else {
                        audits.take(20).forEach { audit ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text("${audit.serverName} · ${audit.toolName}", color = Ink, style = NestroTypeScale.secondary)
                                    Text(
                                        DateFormat.getDateTimeInstance().format(Date(audit.createdAt)),
                                        color = Muted,
                                        style = NestroTypeScale.groupLabel
                                    )
                                }
                                Text(
                                    if (audit.succeeded) "成功" else "失败",
                                    color = if (audit.succeeded) Ink else ColorStop,
                                    style = NestroTypeScale.groupLabel
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedTool?.let { tool ->
        val validation = McpToolArgumentValidator.validate(tool.inputSchemaJson, argumentsJson)
        AlertDialog(
            onDismissRequest = { selectedTool = null },
            title = { Text("调用前预览：${tool.name}") },
            text = {
                Column(
                    Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("服务：${tool.serverName}", style = NestroTypeScale.secondary)
                    if (tool.description.isNotBlank()) Text(tool.description, style = NestroTypeScale.secondary)
                    Text("参数 Schema", style = NestroTypeScale.value)
                    Text(tool.inputSchemaJson.take(4_000), style = NestroTypeScale.secondary)
                    OutlinedTextField(
                        value = argumentsJson,
                        onValueChange = { argumentsJson = it },
                        label = { Text("本次调用参数 JSON") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        maxLines = 10
                    )
                    if (validation != null) {
                        Text(validation, color = ColorStop, style = NestroTypeScale.secondary)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = validation == null && busyServerId == null,
                    onClick = {
                        val id = tool.id
                        val args = argumentsJson
                        selectedTool = null
                        busyServerId = tool.serverId
                        scope.launch {
                            try {
                                val value = service.invoke(id, args)
                                if (!value.success) {
                                    actionError = McpErrorMapper.humanizeMessage(value.error)
                                } else {
                                    actionError = ""
                                    actionStatus = "调用完成：" + value.output.take(600)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                actionError = McpErrorMapper.humanize(error)
                            } finally {
                                busyServerId = null
                                reload(syncStates = false)
                            }
                        }
                    }
                ) { Text("确认并调用") }
            },
            dismissButton = { TextButton(onClick = { selectedTool = null }) { Text("取消") } }
        )
    }

    deleteServer?.let { server ->
        AlertDialog(
            onDismissRequest = { deleteServer = null },
            title = { Text("删除 MCP 服务？") },
            text = {
                Text("删除“${server.name}”会同时删除其工具目录、授权状态和本地加密凭据。此操作不可撤销。")
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = server.id
                    deleteServer = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { service.deleteServerWithRecovery(id) }
                            connectionStates = connectionStates - id
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            actionError = McpErrorMapper.humanize(error)
                        } finally {
                            reload(syncStates = false)
                        }
                    }
                }) { Text("确认删除", color = ColorStop) }
            },
            dismissButton = { TextButton(onClick = { deleteServer = null }) { Text("取消") } }
        )
    }
}
