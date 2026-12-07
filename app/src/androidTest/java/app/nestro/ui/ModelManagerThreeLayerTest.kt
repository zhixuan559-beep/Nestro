package app.nestro.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.nestro.data.ModelConfig
import app.nestro.media.MediaProviderConfig
import app.nestro.media.ImageProviderConfig
import app.nestro.media.ImageProviderConfigStore
import app.nestro.media.MediaProviderConfigStore
import app.nestro.media.VideoProviderAdapter
import app.nestro.media.VideoProviderPresetCatalog
import app.nestro.model.ModelApiKey
import app.nestro.model.ModelDefinition
import app.nestro.model.ModelProvider
import app.nestro.model.ModelProviderPresetCatalog
import app.nestro.model.ModelRegistry
import app.nestro.speech.SpeechPresetKind
import app.nestro.speech.SpeechProviderConfig
import app.nestro.speech.SpeechProviderConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 第八轮第 2 项＋第十轮第 2 项：模型配置三层结构
 * （设置 → 模型 → 语言/语音/视频/图片分类 → 预置厂家 Key 页），
 * 选厂家只填 Key；每个配置下面都有测试入口。语音/图片测试是真实最小请求，
 * 仪器化里只断言入口与文案、不真发（无真 Key）；视频探针用假实现验路径。
 */
class ModelManagerThreeLayerTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun registryWithLanguagePresets(): ModelRegistry {
        val providers = ModelProviderPresetCatalog.all.map { preset ->
            ModelProvider(
                id = "preset-provider-${preset.id}",
                name = preset.displayName,
                baseUrl = preset.baseUrl,
                presetId = preset.id,
                protocol = preset.protocol
            )
        }
        return ModelRegistry(
            providers = providers,
            apiKeys = listOf(ModelApiKey("key-deepseek", "preset-provider-deepseek", "默认 Key")),
            models = listOf(
                ModelDefinition(
                    id = "model-deepseek",
                    providerId = "preset-provider-deepseek",
                    name = "deepseek-v4-flash",
                    modelCode = "deepseek-v4-flash",
                    apiKeyIds = listOf("key-deepseek")
                )
            )
        )
    }

    private fun setContent(
        onTestConnection: suspend (ModelConfig) -> String = { "连接成功：模型已返回内容。" },
        onTestEndpoint: suspend (baseUrl: String, apiKey: String, path: String, headers: Map<String, String>) -> String = { _, _, _, _ -> "连接成功" }
    ) {
        composeRule.setContent {
            ModelManager(
                profiles = emptyList(),
                activeProfileId = "",
                selectableProfileIds = emptySet(),
                activeConfig = ModelConfig("", "", ""),
                usage = emptyMap(),
                failoverEnabled = false,
                onFailoverChange = {},
                loadKey = { "" },
                onActivate = {},
                onSave = { _, _, _ -> },
                onDelete = {},
                onDeleteKey = {},
                registry = registryWithLanguagePresets(),
                activeRegistryModelId = "model-deepseek",
                loadApiKey = { id -> if (id == "key-deepseek") "sk-test-deepseek" else "" },
                onSaveProvider = {},
                onDeleteProvider = {},
                onSaveApiKey = { _, _ -> },
                onSaveRegistryModel = {},
                onDeleteRegistryApiKey = {},
                onDeleteRegistryModel = {},
                onActivateRegistryModel = {},
                onTestConnection = onTestConnection,
                onTestEndpoint = onTestEndpoint,
                onDiscoverModels = { _, _ -> emptyList() },
                onBack = {}
            )
        }
        composeRule.waitForIdle()
    }

    @Test(timeout = 120_000)
    fun firstLayerShowsFourCategoriesNotPresetRows() {
        setContent()
        composeRule.onNodeWithText("语言模型").assertIsDisplayed()
        composeRule.onNodeWithText("语音模型").assertIsDisplayed()
        composeRule.onNodeWithText("视频模型").assertIsDisplayed()
        composeRule.onNodeWithText("图片模型").assertIsDisplayed()
        composeRule.onNodeWithText("自定义服务商").assertIsDisplayed()
        // 预置厂家名只在第三层出现，第一层不许直接堆出来。
        composeRule.onAllNodesWithText("DeepSeek").assertCountEquals(0)
        composeRule.onAllNodesWithText("语音服务").assertCountEquals(0)
        composeRule.onAllNodesWithText("视频服务").assertCountEquals(0)
    }

    @Test(timeout = 120_000)
    fun languageFlowShowsPrefilledAddressAndWorkingTest() {
        var testedCandidate: ModelConfig? = null
        setContent(
            onTestConnection = { candidate ->
                testedCandidate = candidate
                "连接成功：模型已返回内容。"
            }
        )
        composeRule.onNodeWithText("语言模型").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("DeepSeek").assertIsDisplayed()
        composeRule.onNodeWithText("DeepSeek").performClick()
        composeRule.waitForIdle()
        // 预置地址只读展示，不许出现手填地址的输入框。
        composeRule.onNodeWithText("https://api.deepseek.com").assertIsDisplayed()
        composeRule.onAllNodesWithText("服务地址（HTTPS）").assertCountEquals(0)
        // 每个配置下面都有测试入口，点完给人话结果。
        // Key 页是整页滚动的 Column（Pixel 2 模拟器 731dp 高放不下）：「测试」卡在折叠线下，
        // 直接断言会报「not displayed」（#2095），先滚到可见再断言/点按。
        composeRule.onNodeWithText("测试连接").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("测试连接").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("连接成功", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // 结果文案在按钮下方的卡片里，点完才出现、落在折叠线下：先滚到可见再断言（#2098）。
        composeRule.onNodeWithText("连接成功", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals("https://api.deepseek.com", testedCandidate?.baseUrl)
        assertEquals("deepseek-v4-flash", testedCandidate?.model)
        assertEquals("sk-test-deepseek", testedCandidate?.apiKey)
    }

    @Test(timeout = 120_000)
    fun languageTestHumanizesRawErrorCodes() {
        setContent(
            onTestConnection = { throw IllegalStateException("HTTP 401: Incorrect API key provided") }
        )
        composeRule.onNodeWithText("语言模型").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("DeepSeek").performClick()
        composeRule.waitForIdle()
        // 「测试连接」在 Key 页折叠线下（见上一个用例注释）：先滚到可见再点，否则点按落空、
        // 结果出不来、waitUntil 10 秒超时（#2095）。
        composeRule.onNodeWithText("测试连接").performScrollTo().performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("Key 不对", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // 结果文案在按钮下方、点完才出现、落在折叠线下：先滚到可见再断言（#2098）。
        composeRule.onNodeWithText("Key 不对", substring = true).performScrollTo().assertIsDisplayed()
        // 结果文案里不许出现原始错误码与状态码。
        composeRule.onAllNodesWithText("401").assertCountEquals(0)
        composeRule.onAllNodesWithText("HTTP").assertCountEquals(0)
    }

    @Test(timeout = 120_000)
    fun voiceFlowShowsAsrAndTtsPresetsWithTestEntry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SpeechProviderConfigStore(context)
        try {
            store.saveSlot(
                SpeechPresetKind.ASR,
                SpeechProviderConfig(
                    providerId = "openai-compatible",
                    baseUrl = "https://api.openai.com/v1",
                    apiKey = "sk-test-asr",
                    model = "",
                    inputModel = "gpt-transcribe",
                    outputModel = "gpt-transcribe",
                    presetId = "openai-asr"
                )
            )
            setContent()
            composeRule.onNodeWithText("语音模型").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("语音识别").assertIsDisplayed()
            composeRule.onNodeWithText("语音合成").assertIsDisplayed()
            composeRule.onNodeWithText("OpenAI").assertIsDisplayed()
            composeRule.onNodeWithText("AssemblyAI").assertIsDisplayed()
            composeRule.onNodeWithText("OpenAI").performClick()
            composeRule.waitForIdle()
            // 预置地址与模型只读展示，不许出现手填地址的输入框。
            composeRule.onNodeWithText("https://api.openai.com/v1").assertIsDisplayed()
            composeRule.onNodeWithText("gpt-transcribe").assertIsDisplayed()
            composeRule.onAllNodesWithText("服务地址（HTTPS）").assertCountEquals(0)
            // 第十轮起语音测试是真实最小请求：只断言入口与文案，不真发（无真 Key）。
            composeRule.onNodeWithText("真实最小请求", substring = true).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("测试连接").performScrollTo().assertIsDisplayed()
            // 第九轮第 2 项：ASR/TTS 各 ≥3 家，新增厂家行都在列表里（每家在两组各一行）。
            // Key 页已滚到「测试连接」处，返回按钮在顶部已滚出屏：先滚回可见再点，
            // 否则点击落空、页面没回去（同 #2095/#2098 的教训，本用例 #2123 就是这么红的）。
            composeRule.onNodeWithText("‹ 返回语音模型").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("火山引擎 Ark").assertCountEquals(2)
            composeRule.onAllNodesWithText("阿里云百炼").assertCountEquals(2)
            composeRule.onAllNodesWithText("Groq").assertCountEquals(2)
            // 百炼 ASR 行：预存该预置的 Key，点进 Key 页，测试入口同样在。
            store.saveSlot(
                SpeechPresetKind.ASR,
                SpeechProviderConfig(
                    providerId = "dashscope-native",
                    baseUrl = "https://dashscope.aliyuncs.com",
                    apiKey = "sk-test-dashscope",
                    model = "",
                    inputModel = "qwen3-asr-flash",
                    outputModel = "qwen3-asr-flash",
                    presetId = "dashscope-asr"
                )
            )
            // 同上：先滚到可见再点，防列表行在折叠线下点按落空。
            composeRule.onAllNodesWithText("阿里云百炼")[0].performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("https://dashscope.aliyuncs.com").assertIsDisplayed()
            composeRule.onNodeWithText("qwen3-asr-flash").assertIsDisplayed()
            composeRule.onNodeWithText("测试连接").performScrollTo().assertIsDisplayed()
        } finally {
            runCatching { store.deleteSlot(SpeechPresetKind.ASR) }
            runCatching { store.deleteSlot(SpeechPresetKind.TTS) }
        }
    }

    /** 第十一轮第 1 项：语音配置页音色可选可存；无官方清单的火山不设下拉。 */
    @Test(timeout = 120_000)
    fun voicePresetKeyPageSelectsAndPersistsVoice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SpeechProviderConfigStore(context)
        try {
            store.saveSlot(
                SpeechPresetKind.TTS,
                SpeechProviderConfig(
                    providerId = "deepseek-native",
                    baseUrl = "https://api.deepseek.com",
                    apiKey = "test-key",
                    model = "",
                    voice = "stella",
                    inputModel = "deepseek-tts",
                    outputModel = "deepseek-tts",
                    presetId = "deepseek-tts"
                )
            )
            setContent()
            composeRule.onNodeWithText("语音模型").performClick()
            composeRule.waitForIdle()
            // DeepSeek 在识别/合成两组各一行，第二行是合成（TTS）。
            composeRule.onAllNodesWithText("DeepSeek")[1].performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("选择音色").performScrollTo().assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("tide（男声）").performScrollTo().performClick()
            composeRule.waitForIdle()
            // 已配置时换音色立即落盘。
            assertEquals("tide", store.readSlot(SpeechPresetKind.TTS)?.voice)
            composeRule.onNodeWithText("音色已保存", substring = true).performScrollTo().assertIsDisplayed()
            // 火山 Ark 无官方音色清单：不显示选择器。
            composeRule.onNodeWithText("‹ 返回语音模型").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("火山引擎 Ark")[1].performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("选择音色").assertCountEquals(0)
        } finally {
            runCatching { store.deleteSlot(SpeechPresetKind.TTS) }
        }
    }

    @Test(timeout = 120_000)
    fun videoFlowShowsPresetsWithTestEntry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = MediaProviderConfigStore(context)
        var probedPath: String? = null
        try {
            store.save(
                MediaProviderConfig(
                    providerId = "ark-seedance",
                    displayName = "火山引擎 Ark · 即梦 Seedance",
                    baseUrl = "https://ark.cn-beijing.volces.com/api/v3",
                    apiKey = "sk-test-video",
                    videoGenerationModel = "doubao-seedance-2-5-260628"
                )
            )
            store.activate("ark-seedance")
            setContent(
                onTestEndpoint = { _, _, path, _ ->
                    probedPath = path
                    "连接成功"
                }
            )
            composeRule.onNodeWithText("视频模型").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("火山引擎 Ark · 即梦 Seedance").assertIsDisplayed()
            composeRule.onNodeWithText("阿里云百炼 · 万相").assertIsDisplayed()
            // 第十轮补到 5 家：新厂家行都在（列表可滚，先滚到可见再断言）。
            composeRule.onNodeWithText("MiniMax · 海螺").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Runway").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("硅基流动（平台托管）· 万相").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("火山引擎 Ark · 即梦 Seedance").performScrollTo()
            composeRule.onNodeWithText("火山引擎 Ark · 即梦 Seedance").performClick()
            composeRule.waitForIdle()
            // 预置地址与模型只读展示，不许出现手填地址/路径的输入框。
            composeRule.onNodeWithText("https://ark.cn-beijing.volces.com/api/v3").assertIsDisplayed()
            composeRule.onNodeWithText("doubao-seedance-2-5-260628").assertIsDisplayed()
            composeRule.onAllNodesWithText("服务地址（HTTPS）").assertCountEquals(0)
            composeRule.onAllNodesWithText("任务提交路径").assertCountEquals(0)
            // 视频测试维持只读探针，文案如实说清只验 Key、不生成、不花钱。
            composeRule.onNodeWithText("只验 Key", substring = true).performScrollTo().assertIsDisplayed()
            // 「测试连接」在 Key 页折叠线下（见语言用例注释），先滚到可见再断言/点按。
            composeRule.onNodeWithText("测试连接").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("测试连接").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("连接成功", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            // 结果文案在按钮下方、点完才出现、落在折叠线下：先滚到可见再断言（#2098）。
            composeRule.onNodeWithText("连接成功", substring = true).performScrollTo().assertIsDisplayed()
            assertTrue(probedPath == VideoProviderPresetCatalog.probePath(VideoProviderAdapter.ARK_SEEDANCE))
        } finally {
            runCatching { store.delete("ark-seedance") }
        }
    }

    @Test(timeout = 120_000)
    fun imageFlowShowsPresetsWithTestEntryAndDoesNotEvictVideo() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val imageStore = ImageProviderConfigStore(context)
        val mediaStore = MediaProviderConfigStore(context)
        try {
            // 先配视频，再配图片：图片独立槽位不许把视频的已配置状态顶掉。
            mediaStore.save(
                MediaProviderConfig(
                    providerId = "ark-seedance",
                    displayName = "火山引擎 Ark · 即梦 Seedance",
                    baseUrl = "https://ark.cn-beijing.volces.com/api/v3",
                    apiKey = "test-key",
                    videoGenerationModel = "doubao-seedance-2-5-260628"
                )
            )
            mediaStore.activate("ark-seedance")
            imageStore.save(
                ImageProviderConfig(
                    presetId = "openai-image",
                    displayName = "OpenAI",
                    baseUrl = "https://api.openai.com/v1",
                    apiKey = "test-key",
                    model = "gpt-image-2.6-flare"
                )
            )
            assertEquals("ark-seedance", mediaStore.read()?.providerId)
            assertEquals("openai-image", imageStore.read()?.presetId)

            setContent()
            composeRule.onNodeWithText("图片模型").performClick()
            composeRule.waitForIdle()
            // 五家都在列表里（可滚，先滚到可见再断言）。
            composeRule.onNodeWithText("OpenAI").assertIsDisplayed()
            composeRule.onNodeWithText("火山引擎 Ark · 即梦 Seedream").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("阿里云百炼 · 万相").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Google Gemini · Nano Banana").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("硅基流动（平台托管）· FLUX").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("OpenAI").performScrollTo().performClick()
            composeRule.waitForIdle()
            // 预置地址与模型只读展示，只填 Key；测试入口真实生成小图（只断言入口与文案）。
            composeRule.onNodeWithText("https://api.openai.com/v1").assertIsDisplayed()
            composeRule.onNodeWithText("gpt-image-2.6-flare").assertIsDisplayed()
            composeRule.onAllNodesWithText("服务地址（HTTPS）").assertCountEquals(0)
            composeRule.onNodeWithText("真实生成一张小图", substring = true).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("测试连接").performScrollTo().assertIsDisplayed()
        } finally {
            runCatching { imageStore.delete() }
            runCatching { mediaStore.delete("ark-seedance") }
        }
    }
}
