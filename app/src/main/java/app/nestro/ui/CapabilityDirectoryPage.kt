package app.nestro.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.nestro.NestroApplication
import app.nestro.data.CapabilityAuditRecord
import app.nestro.data.CapabilityDescriptor
import app.nestro.data.CapabilityRegistryStore
import app.nestro.data.CapabilityToolAuditRecord
import app.nestro.ui.theme.NestroTypeScale

@Composable
fun CapabilityDirectoryPage(projectId: String, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE) }
    var status by remember { mutableStateOf("") }
    var capabilityRefresh by remember { mutableIntStateOf(0) }
    var registeredCapabilities by remember { mutableStateOf(emptyList<CapabilityDescriptor>()) }
    var grantedById by remember(projectId) { mutableStateOf(emptyMap<String, Boolean>()) }
    var capabilityAudit by remember { mutableStateOf(emptyList<CapabilityAuditRecord>()) }
    var toolAudit by remember { mutableStateOf(emptyList<CapabilityToolAuditRecord>()) }
    var showCapabilityAudit by remember { mutableStateOf(false) }
    var loaded by remember(projectId) { mutableStateOf(false) }
    val appRuntime = remember(context) { context.applicationContext as? NestroApplication }

    LaunchedEffect(projectId, capabilityRefresh) {
        appRuntime?.agentToolCatalog
        val list = CapabilityRegistryStore.list(prefs)
        registeredCapabilities = list
        grantedById = list.associate { it.id to CapabilityRegistryStore.isGranted(prefs, projectId, it.id) }
        capabilityAudit = CapabilityRegistryStore.recentAudit(prefs, projectId, 50)
        toolAudit = CapabilityRegistryStore.recentToolAudit(prefs, projectId, 50)
        loaded = true
    }

    SettingsPageScaffold(
        title = "统一能力授权",
        subtitle = "管理已注册工具在当前项目中的授权；关闭后即使模型选中该工具，也会在执行前被拦截。",
        scrollKey = "capabilities",
        contentReady = loaded,
        onBack = onBack
    ) {
        if (status.isNotBlank()) {
            AnimatedStatusText(status, color = ColorStop, style = NestroTypeScale.secondary)
        }
        if (registeredCapabilities.isEmpty()) {
            SettingsGroupCard {
                Text(
                    "当前还没有已注册的工具能力；打开聊天或对应模块后会自动登记。",
                    style = NestroTypeScale.secondary,
                    color = Muted,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
        registeredCapabilities.forEach { capability ->
            val granted = grantedById[capability.id]
                ?: CapabilityRegistryStore.isGranted(prefs, projectId, capability.id)
            SettingsGroupCard {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(capability.title, style = NestroTypeScale.rowTitle)
                        Text("${capability.category} · ${capability.source}", style = NestroTypeScale.groupLabel, color = Muted)
                        Text(capability.description, style = NestroTypeScale.secondary, color = Muted)
                        if (!capability.available) {
                            Text("当前不可用，暂时不能开关。", style = NestroTypeScale.groupLabel, color = Muted)
                        } else if (!capability.projectScoped) {
                            Text("全局能力，不按项目单独开关。", style = NestroTypeScale.groupLabel, color = Muted)
                        }
                    }
                    Switch(
                        checked = granted,
                        enabled = capability.available && capability.projectScoped,
                        modifier = Modifier.semantics { contentDescription = "能力开关 ${capability.id}" },
                        onCheckedChange = { enabled ->
                            runCatching { CapabilityRegistryStore.setGranted(prefs, projectId, capability.id, enabled) }
                                .onSuccess {
                                    status = ""
                                    grantedById = grantedById + (
                                        capability.id to CapabilityRegistryStore.isGranted(prefs, projectId, capability.id)
                                    )
                                    capabilityRefresh++
                                }
                                .onFailure { status = "能力授权更新失败：" + (it.message ?: "未知错误") }
                        }
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("项目授权与调用审计", style = NestroTypeScale.rowTitle, modifier = Modifier.weight(1f))
            TextButton(onClick = { showCapabilityAudit = !showCapabilityAudit }) {
                Text(if (showCapabilityAudit) "收起" else "查看")
            }
        }
        if (showCapabilityAudit) {
            SettingsGroupCard {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val dateFormat = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }
                    (capabilityAudit.take(20).map {
                        "${it.capabilityName} · ${it.action} · ${it.outcome} · ${dateFormat.format(java.util.Date(it.createdAt))}"
                    } + toolAudit.take(20).map {
                        "${it.serviceId}/${it.toolName} · ${it.action} · ${it.outcome} · ${dateFormat.format(java.util.Date(it.createdAt))}"
                    }).forEach { Text(it, style = NestroTypeScale.secondary, color = Muted) }
                    if (capabilityAudit.isEmpty() && toolAudit.isEmpty()) {
                        Text("当前项目暂无授权审计记录。", style = NestroTypeScale.secondary, color = Muted)
                    }
                }
            }
        }
    }
}
