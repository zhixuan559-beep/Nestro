package app.nestro.ui

import app.nestro.BuildConfig
import app.nestro.NestroApplication
import app.nestro.model.ModelRegistry
import app.nestro.mcp.McpToolCenterPage
import app.nestro.model.ModelRegistryCodec
import app.nestro.model.ModelRequestConfigurationSelector
import app.nestro.data.runCatchingCancellable
import app.nestro.data.ModelConfig
import app.nestro.data.ChatMessage
import app.nestro.data.attachTurnTokensToLastAssistant
import app.nestro.data.ChatRequestExecutionRequest
import app.nestro.data.ChatResponseStatus
import app.nestro.data.isCreationIntent
import app.nestro.data.GeneratedPluginDraftTransport
import app.nestro.data.GeneratedPluginFactory
import app.nestro.data.GeneratedPluginPackage
import app.nestro.data.GeneratedPluginStore
import app.nestro.data.ConversationRecord
import app.nestro.data.ConversationPreferencesStore
import app.nestro.data.ProjectPreferencesStore
import app.nestro.data.ProjectResourceScopeStore
import app.nestro.data.ProjectAccessControlStore
import app.nestro.data.ProjectResourceKind
import app.nestro.data.ProjectMemorySettingsStore
import app.nestro.data.ArtifactStore
import app.nestro.data.AutoBackupScheduler

import app.nestro.phone.AdbPairingState
import app.nestro.phone.PhoneAgentBannerState
import app.nestro.phone.PhoneAgentExecutionEnvironmentProvider
import app.nestro.phone.PhoneAgentExecutor
import app.nestro.phone.PhoneAgentRecoveryPolicy
import app.nestro.phone.PhoneAgentPlanner
import app.nestro.phone.resolvePhoneAgentBanner
import app.nestro.data.DEFAULT_SKILLS
import app.nestro.data.DEFAULT_SKILL_SOURCES
import app.nestro.data.SkillBundleParser
import app.nestro.data.ExpertBundleParser
import app.nestro.data.ModelProfileCatalogCodec
import app.nestro.data.ModelProfileLifecycle
import app.nestro.data.ChatRequestStateStore
import app.nestro.data.ModelUsageStatsCodec
import app.nestro.data.ChatRequestPolicy
import app.nestro.data.VoiceMessageMarker
import app.nestro.data.VoiceMessageState
import app.nestro.speech.AndroidTextToSpeechController
import app.nestro.speech.SpeechAudioFormatSniffer
import app.nestro.speech.SpeechHumanError
import app.nestro.speech.SpeechPresetKind
import app.nestro.speech.SpeechProviderConfigStore
import app.nestro.speech.SpeechProviderFactory
import app.nestro.speech.VoiceDirectSendCoordinator
import app.nestro.speech.VoiceMessageAudioStore
import app.nestro.speech.VoiceTranscriptionUnavailable
import app.nestro.data.ResidentAssistantCore
import app.nestro.data.ChatExecutionAuthorization
import app.nestro.data.CapabilityRegistryStore
import app.nestro.data.SkillDependencyResolver
import app.nestro.data.ExpertCatalogRules
import app.nestro.data.ExpertProfile
import app.nestro.data.ExpertProfileCodec
import app.nestro.data.ExpertRevision
import app.nestro.data.ExpertRevisionCodec
import app.nestro.data.ExpertTemplate
import app.nestro.data.ExpertTemplateCatalog
import app.nestro.data.ExpertTemplateBundleCodec
import app.nestro.data.ExpertTemplateCodec
import app.nestro.data.ExpertTeamMemberBundle
import app.nestro.data.ExpertTeamBundleParser
import app.nestro.data.ExpertTeamDefaults
import app.nestro.data.ExpertTeamMemberTask
import app.nestro.data.ExpertProjectPlan
import app.nestro.data.ExpertProjectReworkPolicy
import app.nestro.data.AcceptanceVerdict
import app.nestro.data.ExpertTeamAcceptanceVerifier
import app.nestro.data.PackageAcceptanceCheck
import app.nestro.data.ExpertProjectTaskIdentity
import app.nestro.data.ExpertWorkPackage
import app.nestro.data.ExpertTeamRunHistoryCodec
import app.nestro.data.WorkflowDefinitionCodec
import app.nestro.data.WorkflowStepKind
import app.nestro.data.UserMemoryEntity
import app.nestro.data.UserMemoryExportCodec
import app.nestro.data.KnowledgeEmbeddingModelManager
import app.nestro.ui.VoiceInputButton
import app.nestro.ui.theme.NestroTypeScale

import android.content.Context
import android.net.Uri
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale



internal fun adaptiveDrawerWidthDp(screenWidthDp: Int): Int = when {
    screenWidthDp < 360 -> (screenWidthDp - 56).coerceIn(224, 248)
    // 标准段从 256 起步：360 时正好 256，与 359 的 248 连续；599 时钳制到 280。
    // 用 -64 会在 360 直接跳到 280（断点处断裂，见 NestroLayoutPolicyTest）。
    screenWidthDp < 600 -> (screenWidthDp - 104).coerceIn(256, 280)
    screenWidthDp < 840 -> (screenWidthDp * 40 / 100).coerceIn(240, 320)
    else -> (screenWidthDp * 30 / 100).coerceIn(320, 380)
}

internal fun adaptiveContentPaddingDp(screenWidthDp: Int): Int = when {
    screenWidthDp < 360 -> 12
    screenWidthDp < 600 -> 16
    screenWidthDp < 840 -> 24
    else -> 32
}

private fun expertTeamConversationId(teamId: String, projectId: String): String =
    UUID.nameUUIDFromBytes("nost-team-chat:$teamId:$projectId".toByteArray(Charsets.UTF_8)).toString()
 
private fun expertConversationId(expertName: String, projectId: String): String =
    UUID.nameUUIDFromBytes("nost-expert-chat:$expertName:$projectId".toByteArray(Charsets.UTF_8)).toString()

// 第十一轮第 5 项：SettingsGroupLabel/Card/Divider/Row 已抽到 NestroComponents 共享，
// 主设置页与全部子页共用同一套排版组件，不再各写各的。

// 改版第 d 步（设计图 05）：群聊过程清单（学 Manus）——对话里干活时默认只显示
// 状态行，计划清单收成可展开的一条；展开后是灰底圆角卡片里的实时打勾清单：
// 完成=黑底白勾、进行中=黑边空心圆、待执行=灰边空心圆＋灰字；状态复用既有
// teamMemberStatuses，不另起执行状态源；标题取工作包指令首行，单色纪律内只用 Ink/Muted/Line。
@Composable
private fun ProjectPlanChecklistCard(
    plan: ExpertProjectPlan,
    statuses: Map<String, String>,
    modifier: Modifier = Modifier
) {
    val items = projectPlanChecklistItems(plan, statuses)
    Surface(
        color = Card2,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 8.dp)) {
            items.forEachIndexed { index, item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    when (item.status) {
                        "success" -> Box(
                            Modifier.size(20.dp).background(Ink, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.Check, contentDescription = "已完成", tint = Color.White, modifier = Modifier.size(11.dp))
                        }
                        "running" -> Box(
                            Modifier.size(20.dp).background(Color.White, CircleShape).border(2.dp, Ink, CircleShape)
                        )
                        "failed" -> Icon(Icons.Outlined.ErrorOutline, contentDescription = "失败", tint = ColorStop, modifier = Modifier.size(20.dp))
                        "blocked" -> Icon(Icons.Outlined.PauseCircleOutline, contentDescription = "等待依赖", tint = Muted, modifier = Modifier.size(20.dp))
                        else -> Box(
                            Modifier.size(20.dp).background(Color.White, CircleShape).border(2.dp, Line, CircleShape)
                        )
                    }
                    Text(
                        item.title,
                        color = if (item.status == "waiting") Muted else Ink,
                        style = NestroTypeScale.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (index < items.lastIndex) HorizontalDivider(color = Line)
            }
        }
    }
}

@Composable
fun NestroApp(initialPage: String = "home") {
    val context = LocalContext.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val adaptiveDrawerWidth = adaptiveDrawerWidthDp(screenWidthDp).dp
    val adaptiveContentPadding = adaptiveContentPaddingDp(screenWidthDp).dp
    val scope = rememberCoroutineScope()
    val appRuntime = context.applicationContext as NestroApplication
    val prefs = remember { context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE) }
    var databaseReady by remember { mutableStateOf(false) }
    val persistedConversationVersions = remember { mutableStateMapOf<String, Int>() }
    var page by remember(initialPage) { mutableStateOf(initialPage) }
    // 设置只分两层。null = 第一层卡片式；其余值 = 第二层详情（backup/appearance/about）。
    // 第三轮第 5 项：首层 Key 直填区已删，Key 只在「模型 › 服务商 Key 页」填。
    var settingsDetail by remember { mutableStateOf<String?>(null) }
    // 第十轮第 3 项：资料页目标 Agent——null = 主助手，非空 = 该自建 Agent 名；
    // 主助手与每个自建 Agent 共用同一套资料页（同构）。
    var profileAgentName by remember { mutableStateOf<String?>(null) }
    var pendingModelManagerKeyPage by remember { mutableStateOf<String?>(null) }
    var showDrawer by remember { mutableStateOf(false) }
    var drawerMounted by remember { mutableStateOf(false) }
    // 第五轮第 6 项：每条回复的中英译文缓存（消息 id → 译文）与正在翻译中的消息 id。
    var translatedMessages by remember { mutableStateOf(mapOf<String, String>()) }
    var translatingMessageIds by remember { mutableStateOf(setOf<String>()) }
    // 第十一轮第 4 项：逐层返回——前进一层压一层来路，返回手势/系统返回键只弹一层。
    val scrollPositionRegistry = rememberSaveable(saver = PageScrollPositionRegistry.Saver) {
        PageScrollPositionRegistry()
    }
    var backStack by remember { mutableStateOf<List<String>>(emptyList()) }
    var lastPage by remember { mutableStateOf(page) }
    var lastSettingsDetail by remember { mutableStateOf(settingsDetail) }
    var suppressNextBackPush by remember { mutableStateOf(false) }
    var memoriesLoaded by remember { mutableStateOf(false) }
    // Clear forward destination scroll synchronously before Crossfade composes the new page.
    if (page != lastPage && !suppressNextBackPush) {
        scrollPositionRegistry.onNavigate(lastPage, page, isBack = false)
        if (page == "settings") {
            scrollPositionRegistry.clearPrefix("settings:")
        } else if (page == "models") {
            scrollPositionRegistry.clearPrefix("models:")
        }
    }
    if (page == "settings" && settingsDetail != lastSettingsDetail && settingsDetail != null) {
        scrollPositionRegistry.clear("settings:$settingsDetail")
    }
    LaunchedEffect(page, settingsDetail) {
        lastSettingsDetail = settingsDetail
    }
    LaunchedEffect(page) {
        if (page != lastPage) {
            val isBack = suppressNextBackPush
            if (suppressNextBackPush) {
                suppressNextBackPush = false
            } else {
                backStack = NavigationBackStack.record(backStack, lastPage, page)
            }
            scrollPositionRegistry.onNavigate(lastPage, page, isBack = isBack)
            if (!isBack && page == "settings") {
                scrollPositionRegistry.clearPrefix("settings:")
            } else if (!isBack && page == "models") {
                scrollPositionRegistry.clearPrefix("models:")
            }
            lastPage = page
        }
    }
    BackHandler(enabled = showDrawer || page !in setOf("home", "chat")) {
        if (showDrawer) {
            showDrawer = false
        } else if (page == "settings" && settingsDetail != null) {
            settingsDetail = null
        } else {
            if (page == "models") pendingModelManagerKeyPage = null
            val popped = NavigationBackStack.pop(backStack)
            suppressNextBackPush = true
            if (popped != null) {
                backStack = popped.second
                page = popped.first
            } else {
                page = "home"
            }
        }
    }
    // 页内返回与系统返回同一条路：逐层弹栈，不硬跳首页。
    val goBack: () -> Unit = {
        if (page == "settings" && settingsDetail != null) {
            settingsDetail = null
        } else {
            val popped = NavigationBackStack.pop(backStack)
            suppressNextBackPush = true
            if (popped != null) {
                backStack = popped.second
                page = popped.first
            } else {
                page = "home"
            }
        }
    }
    LaunchedEffect(showDrawer) {
        if (showDrawer) {
            drawerMounted = true
        } else {
            delay(NestroMotion.DRAWER_OUT.toLong())
            drawerMounted = false
        }
    }
    // 第五轮补充五：外观默认纯白，与效果图一致（此前默认跟随系统）。
    var appearanceMode by remember(prefs) { mutableStateOf(prefs.getString("appearance_mode_v1", "light") ?: "light") }
    // 改版第 c 步：自动备份开关（设置 › 记忆与备份里的开关，全自动；默认开）。
    var autoBackupEnabled by remember(prefs) { mutableStateOf(AutoBackupScheduler.isEnabled(context)) }
    var customBgHex by remember(prefs) { mutableStateOf(prefs.getString("appearance_custom_bg_v1", "#FFFFFF") ?: "#FFFFFF") }
    val modelRepository = remember { appRuntime.modelConfigurationRepository }
    val modelUiState = remember(prefs, modelRepository) {
        ModelManagementUiState(prefs, modelRepository)
    }
    var config by modelUiState.config
    var taskModeEnabled by remember { mutableStateOf(true) }
    var reasoningEffort by remember(prefs) { mutableStateOf(prefs.getString("reasoning_effort_v1", "low") ?: "low") }
    var modelProfiles by modelUiState.modelProfiles
    var modelRegistry by modelUiState.modelRegistry
    var activeModelProfileId by modelUiState.activeModelProfileId
    var activeRegistryModelId by modelUiState.activeRegistryModelId
    var modelFailoverEnabled by modelUiState.modelFailoverEnabled
    var modelUsage by modelUiState.modelUsage
    val conversationUiState = remember { ConversationUiState() }
    var messages by conversationUiState.messages
    var conversations by conversationUiState.conversations
    val projectSpaceUiState = remember { ProjectSpaceUiState() }
    var projects by projectSpaceUiState.projects
    var projectStorageReadOnly by remember { mutableStateOf(false) }
    val initialProjectResourceScopes = remember(prefs) { runCatching { ProjectResourceScopeStore.load(prefs) } }
    var projectResourceScopes by remember(prefs) {
        mutableStateOf(initialProjectResourceScopes.getOrDefault(emptyMap()))
    }
    var projectResourceScopesReadOnly by remember(prefs) {
        mutableStateOf(initialProjectResourceScopes.isFailure)
    }
    var activeProjectId by projectSpaceUiState.activeProjectId
    // 步骤 b：对话里的小窗读当前隔离屏会话；回对话页时重读（会话在手机任务页创建）。
    val virtualDisplayController = remember { appRuntime.mikaVirtualDisplayController }
    val pairingSnapshot by AdbPairingState.snapshot.collectAsState()
    val helperBinder by virtualDisplayController.helperState().collectAsState()
    val controllerVirtualSession by virtualDisplayController.sessionState.collectAsState()
    val activePhoneEnvironment by PhoneAgentExecutionEnvironmentProvider.activeState.collectAsState()
    var conversationVirtualSession by remember { mutableStateOf(virtualDisplayController.currentSession()) }
    // 第16轮小窗显隐：只在真正操作手机时显示，闲时有会话也不挂。
    val operatingTaskIds by PhoneAgentExecutor.operatingTaskIds.collectAsState()
    LaunchedEffect(controllerVirtualSession) {
        conversationVirtualSession = controllerVirtualSession
    }
    val appLifecycleOwner = remember(context) { context as? LifecycleOwner }
    DisposableEffect(appLifecycleOwner) {
        if (appLifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                AdbPairingState.ensureLoaded(context)
                conversationVirtualSession = virtualDisplayController.currentSession()
            }
        }
        appLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { appLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun readableSourcesFor(targetProjectId: String): Set<String> {
        val eligible = projects.filter { it.archivedAt == 0L && it.id != targetProjectId }.map { it.id }.toSet()
        return ProjectAccessControlStore.grantedReadableSourceProjects(prefs, targetProjectId).intersect(eligible)
    }
    fun writableSourcesFor(targetProjectId: String): Set<String> {
        val eligible = projects.filter { it.archivedAt == 0L && it.id != targetProjectId }.map { it.id }.toSet()
        return ProjectAccessControlStore.grantedWritableSourceProjects(prefs, targetProjectId).intersect(eligible)
    }
    var readableProjectIds by remember(activeProjectId, projects) {
        mutableStateOf(readableSourcesFor(activeProjectId))
    }
    var writableProjectIds by remember(activeProjectId, projects) {
        mutableStateOf(writableSourcesFor(activeProjectId))
    }
    var activeConversationId by conversationUiState.activeConversationId
    var showEditMessageDialog by conversationUiState.showEditMessageDialog
    var editMessageId by conversationUiState.editMessageId
    var editMessageDraft by conversationUiState.editMessageDraft
    val memoryUiState = remember(prefs) { MemoryUiState(prefs) }
    var globalMemory by memoryUiState.globalMemory
    var memoryDraft by memoryUiState.memoryDraft
    var manualMemoryDraft by memoryUiState.manualMemoryDraft
    var manualMemoryCategory by memoryUiState.manualMemoryCategory
    var manualMemoryCategoryExpanded by memoryUiState.manualMemoryCategoryExpanded
    var automaticMemories by memoryUiState.automaticMemories
    var automaticMemoryEnabled by memoryUiState.automaticMemoryEnabled
    var memoryEdits by memoryUiState.memoryEdits
    var memoryStatus by memoryUiState.memoryStatus
    var showClearAutomaticMemoryConfirm by remember { mutableStateOf(false) }
    var embeddingModelInstalled by remember { mutableStateOf(false) }
    var embeddingModelInstalling by remember { mutableStateOf(false) }
    var embeddingModelStatus by remember { mutableStateOf("正在检查本地语义模型…") }
    LaunchedEffect(context) {
        val installed = withContext(Dispatchers.IO) {
            KnowledgeEmbeddingModelManager.isInstalled(context)
        }
        embeddingModelInstalled = installed
        embeddingModelStatus = if (installed) "本地语义模型已安装，语义检索可用。" else "尚未安装；当前使用关键词检索。"
    }
    val chatExecutionUiState = remember { ChatExecutionUiState() }
    var draft by chatExecutionUiState.draft
    var busy by chatExecutionUiState.busy
    // 改版第 f 步：虚拟形象系统——显示大小（默认中）、用户上传的造型图、全屏小窗开关、
    // 完成开心与闲置计时（状态推导见顶栏前的 deriveMascotState 调用）。
    // 第十轮第 3 项：吉祥物大小/造型图改 per-agent 存（主助手等价记录 + ExpertProfile），
    // 当前 Agent 的派生值在 expertProfiles/selectedExpert 定义后计算（见下方）。
    var showMascotFullscreen by remember { mutableStateOf(false) }
    var mascotFullscreenTarget by remember { mutableStateOf<Pair<String, ExpertProfile>?>(null) }
    var mascotHappy by remember { mutableStateOf(false) }
    var mascotLastActiveMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var mascotIdleSeconds by remember { mutableLongStateOf(0L) }
    // 闲置计时：任何输入/忙碌/新消息都重置；每 10 秒刷新一次闲置秒数（90 秒无动作 → 打盹）。
    LaunchedEffect(draft, busy, messages.size) { mascotLastActiveMillis = System.currentTimeMillis() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            mascotIdleSeconds = (System.currentTimeMillis() - mascotLastActiveMillis) / 1000
        }
    }
    // 任务完成时开心 4 秒：busy 从 true 变 false 且已有消息才算完成。
    var prevBusy by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (prevBusy && !busy && messages.isNotEmpty()) {
            mascotHappy = true
            delay(4000)
            mascotHappy = false
        }
        prevBusy = busy
    }
    // 改版新 a 步（设计图 01/01b/07）：输入胶囊与语音消息的状态。
    // 助手显示名默认「小轩」（设计图 01 顶栏名字胶囊）；改名入口在主助手资料页，名字写进 assistant_display_name_v1。
    var assistantDisplayName by remember(prefs) { mutableStateOf(prefs.getString("assistant_display_name_v1", "小轩") ?: "小轩") }
    val inputFocusRequester = remember { FocusRequester() }
    var showInputPlusMenu by remember { mutableStateOf(false) }
    var stopRequested by chatExecutionUiState.stopRequested
    var activeRequestId by chatExecutionUiState.activeRequestId
    var activeRequestConversationId by chatExecutionUiState.activeRequestConversationId
    var reuseLastUserOnSend by chatExecutionUiState.reuseLastUserOnSend
    var pendingAssistantRevision by chatExecutionUiState.pendingAssistantRevision
    var status by chatExecutionUiState.status
    // 改版新 a 步：顶栏不再常驻状态文案，状态反馈改走底部 Snackbar（短暂浮现，不占常驻位）。
    // 第四轮 P1-A：「尚未配置模型」是持久状态、不是一次性事件，不走悬浮条——主界面对话里
    // 已有同一提示的气泡，走 Snackbar 会在每页都盖住一行（走查 01–04 图为证）。
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(status) {
        if (status.isNotBlank() && status != "尚未配置模型") {
            snackbarHostState.showSnackbar(status)
        }
    }
    // 语音气泡点按回放：TTS 引擎按需创建（平时不初始化），播的是转写文本。
    var voicePlaybackTts by remember { mutableStateOf<AndroidTextToSpeechController?>(null) }
    // 第十一轮第 3 项：语音气泡播真录音（MediaPlayer），旧消息无音频文件才回退 TTS 朗读。
    var voiceMediaPlayer by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var voiceTempFile by remember { mutableStateOf<java.io.File?>(null) }
    var playingVoiceMessageId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            voicePlaybackTts?.close()
            runCatching { voiceMediaPlayer?.release() }
            voiceTempFile?.delete()
        }
    }
    fun canWriteProjectResource(kind: ProjectResourceKind, resourceId: String): Boolean {
        if (projectResourceScopesReadOnly) {
            status = "项目资源范围数据校验失败，已阻止修改。"
            return false
        }
        val owners = ProjectResourceScopeStore.ownerProjectIds(projectResourceScopes, kind, resourceId)
        val writableSources = owners.orEmpty().filter { source ->
            source != "*" && source != activeProjectId && ProjectAccessControlStore.authorize(prefs, source, activeProjectId, ProjectAccessControlStore.Access.WRITE)
        }.toSet()
        val allowed = ProjectResourceScopeStore.canWriteFromProject(projectResourceScopes, kind, resourceId, activeProjectId, writableSources)
        if (!allowed) status = "当前项目只有读取权限，未获得资源所属项目的写入授权。"
        return allowed
    }


    val updateProjectResourceScope: (ProjectResourceKind, String, Boolean) -> Boolean = { kind, resourceId, makeGlobal ->
        if (!canWriteProjectResource(kind, resourceId)) {
            false
        } else {
            runCatching {
                val next = if (makeGlobal) {
                    ProjectResourceScopeStore.setGlobal(projectResourceScopes, kind, resourceId)
                } else {
                    ProjectResourceScopeStore.setProjectScope(projectResourceScopes, kind, resourceId, setOf(activeProjectId))
                }
                ProjectResourceScopeStore.save(prefs, next)
                projectResourceScopes = next
                status = if (makeGlobal) "资源已设为全局共享" else "资源已限定在当前项目"
                true
            }.getOrElse {
                status = "资源范围更新失败：" + (it.message ?: "数据无效")
                false
            }
        }
    }
    val assignNewProjectResourceScope: (ProjectResourceKind, String) -> Boolean = { kind, resourceId ->
        if (projectResourceScopesReadOnly) {
            status = "项目资源范围数据校验失败，已阻止新资源创建。"
            false
        } else {
            runCatching {
                val next = ProjectResourceScopeStore.assignNewResourceToProject(
                    projectResourceScopes, kind, resourceId, activeProjectId
                )
                ProjectResourceScopeStore.save(prefs, next)
                projectResourceScopes = next
                status = "新资源已限定在当前项目"
                true
            }.getOrElse {
                status = "新资源归属登记失败：" + (it.message ?: "数据无效")
                false
            }
        }
    }
    var recallSources by chatExecutionUiState.recallSources
    var showRecallDialog by chatExecutionUiState.showRecallDialog
    val expertCatalogUiState = remember(prefs) { ExpertCatalogUiState(prefs) }
    var experts by expertCatalogUiState.experts
    var expertPrompts by expertCatalogUiState.expertPrompts
    var expertProfiles by expertCatalogUiState.expertProfiles
    var expertRevisions by expertCatalogUiState.expertRevisions
    var expertTemplates by expertCatalogUiState.expertTemplates
    val expertAssetsUiState = remember(prefs) {
        ExpertAssetsUiState(loadSkills(prefs), loadSkillMetadata(prefs), loadDisabledSkills(prefs))
    }
    var showExpertTemplatesDialog by expertAssetsUiState.showExpertTemplatesDialog
    var templateNameDraft by expertAssetsUiState.templateNameDraft
    var templateSearchDraft by expertAssetsUiState.templateSearchDraft
    var templateCategoryFilter by expertAssetsUiState.templateCategoryFilter
    var templateStatus by expertAssetsUiState.templateStatus
    var templateExportJson by expertAssetsUiState.templateExportJson
    var pendingTemplateBundle by expertAssetsUiState.pendingTemplateBundle
    var editingTemplate by expertAssetsUiState.editingTemplate
    var templateToDelete by expertAssetsUiState.templateToDelete
    var templateEditName by expertAssetsUiState.templateEditName
    var templateEditDescription by expertAssetsUiState.templateEditDescription
    var templateEditCategory by expertAssetsUiState.templateEditCategory
    var templateEditPrompt by expertAssetsUiState.templateEditPrompt
    var templateEditorStatus by expertAssetsUiState.templateEditorStatus
    var showExpertHistoryDialog by expertAssetsUiState.showExpertHistoryDialog
    var historyExpertName by expertAssetsUiState.historyExpertName
    var historyCompareVersion by expertAssetsUiState.historyCompareVersion
    var skills by expertAssetsUiState.skills
    var skillMetadata by expertAssetsUiState.skillMetadata
    var disabledSkills by expertAssetsUiState.disabledSkills
    var editingSkillName by expertAssetsUiState.editingSkillName
    var skillDialogError by expertAssetsUiState.skillDialogError
    var pendingSkillBundle by expertAssetsUiState.pendingSkillBundle
    var showSkillImportDialog by expertAssetsUiState.showSkillImportDialog
    var skillImportStatus by expertAssetsUiState.skillImportStatus
    var skillExportStatus by expertAssetsUiState.skillExportStatus
    var skillExportJson by expertAssetsUiState.skillExportJson
    var selectedSkill by expertAssetsUiState.selectedSkill
    var skillDraftName by expertAssetsUiState.skillDraftName
    var skillDraftPrompt by expertAssetsUiState.skillDraftPrompt
    var showSkillDialog by expertAssetsUiState.showSkillDialog
    var generatedPluginDraft by expertAssetsUiState.generatedPluginDraft
    var pluginDraftError by expertAssetsUiState.pluginDraftError
    var selectedExpert by expertCatalogUiState.selectedExpert
    // 第十轮第 3 项：主助手单 Agent 设置与自建 Agent 同构（同一套 ExpertProfile 结构，
    // 保留 id 的等价记录；首次读把旧全局大小/造型图迁进来，旧键保留）。
    var mainAssistantProfile by remember(prefs) { mutableStateOf(loadMainAssistantProfile(prefs)) }
    var mainAssistantRolePrompt by remember(prefs) {
        mutableStateOf(prefs.getString("main_assistant_role_prompt_v1", "") ?: "")
    }
    var mascotUploadTarget by remember { mutableStateOf<String?>(null) }
    val currentAgentName = selectedExpert.takeIf { it != "通用助手" && it in experts }
    val currentAgentProfile = currentAgentName?.let { expertProfiles[it] ?: ExpertProfile() } ?: mainAssistantProfile
    val mascotDisplaySize = MascotDisplaySize.fromStored(currentAgentProfile.mascotSize.ifBlank { null })
    val customMascotBitmap = rememberCustomMascotBitmap(
        currentAgentProfile.customMascotPath.ifBlank { null },
        maxDimensionPx = 512,
    )
    val mainCustomMascotBitmap = rememberCustomMascotBitmap(
        mainAssistantProfile.customMascotPath.ifBlank { null },
        maxDimensionPx = 256,
    )
    fun updateAgentProfile(agentName: String?, profile: ExpertProfile) {
        val error = ExpertProfileCodec.validate(profile, skills.keys)
        if (error != null) {
            status = error
            return
        }
        if (agentName == null) {
            mainAssistantProfile = profile
            saveMainAssistantProfile(prefs, profile)
        } else {
            expertProfiles = expertProfiles + (agentName to profile)
            prefs.edit().putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles)).apply()
        }
    }
    fun openProfile(agentName: String?) {
        profileAgentName = agentName
        page = "profile"
    }
    val expertWorkspaceUiState = remember(prefs) { ExpertWorkspaceUiState(prefs) }
    var expertDraft by expertWorkspaceUiState.expertDraft
    var editingExpertName by expertWorkspaceUiState.editingExpertName
    var expertPromptDraft by expertWorkspaceUiState.expertPromptDraft
    var expertGroupDraft by expertWorkspaceUiState.expertGroupDraft
    var expertAvatarDraft by expertWorkspaceUiState.expertAvatarDraft
    var expertMascotDraft by expertWorkspaceUiState.expertMascotDraft
    var expertEnabledDraft by expertWorkspaceUiState.expertEnabledDraft
    var expertSkillDraft by expertWorkspaceUiState.expertSkillDraft
    var expertTemperatureDraft by expertWorkspaceUiState.expertTemperatureDraft
    var expertMaxTokensDraft by expertWorkspaceUiState.expertMaxTokensDraft
    var expertDescriptionDraft by expertWorkspaceUiState.expertDescriptionDraft
    var showExpertDialog by expertWorkspaceUiState.showExpertDialog
    var expertDialogError by expertWorkspaceUiState.expertDialogError
    var expertTeams by expertWorkspaceUiState.expertTeams
    var selectedTeamId by expertWorkspaceUiState.selectedTeamId
    var manualExpertSelection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showTeamDialog by expertWorkspaceUiState.showTeamDialog
    var editingTeamId by expertWorkspaceUiState.editingTeamId
    var teamDraftName by expertWorkspaceUiState.teamDraftName
    var teamDraftDescription by expertWorkspaceUiState.teamDraftDescription
    var teamDraftMembers by expertWorkspaceUiState.teamDraftMembers
    var pendingExpertBundle by expertWorkspaceUiState.pendingExpertBundle
    var expertImportStatus by expertWorkspaceUiState.expertImportStatus
    var expertExportStatus by expertWorkspaceUiState.expertExportStatus
    var expertExportJson by expertWorkspaceUiState.expertExportJson
    var pendingTeamBundle by expertWorkspaceUiState.pendingTeamBundle
    var teamImportStatus by expertWorkspaceUiState.teamImportStatus
    var teamExportStatus by expertWorkspaceUiState.teamExportStatus
    var teamExportJson by expertWorkspaceUiState.teamExportJson
    var teamRunStatus by expertWorkspaceUiState.teamRunStatus
    val expertTeamPauseController = remember { ExpertTeamPauseController() }
    var teamExecutionPaused by remember { mutableStateOf(false) }
    var expertTeamRunHistory by expertWorkspaceUiState.expertTeamRunHistory
    var expertTeamEvents by remember(prefs, activeProjectId) {
        mutableStateOf(
            app.nestro.data.ExpertTeamCollaborationEventCodec.decode(
                prefs.getString("expert_team_events_v1", "[]") ?: "[]"
            ).filter { it.projectId == activeProjectId }.takeLast(100)
        )
    }
    var teamEventVisibleCount by remember(activeProjectId) {
        mutableStateOf(EXPERT_TEAM_EVENT_PAGE_SIZE)
    }
    var teamMemberStatuses by expertWorkspaceUiState.teamMemberStatuses
    var activeProjectPlan by expertWorkspaceUiState.activeProjectPlan
    var activeProjectPlanConversationId by expertWorkspaceUiState.activeProjectPlanConversationId
    var planChecklistExpanded by remember { mutableStateOf(false) }

    fun toggleExpertTeamPause() {
        if (expertTeamPauseController.isPaused()) {
            expertTeamPauseController.resume()
            teamExecutionPaused = false
            teamRunStatus = "群聊已恢复执行"
        } else {
            expertTeamPauseController.pause()
            teamExecutionPaused = expertTeamPauseController.isPaused()
            if (teamExecutionPaused) {
                teamRunStatus = "暂停请求已提交，将在当前执行批次完成后暂停"
            }
        }
    }

    fun applyConversationContext(conversationId: String, projectId: String) {
        val team = expertTeams.firstOrNull {
            expertTeamConversationId(it.id, projectId) == conversationId
        }
        val expert = experts.firstOrNull {
            expertConversationId(it, projectId) == conversationId
        }
        selectedTeamId = team?.id.orEmpty()
        when {
            team != null -> {
                selectedExpert = "通用助手"
                taskModeEnabled = true
            }
            expert != null -> {
                selectedExpert = expert
                taskModeEnabled = true
            }
            else -> {
                selectedExpert = "通用助手"
            }
        }
        prefs.edit()
            .putString("selected_team_id", selectedTeamId)
            .putString("selected_expert", selectedExpert)
            .putBoolean("chat_task_mode_enabled", taskModeEnabled)
            .apply()
    }

    fun removeExpertTeam(teamId: String, deleteChats: Boolean) {
        if (!canWriteProjectResource(ProjectResourceKind.TEAM, teamId)) return
        val teamChatIds = projects.map { expertTeamConversationId(teamId, it.id) }.toSet()
        val nextTeams = expertTeams.filterNot { it.id == teamId }
        val nextScopes = ProjectResourceScopeStore.removeResourceScope(
            projectResourceScopes, ProjectResourceKind.TEAM, teamId
        )
        val nextSelectedTeamId = if (selectedTeamId == teamId) "" else selectedTeamId
        val persisted = prefs.edit()
            .putString("expert_teams_v1", expertTeamsToJson(nextTeams))
            .putString("project_resource_scopes_v1", ProjectResourceScopeStore.encode(nextScopes))
            .putString("selected_team_id", nextSelectedTeamId)
            .commit()
        if (!persisted) {
            status = "群聊变更未能确认写入。"
            return
        }
        expertTeams = nextTeams
        selectedTeamId = nextSelectedTeamId
        projectResourceScopes = nextScopes
        if (!deleteChats && activeConversationId in teamChatIds) {
            applyConversationContext(activeConversationId, activeProjectId)
        }
        if (deleteChats) {
            val remaining = conversations.filterNot { it.id in teamChatIds }
            prefs.edit().also { editor -> teamChatIds.forEach { editor.remove("draft_$it") } }.apply()
            val activeWasDeleted = activeConversationId in teamChatIds
            conversations = remaining
            scope.launch {
                if (activeWasDeleted) {
                    val next = remaining.firstOrNull { it.projectId == activeProjectId }
                        ?: ConversationRecord(UUID.randomUUID().toString(), "新对话", System.currentTimeMillis(), emptyList(), activeProjectId)
                    if (remaining.none { it.id == next.id }) {
                        conversations = listOf(next) + conversations
                    }
                    val nextMessages = if (databaseReady && remaining.any { it.id == next.id }) {
                        withContext(Dispatchers.IO) {
                            appRuntime.conversationPersistenceService.loadMessages(next.id).orEmpty()
                        }
                    } else next.messages
                    activeConversationId = next.id
                    applyConversationContext(next.id, next.projectId)
                    messages = nextMessages
                    prefs.edit().putString("active_conversation_id", next.id)
                        .putString("active_project_id", next.projectId).remove("selected_team_id").apply()
                }
                val conversationSnapshot = conversations.toList()
                val projectSnapshot = projects.toList()
                val versionSnapshot = persistedConversationVersions.toMap()
                if (databaseReady) {
                    withContext(Dispatchers.IO) {
                        appRuntime.conversationPersistenceService.persist(
                            prefs = prefs,
                            conversations = conversationSnapshot,
                            projects = projectSnapshot,
                            knownVersions = versionSnapshot,
                            snapshotTimestamp = System.currentTimeMillis()
                        )
                    }
                } else {
                    ConversationPreferencesStore.saveConversationList(prefs, conversationSnapshot)
                }
            }
        }
        status = if (deleteChats) "群聊及其群聊已删除。" else "群聊已解散，原群聊记录已保留。"
    }

    fun openExpertTeamChat(teamId: String, teamName: String) {
        val conversationId = expertTeamConversationId(teamId, activeProjectId)
        scope.launch {
            val existing = conversations.firstOrNull { it.id == conversationId }
            val record = existing ?: ConversationRecord(
                conversationId, teamName, System.currentTimeMillis(), emptyList(), activeProjectId
            )
            if (existing == null) {
                conversations = listOf(record) + conversations
                if (databaseReady) {
                    withContext(Dispatchers.IO) {
                        appRuntime.conversationPersistenceService.persistConversationMessages(
                            conversationId = conversationId,
                            projectId = activeProjectId,
                            messages = emptyList(),
                            initialTitle = teamName
                        )
                    }
                } else {
                    ConversationPreferencesStore.saveConversationList(prefs, conversations)
                }
            }
            val loadedMessages = if (existing != null && databaseReady) {
                withContext(Dispatchers.IO) {
                    appRuntime.conversationPersistenceService.loadMessages(conversationId).orEmpty()
                }
            } else existing?.messages.orEmpty()
            activeConversationId = conversationId
            applyConversationContext(conversationId, activeProjectId)
            messages = loadedMessages
            conversations = conversations.map { item ->
                if (item.id == conversationId) item.copy(messages = loadedMessages, messagesLoaded = true) else item
            }
            prefs.edit()
                .putString("active_conversation_id", conversationId)
                .putString("active_project_id", activeProjectId)
                .putString("selected_team_id", teamId)
                .apply()
            page = "home"
        }
    }

    fun openExpertChat(expertName: String) {
        val conversationId = expertConversationId(expertName, activeProjectId)
        scope.launch {
            val existing = conversations.firstOrNull { it.id == conversationId }
            val record = existing ?: ConversationRecord(
                conversationId, expertName, System.currentTimeMillis(), emptyList(), activeProjectId
            )
            if (existing == null) {
                conversations = listOf(record) + conversations
                if (databaseReady) {
                    withContext(Dispatchers.IO) {
                        appRuntime.conversationPersistenceService.persistConversationMessages(
                            conversationId = conversationId,
                            projectId = activeProjectId,
                            messages = emptyList(),
                            initialTitle = expertName
                        )
                    }
                } else {
                    ConversationPreferencesStore.saveConversationList(prefs, conversations)
                }
            }
            val loadedMessages = if (existing != null && databaseReady) {
                withContext(Dispatchers.IO) {
                    appRuntime.conversationPersistenceService.loadMessages(conversationId).orEmpty()
                }
            } else existing?.messages.orEmpty()
            activeConversationId = conversationId
            applyConversationContext(conversationId, activeProjectId)
            messages = loadedMessages
            conversations = conversations.map { item ->
                if (item.id == conversationId) item.copy(messages = loadedMessages, messagesLoaded = true) else item
            }
            prefs.edit()
                .putString("active_conversation_id", conversationId)
                .putString("active_project_id", activeProjectId)
                .putString("selected_expert", expertName)
                .remove("selected_team_id")
                .putBoolean("chat_task_mode_enabled", true)
                .apply()
            page = "home"
        }
    }

    // 改版第 b 步：抽屉「＋」菜单与 Agent 页共用的创建入口——只清草稿、打开对应对话框。
    fun openCreateExpertDialog() {
        editingExpertName = ""
        expertDraft = ""
        expertPromptDraft = ""
        expertGroupDraft = "默认"
        expertAvatarDraft = "✦"
        expertMascotDraft = "capybara"
        expertEnabledDraft = true
        expertSkillDraft = emptySet()
        expertTemperatureDraft = ""
        expertMaxTokensDraft = ""
        expertDescriptionDraft = ""
        expertDialogError = ""
        showExpertDialog = true
    }

    fun openCreateTeamDialog() {
        editingTeamId = ""
        teamDraftName = ""
        teamDraftDescription = ""
        teamDraftMembers = emptySet()
        showTeamDialog = true
    }
    val workflowUiState = remember(prefs) { WorkflowUiState(prefs) }

    DisposableEffect(appRuntime, workflowUiState) {
        appRuntime.agentApprovalCoordinator.setHandler { request ->
            withContext(Dispatchers.Main.immediate) {
                workflowUiState.enqueueApproval(request)
                workflowUiState.workflowApprovalVisible.value = true
            }
        }
        onDispose { appRuntime.agentApprovalCoordinator.setHandler(null) }
    }
    suspend fun refreshApprovalQueue(showNext: Boolean) {
        val pending = withContext(Dispatchers.IO) {
            appRuntime.agentApprovalCoordinator.pendingRequests()
        }
        withContext(Dispatchers.Main.immediate) {
            workflowUiState.setPendingApprovals(pending)
            workflowUiState.workflowApprovalVisible.value = showNext && pending.isNotEmpty()
        }
    }
    LaunchedEffect(appRuntime, workflowUiState) {
        refreshApprovalQueue(showNext = false)
    }
    var workflows by workflowUiState.workflows
    var agentApprovalPrompt by workflowUiState.agentApprovalPrompt
    var workflowApprovalVisible by workflowUiState.workflowApprovalVisible
    val dataTransferUiState = remember { DataTransferUiState() }
    var backupStatus by dataTransferUiState.backupStatus
    var pendingBackupUri by dataTransferUiState.pendingBackupUri
    var showBackupRestoreConfirm by dataTransferUiState.showBackupRestoreConfirm
    var voiceStatus by dataTransferUiState.voiceStatus
    // chatMediaStatus 已并入 status（Snackbar）：素材导入的进度与结果不再占输入框下方的常驻行。
    fun canWriteExpertDependents(expertName: String): Boolean {
        val teamsAllowed = expertTeams.filter { expertName in it.members }
            .all { canWriteProjectResource(ProjectResourceKind.TEAM, it.id) }
        val workflowsAllowed = workflows.filter { workflow ->
            workflow.steps.any { it.kind == WorkflowStepKind.EXPERT && it.targetId.ifBlank { it.title } == expertName }
        }.all { canWriteProjectResource(ProjectResourceKind.WORKFLOW, it.id) }
        return teamsAllowed && workflowsAllowed
    }
    // 第十轮第 3 项：资料页头卡改名（自建 Agent）——复用编辑弹窗的重命名规则：
    // 校验、项目写入权限、群聊/工作流引用改名、范围键改名、版本留痕，一项不少。
    fun renameExpertFromProfile(oldName: String, rawNewName: String) {
        val name = rawNewName.trim()
        if (name.isBlank() || name == oldName) return
        val validationError = ExpertCatalogRules.validateDefinition(
            name, expertPrompts[oldName].orEmpty(), oldName, experts
        )
        if (validationError != null) {
            status = validationError
            return
        }
        if (!canWriteProjectResource(ProjectResourceKind.EXPERT, oldName)) return
        if (!canWriteExpertDependents(oldName)) {
            status = "该 Agent 被其他只读群聊或工作流引用，不能在当前项目重命名。"
            return
        }
        val previousProfile = expertProfiles[oldName] ?: ExpertProfile()
        val profile = previousProfile.copy(version = ExpertRevisionCodec.bumpVersion(previousProfile.version))
        expertRevisions = (expertRevisions - oldName) + (name to
            (expertRevisions[oldName].orEmpty() + ExpertRevision(
                previousProfile.version, expertPrompts[oldName].orEmpty(), previousProfile,
                System.currentTimeMillis()
            )).takeLast(20))
        experts = experts.map { if (it == oldName) name else it }
        expertPrompts = (expertPrompts - oldName) + (name to expertPrompts[oldName].orEmpty())
        expertProfiles = (expertProfiles - oldName) + (name to profile)
        expertTeams = expertTeams.map { team ->
            team.copy(members = team.members.map { if (it == oldName) name else it })
        }
        workflows = ExpertCatalogRules.renameWorkflowReferences(workflows, oldName, name)
        val renamedScopes = ProjectResourceScopeStore.renameResourceScope(
            projectResourceScopes, ProjectResourceKind.EXPERT, oldName, name
        )
        val committed = prefs.edit().putString("experts", JSONArray(experts).toString())
            .putString("expert_prompts", expertPromptsToJson(expertPrompts))
            .putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles))
            .putString("expert_versions_v1", ExpertRevisionCodec.encode(expertRevisions))
            .putString("expert_teams_v1", expertTeamsToJson(expertTeams))
            .putString("workflows_v1", WorkflowDefinitionCodec.encode(workflows))
            .putString("project_resource_scopes_v1", ProjectResourceScopeStore.encode(renamedScopes))
            .commit()
        if (!committed) {
            status = "Agent 改名未能确认写入。"
            return
        }
        projectResourceScopes = renamedScopes
        if (selectedExpert == oldName) {
            selectedExpert = name
            prefs.edit().putString("selected_expert", selectedExpert).apply()
        }
        if (profileAgentName == oldName) profileAgentName = name
        status = "Agent 已改名：$name"
    }
    fun canWriteSkillDependents(skillName: String): Boolean {
        val dependents = SkillDependencyResolver.findDependents(skillName, skills, skillMetadata)
        if (dependents == null) {
            status = "技能依赖元数据损坏，已阻止重命名或删除，避免破坏依赖关系。"
            return false
        }
        if (dependents.isNotEmpty()) {
            status = "技能「$skillName」仍被以下技能依赖：${dependents.joinToString("、")}。请先调整依赖，再重命名或删除。"
            return false
        }
        val expertsAllowed = expertProfiles.filterValues { skillName in it.skillNames }.keys
            .all { canWriteProjectResource(ProjectResourceKind.EXPERT, it) }
        val workflowsAllowed = workflows.filter { workflow ->
            workflow.steps.any { it.kind == WorkflowStepKind.SKILL && it.targetId.ifBlank { it.title } == skillName }
        }.all { canWriteProjectResource(ProjectResourceKind.WORKFLOW, it.id) }
        val owners = ProjectResourceScopeStore.ownerProjectIds(projectResourceScopes, ProjectResourceKind.SKILL, skillName)
        val templatesAllowed = owners == null || "*" in owners || expertTemplates.none { skillName in it.profile.skillNames }
        if (!templatesAllowed) status = "该技能被全局 Agent 模板引用，不能在项目内单独重命名或删除。"
        return expertsAllowed && workflowsAllowed && templatesAllowed
    }
    fun canDisableSkill(skillName: String): Boolean {
        val dependents = SkillDependencyResolver.findDependents(skillName, skills, skillMetadata)
        if (dependents == null) {
            status = "技能依赖元数据损坏，已阻止停用。"
            return false
        }
        val activeDependents = dependents.filterNot { it in disabledSkills }
        if (activeDependents.isNotEmpty()) {
            status = "技能「$skillName」被启用中的技能依赖：${activeDependents.joinToString("、")}。请先处理依赖技能。"
            return false
        }
        return true
    }
    val chatListState = rememberLazyListState()
    var initialChatPositionRestored by remember { mutableStateOf(false) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            backupStatus = "正在导出本机数据…"
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = appRuntime.localBackupRepository.createBackup(prefs)
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("无法创建备份文件")
                    }
                }
                backupStatus = result.fold({ "备份已导出" }, { "导出失败：${it.message ?: "未知错误"}" })
            }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            pendingBackupUri = uri
            showBackupRestoreConfirm = true
        }
    }
    val chatMediaImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val importProjectId = activeProjectId
            val importConversationId = activeConversationId
            if (projectStorageReadOnly || importProjectId.isBlank()) {
                status = "当前项目不可写，未导入媒体素材。"
            } else {
                status = "正在导入媒体素材…"
                scope.launch {
                    val selectedUris = uris.take(10)
                    val results = withContext(Dispatchers.IO) {
                        selectedUris.map { uri ->
                            runCatching {
                                app.nestro.media.MediaProjectStore.importAsset(context, importProjectId, uri)
                            }
                        }
                    }
                    val imported = results.mapNotNull { it.getOrNull() }
                    val failedCount = results.count { it.isFailure } + (uris.size - selectedUris.size)
                    val attachedToCurrentDraft = imported.isNotEmpty() &&
                        activeProjectId == importProjectId && activeConversationId == importConversationId
                    if (attachedToCurrentDraft) {
                        // 文本类文件内容先在 IO 线程读好（buildString 不是挂起上下文）。
                        val fileTexts = withContext(Dispatchers.IO) {
                            imported.associate { asset ->
                                asset.id to app.nestro.media.MediaProjectStore.readTextFileContent(context, asset)
                            }
                        }
                        val attachmentNote = buildString {
                            append("已附加到当前项目素材库的素材，请按需理解和分析：")
                            imported.forEach { asset ->
                                append("\n- asset_id=").append(asset.id)
                                    .append("; name=").append(asset.displayName)
                                    .append("; kind=").append(asset.kind)
                                    .append("; mime=").append(asset.mimeType)
                                // 文本类文件内容直接随消息给模型；图片/视频/音频走内联媒体部件。
                                val fileText = fileTexts[asset.id]
                                if (fileText != null) {
                                    append("\n文件「").append(asset.displayName).append("」内容：\n").append(fileText)
                                }
                            }
                        }
                        draft = listOf(draft.trim(), if (draft.isBlank()) "请理解并分析我附加的媒体素材。" else "")
                            .filter { it.isNotBlank() }.joinToString("\n\n") + "\n\n" + attachmentNote
                        prefs.edit().putString("draft_$importConversationId", draft).apply()
                    }
                    status = when {
                        imported.isEmpty() -> "媒体导入失败：未能导入所选文件。"
                        failedCount > 0 && attachedToCurrentDraft -> "已导入并附加 ${imported.size} 个素材，另有 ${failedCount} 个文件导入失败或超出 10 个文件限制。"
                        failedCount > 0 -> "已导入 ${imported.size} 个素材，但当前会话已切换，未附加到输入框；另有 ${failedCount} 个文件导入失败或超出限制。"
                        attachedToCurrentDraft -> "已导入 ${imported.size} 个素材，已附加到输入框。"
                        else -> "已导入 ${imported.size} 个素材到原项目，但当前会话已切换，未附加到输入框。"
                    }
                }
            }
        }
    }
    val performBackupRestore: (Uri) -> Unit = { uri ->
        backupStatus = "正在恢复本机数据…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = appRuntime.localBackupRepository.readText(uri)
                    appRuntime.localBackupRepository.restoreBackup(prefs, raw)
                }
            }
            if (result.isSuccess) {
                automaticMemoryEnabled = prefs.getBoolean("automatic_memory_enabled", false)
                // Re-resolve below after the restored active project ID is applied.
                reasoningEffort = prefs.getString("reasoning_effort_v1", "low") ?: "low"
                modelUiState.initializeAsync()
                persistedConversationVersions.clear()
                conversations = ConversationPreferencesStore.loadConversations(prefs)
                projects = ProjectPreferencesStore.loadProjects(prefs)
                projectStorageReadOnly = false
                projectResourceScopes = ProjectResourceScopeStore.load(prefs)
                projectResourceScopesReadOnly = false
                activeProjectId = (prefs.getString("active_project_id", "default") ?: "default").takeIf { id -> projects.any { it.id == id && it.archivedAt == 0L } } ?: "default"
                automaticMemoryEnabled = ProjectMemorySettingsStore.isEnabled(prefs, activeProjectId)
                activeConversationId = (prefs.getString("active_conversation_id", "") ?: "").takeIf { id -> conversations.any { it.id == id } } ?: conversations.firstOrNull()?.id.orEmpty()
                messages = conversations.firstOrNull { it.id == activeConversationId }?.messages ?: ConversationPreferencesStore.loadMessages(prefs)
                draft = prefs.getString("draft_$activeConversationId", "") ?: ""
                globalMemory = prefs.getString("global_memory_v1", "") ?: ""
                memoryDraft = globalMemory
                experts = loadExperts(prefs)
                expertPrompts = loadExpertPrompts(prefs)
                expertProfiles = ExpertProfileCodec.decode(prefs.getString("expert_profiles_v1", "{}") ?: "{}")
                mainAssistantProfile = loadMainAssistantProfile(prefs)
                mainAssistantRolePrompt = prefs.getString("main_assistant_role_prompt_v1", "") ?: ""
                assistantDisplayName = prefs.getString("assistant_display_name_v1", "小轩") ?: "小轩"
                expertRevisions = ExpertRevisionCodec.decode(prefs.getString("expert_versions_v1", "{}") ?: "{}")
                expertTemplates = ExpertTemplateCodec.decode(prefs.getString("expert_templates_v1", "[]") ?: "[]")
                selectedExpert = ExpertCatalogRules.resolveSelection(prefs.getString("selected_expert", "通用助手") ?: "通用助手", experts, expertProfiles)
                prefs.edit().putString("selected_expert", selectedExpert).apply()
                expertTeams = loadExpertTeams(prefs)
                applyConversationContext(activeConversationId, activeProjectId)
                skills = loadSkills(prefs)
                skillMetadata = loadSkillMetadata(prefs)
                disabledSkills = loadDisabledSkills(prefs).intersect(skills.keys)
                if (selectedSkill in disabledSkills) selectedSkill = ""
                workflows = WorkflowDefinitionCodec.decode(prefs.getString("workflows_v1", "[]") ?: "[]")
                expertTeamRunHistory = ExpertTeamRunHistoryCodec.decode(prefs.getString("expert_team_runs_v1", "[]") ?: "[]")
                automaticMemories = withContext(Dispatchers.IO) { appRuntime.userMemoryRepository.list(activeProjectId) }
            }
            backupStatus = result.fold({ "恢复完成。备份不含 API Key；仅保留本机地址与型号匹配的密钥。" }, { "恢复失败：${it.message ?: "文件格式无效"}" })
        }
    }

    val importMemoryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            memoryStatus = "正在导入单条记忆…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= 32_768) { "记忆文件超过 32 KB，拒绝导入" }
                            output.write(buffer, 0, count)
                        }
                        String(output.toByteArray(), Charsets.UTF_8)
                    } ?: error("无法读取记忆文件")
                    appRuntime.userMemoryRepository.importOne(activeProjectId, raw)
                }
            }
            if (result.isSuccess) {
                automaticMemories = withContext(Dispatchers.IO) { appRuntime.userMemoryRepository.list(activeProjectId) }
                memoryStatus = if (result.getOrThrow()) "单条记忆已导入当前项目。" else "当前项目已存在相同记忆，未重复导入。"
            } else {
                memoryStatus = "导入失败：${result.exceptionOrNull()?.message ?: "文件格式无效"}"
            }
        }
    }

    val importTeamLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val result=withContext(Dispatchers.IO) { runCatching {
                val raw=context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("无法读取群聊文件")
                ExpertTeamBundleParser.parse(raw)
            } }
            result.fold({ pendingTeamBundle=it; teamImportStatus="" },{ teamImportStatus="导入失败：${it.message ?: "文件格式无效"}" })
        }
    }
    val exportTeamLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri==null) teamExportStatus="已取消群聊导出。"
        else scope.launch {
            val content=teamExportJson
            val result=withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) } ?: error("无法创建群聊文件")
            } }
            teamExportStatus=result.fold({ "群聊及成员角色已导出。" },{ "导出失败：${it.message ?: "未知错误"}" })
        }
    }

    val importExpertLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val result=withContext(Dispatchers.IO) { runCatching {
                val raw=context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("无法读取 Agent 文件")
                ExpertBundleParser.parse(raw,uri.lastPathSegment ?: "本地 Agent")
            } }
            result.fold({ pendingExpertBundle=it; expertImportStatus="" },{ expertImportStatus="导入失败：${it.message ?: "文件格式无效"}" })
        }
    }
    val exportExpertLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri==null) expertExportStatus="已取消 Agent 导出。"
        else scope.launch {
            val content=expertExportJson
            val result=withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) } ?: error("无法创建 Agent 文件")
            } }
            expertExportStatus=result.fold({ "Agent 配置已导出。" },{ "导出失败：${it.message ?: "未知错误"}" })
        }
    }

    val importTemplateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8_192)
                    var totalBytes = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        require(totalBytes <= 300_000) { "模板文件超过 300 KB" }
                        output.write(buffer, 0, count)
                    }
                    String(output.toByteArray(), Charsets.UTF_8)
                } ?: error("无法读取模板文件")
                ExpertTemplateBundleCodec.decode(raw)
            } }
            result.fold({ pendingTemplateBundle = it; templateStatus = "" }, { templateStatus = "模板导入失败：" + (it.message ?: "文件格式无效") })
        }
    }
    val exportTemplateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) templateStatus = "已取消模板导出。"
        else scope.launch {
            val content = templateExportJson
            val result = withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                    ?: error("无法创建模板文件")
            } }
            templateStatus = result.fold({ "Agent 模板已导出。" }, { "模板导出失败：" + (it.message ?: "未知错误") })
        }
    }

    // 改版第 f 步：上传自己的造型图当虚拟形象——只存内部存储一份副本，不上传云端；
    // 8 MB 上限，超了拒绝；失败只写状态行，不弹错。
    val mascotImagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val target = mascotUploadTarget
                    val file = File(
                        context.filesDir,
                        if (target == null) MASCOT_CUSTOM_FILE_NAME
                        else "mascot_custom_" + target.hashCode().toUInt().toString(16) + ".jpg"
                    )
                    var totalBytes = 0L
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(8_192)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                totalBytes += count
                                require(totalBytes <= 8_000_000) { "图片超过 8 MB" }
                                output.write(buffer, 0, count)
                            }
                        }
                    } ?: error("无法读取图片")
                    // 第十一轮第 7 项：验图可解码，坏图不许存成「已上传造型」假象。
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        file.delete()
                        error("这张图读不出来，换一张试试")
                    }
                    invalidateCustomMascotCache(file.absolutePath)
                    file.absolutePath
                }
            }
            result.fold(
                { path ->
                    val target = mascotUploadTarget
                    val base = if (target == null) mainAssistantProfile
                        else expertProfiles[target] ?: ExpertProfile()
                    updateAgentProfile(target, base.copy(mascot = "capybara", customMascotPath = path))
                },
                { status = "造型图保存失败：" + (it.message ?: "文件格式无效") },
            )
        }
    }

    val importSkillLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val raw = context.contentResolver.openInputStream(uri)?.use { SkillBundleParser.readUtf8Bounded(it) }
                            ?: error("无法读取技能文件")
                        SkillBundleParser.parse(raw, uri.lastPathSegment ?: "本地技能")
                    }
                }
                result.fold(
                    { pendingSkillBundle = it; showSkillImportDialog = true; skillImportStatus = "" },
                    { skillImportStatus = "导入失败：${it.message ?: "文件格式无效"}" }
                )
            }
        }
    }

    val exportSkillLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) {
            skillExportStatus = "已取消技能导出。"
        } else {
            val content = skillExportJson
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(content.toByteArray(Charsets.UTF_8))
                        } ?: error("无法创建技能文件")
                    }
                }
                skillExportStatus = result.fold(
                    { "技能包已导出，可在另一台设备导入。" },
                    { "导出失败：${it.message ?: "未知错误"}" }
                )
            }
        }
    }

    LaunchedEffect(page, activeProjectId) {
        if (page != "memory") memoriesLoaded = false
    }
    MemoryPageLoadEffect(
        page = page,
        activeProjectId = activeProjectId,
        loadMemories = { projectId ->
            withContext(Dispatchers.IO) {
                runCatchingCancellable { appRuntime.userMemoryRepository.list(projectId) }.getOrDefault(emptyList())
            }
        },
        onMemoriesLoaded = {
            automaticMemories = it
            memoriesLoaded = true
        },
        onResetEdits = { memoryEdits = emptyMap() }
    )

    // 启动恢复首次确立会话 id 时（上一 id 为空），不要用持久化草稿覆盖用户已输入的文字：
    // 输入框只在会话 id 非空时才持久化草稿，恢复完成前输入的文字只在内存里，
    // 此时按新 id 从 prefs 取草稿会得到空串、把已输入的文字抹掉，点发送后 prompt 为空被静默吞掉。
    // 用户主动切会话一定是“非空 → 非空”，仍按原逻辑加载目标会话的持久化草稿。
    var lastConversationIdForDraft by remember { mutableStateOf("") }
    LaunchedEffect(activeConversationId) {
        recallSources = emptyList()
        if (lastConversationIdForDraft.isNotBlank()) {
            draft = if (activeConversationId.isBlank()) "" else prefs.getString("draft_$activeConversationId", "") ?: ""
        }
        lastConversationIdForDraft = activeConversationId
    }

    LaunchedEffect(Unit) {
        // 恢复是异步的：启动后用户可能已切到别的会话（例如新建对话）；记下 effect 启动时的会话 id，
        // 恢复完成时若会话已变，不再用恢复结果覆盖当前会话——否则会把刚建的新会话切回旧会话，
        // 输入的草稿被草稿恢复 effect 抹掉、消息发进旧会话的长列表底部，发送会静默落空。
        val conversationIdAtEffectStart = activeConversationId
        try {
            appRuntime.ensureBackupRestoreRecovered()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            status = "检测到未完成的备份恢复，自动回滚失败：" + (error.message ?: "未知错误")
            return@LaunchedEffect
        }
        modelUiState.initializeAsync()
        val startup = appRuntime.conversationStartupCoordinator.restore(prefs)
        // #2124：restore() 挂起后可能续在 IO 工作线程上置态，测试帧时钟会把重组也带到该线程，首次组合 LazyColumn 时 Choreographer 无 Looper 而崩；置态收敛到主线程（生产上本就主线程，无行为变化）。
        withContext(Dispatchers.Main.immediate) {
            // 恢复快照取自恢复开始前：恢复期间新建的会话不在快照里，直接覆盖会把它从列表抹掉。
            val conversationsBeforeRestore = conversations
            conversations = startup.conversations
            projects = startup.projects
            projectStorageReadOnly = startup.projectStorageReadOnly
            activeProjectId = startup.activeProjectId
            automaticMemoryEnabled = ProjectMemorySettingsStore.isEnabled(prefs, activeProjectId)
            // 恢复完成前会话已变（用户/测试新建了对话）时，不再用恢复的旧 id 覆盖当前会话。
            val switchedDuringRestore = activeConversationId != conversationIdAtEffectStart
            if (!switchedDuringRestore) {
                activeConversationId = startup.activeConversationId
                applyConversationContext(activeConversationId, activeProjectId)
            } else {
                // 恢复期间新建的会话接回列表首部（新建记录在前，与新建时 prepend 的顺序一致），
                // 否则新会话只剩 id 在内存里、记录却不在列表中，后续保存与展示都会错位。
                val snapshotIds = startup.conversations.map { it.id }.toSet()
                val createdDuringRestore = conversationsBeforeRestore.filter { it.id !in snapshotIds }
                if (createdDuringRestore.isNotEmpty()) conversations = createdDuringRestore + conversations
            }
            // 启动恢复是异步的：若用户在恢复完成前已发送消息，恢复结果不得用旧消息覆盖当前会话，否则首条消息会闪没。
            // 会话已变时同样不得注入旧会话的消息——新会话视图里会凭空出现旧会话的长列表，发送追加到底部、气泡屏外不可见。
            // 续诊（#2031）：内存里的 switchedDuringRestore 只认 effect 启动时记下的会话 id 一道信号；
            // 新建/切换会话的处理是同步写 prefs 的，应用前再以 prefs 当前活动会话 id 复核一次——
            // 两道信号任一说会话已变，就不注入恢复的旧消息。正常路径两值一致，行为不变。
            val prefsActiveIdAtApply = prefs.getString("active_conversation_id", "").orEmpty()
            if (messages.isEmpty() && !switchedDuringRestore && prefsActiveIdAtApply == startup.activeConversationId) messages = startup.messages
            persistedConversationVersions.clear()
            persistedConversationVersions.putAll(startup.persistedConversationVersions)
            databaseReady = startup.databaseReady
            startup.statusMessage?.let { status = it }
            globalMemory = prefs.getString("global_memory_v1", "") ?: ""
            memoryDraft = globalMemory
            experts = loadExperts(prefs)
            applyConversationContext(activeConversationId, activeProjectId)
            expertPrompts = loadExpertPrompts(prefs)
        }
        val recoveryConversationId = activeConversationId
        val recoveredChat = withContext(Dispatchers.IO) {
            appRuntime.chatRequestRecoveryCoordinator.recover(
                preferences = prefs,
                conversations = conversations,
                databaseReady = databaseReady,
                activeConversationId = recoveryConversationId
            )
        }
        // #2124：recover() 挂起后可能续在 IO 工作线程上置态，测试帧时钟会把重组也带到该线程，首次组合 LazyColumn 时 Choreographer 无 Looper 而崩；置态收敛到主线程。
        withContext(Dispatchers.Main.immediate) {
            // recover() 是挂起点：恢复期间用户仍可能新建/切换会话，前面算出的 switchedDuringRestore
            // 只覆盖到 restore() 结束，须按 recover() 返回时的会话 id 重算，否则恢复结果会把
            // 恢复期间新建的会话记录从列表抹掉、把旧会话消息与草稿盖回当前视图，发送再次静默落空。
            val switchedDuringRecovery = activeConversationId != conversationIdAtEffectStart
            // 恢复协调器返回的列表同样可能不含恢复期间新建的会话：会话已变时把当前列表里多出的记录接回。
            val conversationsBeforeRecovery = conversations
            conversations = recoveredChat.conversations
            if (switchedDuringRecovery) {
                val recoveredIds = recoveredChat.conversations.map { it.id }.toSet()
                val keptDuringRecovery = conversationsBeforeRecovery.filter { it.id !in recoveredIds }
                if (keptDuringRecovery.isNotEmpty()) conversations = keptDuringRecovery + conversations
            }
            if (!switchedDuringRecovery) {
                // 续诊（#2031）：恢复的旧消息只属于 recover() 调用时那个会话；调用后挂起期间用户仍可能
                // 新建/切换会话，应用前以当前内存会话 id 与 prefs 活动会话 id 双重核对——任一对不上
                // 就不把旧消息与草稿盖回当前视图。正常路径三值一致，行为不变。
                val prefsActiveIdAtRecoveryApply = prefs.getString("active_conversation_id", "").orEmpty()
                if (prefsActiveIdAtRecoveryApply == recoveryConversationId && activeConversationId == recoveryConversationId) {
                    recoveredChat.activeMessages?.let { messages = it }
                    recoveredChat.restoredPrompt?.let { draft = it }
                }
            }
            if (recoveredChat.interrupted) {
                status = "上次请求中断，已恢复输入和已接收内容，可重新发送"
            }
            // Process-level AgentTaskCoordinator recovery is owned by NestroApplication.onCreate().
            // 第十一轮第 9 项：进软件不播报正常状态——模型配好了就静默，
        // 此前弹「模型已就绪」（Adrian 听到的「本地模型已链接」）删掉。
        if (config.apiKey.isNotBlank() && config.model.isNotBlank() && status == "尚未配置模型") status = ""
        }
        withContext(Dispatchers.IO) {
            val snap = AdbPairingState.ensureLoaded(context)
            if (snap.paired &&
                !virtualDisplayController.helperConnected &&
                !snap.inProgress &&
                snap.lastError == null
            ) {
                runCatching { virtualDisplayController.connectAndActivateWithRetry() }
            }
        }
    }

    ConversationSnapshotPersistenceEffect(
        databaseReady = databaseReady,
        conversations = conversations,
        projects = projects,
        persistSnapshot = { conversationSnapshot, projectSnapshot ->
            appRuntime.conversationPersistenceService.persist(
                prefs = prefs,
                conversations = conversationSnapshot,
                projects = projectSnapshot,
                knownVersions = persistedConversationVersions.toMap(),
                snapshotTimestamp = prefs.getLong("local_snapshot_saved_at", 0L)
            )
            val persistedIds = conversationSnapshot.mapTo(mutableSetOf()) { it.id }
            persistedConversationVersions.keys.toList().filterNot { it in persistedIds }
                .forEach { persistedConversationVersions.remove(it) }
            conversationSnapshot.forEach { persistedConversationVersions[it.id] = it.hashCode() }
        },
        onFailure = { status = "本地数据保存失败：${it.message ?: "未知错误"}" }
    )


    fun refreshActiveRegistryConfig(updatedRegistry: ModelRegistry) {
        if (activeRegistryModelId.isBlank()) return
        val activeConfig = ModelRequestConfigurationSelector.buildRegistryRequestConfigs(
            registry = updatedRegistry,
            activeModelId = activeRegistryModelId,
            failoverEnabled = false,
            readKey = modelRepository::readApiKey
        ).firstOrNull()
        if (activeConfig != null) {
            config = activeConfig
            modelRepository.writeActiveConfig(config)
        } else {
            activeRegistryModelId = ""
            activeModelProfileId = ""
            config = ModelConfig("", "", "")
            modelRepository.clearActiveConfig()
            prefs.edit().remove("active_model_registry_id").remove("active_model_profile_id").remove("base_url").remove("model").apply()
        }
    }

    val selectableModelProfileIds =
        ModelRequestConfigurationSelector.selectableLegacyProfileIds(modelRegistry)
    val activeReasoningModelId = activeRegistryModelId.ifBlank {
        activeModelProfileId.takeIf { it.isNotBlank() }?.let { "legacy-model-$it" }.orEmpty()
    }
    val requestModelConfigs = ModelRequestConfigurationSelector.buildRegistryRequestConfigs(
        registry = modelRegistry,
        activeModelId = activeReasoningModelId,
        failoverEnabled = modelFailoverEnabled,
        reasoningEffort = reasoningEffort,
        readKey = modelRepository::readApiKey
    )

    // 第十轮第 3 项：该 Agent 的模型——modelProfileId 非空时按它选已配置模型，
    // 空（跟随全局）或所选模型已删/无 Key 时回落全局当前模型，不中断对话。
    fun modelConfigsForAgent(profile: ExpertProfile?): List<ModelConfig> {
        val modelId = profile?.modelProfileId.orEmpty()
        if (modelId.isBlank()) return requestModelConfigs
        return ModelRequestConfigurationSelector.buildRegistryRequestConfigs(
            registry = modelRegistry,
            activeModelId = modelId,
            failoverEnabled = modelFailoverEnabled,
            reasoningEffort = reasoningEffort,
            readKey = modelRepository::readApiKey
        ).ifEmpty { requestModelConfigs }
    }

    val requestUsageModelIds = requestModelConfigs.associateWith { usedConfig ->
        ModelRequestConfigurationSelector.usageStatsId(modelRegistry, usedConfig)
    }

    fun usageProfileId(usedConfig: ModelConfig): String? =
        requestUsageModelIds[usedConfig]
            ?: modelProfiles.firstOrNull { profile ->
                profile.baseUrl == usedConfig.baseUrl && profile.model == usedConfig.model &&
                    modelRepository.readProfileKey(profile.id) == usedConfig.apiKey
            }?.id

    val recordModelUsage: (ModelConfig, Int, Int) -> Unit = { usedConfig, inputTokens, outputTokens ->
        scope.launch {
            val usageId = usageProfileId(usedConfig)
            if (usageId != null) {
                val latest = ModelUsageStatsCodec.decode(prefs.getString("model_usage_v1", "{}").orEmpty())
                modelUsage = ModelUsageStatsCodec.recordEstimatedTokens(
                    latest, usageId, inputTokens, outputTokens
                )
                prefs.edit().putString("model_usage_v1", ModelUsageStatsCodec.encode(modelUsage)).apply()
            }
        }
    }

    val recordProviderModelUsage: (ModelConfig, Int, Int) -> Unit = { usedConfig, inputTokens, outputTokens ->
        scope.launch {
            val usageId = usageProfileId(usedConfig)
            if (usageId != null) {
                val latest = ModelUsageStatsCodec.decode(prefs.getString("model_usage_v1", "{}").orEmpty())
                modelUsage = ModelUsageStatsCodec.recordProviderUsage(
                    latest, usageId, inputTokens, outputTokens
                )
                prefs.edit().putString("model_usage_v1", ModelUsageStatsCodec.encode(modelUsage)).apply()
            }
        }
    }

    val sendPrompt: (String) -> Unit = send@{ rawPrompt ->
        val prompt = rawPrompt.trim()
        if (prompt.isBlank() || busy) return@send
        draft = ""
        prefs.edit().remove("draft_$activeConversationId").apply()
        // 第十一轮第 3 项：语音气泡松手时已进列表（pending），转写回填后复用同一条触发回复，
        // 内容保留 done 标记（时长/音频/转写都在）；复用时同步更新 content（旧钩子不更新的缺口一并修）。
        val lastUser = messages.lastOrNull()?.takeIf { it.role == "user" }
        val reuseLastUser = reuseLastUserOnSend && lastUser != null
        val userContent = if (reuseLastUser && VoiceMessageMarker.parse(lastUser!!.content) != null) {
            lastUser.content
        } else {
            prompt
        }
        val user = if (reuseLastUser) {
            lastUser!!.copy(content = userContent)
        } else {
            ChatMessage(UUID.randomUUID().toString(), "user", userContent)
        }
        reuseLastUserOnSend = false
        messages = if (reuseLastUser) messages.dropLast(1) + user else messages + user
        conversations = ConversationPreferencesStore.saveConversationMessages(prefs, activeConversationId, messages, activeProjectId, conversations)
        // 创建意图关键词双语兼容：用户说「创建专家」也要认（输入理解，不可见文案）；新词是 Agent。
        val creationKind = when {
            isCreationIntent(prompt, "专家") || isCreationIntent(prompt, "Agent") || isCreationIntent(prompt, "agent") -> "expert"
            isCreationIntent(prompt, "技能") -> "skill"
            else -> ""
        }
        if (creationKind.isNotBlank() && config.apiKey.isNotBlank() && config.model.isNotBlank()) {
            busy = true
            stopRequested = false
            status = if (creationKind == "expert") "正在设计 Agent…" else "正在设计技能…"
            val requestConversationId = activeConversationId
            val requestProjectId = activeProjectId
            val requestHistory = messages.toList()
            val existingNames = if (creationKind == "expert") experts.joinToString("、") else skills.keys.joinToString("、")
            scope.launch {
                // 第五轮第 6 项：能力草案生成调用的 token 累计，回复落定后附到助手消息上。
                val turnTokensUsed = java.util.concurrent.atomic.AtomicInteger(0)
                val turnTokensSeen = java.util.concurrent.atomic.AtomicBoolean(false)
                val recordTurnUsage: (ModelConfig, Int, Int) -> Unit = { usedConfig, inputTokens, outputTokens ->
                    turnTokensUsed.addAndGet(inputTokens + outputTokens)
                    turnTokensSeen.set(true)
                    recordModelUsage(usedConfig, inputTokens, outputTokens)
                }
                try {
                // P0 #3：技能先走可执行插件线——模型把需求编成声明式插件 JSON，校验通过后打开预览，
                // 安装并启用即注册为 plugin.* 工具，下次派活可直接调用；走不通（需求无法编成现有
                // 工具组合等）时回落到提示词技能，保持旧行为，不让用户空手而归。Agent 仍走提示词草案。
                val pluginGenerated = if (creationKind == "skill") runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        GeneratedPluginFactory(
                            GeneratedPluginDraftTransport { configs, history, systemPrompt, onUsage ->
                                appRuntime.chatExecutionService.completeWithFallback(
                                    configs, history, systemPrompt, onUsage = onUsage
                                )
                            }
                        ).generate(
                            request = prompt,
                            existingPluginIds = GeneratedPluginStore(appRuntime).list().map { it.id }.toSet(),
                            discovery = appRuntime.agentToolCatalog,
                            configs = requestModelConfigs,
                            onUsage = recordTurnUsage
                        )
                    }
                } else null
                val generated = if (pluginGenerated != null && pluginGenerated.isSuccess) null else runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        appRuntime.capabilityDraftCoordinator.generate(
                            kind = creationKind,
                            prompt = prompt,
                            existingNames = existingNames,
                            modelConfigs = requestModelConfigs,
                            onUsage = recordTurnUsage
                        )
                    }
                }
                val assistantText = when {
                    stopRequested -> "能力设计已停止。"
                    pluginGenerated != null && pluginGenerated.isSuccess -> "可执行技能草案已生成，已打开预览。检查步骤后安装并启用，下次派活就能直接调用它。"
                    generated != null && generated.isSuccess -> "草案已生成，已打开预览。你可以修改指令，确认后才会保存。"
                    else -> "生成失败：${generated?.exceptionOrNull()?.message ?: pluginGenerated?.exceptionOrNull()?.message ?: "请检查模型是否支持正常文本回复"}"
                }
                val completedHistory = attachTurnTokensToLastAssistant(
                    requestHistory + ChatMessage(UUID.randomUUID().toString(), "assistant", assistantText),
                    turnTokensUsed.get().takeIf { turnTokensSeen.get() }
                )
                conversations = ConversationPreferencesStore.saveConversationMessages(prefs, requestConversationId, completedHistory, requestProjectId, conversations)
                if (activeConversationId == requestConversationId) messages = completedHistory
                if (!stopRequested && pluginGenerated != null && pluginGenerated.isSuccess) {
                    generatedPluginDraft = pluginGenerated.getOrThrow()
                    pluginDraftError = ""
                    status = "草案待你确认"
                } else if (!stopRequested && generated != null && generated.isSuccess) {
                    val definition = generated.getOrThrow()
                    if (creationKind == "expert") {
                        expertDraft = definition.first
                        expertPromptDraft = definition.second
                        showExpertDialog = true
                    } else {
                        skillDraftName = definition.first
                        skillDraftPrompt = definition.second
                        showSkillDialog = true
                    }
                    status = "草案待你确认"
                } else {
                    status = if (stopRequested) "" else "能力设计失败"
                }
                busy = false
                stopRequested = false
                } finally {
                    busy = false
                    stopRequested = false
                }
            }
            return@send
        }
        // 第十一轮第 7 项：全局没配但当前 Agent 配了专属模型时也能发，不被全局门拦死。
        val gateProfile = if (selectedExpert != "通用助手" && selectedTeamId.isBlank())
            expertProfiles[selectedExpert] ?: ExpertProfile() else mainAssistantProfile
        if ((config.apiKey.isBlank() || config.model.isBlank()) &&
            modelConfigsForAgent(gateProfile).isEmpty()
        ) {
            status = "请先配置模型 API"
            messages = messages + ChatMessage(UUID.randomUUID().toString(), "assistant", "还没有配置模型。进入「模型管理」，填写兼容 OpenAI Chat Completions 的 API 地址、模型名称和 Key。")
            conversations = ConversationPreferencesStore.saveConversationMessages(prefs, activeConversationId, messages, activeProjectId, conversations)
        } else {
            busy = true
            stopRequested = false
            teamRunStatus = ""
            teamMemberStatuses = emptyMap()
            activeProjectPlan = null
            activeProjectPlanConversationId = ""
            val requestConversationId = activeConversationId
            val requestProjectId = activeProjectId
            val requestHistory = messages.toList()
            val previousAssistant = pendingAssistantRevision
            pendingAssistantRevision = null
            val restoredRequest = ChatRequestStateStore.load(prefs)?.takeIf { it.status == "restored" }
            val resumableRequest = restoredRequest?.takeIf {
                previousAssistant == null &&
                    it.conversationId == requestConversationId &&
                    it.projectId == requestProjectId &&
                    it.prompt.trim() == prompt
            }
            val assistantId = previousAssistant?.id ?: resumableRequest?.requestId ?: UUID.randomUUID().toString()
            if (restoredRequest != null && resumableRequest == null) {
                scope.launch(Dispatchers.IO) {
                    appRuntime.agentApprovalCoordinator.endScopeAndAudit(restoredRequest.requestId, "CANCELLED")
                }
            }
            activeRequestId = assistantId
            activeRequestConversationId = requestConversationId
            val requestReadableProjectIds = if (!projectResourceScopesReadOnly) ProjectAccessControlStore.readableSourceProjects(
                prefs, requestProjectId, projects.filter { it.archivedAt == 0L }.map { it.id }.toSet()
            ) else emptySet()
            val requestSelectedTeamId = selectedTeamId.takeIf { teamId ->
                val team = expertTeams.firstOrNull { it.id == teamId }
                !projectResourceScopesReadOnly && team != null &&
                    ProjectResourceScopeStore.isTeamVisibleFromProjects(
                        projectResourceScopes, teamId, team.members, requestProjectId, requestReadableProjectIds
                    )
            }.orEmpty()
            val requestSelectedExpert = selectedExpert.takeIf {
                !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.EXPERT, it, requestProjectId, requestReadableProjectIds)
            } ?: "通用助手"
            val requestSelectedSkill = selectedSkill.takeIf {
                !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.SKILL, it, requestProjectId, requestReadableProjectIds)
            }.orEmpty()
            val requestExecutionAuthorization = ChatExecutionAuthorization(taskModeEnabled, requestSelectedTeamId)
            val requestExpertTeams = expertTeams.filter { team ->
                !projectResourceScopesReadOnly &&
                    ProjectResourceScopeStore.isTeamVisibleFromProjects(
                        projectResourceScopes, team.id, team.members, requestProjectId, requestReadableProjectIds
                    )
            }
            val requestTeamMemberNames = requestExpertTeams.flatMap { it.members }.toSet()
            val requestExpertProfiles = expertProfiles.filterKeys {
                !projectResourceScopesReadOnly && (it in requestTeamMemberNames ||
                    ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.EXPERT, it, requestProjectId, requestReadableProjectIds))
            }
            val requestExpertPrompts = expertPrompts.filterKeys {
                !projectResourceScopesReadOnly && (it in requestTeamMemberNames ||
                    ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.EXPERT, it, requestProjectId, requestReadableProjectIds))
            }
            val visibleRequestSkills = skills.filterKeys {
                !projectResourceScopesReadOnly &&
                    ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.SKILL, it, requestProjectId, requestReadableProjectIds)
            }
            val requestSkills = SkillDependencyResolver.filterSatisfiedSkills(
                visibleRequestSkills, skillMetadata, disabledSkills
            )
            val requestDisabledSkills = disabledSkills.toSet() + (visibleRequestSkills.keys - requestSkills.keys)
            val requestExperts = experts.filter {
                !projectResourceScopesReadOnly && (it in requestTeamMemberNames ||
                    ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.EXPERT, it, requestProjectId, requestReadableProjectIds))
            }.toSet()
            val requestProjectInstructions = projects.firstOrNull { it.id == requestProjectId }?.instructions.orEmpty()
            val requestAutomaticMemoryEnabled = automaticMemoryEnabled
            val requestStartedAt = System.currentTimeMillis()
            ChatRequestStateStore.save(prefs, assistantId, requestConversationId, requestProjectId, prompt, "", requestStartedAt)
            // 第十一轮第 7 项：资料页设置（该 Agent 的模型/Temperature/Token/角色/挂载技能）
            // 是这个 Agent 本身的属性，与任务模式无关——任务模式只管工具授权。
            // 此前这里要求 taskModeEnabled，关掉任务模式后选中的 Agent 设置全被主助手顶掉。
            val requestExpertProfile = requestExpertProfiles[requestSelectedExpert]?.takeIf { it.enabled && requestExecutionAuthorization.selectedTeamId.isBlank() }
            // 选了自建 Agent 但它还没有资料记录时用空资料（跟随全局/模型默认），不许串主助手的参数。
            val requestAgentProfile = when {
                requestSelectedExpert != "通用助手" && requestExecutionAuthorization.selectedTeamId.isBlank() ->
                    requestExpertProfile ?: ExpertProfile()
                else -> mainAssistantProfile
            }
            val baseSystemContext = listOf(
                // 第五轮：出厂常驻核固定前置——小轩出厂就带人格、说话方式与记忆骨架。
                ResidentAssistantCore.build(assistantDisplayName),
                // 第十轮第 3 项：主助手资料页的角色与挂载技能（与自建 Agent 同构）；
                // 选了自建 Agent/群聊时不注入，免得两套角色打架。
                if (requestSelectedExpert == "通用助手" && requestExecutionAuthorization.selectedTeamId.isBlank()) mainAssistantRolePrompt else "",
                if (requestSelectedExpert == "通用助手" && requestExecutionAuthorization.selectedTeamId.isBlank()) ExpertProfileCodec.skillContext(mainAssistantProfile, requestSkills, requestDisabledSkills, skillMetadata) else "",
                if (globalMemory.isNotBlank()) "全局记忆（用户自己记下的背景资料，回答时优先参考）：\n" + globalMemory.take(1600) else "",
                if (requestSelectedExpert != "通用助手" && requestExecutionAuthorization.selectedTeamId.isBlank() && requestExpertProfiles[requestSelectedExpert]?.enabled != false) requestExpertPrompts[requestSelectedExpert].orEmpty().ifBlank { ExpertTeamDefaults.rolePrompt(selectedExpert) } else "",
                if (requestSelectedExpert != "通用助手" && requestExecutionAuthorization.selectedTeamId.isBlank()) ExpertProfileCodec.skillContext(requestExpertProfiles[requestSelectedExpert], requestSkills, requestDisabledSkills, skillMetadata) else "",
                requestProjectInstructions,
                if (manualExpertSelection.size in 2..4) {
                    "用户已在 Agent 中心主动选择以下 Agent，本轮若任务需要 Agent 协作，应优先使用这些成员：" + manualExpertSelection.filter { it in requestExperts }.joinToString("、")
                } else "",
                if (requestExperts.count { name -> requestExpertProfiles[name]?.enabled != false } >= 2) {
                    "当前项目可用 Agent 目录（主模型可按任务需要自动组队）：\n" + requestExperts
                        .filter { requestExpertProfiles[it]?.enabled != false }
                        .sorted()
                        .take(24)
                        .joinToString("\n") { name ->
                            val role = requestExpertPrompts[name].orEmpty().ifBlank { ExpertTeamDefaults.rolePrompt(name) }
                            val skillContext = ExpertProfileCodec.skillContext(requestExpertProfiles[name], requestSkills, requestDisabledSkills, skillMetadata)
                            "- Agent：$name\n  角色：${role.take(900)}\n  专属技能：${skillContext.take(700)}"
                        }.take(8_000)
                } else "",
                requestSkills[requestSelectedSkill].orEmpty().takeIf { requestExecutionAuthorization.taskModeEnabled && requestSelectedSkill !in requestDisabledSkills }.orEmpty()
            ).filter { it.isNotBlank() }.joinToString("\n\n").take(12000)
            // P0 #4：Phone Agent 规划回调抽成 val，主执行与单 Agent 独立调用共用同一份授权逻辑。
            val requestPlanPhoneAgent: suspend (Map<String, String>) -> app.nestro.agent.AgentToolResult = { toolArguments ->
                if (!requestExecutionAuthorization.shouldExecutePhoneAgent()) {
                    app.nestro.agent.AgentToolResult(false, error = "当前请求没有获得 Phone Agent 任务模式授权，未创建设备任务。")
                } else {
                    val phoneGoal = toolArguments["goal"]?.trim()?.takeIf(String::isNotBlank) ?: prompt
                    val phonePlan = PhoneAgentPlanner.plan(phoneGoal)
                    if (!PhoneAgentPlanner.shouldCreateTask(requestExecutionAuthorization.taskModeEnabled, phonePlan)) {
                        app.nestro.agent.AgentToolResult(false, error = "当前目标不需要 Phone Agent 后台设备任务，未创建任务。")
                    } else {
                        val dispatched = withContext(Dispatchers.IO) {
                            appRuntime.phoneAgentTaskService.createAndScheduleIfAuthorized(
                                requestProjectId,
                                requestConversationId,
                                phonePlan
                            )
                        }
                        val created = dispatched.task
                        val message = if (dispatched.gate == app.nestro.phone.PhoneAgentDispatchGate.READY) {
                            "已创建并加入后台队列的 Phone Agent 任务（${created.id}），当前状态：${created.status}。实际设备操作仍按任务权限与风险步骤执行。"
                        } else {
                            "已创建 Phone Agent 任务（${created.id}），暂未加入队列。${dispatched.gate.guidance()}"
                        }
                        app.nestro.agent.AgentToolResult(true, output = message)
                    }
                }
            }
            scope.launch {
                // 第五轮第 6 项：本轮模型调用的 token 累计（单 Agent、主执行、群聊成员调用都算在同一条回复头上），
                // 回复落定后附到最后一条助手消息上；并发调用用原子计数防丢。
                val turnTokensUsed = java.util.concurrent.atomic.AtomicInteger(0)
                val turnTokensSeen = java.util.concurrent.atomic.AtomicBoolean(false)
                val recordTurnUsage: (ModelConfig, Int, Int) -> Unit = { usedConfig, inputTokens, outputTokens ->
                    turnTokensUsed.addAndGet(inputTokens + outputTokens)
                    turnTokensSeen.set(true)
                    recordModelUsage(usedConfig, inputTokens, outputTokens)
                }
                try {
                if (stopRequested) {
                    val stoppedHistory = requestHistory + ChatMessage(assistantId, "assistant", "已停止生成。")
                    conversations = ConversationPreferencesStore.saveConversationMessages(prefs, requestConversationId, stoppedHistory, requestProjectId, conversations)
                    if (activeConversationId == requestConversationId) messages = stoppedHistory
                    ChatRequestStateStore.clear(prefs)
                    status = ""
                    busy = false
                    activeRequestId = ""
                    activeRequestConversationId = ""
                    stopRequested = false
                    return@launch
                }
                // P0 #4：选中的单 Agent 先走一次独立模型调用（复用协调器，与群聊成员调用同一条线），
                // 成果交回主模型整合、核验并交付；Agent 调用失败或无产出时回落为原有提示词注入，不中断主对话。
                val singleExpertName = requestSelectedExpert.takeIf {
                    shouldRunSingleExpertIndependently(
                        it,
                        requestExecutionAuthorization.taskModeEnabled,
                        requestExecutionAuthorization.selectedTeamId,
                        requestExpertProfile != null
                    )
                }
                val singleExpertProfile = singleExpertName?.let { requestExpertProfiles[it] }
                val singleExpertOutput = if (singleExpertName != null && singleExpertProfile != null) {
                    val expertSystemContext = singleExpertSystemContext(
                        singleExpertName,
                        requestExpertPrompts[singleExpertName].orEmpty().ifBlank { ExpertTeamDefaults.rolePrompt(singleExpertName) },
                        ExpertProfileCodec.skillContext(singleExpertProfile, requestSkills, requestDisabledSkills, skillMetadata),
                        requestProjectInstructions
                    )
                    status = "Agent「$singleExpertName」正在独立处理…"
                    val expertExecution = try {
                        withContext(Dispatchers.IO) {
                            appRuntime.chatRequestExecutionCoordinator.execute(
                                request = ChatRequestExecutionRequest(
                                    requestId = UUID.nameUUIDFromBytes(
                                        "single-expert:$assistantId:$singleExpertName".toByteArray(Charsets.UTF_8)
                                    ).toString(),
                                    conversationId = requestConversationId,
                                    projectId = requestProjectId,
                                    prompt = prompt,
                                    startedAt = System.currentTimeMillis(),
                                    history = ChatRequestPolicy.boundedChatHistory(requestHistory, expertSystemContext),
                                    modelConfigs = modelConfigsForAgent(singleExpertProfile),
                                    baseSystemContext = expertSystemContext,
                                    taskModeEnabled = true,
                                    expertTeamEnabled = false,
                                    parentTaskId = assistantId,
                                    temperature = singleExpertProfile.temperature,
                                    maxTokens = singleExpertProfile.maxTokens,
                                    previousAssistant = null,
                                    shouldStop = { stopRequested }
                                ),
                                onUsage = recordTurnUsage,
                                onProviderUsage = recordProviderModelUsage,
                                planPhoneAgent = requestPlanPhoneAgent,
                                runExpertTeam = { _, _ -> "单 Agent 独立执行内不再拉起群聊。" },
                                onPartialAnswer = {}
                            )
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        null
                    }
                    expertExecution?.finalization
                        ?.takeIf { it.status == ChatResponseStatus.SUCCESS }
                        ?.finalText?.takeIf { it.isNotBlank() }?.take(8_000)
                } else null
                val effectiveBaseSystemContext = if (singleExpertName != null && singleExpertOutput != null) {
                    listOf(baseSystemContext, singleExpertResultSection(singleExpertName, singleExpertOutput))
                        .filter { it.isNotBlank() }.joinToString("\n\n").take(24_000)
                } else baseSystemContext
                val execution = appRuntime.chatRequestExecutionCoordinator.execute(
                    request = ChatRequestExecutionRequest(
                        requestId = assistantId,
                        conversationId = requestConversationId,
                        projectId = requestProjectId,
                        prompt = prompt,
                        startedAt = requestStartedAt,
                        history = requestHistory,
                        modelConfigs = modelConfigsForAgent(requestAgentProfile),
                        baseSystemContext = effectiveBaseSystemContext,
                        taskModeEnabled = requestExecutionAuthorization.taskModeEnabled,
                        expertTeamEnabled = requestExperts.count { name -> requestExpertProfiles[name]?.enabled != false } >= 2,
                        temperature = requestAgentProfile.temperature,
                        maxTokens = requestAgentProfile.maxTokens,
                        previousAssistant = previousAssistant,
                        shouldStop = { stopRequested }
                    ),
                    onUsage = recordTurnUsage,
                    onProviderUsage = recordProviderModelUsage,
                    planPhoneAgent = requestPlanPhoneAgent,
                    onTaskPlanningFailure = { status = "任务计划保存失败：${it.message ?: "未知错误"}" },
                    runExpertTeam = { requestSystemContext, toolArguments ->
                    val selectedTeam = requestExpertTeams.firstOrNull {
                        it.id == requestExecutionAuthorization.selectedTeamId
                    }
                    val memberSelection = toolArguments["member_names"].orEmpty()
                    val requestedMembers = runCatching {
                        val array = JSONArray(memberSelection)
                        (0 until array.length()).map { array.getString(it).trim() }.filter { it.isNotBlank() }
                    }.getOrElse {
                        memberSelection.split(Regex("[,，、;；]")).map { it.trim() }.filter { it.isNotBlank() }
                    }
                    val chosenNames = (selectedTeam?.members
                        ?: manualExpertSelection.takeIf { it.size in 2..4 }?.toList()
                        ?: requestedMembers)
                        .distinct()
                        .filter { it in requestExperts && requestExpertProfiles[it]?.enabled != false }
                        .take(4)
                    check(chosenNames.size in 2..4) {
                        if (selectedTeam != null) "当前群聊至少需要 2 位已启用 Agent。"
                        else "主模型没有从当前项目的 Agent 目录中选出至少 2 位可用 Agent，已阻止启动空群聊。"
                    }
                    val teamId = selectedTeam?.id ?: "auto-" + assistantId.take(48)
                    val teamName = selectedTeam?.name ?: toolArguments["team_name"]?.take(40)?.ifBlank { null } ?: "临时群聊"
                    val teamDescription = selectedTeam?.description
                        ?: toolArguments["team_description"]?.take(300)?.ifBlank { null }
                        ?: prompt.take(300)
                    val assignmentJson = runCatching { JSONObject(toolArguments["assignments"].orEmpty()) }.getOrNull()
                    val memberTasks = chosenNames.associateWith { member ->
                        val role = requestExpertPrompts[member].orEmpty().ifBlank { ExpertTeamDefaults.rolePrompt(member) }
                        val attached = ExpertProfileCodec.skillContext(requestExpertProfiles[member], requestSkills, requestDisabledSkills, skillMetadata)
                        ExpertTeamMemberTask(
                            name = member,
                            rolePrompt = listOf(role, attached).filter { it.isNotBlank() }.joinToString("\n\n"),
                            assignedTask = assignmentJson?.optString(member).orEmpty().take(8_000)
                        )
                    }
                    val plan = runCatching {
                        val json = JSONObject(toolArguments["plan"] ?: error("模型未提供项目工作包计划"))
                        val packageArray = json.getJSONArray("packages")
                        val packages = (0 until packageArray.length()).map { index ->
                            val item = packageArray.getJSONObject(index)
                            val dependencyArray = item.optJSONArray("depends_on") ?: JSONArray()
                            ExpertWorkPackage(
                                id = item.optString("id"),
                                memberName = item.optString("member_name"),
                                instruction = item.optString("instruction"),
                                dependsOn = (0 until dependencyArray.length()).map { dependencyArray.getString(it) },
                                acceptanceCriteria = item.optString("acceptance_criteria")
                            )
                        }
                        ExpertProjectPlan(
                            projectGoal = json.optString("project_goal", prompt),
                            packages = packages,
                            finalAcceptanceCriteria = json.optString("final_acceptance_criteria", "所有工作包完成，主模型完成交叉审查并整合交付。")
                        )
                    }.getOrElse {
                        ExpertProjectPlan(
                            projectGoal = prompt,
                            packages = chosenNames.mapIndexed { index, member ->
                                ExpertWorkPackage(
                                    id = "work-${index + 1}",
                                    memberName = member,
                                    instruction = memberTasks.getValue(member).assignedTask.ifBlank { prompt },
                                    acceptanceCriteria = "提交可核验的工作成果、依据、风险和未解决项。"
                                )
                            },
                            finalAcceptanceCriteria = "所有工作包完成，主模型完成交叉审查并整合交付。"
                        )
                    }
                    val reworkRound = toolArguments["rework_round"]?.toIntOrNull() ?: 0
                    val executionPlan = ExpertProjectReworkPolicy.apply(
                        plan,
                        reworkRound,
                        toolArguments["review_feedback"].orEmpty()
                    )
                    val teamTaskId = ExpertProjectTaskIdentity.create(
                        baseTaskId = assistantId,
                        teamId = teamId,
                        projectId = requestProjectId,
                        teamName = teamName,
                        teamDescription = teamDescription,
                        plan = executionPlan,
                        members = memberTasks
                    )
                    teamRunStatus = if (reworkRound == 0) {
                        "群聊“$teamName”正在拆解并执行项目…"
                    } else {
                        "群聊“$teamName”正在执行第 $reworkRound 轮验收返工…"
                    }
                    teamMemberStatuses = executionPlan.packages.associate { it.id to "waiting" }
                    activeProjectPlan = executionPlan
                    activeProjectPlanConversationId = requestConversationId
                    val eventPrefsKey = "expert_team_events_v1"
                    expertTeamPauseController.resume()
                    teamExecutionPaused = false
                    val projectPlanResult = try {
                        appRuntime.expertTeamExecutionCoordinator.executeProjectPlan(
                        teamId = teamId,
                        teamName = teamName,
                        teamDescription = teamDescription,
                        plan = executionPlan,
                        members = memberTasks,
                        projectId = requestProjectId,
                        conversationId = requestConversationId,
                        taskId = teamTaskId,
                        shouldStop = { stopRequested },
                        eventSink = app.nestro.data.ExpertTeamEventSink { event ->
                            withContext(Dispatchers.IO) {
                                val existing = app.nestro.data.ExpertTeamCollaborationEventCodec.decode(
                                    prefs.getString(eventPrefsKey, "[]") ?: "[]"
                                )
                                check(prefs.edit().putString(
                                    eventPrefsKey,
                                    app.nestro.data.ExpertTeamCollaborationEventCodec.encode(existing + event)
                                ).commit()) { "Agent 协作事件保存失败" }
                                withContext(Dispatchers.Main) {
                                    if (activeProjectId == requestProjectId) {
                                        expertTeamEvents = (expertTeamEvents + event).takeLast(100)
                                    }
                                }
                            }
                        },
                        onPackage = { packageId, state, detail ->
                            withContext(Dispatchers.Main) {
                                teamMemberStatuses = teamMemberStatuses + (packageId to state)
                                teamRunStatus = when (state) {
                                    "running" -> "群聊执行中：$packageId 正在执行"
                                    "success" -> "群聊执行中：$packageId 已提交成果"
                                    "failed" -> "群聊执行中：$packageId 执行失败"
                                    "blocked" -> "群聊执行中：$packageId 等待依赖"
                                    else -> teamRunStatus
                                }
                            }
                        },
                        invokeMember = { member, memberPrompt ->
                            withContext(Dispatchers.IO) {
                                val memberSystemContext = listOf(requestSystemContext, memberPrompt)
                                    .filter { it.isNotBlank() }.joinToString("\n\n").take(18_000)
                                appRuntime.chatExecutionService.completeWithFallback(
                                    modelConfigsForAgent(requestExpertProfiles[member.name]),
                                    ChatRequestPolicy.boundedChatHistory(requestHistory, memberSystemContext),
                                    memberSystemContext,
                                    connectTimeoutMillis = 15_000,
                                    readTimeoutMillis = 25_000,
                                    temperature = requestExpertProfiles[member.name]?.temperature,
                                    maxTokens = requestExpertProfiles[member.name]?.maxTokens,
                                    onUsage = recordTurnUsage,
                                    onProviderUsage = recordProviderModelUsage
                                ).take(12_000)
                            }
                        },
                        invokeMemberWithTools = { member, memberPrompt, discovery ->
                            withContext(Dispatchers.IO) {
                                val memberSystemContext = listOf(requestSystemContext, memberPrompt)
                                    .filter { it.isNotBlank() }.joinToString("\n\n").take(18_000)
                                val parentTaskId = teamTaskId
                                val scopedRequestId = UUID.nameUUIDFromBytes(
                                    "expert-member-tools:$parentTaskId:${member.name}:$memberPrompt".toByteArray(Charsets.UTF_8)
                                ).toString()
                                val execution = appRuntime.chatRequestExecutionCoordinator.execute(
                                    request = ChatRequestExecutionRequest(
                                        requestId = scopedRequestId,
                                        conversationId = requestConversationId,
                                        projectId = requestProjectId,
                                        prompt = memberPrompt,
                                        startedAt = System.currentTimeMillis(),
                                        history = ChatRequestPolicy.boundedChatHistory(requestHistory, memberSystemContext),
                                        modelConfigs = modelConfigsForAgent(requestExpertProfiles[member.name]),
                                        baseSystemContext = memberSystemContext,
                                        taskModeEnabled = true,
                                        expertTeamEnabled = false,
                                        parentTaskId = parentTaskId,
                                        temperature = requestExpertProfiles[member.name]?.temperature,
                                        maxTokens = requestExpertProfiles[member.name]?.maxTokens,
                                        previousAssistant = null,
                                        shouldStop = { stopRequested },
                                        allowedToolIds = discovery?.list()?.map { it.id }?.toSet().orEmpty(),
                                                                             taskToolAccess = discovery
                                    ),
                                    onUsage = recordTurnUsage,
                                    onProviderUsage = recordProviderModelUsage,
                                    planPhoneAgent = { toolArguments ->
                                        if (!requestExecutionAuthorization.shouldExecutePhoneAgent()) {
                                            app.nestro.agent.AgentToolResult(false, error = "当前请求没有获得 Phone Agent 任务模式授权，未创建设备任务。")
                                        } else {
                                            val phoneGoal = toolArguments["goal"]?.trim()?.takeIf(String::isNotBlank) ?: memberPrompt
                                            val phonePlan = PhoneAgentPlanner.plan(phoneGoal)
                                            if (!PhoneAgentPlanner.shouldCreateTask(true, phonePlan)) {
                                                app.nestro.agent.AgentToolResult(false, error = "当前目标不需要 Phone Agent 后台设备任务，未创建任务。")
                                            } else {
                                                val dispatched = appRuntime.phoneAgentTaskService.createAndScheduleIfAuthorized(
                                                    requestProjectId,
                                                    requestConversationId,
                                                    phonePlan
                                                )
                                                val created = dispatched.task
                                                app.nestro.agent.AgentToolResult(
                                                    true,
                                                    output = if (dispatched.gate == app.nestro.phone.PhoneAgentDispatchGate.READY) {
                                                        "已创建并加入后台队列的 Phone Agent 任务（${created.id}），当前状态：${created.status}。"
                                                    } else {
                                                        "已创建 Phone Agent 任务（${created.id}），暂未加入队列。${dispatched.gate.guidance()}"
                                                    }
                                                )
                                            }
                                        }
                                    },
                                    onPartialAnswer = {}
                                )
                                execution.finalization.finalText.take(12_000)
                            }
                        },
                            shouldPause = { expertTeamPauseController.isPaused() },
                            awaitResume = { expertTeamPauseController.awaitResume { stopRequested } },
                            toolCatalog = appRuntime.agentToolCatalog
                        )
                    } finally {
                        expertTeamPauseController.resume()
                        withContext(Dispatchers.Main) { teamExecutionPaused = false }
                    }
                    val acceptanceChecks = withContext(Dispatchers.IO) {
                        runCatching {
                            ExpertTeamAcceptanceVerifier.verifyAll(
                                executionPlan,
                                projectPlanResult,
                                ArtifactStore.list(context, requestProjectId)
                            )
                        }.getOrElse { error ->
                            executionPlan.packages.map {
                                PackageAcceptanceCheck(
                                    it.id,
                                    AcceptanceVerdict.UNVERIFIABLE,
                                    "产物库读取失败，无法程序化核对：${error.message ?: "未知错误"}"
                                )
                            }
                        }
                    }
                    val projectResultContext = buildString {
                        append("Agent 项目：").append(executionPlan.projectGoal).append("\n")
                        append("最终验收标准：").append(executionPlan.finalAcceptanceCriteria).append("\n")
                        append("群聊任务 ID：").append(teamTaskId).append("\n")
                        append("返工轮次：").append(executionPlan.reworkRound).append("\n\n")
                        val verificationSection = ExpertTeamAcceptanceVerifier.renderVerificationSection(acceptanceChecks)
                        if (verificationSection.isNotBlank()) {
                            append(verificationSection).append("\n\n")
                        }
                        projectPlanResult.packageResults.forEach { item ->
                            append("【").append(item.memberName).append(" / ").append(item.packageId).append(" / ").append(item.status).append("】\n")
                            append(item.output.ifBlank { item.error }.take(5_000)).append("\n\n")
                        }
                        append("项目执行状态：").append(if (projectPlanResult.isSuccessful) "全部工作包执行成功，尚待主模型验收" else "存在失败或阻塞工作包")
                    }.take(18_000)
                    teamRunStatus = if (projectPlanResult.isSuccessful) "Agent 项目已完成，等待主模型审核" else "Agent 项目部分工作包未完成，交由主模型检查"
                    projectResultContext
                    },

                    onPartialAnswer = { partial ->
                        withContext(Dispatchers.Main) {
                            if (activeConversationId == requestConversationId) {
                                messages = requestHistory + ChatMessage(assistantId, "assistant", partial, previousAssistant?.versions.orEmpty(), previousAssistant?.activeVersion ?: 0)
                            }
                        }
                    }
                )
                if (activeConversationId == requestConversationId) recallSources = execution.recallSources
                val finalized = execution.finalization
                val finalText = finalized.finalText
                // 第五轮第 6 项：本轮累计 token 附到最后一条助手消息上，随会话一起保存。
                val completedHistory = attachTurnTokensToLastAssistant(
                    finalized.completedHistory,
                    turnTokensUsed.get().takeIf { turnTokensSeen.get() }
                )
                conversations = ConversationPreferencesStore.saveConversationMessages(prefs, requestConversationId, completedHistory, requestProjectId, conversations)
                prefs.edit().remove("chat_request_state_v1").apply()
                if (activeConversationId == requestConversationId) messages = completedHistory
                // 第十一轮第 9 项：正常状态不播报——回复成功不再弹「已连接 · 本地保存」
                // （Adrian 每发一条都被弹「已保存到本地」）；只有异常才说话。
                status = when (finalized.status) {
                    ChatResponseStatus.STOPPED -> ""
                    ChatResponseStatus.SUCCESS ->
                        if (execution.taskPlanningFailure != null)
                            "任务计划保存失败：${execution.taskPlanningFailure.message ?: "未知错误"}"
                        else ""
                    ChatResponseStatus.FAILURE -> "连接失败"
                }
                busy = false
                activeRequestId = ""
                activeRequestConversationId = ""
                if (finalized.status == ChatResponseStatus.SUCCESS && !stopRequested) {
                    // Capture Compose state on the main thread; the IO coroutine must not read
                    // the mutable snapshot while the user may switch or edit conversations.
                    val completedConversationVersion = conversations.firstOrNull {
                        it.id == requestConversationId
                    }?.hashCode()
                    scope.launch(Dispatchers.IO) {
                        val memoryEnabled = requestAutomaticMemoryEnabled &&
                            CapabilityRegistryStore.authorize(prefs, requestProjectId, "memory")
                        if (memoryEnabled) {
                            try {
                                appRuntime.conversationPersistenceService.persistConversationMessages(
                                    conversationId = requestConversationId,
                                    projectId = requestProjectId,
                                    messages = completedHistory
                                )
                                if (completedConversationVersion != null) {
                                    withContext(Dispatchers.Main) {
                                        val currentVersion = conversations.firstOrNull {
                                            it.id == requestConversationId
                                        }?.hashCode()
                                        if (currentVersion == completedConversationVersion) {
                                            persistedConversationVersions[requestConversationId] = completedConversationVersion
                                        }
                                    }
                                }
                            } catch (error: Exception) {
                                withContext(Dispatchers.Main) {
                                    if (activeConversationId == requestConversationId) {
                                        memoryStatus = "自动记忆提取已跳过：来源会话尚未安全持久化（${error.message ?: "未知错误"}）"
                                    }
                                }
                                return@launch
                            }
                        }
                        appRuntime.automaticMemoryExtractionCoordinator.extractAndSave(
                            enabled = memoryEnabled,
                            prompt = prompt,
                            modelConfigs = requestModelConfigs,
                            projectId = requestProjectId,
                            conversationId = requestConversationId,
                            messageId = requestHistory.lastOrNull { it.role == "user" }?.id.orEmpty(),
                            recentUserMessages = requestHistory.filter { it.role == "user" }.takeLast(5).map { it.content }
                        )
                    }
                }
                stopRequested = false
                } finally {
                    if (activeRequestId == assistantId) {
                        busy = false
                        activeRequestId = ""
                        activeRequestConversationId = ""
                        stopRequested = false
                    }
                }
            }
        }
    }

    LaunchedEffect(messages.size, busy, activeConversationId) {
        if (page != "home" && page != "chat") return@LaunchedEffect
        if (messages.isEmpty()) return@LaunchedEffect
        // 续诊（#2032）：列表第 0 项是日期头，消息 i 在懒列表里的下标是 1+i；
        // 旧式子 messages.lastIndex（busy 才 +1）在空闲时少算一位，滚到的永远是倒数第二条——
        // 空闲追加（如无模型提示）后最新一条留在折叠线下、迟迟不合成进树，测试 60 秒等不到它。
        // busy 时旧式子恰好等于末条消息下标，改后 busy 行为不变。
        val lastIndex = messages.lastIndex + 1
        if (!initialChatPositionRestored) {
            chatListState.scrollToItem(lastIndex)
            initialChatPositionRestored = true
        } else {
            chatListState.animateScrollToItem(lastIndex)
        }
    }

    LaunchedEffect(page) {
        if (page == "home" || page == "chat") {
            conversationVirtualSession = virtualDisplayController.currentSession()
            if (messages.isNotEmpty()) chatListState.scrollToItem(messages.lastIndex + 1)
        }
    }


    // 第十一轮第 3 项：语音直发编排——松手即出蓝色气泡（pending），后台异步转写回填触发回复；
    // 失败气泡保留+人话+重试（读回落盘 WAV）。没配远程 ASR 也先出气泡，置 failed 引导配置。
    val voiceAudioStore = remember(context) { VoiceMessageAudioStore(context) }

    fun updateVoiceMessage(messageId: String, content: String, conversationId: String) {
        if (activeConversationId != conversationId) return
        if (messages.none { it.id == messageId }) return
        messages = messages.map { if (it.id == messageId) it.copy(content = content) else it }
        conversations = ConversationPreferencesStore.saveConversationMessages(
            prefs, activeConversationId, messages, activeProjectId, conversations
        )
    }

    fun triggerVoiceReply(messageId: String, transcript: String, conversationId: String) {
        scope.launch {
            // 上一条还在生成就排队等，不丢、不抢。
            while (busy) delay(300)
            if (activeConversationId != conversationId) return@launch
            if (messages.none { it.id == messageId }) return@launch
            if (messages.lastOrNull()?.id != messageId) {
                // 转写期间用户已发了别的消息：只回填转写，不自动触发，避免上下文错位。
                return@launch
            }
            reuseLastUserOnSend = true
            sendPrompt(transcript)
        }
    }

    fun startVoiceTranscription(
        messageId: String,
        durationMs: Long,
        audioFileName: String?,
        wav: ByteArray,
        conversationId: String
    ) {
        VoiceDirectSendCoordinator(
            scope = scope,
            transcribe = { audio ->
                val speechConfig = SpeechProviderConfigStore(context).readFor(SpeechPresetKind.ASR)
                    ?: throw VoiceTranscriptionUnavailable("还没配置语音识别")
                SpeechProviderFactory.inputProvider(speechConfig)
                    .transcribe(audio, "audio/wav", speechConfig).text
            },
            onMessageUpdated = { id, content -> updateVoiceMessage(id, content, conversationId) },
            onTranscriptReady = { id, transcript -> triggerVoiceReply(id, transcript, conversationId) }
        ).transcribeInBackground(messageId, durationMs, audioFileName, wav)
    }

    fun onVoiceRecorded(wav: ByteArray, durationMs: Long) {
        val messageId = UUID.randomUUID().toString()
        val audioFileName = runCatching { voiceAudioStore.save(messageId, wav) }.getOrNull()
        val conversationId = activeConversationId
        // 气泡当帧出现，不等转写。
        messages = messages + ChatMessage(
            messageId, "user",
            VoiceMessageMarker.encode(durationMs, VoiceMessageState.PENDING, audioFileName, "")
        )
        conversations = ConversationPreferencesStore.saveConversationMessages(
            prefs, activeConversationId, messages, activeProjectId, conversations
        )
        startVoiceTranscription(messageId, durationMs, audioFileName, wav, conversationId)
    }

    fun retryVoiceTranscription(messageId: String) {
        val message = messages.firstOrNull { it.id == messageId } ?: return
        val info = VoiceMessageMarker.parse(message.content) ?: return
        val wav = info.audioFileName?.let { voiceAudioStore.read(it) }
        if (wav == null) {
            status = "这条录音文件不在了，重新录一条吧"
            return
        }
        val conversationId = activeConversationId
        updateVoiceMessage(
            messageId,
            VoiceMessageMarker.encode(
                info.durationMs, VoiceMessageState.PENDING, info.audioFileName, ""
            ),
            conversationId
        )
        startVoiceTranscription(messageId, info.durationMs, info.audioFileName, wav, conversationId)
    }

    /** 第16轮朗读兜底：云端合成/播放失败时回退本机 TTS 朗读一次，错误只说中文人话。 */
    fun speakWithLocalTts(transcript: String) {
        val tts = voicePlaybackTts ?: AndroidTextToSpeechController(context, object : AndroidTextToSpeechController.Listener {
            override fun onReady(availableLanguages: Set<java.util.Locale>) {}
            override fun onStarted(utteranceId: String) {}
            override fun onCompleted(utteranceId: String) {}
            override fun onError(utteranceId: String, message: String) {
                status = SpeechHumanError.message(IllegalStateException(message), "本机朗读失败")
            }
        }).also { voicePlaybackTts = it }
        tts.speak(transcript)
    }

    fun playVoiceMessage(message: ChatMessage) {
        val info = VoiceMessageMarker.parse(message.content) ?: return
        if (playingVoiceMessageId == message.id) {
            voiceMediaPlayer?.release()
            voiceMediaPlayer = null
            playingVoiceMessageId = null
            return
        }
        val audioFile = info.audioFileName?.let { voiceAudioStore.file(it) }?.takeIf { it.isFile }
        if (audioFile == null) {
            // 旧语音消息没有真录音：回退 TTS 朗读转写文本。
            if (info.transcript.isBlank()) {
                status = "这条语音还没转写好"
                return
            }
            speakWithLocalTts(info.transcript)
            return
        }
        runCatching {
            voiceMediaPlayer?.release()
            val player = android.media.MediaPlayer()
            player.setDataSource(audioFile.absolutePath)
            player.setOnCompletionListener {
                it.release()
                if (voiceMediaPlayer === it) voiceMediaPlayer = null
                if (playingVoiceMessageId == message.id) playingVoiceMessageId = null
            }
            player.setOnErrorListener { mp, _, _ ->
                mp.release()
                if (voiceMediaPlayer === mp) voiceMediaPlayer = null
                if (playingVoiceMessageId == message.id) playingVoiceMessageId = null
                status = "这条语音播不出来"
                true
            }
            player.prepare()
            player.start()
            voiceMediaPlayer = player
            playingVoiceMessageId = message.id
        }.onFailure {
            voiceMediaPlayer = null
            playingVoiceMessageId = null
            status = "这条语音播不出来"
        }
    }

    val customBgColor = when (customBgHex) {
        "#1A1A1A" -> androidx.compose.ui.graphics.Color(0xFF1A1A1A)
        "#000000" -> androidx.compose.ui.graphics.Color(0xFF000000)
        "#F5F5F5" -> androidx.compose.ui.graphics.Color(0xFFF5F5F5)
        else -> androidx.compose.ui.graphics.Color(0xFFFFFFFF)
    }
    val customIsDark = customBgHex == "#1A1A1A" || customBgHex == "#000000"
    val darkAppearance = appearanceMode == "dark" ||
        (appearanceMode == "custom" && customIsDark) ||
        (appearanceMode == "system" && androidx.compose.foundation.isSystemInDarkTheme())
    val resolvedBg = if (appearanceMode == "custom") customBgColor else if (darkAppearance) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
    MaterialTheme(
        colorScheme = if (darkAppearance) darkColorScheme(
            primary = androidx.compose.ui.graphics.Color.White,
            onPrimary = androidx.compose.ui.graphics.Color.Black,
            background = resolvedBg,
            onBackground = androidx.compose.ui.graphics.Color.White,
            surface = androidx.compose.ui.graphics.Color(0xFF111111),
            onSurface = androidx.compose.ui.graphics.Color.White,
            surfaceVariant = androidx.compose.ui.graphics.Color(0xFF1A1A1A),
            onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFAAAAAA),
            outline = androidx.compose.ui.graphics.Color(0xFF303030),
            error = androidx.compose.ui.graphics.Color.White
        ) else lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF111111),
            onPrimary = androidx.compose.ui.graphics.Color.White,
            background = resolvedBg,
            onBackground = androidx.compose.ui.graphics.Color(0xFF111111),
            surface = androidx.compose.ui.graphics.Color.White,
            onSurface = androidx.compose.ui.graphics.Color(0xFF111111),
            surfaceVariant = androidx.compose.ui.graphics.Color(0xFFF5F5F5),
            onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF6B6B6B),
            outline = androidx.compose.ui.graphics.Color(0xFFE5E5E7),
            error = androidx.compose.ui.graphics.Color(0xFF111111)
        )
    ) {
        CompositionLocalProvider(LocalPageScrollPositionRegistry provides scrollPositionRegistry) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            Box(Modifier.fillMaxSize()) {
                // 第四轮 P1-C：手机抽屉不再独占整屏——主界面常驻，抽屉改走自适应宽悬浮层＋遮罩
                //（效果图 02：约 3/4 宽抽屉＋右侧可见主界面；悬浮层见本 Box 末尾 Snackbar 之前）。
                // 平板分支（≥600dp）保持原样：抽屉占 Row 左侧一列。
                Row(Modifier.fillMaxSize()) {
                    if (drawerMounted && screenWidthDp >= 600) {
                        AnimatedVisibility(
                            visible = showDrawer,
                            enter = expandHorizontally(animationSpec = tween(NestroMotion.DRAWER_IN), expandFrom = Alignment.Start) + fadeIn(tween(NestroMotion.FADE_IN)),
                            exit = shrinkHorizontally(animationSpec = tween(NestroMotion.DRAWER_OUT), shrinkTowards = Alignment.Start) + fadeOut(tween(NestroMotion.STANDARD_OUT))
                        ) {
                            NavigationDrawerContent(
                                modifier = Modifier.width(adaptiveDrawerWidth).fillMaxHeight(),
                                assistantName = assistantDisplayName,
                                customImage = mainCustomMascotBitmap,
                                experts = experts,
                                expertProfiles = expertProfiles,
                                expertTeams = expertTeams,
                                onOpenMainChat = { page = "home"; showDrawer = false },
                                onOpenExpertChat = { name -> openExpertChat(name); showDrawer = false },
                                onOpenTeamChat = { teamId, teamName -> openExpertTeamChat(teamId, teamName); showDrawer = false },
                                onCreateExpert = { showDrawer = false; openCreateExpertDialog() },
                                onCreateTeam = { showDrawer = false; openCreateTeamDialog() },
                                onNavigate = { destination -> if (destination == "settings") settingsDetail = null; page = destination; showDrawer = false },
                                onClose = { showDrawer = false }
                            )
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                    // 改版新 a 步（设计图 01）：顶栏只剩三样——左白色圆钮抽屉、中间头像＋名字胶囊、右白色圆钮电话。
                    // 旧标题/状态/手机任务/工具/设置入口移出顶栏：工具与设置走抽屉，模型走设置页，状态反馈走底部 Snackbar；
                    // 群聊暂停与历史引用移到对话区（忙碌行与列表末尾）；手机任务页仍可从虚拟屏小窗的「展开」进入。
                    // 头像说明：2026-11-28 新定版 Logo 为白底＋蓝色立体 N＋卡皮巴拉趴在 N 上（黑底白 N 版作废）；
                    // 应用图标已换新版 Logo（第 a 步，见 AndroidManifest）；顶栏中间是吉祥物主场（第 f 步）：
                    // 卡皮巴拉本尊住圆形框里随状态动，大小五档在该 Agent 资料页里选（第十轮第 3 项）。
                    // 改版第 e 步：通话页（设计图 09/10/11）全屏独占，不显示聊天顶栏。
                    // 改版第 f 步：顶栏吉祥物状态——用户输入时聆听、计划执行时干活、忙碌时思考、刚完成时开心、久置时打盹。
                    // 真机回归第 6 项：顶栏吃系统 insets——targetSdk 35 下系统强制全面屏，
                    // 内容会画到状态栏/挖孔下面；statusBarsPadding 让整条顶栏按系统安全区下移，
                    // 吉祥物完整落在挖孔下方，不许靠目测硬编码偏移。
                    val hasDraftInput by remember { derivedStateOf { draft.isNotBlank() } }
                    val mascotState = deriveMascotState(
                        // 第十一轮第 8 项：长按说话聆听中也进 Listening 动效，与打字同级。
                        userTyping = hasDraftInput || voiceStatus.contains("聆听"),
                        busy = busy,
                        hasPlan = activeProjectPlan != null && activeProjectPlanConversationId == activeConversationId,
                        idleSeconds = mascotIdleSeconds,
                        celebrating = mascotHappy,
                    )
                    // 第四轮 P1-B：顶栏只在主聊天页（home/chat）出现，子页整页化（效果图 03/04 子页无顶栏）；
                    // 资料页头像不再出现两次，设置页不再出现聊天专用的电话键。
                    if (page == "home" || page == "chat") Row(
                        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            onClick = { showDrawer = !showDrawer },
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            color = Bg,
                            border = BorderStroke(1.dp, Line),
                            shadowElevation = 2.dp
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Menu, contentDescription = "菜单", tint = Ink, modifier = Modifier.size(20.dp))
                            }
                        }
                        // 第十轮第 3 项：顶栏随当前 Agent 显示（名字/吉祥物/大小/造型图），
                        // 点头像/胶囊进这个 Agent 的资料页，不再恒进主助手资料页。
                        val capsuleName = currentAgentName ?: assistantDisplayName
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            // 改版第 f 步：顶栏中间的头像就是吉祥物本尊（圆形框）；真机回归第 2 轮：
                            // 点头像进主助手资料页（与点名字胶囊同一页），设置只走抽屉底部，不再从头像进。
                            // 最大档住在顶栏下方大窗、关闭档顶栏中间彻底空（形象与名字都不出现，只留左右两个圆钮）。
                            // 最大档头像不住顶栏、住下方大窗；关闭档顶栏中间彻底空。名字胶囊只在头像在时才上贴 7dp。
                            val topAvatarVisible = mascotDisplaySize != MascotDisplaySize.Off && mascotDisplaySize != MascotDisplaySize.Max
                            if (topAvatarVisible) {
                                Box(
                                    Modifier.clickable { openProfile(currentAgentName) }
                                        .semantics {
                                            contentDescription = if (currentAgentName == null) "主助手资料"
                                                else "$currentAgentName 资料"
                                        }
                                ) {
                                    MascotAvatar(
                                        mascot = currentAgentProfile.mascot,
                                        avatar = currentAgentProfile.avatar,
                                        name = capsuleName,
                                        size = mascotDisplaySize.avatarSize ?: 56.dp,
                                        state = mascotState,
                                        customImage = customMascotBitmap,
                                        elevated = true,
                                    )
                                }
                            }
                            if (mascotDisplaySize != MascotDisplaySize.Off) {
                            Surface(
                                // 名字胶囊点进当前 Agent 的资料页（第十轮第 3 项）。
                                onClick = { openProfile(currentAgentName) },
                                modifier = Modifier.offset(y = if (topAvatarVisible) (-7).dp else 0.dp).semantics { contentDescription = "打开资料页" },
                                shape = RoundedCornerShape(13.dp),
                                color = Bg,
                                border = BorderStroke(1.dp, Line),
                                shadowElevation = 2.dp
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 11.dp, vertical = 2.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(capsuleName, color = Ink, style = NestroTypeScale.nameCapsule)
                                    Text("›", color = Muted, style = NestroTypeScale.value)
                                }
                            }
                            }
                        }
                        Surface(
                            // 改版第 e 步：顶栏电话键进通话页（设计图 09/10/11）；语音配置页走设置 › 设备 › 电话与语音。
                            onClick = { page = "call" },
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            color = Bg,
                            border = BorderStroke(1.dp, Line),
                            shadowElevation = 2.dp
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Call, contentDescription = "电话", tint = Ink, modifier = Modifier.size(21.dp))
                            }
                        }
                    }

                    // 第四轮 P1-B（接上条）：子页没了顶栏，自己吃系统 insets，否则内容顶到状态栏/挖孔下面
                    //（真机回归第 6 项同款问题）；通话页自己管 insets，不加。
                    if (page != "home" && page != "chat" && page != "call") {
                        Spacer(Modifier.fillMaxWidth().statusBarsPadding())
                    }

                    // 改版第 f 步：最大档——吉祥物住在顶栏下方的大窗里（设计图 13），只在主聊天页出现；
                    // 顶栏中间只留名字胶囊。点大窗进当前 Agent 的资料页（与点头像一致）。
                    if (page == "home" && mascotDisplaySize == MascotDisplaySize.Max) {
                        Surface(
                            onClick = { openProfile(currentAgentName) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                .semantics {
                                    contentDescription = if (currentAgentName == null) "主助手资料"
                                        else "$currentAgentName 资料"
                                },
                            shape = RoundedCornerShape(24.dp),
                            color = Card2,
                            border = BorderStroke(1.dp, Line),
                            shadowElevation = 4.dp
                        ) {
                            Column(
                                Modifier.padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MascotAvatar(
                                    mascot = currentAgentProfile.mascot,
                                    avatar = currentAgentProfile.avatar,
                                    name = currentAgentName ?: assistantDisplayName,
                                    size = 150.dp,
                                    state = mascotState,
                                    customImage = customMascotBitmap,
                                )
                                Text(mascotState.label, color = Muted, style = NestroTypeScale.secondary)
                            }
                        }
                    }

                    // 改版第 f 步：虚拟形象全屏放大模式——同一只吉祥物、同一状态，点按任意处关闭；
                    // 入口在该 Agent 资料页 › 吉祥物形象 › 全屏看看（第十轮第 3 项自设置搬入）。
                    if (showMascotFullscreen) {
                        Dialog(
                            onDismissRequest = { showMascotFullscreen = false },
                            properties = DialogProperties(usePlatformDefaultWidth = false),
                        ) {
                            Box(
                                Modifier.fillMaxSize().background(Bg).clickable { showMascotFullscreen = false },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    val fullscreenProfile = mascotFullscreenTarget?.second ?: currentAgentProfile
                                    MascotAvatar(
                                        mascot = fullscreenProfile.mascot,
                                        avatar = fullscreenProfile.avatar,
                                        name = mascotFullscreenTarget?.first ?: currentAgentName ?: assistantDisplayName,
                                        size = 240.dp,
                                        state = mascotState,
                                        customImage = rememberCustomMascotBitmap(
                                            fullscreenProfile.customMascotPath.ifBlank { null },
                                            maxDimensionPx = 1024,
                                        ),
                                        elevated = true,
                                    )
                                    Spacer(Modifier.height(20.dp))
                                    Text(mascotState.label, color = Ink, style = NestroTypeScale.rowTitle)
                                    Spacer(Modifier.height(8.dp))
                                    Text("点按任意处关闭", color = Muted, style = NestroTypeScale.secondary)
                                }
                            }
                        }
                    }

                    // 第 6/13 轮：横幅读统一配对状态源（AdbPairingState + helperState + activeEnvironment）——
                    // 后台配对/连接完成后立即同步，无需重启或切页；已配对但断连时给出「连接重试」而非「去配对」。
                    val phoneAgentHelperConnected = helperBinder != null
                    val phoneAgentPaired = pairingSnapshot.paired || phoneAgentHelperConnected
                    val phoneAgentBannerState = resolvePhoneAgentBanner(
                        page = page,
                        helperConnected = phoneAgentHelperConnected,
                        environmentActive = activePhoneEnvironment != null,
                        paired = phoneAgentPaired,
                        // 第17轮④：操作中横幅一律隐藏，不播报连接状态。
                        operating = operatingTaskIds.isNotEmpty(),
                    )
                    if (phoneAgentBannerState != PhoneAgentBannerState.HIDDEN) {
                        val bannerTitle = when (phoneAgentBannerState) {
                            PhoneAgentBannerState.MISSING_PAIRING -> "首次使用请先配对无线调试助手"
                            PhoneAgentBannerState.PAIRED_DISCONNECTED ->
                                if (pairingSnapshot.inProgress) {
                                    if (pairingSnapshot.attempt > 0 && pairingSnapshot.maxAttempts > 0) {
                                        "已配对，正在重连助手（第 ${pairingSnapshot.attempt}/${pairingSnapshot.maxAttempts} 次）…"
                                    } else {
                                        "已配对，正在连接无线调试助手…"
                                    }
                                } else {
                                    "已配对，无线调试助手未连接"
                                }
                            PhoneAgentBannerState.MISSING_ENVIRONMENT -> "虚拟屏未建立，点此前往 Phone Agent 页"
                            PhoneAgentBannerState.HIDDEN -> ""
                        }
                        val bannerSubtitle = when (phoneAgentBannerState) {
                            PhoneAgentBannerState.MISSING_PAIRING -> "点一下授权，跟着引导输一次配对码就能用"
                            PhoneAgentBannerState.PAIRED_DISCONNECTED ->
                                if (pairingSnapshot.inProgress) {
                                    pairingSnapshot.stageMessage.ifBlank { "正在自动重连，请稍候…" }
                                } else {
                                    pairingSnapshot.lastError ?: "不用再输配对码，点「连接重试」或去手机控制页重连"
                                }
                            PhoneAgentBannerState.MISSING_ENVIRONMENT -> "回手机控制页看一眼，虚拟屏会自动建好"
                            PhoneAgentBannerState.HIDDEN -> ""
                        }
                        val bannerActionText = when (phoneAgentBannerState) {
                            PhoneAgentBannerState.MISSING_PAIRING -> "去配对"
                            PhoneAgentBannerState.PAIRED_DISCONNECTED ->
                                if (pairingSnapshot.inProgress) "查看" else "连接重试"
                            PhoneAgentBannerState.MISSING_ENVIRONMENT -> "前往手机控制"
                            PhoneAgentBannerState.HIDDEN -> ""
                        }
                        Surface(
                            color = Card2,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = adaptiveContentPadding, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { page = "phone-agent" }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(bannerTitle, color = Ink, style = NestroTypeScale.rowTitle)
                                    Text(bannerSubtitle, color = Muted, style = NestroTypeScale.secondary)
                                }
                                TextButton(
                                    onClick = {
                                        if (phoneAgentBannerState == PhoneAgentBannerState.PAIRED_DISCONNECTED &&
                                            !pairingSnapshot.inProgress
                                        ) {
                                            scope.launch {
                                                runCatching { virtualDisplayController.connectAndActivateWithRetry() }
                                            }
                                        } else {
                                            page = "phone-agent"
                                        }
                                    }
                                ) {
                                    Text(bannerActionText, color = Mint, style = NestroTypeScale.value)
                                }
                            }
                        }
                    }
                    Crossfade(
                        targetState = if (page == "teams") "experts" else page,
                        modifier = Modifier.weight(1f),
                        animationSpec = tween(NestroMotion.STANDARD),
                        label = "page-transition"
                    ) { targetPage ->
                    when (targetPage) {
                        "home", "chat" -> {
                            // 对话区与输入框纵向排列：内容占剩余高度，输入框贴底（此前两者是 Crossfade 内 Box 的重叠孩子，输入框盖住了内容顶部）。
                            // 步骤 b：单对话主界面——对话即主屏，虚拟屏小窗叠在对话上，底部双板块保留。
                            Box(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize()) {
                            if (messages.isEmpty()) {
                                Column(
                                    Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Spacer(Modifier.height(20.dp))
                                    Text("有什么可以帮忙？", color = Ink, style = NestroTypeScale.pageTitle)
                                    Spacer(Modifier.height(8.dp))
                                    Text("直接描述目标，Nestro 会判断并调度所需能力。", color = Muted)
                                }
                            } else {
                                LazyColumn(
                                    state = chatListState,
                                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    // 设计图 01：对话顶部一条居中日期分隔（消息本身不带时间戳，只标今天）。
                                    item {
                                        val todayHeader = remember {
                                            SimpleDateFormat("今天 M月d日", Locale.CHINA).format(Date())
                                        }
                                        Text(
                                            todayHeader,
                                            color = Muted,
                                            style = NestroTypeScale.groupLabel,
                                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp),
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    items(messages, key = { it.id }) { msg ->
                                        MessageBubble(
                    msg,
                    onEdit = if (msg.role == "user") ({
                        editMessageId = msg.id
                        // 语音消息编辑的是转写文本，标记不进编辑框。
                        editMessageDraft = VoiceMessageMarker.strip(msg.content)
                        showEditMessageDialog = true
                    }) else null,
                    onOpenVideo = { _ ->
                        page = "artifacts"
                    },
                    onOpenMediaSetup = {
                        pendingModelManagerKeyPage = "category:video"
                        page = "models"
                    },
                    // 语音气泡点按回放：优先走全局 TTS 配置（如 DeepSeek stella/tide），未配置时回退本机 TTS。
                    onPlayVoice = { transcript ->
                        voicePlaybackTts?.stop()
                        runCatching { voiceMediaPlayer?.release() }
                        voiceMediaPlayer = null
                        voiceTempFile?.delete()
                        voiceTempFile = null
                        playingVoiceMessageId = null
                        val ttsConfig = SpeechProviderConfigStore(context).readFor(SpeechPresetKind.TTS)
                        if (ttsConfig != null) {
                            scope.launch(Dispatchers.IO) {
                                runCatching {
                                    val audio = SpeechProviderFactory.outputProvider(ttsConfig)
                                        .synthesize(transcript, ttsConfig)
                                    // 第16轮：按字节嗅探真实格式定后缀，不信厂家声明的 mime；
                                    // 空/非音频字节判失败，走人话 + 本机朗读兜底。
                                    val format = SpeechAudioFormatSniffer.sniff(audio.bytes)
                                        ?: throw IllegalStateException("云端朗读没返回可播放的音频")
                                    val temp = java.io.File.createTempFile("nestro-tts-", format.suffix, context.cacheDir)
                                    temp.writeBytes(audio.bytes)
                                    temp
                                }.fold(
                                    onSuccess = { temp ->
                                        withContext(Dispatchers.Main) {
                                            runCatching {
                                                voiceTempFile = temp
                                                val player = android.media.MediaPlayer()
                                                player.setDataSource(temp.absolutePath)
                                                player.setOnCompletionListener {
                                                    it.release()
                                                    temp.delete()
                                                    if (voiceMediaPlayer === it) voiceMediaPlayer = null
                                                    if (voiceTempFile === temp) voiceTempFile = null
                                                }
                                                player.setOnErrorListener { mp, _, _ ->
                                                    mp.release()
                                                    temp.delete()
                                                    if (voiceMediaPlayer === mp) voiceMediaPlayer = null
                                                    if (voiceTempFile === temp) voiceTempFile = null
                                                    status = "云端朗读播不出来，已改用本机朗读"
                                                    speakWithLocalTts(transcript)
                                                    true
                                                }
                                                player.prepare()
                                                player.start()
                                                voiceMediaPlayer = player
                                            }.onFailure {
                                                // 第16轮：prepare 失败回退本机 TTS 朗读一次；
                                                // 英文错误原文永不直出，只说中文人话。
                                                temp.delete()
                                                if (voiceTempFile === temp) voiceTempFile = null
                                                status = "云端朗读播不出来，已改用本机朗读"
                                                speakWithLocalTts(transcript)
                                            }
                                        }
                                    },
                                    onFailure = { error ->
                                        withContext(Dispatchers.Main) {
                                            status = SpeechHumanError.message(
                                                error, "云端朗读合成失败，已改用本机朗读"
                                            )
                                            speakWithLocalTts(transcript)
                                        }
                                    }
                                )
                            }
                        } else {
                            speakWithLocalTts(transcript)
                        }
                    },
                    onPlayVoiceMessage = { msg -> playVoiceMessage(msg) },
                    onRetryVoice = { messageId -> retryVoiceTranscription(messageId) },
                    playingVoiceMessageId = playingVoiceMessageId,
                    // 第五轮第 6 项：中英转换——已译过再点切回原文；没配模型只提示、不发请求。
                    translatedContent = translatedMessages[msg.id],
                    isTranslating = translatingMessageIds.contains(msg.id),
                    onTranslate = { text ->
                        if (translatedMessages.containsKey(msg.id)) {
                            translatedMessages = translatedMessages - msg.id
                        } else if (!translatingMessageIds.contains(msg.id)) {
                            if (config.apiKey.isBlank() || config.model.isBlank()) {
                                status = "先在设置里配置模型，才能翻译这条回复"
                            } else {
                                translatingMessageIds = translatingMessageIds + msg.id
                                scope.launch(Dispatchers.IO) {
                                    val target = translationTargetLanguage(text)
                                    val translated = runCatching {
                                        appRuntime.chatExecutionService.completeWithFallback(
                                            configs = listOf(config),
                                            history = listOf(ChatMessage(UUID.randomUUID().toString(), "user", text)),
                                            systemPrompt = "把以下内容翻译成${target}，只输出译文，不要解释、不要加任何额外文字。",
                                            onUsage = recordModelUsage
                                        )
                                    }
                                    withContext(Dispatchers.Main) {
                                        translatingMessageIds = translatingMessageIds - msg.id
                                        translated.fold(
                                            onSuccess = { result ->
                                                val clean = result.trim()
                                                if (clean.isNotBlank()) translatedMessages = translatedMessages + (msg.id to clean)
                                                else status = "翻译失败：模型返回了空译文"
                                            },
                                            onFailure = { error -> status = "翻译失败：${error.message ?: "未知错误"}" }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onRetry = {
                                            if (messages.lastOrNull()?.id == msg.id) {
                                                val lastUserIndex = messages.indexOfLast { it.role == "user" }
                                                if (lastUserIndex >= 0) {
                                                    val retryPrompt = messages[lastUserIndex].content
                                                    messages = messages.take(lastUserIndex)
                                                    conversations = ConversationPreferencesStore.saveConversationMessages(
                                                        prefs, activeConversationId, messages, activeProjectId, conversations
                                                    )
                                                    sendPrompt(retryPrompt)
                                                }
                                            }
                                        },
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(NestroMotion.STANDARD),
                                                placementSpec = spring(stiffness = Spring.StiffnessLow),
                                                fadeOutSpec = tween(NestroMotion.STANDARD_OUT)
                                            )
                                        )
                                    }
                                    item {
                                        // 改版第 d 步（设计图 05）：干活时对话里默认只显示这一条状态行；
                                        // 有计划时点状态行展开/收起清单（默认收起），清单在状态行下方展开；
                                        // 干活结束计划还在时状态行留作「已完成 · x/y 项」，下一条派活才清掉。
                                        val visibleProjectPlan = activeProjectPlan
                                        val planForConversation = visibleProjectPlan?.takeIf { activeProjectPlanConversationId == activeConversationId }
                                        AnimatedVisibility(
                                            visible = busy || planForConversation != null,
                                            enter = fadeIn(tween(NestroMotion.FADE_IN)) + expandVertically(animationSpec = tween(NestroMotion.FADE_IN)),
                                            exit = fadeOut(tween(NestroMotion.FAST_OUT)) + shrinkVertically(animationSpec = tween(NestroMotion.FAST_OUT))
                                        ) {
                                            Column(Modifier.fillMaxWidth()) {
                                                Row(
                                                    Modifier.fillMaxWidth()
                                                        .then(if (planForConversation != null) Modifier.clickable { planChecklistExpanded = !planChecklistExpanded } else Modifier)
                                                        .padding(horizontal = 2.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Box(Modifier.size(7.dp).background(if (busy) Ink else Muted, CircleShape))
                                                    Text(
                                                        text = planStatusLineText(busy, planForConversation, teamMemberStatuses, teamRunStatus) ?: "正在思考…",
                                                        color = Muted,
                                                        style = NestroTypeScale.secondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    if (busy && teamRunStatus.isNotBlank()) {
                                                        TextButton(onClick = { toggleExpertTeamPause() }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                                            Text(if (teamExecutionPaused) "继续群聊" else "暂停群聊", color = Mint, style = NestroTypeScale.value)
                                                        }
                                                    }
                                                    if (planForConversation != null) {
                                                        Text(
                                                            if (planChecklistExpanded) "收起 ▴" else "展开 ▾",
                                                            color = Muted,
                                                            style = NestroTypeScale.value
                                                        )
                                                    }
                                                }
                                                if (planForConversation != null && planChecklistExpanded) {
                                                    ProjectPlanChecklistCard(
                                                        plan = planForConversation,
                                                        statuses = teamMemberStatuses,
                                                        modifier = Modifier.fillMaxWidth().padding(bottom = 11.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    // 历史引用入口从顶栏移到列表末尾（对话内容的一部分，不占常驻位）。
                                    if (recallSources.isNotEmpty()) {
                                        item {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                                TextButton(onClick = { showRecallDialog = true }, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(24.dp)) {
                                                    Text("查看历史引用 · ${recallSources.size}", color = Mint, style = NestroTypeScale.value)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Column(Modifier.fillMaxWidth().animateContentSize().imePadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
                                // 改版第 d 步：计划清单已收进对话流里的状态行（见 LazyColumn 末尾的状态行 item），
                                // 输入框上方不再挂任何常驻板块。
                                // 改版新 a 步（设计图 01/01b/07）：输入区只剩一根长胶囊——左＋、中占位/输入、右麦克风；
                                // 打字后发送键冒出（01b），语音录完自动发；空间/模型/思考档位三个快捷片移出底栏
                                // （空间与模型走抽屉/设置页，思考档位收进 Agent 页与高级设置——第 c 步落位）。
                                // 第十一轮第 12 项：＋号只做上传四类；创建归侧边栏，选技能归技能库。
                                val inputPlaceholder = when (voiceStatus) {
                                    "正在聆听，松开结束" -> "正在聆听，松开结束"
                                    "正在聆听，点一下结束" -> "正在聆听，点一下结束"
                                    "正在识别语音…" -> "正在识别语音…"
                                    else -> "长按说话，轻触输入"
                                }
                                val selectedTeamName = expertTeams.firstOrNull { it.id == selectedTeamId }?.name.orEmpty()
                                Box(Modifier.fillMaxWidth()) {
                                    Surface(
                                        color = Card2,
                                        shape = RoundedCornerShape(26.dp),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(start = 7.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                                        ) {
                                            IconButton(onClick = { showInputPlusMenu = true }, modifier = Modifier.size(38.dp)) {
                                                Icon(Icons.Outlined.Add, contentDescription = "更多操作", tint = Ink, modifier = Modifier.size(21.dp))
                                            }
                                            Row(
                                                Modifier.weight(1f)
                                                    .clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null
                                                    ) { inputFocusRequester.requestFocus() },
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (selectedTeamId.isNotBlank() && selectedTeamName.isNotBlank()) {
                                                    InputTagChip(label = selectedTeamName, onClear = {
                                                        selectedTeamId = ""
                                                        prefs.edit().putString("selected_team_id", "").apply()
                                                    })
                                                } else if (selectedExpert != "通用助手") {
                                                    InputTagChip(label = selectedExpert, onClear = {
                                                        selectedExpert = "通用助手"
                                                        prefs.edit().putString("selected_expert", "通用助手").apply()
                                                    })
                                                }
                                                if (selectedSkill.isNotBlank()) {
                                                    InputTagChip(label = selectedSkill, onClear = { selectedSkill = "" })
                                                }
                                                BasicTextField(
                                                    value = draft,
                                                    onValueChange = { value ->
                                                        draft = value
                                                        if (activeConversationId.isNotBlank()) prefs.edit().putString("draft_$activeConversationId", value).apply()
                                                    },
                                                    modifier = Modifier.weight(1f).focusRequester(inputFocusRequester),
                                                    textStyle = NestroTypeScale.body.copy(color = Ink),
                                                    cursorBrush = SolidColor(Ink),
                                                    maxLines = 5,
                                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                                    keyboardActions = KeyboardActions(onSend = { if (draft.isNotBlank() && !busy) sendPrompt(draft) }),
                                                    decorationBox = { innerTextField ->
                                                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                                            if (draft.isEmpty()) {
                                                                Text(inputPlaceholder, color = Muted, style = NestroTypeScale.body)
                                                            }
                                                            innerTextField()
                                                        }
                                                    }
                                                )
                                            }
                                            // 右端：生成中是停止键；打字后发送键冒出；平时是按住说话的麦克风。
                                            if (busy) {
                                                // 第十一轮第 9 项：生成中按钮与发送箭头同款黑圆，
                                                // 里面白色停止方块——此前透明底小图标看着像小黑点。
                                                // 生成完 draft 已空，自动回到麦克风初始状态。
                                                Surface(
                                                    onClick = {
                                                        stopRequested = true
                                                        appRuntime.chatExecutionService.cancel(activeRequestId)
                                                    },
                                                    modifier = Modifier.size(38.dp),
                                                    shape = CircleShape,
                                                    color = Ink,
                                                    shadowElevation = 3.dp
                                                ) {
                                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Filled.Stop, contentDescription = "停止生成", tint = Bg, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            } else if (draft.isNotBlank()) {
                                                Surface(
                                                    onClick = { sendPrompt(draft) },
                                                    modifier = Modifier.size(38.dp),
                                                    shape = CircleShape,
                                                    color = Ink,
                                                    shadowElevation = 3.dp
                                                ) {
                                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Outlined.ArrowUpward, contentDescription = "发送", tint = Bg, modifier = Modifier.size(17.dp))
                                                    }
                                                }
                                            } else {
                                                VoiceInputButton(
                                                    enabled = !busy,
                                                    compact = true,
                                                    // 第十一轮第 3 项：轻触麦克风聚焦输入框（占位文案「轻触输入」）。
                                                    onTapToFocusInput = { inputFocusRequester.requestFocus() },
                                                    // 松手直发：气泡立刻出现，转写后台回填，用户侧零转文字步骤。
                                                    onVoiceRecorded = { wav, durationMs ->
                                                        voiceStatus = ""
                                                        draft = ""
                                                        onVoiceRecorded(wav, durationMs)
                                                    },
                                                    onStatus = { message ->
                                                        when (voiceStatusDisplayFor(message)) {
                                                            VoiceStatusDisplay.PLACEHOLDER -> voiceStatus = message
                                                            VoiceStatusDisplay.CLEAR -> voiceStatus = ""
                                                            VoiceStatusDisplay.SNACKBAR -> {
                                                                status = message
                                                                voiceStatus = ""
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    // 第十一轮第 12 项：＋号只做上传（图片/视频/文件/音频，像微信）；
                                    // 创建 Agent/群聊归侧边栏＋号，选技能在技能库，不进这个菜单。
                                    DropdownMenu(
                                        expanded = showInputPlusMenu,
                                        onDismissRequest = { showInputPlusMenu = false },
                                        containerColor = Card
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("图片") },
                                            leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null, tint = Ink) },
                                            onClick = { showInputPlusMenu = false; chatMediaImportLauncher.launch(arrayOf("image/*")) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("视频") },
                                            leadingIcon = { Icon(Icons.Outlined.Videocam, contentDescription = null, tint = Ink) },
                                            onClick = { showInputPlusMenu = false; chatMediaImportLauncher.launch(arrayOf("video/*")) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("文件") },
                                            leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null, tint = Ink) },
                                            onClick = { showInputPlusMenu = false; chatMediaImportLauncher.launch(arrayOf("*/*")) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("音频") },
                                            leadingIcon = { Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = Ink) },
                                            onClick = { showInputPlusMenu = false; chatMediaImportLauncher.launch(arrayOf("audio/*")) }
                                        )
                                    }
                                }
                            }
                            }
                            // 第16轮：虚拟屏小窗只在操作手机时出现（学 Mika 的角落小窗）；
                            // 闲时有会话也不挂。带一键打断（真停）与等待超时重连出路。
                            if (PhoneAgentRecoveryPolicy.shouldShowPreview(
                                    hasSession = conversationVirtualSession != null,
                                    operating = operatingTaskIds.isNotEmpty()
                                )
                            ) {
                                conversationVirtualSession?.let { session ->
                                    PhoneAgentPreviewWindow(
                                        session,
                                        onExpand = { page = "phone-agent" },
                                        onInterrupt = {
                                            operatingTaskIds.forEach { taskId ->
                                                PhoneAgentExecutionEnvironmentProvider.active
                                                    ?.requestTaskStop(taskId)
                                            }
                                            status = "已打断，正在停下"
                                        },
                                        onReconnect = {
                                            scope.launch {
                                                virtualDisplayController.ensureExecutionChannelReady(session)
                                            }
                                        }
                                    )
                                }
                            }
                            // 改版第 ④ 步：主界面常态不再放悬浮小窗（2026-11-29 Adrian：缩小窗只在通话时出现；
                            // 通话时的小窗视角在通话页里，点小窗互换大小，不受影响）。全屏入口在该 Agent 资料页 › 吉祥物形象 › 全屏看看。
                            }
                        }
                        // 第十轮第 3 项：资料页只剩单 Agent 项，主助手与每个自建 Agent 同构；
                        // 全局功能全部在设置栏（见设置一级菜单八组），这里只留一个设置入口行。
                        "profile" -> {
                            val targetName = profileAgentName?.takeIf { it in experts }
                            val targetProfile = targetName?.let { expertProfiles[it] ?: ExpertProfile() }
                                ?: mainAssistantProfile
                            val modelOptions = modelRegistry.selectableModels().map { model ->
                                val providerName = modelRegistry.providers
                                    .firstOrNull { it.id == model.providerId }?.name.orEmpty()
                                model.id to listOf(providerName, model.name.ifBlank { model.modelCode })
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                            }
                            val modelValueLabel = when {
                                targetProfile.modelProfileId.isBlank() ->
                                    if (config.model.isBlank()) "跟随全局（还没配置模型）"
                                    else "跟随全局 · ${config.model}"
                                else -> modelOptions.firstOrNull { it.first == targetProfile.modelProfileId }?.second
                                    ?: "所选模型已不可用，跟随全局"
                            }
                            ProfilePage(
                                agentName = targetName ?: assistantDisplayName,
                                subtitle = if (targetName == null) targetProfile.description.ifBlank { "你的主助手 · 本机运行" }
                                    else listOf(targetProfile.group, targetProfile.description)
                                        .filter { it.isNotBlank() }.joinToString(" · ")
                                        .ifBlank { "Agent · 本机运行" },
                                isMainAssistant = targetName == null,
                                profile = targetProfile,
                                rolePrompt = if (targetName == null) mainAssistantRolePrompt
                                    else expertPrompts[targetName].orEmpty(),
                                modelOptions = modelOptions,
                                modelValueLabel = modelValueLabel,
                                availableSkills = skills.keys.filter { skillName ->
                                    !projectResourceScopesReadOnly &&
                                        ProjectResourceScopeStore.isVisibleFromProjects(
                                            projectResourceScopes, ProjectResourceKind.SKILL,
                                            skillName, activeProjectId, readableProjectIds
                                        )
                                },
                                disabledSkills = disabledSkills,
                                customImage = rememberCustomMascotBitmap(
                                    targetProfile.customMascotPath.ifBlank { null },
                                    maxDimensionPx = 512,
                                ),
                                onRename = { newName ->
                                    if (targetName == null) {
                                        val clean = newName.trim()
                                        if (clean.isNotEmpty()) {
                                            prefs.edit().putString("assistant_display_name_v1", clean).apply()
                                            assistantDisplayName = clean
                                            status = "主助手已改名：$clean"
                                        }
                                    } else {
                                        renameExpertFromProfile(targetName, newName)
                                    }
                                },
                                onProfileChange = { updated ->
                                    if (targetName != null &&
                                        !canWriteProjectResource(ProjectResourceKind.EXPERT, targetName)
                                    ) {
                                        status = "当前项目没有该 Agent 的写入权限。"
                                    } else {
                                        updateAgentProfile(targetName, updated)
                                        if (targetName != null && !updated.enabled && selectedExpert == targetName) {
                                            selectedExpert = "通用助手"
                                            prefs.edit().putString("selected_expert", selectedExpert).apply()
                                        }
                                    }
                                },
                                onRolePromptChange = { prompt ->
                                    if (targetName == null) {
                                        mainAssistantRolePrompt = prompt
                                        prefs.edit().putString("main_assistant_role_prompt_v1", prompt).apply()
                                    } else if (canWriteProjectResource(ProjectResourceKind.EXPERT, targetName)) {
                                        expertPrompts = expertPrompts + (targetName to prompt)
                                        prefs.edit()
                                            .putString("expert_prompts", expertPromptsToJson(expertPrompts))
                                            .apply()
                                    }
                                },
                                onUploadMascotImage = {
                                    if (targetName != null &&
                                        !canWriteProjectResource(ProjectResourceKind.EXPERT, targetName)
                                    ) {
                                        status = "当前项目没有该 Agent 的写入权限。"
                                    } else {
                                        mascotUploadTarget = targetName
                                        mascotImagePickerLauncher.launch("image/*")
                                    }
                                },
                                onFullscreenMascot = {
                                    mascotFullscreenTarget =
                                        (targetName ?: assistantDisplayName) to targetProfile
                                    showMascotFullscreen = true
                                },
                                onOpenSettings = { settingsDetail = null; page = "settings" },
                                onBack = goBack
                            )
                        }
                        "models" -> ModelManager(
                            profiles = modelProfiles,
                            activeProfileId = activeModelProfileId,
                            selectableProfileIds = selectableModelProfileIds,
                            activeConfig = config,
                            usage = modelUsage,
                            failoverEnabled = modelFailoverEnabled,
                            onFailoverChange = { enabled ->
                                modelFailoverEnabled = enabled
                                prefs.edit().putBoolean("model_failover_enabled", enabled).apply()
                            },
                            loadKey = { id -> modelRepository.readProfileKey(id) },
                            onActivate = { id ->
                                val metadata = modelProfiles.firstOrNull { it.id == id }
                                if (metadata != null) {
                                    val key = modelRepository.readProfileKey(id)
                                    if (key.isNotBlank() && modelRegistry.selectableModels().any { it.id == "legacy-model-$id" }) {
                                        activeModelProfileId = id
                                        activeRegistryModelId = "legacy-model-" + id
                                        prefs.edit().putString("active_model_registry_id", activeRegistryModelId).apply()
                                        config = ModelConfig(metadata.baseUrl, metadata.model, key)
                                        prefs.edit().putString("active_model_profile_id", id)
                                            .putString("base_url", metadata.baseUrl).putString("model", metadata.model).apply()
                                        modelRepository.writeActiveConfig(config)
                                        status = "已切换模型：${metadata.name}"
                                    } else status = "该配置尚未填写 API Key"
                                }
                            },
                            onSave = { metadata, apiKey, activate ->
                                val error = ModelProfileCatalogCodec.validateCatalog(
                                    (modelProfiles.filterNot { it.id == metadata.id } + metadata)
                                )
                                if (error != null) {
                                    status = error
                                } else {
                                    modelProfiles = ModelProfileLifecycle.selectable(modelProfiles.filterNot { it.id == metadata.id } + metadata)
                                    val existingKey = modelRepository.readProfileKey(metadata.id)
                                    val effectiveKey = apiKey.trim().ifBlank { existingKey }
                                    if (apiKey.isNotBlank()) modelRepository.writeProfileKey(metadata.id, effectiveKey)
                                    modelRegistry = modelRegistry.upsertLegacyProfile(
                                        metadata,
                                        keyAvailable = effectiveKey.isNotBlank(),
                                        enableKey = apiKey.isNotBlank()
                                    )
                                    modelRepository.saveRegistry(modelRegistry)
                                    prefs.edit().putString("model_profiles_v1", ModelProfileCatalogCodec.encode(modelProfiles)).apply()
                                    if ((activate || metadata.id == activeModelProfileId) && effectiveKey.isNotBlank()) {
                                        activeModelProfileId = metadata.id
                                        activeRegistryModelId = "legacy-model-" + metadata.id
                                        prefs.edit().putString("active_model_registry_id", activeRegistryModelId).apply()
                                        config = ModelConfig(metadata.baseUrl, metadata.model, effectiveKey)
                                        modelRepository.writeActiveConfig(config)
                                        prefs.edit().putString("active_model_profile_id", metadata.id).apply()
                                        status = "模型配置已保存并启用：${metadata.name}"
                                    } else {
                                        if (metadata.id == activeModelProfileId && effectiveKey.isBlank()) {
                                            activeModelProfileId = ""
                                            config = ModelConfig("", "", "")
                                            modelRepository.clearActiveConfig()
                                        }
                                        status = if (effectiveKey.isBlank()) "模型配置已保存；请填写 API Key 后再启用" else "模型配置已保存：${metadata.name}"
                                    }
                                }
                            },
                            registry = modelRegistry,
                            activeRegistryModelId = activeRegistryModelId,
                            loadApiKey = { id -> modelRepository.readApiKey(id) },
                            onSaveProvider = { provider ->
                                runCatching {
                                    if (provider.id.startsWith("legacy-provider-")) {
                                        val existing = modelRegistry.providers.firstOrNull { it.id == provider.id }
                                        require(existing?.baseUrl == provider.baseUrl && existing.name == provider.name) {
                                            "旧版服务商信息由 Profile 迁移生成，请在下方旧模型配置中管理"
                                        }
                                    }
                                    val updated = modelRegistry.upsertProvider(provider)
                                    modelRepository.saveRegistry(updated)
                                    modelRegistry = updated
                                    refreshActiveRegistryConfig(updated)
                                    status = "服务商已保存"
                                }.onFailure { status = "服务商保存失败：" + (it.message ?: "未知错误") }
                            },
                            onDeleteProvider = { providerId ->
                                runCatching {
                                    val keyIds = modelRegistry.apiKeys.filter { it.providerId == providerId }.map { it.id }
                                    val legacyProfileIds = modelProfiles
                                        .filter { ModelRegistryCodec.legacyProviderId(it.baseUrl) == providerId }
                                        .map { it.id }
                                    val updated = modelRegistry.deleteProvider(providerId)
                                    modelRepository.saveRegistry(updated)
                                    modelRegistry = updated
                                    if (legacyProfileIds.isNotEmpty()) {
                                        modelProfiles = modelProfiles.filterNot { it.id in legacyProfileIds }
                                        prefs.edit().putString(
                                            "model_profiles_v1",
                                            ModelProfileCatalogCodec.encode(modelProfiles)
                                        ).apply()
                                    }
                                    // Remove legacy profile ownership as well; otherwise startup migration
                                    // would recreate a provider that the user explicitly deleted.
                                    if (activeModelProfileId in legacyProfileIds) {
                                        activeModelProfileId = ""
                                        activeRegistryModelId = ""
                                        config = ModelConfig("", "", "")
                                        modelRepository.clearActiveConfig()
                                        prefs.edit()
                                            .remove("active_model_profile_id")
                                            .remove("active_model_registry_id")
                                            .remove("base_url")
                                            .remove("model")
                                            .apply()
                                    } else {
                                        // Clear a removed active model before secret cleanup can fail.
                                        refreshActiveRegistryConfig(updated)
                                    }
                                    legacyProfileIds.forEach(modelRepository::deleteProfileKey)
                                    keyIds.forEach(modelRepository::deleteApiKey)
                                    status = "服务商、关联模型及 API Key 已删除"
                                }.onFailure { status = "服务商删除失败：" + (it.message ?: "未知错误") }
                            },
                            onSaveApiKey = { item, secret ->
                                val keyAlreadyExists = modelRegistry.apiKeys.any { it.id == item.id }
                                runCatching {
                                    modelRepository.writeApiKey(item.id, secret)
                                    val updated = modelRegistry.upsertApiKey(item)
                                    modelRepository.saveRegistry(updated)
                                    modelRegistry = updated
                                    refreshActiveRegistryConfig(updated)
                                    status = "API Key 已加密保存"
                                }.onFailure {
                                    if (!keyAlreadyExists) modelRepository.deleteApiKey(item.id)
                                    status = "API Key 保存失败：" + (it.message ?: "未知错误")
                                }
                            },
                            onSaveRegistryModel = { item ->
                                runCatching {
                                    val updated = modelRegistry.upsertModel(item)
                                    modelRepository.saveRegistry(updated)
                                    modelRegistry = updated
                                    refreshActiveRegistryConfig(updated)
                                    status = "模型已保存：" + item.name
                                }.onFailure { status = "模型保存失败：" + (it.message ?: "未知错误") }
                            },
                            onDeleteRegistryApiKey = { id ->
                                modelRepository.deleteApiKey(id)
                                val updated = modelRegistry.deleteApiKey(id)
                                modelRepository.saveRegistry(updated)
                                modelRegistry = updated
                                refreshActiveRegistryConfig(updated)
                                status = "API Key 已删除，关联模型已重新计算可用性"
                            },
                            onDeleteRegistryModel = { id ->
                                val updated = modelRegistry.deleteModel(id)
                                modelRepository.saveRegistry(updated)
                                modelRegistry = updated
                                refreshActiveRegistryConfig(updated)
                                status = "模型已删除"
                            },
                            onActivateRegistryModel = { id ->
                                val candidate = modelRegistry.models.firstOrNull { it.id == id }
                                val selectedConfig = ModelRequestConfigurationSelector.buildRegistryRequestConfigs(
                                    registry = modelRegistry,
                                    activeModelId = id,
                                    failoverEnabled = false,
                                    readKey = modelRepository::readApiKey
                                ).firstOrNull()
                                if (candidate != null && selectedConfig != null) {
                                    activeRegistryModelId = id
                                    activeModelProfileId = ""
                                    config = selectedConfig
                                    modelRepository.writeActiveConfig(config)
                                    prefs.edit().putString("active_model_registry_id", id).remove("active_model_profile_id").apply()
                                    status = "已切换模型：" + candidate.name
                                } else status = "该模型没有可用的 API Key，无法启用"
                            },
                            onTestConnection = { candidate -> appRuntime.modelConnectionService.test(candidate) },
                            onTestEndpoint = { baseUrl, apiKey, path, headers -> appRuntime.modelConnectionService.testEndpoint(baseUrl, apiKey, path, headers) },
                            onDiscoverModels = { provider, apiKey ->
                                app.nestro.model.ModelDiscoveryService().discover(provider, apiKey)
                            },
                            onDeleteKey = { id ->
                                modelRepository.deleteProfileKey(id)
                                modelRegistry = modelRegistry.deleteApiKey("legacy-key-$id")
                                modelRepository.saveRegistry(modelRegistry)
                                if (activeModelProfileId == id || activeRegistryModelId == "legacy-model-$id") {
                                    activeModelProfileId = ""
                                    activeRegistryModelId = ""
                                    config = ModelConfig("", "", "")
                                    modelRepository.clearActiveConfig()
                                    prefs.edit().remove("active_model_profile_id").remove("active_model_registry_id")
                                        .remove("base_url").remove("model").apply()
                                }
                                status = "API Key 已删除；对应模型已从可用模型中排除"
                            },
                            onDelete = { id ->
                                val wasActive = activeModelProfileId == id || activeRegistryModelId == "legacy-model-$id"
                                modelProfiles = modelProfiles.filterNot { it.id == id }
                                val updatedRegistry = modelRegistry.deleteLegacyProfile(id)
                                modelRegistry = updatedRegistry
                                modelRepository.saveRegistry(updatedRegistry)
                                modelRepository.deleteProfileKey(id)
                                prefs.edit().putString("model_profiles_v1", ModelProfileCatalogCodec.encode(modelProfiles)).apply()
                                if (wasActive) {
                                    val availableIds = updatedRegistry.selectableModels()
                                        .mapNotNull { model -> model.id.removePrefix("legacy-model-").takeIf { model.id.startsWith("legacy-model-") } }
                                        .toSet()
                                    val next = modelProfiles.firstOrNull {
                                        it.id in availableIds && modelRepository.readProfileKey(it.id).isNotBlank()
                                    }
                                    if (next != null) {
                                        val key = modelRepository.readProfileKey(next.id)
                                        activeModelProfileId = next.id
                                        activeRegistryModelId = "legacy-model-" + next.id
                                        config = ModelConfig(next.baseUrl, next.model, key)
                                        modelRepository.writeActiveConfig(config)
                                        prefs.edit().putString("active_model_profile_id", next.id)
                                            .putString("active_model_registry_id", activeRegistryModelId).apply()
                                        status = "已切换到：${next.name}"
                                    } else {
                                        activeModelProfileId = ""
                                        activeRegistryModelId = ""
                                        config = ModelConfig("", "", "")
                                        modelRepository.clearActiveConfig()
                                        prefs.edit().remove("active_model_profile_id").remove("active_model_registry_id")
                                            .remove("base_url").remove("model").apply()
                                        status = "尚未配置可用模型"
                                    }
                                }
                            },
                            // 第三轮第 5 项：模型列表页的页内返回与系统返回一致，回主界面。
                            initialKeyPage = pendingModelManagerKeyPage,
                            reasoningEffort = reasoningEffort,
                            onReasoningEffortChange = { value ->
                                reasoningEffort = value
                                prefs.edit().putString("reasoning_effort_v1", value).apply()
                            },
                            onBack = {
                                val fromCallVoice = pendingModelManagerKeyPage != null
                                pendingModelManagerKeyPage = null
                                val popped = NavigationBackStack.pop(backStack)
                                if (fromCallVoice && popped != null) {
                                    suppressNextBackPush = true
                                    backStack = popped.second
                                    page = popped.first
                                } else {
                                    page = "home"
                                }
                            }
                        )
                         "experts" -> {
                            val expertsScrollState = rememberPreservedScrollState("experts")
                            Column(Modifier.weight(1f).fillMaxWidth().background(Card2).padding(horizontal = 16.dp, vertical = 8.dp).verticalScroll(expertsScrollState), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                TextButton(onClick = goBack) { Text("‹ 返回", color = Mint) }
                                Text("Agent 与群聊", color = Ink, style = NestroTypeScale.screenTitle)
                                Text("单个 Agent 可以独立聊天；群聊由多个 Agent 组成，可以在群聊上下文中协作。", color = Muted)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { importExpertLauncher.launch(arrayOf("application/json", "text/plain")) }) { Text("导入 Agent") }
                                     OutlinedButton(onClick = {
                                        templateNameDraft = selectedExpert.takeIf { it != "通用助手" } ?: ""
                                        templateSearchDraft = ""
                                        templateCategoryFilter = "全部"
                                        templateStatus = ""
                                        showExpertTemplatesDialog = true
                                    }) { Text("模板库") }
                                }
                                Text("已选 Agent：${manualExpertSelection.size}/4。可直接临时组队，不必先创建固定群聊。", color = Muted, style = NestroTypeScale.secondary)
                                Button(
                                    enabled = manualExpertSelection.size in 2..4,
                                    onClick = {
                                        selectedTeamId = ""
                                        prefs.edit().remove("selected_team_id").apply()
                                        page = "home"
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                ) { Text("用所选 Agent 开始协作（${manualExpertSelection.size}）") }
                                if (expertImportStatus.isNotBlank()) Text(expertImportStatus, color = Muted, style = NestroTypeScale.secondary)
                                if (expertExportStatus.isNotBlank()) Text(expertExportStatus, color = Muted, style = NestroTypeScale.secondary)

                                experts.filter { !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.EXPERT, it, activeProjectId, readableProjectIds) }.sortedWith(compareBy<String> { expertProfiles[it]?.group ?: "默认" }.thenBy { experts.indexOf(it) }).forEach { name ->
                                    Surface(color = Card, shape = RoundedCornerShape(12.dp), shadowElevation = if (selectedExpert == name) 3.dp else 1.dp, modifier = Modifier.fillMaxWidth()) {
                                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = name in manualExpertSelection,
                                                enabled = expertProfiles[name]?.enabled != false,
                                                onCheckedChange = { checked ->
                                                    manualExpertSelection = if (checked) {
                                                        (manualExpertSelection + name).take(4).toSet()
                                                    } else {
                                                        manualExpertSelection - name
                                                    }
                                                }
                                            )
                                            Column(Modifier.weight(1f).clickable(enabled = expertProfiles[name]?.enabled != false) {
                                                openExpertChat(name)
                                            }) {
                                                Text("${expertProfiles[name]?.avatar ?: "✦"}  $name", color = if (selectedExpert == name) Mint else Ink, style = NestroTypeScale.rowTitle)
                                                Text("分组：${expertProfiles[name]?.group ?: "默认"}" + if (expertProfiles[name]?.enabled == false) " · 已停用" else "", color = Muted, style = NestroTypeScale.groupLabel)
                                                expertProfiles[name]?.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, style = NestroTypeScale.secondary) }
                                                val expertIsGlobal = projectResourceScopes[ProjectResourceScopeStore.resourceKey(ProjectResourceKind.EXPERT, name)]?.contains("*") ?: true
                                                TextButton(onClick = { updateProjectResourceScope(ProjectResourceKind.EXPERT, name, expertIsGlobal.not()) }) {
                                                    Text(if (expertIsGlobal) "限定到当前项目" else "设为全局共享", color = Mint)
                                                }
                                                Text(expertPrompts[name]?.take(100)?.takeIf { it.isNotBlank() } ?: ExpertTeamDefaults.rolePrompt(name).ifBlank { "尚未设置角色指令" }.take(100), color = Muted, style = NestroTypeScale.secondary)
                                            }
                                            // 第十轮第 3 项：每个 Agent 都有自己的资料页（与主助手同构）。
                                            TextButton(onClick = { openProfile(name) }) { Text("资料", color = Mint) }
                                            TextButton(onClick = {
                                                if (!canWriteProjectResource(ProjectResourceKind.EXPERT, name)) { expertImportStatus = "当前项目没有这个 Agent 的写入权限，不能修改。"; return@TextButton }
                                                editingExpertName = name
                                                expertDraft = name
                                                expertPromptDraft = expertPrompts[name].orEmpty()
                                                if (!canWriteProjectResource(ProjectResourceKind.EXPERT, name)) { expertImportStatus = "当前项目没有这个 Agent 的写入权限，不能修改。"; return@TextButton }
                                                val profile = expertProfiles[name] ?: ExpertProfile()
                                                expertGroupDraft = profile.group
                                                expertAvatarDraft = profile.avatar
                                                expertMascotDraft = profile.mascot
                                                expertEnabledDraft = profile.enabled
                                                expertSkillDraft = profile.skillNames.filter { skillName ->
                                                    !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(
                                                        projectResourceScopes, ProjectResourceKind.SKILL, skillName, activeProjectId, readableProjectIds
                                                    )
                                                }.toSet()
                                                expertTemperatureDraft = profile.temperature?.toString().orEmpty()
                                                expertMaxTokensDraft = profile.maxTokens?.toString().orEmpty()
                                                expertDescriptionDraft = profile.description
                                                expertDialogError = ""
                                                showExpertDialog = true
                                            }) { Text("编辑", color = Mint) }
                                            TextButton(onClick = {
                                                if (!canWriteProjectResource(ProjectResourceKind.EXPERT, name)) { expertImportStatus = "当前项目没有这个 Agent 的写入权限，不能修改。"; return@TextButton }
                                                val profile = expertProfiles[name] ?: ExpertProfile()
                                                expertProfiles = expertProfiles + (name to profile.copy(enabled = !profile.enabled))
                                                prefs.edit().putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles)).apply()
                                                if (profile.enabled && selectedExpert == name) {
                                                    selectedExpert = "通用助手"
                                                    prefs.edit().putString("selected_expert", selectedExpert).apply()
                                                }
                                            }) { Text(if (expertProfiles[name]?.enabled == false) "启用" else "停用", color = if (expertProfiles[name]?.enabled == false) Mint else Muted) }
                                            TextButton(onClick = {
                                                if (!canWriteProjectResource(ProjectResourceKind.EXPERT, name)) { expertImportStatus = "当前项目没有这个 Agent 的写入权限，不能修改。"; return@TextButton }
                                                 val index = experts.indexOf(name)
                                                if (index > 0) {
                                                    val reordered = experts.toMutableList()
                                                    val item = reordered.removeAt(index)
                                                    reordered.add(index - 1, item)
                                                    experts = reordered
                                                    prefs.edit().putString("experts", JSONArray(experts).toString()).apply()
                                                }
                                            }) { Text("↑", color = Mint) }
                                            TextButton(onClick = {
                                                if (!canWriteProjectResource(ProjectResourceKind.EXPERT, name)) { expertImportStatus = "当前项目没有这个 Agent 的写入权限，不能修改。"; return@TextButton }
                                                val index = experts.indexOf(name)
                                                if (index >= 0 && index < experts.lastIndex) {
                                                    val reordered = experts.toMutableList()
                                                    val item = reordered.removeAt(index)
                                                    reordered.add(index + 1, item)
                                                    experts = reordered
                                                    prefs.edit().putString("experts", JSONArray(experts).toString()).apply()
                                                }
                                            }) { Text("↓", color = Mint) }
                                            TextButton(onClick = { historyExpertName = name; historyCompareVersion = ""; showExpertHistoryDialog = true }) { Text("版本", color = Mint) }
                                            TextButton(onClick = {
                                             expertExportJson = ExpertBundleParser.exportJson(name, expertPrompts[name].orEmpty(), expertProfiles[name]?.description.orEmpty(), expertProfiles[name] ?: ExpertProfile())
                                             val safeName = name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(40).ifBlank { "expert" }
                                             exportExpertLauncher.launch("$safeName.nestro-expert.json")
                                         }) { Text("导出", color = Mint) }
                                         TextButton(onClick = {
                                                if (!canWriteProjectResource(ProjectResourceKind.EXPERT, name)) { expertImportStatus = "当前项目没有这个 Agent 的写入权限，不能修改。"; return@TextButton }
                                                 if (!canWriteExpertDependents(name)) { expertImportStatus = "有 Agent 或群聊正在使用它，不能删除。"; return@TextButton }
                                                 experts = experts - name
                                                expertPrompts = expertPrompts - name
                                                expertProfiles = expertProfiles - name
                                                 workflows = workflows.map { workflow -> workflow.copy(steps = workflow.steps.map { step -> if (step.kind == WorkflowStepKind.EXPERT && step.targetId.ifBlank { step.title } == name) step.copy(enabled = false) else step }) }
                                                val previousTeamIds = expertTeams.map { it.id }.toSet()
                                                expertTeams = expertTeams.map { it.copy(members = it.members.filterNot { member -> member == name }) }.filter { it.members.size >= 2 }
                                                val removedTeamIds = previousTeamIds - expertTeams.map { it.id }.toSet()
                                                if (expertTeams.none { it.id == selectedTeamId }) selectedTeamId = ""
                                                val remainingExpertScopes = removedTeamIds.fold(
                                                    ProjectResourceScopeStore.removeResourceScope(projectResourceScopes, ProjectResourceKind.EXPERT, name)
                                                ) { scopes, teamId ->
                                                    ProjectResourceScopeStore.removeResourceScope(scopes, ProjectResourceKind.TEAM, teamId)
                                                }
                                                prefs.edit().putString("experts", JSONArray(experts).toString())
                                                    .putString("project_resource_scopes_v1", ProjectResourceScopeStore.encode(remainingExpertScopes))
                                                    .putString("expert_prompts", expertPromptsToJson(expertPrompts))
                                                    .putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles))
                                                    .putString("expert_teams_v1", expertTeamsToJson(expertTeams))
                                                     .putString("workflows_v1", WorkflowDefinitionCodec.encode(workflows))
                                                    .putString("selected_team_id", selectedTeamId).commit()
                                                projectResourceScopes = remainingExpertScopes
                                                if (selectedExpert == name) {
                                                    selectedExpert = "通用助手"
                                                    prefs.edit().putString("selected_expert", selectedExpert).apply()
                                                }
                                                expertRevisions = expertRevisions - name
                                                prefs.edit().putString("expert_versions_v1", ExpertRevisionCodec.encode(expertRevisions)).apply()
                                            }) { Text("删除", color = ColorStop) }
                                        }
                                    }
                                }
                                Button(onClick = { openCreateExpertDialog() }, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) {
                                    Text("＋ 创建 Agent")
                                }
                                Text("群聊", color = Ink, style = NestroTypeScale.pageTitle)
                                if (teamRunStatus.isNotBlank()) {
                                    AnimatedStatusText(teamRunStatus, color = Mint, style = NestroTypeScale.secondary)
                                }
                                val activeTeamRunHistory = expertTeamRunHistory.filter { it.projectId == activeProjectId }
                                if (activeTeamRunHistory.isNotEmpty()) {
                                    val latestTeamRun=activeTeamRunHistory.first()
                                    Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Text("最近一次协作 · ${latestTeamRun.teamName}",color=Ink,style=NestroTypeScale.rowTitle)
                                            Text("成功 ${latestTeamRun.successfulMembers} / ${latestTeamRun.members.size} · 失败 ${latestTeamRun.failedMembers}",color=Muted,style=NestroTypeScale.secondary)
                                            latestTeamRun.members.forEach { run ->
                                                Text(
                                                    "${if(run.status=="success") "✓" else "!"} ${run.name} · ${run.attempts} 次尝试 · ${run.elapsedMillis/1000}s${if(run.error.isNotBlank()) " · "+run.error else ""}",
                                                    color=if(run.status=="success") Mint else ColorStop,
                                                    style=NestroTypeScale.secondary
                                                )
                                            }
                                        }
                                    }
                                }
                                if (expertTeamEvents.isNotEmpty()) {
                                    Surface(color = Card, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("最近协作过程", color = Ink, style = NestroTypeScale.rowTitle)
                                            val visibleEvents = visibleExpertTeamEvents(expertTeamEvents, teamEventVisibleCount)
                                            visibleEvents.forEach { event ->
                                                val who = listOf(event.memberName, event.relatedMemberName).filter { it.isNotBlank() }.joinToString(" → ")
                                                Text(
                                                    "${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(event.createdAt))} · ${event.type} · $who · ${event.status}",
                                                    color = Mint, style = NestroTypeScale.groupLabel
                                                )
                                                if (event.message.isNotBlank()) {
                                                    Text(event.message.take(240), color = Muted, style = NestroTypeScale.secondary)
                                                }
                                            }
                                            if (visibleEvents.size < expertTeamEvents.size) {
                                                TextButton(
                                                    onClick = {
                                                        teamEventVisibleCount = (teamEventVisibleCount + EXPERT_TEAM_EVENT_PAGE_SIZE)
                                                            .coerceAtMost(EXPERT_TEAM_EVENT_MAX_VISIBLE)
                                                    },
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text("加载更早记录（${visibleEvents.size}/${expertTeamEvents.size}）", color = Mint)
                                                }
                                            }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { importTeamLauncher.launch(arrayOf("application/json")) }) { Text("导入群聊") }
                                }
                                if (teamImportStatus.isNotBlank()) Text(teamImportStatus, color = Muted, style = NestroTypeScale.secondary)
                                if (teamExportStatus.isNotBlank()) Text(teamExportStatus, color = Muted, style = NestroTypeScale.secondary)
                                expertTeams.filter { !projectResourceScopesReadOnly && ProjectResourceScopeStore.isTeamVisibleFromProjects(projectResourceScopes, it.id, it.members, activeProjectId, readableProjectIds) }.forEach { team ->
                                    Surface(color = Card, shape = RoundedCornerShape(12.dp), shadowElevation = if (team.id == selectedTeamId) 3.dp else 1.dp, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(team.name, color = if (team.id == selectedTeamId) Mint else Ink, style = NestroTypeScale.rowTitle)
                                            Text(team.description, color = Muted, style = NestroTypeScale.secondary)
                                            Text("成员：${team.members.joinToString("、")}", color = Muted, style = NestroTypeScale.secondary)
                                            val teamIsGlobal = projectResourceScopes[ProjectResourceScopeStore.resourceKey(ProjectResourceKind.TEAM, team.id)]?.contains("*") ?: true
                                            TextButton(onClick = { updateProjectResourceScope(ProjectResourceKind.TEAM, team.id, teamIsGlobal.not()) }) {
                                                Text(if (teamIsGlobal) "限定到当前项目" else "设为全局共享", color = Mint)
                                            }
                                            TextButton(onClick = {
                                                val memberBundles = team.members.mapNotNull { member ->
                                                    (expertPrompts[member]?.takeIf { it.isNotBlank() } ?: ExpertTeamDefaults.rolePrompt(member))
                                                        .takeIf { it.isNotBlank() }?.let { ExpertTeamMemberBundle(member, it) }
                                                }
                                                if (memberBundles.size >= 2) {
                                                    teamExportJson = ExpertTeamBundleParser.exportJson(team.name, team.description, memberBundles)
                                                    val safeName = team.name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(40).ifBlank { "team" }
                                                    exportTeamLauncher.launch("$safeName.nestro-team.json")
                                                } else teamExportStatus = "群聊成员缺少角色指令，无法完整导出。"
                                            }) { Text("导出群聊", color = Mint) }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(onClick = { openExpertTeamChat(team.id, team.name) }, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) { Text("进入群聊") }
                                                TextButton(onClick = {
                                                    if (!canWriteProjectResource(ProjectResourceKind.TEAM, team.id)) { expertImportStatus = "当前项目没有这个群聊的写入权限，不能修改。"; return@TextButton }
                                                    editingTeamId = team.id
                                                    teamDraftName = team.name
                                                    teamDraftDescription = team.description
                                                    teamDraftMembers = team.members.toSet()
                                                    showTeamDialog = true
                                                }) { Text("编辑", color = Mint) }
                                                TextButton(onClick = { removeExpertTeam(team.id, deleteChats = false) }) { Text("解散", color = Muted) }
                                                TextButton(onClick = { removeExpertTeam(team.id, deleteChats = true) }) {
                                                    Text("删除群", color = ColorStop)
                                                }
                                            }
                                        }
                                    }
                                }
                                Button(onClick = { openCreateTeamDialog() }, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) { Text("＋ 创建群聊") }
                                if (selectedTeamId.isNotBlank()) {
                                    OutlinedButton(onClick = {
                                        selectedTeamId = ""
                                        prefs.edit().remove("selected_team_id").apply()
                                    }, modifier = Modifier.fillMaxWidth()) { Text("本轮不使用群聊") }
                                }

                            }
                        }
                        "settings" -> {
                            // 第三轮第 5 项（效果图 14）：设置页走卡片语言——浅灰底＋白色大圆角卡片。
                            val settingsScrollState = rememberPreservedScrollState("settings:${settingsDetail ?: "root"}")
                            Column(Modifier.weight(1f).fillMaxWidth().background(Card2).verticalScroll(settingsScrollState).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                if (settingsDetail == null) {
                                    Text("设置", color = Ink, style = NestroTypeScale.screenTitle)
                                }
                                // 第十轮第 3 项：设置是唯一的全局总目录——吸收原「工具与扩展」页 15 条
                                // 与资料页搬出的 12 行，按意思分八组；工具目录页已退役，
                                // 资料页只剩单 Agent 项。手机控制/记忆与备份/外观/关于在本页展开第二层。
                                if (settingsDetail != null) {
                                    TextButton(onClick = { settingsDetail = null }) { Text("‹ 返回设置", color = Mint) }
                                }
                                when (settingsDetail) {
                                    null -> {
                                        val connectedMcpCount = remember(page) {
                                            appRuntime.mcpToolCenterRepository.listServers().count { it.enabled }
                                        }
                                        SettingsGroupLabel("模型")
                                        SettingsGroupCard {
                                            SettingsGroupRow(
                                                Icons.Outlined.Psychology,
                                                "模型",
                                                if (config.model.isBlank()) "还没配置模型" else config.model
                                            ) {
                                                pendingModelManagerKeyPage = null
                                                page = "models"
                                            }
                                        }
                                        SettingsGroupLabel("连接与扩展")
                                        SettingsGroupCard {
                                            SettingsGroupRow(
                                                Icons.Outlined.Extension,
                                                "MCP",
                                                if (connectedMcpCount > 0) "已启用 $connectedMcpCount 个" else "尚未连接"
                                            ) { page = "mcp" }
                                            SettingsGroupDivider()
                                            SettingsGroupRow(
                                                Icons.Outlined.Extension,
                                                "插件",
                                                null
                                            ) { page = "plugins" }
                                            SettingsGroupDivider()
                                            SettingsGroupRow(
                                                Icons.Outlined.Key,
                                                "能力与授权",
                                                null
                                            ) { page = "capabilities" }
                                        }
                                        SettingsGroupLabel("Agent 与能力")
                                        SettingsGroupCard {
                                            SettingsGroupRow(
                                                Icons.Outlined.Group,
                                                "Agent 与群聊",
                                                "${experts.size} 位"
                                            ) { page = "experts" }
                                            SettingsGroupDivider()
                                            SettingsGroupRow(
                                                Icons.Outlined.Extension,
                                                "技能",
                                                "${skills.size} 个"
                                            ) { page = "skills" }
                                        }
                                        SettingsGroupLabel("数据")
                                        SettingsGroupCard {
                                            SettingsGroupRow(
                                                Icons.Outlined.Storage,
                                                "记忆与备份",
                                                "本地备份"
                                            ) { settingsDetail = "backup" }
                                            SettingsGroupDivider()
                                            SettingsGroupRow(
                                                Icons.Outlined.Description,
                                                "知识库",
                                                null
                                            ) { page = "knowledge" }
                                            SettingsGroupDivider()
                                            SettingsGroupRow(
                                                Icons.Outlined.Folder,
                                                "生成的文件",
                                                null
                                            ) { page = "artifacts" }
                                        }
                                        SettingsGroupLabel("外观")
                                        SettingsGroupCard {
                                            // 原「外观与语言」无语言选项，改名「外观」不名不副实（第十轮第 3 项）；
                                            // 「虚拟形象」已搬去各 Agent 资料页，此组只剩一行。
                                            SettingsGroupRow(
                                                Icons.Outlined.Palette,
                                                "外观",
                                                when (appearanceMode) { "light" -> "纯白"; "dark" -> "纯黑"; "custom" -> "自定义"; else -> "跟随系统" }
                                            ) { settingsDetail = "appearance" }
                                        }
                                        SettingsGroupLabel("关于")
                                        SettingsGroupCard {
                                            SettingsGroupRow(
                                                Icons.Outlined.Info,
                                                "关于",
                                                "v${BuildConfig.VERSION_NAME}"
                                            ) { settingsDetail = "about" }
                                        }
                                    }
                                    "backup" -> {
                                        Text("记忆与备份", color = Ink, style = NestroTypeScale.screenTitle)
                                        Text("本地备份可迁移会话与 Agent 配置。API Key 由当前设备的 Android Keystore 保护，不会写入备份。", color = Muted, style = NestroTypeScale.secondary)
                                        SettingsGroupCard {
                                            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Text("本地数据备份", color = Ink, style = NestroTypeScale.rowTitle)
                                                Text("包含本机完整会话与消息、项目、知识库文档索引与文本片段、全局及项目记忆、模型配置元数据、Agent/群聊、技能、工作流和 Phone Agent 记录。API Key 不进入备份，迁移设备后需重新配置。备份带完整性校验，请保存到安全位置。", color = Muted, style = NestroTypeScale.body)
                                                Button(onClick = {
                                                    val name = "Nestro-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".json"
                                                    exportBackupLauncher.launch(name)
                                                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) {
                                                    Text("导出本地备份")
                                                }
                                                OutlinedButton(onClick = { importBackupLauncher.launch(arrayOf("application/json", "text/*")) }, modifier = Modifier.fillMaxWidth()) {
                                                    Text("从备份恢复")
                                                }
                                                if (backupStatus.isNotBlank()) Text(backupStatus, color = if (backupStatus.startsWith("恢复失败") || backupStatus.startsWith("导出失败")) ColorStop else Muted, style = NestroTypeScale.secondary)
                                            }
                                        }
                                        // 真机回归第 2 轮：自动备份是软件级的，开关从资料页搬到这里（全自动，默认开）。
                                        SettingsGroupCard {
                                            Row(
                                                Modifier.fillMaxWidth().padding(vertical = 8.5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(13.dp)
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("自动备份", color = Ink, style = NestroTypeScale.rowTitle)
                                                    Text("每天一次写进本机私有目录", color = Muted, style = NestroTypeScale.secondary)
                                                }
                                                Switch(
                                                    checked = autoBackupEnabled,
                                                    onCheckedChange = { enabled ->
                                                        autoBackupEnabled = enabled
                                                        prefs.edit().putBoolean(AutoBackupScheduler.PREF_KEY, enabled).apply()
                                                        AutoBackupScheduler.ensureScheduled(context)
                                                    },
                                                    modifier = Modifier.semantics { contentDescription = "自动备份开关" }
                                                )
                                            }
                                        }
                                        TextButton(onClick = { settingsDetail = null; page = "memory" }) { Text("查看它记住了什么", color = Mint) }
                                    }
                                    "appearance" -> {
                                        Text("外观", color = Ink, style = NestroTypeScale.screenTitle)
                                        SettingsGroupCard {
                                        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                FilterChip(
                                                    selected = appearanceMode == "system",
                                                    onClick = { appearanceMode = "system"; prefs.edit().putString("appearance_mode_v1", "system").apply() },
                                                    label = { Text("跟随系统") }
                                                )
                                                FilterChip(
                                                    selected = appearanceMode == "light",
                                                    onClick = { appearanceMode = "light"; prefs.edit().putString("appearance_mode_v1", "light").apply() },
                                                    label = { Text("纯白") }
                                                )
                                                FilterChip(
                                                    selected = appearanceMode == "dark",
                                                    onClick = { appearanceMode = "dark"; prefs.edit().putString("appearance_mode_v1", "dark").apply() },
                                                    label = { Text("纯黑") }
                                                )
                                                FilterChip(
                                                    selected = appearanceMode == "custom",
                                                    onClick = { appearanceMode = "custom"; prefs.edit().putString("appearance_mode_v1", "custom").apply() },
                                                    label = { Text("自定义") }
                                                )
                                            }
                                            if (appearanceMode == "custom") {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    listOf("#FFFFFF" to "纯白", "#F5F5F5" to "浅灰", "#1A1A1A" to "深灰", "#000000" to "纯黑").forEach { (hex, label) ->
                                                        FilterChip(
                                                            selected = customBgHex == hex,
                                                            onClick = { customBgHex = hex; prefs.edit().putString("appearance_custom_bg_v1", hex).apply() },
                                                            label = { Text(label) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                        }

                                    "about" -> {
                                        // 改版第 g 步：关于页文案照 2026-11-28 定版原样进（免责声明、开发者文档、
                                        // 二次开发与授权、意见反馈）；开发者文档直达仓库 docs 入口，反馈走系统邮件。
                                        AboutPage(
                                            onOpenDeveloperDocs = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(AboutContent.DEVELOPER_DOCS_URL))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                }.onFailure { status = "没有可打开开发者文档的应用" }
                                            },
                                            onSendFeedback = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${AboutContent.FEEDBACK_EMAIL}"))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                }.onFailure { status = "没有可写信的邮件应用" }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        "memory" -> {
                            // 第五轮补充六：记忆卡片抽成局部组合函数，两层（手动指令/自动总结）共用同一张卡，可改可删。
                            @Composable
                            fun MemoryItemCard(memory: UserMemoryEntity) {
                                Surface(color = Card, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val sourceConversation = conversations.firstOrNull { it.id == memory.sourceConversationId }
                                        val canOpenSource = sourceConversation != null &&
                                            (sourceConversation.projectId == activeProjectId || sourceConversation.projectId in readableProjectIds)
                                        var categoryMenuExpanded by remember(memory.id) { mutableStateOf(false) }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text((if (memory.sourceConversationId.isBlank()) "手动添加" else "自动提取") + " · 分类：${memory.category} · 置信度 ${"%.0f".format(memory.confidence * 100)}%", color = Mint, style = NestroTypeScale.groupLabel)
                                            Spacer(Modifier.weight(1f))
                                            TextButton(onClick = { categoryMenuExpanded = true }) { Text("修改分类") }
                                            DropdownMenu(expanded = categoryMenuExpanded, onDismissRequest = { categoryMenuExpanded = false }) {
                                                listOf("preference", "workflow", "project", "constraint").forEach { categoryOption ->
                                                    DropdownMenuItem(
                                                        text = { Text(categoryOption) },
                                                        onClick = {
                                                            categoryMenuExpanded = false
                                                            scope.launch {
                                                                val result = withContext(Dispatchers.IO) {
                                                                    runCatching {
                                                                        appRuntime.userMemoryRepository.edit(
                                                                            memory.id, activeProjectId,
                                                                            memoryEdits[memory.id] ?: memory.content, categoryOption
                                                                        )
                                                                    }
                                                                }
                                                                if (result.isSuccess) {
                                                                    automaticMemories = withContext(Dispatchers.IO) { appRuntime.userMemoryRepository.list(activeProjectId) }
                                                                    memoryEdits = memoryEdits - memory.id
                                                                    memoryStatus = "记忆分类已更新"
                                                                } else {
                                                                    memoryStatus = "分类更新失败：${result.exceptionOrNull()?.message ?: "分类无效"}"
                                                                }
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        OutlinedTextField(
                                            value = memoryEdits[memory.id] ?: memory.content,
                                            onValueChange = { memoryEdits = memoryEdits + (memory.id to it) },
                                            modifier = Modifier.fillMaxWidth(),
                                            minLines = 2
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text("跨项目共享", color = Ink, style = NestroTypeScale.groupLabel)
                                                Text(
                                                    "开启后，已获得本项目读取授权的其他项目可以召回这条记忆；关闭会撤销共享。",
                                                    color = Muted,
                                                    style = NestroTypeScale.secondary
                                                )
                                            }
                                            Switch(
                                                checked = memory.shareAcrossProjects,
                                                onCheckedChange = { enabled ->
                                                    scope.launch {
                                                        val result = withContext(Dispatchers.IO) {
                                                            runCatching {
                                                                appRuntime.userMemoryRepository.setShareAcrossProjects(
                                                                    memory.id, memory.projectId, enabled
                                                                )
                                                            }
                                                        }
                                                        if (result.getOrDefault(false)) {
                                                            automaticMemories = withContext(Dispatchers.IO) {
                                                                appRuntime.userMemoryRepository.list(activeProjectId)
                                                            }
                                                            memoryStatus = if (enabled) "已允许其他项目召回这条记忆" else "已撤销跨项目共享"
                                                        } else {
                                                            memoryStatus = "共享设置失败：${result.exceptionOrNull()?.message ?: "记忆不存在"}"
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        Text("来源会话：${memory.sourceConversationId.take(8)} · 消息：${memory.sourceMessageId.take(8)}", color = Muted, style = NestroTypeScale.groupLabel)
                                        Text("创建：${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(memory.createdAt))} · 更新：${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(memory.updatedAt))}", color = Muted, style = NestroTypeScale.groupLabel)
                                        TextButton(
                                            onClick = {
                                                val source = conversations.firstOrNull { it.id == memory.sourceConversationId }
                                                    ?.takeIf { it.projectId == activeProjectId || it.projectId in readableProjectIds }
                                                if (source != null) {
                                                    scope.launch {
                                                        val sourceMessages = if (databaseReady) {
                                                            withContext(Dispatchers.IO) {
                                                                appRuntime.conversationPersistenceService.loadMessages(source.id).orEmpty()
                                                            }
                                                        } else source.messages
                                                        activeConversationId = source.id
                                                        messages = sourceMessages
                                                        conversations = conversations.map { record ->
                                                            if (record.id == source.id) record.copy(messages = sourceMessages, messagesLoaded = true) else record
                                                        }
                                                        conversations.firstOrNull { it.id == source.id }?.let { persistedConversationVersions[source.id] = it.hashCode() }
                                                        page = "home"
                                                    }
                                                }
                                            },
                                            enabled = canOpenSource
                                        ) { Text("打开来源会话", color = Mint) }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = {
                                                scope.launch {
                                                    val result = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            appRuntime.userMemoryRepository.edit(
                                                                memory.id, activeProjectId,
                                                                memoryEdits[memory.id] ?: memory.content, memory.category
                                                            )
                                                        }
                                                    }
                                                    memoryStatus = result.fold({ "记忆已更新" }, { "更新失败：${it.message ?: "内容无效"}" })
                                                    if (result.isSuccess) {
                                                        automaticMemories = withContext(Dispatchers.IO) { appRuntime.userMemoryRepository.list(activeProjectId) }
                                                        memoryEdits = memoryEdits - memory.id
                                                    }
                                                }
                                            }, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) { Text("保存修改") }
                                            TextButton(onClick = {
                                                runCatching {
                                                    val send = Intent(Intent.ACTION_SEND).apply {
                                                        type = "application/json"
                                                        putExtra(Intent.EXTRA_TEXT, UserMemoryExportCodec.encode(memory))
                                                    }
                                                    context.startActivity(Intent.createChooser(send, "导出单条记忆"))
                                                }.onFailure { memoryStatus = "导出失败：${it.message ?: "数据无效"}" }
                                            }) { Text("导出", color = Mint) }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    val result = runCatchingCancellable {
                                                        withContext(Dispatchers.IO) {
                                                            appRuntime.userMemoryRepository.delete(memory.id, activeProjectId)
                                                        }
                                                    }
                                                    if (result.isSuccess) {
                                                        automaticMemories = automaticMemories.filterNot { it.id == memory.id }
                                                        memoryEdits = memoryEdits - memory.id
                                                        memoryStatus = "记忆已删除"
                                                    } else {
                                                        memoryStatus = "删除失败：${result.exceptionOrNull()?.message ?: "记忆可能已被删除"}"
                                                    }
                                                }
                                            }) { Text("删除", color = ColorStop) }
                                        }
                                    }
                                }
                            }
                            // 第五轮补充六：记忆分两层——手动指令（无来源会话）与自动总结（有来源会话）；存储本就以 sourceConversationId 区分。
                            val manualMemories = automaticMemories.filter { it.sourceConversationId.isBlank() }
                            val autoMemories = automaticMemories.filter { it.sourceConversationId.isNotBlank() }
                            val memoryScrollState = rememberPreservedScrollState("memory", contentReady = memoriesLoaded)
                            Column(Modifier.fillMaxSize().background(Card2).padding(horizontal = 16.dp, vertical = 8.dp).verticalScroll(memoryScrollState), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                TextButton(onClick = goBack) { Text("‹ 返回", color = Mint) }
                                Text("指令设定", color = Ink, style = NestroTypeScale.screenTitle)
                                SettingsGroupCard {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("你亲手定的规矩、人设类指令：所有会话都会参考；随时改、随时清。自动总结的记忆在下面一层。", color = Muted, style = NestroTypeScale.secondary)
                                OutlinedTextField(
                                    value = memoryDraft, onValueChange = { memoryDraft = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("写入希望所有会话都能参考的信息…") },
                                    minLines = 5
                                )
                                Button(onClick = {
                                    globalMemory = memoryDraft.trim().take(12000)
                                    prefs.edit().putString("global_memory_v1", globalMemory).apply()
                                    memoryStatus = "指令设定已保存"
                                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) {
                                    Text("保存指令设定")
                                }
                                TextButton(
                                    onClick = {
                                        globalMemory = ""
                                        memoryDraft = ""
                                        check(prefs.edit().remove("global_memory_v1").commit())
                                        memoryStatus = "指令设定已清空"
                                    },
                                    enabled = globalMemory.isNotBlank() || memoryDraft.isNotBlank()
                                ) { Text("清空指令设定", color = ColorStop) }
                                    }
                                }
                                SettingsGroupLabel("本项目指令 · 手动添加")
                                SettingsGroupCard {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = manualMemoryDraft,
                                    onValueChange = { manualMemoryDraft = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("例如：这个项目默认使用 Kotlin + Jetpack Compose…") },
                                    minLines = 2,
                                    supportingText = { Text("8–180 字；只保存当前项目，不会自动共享到其他项目。敏感信息不允许保存。") }
                                )
                                Box {
                                    OutlinedButton(onClick = { manualMemoryCategoryExpanded = true }) {
                                        Text("记忆分类：" + when (manualMemoryCategory) {
                                            "workflow" -> "工作方式"
                                            "project" -> "项目信息"
                                            "constraint" -> "执行约束"
                                            else -> "长期偏好"
                                        })
                                    }
                                    DropdownMenu(
                                        expanded = manualMemoryCategoryExpanded,
                                        onDismissRequest = { manualMemoryCategoryExpanded = false }
                                    ) {
                                        listOf(
                                            "preference" to "长期偏好",
                                            "workflow" to "工作方式",
                                            "project" to "项目信息",
                                            "constraint" to "执行约束"
                                        ).forEach { (value, label) ->
                                            DropdownMenuItem(
                                                text = { Text(label) },
                                                onClick = {
                                                    manualMemoryCategory = value
                                                    manualMemoryCategoryExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    appRuntime.userMemoryRepository.saveManual(
                                                        activeProjectId, manualMemoryDraft, manualMemoryCategory
                                                    )
                                                }
                                            }
                                            memoryStatus = result.fold(
                                                { saved -> if (saved) "本项目指令已添加" else "这条记忆已存在，无需重复添加" },
                                                { "添加失败：" + (it.message ?: "内容无效") }
                                            )
                                            if (result.getOrNull() == true) {
                                                automaticMemories = withContext(Dispatchers.IO) {
                                                    appRuntime.userMemoryRepository.list(activeProjectId)
                                                }
                                                manualMemoryDraft = ""
                                            }
                                        }
                                    },
                                    enabled = manualMemoryDraft.trim().length in 8..180,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                ) { Text("添加到当前项目") }
                                    }
                                }
                                // 第五轮补充六：手动指令列在指令设定这一层，与自动总结分开。
                                if (manualMemories.isNotEmpty()) {
                                    Text("已添加的手动指令", color = Ink, style = NestroTypeScale.rowTitle)
                                    manualMemories.forEach { memory -> MemoryItemCard(memory) }
                                }
                                Text("聊天总结记忆", color = Ink, style = NestroTypeScale.screenTitle)
                                Text("从日常聊天里自动总结沉淀的记忆；每条都能查看、修改、删除。", color = Muted)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { importMemoryLauncher.launch(arrayOf("application/json", "text/plain")) },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("导入单条记忆 JSON") }
                                    TextButton(
                                        onClick = { showClearAutomaticMemoryConfirm = true },
                                        enabled = automaticMemories.isNotEmpty()
                                    ) { Text("清空本项目", color = ColorStop) }
                                }
                                SettingsGroupCard {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text("允许自动提取记忆", color = Ink)
                                        Text("关闭时不会额外发送记忆提取请求；开启后，符合条件的消息会再次发送给你配置的模型，候选结果经过本地过滤后保存。", color = Muted, style = NestroTypeScale.secondary)
                                    }
                                    Switch(
                                        checked = automaticMemoryEnabled,
                                        onCheckedChange = { enabled ->
                                            automaticMemoryEnabled = enabled
                                            val memoryProjectId = activeProjectId
                                            ProjectMemorySettingsStore.setEnabled(prefs, memoryProjectId, enabled)
                                            if (!enabled) {
                                                scope.launch {
                                                    appRuntime.userMemoryRepository.invalidatePendingExtractions(memoryProjectId)
                                                }
                                            }
                                        }
                                    )
                                }
                                Text("自动记忆仅保存在本机。敏感内容会在本地进行基础规则预检，但规则无法保证识别所有敏感信息。", color = Muted, style = NestroTypeScale.secondary)
                                    }
                                }
                                SettingsGroupLabel("本地语义检索")
                                SettingsGroupCard {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "可选下载 BGE-small-zh-v1.5 量化模型（下载文件限制 35 MB）到本机。安装后，向量在本机生成和缓存，不会单独上传；被召回的记忆文本会随聊天请求发送给当前配置的模型。不安装时仍可使用关键词检索。",
                                    color = Muted,
                                    style = NestroTypeScale.secondary
                                )
                                if (!embeddingModelInstalled || embeddingModelInstalling) Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                embeddingModelInstalling = true
                                                embeddingModelStatus = "正在下载并校验本地语义模型…"
                                                try {
                                                    val result = runCatchingCancellable {
                                                        withContext(Dispatchers.IO) {
                                                            KnowledgeEmbeddingModelManager.install(context)
                                                        }
                                                    }
                                                    embeddingModelInstalled = withContext(Dispatchers.IO) {
                                                        KnowledgeEmbeddingModelManager.isInstalled(context)
                                                    }
                                                    embeddingModelStatus = result.fold(
                                                        { "模型安装完成，语义检索已启用。" },
                                                        { "模型安装失败：${it.message ?: "未知错误"}；关键词检索仍可使用。" }
                                                    )
                                                } finally {
                                                    embeddingModelInstalling = false
                                                }
                                            }
                                        },
                                        enabled = !embeddingModelInstalling && !embeddingModelInstalled,
                                        colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                                    ) {
                                        Text(if (embeddingModelInstalling) "正在安装…" else if (embeddingModelInstalled) "已安装" else "下载并安装模型")
                                    }
                                    if (embeddingModelInstalling) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    }
                                }
                                if (embeddingModelStatus.isNotBlank()) Text(embeddingModelStatus, color = Muted, style = NestroTypeScale.secondary)
                                    }
                                }
                                // 第五轮补充六：本层只列自动总结的记忆；手动指令列在上一层。
                                if (autoMemories.isEmpty()) {
                                    Text("当前项目还没有自动总结的记忆。明确表达长期偏好或项目约束后，系统会尝试从聊天里总结。", color = Muted, style = NestroTypeScale.secondary)
                                } else {
                                    autoMemories.forEach { memory -> MemoryItemCard(memory) }
                                }
                                if (memoryStatus.isNotBlank()) Text(memoryStatus, color = Muted, style = NestroTypeScale.secondary)
                                if (showClearAutomaticMemoryConfirm) {
                                    AlertDialog(
                                        onDismissRequest = { showClearAutomaticMemoryConfirm = false },
                                        title = { Text("清空当前项目自动记忆？") },
                                        text = { Text("这会删除当前项目的全部自动记忆，不影响其他项目和手动全局记忆。此操作无法撤销。") },
                                        confirmButton = {
                                            TextButton(onClick = {
                                                showClearAutomaticMemoryConfirm = false
                                                scope.launch {
                                                    val result = withContext(Dispatchers.IO) {
                                                        runCatching { appRuntime.userMemoryRepository.clearProject(activeProjectId) }
                                                    }
                                                    if (result.isSuccess) {
                                                        automaticMemories = emptyList()
                                                        memoryEdits = emptyMap()
                                                        memoryStatus = "当前项目自动记忆已全部清空"
                                                    } else {
                                                        memoryStatus = "清空失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                                                    }
                                                }
                                            }) { Text("确认清空", color = ColorStop) }
                                        },
                                        dismissButton = {
                                            TextButton(onClick = { showClearAutomaticMemoryConfirm = false }) { Text("取消") }
                                        }
                                    )
                                }
                            }
                        }
                        "phone-agent" -> PhoneAgentPage(context, onBack = goBack)
                        "artifacts" -> ArtifactLibraryPage(activeProjectId, onBack = goBack)
                        "capabilities" -> CapabilityDirectoryPage(activeProjectId, onBack = goBack)
                        "mcp" -> McpToolCenterPage(appRuntime, activeProjectId, onBack = goBack)
                        "plugins" -> GeneratedPluginCenterPage(
                            application = appRuntime,
                            configs = requestModelConfigs,
                            onUsage = recordModelUsage,
                            onProviderUsage = recordProviderModelUsage,
                            onBack = goBack
                        )
                        "call" -> CallPage(
                            calleeName = if (selectedExpert != "通用助手") selectedExpert else assistantDisplayName,
                            onHangup = { page = "home" },
                            onOpenVoiceSettings = {
                                pendingModelManagerKeyPage = "category:voice"
                                page = "models"
                            },
                            customImage = customMascotBitmap,
                            hasChatModel = requestModelConfigs.isNotEmpty() || (config.apiKey.isNotBlank() && config.model.isNotBlank()),
                            onReplyTurn = { _, history ->
                                val targetConfigs = requestModelConfigs.ifEmpty { listOf(config) }
                                val chatHistory = history.map { (role, content) ->
                                    ChatMessage(UUID.randomUUID().toString(), role, content)
                                }
                                appRuntime.chatExecutionService.completeWithFallback(
                                    configs = targetConfigs,
                                    history = chatHistory,
                                    systemPrompt = "你正在和用户进行语音通话。请用自然简洁的口语直接回答，不要输出 Markdown 符号或过长列表，每次控制在 1 到 3 句话内。",
                                    onUsage = recordModelUsage
                                )
                            }
                        )
                        "knowledge" -> KnowledgePage(appRuntime.knowledgeRepository, activeProjectId, readableProjectIds, writableProjectIds, onBack = goBack)
                        "skills" -> {
                            val skillsScrollState = rememberPreservedScrollState("skills")
                            Column(Modifier.weight(1f).fillMaxWidth().background(Card2).padding(horizontal = 16.dp, vertical = 8.dp).verticalScroll(skillsScrollState), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                TextButton(onClick = goBack) { Text("‹ 返回", color = Mint) }
                                Text("本地技能库", color = Ink, style = NestroTypeScale.screenTitle)
                                Text("技能是可复用的工作指令。导入包只读取文本和元数据，不执行其中代码，也不会自动授予权限。", color = Muted, style = NestroTypeScale.secondary)
                                skills.filter { (name, _) -> !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(projectResourceScopes, ProjectResourceKind.SKILL, name, activeProjectId, readableProjectIds) }.forEach { (name, prompt) ->
                                    val isDisabled = name in disabledSkills
                                    Surface(color = Card, shape = RoundedCornerShape(12.dp), shadowElevation = if (selectedSkill == name && !isDisabled) 3.dp else 1.dp, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(name, color = if (isDisabled) Muted else if (selectedSkill == name) Mint else Ink, style = NestroTypeScale.rowTitle)
                                                    Text(prompt.take(100), color = Muted, style = NestroTypeScale.secondary)
                                                    // 第十一轮第 11 项：默认技能标注来源与许可证（署名要求）。
                                                    DEFAULT_SKILL_SOURCES[name]?.let { source ->
                                                        Text(source, color = Muted, style = NestroTypeScale.groupLabel)
                                                    }
                                                    val skillIsGlobal = projectResourceScopes[ProjectResourceScopeStore.resourceKey(ProjectResourceKind.SKILL, name)]?.contains("*") ?: true
                                                    TextButton(onClick = { updateProjectResourceScope(ProjectResourceKind.SKILL, name, skillIsGlobal.not()) }) {
                                                        Text(if (skillIsGlobal) "限定到当前项目" else "设为全局共享", color = Mint)
                                                    }
                                                    skillMetadata[name]?.let { raw ->
                                                        val metadata = runCatching { JSONObject(raw) }.getOrNull()
                                                        if (metadata != null) Text("v${metadata.optString("version")} · ${metadata.optString("source")}", color = Muted, style = NestroTypeScale.groupLabel)
                                                    }
                                                }
                                                if (isDisabled) Text("已停用", color = Muted, style = NestroTypeScale.groupLabel)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                                TextButton(enabled = !isDisabled, onClick = {
                                                    selectedSkill = name
                                                    page = "home"
                                                    if(draft.isBlank()) draft = "请使用「$name」处理：\n"
                                                }) { Text("试用", color = if(isDisabled) Muted else Mint) }
                                                TextButton(onClick = {
                                                    if (!canWriteProjectResource(ProjectResourceKind.SKILL, name)) { skillImportStatus = "当前项目没有这个技能的写入权限，不能修改。"; return@TextButton }
                                                    editingSkillName = name
                                                    skillDraftName = name
                                                    skillDraftPrompt = prompt
                                                    skillDialogError = ""
                                                    showSkillDialog = true
                                                }) { Text("编辑", color = Mint) }
                                                TextButton(onClick = {
                                                    if (!canWriteProjectResource(ProjectResourceKind.SKILL, name)) { skillImportStatus = "当前项目没有这个技能的写入权限，不能修改。"; return@TextButton }
                                                    if (!isDisabled && !canDisableSkill(name)) { skillImportStatus = "有 Agent 正在使用这个技能，不能停用。"; return@TextButton }
                                                    disabledSkills = if(isDisabled) disabledSkills - name else disabledSkills + name
                                                    if(!isDisabled && selectedSkill==name) selectedSkill = ""
                                                    prefs.edit().putString("disabled_skills_v1", disabledSkillsToJson(disabledSkills)).apply()
                                                }) { Text(if(isDisabled) "启用" else "停用", color = if(isDisabled) Mint else Muted) }
                                                TextButton(onClick = {
                                                    skillExportJson = SkillBundleParser.exportJson(name, prompt, skillMetadata[name])
                                                    val safeName = name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(40).ifBlank { "skill" }
                                                    exportSkillLauncher.launch("$safeName.nestro-skill.json")
                                                }) { Text("导出", color = Mint) }
                                                if(name !in DEFAULT_SKILLS.keys) TextButton(onClick = {
                                                    if (!canWriteProjectResource(ProjectResourceKind.SKILL, name)) { skillImportStatus = "当前项目没有这个技能的写入权限，不能修改。"; return@TextButton }
                                                     if (!canWriteSkillDependents(name)) { skillImportStatus = "有 Agent 或工作流正在使用这个技能，不能删除。"; return@TextButton }
                                                     skills = skills - name
                                                    skillMetadata = skillMetadata - name
                                                    disabledSkills = disabledSkills - name
                                                    expertProfiles = expertProfiles.mapValues { (_, profile) -> profile.copy(skillNames = profile.skillNames - name) }
                                                    // 第十一轮第 7 项：主助手挂载同步清理，否则之后所有资料编辑被校验整份拒绝。
                                                    if (name in mainAssistantProfile.skillNames) {
                                                        mainAssistantProfile = mainAssistantProfile.copy(skillNames = mainAssistantProfile.skillNames - name)
                                                        saveMainAssistantProfile(prefs, mainAssistantProfile)
                                                    }
                                                    expertRevisions = expertRevisions.mapValues { (_, rows) -> rows.map { it.copy(profile = it.profile.copy(skillNames = it.profile.skillNames - name)) } }
                                                    expertTemplates = expertTemplates.map { it.copy(profile = it.profile.copy(skillNames = it.profile.skillNames - name)) }
                                                    workflows = workflows.map { workflow -> workflow.copy(steps = workflow.steps.map { step -> if (step.kind == WorkflowStepKind.SKILL && step.targetId.ifBlank { step.title } == name) step.copy(enabled = false) else step }) }
                                                    val remainingSkillScopes = ProjectResourceScopeStore.removeResourceScope(
                                                        projectResourceScopes, ProjectResourceKind.SKILL, name
                                                    )
                                                    prefs.edit().putString("skills",skillMapToJson(skills))
                                                        .putString("project_resource_scopes_v1", ProjectResourceScopeStore.encode(remainingSkillScopes))
                                                        .putString("skill_metadata_v1",skillMetadataToJson(skillMetadata))
                                                        .putString("disabled_skills_v1",disabledSkillsToJson(disabledSkills))
                                                        .putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles))
                                                        .putString("expert_versions_v1", ExpertRevisionCodec.encode(expertRevisions))
                                                        .putString("expert_templates_v1", ExpertTemplateCodec.encode(expertTemplates))
                                                        .putString("workflows_v1", WorkflowDefinitionCodec.encode(workflows)).commit()
                                                    projectResourceScopes = remainingSkillScopes
                                                    if(selectedSkill==name) selectedSkill=""
                                                }) { Text("删除", color = ColorStop) }
                                            }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(onClick = {
                                        editingSkillName = ""
                                        skillDraftName = ""
                                        skillDraftPrompt = ""
                                        skillDialogError = ""
                                        showSkillDialog = true
                                    }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) {
                                        Text("＋ 创建技能")
                                    }
                                    OutlinedButton(onClick = { importSkillLauncher.launch(arrayOf("application/json", "text/markdown", "text/plain")) }, modifier = Modifier.weight(1f)) {
                                        Text("导入技能包")
                                    }
                                }
                                if (selectedSkill.isNotBlank()) OutlinedButton(onClick = { selectedSkill = "" }, modifier = Modifier.fillMaxWidth()) { Text("本轮不使用技能") }
                                if (skillImportStatus.isNotBlank()) Text(skillImportStatus, color = Muted, style = NestroTypeScale.secondary)
                                 if (skillExportStatus.isNotBlank()) Text(skillExportStatus, color = Muted, style = NestroTypeScale.secondary)
                            }
                        }
                        else -> SimplePage("Nestro", "本地优先的 AI 助手")
                    }
                    }
                    // 改版新 a 步（设计图 01）：底部双板块（对话框 / 工作台）已删——主界面只剩顶栏、对话流、输入框；
                    // 全局功能全在设置栏（抽屉底部「设置」），对话框即首页（第十轮第 3 项）。
                }
                }
                // 第四轮 P1-C（接开头的 Row）：手机抽屉悬浮层——遮罩点按关抽屉，抽屉自适应宽，
                // 主界面留在右侧可见（效果图 02）；画在主界面之后、Snackbar 之前，层级在最上层。
                if (drawerMounted && screenWidthDp < 600) {
                    AnimatedVisibility(
                        visible = showDrawer,
                        enter = fadeIn(animationSpec = tween(NestroMotion.FADE_IN)),
                        exit = fadeOut(animationSpec = tween(NestroMotion.STANDARD_OUT))
                    ) {
                        Box(
                            Modifier.fillMaxSize()
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.32f))
                                .clickable { showDrawer = false }
                        )
                    }
                    AnimatedVisibility(
                        visible = showDrawer,
                        enter = slideInHorizontally(animationSpec = tween(NestroMotion.DRAWER_IN)) { -it } + fadeIn(tween(NestroMotion.FADE_IN)),
                        exit = slideOutHorizontally(animationSpec = tween(NestroMotion.DRAWER_OUT)) { -it } + fadeOut(tween(NestroMotion.STANDARD_OUT))
                    ) {
                        NavigationDrawerContent(
                            modifier = Modifier.width(adaptiveDrawerWidth).fillMaxHeight(),
                            assistantName = assistantDisplayName,
                            customImage = mainCustomMascotBitmap,
                            experts = experts,
                            expertProfiles = expertProfiles,
                            expertTeams = expertTeams,
                            onOpenMainChat = { page = "home"; showDrawer = false },
                            onOpenExpertChat = { name -> openExpertChat(name); showDrawer = false },
                            onOpenTeamChat = { teamId, teamName -> openExpertTeamChat(teamId, teamName); showDrawer = false },
                            onCreateExpert = { showDrawer = false; openCreateExpertDialog() },
                            onCreateTeam = { showDrawer = false; openCreateTeamDialog() },
                            onNavigate = { destination -> if (destination == "settings") settingsDetail = null; page = destination; showDrawer = false },
                            onClose = { showDrawer = false }
                        )
                    }
                }
                // 状态反馈 Snackbar（改版新 a 步）：浮在输入胶囊上方，不占常驻位。
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
                )
            }
        }

    if (showBackupRestoreConfirm && pendingBackupUri != null) {
        AlertDialog(
            onDismissRequest = { showBackupRestoreConfirm = false; pendingBackupUri = null },
            title = { Text("确认恢复本地备份？") },
            text = { Text("恢复会覆盖当前设备中的会话、项目、知识库、记忆和配置。API Key 不会从备份导入。建议先导出当前数据，再继续。") },
            confirmButton = {
                TextButton(onClick = {
                    val uri = pendingBackupUri
                    showBackupRestoreConfirm = false
                    pendingBackupUri = null
                    if (uri != null) performBackupRestore(uri)
                }) { Text("覆盖并恢复", color = ColorStop) }
            },
            dismissButton = { TextButton(onClick = { showBackupRestoreConfirm = false; pendingBackupUri = null }) { Text("取消") } }
        )
    }


    if (showTeamDialog) {
        AlertDialog(
            onDismissRequest = { showTeamDialog = false },
            title = { Text(if (editingTeamId.isBlank()) "创建群聊" else "编辑群聊") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(teamDraftName, { teamDraftName = it }, label = { Text("群聊名称") }, singleLine = true)
                    OutlinedTextField(teamDraftDescription, { teamDraftDescription = it }, label = { Text("群聊分工") }, minLines = 2)
                    Text("选择成员，至少 2 位", color = Ink, style = NestroTypeScale.value)
                    experts.filter { expert ->
                        !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(
                            projectResourceScopes, ProjectResourceKind.EXPERT, expert, activeProjectId, readableProjectIds
                        )
                    }.forEach { expert ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = expert in teamDraftMembers, enabled = expertProfiles[expert]?.enabled != false, onCheckedChange = { checked ->
                                teamDraftMembers = if (checked) teamDraftMembers + expert else teamDraftMembers - expert
                            })
                            Text(expert, color = Ink)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (projectResourceScopesReadOnly) {
                        status = "项目资源范围数据校验失败，已锁定资源创建与修改。"
                        return@TextButton
                    }
                    val name = teamDraftName.trim()
                    if (name.isNotBlank() && name.length <= 40 && teamDraftDescription.length <= 300 && teamDraftMembers.size in 2..4 &&
                        expertTeams.none { it.name == name && it.id != editingTeamId }
                    ) {
                        val team = ExpertTeam(
                            id = editingTeamId.ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            description = teamDraftDescription.trim().take(300),
                            members = teamDraftMembers.filter { it in experts }.take(4)
                        )
                        if (team.members.size in 2..4 && team.members.distinct().size == team.members.size) {
                            if (editingTeamId.isBlank() && !assignNewProjectResourceScope(ProjectResourceKind.TEAM, team.id)) return@TextButton
                            if (editingTeamId.isNotBlank() && !canWriteProjectResource(ProjectResourceKind.TEAM, editingTeamId)) return@TextButton
                            expertTeams = if (editingTeamId.isBlank()) expertTeams + team else expertTeams.map { if (it.id == editingTeamId) team else it }
                            check(prefs.edit().putString("expert_teams_v1", expertTeamsToJson(expertTeams)).commit()) { "群聊保存失败" }
                        }
                        showTeamDialog = false
                    }
                }) { Text("保存群聊", color = Mint) }
            },
            dismissButton = { TextButton(onClick = { showTeamDialog = false }) { Text("取消") } }
        )
    }

    if (showEditMessageDialog) {
        AlertDialog(
            onDismissRequest = { showEditMessageDialog = false },
            title = { Text("编辑用户消息") },
            text = {
                OutlinedTextField(
                    value = editMessageDraft,
                    onValueChange = { editMessageDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 8
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val edited = editMessageDraft.trim()
                    val index = messages.indexOfFirst { it.id == editMessageId }
                    if (edited.isNotBlank() && index >= 0) {
                        messages = messages.take(index)
                        conversations = ConversationPreferencesStore.saveConversationMessages(prefs, activeConversationId, messages, activeProjectId, conversations)
                        sendPrompt(edited)
                    }
                    showEditMessageDialog = false
                }) { Text("保存并重新发送", color = Mint) }
            },
            dismissButton = { TextButton(onClick = { showEditMessageDialog = false }) { Text("取消") } }
        )
    }

    if (showSkillImportDialog && pendingSkillBundle != null) {
        val bundle = pendingSkillBundle!!
        val importReadableProjectIds = if (!projectResourceScopesReadOnly) ProjectAccessControlStore.readableSourceProjects(
            prefs, activeProjectId, projects.filter { it.archivedAt == 0L }.map { it.id }.toSet()
        ) else emptySet()
        val importVisibleSkills = skills.filterKeys { skillName ->
            !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(
                projectResourceScopes, ProjectResourceKind.SKILL, skillName, activeProjectId, importReadableProjectIds
            )
        }
        val dependencyIssues = remember(bundle, importVisibleSkills, skillMetadata, disabledSkills) {
            SkillDependencyResolver.inspectCandidate(bundle, importVisibleSkills, skillMetadata, disabledSkills)
        }
        val incompatibleDependents = remember(bundle, skills, skillMetadata) {
            SkillDependencyResolver.findIncompatibleDependents(bundle.name, bundle.version, skills, skillMetadata)
        }
        val dependentCompatibilityPassed = incompatibleDependents?.isEmpty() == true
        AlertDialog(
            onDismissRequest = { showSkillImportDialog = false; pendingSkillBundle = null },
            title = { Text("审核技能导入") },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bundle.name, color = Ink, style = NestroTypeScale.rowTitle)
                    Text("版本：${bundle.version} · 来源：${bundle.source}", color = Muted, style = NestroTypeScale.secondary)
                    if (bundle.description.isNotBlank()) Text(bundle.description, color = Muted)
                    Text("声明权限：${bundle.permissions.joinToString().ifBlank { "无" }}", color = if (bundle.permissions.isEmpty()) Muted else Muted)
                    Text("依赖：${bundle.dependencies.joinToString { it.name + "@" + it.version }.ifBlank { "无" }}", color = Muted, style = NestroTypeScale.secondary)
                    if (dependencyIssues.isNotEmpty()) Text(
                        "依赖未满足，暂不能安装：\n" + dependencyIssues.joinToString("；"),
                        color = ColorStop,
                        style = NestroTypeScale.secondary
                    )
                    if (incompatibleDependents == null) Text(
                        "无法核验现有技能的依赖元数据，已阻止覆盖。",
                        color = ColorStop,
                        style = NestroTypeScale.secondary
                    ) else if (incompatibleDependents.isNotEmpty()) Text(
                        "更新会破坏以下技能的版本约束，暂不能安装：\n" + incompatibleDependents.joinToString("、"),
                        color = ColorStop,
                        style = NestroTypeScale.secondary
                    )
                    Text("指令预览", color = Ink, style = NestroTypeScale.value)
                    Text(bundle.prompt.take(900), color = Muted, style = NestroTypeScale.secondary)
                    Text("安装只保存提示词和元数据。权限声明不会自动开启无障碍、文件访问或 MCP，也不会执行第三方代码。", color = Muted, style = NestroTypeScale.secondary)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !projectResourceScopesReadOnly && dependencyIssues.isEmpty() && dependentCompatibilityPassed,
                    onClick = {
                    if (projectResourceScopesReadOnly) {
                        skillImportStatus = "项目资源范围数据校验失败，已锁定资源导入。"
                        return@TextButton
                    }
                    val liveReadableProjectIds = ProjectAccessControlStore.readableSourceProjects(
                        prefs, activeProjectId, projects.filter { it.archivedAt == 0L }.map { it.id }.toSet()
                    )
                    val liveVisibleSkills = skills.filterKeys { skillName ->
                        ProjectResourceScopeStore.isVisibleFromProjects(
                            projectResourceScopes, ProjectResourceKind.SKILL, skillName, activeProjectId, liveReadableProjectIds
                        )
                    }
                    val liveDependencyIssues = SkillDependencyResolver.inspectCandidate(
                        bundle, liveVisibleSkills, skillMetadata, disabledSkills
                    )
                    if (liveDependencyIssues.isNotEmpty()) {
                        skillImportStatus = "技能依赖在当前项目中不可用，已阻止安装：" + liveDependencyIssues.joinToString("；")
                        return@TextButton
                    }
                    val liveIncompatibleDependents = SkillDependencyResolver.findIncompatibleDependents(
                        bundle.name, bundle.version, skills, skillMetadata
                    )
                    if (liveIncompatibleDependents == null) {
                        skillImportStatus = "无法核验现有技能依赖元数据，已阻止覆盖。"
                        return@TextButton
                    }
                    if (liveIncompatibleDependents.isNotEmpty()) {
                        skillImportStatus = "更新会破坏已有技能依赖，已阻止安装：" + liveIncompatibleDependents.joinToString("、")
                        return@TextButton
                    }
                    val replacing = bundle.name in skills
                    if (replacing && !canWriteProjectResource(ProjectResourceKind.SKILL, bundle.name)) return@TextButton
                    if (!replacing && !assignNewProjectResourceScope(ProjectResourceKind.SKILL, bundle.name)) return@TextButton
                    skills = skills + (bundle.name to bundle.prompt)
                    skillMetadata = skillMetadata + (bundle.name to SkillBundleParser.metadataJson(bundle))
                    disabledSkills = disabledSkills - bundle.name
                    prefs.edit()
                        .putString("skills", skillMapToJson(skills))
                        .putString("skill_metadata_v1", skillMetadataToJson(skillMetadata))
                        .putString("disabled_skills_v1", disabledSkillsToJson(disabledSkills))
                        .apply()
                    skillImportStatus = if(replacing) "同名技能已更新并启用" else "技能已安装到本地"
                    showSkillImportDialog = false
                    pendingSkillBundle = null
                }) { Text("确认安装", color = Mint) }
            },
            dismissButton = {
                TextButton(onClick = { showSkillImportDialog = false; pendingSkillBundle = null }) { Text("取消") }
            }
        )
    }

    if (showRecallDialog) {
        AlertDialog(
            onDismissRequest = { showRecallDialog = false },
            title = { Text("本次回答参考的历史") },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    recallSources.forEach { source ->
                        Column(Modifier.fillMaxWidth().clickable {
                            val target = conversations.firstOrNull { it.id == source.conversationId }
                            if (target != null) {
                                scope.launch {
                                    val targetMessages = if (databaseReady) {
                                        withContext(Dispatchers.IO) {
                                            appRuntime.conversationPersistenceService.loadMessages(target.id).orEmpty()
                                        }
                                    } else target.messages
                                    activeConversationId = target.id
                                    activeProjectId = target.projectId
                                    applyConversationContext(target.id, target.projectId)
                                    messages = targetMessages
                                    conversations = conversations.map { record ->
                                        if (record.id == target.id) record.copy(messages = targetMessages, messagesLoaded = true) else record
                                    }
                                    conversations.firstOrNull { it.id == target.id }?.let { persistedConversationVersions[target.id] = it.hashCode() }
                                    prefs.edit().putString("active_conversation_id", target.id).putString("active_project_id", target.projectId)
                                        .putString("selected_team_id", selectedTeamId).apply()
                                    page = "home"
                                }
                            }
                            showRecallDialog = false
                        }.padding(vertical = 8.dp)) {
                            Text(source.title, color = Mint, style = NestroTypeScale.rowTitle)
                            Text("${if (source.role == "user") "用户" else "Nestro"} · 消息 ${source.messageId.take(8)}", color = Muted, style = NestroTypeScale.groupLabel)
                            Text(source.excerpt, color = Ink, style = NestroTypeScale.secondary, maxLines = 4)
                        }
                        HorizontalDivider(color = Line)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRecallDialog = false }) { Text("关闭", color = Mint) } }
        )
    }

    if (showSkillDialog) {
        AlertDialog(
            onDismissRequest = { showSkillDialog = false; editingSkillName=""; skillDialogError="" },
            title = { Text(if(editingSkillName.isBlank()) "创建本地技能" else "编辑本地技能") },
            text = {
                Column {
                    OutlinedTextField(value = skillDraftName, onValueChange = { skillDraftName = it.take(40) }, label = { Text("技能名称") }, singleLine = true, enabled = editingSkillName !in DEFAULT_SKILLS.keys)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = skillDraftPrompt, onValueChange = { skillDraftPrompt = it.take(8000) }, label = { Text("工作指令") }, placeholder = { Text("描述技能要如何处理任务、输出格式和注意事项。") }, minLines = 4)
                    if(skillDialogError.isNotBlank()) Text(skillDialogError,color=ColorStop,style=NestroTypeScale.secondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (projectResourceScopesReadOnly) {
                        skillDialogError = "项目资源范围数据校验失败，已锁定资源创建与修改。"
                        return@TextButton
                    }
                    val name = skillDraftName.trim()
                    val prompt = skillDraftPrompt.trim()
                    val duplicate = name in skills && name != editingSkillName
                    if(name.isBlank() || prompt.isBlank()) {
                        skillDialogError = "名称和工作指令不能为空。"
                    } else if(name.length>40 || prompt.length>8000) {
                        skillDialogError = "名称最多 40 字，指令最多 8000 字。"
                    } else if(duplicate) {
                        skillDialogError = "已有同名技能，请更换名称。"
                    } else {
                        val oldName = editingSkillName
                        if (oldName.isNotBlank() && !canWriteProjectResource(ProjectResourceKind.SKILL, oldName)) return@TextButton
                        if (oldName.isNotBlank() && oldName != name && !canWriteSkillDependents(oldName)) return@TextButton
                        if (oldName.isBlank() && !assignNewProjectResourceScope(ProjectResourceKind.SKILL, name)) return@TextButton
                        val updated = if(oldName.isNotBlank() && oldName!=name) skills - oldName else skills
                        skills = updated + (name to prompt)
                        if(oldName.isNotBlank() && oldName!=name) {
                            expertProfiles = expertProfiles.mapValues { (_, profile) -> profile.copy(skillNames = profile.skillNames.map { if (it == oldName) name else it }) }
                            if (oldName in mainAssistantProfile.skillNames) {
                                mainAssistantProfile = mainAssistantProfile.copy(
                                    skillNames = mainAssistantProfile.skillNames.map { if (it == oldName) name else it }
                                )
                                saveMainAssistantProfile(prefs, mainAssistantProfile)
                            }
                            expertRevisions = expertRevisions.mapValues { (_, rows) -> rows.map { it.copy(profile = it.profile.copy(skillNames = it.profile.skillNames.map { skill -> if (skill == oldName) name else skill })) } }
                            expertTemplates = expertTemplates.map { it.copy(profile = it.profile.copy(skillNames = it.profile.skillNames.map { skill -> if (skill == oldName) name else skill })) }
                            workflows = workflows.map { workflow -> workflow.copy(steps = workflow.steps.map { step -> if (step.kind == WorkflowStepKind.SKILL && step.targetId.ifBlank { step.title } == oldName) step.copy(targetId = name) else step }) }
                            val oldMetadata=skillMetadata[oldName]
                            skillMetadata = skillMetadata - oldName
                            if(oldMetadata!=null) skillMetadata = skillMetadata + (name to oldMetadata)
                            val wasDisabled = oldName in disabledSkills
                            if(wasDisabled) disabledSkills = (disabledSkills - oldName) + name
                            if(selectedSkill==oldName) selectedSkill=if(wasDisabled) "" else name
                        }
                        val renamedSkillScopes = if (oldName.isNotBlank() && oldName != name) {
                            ProjectResourceScopeStore.renameResourceScope(
                                projectResourceScopes, ProjectResourceKind.SKILL, oldName, name
                            )
                        } else null
                        val skillEditor = prefs.edit().putString("skills",skillMapToJson(skills))
                            .putString("skill_metadata_v1",skillMetadataToJson(skillMetadata))
                            .putString("disabled_skills_v1",disabledSkillsToJson(disabledSkills))
                            .putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles))
                             .putString("expert_versions_v1", ExpertRevisionCodec.encode(expertRevisions))
                             .putString("expert_templates_v1", ExpertTemplateCodec.encode(expertTemplates))
                             .putString("workflows_v1", WorkflowDefinitionCodec.encode(workflows))
                        if (renamedSkillScopes != null) {
                            skillEditor.putString("project_resource_scopes_v1", ProjectResourceScopeStore.encode(renamedSkillScopes))
                        }
                        check(skillEditor.commit()) { "技能及项目范围保存失败" }
                        if (renamedSkillScopes != null) projectResourceScopes = renamedSkillScopes
                        if(name !in disabledSkills) selectedSkill=name
                        skillDraftName = ""
                        skillDraftPrompt = ""
                        editingSkillName = ""
                        skillDialogError = ""
                        showSkillDialog = false
                    }
                }) { Text("保存", color = Mint) }
            },
            dismissButton = { TextButton(onClick = { showSkillDialog = false; editingSkillName=""; skillDialogError="" }) { Text("取消") } }
        )
    }

    // P0 #3：聊天一句话自创技能的可执行插件草案预览。确认后安装并启用，注册为 plugin.* 工具。
    if (generatedPluginDraft != null) {
        val draft = generatedPluginDraft!!
        AlertDialog(
            onDismissRequest = { generatedPluginDraft = null; pluginDraftError = "" },
            title = { Text("安装可执行技能") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${draft.name} · ${draft.id} · v${draft.version}", style = NestroTypeScale.rowTitle)
                    Text(draft.description, style = NestroTypeScale.secondary)
                    Text("输入参数：${draft.inputs.joinToString { it.name + if (it.required) "（必填）" else "（可选）" }}", style = NestroTypeScale.secondary)
                    draft.steps.forEachIndexed { index, step ->
                        Text("${index + 1}. ${step.id} → ${step.toolId}", style = NestroTypeScale.secondary)
                    }
                    Text("安全边界：不执行任意代码；只组合现有已注册工具；高风险步骤仍需你确认。", style = NestroTypeScale.secondary)
                    Text("安装后即启用，注册为工具 plugin.${draft.id}，下次派活可以直接调用；在插件中心可停用或卸载。", style = NestroTypeScale.secondary)
                    if (pluginDraftError.isNotBlank()) Text(pluginDraftError, color = ColorStop, style = NestroTypeScale.secondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val result = runCatching {
                        val catalog = appRuntime.agentToolCatalog
                        val store = GeneratedPluginStore(appRuntime)
                        store.install(draft, catalog)
                        store.setEnabled(draft.id, true, catalog)
                        appRuntime.refreshGeneratedPluginTools()
                        // M-1：安装并启用即顺手授予当前项目——插件工具 defaultGranted=false，
                        // 不授权限下次派活会被能力授权拦截。refresh 之后描述符已注册，顺序成立。
                        CapabilityRegistryStore.setGranted(prefs, activeProjectId, "plugin.${draft.id}", true)
                    }
                    result.onSuccess {
                        val updatedMessages = messages + ChatMessage(UUID.randomUUID().toString(), "assistant", chatPluginInstalledMessage(draft))
                        conversations = ConversationPreferencesStore.saveConversationMessages(prefs, activeConversationId, updatedMessages, activeProjectId, conversations)
                        messages = updatedMessages
                        generatedPluginDraft = null
                        pluginDraftError = ""
                        status = "技能已安装并启用"
                    }.onFailure {
                        pluginDraftError = it.message ?: "安装失败"
                    }
                }) { Text("安装并启用", color = Mint) }
            },
            dismissButton = { TextButton(onClick = { generatedPluginDraft = null; pluginDraftError = "" }) { Text("丢弃") } }
        )
    }

    if (pendingTeamBundle != null) {
        val bundle = pendingTeamBundle!!
        AlertDialog(
            onDismissRequest = { pendingTeamBundle = null },
            title = { Text("导入群聊预览") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(bundle.name, color = Ink, style = NestroTypeScale.rowTitle)
                Text(bundle.description, color = Muted)
                Text("成员：${bundle.members.joinToString("、") { it.name }}", color = Mint)
                Text("导入后会一并安装成员 Agent 配置；同名 Agent 的角色指令将被更新。", color = Muted)
            } },
            confirmButton = { TextButton(onClick = {
                if (projectResourceScopesReadOnly) {
                    teamImportStatus = "项目资源范围数据校验失败，已锁定资源导入。"
                    return@TextButton
                }
                if (bundle.members.size !in 2..4 || bundle.members.map { it.name }.distinct().size != bundle.members.size) {
                    teamImportStatus = "群聊成员必须为 2–4 位且不能重复。"
                    pendingTeamBundle = null
                    return@TextButton
                }
                val previousTeam=expertTeams.firstOrNull { it.name==bundle.name }
                if (previousTeam != null && !canWriteProjectResource(ProjectResourceKind.TEAM, previousTeam.id)) return@TextButton
                val existingExpertNames = experts.toSet()
                if (bundle.members.any { it.name in experts && !canWriteProjectResource(ProjectResourceKind.EXPERT, it.name) }) return@TextButton
                val team = ExpertTeam(previousTeam?.id ?: UUID.randomUUID().toString(), bundle.name, bundle.description, bundle.members.map { it.name })
                bundle.members.filter { it.name !in existingExpertNames }.forEach { member ->
                    if (!assignNewProjectResourceScope(ProjectResourceKind.EXPERT, member.name)) return@TextButton
                }
                if (previousTeam == null && !assignNewProjectResourceScope(ProjectResourceKind.TEAM, team.id)) return@TextButton
                bundle.members.forEach { member ->
                    if (member.name !in experts) experts = experts + member.name
                    expertPrompts = expertPrompts + (member.name to member.prompt)
                }
                expertTeams = expertTeams.filterNot { it.name == bundle.name } + team
                if(selectedTeamId==previousTeam?.id) selectedTeamId=team.id
                prefs.edit().putString("experts", JSONArray(experts).toString())
                    .putString("expert_prompts", expertPromptsToJson(expertPrompts))
                    .putString("expert_teams_v1", expertTeamsToJson(expertTeams))
                    .putString("selected_team_id",selectedTeamId).apply()
                teamImportStatus = "已导入群聊：" + bundle.name
                pendingTeamBundle = null
            }) { Text("导入群聊", color = Mint) } },
            dismissButton = { TextButton(onClick = { pendingTeamBundle = null }) { Text("取消") } }
        )
    }

    if (pendingExpertBundle != null) {
        val bundle = pendingExpertBundle!!
        AlertDialog(
            onDismissRequest = { pendingExpertBundle = null },
            title = { Text("导入 Agent 预览") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(bundle.name, color = Ink, style = NestroTypeScale.rowTitle)
                Text("版本：${bundle.version} · ${bundle.group} 组 · ${bundle.avatar}", color = Muted)
                Text(bundle.description.ifBlank { "无描述" }, color = Muted)
                Text("挂载技能：${bundle.skillNames.joinToString().ifBlank { "无" }}", color = Muted)
                Text("状态：${if (bundle.enabled) "启用" else "停用"} · Temperature：${bundle.temperature ?: "模型默认"} · Max tokens：${bundle.maxTokens ?: "模型默认"}", color = Muted)
                Text("角色指令", color = Mint)
                Text(bundle.prompt, color = Ink)
                if (bundle.name in experts) Text("同名 Agent 已存在，导入将更新角色指令。", color = Muted)
            } },
            confirmButton = { TextButton(onClick = {
                if (projectResourceScopesReadOnly) {
                    expertImportStatus = "项目资源范围数据校验失败，已锁定资源导入。"
                    return@TextButton
                }
                val isNewExpert = bundle.name !in experts
                if (!isNewExpert && !canWriteProjectResource(ProjectResourceKind.EXPERT, bundle.name)) return@TextButton
                if (isNewExpert && !assignNewProjectResourceScope(ProjectResourceKind.EXPERT, bundle.name)) return@TextButton
                val missingSkills = bundle.skillNames.filter { skillName ->
                    skillName !in skills || skillName in disabledSkills || projectResourceScopesReadOnly ||
                        !ProjectResourceScopeStore.isVisibleFromProjects(
                            projectResourceScopes, ProjectResourceKind.SKILL, skillName, activeProjectId, readableProjectIds
                        )
                }
                if (missingSkills.isNotEmpty()) {
                    expertImportStatus = "导入未完成，以下挂载技能不存在、已停用或当前项目无读取权限：${missingSkills.joinToString()}"
                    return@TextButton
                }
                val previousProfile = expertProfiles[bundle.name] ?: if (bundle.name in experts) ExpertProfile() else null
                if (previousProfile != null) {
                    expertRevisions = expertRevisions + (bundle.name to (expertRevisions[bundle.name].orEmpty() + ExpertRevision(previousProfile.version, expertPrompts[bundle.name].orEmpty(), previousProfile, System.currentTimeMillis())).takeLast(20))
                }
                experts = if (bundle.name in experts) experts else experts + bundle.name
                expertPrompts = expertPrompts + (bundle.name to bundle.prompt)
                expertProfiles = expertProfiles + (bundle.name to bundle.profile())
                if (!bundle.enabled && selectedExpert == bundle.name) {
                    selectedExpert = "通用助手"
                    prefs.edit().putString("selected_expert", selectedExpert).apply()
                }
                prefs.edit().putString("experts", JSONArray(experts).toString())
                    .putString("expert_prompts", expertPromptsToJson(expertPrompts))
                    .putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles))
                    .putString("expert_versions_v1", ExpertRevisionCodec.encode(expertRevisions)).apply()
                expertImportStatus = "已导入 Agent：" + bundle.name
                pendingExpertBundle = null
            }) { Text("导入", color = Mint) } },
            dismissButton = { TextButton(onClick = { pendingExpertBundle = null }) { Text("取消") } }
        )
    }

    if (agentApprovalPrompt != null && !workflowApprovalVisible) {
        Surface(
            color = Card,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (workflowUiState.agentApprovalRequests.value.size > 1)
                        "有 ${workflowUiState.agentApprovalRequests.value.size} 项任务操作等待授权"
                    else "有一项任务操作等待授权",
                    color = Ink,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { workflowApprovalVisible = true }) { Text("查看审批", color = Mint) }
            }
        }
    }

    if (agentApprovalPrompt != null && workflowApprovalVisible) {
        val approval = requireNotNull(agentApprovalPrompt)
        AlertDialog(
            onDismissRequest = { workflowApprovalVisible = false },
            title = { Text("任务操作需要授权", color = Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("能力：${approval.request.toolId}", color = Ink)
                    Text(approval.request.reason, color = Muted)
                    Text("授权一次只允许当前操作；当前任务全部授权仅在本次任务中有效。未选择前，任务会保持等待。", color = Muted)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                appRuntime.agentApprovalCoordinator.respond(
                                    approval.request.id,
                                    app.nestro.agent.AgentApprovalDecision.AUTHORIZE_ONCE
                                )
                            }
                            val restoredRequest = ChatRequestStateStore.load(prefs)
                            if (restoredRequest?.status == "restored" && restoredRequest.requestId == approval.request.scopeId) {
                                status = "授权已记录，重新发送恢复的原请求即可继续。"
                            }
                            refreshApprovalQueue(showNext = true)
                        }
                    }) { Text("授权一次", color = Mint) }
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                appRuntime.agentApprovalCoordinator.respond(
                                    approval.request.id,
                                    app.nestro.agent.AgentApprovalDecision.AUTHORIZE_TASK
                                )
                            }
                            val restoredRequest = ChatRequestStateStore.load(prefs)
                            if (restoredRequest?.status == "restored" && restoredRequest.requestId == approval.request.scopeId) {
                                status = "当前请求已授权，重新发送恢复的原请求即可继续。"
                            }
                            refreshApprovalQueue(showNext = true)
                        }
                    }) { Text("当前任务全部授权", color = Mint) }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        workflowUiState.deferCurrentApproval()
                        workflowApprovalVisible = workflowUiState.agentApprovalRequests.value.size > 1
                    }) { Text("稍后处理", color = Muted) }
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                appRuntime.agentApprovalCoordinator.respond(
                                    approval.request.id,
                                    app.nestro.agent.AgentApprovalDecision.REJECT
                                )
                            }
                            val restoredRequest = ChatRequestStateStore.load(prefs)
                            if (restoredRequest?.status == "restored" && restoredRequest.requestId == approval.request.scopeId) {
                                status = "已拒绝，重新发送恢复的原请求后将按拒绝结果处理。"
                            }
                            refreshApprovalQueue(showNext = true)
                        }
                    }) { Text("拒绝", color = Muted) }
                }
            }
        )
    }

    if (showExpertDialog) {
        AlertDialog(
            onDismissRequest = { showExpertDialog = false; expertDialogError = "" },
            title = { Text(if (editingExpertName.isBlank()) "创建 Agent" else "编辑 Agent") },
            text = {
                Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = expertDraft, onValueChange = { expertDraft = it; expertDialogError = "" }, label = { Text("Agent 名称") }, singleLine = true)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = expertPromptDraft, onValueChange = { expertPromptDraft = it }, label = { Text("Agent 角色与工作要求") }, placeholder = { Text("例如：你是一位严谨的中文文案编辑，先判断目标读者，再给出可直接发布的文案。") }, minLines = 4)
                    OutlinedTextField(value = expertGroupDraft, onValueChange = { expertGroupDraft = it.take(30) }, label = { Text("分组") }, singleLine = true)
                    OutlinedTextField(value = expertAvatarDraft, onValueChange = { expertAvatarDraft = it.take(8) }, label = { Text("头像 Emoji") }, singleLine = true)
                    // 改版第 b 步：创建 Agent 时可自定义吉祥物形象（目前内置只有卡皮巴拉；第 f 步接完整形象系统）。
                    Text("吉祥物形象", color = Mint, style = NestroTypeScale.rowTitle)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            onClick = { expertMascotDraft = "capybara" },
                            shape = RoundedCornerShape(12.dp),
                            color = if (expertMascotDraft == "capybara") Card2 else Card,
                            border = BorderStroke(1.dp, if (expertMascotDraft == "capybara") Mint else Line)
                        ) { Text("卡皮巴拉", modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp), color = Ink) }
                        Surface(
                            onClick = { expertMascotDraft = "" },
                            shape = RoundedCornerShape(12.dp),
                            color = if (expertMascotDraft.isBlank()) Card2 else Card,
                            border = BorderStroke(1.dp, if (expertMascotDraft.isBlank()) Mint else Line)
                        ) { Text("无（只用头像）", modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp), color = Ink) }
                    }
                    OutlinedTextField(value = expertDescriptionDraft, onValueChange = { expertDescriptionDraft = it.take(300) }, label = { Text("Agent 简介") }, singleLine = false, minLines = 2)
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = expertEnabledDraft, onCheckedChange = { expertEnabledDraft = it }); Text("启用此 Agent", color = Ink) }
                    Text("挂载技能（仅启用技能可新挂载）", color = Mint, style = NestroTypeScale.rowTitle)
                    skills.filterKeys { skillName ->
                        !projectResourceScopesReadOnly && ProjectResourceScopeStore.isVisibleFromProjects(
                            projectResourceScopes, ProjectResourceKind.SKILL, skillName, activeProjectId, readableProjectIds
                        )
                    }.forEach { (skillName, _) ->
                        val attached = skillName in expertSkillDraft
                        val disabled = skillName in disabledSkills
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = attached, enabled = !disabled || attached, onCheckedChange = { checked -> expertSkillDraft = if (checked) expertSkillDraft + skillName else expertSkillDraft - skillName })
                            Text(skillName + if (disabled) "（已停用，执行时跳过）" else "", color = if (disabled) Muted else Ink)
                        }
                    }
                    OutlinedTextField(value = expertTemperatureDraft, onValueChange = { expertTemperatureDraft = it.take(8) }, label = { Text("Temperature（留空使用模型默认）") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = expertMaxTokensDraft, onValueChange = { expertMaxTokensDraft = it.filter(Char::isDigit).take(5) }, label = { Text("最大输出 Token（留空使用模型默认）") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    if (expertDialogError.isNotBlank()) Text(expertDialogError, color = ColorStop, style = NestroTypeScale.secondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (projectResourceScopesReadOnly) {
                        expertDialogError = "项目资源范围数据校验失败，已锁定资源创建与修改。"
                        return@TextButton
                    }
                    val name = expertDraft.trim()
                    val oldName = editingExpertName
                    val validationError = ExpertCatalogRules.validateDefinition(name, expertPromptDraft, oldName, experts)
                    if (validationError != null) {
                        expertDialogError = validationError
                        return@TextButton
                    }
                    if (oldName.isNotBlank() && !canWriteProjectResource(ProjectResourceKind.EXPERT, oldName)) {
                        expertDialogError = "当前项目没有该 Agent 的写入权限。"
                        return@TextButton
                    }
                    if (oldName.isNotBlank() && oldName != name && !canWriteExpertDependents(oldName)) {
                        expertDialogError = "该 Agent 被其他只读群聊或工作流引用，不能在当前项目重命名。"
                        return@TextButton
                    }
                    val temperature = expertTemperatureDraft.trim().takeIf { it.isNotBlank() }?.toDoubleOrNull()
                    val maxTokens = expertMaxTokensDraft.trim().takeIf { it.isNotBlank() }?.toIntOrNull()
                    if ((expertTemperatureDraft.isNotBlank() && temperature == null) || (expertMaxTokensDraft.isNotBlank() && maxTokens == null)) {
                        expertDialogError = "模型参数格式无效，请检查 Temperature 和最大 Token。"
                        return@TextButton
                    }
                    var profile = ExpertProfile(
                        group = expertGroupDraft.trim(),
                        avatar = expertAvatarDraft.trim(),
                        mascot = expertMascotDraft.trim(),
                        enabled = expertEnabledDraft,
                        skillNames = expertSkillDraft.toList(),
                        temperature = temperature,
                        maxTokens = maxTokens,
                        description = expertDescriptionDraft.trim(),
                        version = expertProfiles[oldName]?.version ?: "1.0.0",
                        source = expertProfiles[oldName]?.source ?: "Nestro 本地 Agent",
                        // 第十轮第 3 项：模型/吉祥物大小/造型图在资料页里改，弹窗保存不许冲掉。
                        modelProfileId = expertProfiles[oldName]?.modelProfileId.orEmpty(),
                        mascotSize = expertProfiles[oldName]?.mascotSize.orEmpty(),
                        customMascotPath = expertProfiles[oldName]?.customMascotPath.orEmpty()
                    )
                    val profileError = ExpertProfileCodec.validate(profile, skills.keys)
                    if (profileError != null) {
                        expertDialogError = profileError
                        return@TextButton
                    }
                    if (oldName.isBlank() && !assignNewProjectResourceScope(ProjectResourceKind.EXPERT, name)) return@TextButton
                    val previousProfile = expertProfiles[oldName] ?: if (oldName in experts) ExpertProfile() else null
                    val previousPrompt = expertPrompts[oldName].orEmpty()
                    if (oldName.isNotBlank() && previousProfile != null && (previousPrompt != expertPromptDraft.trim() || previousProfile.copy(version = profile.version) != profile)) {
                        expertRevisions = expertRevisions + (oldName to (expertRevisions[oldName].orEmpty() + ExpertRevision(previousProfile.version, previousPrompt, previousProfile, System.currentTimeMillis())).takeLast(20))
                        profile = profile.copy(version = ExpertRevisionCodec.bumpVersion(previousProfile.version))
                    }
                    if (oldName.isNotBlank() && oldName != name) {
                        expertRevisions = (expertRevisions - oldName) + (name to expertRevisions[oldName].orEmpty())
                    }
                    experts = if (oldName.isBlank()) experts + name else experts.map { if (it == oldName) name else it }
                    expertPrompts = (expertPrompts - oldName) + (name to expertPromptDraft.trim())
                    expertProfiles = (expertProfiles - oldName) + (name to profile)
                    if (oldName.isNotBlank() && oldName != name) {
                        expertTeams = expertTeams.map { team -> team.copy(members = team.members.map { if (it == oldName) name else it }) }
                        workflows = ExpertCatalogRules.renameWorkflowReferences(workflows, oldName, name)
                    }
                    val renamedExpertScopes = if (oldName.isNotBlank() && oldName != name) {
                        ProjectResourceScopeStore.renameResourceScope(
                            projectResourceScopes, ProjectResourceKind.EXPERT, oldName, name
                        )
                    } else null
                    val expertEditor = prefs.edit().putString("experts", JSONArray(experts).toString())
                        .putString("expert_prompts", expertPromptsToJson(expertPrompts))
                        .putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles))
                        .putString("expert_versions_v1", ExpertRevisionCodec.encode(expertRevisions))
                        .putString("expert_teams_v1", expertTeamsToJson(expertTeams))
                        .putString("workflows_v1", WorkflowDefinitionCodec.encode(workflows))
                        .putString("selected_expert", selectedExpert)
                    if (renamedExpertScopes != null) {
                        expertEditor.putString("project_resource_scopes_v1", ProjectResourceScopeStore.encode(renamedExpertScopes))
                    }
                    check(expertEditor.commit()) { "Agent 及项目范围保存失败" }
                    if (renamedExpertScopes != null) projectResourceScopes = renamedExpertScopes
                    if (selectedExpert == oldName || selectedExpert == name) {
                        selectedExpert = if (profile.enabled) name else "通用助手"
                    }
                    prefs.edit().putString("selected_expert", selectedExpert).apply()
                    editingExpertName = ""
                    expertDraft = ""
                    expertPromptDraft = ""
                    showExpertDialog = false
                    // 第十轮第 3 项：新建 Agent 落到它自己的资料页补齐（与主助手同构）；
                    // 编辑已有 Agent 仍回 Agent 列表。
                    if (oldName.isBlank()) openProfile(name) else page = "experts"
                }) { Text("保存 Agent", color = Mint) }
            },
            dismissButton = { TextButton(onClick = { showExpertDialog = false; expertDialogError = "" }) { Text("取消") } }
        )
    }

    if (showExpertHistoryDialog) {
        val name = historyExpertName
        val revisions = expertRevisions[name].orEmpty()
        val compared = revisions.lastOrNull { it.version == historyCompareVersion }
        AlertDialog(
            onDismissRequest = { showExpertHistoryDialog = false; historyCompareVersion = "" },
            title = { Text("$name · 版本历史") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("当前版本 v${expertProfiles[name]?.version ?: "1.0.0"}", color = Mint)
                    if (revisions.isEmpty()) Text("暂无历史版本。修改并保存 Agent 后，会自动留下上一版。", color = Muted)
                    revisions.asReversed().forEach { revision ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("v${revision.version}", color = Ink)
                                Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(revision.savedAt)), color = Muted, style = NestroTypeScale.groupLabel)
                            }
                            TextButton(onClick = { historyCompareVersion = revision.version }) { Text("对比", color = Mint) }
                            TextButton(onClick = {
                                if (!canWriteProjectResource(ProjectResourceKind.EXPERT, name)) return@TextButton
                                val currentProfile = expertProfiles[name] ?: ExpertProfile()
                                expertRevisions = expertRevisions + (name to (expertRevisions[name].orEmpty() + ExpertRevision(currentProfile.version, expertPrompts[name].orEmpty(), currentProfile, System.currentTimeMillis())).takeLast(20))
                                expertPrompts = expertPrompts + (name to revision.prompt)
                                expertProfiles = expertProfiles + (name to revision.profile.copy(version = ExpertRevisionCodec.bumpVersion(currentProfile.version)))
                                prefs.edit().putString("expert_prompts", expertPromptsToJson(expertPrompts))
                                    .putString("expert_profiles_v1", ExpertProfileCodec.encode(expertProfiles))
                                    .putString("expert_versions_v1", ExpertRevisionCodec.encode(expertRevisions)).apply()
                                historyCompareVersion = ""
                                showExpertHistoryDialog = false
                            }) { Text("恢复", color = Mint) }
                        }
                    }
                    if (compared != null) {
                        Text("与当前版本的差异 · v${compared.version}", color = Mint, style = NestroTypeScale.rowTitle)
                        val currentProfile = expertProfiles[name] ?: ExpertProfile()
                        val metadataDiff = buildList {
                            if (compared.profile.group != currentProfile.group) add("分组：${compared.profile.group} → ${currentProfile.group}")
                            if (compared.profile.avatar != currentProfile.avatar) add("头像：${compared.profile.avatar} → ${currentProfile.avatar}")
                            if (compared.profile.skillNames != currentProfile.skillNames) add("挂载技能：${compared.profile.skillNames.joinToString()} → ${currentProfile.skillNames.joinToString()}")
                            if (compared.profile.temperature != currentProfile.temperature) add("Temperature：${compared.profile.temperature} → ${currentProfile.temperature}")
                            if (compared.profile.maxTokens != currentProfile.maxTokens) add("Max tokens：${compared.profile.maxTokens} → ${currentProfile.maxTokens}")
                            if (compared.profile.enabled != currentProfile.enabled) add("启用状态：${compared.profile.enabled} → ${currentProfile.enabled}")
                        }
                        Text((ExpertRevisionCodec.diff(compared.prompt, expertPrompts[name].orEmpty()) + metadataDiff).joinToString("\n").ifBlank { "内容没有变化" }.take(7000), color = Ink, style = NestroTypeScale.secondary)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExpertHistoryDialog = false; historyCompareVersion = "" }) { Text("关闭") } }
        )
    }

    if (showExpertTemplatesDialog) {
        val builtInTemplates = ExpertTemplateCatalog.builtIns()
        val allTemplates = builtInTemplates + expertTemplates
        val templateCategories = listOf("全部") + allTemplates.map { it.category }.distinct().sorted()
        val visibleTemplates = allTemplates.filter { template ->
            (templateCategoryFilter == "全部" || template.category == templateCategoryFilter) &&
                (templateSearchDraft.isBlank() || listOf(template.name, template.description, template.prompt, template.category)
                    .any { it.contains(templateSearchDraft, ignoreCase = true) })
        }
        AlertDialog(
            onDismissRequest = { showExpertTemplatesDialog = false },
            title = { Text("Agent 模板库") },
            text = {
                Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = templateNameDraft, onValueChange = { templateNameDraft = it.take(40) }, label = { Text("模板名称") }, singleLine = true)
                    Button(onClick = {
                        val name = templateNameDraft.trim()
                        val sourceName = selectedExpert
                        val prompt = expertPrompts[sourceName].orEmpty().ifBlank { ExpertTeamDefaults.rolePrompt(sourceName) }
                        val profile = expertProfiles[sourceName] ?: ExpertProfile()
                        val builtInName = builtInTemplates.any { it.name.equals(name, ignoreCase = true) }
                        val expertOwners = ProjectResourceScopeStore.ownerProjectIds(projectResourceScopes, ProjectResourceKind.EXPERT, sourceName)
                        val projectOnlyExpert = expertOwners != null && "*" !in expertOwners
                        val projectOnlySkills = profile.skillNames.filter { skill ->
                            val owners = ProjectResourceScopeStore.ownerProjectIds(projectResourceScopes, ProjectResourceKind.SKILL, skill)
                            owners != null && "*" !in owners
                        }
                        if (projectResourceScopesReadOnly) {
                            templateStatus = "项目资源范围数据校验失败，已锁定全局模板创建。"
                        } else if (projectOnlyExpert) {
                            templateStatus = "项目专属 Agent 不能直接保存为全局模板，请先将 Agent 设为全局共享。"
                        } else if (projectOnlySkills.isNotEmpty()) {
                            templateStatus = "全局 Agent 模板不能引用项目专属技能：" + projectOnlySkills.joinToString("、")
                        } else if (name.isBlank() || prompt.isBlank()) {
                            templateStatus = "模板名称或当前 Agent 指令为空，无法保存。"
                        } else if (builtInName) {
                            templateStatus = "该名称属于内置模板，请换一个名称保存自定义副本。"
                        } else if (ExpertProfileCodec.validate(profile, skills.keys) != null) {
                            templateStatus = "当前 Agent 配置无效：" + (ExpertProfileCodec.validate(profile, skills.keys) ?: "")
                        } else {
                            val existing = expertTemplates.firstOrNull { it.name.equals(name, ignoreCase = true) }
                            if (existing == null && expertTemplates.size >= 100) {
                                templateStatus = "自定义模板库已达到 100 个上限。"
                            } else {
                                val template = existing?.copy(
                                    name = name,
                                    description = profile.description,
                                    prompt = prompt,
                                    profile = profile,
                                    category = profile.group.ifBlank { "自定义" }
                                ) ?: ExpertTemplate(
                                    name = name,
                                    description = profile.description,
                                    prompt = prompt,
                                    profile = profile,
                                    category = profile.group.ifBlank { "自定义" }
                                )
                                val next = expertTemplates.filterNot { it.id == template.id } + template
                                if (runCatching {
                                    prefs.edit().putString("expert_templates_v1", ExpertTemplateCodec.encode(next)).commit()
                                }.getOrDefault(false)) {
                                    expertTemplates = next
                                    templateStatus = "模板「$name」已保存。"
                                } else {
                                    templateStatus = "模板保存失败：本机存储未确认写入。"
                                }
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) { Text("保存当前 Agent 为模板") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { importTemplateLauncher.launch(arrayOf("application/json", "text/plain")) }, modifier = Modifier.weight(1f)) { Text("导入模板") }
                        OutlinedButton(
                            enabled = expertTemplates.isNotEmpty(),
                            onClick = {
                                runCatching { ExpertTemplateBundleCodec.encode(expertTemplates) }
                                    .onSuccess { encoded ->
                                        templateExportJson = encoded
                                        exportTemplateLauncher.launch("nestro-expert-templates.json")
                                    }
                                    .onFailure { error ->
                                        templateStatus = "模板导出失败：" + (error.message ?: "模板数据无效")
                                    }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("导出自定义模板") }
                    }
                    OutlinedTextField(value = templateSearchDraft, onValueChange = { templateSearchDraft = it }, label = { Text("搜索模板名称、说明或指令") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        templateCategories.forEach { category ->
                            FilterChip(selected = templateCategoryFilter == category, onClick = { templateCategoryFilter = category }, label = { Text(category) })
                        }
                    }
                    Text("内置模板 ${builtInTemplates.size} 个 · 自定义模板 ${expertTemplates.size} 个", color = Muted, style = NestroTypeScale.groupLabel)
                    if (visibleTemplates.isEmpty()) Text("没有匹配的模板。", color = Muted)
                    visibleTemplates.forEach { template ->
                        Surface(color = Card, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${template.profile.avatar}  ${template.name}", color = Ink, style = NestroTypeScale.rowTitle, modifier = Modifier.weight(1f))
                                    Text(if (template.builtIn) "内置" else "自定义", color = Mint, style = NestroTypeScale.groupLabel)
                                }
                                Text("${template.category} · ${template.description.ifBlank { "无描述" }}", color = Muted, style = NestroTypeScale.secondary)
                                Text(template.prompt.take(180), color = Muted, style = NestroTypeScale.secondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = {
                                        editingExpertName = template.name.takeIf { it in experts }.orEmpty()
                                        expertDraft = template.name
                                        expertPromptDraft = template.prompt
                                        expertGroupDraft = template.profile.group
                                        expertAvatarDraft = template.profile.avatar
                                        expertMascotDraft = template.profile.mascot
                                        expertEnabledDraft = template.profile.enabled
                                        expertSkillDraft = template.profile.skillNames.filter { it in skills && it !in disabledSkills }.toSet()
                                        expertTemperatureDraft = template.profile.temperature?.toString().orEmpty()
                                        expertMaxTokensDraft = template.profile.maxTokens?.toString().orEmpty()
                                        expertDescriptionDraft = template.profile.description
                                        expertDialogError = ""
                                        showExpertTemplatesDialog = false
                                        showExpertDialog = true
                                    }) { Text("使用模板", color = Mint) }
                                    TextButton(onClick = {
                                        editingTemplate = template
                                        templateEditName = if (template.builtIn) template.name.take(35) + "副本" else template.name
                                        templateEditDescription = template.description
                                        templateEditCategory = template.category
                                        templateEditPrompt = template.prompt
                                        templateEditorStatus = ""
                                        showExpertTemplatesDialog = false
                                    }) { Text(if (template.builtIn) "复制为自定义" else "编辑", color = Mint) }
                                    if (!template.builtIn) TextButton(onClick = {
                                        templateToDelete = template
                                    }) { Text("删除", color = ColorStop) }
                                }
                            }
                        }
                    }
                    if (templateStatus.isNotBlank()) Text(templateStatus, color = Muted, style = NestroTypeScale.secondary)
                }
            },
            confirmButton = { TextButton(onClick = { showExpertTemplatesDialog = false }) { Text("关闭") } }
        )
    }

    templateToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { templateToDelete = null },
            title = { Text("删除自定义模板？") },
            text = { Text("将删除模板「${target.name}」。已创建的 Agent 不会受到影响，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    val next = expertTemplates.filterNot { it.id == target.id }
                    val persisted = runCatching {
                        prefs.edit().putString("expert_templates_v1", ExpertTemplateCodec.encode(next)).commit()
                    }.getOrDefault(false)
                    if (persisted) {
                        expertTemplates = next
                        templateStatus = "已删除模板「${target.name}」。"
                    } else {
                        templateStatus = "删除失败：本机存储未确认写入。"
                    }
                    templateToDelete = null
                }) { Text("确认删除", color = ColorStop) }
            },
            dismissButton = { TextButton(onClick = { templateToDelete = null }) { Text("取消") } }
        )
    }
    editingTemplate?.let { source ->
        AlertDialog(
            onDismissRequest = {
                editingTemplate = null
                templateEditorStatus = ""
                showExpertTemplatesDialog = true
            },
            title = { Text(if (source.builtIn) "复制内置模板" else "编辑 Agent 模板") },
            text = {
                Column(
                    Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = templateEditName, onValueChange = { templateEditName = it.take(40) }, label = { Text("模板名称") }, singleLine = true)
                    OutlinedTextField(value = templateEditCategory, onValueChange = { templateEditCategory = it.take(30) }, label = { Text("分类") }, singleLine = true)
                    OutlinedTextField(value = templateEditDescription, onValueChange = { templateEditDescription = it.take(300) }, label = { Text("模板说明") }, minLines = 2)
                    OutlinedTextField(value = templateEditPrompt, onValueChange = { templateEditPrompt = it.take(8000) }, label = { Text("角色指令") }, minLines = 6)
                    if (templateEditorStatus.isNotBlank()) Text(templateEditorStatus, color = ColorStop, style = NestroTypeScale.secondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = templateEditName.trim()
                    val category = templateEditCategory.trim()
                    val description = templateEditDescription.trim()
                    val prompt = templateEditPrompt.trim()
                    val builtInConflict = ExpertTemplateCatalog.builtIns().any { it.name.equals(name, ignoreCase = true) }
                    val existingConflict = expertTemplates.firstOrNull {
                        it.name.equals(name, ignoreCase = true) && it.id != source.id
                    }
                    val invalidSkills = source.profile.skillNames.filter { skill ->
                        val owners = ProjectResourceScopeStore.ownerProjectIds(projectResourceScopes, ProjectResourceKind.SKILL, skill)
                        skill !in skills || (owners != null && "*" !in owners)
                    }
                    val profileError = ExpertProfileCodec.validate(source.profile, skills.keys)
                    when {
                        projectResourceScopesReadOnly -> templateEditorStatus = "项目资源范围数据校验失败，已锁定模板修改。"
                        name.isBlank() || name.length > 40 -> templateEditorStatus = "模板名称必须为 1 到 40 个字符。"
                        category.isBlank() || category.length > 30 -> templateEditorStatus = "模板分类必须为 1 到 30 个字符。"
                        description.length > 300 -> templateEditorStatus = "模板说明不能超过 300 个字符。"
                        prompt.isBlank() || prompt.length > 8000 -> templateEditorStatus = "角色指令必须为 1 到 8000 个字符。"
                        builtInConflict -> templateEditorStatus = "该名称属于内置模板，请更换名称。"
                        existingConflict != null -> templateEditorStatus = "已存在同名自定义模板，请更换名称。"
                        invalidSkills.isNotEmpty() -> templateEditorStatus = "模板引用了不存在或项目专属技能：" + invalidSkills.joinToString("、")
                        profileError != null -> templateEditorStatus = "模板 Agent 配置无效：" + profileError
                        source.builtIn && expertTemplates.size >= 100 -> templateEditorStatus = "自定义模板库已达到 100 个上限。"
                        else -> {
                            val updated = if (source.builtIn) {
                                ExpertTemplate(
                                    name = name, description = description, prompt = prompt,
                                    profile = source.profile, category = category
                                )
                            } else {
                                source.copy(name = name, description = description, prompt = prompt, category = category, builtIn = false)
                            }
                            val next = if (source.builtIn) expertTemplates + updated
                                else expertTemplates.filterNot { it.id == source.id } + updated
                            val persisted = runCatching {
                                prefs.edit().putString("expert_templates_v1", ExpertTemplateCodec.encode(next)).commit()
                            }.getOrDefault(false)
                            if (persisted) {
                                expertTemplates = next
                                templateStatus = if (source.builtIn) "已复制为自定义模板：$name" else "模板已更新：$name"
                                editingTemplate = null
                                templateEditorStatus = ""
                                showExpertTemplatesDialog = true
                            } else {
                                templateEditorStatus = "保存失败：本机存储未确认写入。"
                            }
                        }
                    }
                }) { Text("保存模板") }
            },
            dismissButton = {
                TextButton(onClick = {
                    editingTemplate = null
                    templateEditorStatus = ""
                    showExpertTemplatesDialog = true
                }) { Text("取消") }
            }
        )
    }
    pendingTemplateBundle?.let { importedTemplates ->
        AlertDialog(
            onDismissRequest = { pendingTemplateBundle = null },
            title = { Text("导入 Agent 模板") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("共 ${importedTemplates.size} 个模板")
                    importedTemplates.take(8).forEach { Text("• ${it.name} · ${it.category}") }
                    if (importedTemplates.size > 8) Text("另有 ${importedTemplates.size - 8} 个模板")
                    Text("同名自定义模板将被更新；内置模板不会被覆盖。", color = Muted)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (projectResourceScopesReadOnly) {
                        templateStatus = "项目资源范围数据校验失败，已锁定模板导入。"
                        pendingTemplateBundle = null
                        return@TextButton
                    }
                    val builtInNames = ExpertTemplateCatalog.builtIns().map { it.name.lowercase() }.toSet()
                    val conflicts = importedTemplates.filter { it.name.lowercase() in builtInNames }
                    val unavailableSkills = importedTemplates.flatMap { it.profile.skillNames }.distinct().filter { skill ->
                        val owners = ProjectResourceScopeStore.ownerProjectIds(projectResourceScopes, ProjectResourceKind.SKILL, skill)
                        skill !in skills || (owners != null && "*" !in owners)
                    }
                    val mergedCount = expertTemplates.count { existing ->
                        importedTemplates.none { it.name.equals(existing.name, ignoreCase = true) }
                    } + importedTemplates.size
                    if (unavailableSkills.isNotEmpty()) {
                        templateStatus = "导入失败：模板引用了不存在或项目专属技能：" + unavailableSkills.joinToString("、")
                    } else if (conflicts.isNotEmpty()) {
                        templateStatus = "导入失败：模板名称与内置模板冲突，请先修改文件名称。"
                    } else if (mergedCount > 100) {
                        templateStatus = "导入失败：自定义模板总数不能超过 100 个。"
                    } else {
                        val next = expertTemplates.filterNot { old ->
                            importedTemplates.any { it.name.equals(old.name, ignoreCase = true) }
                        } + importedTemplates.map { incoming ->
                            val existing = expertTemplates.firstOrNull { it.name.equals(incoming.name, ignoreCase = true) }
                            incoming.copy(
                                id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                                builtIn = false
                            )
                        }
                        val persisted = runCatching {
                            prefs.edit().putString("expert_templates_v1", ExpertTemplateCodec.encode(next)).commit()
                        }.getOrDefault(false)
                        if (persisted) {
                            expertTemplates = next
                            templateStatus = "已导入 ${importedTemplates.size} 个 Agent 模板。"
                        } else {
                            templateStatus = "导入失败：本机存储未确认写入。"
                        }
                    }
                    pendingTemplateBundle = null
                }) { Text("确认导入") }
            },
            dismissButton = { TextButton(onClick = { pendingTemplateBundle = null }) { Text("取消") } }
        )
    }
        }
}
}

/** P0 #3：聊天一句话自创技能安装并启用后，在对话里确认它已是可调用的工具。 */
internal fun chatPluginInstalledMessage(plugin: GeneratedPluginPackage): String =
    "已安装并启用「${plugin.name}」，下次派活可以直接调用它（工具 plugin.${plugin.id}，插件中心可停用或卸载）。"

/** P0 #4：单 Agent 是否应走一次独立模型调用，而非只在主对话里做角色提示词注入。 */
internal fun shouldRunSingleExpertIndependently(
    expertName: String,
    taskModeEnabled: Boolean,
    selectedTeamId: String,
    expertEnabled: Boolean
): Boolean = expertName != "通用助手" && taskModeEnabled && selectedTeamId.isBlank() && expertEnabled

/** P0 #4：单 Agent 独立调用用的系统上下文——出厂常驻核＋角色提示词＋专属技能＋项目指令。 */
/** 第五轮：Agent 与主助手共用同一副骨架，人格由角色提示词（创建时那一句话）定，骨架与人格分开；名字为空时不前置骨架，不错认身份。 */
internal fun singleExpertSystemContext(assistantName: String, rolePrompt: String, skillContext: String, projectInstructions: String): String {
    val residentCore = if (assistantName.isBlank()) "" else ResidentAssistantCore.build(assistantName)
    return listOf(residentCore, rolePrompt, skillContext, projectInstructions).filter { it.isNotBlank() }.joinToString("\n\n")
}

/** P0 #4：主模型收到的 Agent 独立成果段——供整合、核验并交付，不是角色扮演台词。 */
internal fun singleExpertResultSection(expertName: String, output: String): String =
    "Agent「$expertName」已针对本次任务独立完成初步工作（独立模型调用，非角色扮演），成果如下，请在最终回复中整合、核验并交付，不要只复述角色设定：\n$output"

