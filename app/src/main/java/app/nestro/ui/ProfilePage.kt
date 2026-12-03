package app.nestro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.nestro.data.ArtifactStore
import app.nestro.ui.theme.NestroTypeScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 改版第 c 步：资料页照设计图 03——浅灰底＋白色大圆角卡片，收纳助手相关的非对话功能：
 * 模型与用量、Agent、技能、应用、电话、电脑（虚拟屏）、自动化、文件，
 * 外加过渡期的最近对话/项目空间（抽屉「更多」组已撤到这里），一项不丢。
 * 第五轮补充五：资料页数据组按效果图补回记忆/自动备份/设置三行——只做入口行，
 * 点进设置里的对应页（记忆页、设置 › 记忆与备份、设置总页）；开关与管理本体仍在设置页，
 * 资料页不放。效果图顺序：自动化 / 记忆 / 它生成的文件 / 自动备份，设置单独成卡。
 * 第五轮 P2：分组小标题按效果图补回（模型/内容/数据，灰色小字）；单独的「名字」卡片已删——
 * 头卡就是名字入口，点它改名；改名入口在头卡，改完顶栏胶囊与抽屉同步变。
 * 计数全部取真数据（Agent/技能/自动化取内存态；文件数读产物库；应用数取已启用的 MCP 服务）；
 * 没有额度概念，不编「剩余百分比」——模型行只写当前模型名与已请求次数。
 * 资料卡头像显示当前形象（默认卡皮巴拉，用户在设置 › 虚拟形象里可换）。
 */
@Composable
internal fun ProfilePage(
    assistantName: String,
    mascot: String,
    modelSubtitle: String,
    expertCount: Int,
    skillCount: Int,
    connectedAppCount: Int,
    workflowCount: Int,
    projectId: String,
    onNavigate: (String) -> Unit,
    onRename: (String) -> Unit,
    // 改版第 f 步：用户上传的造型图优先于内置卡皮巴拉显示。
    customImage: ImageBitmap? = null,
) {
    val context = LocalContext.current
    var artifactCount by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(projectId) {
        artifactCount = withContext(Dispatchers.IO) {
            runCatching { ArtifactStore.list(context, projectId).size }.getOrNull()
        }
    }
    // 真机回归第 2 轮：改名入口放在资料页——点资料卡（头卡）弹改名框，改完即生效。
    // 第五轮 P2：单独的「名字」卡片已删（效果图 03 里没有，头卡已有点名入口），改名只走头卡。
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("给主助手改名") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("名字") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("rename-field")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = renameDraft.trim()
                    if (clean.isNotEmpty()) onRename(clean)
                    showRenameDialog = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("取消") }
            }
        )
    }
    Column(
        Modifier.fillMaxSize().background(Card2).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        // 资料卡：头像是当前形象（默认卡皮巴拉），点它改主助手的名字。
        // 第五轮 P2：头卡就是名字入口（原「名字」卡片已删）；Agent 页改走下面「内容」组的「Agent」行。
        Surface(
            onClick = {
                renameDraft = assistantName
                showRenameDialog = true
            },
            color = Card,
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "主助手资料" }
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                MascotAvatar(mascot = mascot, avatar = "✦", name = assistantName, size = 54.dp, customImage = customImage)
                Column(Modifier.weight(1f)) {
                    Text(
                        assistantName,
                        color = Ink,
                        style = NestroTypeScale.pageTitle
                    )
                    Text("你的主助手 · 本机运行", color = Muted, style = NestroTypeScale.secondary)
                }
                Text("›", color = Muted, style = MaterialTheme.typography.titleLarge)
            }
        }
        ProfileGroupLabel("模型")
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Psychology,
                title = "模型与用量",
                value = modelSubtitle,
                onClick = { onNavigate("models") }
            )
        }
        ProfileGroupLabel("内容")
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Person,
                title = "Agent",
                value = "$expertCount 位",
                onClick = { onNavigate("experts") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Extension,
                title = "技能",
                value = "$skillCount 个",
                onClick = { onNavigate("skills") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Apps,
                title = "应用",
                value = if (connectedAppCount > 0) "已连接 $connectedAppCount 个" else "尚未连接",
                onClick = { onNavigate("tools") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Call,
                title = "电话",
                value = "AI 语音通话",
                onClick = { onNavigate("voice") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Computer,
                title = "电脑（虚拟屏）",
                value = null,
                onClick = { onNavigate("phone-agent") }
            )
        }
        ProfileGroupLabel("数据")
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Schedule,
                title = "自动化",
                value = "$workflowCount 个",
                onClick = { onNavigate("workflows") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Storage,
                title = "记忆",
                value = null,
                onClick = { onNavigate("memory") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Folder,
                title = "它生成的文件",
                value = artifactCount?.let { "$it 个" },
                onClick = { onNavigate("artifacts") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Backup,
                title = "自动备份",
                value = null,
                onClick = { onNavigate("settings-backup") }
            )
        }
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Settings,
                title = "设置",
                value = null,
                onClick = { onNavigate("settings") }
            )
        }
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.History,
                title = "最近对话",
                value = null,
                onClick = { onNavigate("conversations") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.GridView,
                title = "项目空间",
                value = null,
                onClick = { onNavigate("spaces") }
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 资料页的灰色分组小标题（设计图 03：模型/内容/数据），与设置页 SettingsGroupLabel 同款式。 */
@Composable
private fun ProfileGroupLabel(text: String) {
    Text(
        text,
        color = Muted,
        style = NestroTypeScale.groupLabel,
        modifier = Modifier.padding(start = 4.dp)
    )
}

/** 资料页的白色大圆角卡片（第五轮第 7 项：效果图实测圆角约 12px，22dp 过圆）。 */
@Composable
private fun ProfileCard(content: @Composable () -> Unit) {
    Surface(
        color = Card,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
            content()
        }
    }
}

@Composable
private fun ProfileDivider() {
    HorizontalDivider(color = Line)
}

/** 资料页的一行：图标＋标题＋右值＋ chevron，整行可点。 */
@Composable
private fun ProfileRow(icon: ImageVector, title: String, value: String?, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Card, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Ink, modifier = Modifier.size(19.dp))
            Text(
                title,
                color = Ink,
                style = NestroTypeScale.rowTitle,
                modifier = Modifier.weight(1f)
            )
            if (value != null) {
                Text(value, color = Muted, style = NestroTypeScale.value)
            }
            Text("›", color = Muted, style = MaterialTheme.typography.titleLarge)
        }
    }
}
