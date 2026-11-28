package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

/**
 * 改版第 e 步：通话页（设计图 09/10/11）——顶栏电话键进入，三键齐全，视频去框、小窗可互换。
 *
 * 同步说明（#1780 教训）：切页有 160ms Crossfade、通话页有常驻波形动画与 1 秒计时器，
 * 点击后新节点可能已合成但尚未落位，直接 assertIsDisplayed 会报
 * "The component is not displayed!"（节点存在、未显示）。照仓内既有惯例
 *（SkillLibraryInteractionTest #1749/#1750）用 waitUntil 等节点真正可见后再硬断言；
 * isDisplayed() 在节点不存在时返回 false，可安全放进 waitUntil，状态真没变时
 * waitUntil 超时仍会让测试失败，不会掩盖真问题。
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

    private fun waitDescriptionDisplayed(description: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onNodeWithContentDescription(description).isDisplayed()
        }
        composeRule.onNodeWithContentDescription(description).assertIsDisplayed()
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
        // 挂断回聊天有 Crossfade 过渡，等顶栏电话键真正落位再断言。
        waitDescriptionDisplayed("电话")
    }

    @Test
    fun audioButtonTogglesMuteLabel() {
        openCallPage()
        composeRule.onNodeWithContentDescription("音频").performClick()
        waitTextDisplayed("音频 · 已静音")
        composeRule.onNodeWithContentDescription("音频").performClick()
        waitTextDisplayed("音频 · 免提中")
    }

    @Test
    fun videoModeShowsSelfViewAndSwapsOnTap() {
        openCallPage()
        composeRule.onNodeWithContentDescription("视频").performClick()
        waitTextDisplayed("关视频")
        waitTextDisplayed("你的画面")
        // 点小窗互换：大窗变成你的画面，小窗变成吉祥物并带「点我互换」。
        composeRule.onNodeWithContentDescription("切换大小").performClick()
        waitTextDisplayed("你的画面（已放大）")
        waitTextDisplayed("点我互换")
        // 再点小窗换回来。
        composeRule.onNodeWithContentDescription("切换大小").performClick()
        waitTextDisplayed("你的画面")
        // 关视频回语音模式。
        composeRule.onNodeWithContentDescription("视频").performClick()
        waitTextDisplayed("视频")
    }
}
