package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * P0 #1 首开页（设计图 06）回归：清掉 prefs 后重进应用应先看到首开页，点「开始」后进主聊天。
 * 名字框默认「小轩」，本测试不改名：后续测试都认「小轩（主助手）」，改名会连带弄红它们。
 * 本类不做 @BeforeClass 预置（它要测的正是门控本身）；测完门控已完成、名已落盘，状态与其它测试一致。
 */
class FirstRunPageInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun firstRunOnboardingCompletesAndEntersChat() {
        // 不管此前测试留了什么状态：清掉 nestro_local、重建 Activity，回到全新安装的首开页。
        composeRule.activity.getSharedPreferences("nestro_local", 0)
            .edit().clear().commit()
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("先给你的助手起个名字").assertIsDisplayed()
        composeRule.onNodeWithText("开始").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
        // 门控标记与默认名已落盘。
        val prefs = composeRule.activity.getSharedPreferences("nestro_local", 0)
        assertTrue(prefs.getBoolean("first_run_done_v1", false))
        assertEquals("小轩", prefs.getString("assistant_display_name_v1", ""))
    }
}
