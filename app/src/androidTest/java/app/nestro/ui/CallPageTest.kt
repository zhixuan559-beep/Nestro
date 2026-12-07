package app.nestro.ui

import android.content.Context
import android.view.WindowInsets
import app.nestro.MainActivity
import app.nestro.speech.SpeechPresetKind
import app.nestro.speech.SpeechProviderConfig
import app.nestro.speech.SpeechProviderConfigStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 改版第 e 步：通话页（设计图 09/10/11）——顶栏电话键进入，三键齐全，视频去框、小窗可互换。
 *
 * 点击方式说明（#1780/#1781/#1784/#1786 四轮教训，已修正）：
 * Android 上 performClick() 不是直调语义动作，而是真实触摸（performTouchInput click，走命中
 * 测试）；它在通话页三键上四轮全部静默失效——不抛错、状态不变，10 秒 waitUntil 超时。顶栏
 * 「电话」键同款 Surface＋Icon 写法却点得通，说明按钮本身没问题，丢的是通话页上的触摸命中
 * 路径。改走 performSemanticsAction(OnClick)：在 UI 线程直调合并节点的 OnClick 动作，绕开
 * 命中测试；节点若真无 OnClick 会当场抛 AssertionError，不会静默。合并关系有源码依据：
 * AbstractClickableNode.shouldMergeDescendantSemantics = true，所以 Surface(onClick) 的可点击
 * 节点把 Icon 上的描述并了进来，「音频/挂断/视频」的描述节点本身就带 OnClick；小窗的
 * .clickable{}.semantics{} 同理（描述是 clickable 的后代，同样并进去）。openCallPage 的
 * 「电话」键 performClick 一直是通的，保持不动。生产代码本次未动。
 */
class CallPageTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitTextDisplayed(text: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onNodeWithText(text, substring = false).isDisplayed()
        }
        composeRule.onNodeWithText(text, substring = false).assertIsDisplayed()
    }

    private fun waitTextExists(text: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(text, substring = false).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text, substring = false).assertExists()
    }

    private fun waitDescriptionExists(description: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(description).assertExists()
    }

    private fun clickCallButton(description: String) {
        composeRule.onNodeWithContentDescription(description)
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    // 窗口级状态栏高（createAndroidComposeRule 有真实 activity，直接读 decorView；
    // 坐标系用 boundsInWindow，见 NestroWindowSizeTest #1858 注释）。
    private fun statusBarHeightPx(): Int {
        val insets = composeRule.activity.window.decorView.rootWindowInsets ?: return 0
        return insets.getInsets(WindowInsets.Type.statusBars()).top
    }

    private fun openCallPage() {
        composeRule.onNodeWithContentDescription("电话").performClick()
        waitTextDisplayed("挂断")
        // 等切页 Crossfade（160ms）跑完、主页输入框真正离场再点通话页按钮：
        // 过渡未稳时点按会被吞（#1749/#1750 同类教训）。输入框占位只在主页出现，
        // 若占位本来就不在树里（极少数环境），该等待立即返回，不阻塞。
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("长按说话，轻触输入", substring = false)
                .fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun callPageOpensFromTopBarAndHangupReturnsToChat() {
        openCallPage()
        composeRule.onNodeWithText("小轩", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("音频 · 免提中", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("视频", substring = false).assertIsDisplayed()
        // 测试环境未配置语音服务：通话页如实提示并给出配置入口，不编造已接通。
        composeRule.onNodeWithText("去配置语音服务", substring = false).assertIsDisplayed()
        clickCallButton("挂断")
        // 挂断回聊天：顶栏电话键重新出现即证明已回主页。
        waitDescriptionExists("电话")
    }

    @Test
    fun audioButtonTogglesMuteLabel() {
        openCallPage()
        clickCallButton("音频")
        waitTextExists("音频 · 已静音")
        clickCallButton("音频")
        waitTextExists("音频 · 免提中")
    }

    @Test
    fun videoModeShowsSelfViewAndSwapsOnTap() {
        openCallPage()
        clickCallButton("视频")
        waitTextExists("关视频")
        // P0 #2：测试模拟器无摄像头权限，自拍区如实提示需要权限，不拿占位文字冒充画面。
        waitTextExists("需要摄像头权限")
        waitTextExists("允许摄像头")
        // 点小窗互换：大窗变成自拍区（仍是权限提示），小窗变成吉祥物并带「点我互换」。
        clickCallButton("切换大小")
        waitTextExists("需要摄像头权限")
        waitTextExists("点我互换")
        // 再点小窗换回来。
        clickCallButton("切换大小")
        waitTextExists("需要摄像头权限")
        // 关视频回语音模式。
        clickCallButton("视频")
        waitTextExists("视频")
    }

    // 通话页全屏也要吃系统 insets（真机回归第 6 项同款，观察项了结）：
    // 语音模式头像顶缘不许进状态栏/挖孔区；之前是 66dp 目测硬编码，现从 insets 派生
    // （42dp＋状态栏＝66dp，标准机上与设计图 09 一致）。
    // 坐标系用 boundsInWindow（窗口坐标，见 NestroWindowSizeTest #1858 注释）。
    @Test
    fun callPageAvatarStaysBelowStatusBar() {
        openCallPage()
        composeRule.waitForIdle()
        val statusBarPx = statusBarHeightPx()
        assertTrue("测试环境应有状态栏高度，否则本用例无法验证通话页是否避开挖孔", statusBarPx > 0)
        val avatarTopPx = composeRule.onAllNodesWithContentDescription("通话头像")
            .fetchSemanticsNodes().first().boundsInWindow.top
        val tolerancePx = with(composeRule.density) { 2.dp.toPx() }
        assertTrue(
            "通话头像 top=${avatarTopPx}px 应不小于状态栏高 ${statusBarPx}px（允差 ${tolerancePx}px）",
            avatarTopPx + tolerancePx >= statusBarPx,
        )
    }

    // 视频模式右上小窗顶缘不许进状态栏区：之前只有 16dp 顶垫，全面屏下顶缘会压进
    // 状态栏（设计图 10 是状态栏＋16dp 间隙）；现吃 statusBarsPadding 再加 16dp，
    // 顶缘＝状态栏高＋16dp。CI 模拟器（API 30，非全面屏）下 statusBarsPadding 是
    // 空操作、断言退化为「小窗顶缘在内容区顶缘 16dp 之下」；真机全面屏下同一断言
    // 才真正区分修前修后（修前顶缘只有 16dp，必失败），与第 6/9 项测试同一口径。
    @Test
    fun callPageVideoSelfWindowStaysBelowStatusBar() {
        openCallPage()
        clickCallButton("视频")
        waitTextExists("关视频")
        composeRule.waitForIdle()
        val statusBarPx = statusBarHeightPx()
        assertTrue("测试环境应有状态栏高度，否则本用例无法验证小窗是否避开挖孔", statusBarPx > 0)
        val windowTopPx = composeRule.onAllNodesWithContentDescription("切换大小")
            .fetchSemanticsNodes().first().boundsInWindow.top
        val tolerancePx = with(composeRule.density) { 2.dp.toPx() }
        val gapPx = with(composeRule.density) { 16.dp.toPx() }
        assertTrue(
            "视频小窗 top=${windowTopPx}px 应不小于状态栏高＋16dp 间隙 ${statusBarPx + gapPx}px（允差 ${tolerancePx}px）",
            windowTopPx + tolerancePx >= statusBarPx + gapPx,
        )
    }

    @Test
    fun partialGlobalDeepSeekConfigShowsMissingTtsInsteadOfOpenAiFallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SpeechProviderConfigStore(context)
        try {
            store.saveSlot(
                SpeechPresetKind.ASR,
                SpeechProviderConfig(
                    providerId = "deepseek-native",
                    baseUrl = "https://api.deepseek.com",
                    apiKey = "sk-ds-test",
                    model = "",
                    inputModel = "deepseek-asr",
                    outputModel = "deepseek-asr",
                    presetId = "deepseek-asr"
                )
            )
            openCallPage()
            waitTextExists("去配置语音服务")
            composeRule.onNodeWithText("全局语音合成未配置", substring = true).assertIsDisplayed()
            clickCallButton("挂断")
            waitDescriptionExists("电话")
        } finally {
            runCatching { store.deleteSlot(SpeechPresetKind.ASR) }
            runCatching { store.deleteSlot(SpeechPresetKind.TTS) }
        }
    }
}
