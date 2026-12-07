package app.nestro.ui

import app.nestro.ui.theme.NestroTypeScale

import app.nestro.BuildConfig
import app.nestro.data.ModelConfig
import app.nestro.data.ModelProfileMetadata
import app.nestro.data.ModelProfileCatalogCodec
import app.nestro.data.ModelUsageStats
import app.nestro.model.ModelRegistry
import app.nestro.model.ModelRegistryCodec
import app.nestro.model.ModelProvider
import app.nestro.model.ModelApiKey
import app.nestro.model.ModelDefinition
import app.nestro.model.ModelModality
import app.nestro.model.ModelProviderPresetCatalog
import app.nestro.model.ModelConnectionService
import app.nestro.media.MediaProviderConfig
import app.nestro.media.MediaProviderConfigStore
import app.nestro.media.MediaIntelligenceRegistry
import app.nestro.media.OpenAiCompatibleMediaIntelligenceProvider
import app.nestro.media.VideoProviderAdapter
import app.nestro.media.VideoProviderPresetCatalog
import app.nestro.media.ImageGenerationAdapterFactory
import app.nestro.media.ImageProviderConfig
import app.nestro.media.ImageProviderConfigStore
import app.nestro.media.ImageProviderPresetCatalog
import app.nestro.speech.SpeechPresetAdapter
import app.nestro.speech.SpeechPresetKind
import app.nestro.speech.SpeechProviderConfig
import app.nestro.speech.SpeechProviderConfigStore
import app.nestro.speech.SpeechProviderPresetCatalog
import app.nestro.speech.SpeechProviderFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
internal fun ModelManager(
    profiles: List<ModelProfileMetadata>,
    activeProfileId: String,
    selectableProfileIds: Set<String>,
    activeConfig: ModelConfig,
    usage: Map<String, ModelUsageStats>,
    failoverEnabled: Boolean,
    onFailoverChange: (Boolean) -> Unit,
    loadKey: (String) -> String,
    onActivate: (String) -> Unit,
    onSave: (ModelProfileMetadata, String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onDeleteKey: (String) -> Unit,
    registry: ModelRegistry,
    activeRegistryModelId: String,
    loadApiKey: (String) -> String,
    onSaveProvider: (ModelProvider) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onSaveApiKey: (ModelApiKey, String) -> Unit,
    onSaveRegistryModel: (ModelDefinition) -> Unit,
    onDeleteRegistryApiKey: (String) -> Unit,
    onDeleteRegistryModel: (String) -> Unit,
    onActivateRegistryModel: (String) -> Unit,
    onTestConnection: suspend (ModelConfig) -> String,
    onTestEndpoint: suspend (baseUrl: String, apiKey: String, path: String, headers: Map<String, String>) -> String =
        { baseUrl, apiKey, path, headers -> ModelConnectionService().testEndpoint(baseUrl, apiKey, path, headers) },
    onDiscoverModels: suspend (ModelProvider, String) -> List<String>,
    onBack: () -> Unit = {},
    initialKeyPage: String? = null,
    reasoningEffort: String = "low",
    onReasoningEffortChange: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var editingId by remember { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var revealKey by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var activateAfterSave by remember { mutableStateOf(true) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf("") }
    var providerNameDraft by remember { mutableStateOf("") }
    var providerUrlDraft by remember { mutableStateOf("https://") }
    var editingProviderId by remember { mutableStateOf("") }
    var confirmDeleteProvider by remember { mutableStateOf(false) }
    var providerToDeleteId by remember { mutableStateOf("") }
    var selectedProviderId by remember {
        mutableStateOf(registry.providers.firstOrNull()?.id.orEmpty())
    }
    var apiKeyLabelDraft by remember { mutableStateOf("") }
    var apiKeyDraft by remember { mutableStateOf("") }
    var modelNameDraft by remember { mutableStateOf("") }
    var modelCodeDraft by remember { mutableStateOf("") }
    var modelContextWindowDraft by remember { mutableStateOf("") }
    var editingRegistryModelId by remember { mutableStateOf("") }
    var modelInputPriceDraft by remember { mutableStateOf("") }
    var modelOutputPriceDraft by remember { mutableStateOf("") }
    var modelCurrencyDraft by remember { mutableStateOf("USD") }
    var supportsReasoningEffortDraft by remember { mutableStateOf(false) }
    var modelInputModalitiesDraft by remember { mutableStateOf(setOf(ModelModality.TEXT)) }
    var supportsNativeToolCallingDraft by remember { mutableStateOf(true) }
    var selectedModelKeyIds by remember { mutableStateOf(emptySet<String>()) }
    var replacingApiKeyId by remember { mutableStateOf("") }
    var registryMessage by remember { mutableStateOf("") }
    var discoveringModels by remember { mutableStateOf(false) }
    var discoveredModelCodes by remember { mutableStateOf(emptyList<String>()) }
    var discoveryStatus by remember { mutableStateOf("") }
    // 改版第 c 步续（设计图 04）：第一层只问服务商＋Key＋用量，工程参数沉「高级设置」。
    var showAdvanced by remember { mutableStateOf(false) }
    // 第三轮第 5 项（效果图 15/16）＋第八轮第 2 项（三层结构）：
    // keyPage：null = 第一层分类列表；"category:<language|voice|video|image>" = 第二层某一类；
    // "provider:<id>" = 语言服务商 Key 页；"voice-preset:<id>" / "video-preset:<id>" / "image-preset:<id>" = 预置 Key 页；
    // "voice" / "video" = 语音/视频手动配置页（高级入口，不占主路径）。
    var keyPage by remember(initialKeyPage) { mutableStateOf(initialKeyPage) }
    val scrollRegistry = LocalPageScrollPositionRegistry.current
    var lastKeyPage by remember(initialKeyPage) { mutableStateOf(initialKeyPage) }
    var lastShowAdvanced by remember { mutableStateOf(false) }
    if (showAdvanced && !lastShowAdvanced) {
        scrollRegistry?.clear("models:advanced")
    } else if (!showAdvanced && keyPage != lastKeyPage && keyPage != null && keyPage != modelKeyPageParent(lastKeyPage)) {
        scrollRegistry?.clear("models:$keyPage")
    }
    LaunchedEffect(keyPage, showAdvanced) {
        lastKeyPage = keyPage
        lastShowAdvanced = showAdvanced
    }
    // 第十一轮第 4 项：模型配置三层逐层退（预置/Key 页→分类页→第一层），不跳层。
    BackHandler(enabled = showAdvanced || keyPage != null) {
        if (showAdvanced) showAdvanced = false else keyPage = modelKeyPageParent(keyPage)
    }

    if (!showAdvanced) {
        when {
            keyPage == null -> ModelManagerFirstLayer(
                registry = registry,
                loadApiKey = loadApiKey,
                onOpenCategory = { category -> keyPage = "category:$category" },
                onOpenAdvanced = { showAdvanced = true },
                onBack = onBack
            )
            keyPage == "category:language" -> LanguageCategoryPage(
                registry = registry,
                loadApiKey = loadApiKey,
                onSaveProvider = onSaveProvider,
                onOpenProviderKey = { providerId -> keyPage = "provider:$providerId" },
                onBack = { keyPage = null }
            )
            keyPage == "category:voice" -> VoiceCategoryPage(
                onOpenVoicePreset = { presetId -> keyPage = "voice-preset:$presetId" },
                onOpenVoiceManual = { keyPage = "voice" },
                onBack = { keyPage = null }
            )
            keyPage == "category:video" -> VideoCategoryPage(
                onOpenVideoPreset = { presetId -> keyPage = "video-preset:$presetId" },
                onOpenVideoManual = { keyPage = "video" },
                onBack = { keyPage = null }
            )
            keyPage == "category:image" -> ImageCategoryPage(
                onOpenImagePreset = { presetId -> keyPage = "image-preset:$presetId" },
                onBack = { keyPage = null }
            )
            keyPage == "voice" -> VoiceProviderKeyPage(onBack = { keyPage = "category:voice" })
            keyPage == "video" -> VideoProviderKeyPage(onBack = { keyPage = "category:video" })
            keyPage!!.startsWith("voice-preset:") -> VoicePresetKeyPage(
                presetId = keyPage!!.removePrefix("voice-preset:"),
                onTestEndpoint = onTestEndpoint,
                // 第十轮第 2 项：DeepSeek 一个 Key 串起语言+语音——语言类已存的 Key 直接带过来。
                languageDeepSeekKey = registry.providers.firstOrNull { it.presetId == "deepseek" }
                    ?.let { provider -> registry.apiKeys.firstOrNull { it.providerId == provider.id && it.enabled } }
                    ?.let { loadApiKey(it.id) }.orEmpty(),
                onBack = { keyPage = "category:voice" }
            )
            keyPage!!.startsWith("video-preset:") -> VideoPresetKeyPage(
                presetId = keyPage!!.removePrefix("video-preset:"),
                onTestEndpoint = onTestEndpoint,
                onBack = { keyPage = "category:video" }
            )
            keyPage!!.startsWith("image-preset:") -> ImagePresetKeyPage(
                presetId = keyPage!!.removePrefix("image-preset:"),
                onBack = { keyPage = "category:image" }
            )
            keyPage!!.startsWith("provider:") -> ProviderKeyPage(
                providerId = keyPage!!.removePrefix("provider:"),
                profiles = profiles,
                usage = usage,
                registry = registry,
                activeRegistryModelId = activeRegistryModelId,
                loadApiKey = loadApiKey,
                onSaveApiKey = onSaveApiKey,
                onDeleteProvider = onDeleteProvider,
                onSaveRegistryModel = onSaveRegistryModel,
                onActivateRegistryModel = onActivateRegistryModel,
                onTestConnection = onTestConnection,
                onOpenAdvanced = { showAdvanced = true },
                onBack = { keyPage = "category:language" }
            )
            else -> keyPage = null
        }
        return
    }

    fun beginNew() {
        editingId = java.util.UUID.randomUUID().toString()
        name = ""
        endpoint = "https://"
        model = ""
        key = ""
        revealKey = false
        activateAfterSave = true
        testStatus = ""
        formError = ""
    }
    fun edit(profile: ModelProfileMetadata) {
        editingId = profile.id
        name = profile.name
        endpoint = profile.baseUrl
        model = profile.model
        key = loadKey(profile.id)
        revealKey = false
        activateAfterSave = profile.id == activeProfileId
        testStatus = ""
        formError = ""
    }
    val advancedScrollState = rememberPreservedScrollState("models:advanced")
    Column(Modifier.fillMaxSize().background(Card2).verticalScroll(advancedScrollState).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = { showAdvanced = false }) { Text("‹ 返回", color = Mint) }
        Text("高级设置", color = Ink, style = NestroTypeScale.pageTitle)
        Text("推理强度、上下文、备用模型、自定义服务商与模型目录都在这里；日常只用第一层就够了。", color = Muted)
        Text("支持官方服务商预置、自定义服务商、多 Key、多模型，以及 OpenAI 兼容、Claude 原生和 Gemini 原生模型目录发现与请求。", color = Muted)
        ModelGroupCard {
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("推理强度", color = Ink, style = NestroTypeScale.rowTitle)
                Text("只对支持 reasoning_effort 的模型生效；改完立即保存。", color = Muted, style = NestroTypeScale.secondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("none" to "关闭", "low" to "低", "medium" to "中", "high" to "高").forEach { (value, label) ->
                        androidx.compose.material3.FilterChip(
                            selected = reasoningEffort == value,
                            onClick = { onReasoningEffortChange(value) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
        Text("新版模型目录 · 服务商 / API Key / 模型独立管理", color = Ink, style = NestroTypeScale.rowTitle)
        Text("新版目录与旧版配置并存兼容。密钥只进入加密存储，目录中仅保存 Key 标识。", color = Muted, style = NestroTypeScale.secondary)
        if (registryMessage.isNotBlank()) Text(registryMessage, color = Mint, style = NestroTypeScale.secondary)

        Text("官方服务商快捷预置", color = Ink, style = NestroTypeScale.rowTitle)
        Text("选择后自动填入官方 API 地址和协议类型；你只需添加自己的 API Key。模型目录仍以服务商实际返回为准。", color = Muted, style = NestroTypeScale.secondary)
        ModelProviderPresetCatalog.all.forEach { preset ->
            val existingPreset = registry.providers.firstOrNull { it.presetId == preset.id }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(preset.displayName, color = Ink)
                    Text(preset.description, color = Muted, style = NestroTypeScale.secondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        val provider = existingPreset ?: ModelProvider(
                            id = "preset-provider-${preset.id}",
                            name = preset.displayName,
                            baseUrl = preset.baseUrl,
                            presetId = preset.id,
                            protocol = preset.protocol
                        )
                        if (existingPreset == null) onSaveProvider(provider)
                        selectedProviderId = provider.id
                        replacingApiKeyId = ""
                        apiKeyLabelDraft = ""
                        apiKeyDraft = ""
                        registryMessage = if (existingPreset == null) {
                            "${preset.displayName} 已添加预置；在下方粘贴 API Key 后即可获取模型列表。"
                        } else {
                            "已选中 ${preset.displayName}；在下方管理密钥和模型。"
                        }
                    }) { Text(if (existingPreset == null) "添加" else "选择") }
                    if (preset.accountUrl != null) {
                        TextButton(onClick = { uriHandler.openUri(preset.accountUrl) }) {
                            Text(if (preset.id == "modelscope") "获取令牌" else "获取 API Key", color = Mint)
                        }
                    }
                }
            }
        }

        ModelProviderPresetCatalog.byId("modelscope")?.let {
            OutlinedButton(
                onClick = { uriHandler.openUri("https://modelscope.cn/magicube/usage") },
                modifier = Modifier.fillMaxWidth()
            ) { Text("查看魔搭当前免费额度与魔粒") }
            Text("魔搭免费额度、可用模型和并发限制由账户实时决定；部分 API-Inference 服务可能要求绑定阿里云账号并完成实名认证。Nestro 不承诺永久免费或固定调用次数。", color = Muted, style = NestroTypeScale.secondary)
            if (BuildConfig.MODELSCOPE_OAUTH_BACKEND_URL.startsWith("https://")) {
            OutlinedButton(
                onClick = {
                    val backend = BuildConfig.MODELSCOPE_OAUTH_BACKEND_URL.trim().trimEnd('/')
                    if (!backend.startsWith("https://")) {
                        registryMessage = "魔搭一键授权服务尚未配置；部署 OAuth 服务后重新构建即可启用。"
                    } else {
                        val appState = UUID.randomUUID().toString().replace("-", "")
                        context.getSharedPreferences("nestro_local", android.content.Context.MODE_PRIVATE)
                            .edit().putString("modelscope_oauth_app_state", appState).apply()
                        uriHandler.openUri("$backend/oauth/modelscope/start?app_state=$appState")
                    }
                },
                enabled = BuildConfig.MODELSCOPE_OAUTH_BACKEND_URL.startsWith("https://"),
                modifier = Modifier.fillMaxWidth()
            ) { Text("连接魔搭账号（OAuth）") }
            Text(
                "登录并授权后自动返回 Nestro，完成账号绑定和密钥保存。",
                color = Muted, style = NestroTypeScale.secondary
            )
            }
        }
        ModelProviderPresetCatalog.byId("siliconflow")?.let {
            Text("硅基流动使用 OpenAI 兼容协议；添加 API Key 后可直接刷新实时模型目录。模型价格、可用状态与速率限制以硅基流动平台为准。", color = Muted, style = NestroTypeScale.secondary)
        }

        Text("服务商", color = Ink, style = NestroTypeScale.rowTitle)
        registry.providers.forEach { provider ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selectedProviderId == provider.id, onClick = {
                    selectedProviderId = provider.id
                    replacingApiKeyId = ""
                    apiKeyLabelDraft = ""
                    apiKeyDraft = ""
                    selectedModelKeyIds = emptySet()
                    editingRegistryModelId = ""
                    modelNameDraft = ""
                    modelCodeDraft = ""
                    modelContextWindowDraft = ""
                    modelInputPriceDraft = ""
                    modelOutputPriceDraft = ""
                    modelCurrencyDraft = "USD"
                    supportsReasoningEffortDraft = false
                    modelInputModalitiesDraft = setOf(ModelModality.TEXT)
                    supportsNativeToolCallingDraft = true
                })
                Column(Modifier.weight(1f)) {
                    Text(provider.name, color = Ink)
                    Text(
                        provider.baseUrl + " · " + when (provider.protocol) {
                            app.nestro.model.ModelApiProtocol.OPENAI_CHAT_COMPLETIONS -> "OpenAI 兼容"
                            app.nestro.model.ModelApiProtocol.ANTHROPIC_MESSAGES -> "Anthropic Messages"
                            app.nestro.model.ModelApiProtocol.GEMINI_GENERATE_CONTENT -> "Gemini 原生"
                            app.nestro.model.ModelApiProtocol.CUSTOM -> "自定义协议"
                        },
                        color = Muted, style = NestroTypeScale.secondary
                    )
                }
                if (!provider.id.startsWith("legacy-provider-")) {
                    TextButton(onClick = {
                        selectedProviderId = provider.id
                        editingProviderId = provider.id
                        providerNameDraft = provider.name
                        providerUrlDraft = provider.baseUrl
                    }) { Text("编辑", color = Mint) }
                }
                TextButton(onClick = { onSaveProvider(provider.copy(enabled = !provider.enabled)) }) {
                    Text(if (provider.enabled) "停用" else "启用", color = if (provider.enabled) Mint else ColorStop)
                }
                TextButton(onClick = {
                    providerToDeleteId = provider.id
                    confirmDeleteProvider = true
                }) { Text("删除", color = ColorStop) }
            }
        }
        OutlinedTextField(providerNameDraft, { providerNameDraft = it.take(60) }, modifier = Modifier.fillMaxWidth(), label = { Text("新增服务商名称") }, singleLine = true)
        OutlinedTextField(
            providerUrlDraft,
            { providerUrlDraft = it.take(2048) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (editingProviderId.startsWith("legacy-provider-")) "旧配置服务商地址请在下方旧模型配置中修改" else "服务商 API 根地址") },
            enabled = !editingProviderId.startsWith("legacy-provider-"),
            singleLine = true
        )
        OutlinedButton(
            onClick = {
                val url = providerUrlDraft.trim().trimEnd('/')
                if (providerNameDraft.isBlank() || !url.startsWith("https://", true)) {
                    registryMessage = "请填写服务商名称和 HTTPS 地址"
                } else {
                    val provider = ModelProvider(
                        editingProviderId.ifBlank { UUID.randomUUID().toString() },
                        providerNameDraft.trim(),
                        url
                    )
                    onSaveProvider(provider)
                    selectedProviderId = provider.id
                    editingProviderId = ""
                    providerNameDraft = ""
                    providerUrlDraft = "https://"
                }
            },
            enabled = providerNameDraft.isNotBlank() && providerUrlDraft.startsWith("https://"),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (editingProviderId.isBlank()) "添加服务商" else "保存服务商修改") }
        if (editingProviderId.isNotBlank()) {
            TextButton(onClick = {
                editingProviderId = ""
                providerNameDraft = ""
                providerUrlDraft = "https://"
            }) { Text("取消编辑服务商") }
        }
        if (confirmDeleteProvider) {
            AlertDialog(
                onDismissRequest = { confirmDeleteProvider = false },
                title = { Text("删除服务商？") },
                text = { Text("将同时删除该服务商下的模型和 API Key。此操作不可撤销。") },
                confirmButton = {
                    TextButton(onClick = {
                        val deletingId = providerToDeleteId
                        if (deletingId.isNotBlank()) onDeleteProvider(deletingId)
                        confirmDeleteProvider = false
                        providerToDeleteId = ""
                        if (selectedProviderId == deletingId) {
                            selectedProviderId = registry.providers.firstOrNull { it.id != deletingId }?.id.orEmpty()
                            editingRegistryModelId = ""
                            modelNameDraft = ""
                            modelCodeDraft = ""
                            selectedModelKeyIds = emptySet()
                            modelInputPriceDraft = ""
                            modelOutputPriceDraft = ""
                            modelCurrencyDraft = "USD"
                        }
                        if (editingProviderId == deletingId) {
                            editingProviderId = ""
                            providerNameDraft = ""
                            providerUrlDraft = "https://"
                        }
                    }) { Text("确认删除") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteProvider = false }) { Text("取消") }
                }
            )
        }

        if (selectedProviderId.isNotBlank()) {
            Text("API Key", color = Ink, style = NestroTypeScale.rowTitle)
            registry.apiKeys.filter { it.providerId == selectedProviderId }.forEach { item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.label, color = Ink)
                        Text(if (loadApiKey(item.id).isNotBlank()) "已加密保存 · 可用" else "密钥缺失", color = if (loadApiKey(item.id).isNotBlank()) Mint else ColorStop, style = NestroTypeScale.groupLabel)
                    }
                    TextButton(
                        onClick = { onSaveApiKey(item.copy(enabled = !item.enabled), loadApiKey(item.id)) },
                        enabled = loadApiKey(item.id).isNotBlank()
                    ) { Text(if (item.enabled) "停用" else "启用", color = if (item.enabled) Mint else ColorStop) }
                    TextButton(onClick = {
                        replacingApiKeyId = item.id
                        apiKeyLabelDraft = item.label
                        apiKeyDraft = ""
                    }) { Text("替换密钥", color = Mint) }
                    TextButton(onClick = {
                        onDeleteRegistryApiKey(item.id)
                        selectedModelKeyIds = selectedModelKeyIds - item.id
                        if (replacingApiKeyId == item.id) replacingApiKeyId = ""
                    }) { Text("删除", color = ColorStop) }
                }
            }
            OutlinedTextField(apiKeyLabelDraft, { apiKeyLabelDraft = it.take(60) }, modifier = Modifier.fillMaxWidth(), label = { Text("Key 名称") }, singleLine = true)
            OutlinedTextField(apiKeyDraft, { apiKeyDraft = it.take(4096) }, modifier = Modifier.fillMaxWidth(), label = { Text("API Key 密钥") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true)
            OutlinedButton(
                onClick = {
                    val item = ModelApiKey(
                        replacingApiKeyId.ifBlank { UUID.randomUUID().toString() },
                        selectedProviderId,
                        apiKeyLabelDraft.trim()
                    )
                    onSaveApiKey(item, apiKeyDraft.trim())
                    replacingApiKeyId = ""
                    apiKeyLabelDraft = ""
                    apiKeyDraft = ""
                },
                enabled = apiKeyLabelDraft.isNotBlank() && apiKeyDraft.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (replacingApiKeyId.isBlank()) "添加 API Key" else "保存替换后的 API Key") }

            val selectedProvider = registry.providers.firstOrNull { it.id == selectedProviderId }
            OutlinedButton(
                onClick = {
                    val provider = selectedProvider
                    val apiKey = registry.apiKeys.firstOrNull { it.providerId == selectedProviderId && it.enabled }
                        ?.let { loadApiKey(it.id) }.orEmpty()
                    if (provider == null || apiKey.isBlank()) {
                        discoveryStatus = "请先为该服务商添加并启用 API Key。"
                    } else {
                        discoveringModels = true
                        discoveryStatus = "正在从服务商获取模型目录…"
                        scope.launch {
                            runCatching { onDiscoverModels(provider, apiKey) }
                                .onSuccess { models ->
                                    discoveredModelCodes = models
                                    discoveryStatus = if (models.isEmpty()) "服务商没有返回可用模型。" else "已获取 ${models.size} 个模型，选择后可填入模型 ID。"
                                }
                                .onFailure { discoveryStatus = "获取失败：" + (it.message ?: "未知错误") }
                            discoveringModels = false
                        }
                    }
                },
                enabled = !discoveringModels && selectedProvider != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (discoveringModels) "正在获取模型…" else "自动获取模型列表") }
            if (discoveryStatus.isNotBlank()) Text(discoveryStatus, color = Muted, style = NestroTypeScale.secondary)
            discoveredModelCodes.forEach { discovered ->
                TextButton(onClick = {
                    modelCodeDraft = discovered
                    if (modelNameDraft.isBlank()) modelNameDraft = discovered
                }) { Text("使用模型：$discovered", color = Mint) }
            }

            Text("模型", color = Ink, style = NestroTypeScale.rowTitle)
            registry.models.filter { it.providerId == selectedProviderId }.forEach { item ->
                val providerProtocol = registry.providers.firstOrNull { it.id == item.providerId }?.protocol
                val protocolReady = providerProtocol == app.nestro.model.ModelApiProtocol.OPENAI_CHAT_COMPLETIONS ||
                    providerProtocol == app.nestro.model.ModelApiProtocol.ANTHROPIC_MESSAGES ||
                    providerProtocol == app.nestro.model.ModelApiProtocol.GEMINI_GENERATE_CONTENT
                val available = item in registry.selectableModels() && protocolReady
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, color = if (item.id == activeRegistryModelId) Mint else Ink)
                            Text(item.modelCode, color = Muted, style = NestroTypeScale.secondary)
                            Text(
                                when {
                                    !protocolReady -> "该协议暂不可启用"
                                    available -> "可用"
                                    else -> "缺少可用 Key 或已停用"
                                },
                                color = if (available) Mint else ColorStop,
                                style = NestroTypeScale.groupLabel
                            )
                        }
                        if (item.id == activeRegistryModelId) Text("当前", color = Mint)
                    }
                    Row {
                        TextButton(onClick = { onSaveRegistryModel(item.copy(enabled = !item.enabled)) }) {
                            Text(if (item.enabled) "停用" else "启用", color = if (item.enabled) Mint else ColorStop)
                        }
                        TextButton(onClick = {
                            editingRegistryModelId = item.id
                            modelNameDraft = item.name
                            modelCodeDraft = item.modelCode
                            modelContextWindowDraft = item.contextWindowTokens?.toString().orEmpty()
                            selectedModelKeyIds = item.apiKeyIds.toSet()
                            modelInputPriceDraft = item.inputPricePerMillion?.toString().orEmpty()
                            modelOutputPriceDraft = item.outputPricePerMillion?.toString().orEmpty()
                            modelCurrencyDraft = item.currency
                            supportsReasoningEffortDraft = item.supportsReasoningEffort
                            modelInputModalitiesDraft = item.inputModalities + ModelModality.TEXT
                            supportsNativeToolCallingDraft = item.supportsNativeToolCalling
                        }) { Text("编辑", color = Mint) }
                        TextButton(onClick = { onActivateRegistryModel(item.id) }, enabled = available && item.id != activeRegistryModelId) { Text("设为当前", color = Mint) }
                        TextButton(onClick = { onDeleteRegistryModel(item.id) }) { Text("删除模型", color = ColorStop) }
                    }
                }
            }
            OutlinedTextField(modelNameDraft, { modelNameDraft = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("模型显示名称") }, singleLine = true)
            OutlinedTextField(modelCodeDraft, { modelCodeDraft = it.take(200) }, modifier = Modifier.fillMaxWidth(), label = { Text("模型 ID / model code") }, singleLine = true)
            OutlinedTextField(modelContextWindowDraft, { modelContextWindowDraft = it.filter(Char::isDigit).take(7) }, modifier = Modifier.fillMaxWidth(), label = { Text("上下文窗口 tokens（官方未确认可留空）") }, singleLine = true)
            Text("按当前模型的官方上下文窗口填写；留空时使用 16,384 tokens 保守预算。故障切换时按候选模型中最小窗口裁剪。", color = Muted, style = NestroTypeScale.secondary)
            val selectedPresetId = registry.providers.firstOrNull { it.id == selectedProviderId }?.presetId.orEmpty()
            val suggestedModels = ModelProviderPresetCatalog.byId(selectedPresetId)?.suggestedModels.orEmpty()
            if (suggestedModels.isNotEmpty()) {
                Text("常用模型快捷选择（以服务商账户实际可用列表为准）", color = Muted, style = NestroTypeScale.secondary)
                suggestedModels.forEach { suggested ->
                    TextButton(onClick = {
                        modelCodeDraft = suggested
                        if (modelNameDraft.isBlank()) modelNameDraft = suggested
                    }) { Text(suggested, color = Mint) }
                }
            }
            OutlinedTextField(modelInputPriceDraft, { modelInputPriceDraft = it.take(24) }, modifier = Modifier.fillMaxWidth(), label = { Text("输入价格 / 百万 Token（可留空）") }, singleLine = true)
            OutlinedTextField(modelOutputPriceDraft, { modelOutputPriceDraft = it.take(24) }, modifier = Modifier.fillMaxWidth(), label = { Text("输出价格 / 百万 Token（可留空）") }, singleLine = true)
            OutlinedTextField(modelCurrencyDraft, { modelCurrencyDraft = it.take(3).uppercase() }, modifier = Modifier.fillMaxWidth(), label = { Text("价格币种（3 位代码）") }, singleLine = true)
            Text("编辑时会保留模型启停状态及原有价格等目录元数据；API Key 关联按当前勾选保存。", color = Muted, style = NestroTypeScale.secondary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = supportsReasoningEffortDraft, onCheckedChange = { supportsReasoningEffortDraft = it })
                Text("该模型明确支持 reasoning_effort（四档参数）", color = Ink, style = NestroTypeScale.secondary)
            }
            Text("只有服务商确认支持 Off/Low/Medium/High 四档时才勾选；否则不发送该参数。", color = Muted, style = NestroTypeScale.secondary)
            Text("模型输入能力", color = Ink, style = NestroTypeScale.rowTitle)
            Text("仅勾选模型官方文档或实测确认支持的类型；未声明的图片、音频、视频不会发送给该模型。", color = Muted, style = NestroTypeScale.secondary)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ModelModality.values().forEach { modality ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = modality in modelInputModalitiesDraft,
                            enabled = modality != ModelModality.TEXT,
                            onCheckedChange = { checked ->
                                modelInputModalitiesDraft = if (checked) modelInputModalitiesDraft + modality
                                else modelInputModalitiesDraft - modality
                            }
                        )
                        Text(when (modality) {
                            ModelModality.TEXT -> "文本"
                            ModelModality.IMAGE -> "图片"
                            ModelModality.AUDIO -> "音频"
                            ModelModality.VIDEO -> "视频"
                        }, color = Ink, style = NestroTypeScale.secondary)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = supportsNativeToolCallingDraft, onCheckedChange = { supportsNativeToolCallingDraft = it })
                Text("支持原生 Function / Tool Calling", color = Ink, style = NestroTypeScale.secondary)
            }
            Text("关闭后不会向该模型发送原生工具定义；系统仍可用受限的文本方式调用工具。", color = Muted, style = NestroTypeScale.secondary)
            Text("关联 API Key（可多选，按顺序故障切换）", color = Muted, style = NestroTypeScale.secondary)
            registry.apiKeys.filter { it.providerId == selectedProviderId }.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = item.id in selectedModelKeyIds, onCheckedChange = { checked ->
                        selectedModelKeyIds = if (checked) selectedModelKeyIds + item.id else selectedModelKeyIds - item.id
                    })
                    Text(item.label, color = Ink)
                }
            }
            OutlinedButton(
                onClick = {
                    val inputPrice = modelInputPriceDraft.trim().takeIf { it.isNotBlank() }?.toDoubleOrNull()
                    val outputPrice = modelOutputPriceDraft.trim().takeIf { it.isNotBlank() }?.toDoubleOrNull()
                    val contextWindow = modelContextWindowDraft.trim().takeIf { it.isNotBlank() }?.toIntOrNull()
                    val existing = registry.models.firstOrNull { it.id == editingRegistryModelId }
                    val model = ModelDefinition(
                        id = editingRegistryModelId.ifBlank { UUID.randomUUID().toString() },
                        providerId = selectedProviderId,
                        name = modelNameDraft.trim(),
                        modelCode = modelCodeDraft.trim(),
                        apiKeyIds = registry.apiKeys.filter { it.providerId == selectedProviderId && it.id in selectedModelKeyIds }.map { it.id },
                        enabled = existing?.enabled ?: true,
                        inputPricePerMillion = inputPrice,
                        outputPricePerMillion = outputPrice,
                        currency = modelCurrencyDraft.trim().uppercase(),
                        supportsReasoningEffort = supportsReasoningEffortDraft,
                        contextWindowTokens = contextWindow,
                        inputModalities = modelInputModalitiesDraft + ModelModality.TEXT,
                        supportsNativeToolCalling = supportsNativeToolCallingDraft
                    )
                    onSaveRegistryModel(model)
                    editingRegistryModelId = ""
                    modelNameDraft = ""
                    modelCodeDraft = ""
                    modelContextWindowDraft = ""
                    modelInputModalitiesDraft = setOf(ModelModality.TEXT)
                    supportsNativeToolCallingDraft = true
                    selectedModelKeyIds = emptySet()
                    modelInputPriceDraft = ""
                    modelOutputPriceDraft = ""
                    modelCurrencyDraft = "USD"
                },
                enabled = modelNameDraft.isNotBlank() && modelCodeDraft.isNotBlank() &&
                    (modelInputPriceDraft.isBlank() || modelInputPriceDraft.toDoubleOrNull()?.let { it >= 0.0 && it.isFinite() } == true) &&
                    (modelOutputPriceDraft.isBlank() || modelOutputPriceDraft.toDoubleOrNull()?.let { it >= 0.0 && it.isFinite() } == true) &&
                    modelCurrencyDraft.trim().length == 3 &&
                    (modelContextWindowDraft.isBlank() || modelContextWindowDraft.toIntOrNull()?.let { it in 1_024..2_000_000 } == true) &&
                    registry.apiKeys.any { it.providerId == selectedProviderId && it.id in selectedModelKeyIds && loadApiKey(it.id).isNotBlank() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("添加模型") }
        }
        HorizontalDivider(color = Line)
        Surface(color = Card, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动故障切换", color = Ink)
                    Text("主模型连接失败时，按配置列表顺序尝试其他已保存 Key。开启后可能产生备用服务商费用。", color = Muted, style = NestroTypeScale.secondary)
                }
                Switch(checked = failoverEnabled, onCheckedChange = onFailoverChange)
            }
        }
        if (profiles.isEmpty()) {
            Text("还没有模型配置。先添加一组 API 地址、模型名称和 Key。", color = Muted)
        } else {
            profiles.forEach { profile ->
                val active = profile.id == activeProfileId
                Surface(color = if (active) Card2 else Card, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(profile.name + if (active) " · 当前使用" else "", color = if (active) Mint else Ink, style = NestroTypeScale.rowTitle)
                                Text("${profile.model} · ${profile.baseUrl}", color = Muted, style = NestroTypeScale.secondary)
                                Text(if (loadKey(profile.id).isNotBlank()) "API Key 已加密保存 · 可用" else "API Key 已删除或未配置 · 此模型不可选择", color = if (loadKey(profile.id).isNotBlank()) Mint else ColorStop, style = NestroTypeScale.groupLabel)
                                usage[profile.id]?.let { stats ->
                                    Text("成功请求 ${stats.requests} 次 · 服务商实报 Token：输入 ${stats.providerInputTokens} / 输出 ${stats.providerOutputTokens}（${stats.providerUsageRequests} 次）", color = Muted, style = NestroTypeScale.groupLabel)
                                    Text("本地估算 Token：输入 ${stats.estimatedInputTokens} / 输出 ${stats.estimatedOutputTokens}（${stats.estimatedUsageRequests} 次）", color = Muted, style = NestroTypeScale.groupLabel)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { edit(profile) }) { Text("编辑", color = Mint) }
                            TextButton(onClick = { onActivate(profile.id) }, enabled = !active && profile.id in selectableProfileIds && loadKey(profile.id).isNotBlank()) { Text("启用", color = Mint) }
                            TextButton(onClick = { onDeleteKey(profile.id); if (editingId == profile.id) { key = ""; revealKey = false } }, enabled = loadKey(profile.id).isNotBlank()) { Text("删除 Key", color = ColorStop) }
                            TextButton(onClick = { onDelete(profile.id); if (editingId == profile.id) beginNew() }) { Text("删除模型", color = ColorStop) }
                        }
                    }
                }
            }
        }
        Text(if (editingId in profiles.map { it.id }) "编辑模型配置" else "新增模型配置", color = Ink, style = NestroTypeScale.rowTitle)
        OutlinedTextField(name, { name = it.take(40) }, modifier = Modifier.fillMaxWidth(), label = { Text("配置名称") }, singleLine = true)
        OutlinedTextField(endpoint, { endpoint = it.take(2048) }, modifier = Modifier.fillMaxWidth(), label = { Text("API 地址") }, placeholder = { Text("https://api.example.com/v1") }, singleLine = true)
        OutlinedTextField(model, { model = it.take(200) }, modifier = Modifier.fillMaxWidth(), label = { Text("模型名称") }, placeholder = { Text("例如 deepseek-chat") }, singleLine = true)
        OutlinedTextField(key, { key = it.take(4096) }, modifier = Modifier.fillMaxWidth(), label = { Text("API Key") }, visualTransformation = if (revealKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, trailingIcon = { TextButton(onClick = { revealKey = !revealKey }) { Text(if (revealKey) "隐藏" else "查看") } })
        Text("每组 Key 独立使用 Android Keystore AES-GCM 加密。备份只包含配置名称、地址和模型名，不包含 Key。", color = Muted, style = NestroTypeScale.secondary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = activateAfterSave, onCheckedChange = { activateAfterSave = it })
            Text("保存后立即设为当前模型", color = Ink)
        }
        Button(
            onClick = {
                val candidate = ModelProfileMetadata(editingId, name.trim(), endpoint.trim().trimEnd('/'), model.trim())
                formError = ModelProfileCatalogCodec.validate(candidate)
                    ?: ModelProfileCatalogCodec.validateCatalog(profiles.filterNot { it.id == editingId } + candidate).orEmpty()
                if (formError.isBlank() && key.isBlank() && editingId !in profiles.map { it.id }) formError = "新配置必须填写 API Key"
                if (formError.isBlank()) onSave(candidate, key.trim(), activateAfterSave)
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
        ) { Text("保存模型配置") }
        OutlinedButton(
            onClick = {
                val candidate = ModelConfig(endpoint.trim().trimEnd('/'), model.trim(), key.trim())
                testing = true
                testStatus = "正在测试连接…"
                scope.launch {
                    testStatus = runCatching { onTestConnection(candidate) }
                        .fold({ it }, { ModelConnectionService.humanizeTestError(it) })
                    testing = false
                }
            },
            enabled = !testing && endpoint.startsWith("https://") && model.isNotBlank() && key.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (testing) "测试中…" else "测试当前编辑配置") }
        if (formError.isNotBlank()) Text(formError, color = ColorStop, style = NestroTypeScale.secondary)
        if (testStatus.isNotBlank()) Text(testStatus, color = if (testStatus.startsWith("连接成功")) Muted else ColorStop, style = NestroTypeScale.secondary)
        TextButton(onClick = { beginNew() }, modifier = Modifier.fillMaxWidth()) { Text("＋ 新建另一组配置", color = Mint) }
        Text("当前实际调用的模型：${activeConfig.model.ifBlank { "未配置" }}", color = Muted, style = NestroTypeScale.secondary)
    }
}

/**
 * 第八轮第 2 项（三层结构）＋第十轮第 2 项（图片类新增）：模型页第二层——四个大类＋自定义。
 * 设置（第一层）→ 模型（本页）→ 点进某一类是第三层预置厂家列表；
 * 选厂家后只填 Key。语言、语音、视频、图片都在这里管，自定义服务商收进高级设置。
 */
@Composable
private fun ModelManagerFirstLayer(
    registry: ModelRegistry,
    loadApiKey: (String) -> String,
    onOpenCategory: (String) -> Unit,
    onOpenAdvanced: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    // 语音分槽（ASR/TTS）任一配了、或旧单份配置还在，都算已配置；进出 Key 页会重组，这里随之刷新。
    val voiceConfigured = remember(context) {
        val store = SpeechProviderConfigStore(context)
        store.readSlot(SpeechPresetKind.ASR) != null ||
            store.readSlot(SpeechPresetKind.TTS) != null ||
            store.read() != null
    }
    val videoConfigured = remember(context) {
        MediaProviderConfigStore(context).list().any { it.videoGenerationModel.isNotBlank() }
    }
    // 图片独立槽位（不进媒体单 active 池），配图片不会顶掉视频的已配置状态。
    val imageConfigured = remember(context) {
        ImageProviderConfigStore(context).read() != null
    }

    fun isConnected(presetId: String): Boolean {
        val provider = registry.providers.firstOrNull { it.presetId == presetId } ?: return false
        return registry.apiKeys.any { it.providerId == provider.id && it.enabled && loadApiKey(it.id).isNotBlank() }
    }
    val languageConnected = ModelProviderPresetCatalog.all.count { isConnected(it.id) }
    val scrollState = rememberPreservedScrollState("models:root")

    Column(
        Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹ 返回", color = Mint) }
        Text(
            "模型",
            color = Ink,
            style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 2.dp)
        )
        Text(
            "语言、语音、视频、图片四类都在这里管；点进一类，选厂家、只填 Key",
            color = Muted,
            style = NestroTypeScale.secondary,
            modifier = Modifier.padding(start = 2.dp)
        )
        Text("模型分类", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            ModelIconRow(
                icon = Icons.Outlined.Chat,
                title = "语言模型",
                value = "${ModelProviderPresetCatalog.all.size} 个厂家" +
                    if (languageConnected > 0) " · $languageConnected 已连接" else " · 未配置",
                onClick = { onOpenCategory("language") }
            )
            HorizontalDivider(color = Line)
            ModelIconRow(
                icon = Icons.Outlined.Mic,
                title = "语音模型",
                value = if (voiceConfigured) "识别 / 合成 · 已配置" else "识别 / 合成 · 未配置",
                onClick = { onOpenCategory("voice") }
            )
            HorizontalDivider(color = Line)
            ModelIconRow(
                icon = Icons.Outlined.Monitor,
                title = "视频模型",
                value = if (videoConfigured) "视频生成 · 已配置" else "视频生成 · 未配置",
                onClick = { onOpenCategory("video") }
            )
            HorizontalDivider(color = Line)
            ModelIconRow(
                icon = Icons.Outlined.Image,
                title = "图片模型",
                value = if (imageConfigured) "图片生成 · 已配置" else "图片生成 · 未配置",
                onClick = { onOpenCategory("image") }
            )
        }
        Text("自定义", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            ModelIconRow(
                icon = Icons.Outlined.Add,
                title = "自定义服务商",
                value = "自己加接口",
                onClick = onOpenAdvanced
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * 第八轮第 2 项：语言模型分类页（第三层）——8 个预置厂家列表。
 * 点哪个厂家跳哪个的独立 Key 页，不在本页展开 Key 表单、用量卡、高级设置卡。
 */
@Composable
private fun LanguageCategoryPage(
    registry: ModelRegistry,
    loadApiKey: (String) -> String,
    onSaveProvider: (ModelProvider) -> Unit,
    onOpenProviderKey: (String) -> Unit,
    onBack: () -> Unit
) {
    fun isConnected(presetId: String): Boolean {
        val provider = registry.providers.firstOrNull { it.presetId == presetId } ?: return false
        return registry.apiKeys.any { it.providerId == provider.id && it.enabled && loadApiKey(it.id).isNotBlank() }
    }
    val scrollState = rememberPreservedScrollState("models:category:language")

    Column(
        Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹ 返回模型", color = Mint) }
        Text(
            "语言模型",
            color = Ink,
            style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 2.dp)
        )
        Text(
            "点哪个服务商，进哪个的 Key 页；地址和模型都已预配好，只填 Key",
            color = Muted,
            style = NestroTypeScale.secondary,
            modifier = Modifier.padding(start = 2.dp)
        )
        Text("服务商", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            ModelProviderPresetCatalog.all.forEachIndexed { index, preset ->
                if (index > 0) HorizontalDivider(color = Line)
                val existing = registry.providers.firstOrNull { it.presetId == preset.id }
                val connected = isConnected(preset.id)
                Surface(
                    onClick = {
                        if (existing == null) {
                            val provider = ModelProvider(
                                id = "preset-provider-${preset.id}",
                                name = preset.displayName,
                                baseUrl = preset.baseUrl,
                                presetId = preset.id,
                                protocol = preset.protocol
                            )
                            onSaveProvider(provider)
                            onOpenProviderKey(provider.id)
                        } else {
                            onOpenProviderKey(existing.id)
                        }
                    },
                    color = Card,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(13.dp)
                    ) {
                        Surface(
                            color = if (connected) Ink else Card2,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(33.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Text(
                                    if (connected) "✓" else preset.displayName.first().toString(),
                                    color = if (connected) Bg else Ink,
                                    style = NestroTypeScale.rowTitle.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                        Text(preset.displayName, color = Ink, style = NestroTypeScale.body, modifier = Modifier.weight(1f))
                        Text(
                            if (connected) "已连接 · Key 已填" else "未配置",
                            color = if (connected) Ink else Muted,
                            style = NestroTypeScale.secondary
                        )
                        Text("›", color = Muted, style = NestroTypeScale.pageTitle)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * 第八轮第 2 项：语音模型分类页（第三层）——ASR 与 TTS 分开选、全局生效。
 * 每类只列已接通客户端的预置厂家（OpenAI 兼容一路与百炼原生分支）；手动配置收进底部的「手动配置」行。
 */
@Composable
private fun VoiceCategoryPage(
    onOpenVoicePreset: (String) -> Unit,
    onOpenVoiceManual: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val voiceStore = remember(context) { SpeechProviderConfigStore(context) }
    val asrConfiguredId = remember(context) { voiceStore.readSlot(SpeechPresetKind.ASR)?.presetId.orEmpty() }
    val ttsConfiguredId = remember(context) { voiceStore.readSlot(SpeechPresetKind.TTS)?.presetId.orEmpty() }
    val scrollState = rememberPreservedScrollState("models:category:voice")

    Column(
        Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹ 返回模型", color = Mint) }
        Text(
            "语音模型",
            color = Ink,
            style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 2.dp)
        )
        Text(
            "识别和合成分开选，各选各的厂家；地址和模型都已预配好，只填 Key",
            color = Muted,
            style = NestroTypeScale.secondary,
            modifier = Modifier.padding(start = 2.dp)
        )
        Text("语音识别", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            SpeechProviderPresetCatalog.asrPresets.forEachIndexed { index, preset ->
                if (index > 0) HorizontalDivider(color = Line)
                ModelIconRow(
                    icon = Icons.Outlined.Mic,
                    title = preset.displayName,
                    value = if (asrConfiguredId == preset.id) "已配置 · Key 已填" else "未配置",
                    onClick = { onOpenVoicePreset(preset.id) }
                )
            }
        }
        Text("语音合成", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            SpeechProviderPresetCatalog.ttsPresets.forEachIndexed { index, preset ->
                if (index > 0) HorizontalDivider(color = Line)
                ModelIconRow(
                    icon = Icons.Outlined.VolumeUp,
                    title = preset.displayName,
                    value = if (ttsConfiguredId == preset.id) "已配置 · Key 已填" else "未配置",
                    onClick = { onOpenVoicePreset(preset.id) }
                )
            }
        }
        Text("手动配置", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            ModelIconRow(
                icon = Icons.Outlined.Settings,
                title = "手动配置语音服务",
                value = "自己填地址和模型",
                onClick = onOpenVoiceManual
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * 第八轮第 2 项：视频模型分类页（第三层）——预置厂家列表。
 * 两家都要原生适配分支（第 ④ 步）；手动配置收进底部的「手动配置」行。
 */
@Composable
private fun VideoCategoryPage(
    onOpenVideoPreset: (String) -> Unit,
    onOpenVideoManual: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val savedVideos = remember(context) { MediaProviderConfigStore(context).list() }
    val scrollState = rememberPreservedScrollState("models:category:video")

    Column(
        Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹ 返回模型", color = Mint) }
        Text(
            "视频模型",
            color = Ink,
            style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 2.dp)
        )
        Text(
            "点哪个厂家，进哪个的 Key 页；地址和模型都已预配好，只填 Key",
            color = Muted,
            style = NestroTypeScale.secondary,
            modifier = Modifier.padding(start = 2.dp)
        )
        Text("服务商", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            VideoProviderPresetCatalog.all.forEachIndexed { index, preset ->
                if (index > 0) HorizontalDivider(color = Line)
                val configured = savedVideos.any {
                    it.providerId == preset.id && it.videoGenerationModel.isNotBlank()
                }
                ModelIconRow(
                    icon = Icons.Outlined.Movie,
                    title = preset.displayName,
                    value = if (configured) "已配置 · Key 已填" else "未配置",
                    onClick = { onOpenVideoPreset(preset.id) }
                )
            }
        }
        Text("手动配置", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            ModelIconRow(
                icon = Icons.Outlined.Settings,
                title = "手动配置视频服务",
                value = "自己填地址和模型",
                onClick = onOpenVideoManual
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * 第八轮第 2 项：语音预置厂家 Key 页——地址与模型已预填，只填 Key。
 * ASR 与 TTS 各存各的分槽、各用各的 Key，全局生效；实时通话仍走旧单份配置。
 * 测试入口发一条真实最小请求（合成一句/识别半秒静音），费用极小。
 */
@Composable
private fun VoicePresetKeyPage(
    presetId: String,
    onTestEndpoint: suspend (baseUrl: String, apiKey: String, path: String, headers: Map<String, String>) -> String,
    languageDeepSeekKey: String = "",
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val preset = SpeechProviderPresetCatalog.byId(presetId)
    val store = remember(context) { SpeechProviderConfigStore(context) }
    val scope = rememberCoroutineScope()
    var editingKey by remember(presetId) { mutableStateOf(false) }
    var apiKeyDraft by remember(presetId) { mutableStateOf("") }
    var savedKey by remember(presetId) { mutableStateOf(preset?.let { store.readSlot(it.kind)?.takeIf { slot -> slot.presetId == it.id }?.apiKey }.orEmpty()) }
    var configured by remember(presetId) { mutableStateOf(savedKey.isNotBlank()) }
    var message by remember(presetId) { mutableStateOf("") }
    var testing by remember(presetId) { mutableStateOf(false) }
    var testResult by remember(presetId) { mutableStateOf("") }
    var confirmDelete by remember(presetId) { mutableStateOf(false) }
    // 第十一轮第 1 项：所选音色（已存值优先）；清单 >1 个才显示选择器。
    var selectedVoice by remember(presetId) {
        mutableStateOf(
            preset?.let {
                it.effectiveVoice(store.readSlot(it.kind)?.takeIf { slot -> slot.presetId == it.id }?.voice)
            }
        )
    }
    var voicePickerOpen by remember(presetId) { mutableStateOf(false) }
    val scrollState = rememberPreservedScrollState("models:voice-preset:$presetId")

    if (preset == null) {
        Column(
            Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回语音模型", color = Mint) }
            Text("预置厂家不存在", color = Ink, style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold))
            Text("请返回语音模型列表重试。", color = Muted)
        }
        return
    }

    val reuseLanguageKey = if (preset.adapter == SpeechPresetAdapter.DEEPSEEK_NATIVE) languageDeepSeekKey else ""

    fun saveVoicePresetKey() {
        if (!editingKey && !configured && reuseLanguageKey.isNotBlank()) {
            // 一个 Key 串起语言+语音：语言类已存 DeepSeek Key，点保存直接开通，不用再填一遍。
            apiKeyDraft = reuseLanguageKey
            editingKey = true
        }
        if (!editingKey) {
            apiKeyDraft = ""
            message = ""
            testResult = ""
            editingKey = true
            return
        }
        val key = apiKeyDraft.trim()
        if (key.isBlank()) {
            message = "请填写 API Key"
            return
        }
        runCatching {
            store.saveSlot(
                preset.kind,
                SpeechProviderConfig(
                    providerId = when (preset.adapter) {
                        SpeechPresetAdapter.DASHSCOPE_NATIVE -> "dashscope-native"
                        SpeechPresetAdapter.DEEPSEEK_NATIVE -> "deepseek-native"
                        SpeechPresetAdapter.OPENAI_COMPATIBLE -> "openai-compatible"
                    },
                    baseUrl = preset.baseUrl,
                    apiKey = key,
                    model = "",
                    voice = preset.effectiveVoice(selectedVoice),
                    inputModel = preset.model,
                    outputModel = preset.model,
                    presetId = preset.id
                )
            )
        }.onSuccess {
            savedKey = key
            apiKeyDraft = ""
            editingKey = false
            configured = true
            message = "已保存"
        }.onFailure {
            message = "保存失败，请重试"
        }
    }

    // 第十一轮第 1 项：已配置时换音色立即落盘（不用重填 Key）；未配置时先记下，保存 Key 时一并存。
    fun selectVoice(voiceId: String) {
        selectedVoice = voiceId
        voicePickerOpen = false
        if (configured && savedKey.isNotBlank()) {
            runCatching {
                store.saveSlot(
                    preset.kind,
                    SpeechProviderConfig(
                        providerId = when (preset.adapter) {
                            SpeechPresetAdapter.DASHSCOPE_NATIVE -> "dashscope-native"
                            SpeechPresetAdapter.DEEPSEEK_NATIVE -> "deepseek-native"
                            SpeechPresetAdapter.OPENAI_COMPATIBLE -> "openai-compatible"
                        },
                        baseUrl = preset.baseUrl,
                        apiKey = savedKey,
                        model = "",
                        voice = voiceId,
                        inputModel = preset.model,
                        outputModel = preset.model,
                        presetId = preset.id
                    )
                )
            }.onSuccess { message = "音色已保存：${preset.voiceLabel(voiceId)}" }
                .onFailure { message = "音色保存失败，请重试" }
        }
    }

    Column(Modifier.fillMaxSize().background(Card2)) {
        Column(
            Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回语音模型", color = Mint) }
            Text(
                preset.displayName,
                color = Ink,
                style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 2.dp)
            )
            Text(
                preset.description,
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(start = 2.dp)
            )
            if (reuseLanguageKey.isNotBlank() && !configured) {
                Text(
                    "检测到语言模型里已保存 DeepSeek Key，点下方保存就能直接开通语音，不用再填一遍。",
                    color = Mint, style = NestroTypeScale.secondary,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
            Text("服务地址", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Text(
                    preset.baseUrl,
                    color = Ink,
                    style = NestroTypeScale.body,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.5.dp)
                )
            }
            Text(
                if (preset.kind == SpeechPresetKind.ASR) "语音识别模型" else "语音合成模型",
                color = Muted,
                style = NestroTypeScale.groupLabel,
                modifier = Modifier.padding(start = 4.dp)
            )
            ModelGroupCard {
                Text(
                    preset.model + (preset.effectiveVoice(selectedVoice)?.let { " · 音色 ${preset.voiceLabel(it)}" } ?: ""),
                    color = Ink,
                    style = NestroTypeScale.body,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.5.dp)
                )
            }
            if (preset.voices.size > 1) {
                Text("音色", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
                ModelGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { voicePickerOpen = !voicePickerOpen }
                                .padding(vertical = 8.5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                preset.voiceLabel(preset.effectiveVoice(selectedVoice)).orEmpty(),
                                color = Ink,
                                style = NestroTypeScale.body,
                                modifier = Modifier.weight(1f)
                            )
                            Text(if (voicePickerOpen) "收起" else "选择音色", color = Mint, style = NestroTypeScale.secondary)
                        }
                        if (voicePickerOpen) {
                            preset.voices.forEach { option ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable { selectVoice(option.id) }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        option.label,
                                        color = Ink,
                                        style = NestroTypeScale.body,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (option.id == preset.effectiveVoice(selectedVoice)) {
                                        Text("已选", color = Mint, style = NestroTypeScale.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text("API Key", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            KeyBoxRow(
                maskedKey = maskApiKey(savedKey),
                stateText = if (configured) "已保存" else "未配置",
                onClick = {
                    if (!editingKey) {
                        apiKeyDraft = ""
                        message = ""
                        testResult = ""
                    }
                    editingKey = !editingKey
                }
            )
            if (editingKey) {
                ModelGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            apiKeyDraft,
                            { apiKeyDraft = it.take(4096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("API Key 密钥") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true
                        )
                        Text("密钥只进加密存储，不进备份。", color = Muted, style = NestroTypeScale.secondary)
                    }
                }
            }
            Text("测试", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "点一下发一条真实最小请求验 Key、模型与音色（合成一句「你好」或识别半秒静音），费用极小。",
                        color = Muted, style = NestroTypeScale.secondary
                    )
                    OutlinedButton(
                        onClick = {
                            if (savedKey.isBlank()) {
                                testResult = "请先保存 API Key，再测试"
                                return@OutlinedButton
                            }
                            testing = true
                            testResult = "测试中…"
                            scope.launch {
                                testResult = testSpeechPreset(preset, savedKey, preset.effectiveVoice(selectedVoice))
                                testing = false
                            }
                        },
                        enabled = !testing,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (testing) "测试中…" else "测试连接") }
                    if (testResult.isNotBlank()) {
                        Text(
                            testResult,
                            color = if (testResult.startsWith("连接成功")) Mint else ColorStop,
                            style = NestroTypeScale.secondary
                        )
                    }
                }
            }
            if (message.isNotBlank()) {
                Text(message, color = Mint, style = NestroTypeScale.secondary, modifier = Modifier.padding(start = 2.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
        KeyPageBottomBar(
            onSave = { saveVoicePresetKey() },
            deleteLabel = if (configured) "删除此语音配置" else null,
            onDelete = { confirmDelete = true }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除语音配置？") },
            text = { Text("将删除该${if (preset.kind == SpeechPresetKind.ASR) "识别" else "合成"}配置与 API Key。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    runCatching { store.deleteSlot(preset.kind) }.onSuccess {
                        configured = false
                        savedKey = ""
                        apiKeyDraft = ""
                        selectedVoice = preset.voice
                        voicePickerOpen = false
                        message = "语音配置已删除"
                        testResult = ""
                    }.onFailure {
                        message = "删除失败，请重试"
                    }
                }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}

/** 第十轮第 2 项：语音真实最小测试（全部厂家）——TTS 合成一句「你好」，ASR 识别半秒静音 WAV。 */
private suspend fun testSpeechPreset(
    preset: app.nestro.speech.SpeechProviderPreset,
    apiKey: String,
    voice: String? = preset.voice
): String {
    val config = SpeechProviderConfig(
        providerId = when (preset.adapter) {
            SpeechPresetAdapter.DASHSCOPE_NATIVE -> "dashscope-native"
            SpeechPresetAdapter.DEEPSEEK_NATIVE -> "deepseek-native"
            SpeechPresetAdapter.OPENAI_COMPATIBLE -> "openai-compatible"
        },
        baseUrl = preset.baseUrl,
        apiKey = apiKey,
        model = preset.model,
        voice = voice,
        inputModel = preset.model,
        outputModel = preset.model,
        presetId = preset.id
    )
    return runCatching {
        if (preset.kind == SpeechPresetKind.TTS) {
            val audio = SpeechProviderFactory.outputProvider(config).synthesize("你好", config)
            check(audio.bytes.isNotEmpty()) { "语音服务返回了空音频" }
            "连接成功，已真实合成一句「你好」"
        } else {
            SpeechProviderFactory.inputProvider(config)
                .transcribe(silentWav16kHalfSecond(), "audio/wav", config)
            "连接成功，识别服务正常"
        }
    }.getOrElse { error ->
        val message = error.message.orEmpty()
        when {
            message.contains("未返回识别文本") -> "连接成功（静音测试无识别文本，Key 与服务正常）"
            message.isBlank() || message.contains("HTTP") ->
                ModelConnectionService.humanizeTestError(error)
            else -> message
        }
    }
}

/** 16 kHz 单声道 PCM16、半秒静音 WAV，与现有录音同格式。 */
private fun silentWav16kHalfSecond(): ByteArray {
    val sampleRate = 16_000
    val dataSize = sampleRate / 2 * 2
    val out = java.io.ByteArrayOutputStream(44 + dataSize)
    fun writeIntLe(value: Int) { repeat(4) { out.write((value shr (it * 8)) and 0xff) } }
    fun writeShortLe(value: Int) { repeat(2) { out.write((value shr (it * 8)) and 0xff) } }
    out.write("RIFF".toByteArray()); writeIntLe(36 + dataSize); out.write("WAVE".toByteArray())
    out.write("fmt ".toByteArray()); writeIntLe(16); writeShortLe(1); writeShortLe(1)
    writeIntLe(sampleRate); writeIntLe(sampleRate * 2); writeShortLe(2); writeShortLe(16)
    out.write("data".toByteArray()); writeIntLe(dataSize); out.write(ByteArray(dataSize))
    return out.toByteArray()
}

/**
 * 第八轮第 2 项：视频预置厂家 Key 页——地址与模型已预填，只填 Key。
 * 保存时把厂家原生任务路径一并写入配置；视频生成走原生适配分支（第 ④ 步），
 * 这里的测试入口只发一次最小只读探测（任务列表/模型列表），不创建任务、不花钱。
 */
@Composable
private fun VideoPresetKeyPage(
    presetId: String,
    onTestEndpoint: suspend (baseUrl: String, apiKey: String, path: String, headers: Map<String, String>) -> String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val preset = VideoProviderPresetCatalog.byId(presetId)
    val store = remember(context) { MediaProviderConfigStore(context) }
    val scope = rememberCoroutineScope()
    val saved = remember(context) { store.read(presetId) }
    var selectedModel by remember { mutableStateOf(saved?.videoGenerationModel?.takeIf { it.isNotBlank() } ?: preset?.suggestedModels?.firstOrNull().orEmpty()) }
    var editingKey by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf("") }
    var savedKey by remember { mutableStateOf(saved?.apiKey.orEmpty()) }
    var configured by remember { mutableStateOf(savedKey.isNotBlank()) }
    var message by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }
    val scrollState = rememberPreservedScrollState("models:video-preset:$presetId")

    if (preset == null) {
        Column(
            Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回视频模型", color = Mint) }
            Text("预置厂家不存在", color = Ink, style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold))
            Text("请返回视频模型列表重试。", color = Muted)
        }
        return
    }

    // 测试探针（只读，不创建任务）：各家路径/额外头见 VideoProviderPresetCatalog。
    val probePath = VideoProviderPresetCatalog.probePath(preset.adapter)
    val probeHeaders = VideoProviderPresetCatalog.probeHeaders(preset.adapter)

    fun saveVideoPresetKey() {
        if (!editingKey) {
            apiKeyDraft = ""
            message = ""
            testResult = ""
            editingKey = true
            return
        }
        val key = apiKeyDraft.trim()
        if (key.isBlank()) {
            message = "请填写 API Key"
            return
        }
        if (selectedModel.isBlank()) {
            message = "请先选一个视频模型"
            return
        }
        // 通用客户端走不了这两家（第 ④ 步原生适配分支接管），这里只存真实的字段路径作元数据：
        // Ark 任务对象取 .id / .status，成品在 content.video_url；
        // 百炼取 output.task_id / output.task_status，成品在 output.video_url（官方 Wan2.7-T2V 文档）。
        val (submitPath, statusPath, jobIdField, statusField, resultUrlField) = when (preset.adapter) {
            VideoProviderAdapter.ARK_SEEDANCE -> listOf(
                "contents/generations/tasks",
                "contents/generations/tasks/{job_id}",
                "id", "status", "content.video_url"
            )
            VideoProviderAdapter.DASHSCOPE_WANXIANG -> listOf(
                "api/v1/services/aigc/video-generation/video-synthesis",
                "api/v1/tasks/{job_id}",
                "output.task_id", "output.task_status", "output.video_url"
            )
            VideoProviderAdapter.MINIMAX_HAILUO -> listOf(
                "v2/video_generation",
                "v2/query/video_generation/{job_id}",
                "task_id", "task.status", "task.content.url"
            )
            VideoProviderAdapter.RUNWAY -> listOf(
                "text_to_video",
                "tasks/{job_id}",
                "id", "status", "output"
            )
            VideoProviderAdapter.SILICONFLOW_WAN -> listOf(
                "video/submit",
                // 真实轮询是 POST video/status + body requestId（适配器处理）；
                // 元数据路径须含 {job_id} 占位以满足配置校验。
                "video/status/{job_id}",
                "requestId", "status", "results.videos.url"
            )
        }
        val config = (store.read() ?: MediaProviderConfig(
            providerId = preset.id,
            displayName = preset.displayName,
            baseUrl = "",
            apiKey = ""
        )).copy(
            providerId = preset.id,
            displayName = preset.displayName,
            baseUrl = preset.baseUrl,
            apiKey = key,
            videoGenerationModel = selectedModel,
            videoSubmitPath = submitPath,
            videoStatusPath = statusPath,
            videoJobIdField = jobIdField,
            videoStatusField = statusField,
            videoResultUrlField = resultUrlField
        )
        runCatching {
            store.save(config)
            store.activate(config.providerId)
            MediaIntelligenceRegistry.register(OpenAiCompatibleMediaIntelligenceProvider(config))
            MediaIntelligenceRegistry.activate(config.providerId)
        }.onSuccess {
            savedKey = key
            apiKeyDraft = ""
            editingKey = false
            configured = true
            message = "已保存"
        }.onFailure {
            message = "保存失败，请重试"
        }
    }

    Column(Modifier.fillMaxSize().background(Card2)) {
        Column(
            Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回视频模型", color = Mint) }
            Text(
                preset.displayName,
                color = Ink,
                style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 2.dp)
            )
            Text(
                preset.description,
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(start = 2.dp)
            )
            Text("服务地址", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Text(
                    preset.baseUrl,
                    color = Ink,
                    style = NestroTypeScale.body,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.5.dp)
                )
            }
            Text("视频模型", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                preset.suggestedModels.forEachIndexed { index, code ->
                    if (index > 0) HorizontalDivider(color = Line)
                    Surface(
                        onClick = { selectedModel = code },
                        color = Card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            RadioCircle(selected = code == selectedModel)
                            Text(
                                code,
                                color = Ink,
                                style = NestroTypeScale.body,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (code == selectedModel) "当前使用" else "点按选择",
                                color = if (code == selectedModel) Ink else Muted,
                                style = NestroTypeScale.secondary
                            )
                        }
                    }
                }
            }
            Text("API Key", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            KeyBoxRow(
                maskedKey = maskApiKey(savedKey),
                stateText = if (configured) "已保存" else "未配置",
                onClick = {
                    if (!editingKey) {
                        apiKeyDraft = ""
                        message = ""
                        testResult = ""
                    }
                    editingKey = !editingKey
                }
            )
            if (editingKey) {
                ModelGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            apiKeyDraft,
                            { apiKeyDraft = it.take(4096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("API Key 密钥") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true
                        )
                        Text("密钥只进加密存储，不进备份。", color = Muted, style = NestroTypeScale.secondary)
                    }
                }
            }
            Text("测试", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "测试只验 Key 是否可用，不生成视频、不花钱（真生成要花钱且要等几分钟，不适合做测试）。",
                        color = Muted, style = NestroTypeScale.secondary
                    )
                    OutlinedButton(
                        onClick = {
                            if (savedKey.isBlank()) {
                                testResult = "请先保存 API Key，再测试"
                                return@OutlinedButton
                            }
                            testing = true
                            testResult = "测试中…"
                            scope.launch {
                                testResult = onTestEndpoint(preset.baseUrl, savedKey, probePath, probeHeaders)
                                testing = false
                            }
                        },
                        enabled = !testing,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (testing) "测试中…" else "测试连接") }
                    if (testResult.isNotBlank()) {
                        Text(
                            testResult,
                            color = if (testResult.startsWith("连接成功")) Mint else ColorStop,
                            style = NestroTypeScale.secondary
                        )
                    }
                }
            }
            if (message.isNotBlank()) {
                Text(message, color = Mint, style = NestroTypeScale.secondary, modifier = Modifier.padding(start = 2.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
        KeyPageBottomBar(onSave = { saveVideoPresetKey() })
    }
}

/**
 * 第十轮第 2 项：图片模型分类页（第三层）——预置厂家列表，与视频类同构。
 * 配置存独立槽位（ImageProviderConfigStore），不进媒体单 active 池，不顶掉视频。
 */
@Composable
private fun ImageCategoryPage(
    onOpenImagePreset: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val savedImage = remember(context) { ImageProviderConfigStore(context).read() }
    val scrollState = rememberPreservedScrollState("models:category:image")

    Column(
        Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹ 返回模型", color = Mint) }
        Text(
            "图片模型",
            color = Ink,
            style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 2.dp)
        )
        Text(
            "点哪个厂家，进哪个的 Key 页；地址和模型都已预配好，只填 Key",
            color = Muted,
            style = NestroTypeScale.secondary,
            modifier = Modifier.padding(start = 2.dp)
        )
        Text("服务商", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
        ModelGroupCard {
            ImageProviderPresetCatalog.all.forEachIndexed { index, preset ->
                if (index > 0) HorizontalDivider(color = Line)
                val configured = savedImage?.presetId == preset.id
                ModelIconRow(
                    icon = Icons.Outlined.Image,
                    title = preset.displayName,
                    value = if (configured) "已配置 · Key 已填" else "未配置",
                    onClick = { onOpenImagePreset(preset.id) }
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * 第十轮第 2 项：图片预置厂家 Key 页——地址与模型已预填，只填 Key。
 * 保存进图片独立槽位；测试入口真实生成一张小图（费用极小，文案如实注明）。
 */
@Composable
private fun ImagePresetKeyPage(
    presetId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val preset = ImageProviderPresetCatalog.byId(presetId)
    val store = remember(context) { ImageProviderConfigStore(context) }
    val scope = rememberCoroutineScope()
    val saved = remember(context) { store.read()?.takeIf { it.presetId == presetId } }
    var selectedModel by remember {
        mutableStateOf(saved?.model?.takeIf { it.isNotBlank() } ?: preset?.suggestedModels?.firstOrNull().orEmpty())
    }
    var editingKey by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf("") }
    var savedKey by remember { mutableStateOf(saved?.apiKey.orEmpty()) }
    var configured by remember { mutableStateOf(savedKey.isNotBlank()) }
    var message by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val scrollState = rememberPreservedScrollState("models:image-preset:$presetId")

    if (preset == null) {
        Column(
            Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回图片模型", color = Mint) }
            Text("预置厂家不存在", color = Ink, style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold))
            Text("请返回图片模型列表重试。", color = Muted)
        }
        return
    }

    fun saveImagePresetKey() {
        if (!editingKey) {
            apiKeyDraft = ""
            message = ""
            testResult = ""
            editingKey = true
            return
        }
        val key = apiKeyDraft.trim()
        if (key.isBlank()) {
            message = "请填写 API Key"
            return
        }
        if (selectedModel.isBlank()) {
            message = "请先选一个图片模型"
            return
        }
        runCatching {
            store.save(
                ImageProviderConfig(
                    presetId = preset.id,
                    displayName = preset.displayName,
                    baseUrl = preset.baseUrl,
                    apiKey = key,
                    model = selectedModel
                )
            )
        }.onSuccess {
            savedKey = key
            apiKeyDraft = ""
            editingKey = false
            configured = true
            message = "已保存"
        }.onFailure {
            message = "保存失败，请重试"
        }
    }

    Column(Modifier.fillMaxSize().background(Card2)) {
        Column(
            Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回图片模型", color = Mint) }
            Text(
                preset.displayName,
                color = Ink,
                style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 2.dp)
            )
            Text(
                preset.description,
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(start = 2.dp)
            )
            Text("服务地址", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Text(
                    preset.baseUrl,
                    color = Ink,
                    style = NestroTypeScale.body,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.5.dp)
                )
            }
            Text("图片模型", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                preset.suggestedModels.forEachIndexed { index, code ->
                    if (index > 0) HorizontalDivider(color = Line)
                    Surface(
                        onClick = { selectedModel = code },
                        color = Card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            RadioCircle(selected = code == selectedModel)
                            Text(
                                code,
                                color = Ink,
                                style = NestroTypeScale.body,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (code == selectedModel) "当前使用" else "点按选择",
                                color = if (code == selectedModel) Ink else Muted,
                                style = NestroTypeScale.secondary
                            )
                        }
                    }
                }
            }
            Text("API Key", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            KeyBoxRow(
                maskedKey = maskApiKey(savedKey),
                stateText = if (configured) "已保存" else "未配置",
                onClick = {
                    if (!editingKey) {
                        apiKeyDraft = ""
                        message = ""
                        testResult = ""
                    }
                    editingKey = !editingKey
                }
            )
            if (editingKey) {
                ModelGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            apiKeyDraft,
                            { apiKeyDraft = it.take(4096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("API Key 密钥") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true
                        )
                        Text("密钥只进加密存储，不进备份。", color = Muted, style = NestroTypeScale.secondary)
                    }
                }
            }
            Text("测试", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "点一下会真实生成一张小图验 Key 与模型，费用极小。",
                        color = Muted, style = NestroTypeScale.secondary
                    )
                    OutlinedButton(
                        onClick = {
                            if (savedKey.isBlank()) {
                                testResult = "请先保存 API Key，再测试"
                                return@OutlinedButton
                            }
                            testing = true
                            testResult = "测试中…"
                            scope.launch {
                                testResult = ImageGenerationAdapterFactory.testConnection(
                                    ImageProviderConfig(
                                        presetId = preset.id,
                                        displayName = preset.displayName,
                                        baseUrl = preset.baseUrl,
                                        apiKey = savedKey,
                                        model = selectedModel
                                    )
                                )
                                testing = false
                            }
                        },
                        enabled = !testing,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (testing) "测试中…" else "测试连接") }
                    if (testResult.isNotBlank()) {
                        Text(
                            testResult,
                            color = if (testResult.startsWith("连接成功")) Mint else ColorStop,
                            style = NestroTypeScale.secondary
                        )
                    }
                }
            }
            if (message.isNotBlank()) {
                Text(message, color = Mint, style = NestroTypeScale.secondary, modifier = Modifier.padding(start = 2.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
        KeyPageBottomBar(
            onSave = { saveImagePresetKey() },
            deleteLabel = if (configured) "删除此图片配置" else null,
            onDelete = { confirmDelete = true }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除图片配置？") },
            text = { Text("将删除该图片配置与 API Key。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    runCatching { store.delete() }.onSuccess {
                        configured = false
                        savedKey = ""
                        apiKeyDraft = ""
                        message = "图片配置已删除"
                        testResult = ""
                    }.onFailure {
                        message = "删除失败，请重试"
                    }
                }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}

/** 第十一轮第 5 项：模型页卡片改走共享 SettingsGroupCard（圆角 12dp，与主设置页同一标准）。 */
@Composable
private fun ModelGroupCard(content: @Composable () -> Unit) {
    SettingsGroupCard(content)
}

/** 模型页的一行：图标框＋标题＋右值＋ chevron，整行可点；右值过长省略。 */
@Composable
private fun ModelIconRow(icon: ImageVector, title: String, value: String?, onClick: () -> Unit) {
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
                style = NestroTypeScale.body,
                modifier = Modifier.weight(1f)
            )
            if (value != null) {
                Text(
                    value,
                    color = Muted,
                    style = NestroTypeScale.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("›", color = Muted, style = NestroTypeScale.pageTitle)
        }
    }
}

/** Key 只显示掩码（前 3＋后 4），不把完整 Key 画在页上。 */
private fun maskApiKey(secret: String): String = when {
    secret.isBlank() -> "未配置"
    secret.length > 7 -> secret.take(3) + "••••••••" + secret.takeLast(4)
    else -> "••••••••"
}

/** Key 页顶部的掩码 Key 框（效果图 16：黑边圆角框）；点按展开填 Key 的表单。 */
@Composable
private fun KeyBoxRow(maskedKey: String, stateText: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = Card,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().border(1.5.dp, Ink, RoundedCornerShape(14.dp))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Outlined.Key, contentDescription = null, tint = Ink, modifier = Modifier.size(19.dp))
            Text(
                maskedKey,
                color = Ink,
                style = NestroTypeScale.body,
                modifier = Modifier.weight(1f)
            )
            Text(stateText, color = Muted, style = NestroTypeScale.secondary)
        }
    }
}

/** 模型单选的圆圈：选中黑底白点，未选中灰边空心。 */
@Composable
private fun RadioCircle(selected: Boolean) {
    Box(
        Modifier.size(20.dp).border(2.dp, if (selected) Ink else Line, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (selected) Box(Modifier.size(10.dp).background(Ink, CircleShape))
    }
}

/**
 * Key 页底部的拇指热区（效果图 16）：保存 Key 是本页唯一主行动（≥48dp 黑按钮），
 * 删除类破坏性操作放最底下灰字，不放热区中央。
 */
@Composable
private fun KeyPageBottomBar(
    onSave: () -> Unit,
    deleteLabel: String? = null,
    onDelete: (() -> Unit)? = null
) {
    Column(
        Modifier.fillMaxWidth().background(Card).padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider(color = Line)
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onSave,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg)
        ) { Text("保存 Key") }
        if (deleteLabel != null && onDelete != null) {
            TextButton(onClick = onDelete) { Text(deleteLabel, color = Muted) }
        }
    }
}

/**
 * 第三轮第 5 项（效果图 16-provider-key）：服务商 Key 页，独立页。
 * 层级：设置 → 模型 → 服务商 Key 页，三层封顶。
 * Key 掩码行（Keystore 加密保存，页内只显示掩码）＋该服务商的建议模型单选＋用量＋高级设置行；
 * 保存 Key 是唯一主行动，放底部拇指热区；删除服务商放最底下灰字。
 * 用量只写真请求次数，不编百分比；模型点行即选即切（有 Key 才建模型并启用）。
 */
@Composable
private fun ProviderKeyPage(
    providerId: String,
    profiles: List<ModelProfileMetadata>,
    usage: Map<String, ModelUsageStats>,
    registry: ModelRegistry,
    activeRegistryModelId: String,
    loadApiKey: (String) -> String,
    onSaveApiKey: (ModelApiKey, String) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onSaveRegistryModel: (ModelDefinition) -> Unit,
    onActivateRegistryModel: (String) -> Unit,
    onTestConnection: suspend (ModelConfig) -> String,
    onOpenAdvanced: () -> Unit,
    onBack: () -> Unit
) {
    val provider = registry.providers.firstOrNull { it.id == providerId }
    val preset = provider?.presetId?.takeIf { it.isNotBlank() }?.let { ModelProviderPresetCatalog.byId(it) }
    val providerKeys = registry.apiKeys.filter { it.providerId == providerId }
    val activeKey = providerKeys.firstOrNull { it.enabled && loadApiKey(it.id).isNotBlank() } ?: providerKeys.firstOrNull()
    val activeSecret = activeKey?.let { loadApiKey(it.id) }.orEmpty()
    val activeModelCode = registry.models.firstOrNull { it.id == activeRegistryModelId && it.providerId == providerId }?.modelCode
    var editingKey by remember { mutableStateOf(false) }
    var keyLabelDraft by remember { mutableStateOf("") }
    var keyDraft by remember { mutableStateOf("") }
    var keyMessage by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    // 第八轮第 2 项：每个配置下面带测试入口（最小真实对话请求，结果只说人话）。
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }

    val scrollState = rememberPreservedScrollState("models:provider:$providerId")

    // 服务商还没进目录（预置添加失败时）不硬画：回列表重试，保存失败的原因走全局 status。
    if (provider == null) {
        Column(
            Modifier.fillMaxSize().background(Card2).verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回语言模型", color = Mint) }
            Text("服务商尚未添加", color = Ink, style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold))
            Text("请返回模型列表重试；若一直失败，看一眼提示里的保存失败原因。", color = Muted)
        }
        return
    }

    fun saveKey() {
        if (!editingKey) {
            keyLabelDraft = activeKey?.label ?: "默认 Key"
            keyDraft = ""
            keyMessage = ""
            editingKey = true
            return
        }
        if (keyLabelDraft.isBlank() || keyDraft.isBlank()) {
            keyMessage = "请填写 Key 名称和 API Key"
            return
        }
        val item = activeKey?.copy(label = keyLabelDraft.trim())
            ?: ModelApiKey(UUID.randomUUID().toString(), providerId, keyLabelDraft.trim())
        onSaveApiKey(item, keyDraft.trim())
        keyDraft = ""
        editingKey = false
        keyMessage = "已保存"
    }

    fun modelAvailable(model: ModelDefinition): Boolean =
        model in registry.selectableModels() && model.apiKeyIds.any { loadApiKey(it).isNotBlank() }

    fun selectModel(code: String) {
        val keysWithSecrets = registry.apiKeys.filter { it.providerId == providerId && it.enabled && loadApiKey(it.id).isNotBlank() }
        if (keysWithSecrets.isEmpty()) {
            keyMessage = "请先保存 API Key，再选模型"
            return
        }
        val existing = registry.models.firstOrNull { it.providerId == providerId && it.modelCode == code }
        if (existing != null) {
            if (existing.id == activeRegistryModelId) {
                keyMessage = "已是当前模型"
            } else if (modelAvailable(existing)) {
                onActivateRegistryModel(existing.id)
                keyMessage = "已切换模型：$code"
            } else {
                keyMessage = "该模型暂不可用（缺少可用 Key 或已停用），请去高级设置检查"
            }
            return
        }
        val model = ModelDefinition(
            id = UUID.randomUUID().toString(),
            providerId = providerId,
            name = code,
            modelCode = code,
            apiKeyIds = keysWithSecrets.map { it.id }
        )
        onSaveRegistryModel(model)
        onActivateRegistryModel(model.id)
        keyMessage = "已添加并切换模型：$code"
    }

    fun modelStatus(code: String): String {
        val existing = registry.models.firstOrNull { it.providerId == providerId && it.modelCode == code }
        return when {
            code == activeModelCode -> "当前使用"
            existing == null -> "点按添加并启用"
            modelAvailable(existing) -> "可用"
            else -> "不可用"
        }
    }

    // 建议模型优先（预置服务商）；没有建议模型的服务商列它已有的模型；都没有就去高级设置加。
    val suggested = preset?.suggestedModels.orEmpty()
    val modelCodes: List<String> = when {
        suggested.isNotEmpty() -> suggested
        else -> registry.models.filter { it.providerId == providerId }.map { it.modelCode }.distinct()
    }
    // 用量取真数据：该服务商名下旧版配置的累计成功请求数之和，不编百分比。
    val providerRequests = profiles
        .filter { ModelRegistryCodec.legacyProviderId(it.baseUrl) == providerId }
        .sumOf { usage[it.id]?.requests ?: 0 }

    Column(Modifier.fillMaxSize().background(Card2)) {
        Column(
            Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回语言模型", color = Mint) }
            Text(
                provider.name,
                color = Ink,
                style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 2.dp)
            )
            Text(
                preset?.description ?: provider.baseUrl,
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(start = 2.dp)
            )
            Text("服务地址", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Text(
                    provider.baseUrl,
                    color = Ink,
                    style = NestroTypeScale.body,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.5.dp)
                )
            }
            Text("API Key", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            KeyBoxRow(
                maskedKey = maskApiKey(activeSecret),
                stateText = if (activeSecret.isNotBlank()) "已保存" else "未配置",
                onClick = {
                    if (!editingKey) {
                        keyLabelDraft = activeKey?.label ?: "默认 Key"
                        keyDraft = ""
                        keyMessage = ""
                    }
                    editingKey = !editingKey
                }
            )
            if (editingKey) {
                ModelGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            keyLabelDraft,
                            { keyLabelDraft = it.take(60) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Key 名称") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            keyDraft,
                            { keyDraft = it.take(4096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("API Key 密钥") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true
                        )
                        Text("密钥只进加密存储，不进备份。", color = Muted, style = NestroTypeScale.secondary)
                    }
                }
            }
            Text("模型", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                modelCodes.forEachIndexed { index, code ->
                    if (index > 0) HorizontalDivider(color = Line)
                    Surface(
                        onClick = { selectModel(code) },
                        color = Card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            RadioCircle(selected = code == activeModelCode)
                            Text(
                                code,
                                color = Ink,
                                style = NestroTypeScale.body,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                modelStatus(code),
                                color = if (code == activeModelCode) Ink else Muted,
                                style = NestroTypeScale.secondary
                            )
                        }
                    }
                }
                if (modelCodes.isEmpty()) {
                    Text(
                        "还没有模型，先在高级设置里添加。",
                        color = Muted,
                        style = NestroTypeScale.secondary,
                        modifier = Modifier.padding(vertical = 14.5.dp)
                    )
                }
            }
            Text("用量", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 14.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Text("累计成功请求", color = Ink, style = NestroTypeScale.body, modifier = Modifier.weight(1f))
                    Text("$providerRequests 次", color = Muted, style = NestroTypeScale.secondary)
                }
            }
            Text("测试", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("点一下就知道通不通；只发一句最小对话请求。", color = Muted, style = NestroTypeScale.secondary)
                    OutlinedButton(
                        onClick = {
                            if (activeSecret.isBlank()) {
                                testResult = "请先保存 API Key，再测试"
                                return@OutlinedButton
                            }
                            val candidate = ModelConfig(
                                provider.baseUrl,
                                activeModelCode ?: suggested.firstOrNull().orEmpty(),
                                activeSecret
                            )
                            if (candidate.model.isBlank()) {
                                testResult = "请先选一个模型，再测试"
                                return@OutlinedButton
                            }
                            testing = true
                            testResult = "测试中…"
                            scope.launch {
                                testResult = runCatching { onTestConnection(candidate) }
                                    .fold({ it }, { ModelConnectionService.humanizeTestError(it) })
                                testing = false
                            }
                        },
                        enabled = !testing,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (testing) "测试中…" else "测试连接") }
                    if (testResult.isNotBlank()) {
                        Text(
                            testResult,
                            color = if (testResult.startsWith("连接成功")) Mint else ColorStop,
                            style = NestroTypeScale.secondary
                        )
                    }
                }
            }
            Text("高级设置", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            ModelGroupCard {
                ModelIconRow(
                    icon = Icons.Outlined.Settings,
                    title = "高级设置",
                    value = "推理 / 备用模型",
                    onClick = onOpenAdvanced
                )
            }
            if (keyMessage.isNotBlank()) {
                Text(keyMessage, color = Mint, style = NestroTypeScale.secondary, modifier = Modifier.padding(start = 2.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
        KeyPageBottomBar(
            onSave = { saveKey() },
            deleteLabel = "删除此服务商",
            onDelete = { confirmDelete = true }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除服务商？") },
            text = { Text("将同时删除该服务商下的模型和 API Key。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDeleteProvider(providerId)
                    onBack()
                }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 第三轮第 5 项（效果图 15/16）：语音服务 Key 页，与语言服务商 Key 页同款式。
 * 字段接现有语音配置的真实存储（SpeechProviderConfigStore / SpeechProviderConfig）：
 * 服务地址＋API Key＋实时/识别/合成模型＋音色。Key 用 Android Keystore 加密保存，页内只显示掩码。
 * 完整的朗读/录音/实时通话页仍在资料页「电话」行进，这里只管服务配置。
 */
@Composable
private fun VoiceProviderKeyPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val providerStore = remember(context) { SpeechProviderConfigStore(context) }
    val saved = remember(context) { providerStore.read() }
    var baseUrl by remember { mutableStateOf(saved?.baseUrl.orEmpty()) }
    var realtimeModel by remember { mutableStateOf(saved?.model.orEmpty()) }
    var inputModel by remember { mutableStateOf(saved?.inputModel.orEmpty()) }
    var outputModel by remember { mutableStateOf(saved?.outputModel.orEmpty()) }
    var voice by remember { mutableStateOf(saved?.voice.orEmpty()) }
    var editingKey by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf("") }
    var savedKey by remember { mutableStateOf(saved?.apiKey.orEmpty()) }
    var configured by remember { mutableStateOf(saved != null) }
    var message by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    fun saveVoiceConfig() {
        val existingKey = if (apiKeyDraft.isBlank()) savedKey else apiKeyDraft.trim()
        if (!baseUrl.trim().startsWith("https://", true)) {
            message = "服务地址必须使用 HTTPS"
            return
        }
        if (existingKey.isBlank()) {
            message = "请先填写 API Key"
            return
        }
        if (inputModel.isBlank() || outputModel.isBlank()) {
            message = "请填写语音识别与合成模型"
            return
        }
        runCatching {
            providerStore.save(
                SpeechProviderConfig(
                    providerId = "openai-compatible",
                    baseUrl = baseUrl.trim().trimEnd('/'),
                    apiKey = existingKey,
                    model = realtimeModel.trim(),
                    voice = voice.ifBlank { null },
                    inputModel = inputModel.trim(),
                    outputModel = outputModel.trim()
                )
            )
        }.onSuccess {
            savedKey = existingKey
            apiKeyDraft = ""
            editingKey = false
            configured = true
            message = "语音服务配置已加密保存"
        }.onFailure {
            message = "保存失败：" + (it.message ?: "配置无效")
        }
    }

    val scrollState = rememberPreservedScrollState("models:voice")

    Column(Modifier.fillMaxSize().background(Card2)) {
        Column(
            Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回语音模型", color = Mint) }
            Text(
                "语音服务",
                color = Ink,
                style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 2.dp)
            )
            Text(
                "只有你主动启动远程录音、远程朗读或实时语音时，音频/文本才会发送到下方配置的 HTTPS 服务商。API Key 使用 Android Keystore 加密保存。",
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(start = 2.dp)
            )
            Text("API Key", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            KeyBoxRow(
                maskedKey = maskApiKey(savedKey),
                stateText = if (configured) "已保存" else "未配置",
                onClick = {
                    if (!editingKey) {
                        apiKeyDraft = ""
                        message = ""
                    }
                    editingKey = !editingKey
                }
            )
            if (editingKey) {
                ModelGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            apiKeyDraft,
                            { apiKeyDraft = it.take(4096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (configured) "API Key（留空则保留已保存密钥）" else "API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true
                        )
                        Text("密钥只进加密存储，不进备份。", color = Muted, style = NestroTypeScale.secondary)
                    }
                }
            }
            Text("服务地址", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            OutlinedTextField(
                baseUrl,
                { baseUrl = it.take(300) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("服务地址（HTTPS）") },
                singleLine = true
            )
            Text("模型", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            OutlinedTextField(
                realtimeModel,
                { realtimeModel = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("实时语音模型") },
                singleLine = true
            )
            OutlinedTextField(
                inputModel,
                { inputModel = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("语音识别模型") },
                singleLine = true
            )
            OutlinedTextField(
                outputModel,
                { outputModel = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("语音合成模型") },
                singleLine = true
            )
            Text("音色", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            OutlinedTextField(
                voice,
                { voice = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("音色 ID") },
                singleLine = true
            )
            if (message.isNotBlank()) {
                Text(message, color = Mint, style = NestroTypeScale.secondary, modifier = Modifier.padding(start = 2.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
        KeyPageBottomBar(
            onSave = { saveVoiceConfig() },
            deleteLabel = "删除语音服务",
            onDelete = { confirmDelete = true }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除语音服务？") },
            text = { Text("将删除已保存的语音服务配置与 API Key。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    runCatching { providerStore.delete() }.onSuccess {
                        configured = false
                        savedKey = ""
                        apiKeyDraft = ""
                        baseUrl = ""
                        realtimeModel = ""
                        inputModel = ""
                        outputModel = ""
                        voice = ""
                        message = "语音服务配置已删除"
                    }.onFailure {
                        message = "删除失败：" + (it.message ?: "未知错误")
                    }
                }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 第三轮第 5 项（效果图 15/16）：视频服务 Key 页，与语言服务商 Key 页同款式。
 * 字段接现有媒体配置的真实存储（MediaProviderConfigStore / MediaProviderConfig）：
 * 服务地址＋API Key＋视频生成模型 ID＋任务提交/状态路径；其余媒体字段沿用已存配置，不动。
 * 保存后在 MediaIntelligenceRegistry 注册并启用（与媒体编辑页的保存路径一致）。
 * 注意：媒体配置是聊天/转写/生图/视频共用的同一份服务商配置，这里只改视频相关字段，
 * 删除入口仍留在媒体编辑页，不在这里删整份配置。
 */
@Composable
private fun VideoProviderKeyPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { MediaProviderConfigStore(context) }
    val saved = remember(context) { store.read() }
    var baseUrl by remember { mutableStateOf(saved?.baseUrl.orEmpty()) }
    var videoModel by remember { mutableStateOf(saved?.videoGenerationModel.orEmpty()) }
    var videoSubmitPath by remember { mutableStateOf(saved?.videoSubmitPath ?: "video/generations") }
    var videoStatusPath by remember { mutableStateOf(saved?.videoStatusPath ?: "video/generations/{job_id}") }
    var editingKey by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf("") }
    var savedKey by remember { mutableStateOf(saved?.apiKey.orEmpty()) }
    var configured by remember { mutableStateOf(saved != null && saved.videoGenerationModel.isNotBlank()) }
    var message by remember { mutableStateOf("") }

    fun saveVideoConfig() {
        val existingKey = if (apiKeyDraft.isBlank()) savedKey else apiKeyDraft.trim()
        if (!baseUrl.trim().startsWith("https://", true)) {
            message = "服务地址必须使用 HTTPS"
            return
        }
        if (existingKey.isBlank()) {
            message = "请先填写 API Key"
            return
        }
        if (videoModel.isBlank()) {
            message = "请填写视频生成模型 ID"
            return
        }
        if (videoSubmitPath.isBlank() || videoStatusPath.isBlank() || !videoStatusPath.contains("{job_id}")) {
            message = "请填写任务提交路径与包含 {job_id} 的状态路径"
            return
        }
        val config = (saved ?: MediaProviderConfig(
            providerId = "openai-compatible-media",
            displayName = "自定义多模态服务",
            baseUrl = "",
            apiKey = ""
        )).copy(
            baseUrl = baseUrl.trim().trimEnd('/'),
            apiKey = existingKey,
            videoGenerationModel = videoModel.trim(),
            videoSubmitPath = videoSubmitPath.trim(),
            videoStatusPath = videoStatusPath.trim()
        )
        runCatching {
            store.save(config)
            store.activate(config.providerId)
            MediaIntelligenceRegistry.register(OpenAiCompatibleMediaIntelligenceProvider(config))
            MediaIntelligenceRegistry.activate(config.providerId)
        }.onSuccess {
            savedKey = existingKey
            apiKeyDraft = ""
            editingKey = false
            configured = true
            message = "视频服务配置已加密保存"
        }.onFailure {
            message = "保存失败：" + (it.message ?: "配置无效")
        }
    }

    val scrollState = rememberPreservedScrollState("models:video")

    Column(Modifier.fillMaxSize().background(Card2)) {
        Column(
            Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回视频模型", color = Mint) }
            Text(
                "视频服务",
                color = Ink,
                style = NestroTypeScale.pageTitle.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 2.dp)
            )
            Text(
                "异步视频生成：提交任务后轮询状态，再下载成品。不同服务商的任务协议和字段名可能不同，请按服务商文档填写。",
                color = Muted,
                style = NestroTypeScale.secondary,
                modifier = Modifier.padding(start = 2.dp)
            )
            Text("API Key", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            KeyBoxRow(
                maskedKey = maskApiKey(savedKey),
                stateText = if (configured) "已保存" else "未配置",
                onClick = {
                    if (!editingKey) {
                        apiKeyDraft = ""
                        message = ""
                    }
                    editingKey = !editingKey
                }
            )
            if (editingKey) {
                ModelGroupCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            apiKeyDraft,
                            { apiKeyDraft = it.take(4096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (configured) "API Key（留空则保留已保存密钥）" else "API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true
                        )
                        Text("密钥只进加密存储，不进备份。", color = Muted, style = NestroTypeScale.secondary)
                    }
                }
            }
            Text("服务地址", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            OutlinedTextField(
                baseUrl,
                { baseUrl = it.take(2048) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("服务地址（HTTPS）") },
                singleLine = true
            )
            Text("视频模型", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            OutlinedTextField(
                videoModel,
                { videoModel = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("视频生成模型 ID") },
                singleLine = true
            )
            Text("任务路径", color = Muted, style = NestroTypeScale.groupLabel, modifier = Modifier.padding(start = 4.dp))
            OutlinedTextField(
                videoSubmitPath,
                { videoSubmitPath = it.take(160) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("任务提交路径") },
                singleLine = true
            )
            OutlinedTextField(
                videoStatusPath,
                { videoStatusPath = it.take(200) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("任务状态路径（必须包含 {job_id}）") },
                singleLine = true
            )
            if (message.isNotBlank()) {
                Text(message, color = Mint, style = NestroTypeScale.secondary, modifier = Modifier.padding(start = 2.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
        KeyPageBottomBar(onSave = { saveVideoConfig() })
    }
}
