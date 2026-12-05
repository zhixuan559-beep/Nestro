package app.nestro.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test

class PhoneAgentPageMinimalTest {
    @get:Rule
    val composeRule = createComposeRule()

    /**
     * 第 7 轮：2026-12-05 真机回归——手机控制页堆满技术控件，普通用户根本不知道怎么弄。
     * 未配对初始状态下，页面只留「当前状态 + 一个授权按钮」（当前步的唯一主按钮），
     * 手动查端口、重连、快照、授权开关、通知开关、任务日志等技术控件一律不得出现在界面上。
     */
    @Test(timeout = 120_000)
    fun unpairedPageShowsOnlyStatusAndOneAuthorizeButton() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("nestro_local", Context.MODE_PRIVATE).edit()
            .remove("phone_pairing_dev_options_opened").apply()
        composeRule.setContent { PhoneAgentPage(context) {} }

        composeRule.onNodeWithText("手机控制").assertIsDisplayed()
        composeRule.onNodeWithText("还没配对", substring = true).assertIsDisplayed()
        // 引导流第 1 步是此刻唯一的主按钮。
        composeRule.onNodeWithText("打开开发者选项").assertIsDisplayed()

        // 技术控件一律不得渲染（substring 命中即算泄漏）。
        val forbidden = listOf(
            "查找配对端口",
            "配对端口",
            "重连已配对助手",
            "授予单次操作",
            "本次授权",
            "任务记录",
            "读取当前界面",
            "撤销",
            "停止当前任务",
            "创建隔离虚拟屏",
            "使用隔离屏",
            "关闭隔离屏"
        )
        forbidden.forEach { text ->
            composeRule.onAllNodesWithText(text, substring = true).assertCountEquals(0)
        }
    }
}
