package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

/**
 * 真机回归第 2 轮第 6 项：首次打开直接进主界面——不弹任何设置流程、不强制改名、不堵门。
 * 设计图 06 首开流程作废，首开门控逻辑已删净；主助手默认名「小轩」，改名入口在资料页。
 * 全新安装（清掉 prefs 后重进）应直接看到主聊天输入框，顶栏名字胶囊显示「小轩」，
 * 首开页标题「先给你的助手起个名字」全程不出现。
 */
class FirstOpenDirectToMainTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun freshInstallGoesStraightToMainChat() {
        // 不管此前测试留了什么状态：清掉 nestro_local、重建 Activity，回到全新安装。
        composeRule.activity.getSharedPreferences("nestro_local", 0)
            .edit().clear().commit()
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        // 启动恢复是异步的：等主聊天输入框真正出现再断言（沿用旧首开测试的 30 秒等待）。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
        // 首开页标题全程不出现。
        composeRule.onAllNodesWithText("先给你的助手起个名字").assertCountEquals(0)
        composeRule.onAllNodesWithText("开始").assertCountEquals(0)
        // 顶栏名字胶囊显示默认名「小轩」。
        composeRule.onNodeWithText("小轩").assertIsDisplayed()
    }
}
