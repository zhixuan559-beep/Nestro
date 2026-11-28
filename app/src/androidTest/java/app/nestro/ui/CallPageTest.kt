package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

/**
 * 改版第 e 步：通话页（设计图 09/10/11）——顶栏电话键进入，三键齐全，视频去框、小窗可互换。
 *
 * 同步说明（#1780/#1781/#1784 三轮教训，已修正）：
 * 点击切状态后新文案节点 10 秒内始终没出现——不是 isDisplayed() 不可靠，而是点击本身没生效。
 * 两处原因：① CallButton 的 contentDescription 之前挂在 Surface 自身 modifier 上，是 clickable
 * 外面一个没有 onClick 的独立节点，经该描述点按落不到按钮上（生产侧已改：描述改挂 Icon，由
 * clickable 并进可点击节点，与顶栏电话键同款）；② openCallPage 以前只等「挂断」出现就返回，
 * 那时 160ms Crossfade 还没跑完，过渡未稳时点按会被吞（#1749/#1750 同类教训），现在等主页
 * 输入框占位离场（切页落位）后再点。点击后的状态断言仍用存在性（节点出现即证明状态已切，
 * 状态真没变时 waitUntil 超时仍会让测试失败，不掩盖真问题），页面可见性仍由 openCallPage
 * 的「挂断」assertIsDisplayed 覆盖。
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
        composeRule.onNodeWithContentDescription("挂断").performClick()
        // 挂断回聊天：顶栏电话键重新出现即证明已回主页。
        waitDescriptionExists("电话")
    }

    @Test
    fun audioButtonTogglesMuteLabel() {
        openCallPage()
        composeRule.onNodeWithContentDescription("音频").performClick()
        waitTextExists("音频 · 已静音")
        composeRule.onNodeWithContentDescription("音频").performClick()
        waitTextExists("音频 · 免提中")
    }

    @Test
    fun videoModeShowsSelfViewAndSwapsOnTap() {
        openCallPage()
        composeRule.onNodeWithContentDescription("视频").performClick()
        waitTextExists("关视频")
        waitTextExists("你的画面")
        // 点小窗互换：大窗变成你的画面，小窗变成吉祥物并带「点我互换」。
        composeRule.onNodeWithContentDescription("切换大小").performClick()
        waitTextExists("你的画面（已放大）")
        waitTextExists("点我互换")
        // 再点小窗换回来。
        composeRule.onNodeWithContentDescription("切换大小").performClick()
        waitTextExists("你的画面")
        // 关视频回语音模式。
        composeRule.onNodeWithContentDescription("视频").performClick()
        waitTextExists("视频")
    }
}
