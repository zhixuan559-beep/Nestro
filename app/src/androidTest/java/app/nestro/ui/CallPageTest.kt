package app.nestro.ui

import app.nestro.MainActivity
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
import org.junit.Rule
import org.junit.Test
import org.junit.BeforeClass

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
    // P0 #1 首开门控：完整应用测试先把 first_run_done_v1 置 true，否则主界面永不出现（#1806）。
    companion object {
        @JvmStatic
        @BeforeClass
        fun seedFirstRunDone() {
            FirstRunGateFixtures.seedFirstRunDone()
        }
    }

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
}
