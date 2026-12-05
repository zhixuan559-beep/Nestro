package app.nestro.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.nestro.phone.PairingDeviceState
import org.junit.Rule
import org.junit.Test

class PhoneAgentPageMinimalTest {
    @get:Rule
    val composeRule = createComposeRule()

    /**
     * 第 7 轮：2026-12-05 真机回归——手机控制页堆满技术控件，普通用户根本不知道怎么弄。
     * 未配对初始状态下，页面只留「当前状态 + 一个授权按钮」（当前步的唯一主按钮），
     * 手动查端口、重连、快照、授权开关、通知开关、任务日志等技术控件一律不得出现在界面上。
     *
     * 第 8 轮：检测状态改走注入的假状态（不再依赖模拟器里开发者选项的真实开关，
     * 也不再读「点过按钮」的记忆）；全关状态仍是第 1 步唯一主按钮。
     */
    @Test(timeout = 120_000)
    fun unpairedPageShowsOnlyStatusAndOneAuthorizeButton() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeRule.setContent {
            PhoneAgentPage(context, {}, detectState = { PairingDeviceState() })
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("手机控制").assertIsDisplayed()
        composeRule.onNodeWithText("还没配对", substring = true).assertIsDisplayed()
        // 引导流第 1 步是此刻唯一的主按钮（精确匹配，只命中按钮，不命中步骤标题）。
        composeRule.onNodeWithText("打开开发者选项", substring = false).assertIsDisplayed()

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

    /**
     * 第 8 轮：2026-12-06 真机回归——开发者选项与无线调试明明已经开着，
     * 引导流却还把人跳去开发者选项页让「开启」。
     * 无线调试已开＋配对页正开着的状态下走引导流，全程不出现任何「去开启」
     * 开发者选项/无线调试的按钮，直接落到输配对码那步。
     */
    @Test(timeout = 120_000)
    fun wirelessDebuggingOnSkipsStraightToCodeEntry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeRule.setContent {
            PhoneAgentPage(
                context,
                {},
                detectState = {
                    PairingDeviceState(
                        developerOptionsEnabled = true,
                        wirelessDebuggingEnabled = true,
                        pairingPorts = listOf(12345),
                    )
                }
            )
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("手机控制").assertIsDisplayed()
        composeRule.onNodeWithText("还没配对", substring = true).assertIsDisplayed()
        // 直接落到第 3 步：配对码输入框在，两个「去开启」按钮一个都不在。
        composeRule.onNodeWithText("六位配对码").assertIsDisplayed()
        composeRule.onNodeWithText("配对并连接").assertIsDisplayed()
        composeRule.onAllNodesWithText("打开开发者选项", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("打开开发者选项去开无线调试", substring = false)
            .assertCountEquals(0)
    }
}
