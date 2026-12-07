package app.nestro.ui

import app.nestro.MainActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SkillLibraryInteractionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun createsDisablesAndReEnablesALocalSkill() {
        composeRule.activity.getSharedPreferences("nestro_local", 0).edit().clear().commit()
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        // 第十轮第 3 项：技能在设置 › Agent 与能力 › 技能。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("设置", substring = false).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("设置", substring = false).performClick()
        // 先等设置页真正落位再点「技能」：抽屉关闭有 160ms 真实延时，
        // “连接与扩展”只在设置页出现，可作落位信号。
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithContentDescription("主助手对话").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("连接与扩展").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("技能", substring = false).performScrollTo().performClick()
        // #1749：performScrollTo() 本身要求节点已在语义树里；切页过渡未完成时节点还不存在，
        // 直接滚会抛“could not find any node”（:39）。先等节点出现，再滚、再等可见。
        // #1750：标题 10 秒未出现——切页点击偶发被吞（布局未稳时点中行间空隙），不是标题不存在；
        // 标题未出现且「技能」入口仍在时重点击，最多 3 次；三次都等不到才让后继断言报失败。
        var titleSeen = false
        var attempts = 0
        while (!titleSeen && attempts < 3) {
            attempts++
            titleSeen = runCatching {
                composeRule.waitUntil(timeoutMillis = 10_000) {
                    composeRule.onAllNodesWithText("本地技能库").fetchSemanticsNodes().isNotEmpty()
                }
                true
            }.getOrDefault(false)
            if (!titleSeen && composeRule.onAllNodesWithText("技能", substring = false).fetchSemanticsNodes().isNotEmpty()) {
                composeRule.onNodeWithText("技能", substring = false).performScrollTo().performClick()
            }
        }
        composeRule.onNodeWithText("本地技能库").performScrollTo()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            runCatching { composeRule.onNodeWithText("本地技能库").assertIsDisplayed() }.isSuccess
        }
        composeRule.onNodeWithText("本地技能库").assertIsDisplayed()
        // 第十一轮第 11 项：首开技能库就有开源模板默认技能，带来源标注、开箱可用。
        composeRule.onNodeWithText("小红书笔记").performScrollTo().assertIsDisplayed()
        // 同来源的默认技能有多条，来源行不唯一，取第一条断言（#2182）。
        composeRule.onAllNodesWithText("来源：改写自 langgptai/wonderful-prompts（MIT License）")[0].performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("＋ 创建技能").performScrollTo().performClick()
        composeRule.onNodeWithText("技能名称").performTextInput("交互测试技能")
        composeRule.onNodeWithText("工作指令").performTextInput("仅用于验证技能创建、停用和启用流程。")
        composeRule.onNodeWithText("保存").performClick()
        composeRule.onNodeWithText("交互测试技能").performScrollTo().assertIsDisplayed()

        // 技能库页每个已启用技能各带一个“停用”按钮（内置技能＋新建技能共 13 个），不能直接按文本点。
        // 新建技能是唯一带“删除”按钮的卡片（内置技能无删除，NestroApp.kt 技能卡内同一 Row），
        // 用同级“删除”锚定新建技能卡内的“停用”按钮；先滚到可见再点（新建卡片在列表末尾）。
        composeRule.onNode(hasText("停用").and(hasAnySibling(hasText("删除")))).performScrollTo().performClick()
        composeRule.onNodeWithText("已停用").assertIsDisplayed()
        // 第14轮项8：正常状态不播报，启用态不再显示“已启用”标签，只在停用时显示“已停用”。
        // 重新启用后“已停用”消失、13 个“停用”按钮齐全，即证明新建技能已回到启用态。
        composeRule.onNodeWithText("启用").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("已停用").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onAllNodesWithText("已停用").assertCountEquals(0)
        composeRule.onAllNodesWithText("停用").assertCountEquals(13)
    }
}
