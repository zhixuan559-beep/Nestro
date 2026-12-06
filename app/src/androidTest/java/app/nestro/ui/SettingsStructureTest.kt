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
import org.junit.Rule
import org.junit.Test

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
    fun settingsHasEightGroupsAndEveryRowReachable() {
        openSettings()
        // 八个组标题都在（模型/外观/关于与同名行共 2 个节点）。
        composeRule.onAllNodesWithText("模型", substring = false).assertCountEquals(2)
        listOf("连接与扩展", "Agent 与能力", "数据", "设备", "创作与开发").forEach { group ->
            composeRule.onNodeWithText(group, substring = false).performScrollTo().assertIsDisplayed()
        }
        composeRule.onAllNodesWithText("外观", substring = false).assertCountEquals(2)
        composeRule.onAllNodesWithText("关于", substring = false).assertCountEquals(2)
        // 每组代表行都在位（原工具目录 15 条 + 资料页搬出项全部收进设置）。
        listOf(
            "双模型比较", "MCP", "插件", "能力与授权",
            "Agent 与群聊", "技能", "自动化", "任务中心",
            "记忆与备份", "知识库", "生成的文件", "项目空间", "最近对话",
            "手机控制", "电脑（虚拟屏）", "电话与语音",
            "媒体工作区", "代码工作区", "Git 工作区"
        ).forEach { row ->
            composeRule.onNodeWithText(row, substring = false).performScrollTo().assertIsDisplayed()
        }
        // 旧总目录与名实不符行全程不出现。
        composeRule.onAllNodesWithText("工具与扩展", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("已连接的服务", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("虚拟形象", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("连接你的应用", substring = false).assertCountEquals(0)
    }

    @Test
    fun mcpRowOpensMcpCenterWithThreeGroups() {
        openSettings()
        composeRule.onNodeWithText("MCP", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("MCP 工具中心", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        // 三组标题 + 原功能控件都在：添加服务、保存并发现、项目授权、调用记录。
        composeRule.onNodeWithText("连接管理", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("添加远程服务", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("保存并发现工具", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("工具授权与调用", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("全局授权", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("项目授权", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("记录与恢复", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("最近调用记录", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun capabilityPageNoLongerHostsMcpProjectGrants() {
        openSettings()
        composeRule.onNodeWithText("能力与授权", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("统一能力授权", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        // 项目授权段已搬走，只留指路；其余能力授权功能仍在。
        composeRule.onAllNodesWithText("MCP 工具项目授权", substring = false).assertCountEquals(0)
        composeRule.onNodeWithText("MCP 项目授权已移到 MCP › 工具授权与调用", substring = false)
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("能力目录", substring = false).performScrollTo().assertIsDisplayed()
    }
}
