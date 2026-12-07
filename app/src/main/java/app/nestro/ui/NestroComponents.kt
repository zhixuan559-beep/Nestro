package app.nestro.ui

import app.nestro.R
import app.nestro.data.ChatMessage
import app.nestro.data.ExpertProfile
import app.nestro.data.VoiceMessageMarker
import app.nestro.data.VoiceMessageState
import app.nestro.ui.theme.NestroTypeScale
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
internal fun AnimatedStatusText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    style: TextStyle = NestroTypeScale.secondary,
    maxLines: Int = Int.MAX_VALUE
) {
    Crossfade(
        targetState = text,
        animationSpec = tween(NestroMotion.FAST),
        label = "status-text-transition"
    ) { currentText ->
        if (currentText.isNotBlank()) {
            Text(currentText, modifier = modifier, color = color, style = style, maxLines = maxLines)
        }
    }
}

private val VIDEO_MARKER_REGEX = Regex("""\[NESTRO_VIDEO_ASSET:([A-Fa-f0-9-]{36})\]""")
private const val SETUP_MARKER = "[NESTRO_MEDIA_PROVIDER_SETUP]"

@Composable
internal fun MessageBubble(message: ChatMessage, onEdit: (() -> Unit)? = null, onRetry: (() -> Unit)? = null, onOpenVideo: ((String) -> Unit)? = null, onOpenMediaSetup: (() -> Unit)? = null, onPlayVoice: ((String) -> Unit)? = null, onPlayVoiceMessage: ((ChatMessage) -> Unit)? = null, onRetryVoice: ((String) -> Unit)? = null, playingVoiceMessageId: String? = null, translatedContent: String? = null, onTranslate: ((String) -> Unit)? = null, isTranslating: Boolean = false, modifier: Modifier = Modifier) {
    val user = message.role == "user"
    val videoAssetId = remember(message.content) {
        VIDEO_MARKER_REGEX.find(message.content)?.groupValues?.getOrNull(1)
    }
    val visibleContent = remember(message.content) {
        message.content.replace(VIDEO_MARKER_REGEX, "").replace(SETUP_MARKER, "").trim()
    }
    // 第五轮第 6 项：已翻译时气泡显示译文，再点切回原文；朗读读当前显示的文本。
    val displayContent = translatedContent ?: visibleContent
    // 改版新 a 步：语音消息（内容带 [NESTRO_VOICE:毫秒] 前缀）画成设计图 01 的蓝色波形气泡；
    // 点气泡朗读转写文本（原始录音未保留，TTS 回放是目前唯一能播的形态）。
    val voice = remember(message.content) { VoiceMessageMarker.parse(message.content) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Column(horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
            if (voice != null && user) {
                // 第十一轮第 3 项定式：蓝色气泡，左侧圆形播放键 + 波形 + 右侧时长；
                // 气泡下转写文本（done）/「正在听…」（pending）/人话失败+重试（failed），再下「已读」。
                        val waveHeights = remember(message.id) { voiceWaveHeights(message.id) }
                        val durationText = remember(voice.durationMs) { formatVoiceDuration(voice.durationMs) }
                        Surface(
                            onClick = {
                                if (onPlayVoiceMessage != null) onPlayVoiceMessage(message)
                                else onPlayVoice?.invoke(voice.transcript)
                            },
                            color = VoiceBubbleBlue,
                            shape = RoundedCornerShape(topStart = 19.dp, topEnd = 19.dp, bottomEnd = 6.dp, bottomStart = 19.dp),
                            modifier = Modifier.width(250.dp)
                                .semantics { contentDescription = "语音消息 $durationText" }
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp)
                            ) {
                                Box(
                                    Modifier.size(34.dp).background(Color.White, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (playingVoiceMessageId == message.id) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (playingVoiceMessageId == message.id) "暂停语音" else "播放语音",
                                        tint = VoiceBubbleBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Row(
                                    Modifier.weight(1f).height(23.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // 波形种子用 message.id：pending 时转写为空，种子不能用转写文本。
                                    waveHeights.forEach { barHeight ->
                                        Box(
                                            Modifier.width(3.dp).height(barHeight.dp)
                                                .background(Color.White, RoundedCornerShape(2.dp))
                                        )
                                    }
                                }
                                Text(
                                    durationText,
                                    color = Color.White,
                                    style = NestroTypeScale.value
                                )
                            }
                        }
                when (voice.state) {
                    VoiceMessageState.PENDING -> Text(
                        "正在听…",
                        color = Muted,
                        style = NestroTypeScale.value,
                        modifier = Modifier.padding(top = 4.dp, end = 4.dp)
                    )
                    VoiceMessageState.DONE -> if (voice.transcript.isNotBlank()) {
                        Text(
                            voice.transcript,
                            color = Muted,
                            style = NestroTypeScale.value,
                            modifier = Modifier.widthIn(max = 250.dp).padding(top = 4.dp, end = 4.dp)
                        )
                    }
                    VoiceMessageState.FAILED -> Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (voice.failureReason == "no-asr") {
                                "还没配置语音识别，去设置 › 语音模型配一下，配好点重试"
                            } else {
                                "没听清，识别失败，录音还在，点重试再试一次"
                            },
                            color = ColorStop,
                            style = NestroTypeScale.value,
                            modifier = Modifier.widthIn(max = 250.dp).padding(top = 4.dp, end = 4.dp)
                        )
                        if (onRetryVoice != null) {
                            TextButton(
                                onClick = { onRetryVoice(message.id) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, tint = Mint, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("重试识别", color = Mint, style = NestroTypeScale.value)
                            }
                        }
                    }
                }
                Text(
                    "已读",
                    color = Muted,
                    style = NestroTypeScale.value,
                    modifier = Modifier.padding(top = 2.dp, end = 4.dp)
                )
            } else {
                Surface(
                    color = if (user) Ink else Card2,
                    shape = RoundedCornerShape(
                        topStart = 19.dp, topEnd = 19.dp,
                        bottomEnd = if (user) 6.dp else 19.dp,
                        bottomStart = if (user) 19.dp else 6.dp
                    ),
                    modifier = Modifier.widthIn(max = 320.dp)
                ) {
                    // 第十一轮第 10 项：助手回复走 Markdown 轻渲染，** 星号不许裸露给用户。
                    if (user) {
                        Text(displayContent, color = Bg, modifier = Modifier.padding(13.dp), style = NestroTypeScale.body)
                    } else {
                        val renderedMarkdown = remember(displayContent) { renderMarkdownLite(displayContent) }
                        Text(renderedMarkdown, color = Ink, modifier = Modifier.padding(13.dp), style = NestroTypeScale.body)
                    }
                }
            }
            if (!user && SETUP_MARKER in message.content && onOpenMediaSetup != null) {
                TextButton(
                    onClick = onOpenMediaSetup,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, tint = Mint, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("配置视频模型 API", color = Mint, style = NestroTypeScale.value)
                }
            }
            if (!user && videoAssetId != null && onOpenVideo != null) {
                TextButton(
                    onClick = { onOpenVideo(videoAssetId) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Outlined.PlayCircle, contentDescription = null, tint = Mint, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("查看生成视频", color = Mint, style = NestroTypeScale.value)
                }
            }
            // 第五轮第 6 项：回复下方信息行只留三样——本条 token、中英转换、喇叭朗读；其余常显项一律撤掉。
            // 仅特定状态出现的动作（配视频模型、看生成视频、失败重试）不是每条的信息 clutter，保留。
            if (!user && message.content.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (message.tokensUsed != null) {
                        Text(
                            "消耗 ${message.tokensUsed} tokens",
                            color = Muted,
                            style = NestroTypeScale.value,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    if (onTranslate != null) {
                        TextButton(
                            onClick = { onTranslate(visibleContent) },
                            enabled = !isTranslating,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Outlined.Translate, contentDescription = null, tint = Mint, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (isTranslating) "翻译中…" else if (translatedContent != null) "显示原文" else "中英转换",
                                color = Mint,
                                style = NestroTypeScale.value
                            )
                        }
                    }
                    if (onPlayVoice != null) {
                        TextButton(
                            onClick = { onPlayVoice(displayContent) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Outlined.VolumeUp, contentDescription = null, tint = Mint, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("朗读", color = Mint, style = NestroTypeScale.value)
                        }
                    }
                }
            }
            if (!user && message.content.startsWith("请求失败：") && onRetry != null) {
                TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = Mint, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("重试这条消息", color = Mint, style = NestroTypeScale.value)
                }
            }
            if (user && onEdit != null) {
                TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = Muted, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("编辑", color = Muted, style = NestroTypeScale.value)
                }
            }
        }
    }
}

/** 第五轮第 6 项：中英转换的目标语言——含中文译成英文，否则译成中文。 */
internal fun translationTargetLanguage(text: String): String =
    if (text.any { it in '\u4E00'..'\u9FFF' }) "英文" else "中文"

/** 设计图 01 的语音气泡蓝。单色纪律下仅语音气泡用此蓝（定版设计钦点）。 */
private val VoiceBubbleBlue = Color(0xFF2F7DF6)

/** 波形条高度由 message.id 哈希决定：同一条语音每次画出来一样，不同语音各不相同。 */
private fun voiceWaveHeights(seed: String): List<Int> {
    val hash = seed.hashCode()
    return List(18) { index ->
        val bits = (hash ushr ((index % 8) * 3)) and 0x7
        8 + bits * 2
    }
}

private fun formatVoiceDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}

/** 输入框里的已选标签（设计图 07）：黑底白字，点一下清除该选择。 */
@Composable
internal fun InputTagChip(label: String, onClear: () -> Unit) {
    Surface(
        onClick = onClear,
        shape = RoundedCornerShape(13.dp),
        color = Ink,
        modifier = Modifier.semantics { contentDescription = "清除$label" }
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, color = Bg, style = NestroTypeScale.value)
            Text("×", color = Bg, style = NestroTypeScale.value)
        }
    }
}

/** 设计图 02 的白色圆钮（顶栏圆钮同款：白底＋细边＋轻阴影）。 */
@Composable
private fun WhiteRoundButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        shape = CircleShape,
        color = Bg,
        border = BorderStroke(1.dp, Line),
        shadowElevation = 2.dp
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = Ink, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Agent/主助手头像：有吉祥物（卡皮巴拉）显示吉祥物图，否则显示头像 Emoji 或名字首字。
 * 改版第 f 步：吉祥物随状态动（本地分层动画，见 MascotSystem.kt）——常态静止
 * （第九轮：待机不动，只在状态变化时动）、聆听歪头、思考歪头、干活敲键盘（专属图）、
 * 说话嘴动（分层脸部动画）、完成开心弹跳、闲置打盹变暗；
 * 非待机态眨眼走眼皮层；用户上传的造型图享受同套整体动作。
 * animated=false 时静态显示（抽屉列表等小头像用，省动画开销）。
 */
@Composable
internal fun MascotAvatar(
    mascot: String,
    avatar: String,
    name: String,
    size: Dp,
    state: MascotState = MascotState.Idle,
    customImage: ImageBitmap? = null,
    animated: Boolean = true,
    elevated: Boolean = false,
) {
    val mark = if (avatar.isNotBlank() && avatar != "✦") avatar else name.firstOrNull()?.toString() ?: "✦"
    val motion = rememberMascotMotionState(state, animated)
    Box(
        Modifier.size(size)
            .shadow(if (elevated) 6.dp else 0.dp, CircleShape)
            .background(Card2, CircleShape)
            .border(1.dp, Line, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (customImage != null) {
            Image(
                customImage,
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
                    .applyMascotMotion(motion, state, animated)
                    .clip(CircleShape),
                contentScale = ContentScale.Crop
            )
        } else if (mascot == "capybara") {
            // 分层脸部动画（眨眼/嘴动）与图片同在一个整体动作容器里，随呼吸/倾斜一起动。
            Box(
                Modifier.fillMaxSize()
                    .applyMascotMotion(motion, state, animated)
                    .clip(CircleShape),
            ) {
                // 状态换姿态图时淡入淡出（第五轮第 8 项）：直接换图会跳变；
                // Crossfade 300ms 让聆听/干活姿态图与常态图之间平滑过渡。
                Crossfade(
                    targetState = mascotImageRes(state),
                    animationSpec = tween(300, easing = FastOutSlowInEasing),
                    label = "mascot-pose-crossfade",
                ) { res ->
                    Image(
                        painterResource(res),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
                MascotFaceOverlays(
                    state = state,
                    animated = animated,
                    hasCustomImage = false,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            Text(mark, color = Ink, style = NestroTypeScale.rowTitle)
        }
    }
}

/**
 * 群聊图标（改版第 b 步）：成员吉祥物组合——几个小人同框挤在一个小图标里。
 * 2×2 迷你格：每个成员一个小圆（有吉祥物显示吉祥物图，否则显示名字首字）。
 */
@Composable
internal fun TeamMascotIcon(members: List<String>, profiles: Map<String, ExpertProfile>, size: Dp = 40.dp) {
    val shown = members.take(4)
    val mini = 19.dp
    Box(
        Modifier.size(size).background(Card2, RoundedCornerShape(12.dp)).border(1.dp, Line, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            shown.chunked(2).forEach { rowMembers ->
                Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    rowMembers.forEach { member ->
                        val profile = profiles[member]
                        val mark = member.firstOrNull()?.toString() ?: "✦"
                        Box(
                            Modifier.size(mini).background(Bg, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (profile?.mascot == "capybara") {
                                Image(
                                    painterResource(R.drawable.mascot_capybara),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Text(mark, color = Ink, style = NestroTypeScale.value)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 抽屉里的一行会话入口：头像/图标＋名字，点进该会话。 */
@Composable
private fun DrawerChatRow(avatar: @Composable () -> Unit, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        avatar()
        Text(label, color = Ink, style = NestroTypeScale.rowTitle)
    }
}

/**
 * 改版第 b 步：抽屉照设计图 02 重排——顶部搜索＋「＋」圆钮，「＋」只有创建 Agent、创建群聊两项；
 * 列表 = 主助手＋Agent/群聊（各自独立会话，点行进会话）；底部只留设置入口（第十轮第 3 项）。
 * 抽屉里列出用户自己创建的 Agent 与群聊；主助手固定置顶（第四轮第 3 项：「我的 Agent」分组已删，不留分组标题）。
 */
@Composable
internal fun NavigationDrawerContent(
    modifier: Modifier = Modifier,
    assistantName: String,
    customImage: ImageBitmap? = null,
    experts: List<String>,
    expertProfiles: Map<String, ExpertProfile>,
    expertTeams: List<ExpertTeam>,
    onOpenMainChat: () -> Unit,
    onOpenExpertChat: (String) -> Unit,
    onOpenTeamChat: (String, String) -> Unit,
    onCreateExpert: () -> Unit,
    onCreateTeam: () -> Unit,
    onNavigate: (String) -> Unit,
    onClose: (() -> Unit)? = null
) {
    var showPlusMenu by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val query = searchQuery.trim()
    val shownExperts = experts.filter { query.isBlank() || it.contains(query, ignoreCase = true) }
    val shownTeams = expertTeams.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    // 真机回归第 9 项（2026-11-30）：抽屉照设计图 02 逐项打磨——
    // ① 顶部吃系统状态栏 insets（第 6 项顶栏同款做法）：搜索/新建圆钮不撞状态栏与挖孔；
    // ② 去掉外层 Column 的 spacedBy(4.dp)：它在每处显式间距之外又各加 4dp，整列看着松散，
    //    间距只按设计图给——顶行下 14dp、分组标题上 22dp/下 9dp、行内 10dp；
    // ③ 底部区（设置）钉在抽屉底部，不随 Agent 列表滚动、不被折到屏外（设计图 02 底部绝对定位），
    //    底部留手势条高度＋16dp；④ 删掉设计图 02 没有的「本地优先 · 免注册」尾巴（同款文案仍在设置页顶部）。
    Column(
        modifier.background(Bg).padding(horizontal = 14.dp).statusBarsPadding().padding(top = 12.dp),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                WhiteRoundButton(Icons.Outlined.Search, "搜索") {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                }
                Box {
                    WhiteRoundButton(Icons.Outlined.Add, "新建") { showPlusMenu = true }
                    // 第五轮 P2：菜单底色改纯白（Card）——默认 surfaceContainer 是淡紫灰 #F3EDF7，与效果图不符。
                    DropdownMenu(expanded = showPlusMenu, onDismissRequest = { showPlusMenu = false }, containerColor = Card) {
                        DropdownMenuItem(
                            text = { Text("创建 Agent") },
                            leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null, tint = Ink) },
                            onClick = { showPlusMenu = false; onCreateExpert() }
                        )
                        DropdownMenuItem(
                            text = { Text("创建群聊") },
                            leadingIcon = { Icon(Icons.Outlined.Group, contentDescription = null, tint = Ink) },
                            onClick = { showPlusMenu = false; onCreateTeam() }
                        )
                    }
                }
            }
            if (searchOpen) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索 Agent 与群聊") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Surface(
                onClick = onOpenMainChat,
                color = Card2,
                shape = RoundedCornerShape(15.dp),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "主助手对话" }
            ) {
                Row(
                    Modifier.padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MascotAvatar(mascot = "capybara", avatar = "✦", name = assistantName, size = 40.dp, customImage = customImage, animated = false)
                    Text(
                        assistantName,
                        color = Ink,
                        style = NestroTypeScale.rowTitle
                    )
                }
            }
            // 第四轮第 3 项：「我的 Agent」分组已删（2026-12-02 效果图审定修正①），抽屉不留分组标题，只列主助手与用户自建行。
            shownExperts.forEach { name ->
                val profile = expertProfiles[name]
                DrawerChatRow(
                    avatar = { MascotAvatar(mascot = profile?.mascot ?: "capybara", avatar = profile?.avatar ?: "✦", name = name, size = 40.dp, animated = false, customImage = rememberCustomMascotBitmap(profile?.customMascotPath, maxDimensionPx = 256)) },
                    label = name,
                    onClick = { onOpenExpertChat(name) }
                )
            }
            shownTeams.forEach { team ->
                DrawerChatRow(
                    avatar = { TeamMascotIcon(members = team.members, profiles = expertProfiles) },
                    label = team.name,
                    onClick = { onOpenTeamChat(team.id, team.name) }
                )
            }
            if (query.isNotBlank() && shownExperts.isEmpty() && shownTeams.isEmpty()) {
                Text("没有匹配的 Agent 或群聊", color = Muted, style = NestroTypeScale.secondary, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            }
        }
        // 底部区钉在抽屉底部（设计图 02 底部绝对定位）：连接＋设置不随列表滚动，
        // 打开抽屉即看得见、按得着；底部吃手势条 insets 再留 16dp。
        Column(
            Modifier.navigationBarsPadding().padding(bottom = 16.dp)
        ) {
            // 第十轮第 3 项：抽屉回归对话列表本职——「连接你的应用」「通讯应用」两行与
            // 设置「连接与扩展/设备」重复，已删；全局功能只在设置栏出现一份，底部只留设置。
            DrawerChatRow(
                avatar = {
                    Box(Modifier.size(40.dp).background(Card2, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Settings, contentDescription = null, tint = Ink, modifier = Modifier.size(19.dp))
                    }
                },
                label = "设置",
                onClick = { onNavigate("settings") }
            )
        }
        // 改版第 c 步：过渡组已撤——资料页点顶栏名字胶囊进，
        // 抽屉回到设计图 02 的样子：搜索＋「＋」、主助手、Agent 与群聊，底部只留设置入口（全局功能全在设置栏）。
    }
}

/**
 * 第十一轮第 5 项：设置共享排版组件——主设置页与全部子页共用一套
 * （Card2 底、16dp 边距、13dp 组距、12dp 圆角白卡、NestroTypeScale 字阶），
 * 不许子页再自拼另一套凑合样式。testTag 供仪器化断言子页确实用了共享件。
 */
@Composable
internal fun SettingsPageScaffold(
    title: String,
    subtitle: String? = null,
    scrollKey: String? = null,
    contentReady: Boolean = true,
    onBack: (() -> Unit)? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val scrollState = if (scrollKey != null) {
        rememberPreservedScrollState(scrollKey, contentReady = contentReady)
    } else {
        rememberScrollState()
    }
    Column(
        Modifier.fillMaxSize().background(Card2)
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("settings-page-scaffold"),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        if (onBack != null) {
            TextButton(
                onClick = onBack,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text("‹ 返回", color = Mint)
            }
        }
        if (headerTrailing != null) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, color = Ink, style = NestroTypeScale.screenTitle, modifier = Modifier.weight(1f))
                headerTrailing()
            }
        } else {
            Text(title, color = Ink, style = NestroTypeScale.screenTitle)
        }
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = Muted, style = NestroTypeScale.secondary)
        }
        content()
    }
}

@Composable
internal fun SettingsGroupLabel(text: String) {
    Text(
        text,
        color = Muted,
        style = NestroTypeScale.groupLabel,
        modifier = Modifier.padding(start = 4.dp)
    )
}

/** 设置白卡：圆角 12dp、内边距 horizontal 18 / vertical 6（与主设置页同一标准）。 */
@Composable
internal fun SettingsGroupCard(content: @Composable () -> Unit) {
    Surface(
        color = Card,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().testTag("settings-group-card")
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
            content()
        }
    }
}

@Composable
internal fun SettingsGroupDivider() {
    HorizontalDivider(color = Line)
}

/** 设置行：图标框＋标题＋右值＋chevron，整行可点；行高与主设置页一致。 */
@Composable
internal fun SettingsGroupRow(icon: ImageVector, title: String, value: String?, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Card, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Surface(
                color = Card2,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(33.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(icon, contentDescription = null, tint = Ink, modifier = Modifier.size(19.dp))
                }
            }
            Text(
                title,
                color = Ink,
                style = NestroTypeScale.rowTitle,
                modifier = Modifier.weight(1f)
            )
            if (value != null) {
                Text(
                    value,
                    color = Muted,
                    style = NestroTypeScale.value,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("›", color = Muted, style = NestroTypeScale.pageTitle)
        }
    }
}

/** 子页常用行：标题＋副文案＋右值（可点时带 chevron），行高与主设置行一致。 */
@Composable
internal fun SettingsValueRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null
) {
    val rowModifier = Modifier.fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
        .padding(vertical = 14.5.dp)
    Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Ink, style = NestroTypeScale.rowTitle)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = Muted, style = NestroTypeScale.secondary)
            }
        }
        if (value != null) {
            Text(value, color = Muted, style = NestroTypeScale.value, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) {
            Text("›", color = Muted, style = NestroTypeScale.pageTitle, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** 子页开关行：标题＋副文案＋开关，行高与主设置行一致。 */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Ink, style = NestroTypeScale.rowTitle)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = Muted, style = NestroTypeScale.secondary)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun SimplePage(title: String, description: String) {
    SettingsPageScaffold(title = title, subtitle = description) {}
}
