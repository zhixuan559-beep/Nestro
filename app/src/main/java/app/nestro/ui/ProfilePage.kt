package app.nestro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.nestro.data.ExpertProfile
import app.nestro.ui.theme.NestroTypeScale

/**
 * 第十一轮第 6 项：资料页「头像 / 吉祥物形象 / 吉祥物大小」三行合并成
 * 「头像与吉祥物」一个入口；点击头卡头像或该行打开同一个弹窗，同页完成头像 Emoji
 * 编辑、形象切换与吉祥物大小选择（除上传/全屏外不关弹窗）。
 * 其余逻辑沿用：资料页仍参数化为某个 Agent，模型/参数/角色/简介/分组/挂载技能/
 * 启用照旧，全局功能只在设置栏。
 */
@Composable
internal fun ProfilePage(
    agentName: String,
    subtitle: String,
    isMainAssistant: Boolean,
    profile: ExpertProfile,
    rolePrompt: String,
    modelOptions: List<Pair<String, String>>,
    modelValueLabel: String,
    availableSkills: List<String>,
    disabledSkills: Set<String>,
    customImage: ImageBitmap?,
    onRename: (String) -> Unit,
    onProfileChange: (ExpertProfile) -> Unit,
    onRolePromptChange: (String) -> Unit,
    onUploadMascotImage: () -> Unit,
    onFullscreenMascot: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    // 当前打开的编辑器：rename/appearance/model/temperature/maxTokens/
    // role/description/group/skills，null = 没开。
    var editor by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var editorError by remember { mutableStateOf("") }
    var skillDraft by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun openEditor(key: String, initial: String = "") {
        draft = initial
        editorError = ""
        editor = key
    }

    val mascotLabel = when {
        profile.customMascotPath.isNotBlank() -> "已上传造型"
        profile.mascot == "capybara" -> "卡皮巴拉"
        else -> "无"
    }
    val currentMascotSize = MascotDisplaySize.fromStored(profile.mascotSize.ifBlank { null })

    when (editor) {
        "rename" -> ProfileTextEditorDialog(
            title = if (isMainAssistant) "给主助手改名" else "给 Agent 改名",
            label = "名字",
            draft = draft,
            testTag = "rename-field",
            onDraftChange = { draft = it },
            onDismiss = { editor = null },
            onSave = {
                val clean = draft.trim()
                if (clean.isNotEmpty()) onRename(clean)
                editor = null
            }
        )
        "appearance" -> AlertDialog(
            onDismissRequest = { editor = null },
            title = { Text("头像与吉祥物") },
            text = {
                Column(
                    Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(8) },
                        label = { Text("头像 Emoji") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = {
                            val clean = draft.trim().ifBlank { "✦" }
                            onProfileChange(profile.copy(avatar = clean))
                            draft = clean
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("保存") }

                    if (profile.mascot.isNotBlank() || profile.customMascotPath.isNotBlank()) {
                        Text(
                            "现在显示的是吉祥物，头像 Emoji 在形象选「无」时才露出来。",
                            color = Muted,
                            style = NestroTypeScale.secondary
                        )
                    }
                    ProfileGroupLabel("形象")

                    ProfileChoiceRow(
                        title = "卡皮巴拉",
                        subtitle = "毛绒拟真 3D，默认形象",
                        selected = profile.customMascotPath.isBlank() && profile.mascot == "capybara"
                    ) {
                        onProfileChange(profile.copy(mascot = "capybara", customMascotPath = ""))
                    }
                    ProfileChoiceRow(
                        title = "无（只用头像）",
                        subtitle = "顶栏只显示头像，不显示吉祥物",
                        selected = profile.customMascotPath.isBlank() && profile.mascot.isBlank()
                    ) {
                        onProfileChange(profile.copy(mascot = "", customMascotPath = ""))
                    }
                    ProfileChoiceRow(
                        title = "上传自己的造型图",
                        subtitle = "用你自己的图当形象，享受同套状态动作；只存本机",
                        selected = profile.customMascotPath.isNotBlank()
                    ) {
                        editor = null
                        onUploadMascotImage()
                    }
                    if (profile.customMascotPath.isNotBlank()) {
                        ProfileChoiceRow(
                            title = "清除造型图",
                            subtitle = "回到卡皮巴拉",
                            selected = false
                        ) {
                            onProfileChange(profile.copy(mascot = "capybara", customMascotPath = ""))
                        }
                    }
                    ProfileChoiceRow(
                        title = "全屏看看",
                        subtitle = "把虚拟形象放大到全屏，点按任意处关闭",
                        selected = false
                    ) {
                        editor = null
                        onFullscreenMascot()
                    }

                    ProfileGroupLabel("大小")

                    MascotDisplaySize.values().forEach { option ->
                        ProfileChoiceRow(
                            title = option.title,
                            subtitle = option.description,
                            selected = currentMascotSize == option
                        ) {
                            onProfileChange(profile.copy(mascotSize = option.key))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { editor = null }) { Text("完成") } }
        )
        "model" -> AlertDialog(
            onDismissRequest = { editor = null },
            title = { Text("该 Agent 的模型") },
            text = {
                Column(
                    Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ProfileChoiceRow(
                        title = "跟随全局",
                        subtitle = "用设置 › 模型里的当前模型",
                        selected = profile.modelProfileId.isBlank()
                    ) {
                        onProfileChange(profile.copy(modelProfileId = ""))
                        editor = null
                    }
                    if (modelOptions.isEmpty()) {
                        Text(
                            "还没配置模型，先去设置 › 模型里配好，这里就能选了。",
                            color = Muted,
                            style = NestroTypeScale.secondary
                        )
                    }
                    modelOptions.forEach { (id, label) ->
                        ProfileChoiceRow(
                            title = label,
                            subtitle = "只给这个 Agent 用",
                            selected = profile.modelProfileId == id
                        ) {
                            onProfileChange(profile.copy(modelProfileId = id))
                            editor = null
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { editor = null }) { Text("取消") } }
        )
        "temperature" -> ProfileTextEditorDialog(
            title = "Temperature",
            label = "Temperature（留空使用模型默认）",
            draft = draft,
            keyboardType = KeyboardType.Decimal,
            onDraftChange = { draft = it.take(8) },
            onDismiss = { editor = null },
            error = editorError,
            onSave = {
                val parsed = draft.trim().takeIf { it.isNotBlank() }?.toDoubleOrNull()
                if (draft.isBlank() || (parsed != null && parsed in 0.0..2.0)) {
                    onProfileChange(profile.copy(temperature = parsed))
                    editor = null
                } else {
                    // 第十一轮第 7 项：非法输入明说，不许静默关弹窗假装存了。
                    editorError = "填 0 到 2 之间的数，或留空用模型默认"
                }
            }
        )
        "maxTokens" -> ProfileTextEditorDialog(
            title = "最大输出 Token",
            label = "最大输出 Token（留空使用模型默认）",
            draft = draft,
            keyboardType = KeyboardType.Number,
            onDraftChange = { draft = it.filter(Char::isDigit).take(5) },
            onDismiss = { editor = null },
            error = editorError,
            onSave = {
                val parsed = draft.trim().takeIf { it.isNotBlank() }?.toIntOrNull()
                if (draft.isBlank() || (parsed != null && parsed in 1..32768)) {
                    onProfileChange(profile.copy(maxTokens = parsed))
                    editor = null
                } else {
                    editorError = "填 1 到 32768 之间的整数，或留空用模型默认"
                }
            }
        )
        "role" -> ProfileTextEditorDialog(
            title = "角色与工作要求",
            label = "Agent 角色与工作要求",
            draft = draft,
            minLines = 4,
            onDraftChange = { draft = it },
            onDismiss = { editor = null },
            onSave = {
                onRolePromptChange(draft.trim())
                editor = null
            }
        )
        "description" -> ProfileTextEditorDialog(
            title = "简介",
            label = "Agent 简介",
            draft = draft,
            minLines = 2,
            onDraftChange = { draft = it.take(300) },
            onDismiss = { editor = null },
            onSave = {
                onProfileChange(profile.copy(description = draft.trim()))
                editor = null
            }
        )
        "group" -> ProfileTextEditorDialog(
            title = "分组",
            label = "分组",
            draft = draft,
            onDraftChange = { draft = it.take(30) },
            onDismiss = { editor = null },
            onSave = {
                onProfileChange(profile.copy(group = draft.trim().ifBlank { "默认" }))
                editor = null
            }
        )
        "skills" -> AlertDialog(
            onDismissRequest = { editor = null },
            title = { Text("挂载技能") },
            text = {
                Column(
                    Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("仅启用技能可新挂载", color = Muted, style = NestroTypeScale.secondary)
                    if (availableSkills.isEmpty()) {
                        Text("还没有技能，先去设置 › Agent 与能力 › 技能里建。", color = Muted, style = NestroTypeScale.secondary)
                    }
                    availableSkills.forEach { skillName ->
                        val attached = skillName in skillDraft
                        val disabled = skillName in disabledSkills
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = attached,
                                enabled = !disabled || attached,
                                onCheckedChange = { checked ->
                                    skillDraft = if (checked) skillDraft + skillName else skillDraft - skillName
                                }
                            )
                            Text(
                                skillName + if (disabled) "（已停用，执行时跳过）" else "",
                                color = if (disabled) Muted else Ink
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onProfileChange(profile.copy(skillNames = skillDraft.toList()))
                    editor = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editor = null }) { Text("取消") } }
        )
    }

    val scrollState = rememberPreservedScrollState("profile")

    Column(
        Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        if (onBack != null) {
            TextButton(onClick = onBack) { Text("‹ 返回", color = Mint) }
        }
        // 头卡：点名字区域改这个 Agent 的名字；点头像打开头像与吉祥物。
        Surface(
            onClick = { openEditor("rename", agentName) },
            color = Card,
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = if (isMainAssistant) "主助手资料" else "$agentName 资料"
            }
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    onClick = { openEditor("appearance", profile.avatar) },
                    color = Card,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.size(54.dp).semantics {
                        contentDescription = "头像与吉祥物"
                    }
                ) {
                    MascotAvatar(
                        mascot = profile.mascot,
                        avatar = profile.avatar,
                        name = agentName,
                        size = 54.dp,
                        customImage = customImage
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(agentName, color = Ink, style = NestroTypeScale.pageTitle)
                    Text(subtitle, color = Muted, style = NestroTypeScale.secondary)
                }
                Text("›", color = Muted, style = NestroTypeScale.pageTitle)
            }
        }
        ProfileGroupLabel("形象")
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Pets,
                title = "头像与吉祥物",
                value = "$mascotLabel · ${currentMascotSize.title}",
                onClick = { openEditor("appearance", profile.avatar) }
            )
        }
        ProfileGroupLabel("模型")
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Psychology,
                title = "该 Agent 的模型",
                value = modelValueLabel,
                onClick = { openEditor("model") }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Tune,
                title = "Temperature",
                value = profile.temperature?.toString() ?: "模型默认",
                onClick = { openEditor("temperature", profile.temperature?.toString().orEmpty()) }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Tune,
                title = "最大输出 Token",
                value = profile.maxTokens?.toString() ?: "模型默认",
                onClick = { openEditor("maxTokens", profile.maxTokens?.toString().orEmpty()) }
            )
        }
        ProfileGroupLabel("工作方式")
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Description,
                title = "角色与工作要求",
                value = if (rolePrompt.isBlank()) "未设置" else "已设置",
                onClick = { openEditor("role", rolePrompt) }
            )
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Description,
                title = "简介",
                value = profile.description.ifBlank { "未设置" },
                onClick = { openEditor("description", profile.description) }
            )
            // 第十一轮第 7 项：主助手没有「分组」与「启用」语义（分组只给自建 Agent 归类、
            // 主助手停不掉），摆出来就是假功能——主助手资料页撤下这两行。
            if (!isMainAssistant) {
                ProfileDivider()
                ProfileRow(
                    icon = Icons.Outlined.Group,
                    title = "分组",
                    value = profile.group,
                    onClick = { openEditor("group", profile.group) }
                )
            }
            ProfileDivider()
            ProfileRow(
                icon = Icons.Outlined.Extension,
                title = "挂载技能",
                value = "${profile.skillNames.size} 个",
                onClick = {
                    skillDraft = profile.skillNames.toSet()
                    openEditor("skills")
                }
            )
            if (!isMainAssistant) {
            ProfileDivider()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Icon(Icons.Outlined.Person, contentDescription = null, tint = Ink, modifier = Modifier.size(19.dp))
                Text("启用", color = Ink, style = NestroTypeScale.rowTitle, modifier = Modifier.weight(1f))
                Switch(
                    checked = profile.enabled,
                    onCheckedChange = { onProfileChange(profile.copy(enabled = it)) },
                    modifier = Modifier.semantics { contentDescription = "启用开关" }
                )
            }
            }
        }
        // 唯一保留的全局入口行：全局功能都在设置栏。
        ProfileCard {
            ProfileRow(
                icon = Icons.Outlined.Settings,
                title = "设置",
                value = null,
                onClick = onOpenSettings
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 资料页行编辑器的单文本框弹窗（改名/参数/角色/简介/分组共用）。 */
@Composable
private fun ProfileTextEditorDialog(
    title: String,
    label: String,
    draft: String,
    onDraftChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    testTag: String? = null,
    error: String = "",
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                label = { Text(label) },
                singleLine = minLines == 1,
                minLines = minLines,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth().then(
                    if (testTag != null) Modifier.testTag(testTag) else Modifier
                )
            )
            if (error.isNotBlank()) Text(error, color = ColorStop, style = NestroTypeScale.secondary)
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 编辑器里的选项行：标题＋说明＋已选标记，整行可点。 */
@Composable
private fun ProfileChoiceRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, color = if (selected) Card2 else Card, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, style = NestroTypeScale.rowTitle)
                Text(subtitle, color = Muted, style = NestroTypeScale.secondary)
            }
            if (selected) Text("已选", color = Mint, style = NestroTypeScale.value)
        }
    }
}

/** 资料页的灰色分组小标题（形象/模型/工作方式），与设置页 SettingsGroupLabel 同款式。 */
@Composable
private fun ProfileGroupLabel(text: String) {
    Text(
        text,
        color = Muted,
        style = NestroTypeScale.groupLabel,
        modifier = Modifier.padding(start = 4.dp)
    )
}

/** 资料页的白色大圆角卡片。 */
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
                Text(value, color = Muted, style = NestroTypeScale.value, maxLines = 1)
            }
            Text("›", color = Muted, style = NestroTypeScale.pageTitle)
        }
    }
}
