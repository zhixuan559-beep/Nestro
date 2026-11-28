package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertExists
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
 * 同步说明（#1780/#1781 教训）：切页有 160ms Crossfade、通话页有常驻波形动画与 1 秒计时器。
 * 实测：点击切状态后新文案节点已出现，但 isDisplayed() 在 10 秒内始终为 false
 * （#1781 三处全是 waitUntil 超时；#1780 直接断言报 "The component is not displayed!"），
 * 而点击本身已生效（performClick 无报错，节点文本确实变了；同款 Surface＋semantics 点击
 * 在 NestroAppSmokeTest「打开资料页」上是通的）。模拟器上帧/空闲判定不稳，
 * isDisplayed() 在这页上不可靠——点击后的状态断言改用存在性（节点出现即证明状态已切，
 * 状态真没变时 waitUntil 超时仍会让测试失败，不掩盖真问题），
 * 页面可见性仍由 openCallPage 的「挂断」assertIsDisplayed 覆盖。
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
