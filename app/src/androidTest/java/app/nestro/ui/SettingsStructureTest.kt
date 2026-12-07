package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * 第十轮第 3 项：设置是唯一的全局总目录（八组，吸收工具目录 15 条与资料页搬出 12 行）；
 * MCP 页内三组（连接管理/工具授权与调用/记录与恢复），项目授权并入 MCP 页；
 * 工具目录页退役，全程不出现「工具与扩展」。
 */
class SettingsStructureTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun openSettings() {
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("设置", substring = false).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("设置", substring = false).performClick()
        // 等抽屉卸载再断言，免得点按被滑出的抽屉吞掉。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithContentDescription("主助手对话").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("连接与扩展", substring = false).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun settingsHasExpectedGroupsAndRemovesDeprecatedEntries() {
        openSettings()
        // 保留六组（模型/外观/关于与同名行共 2 个节点）。
        composeRule.onAllNodesWithText("模型", substring = false).assertCountEquals(2)
        listOf("连接与扩展", "Agent 与能力", "数据").forEach { group ->
            composeRule.onNodeWithText(group, substring = false).performScrollTo().assertIsDisplayed()
        }
        composeRule.onAllNodesWithText("外观", substring = false).assertCountEquals(2)
        composeRule.onAllNodesWithText("关于", substring = false).assertCountEquals(2)
        // 保留的管理入口都在位。
        listOf(
            "MCP", "插件", "能力与授权",
            "Agent 与群聊", "技能",
            "记忆与备份", "知识库", "生成的文件"
        ).forEach { row ->
            composeRule.onNodeWithText(row, substring = false).performScrollTo().assertIsDisplayed()
        }
        // 已删除的分组与手动入口全程不出现。
        listOf(
            "设备", "创作与开发",
            "自动化", "任务中心",
            "项目空间", "最近对话",
            "手机控制", "电脑（虚拟屏）", "电话与语音",
            "媒体工作区", "代码工作区", "Git 工作区",
            "工具与扩展", "已连接的服务", "虚拟形象", "连接你的应用"
        ).forEach { removed ->
            composeRule.onAllNodesWithText(removed, substring = false).assertCountEquals(0)
        }
    }

    @Test
    fun mcpRowOpensMcpCenterWithSimpleConnect() {
        openSettings()
        composeRule.onNodeWithText("MCP", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("MCP 工具中心", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        // 第14轮项7简易版：名称+地址一键连接，已添加服务与折叠高级区。
        composeRule.onNodeWithText("添加服务", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("名称", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("地址（URL）", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("一键连接", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("已添加的服务", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("高级", substring = false).performScrollTo().assertIsDisplayed()
        // 复杂配置默认折叠，不展开不出现。
        composeRule.onAllNodesWithText("最近调用记录", substring = true).assertCountEquals(0)
    }

    @Test
    fun capabilityPageNoLongerHostsMcpProjectGrants() {
        openSettings()
        composeRule.onNodeWithText("能力与授权", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("统一能力授权", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        // 项目授权段已搬走；能力目录/内置目录段已删，只留统一能力授权开关与审计。
        composeRule.onAllNodesWithText("MCP 工具项目授权", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("能力目录", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("内置目录", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("本地能力", substring = false).assertCountEquals(0)
        composeRule.onNodeWithText("项目授权与调用审计", substring = false)
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsPreservesScrollPositionAcrossSubPageRoundTrip() {
        openSettings()
        composeRule.onNodeWithText("生成的文件", substring = false).performScrollTo()
        composeRule.waitForIdle()
        val beforeTop = composeRule.onAllNodesWithText("生成的文件", substring = false)
            .fetchSemanticsNodes().first().boundsInWindow.top

        composeRule.onNodeWithText("生成的文件", substring = false).performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("连接与扩展", substring = false)
                .fetchSemanticsNodes().isEmpty()
        }

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("连接与扩展", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("生成的文件", substring = false).assertIsDisplayed()
        val afterTop = composeRule.onAllNodesWithText("生成的文件", substring = false)
            .fetchSemanticsNodes().first().boundsInWindow.top
        assertTrue(
            "从生成的文件返回设置后滚动位置未保留：beforeTop=$beforeTop afterTop=$afterTop",
            abs(beforeTop - afterTop) <= 4f
        )
    }
}
