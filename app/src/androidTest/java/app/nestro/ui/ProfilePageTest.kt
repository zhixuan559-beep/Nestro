package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test

/**
 * 第十轮第 3 项：资料页只剩单 Agent 项（形象/模型/工作方式三组），
 * 原 12 行全局/项目级全部搬进设置栏，资料页只留一个「设置」入口行；
 * 主助手与每个新建 Agent 的资料页同构，per-agent 设置互不影响。
 */
class ProfilePageTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun openMainProfile() {
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("该 Agent 的模型", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun profilePageOnlyListsSingleAgentRows() {
        openMainProfile()
        // 单 Agent 行都在：形象组、模型组、工作方式组。
        composeRule.onNodeWithText("形象", substring = false).assertIsDisplayed()
        // 第十一轮第 6 项：头像/吉祥物形象/吉祥物大小三行合并为一个入口。
        composeRule.onNodeWithText("头像与吉祥物", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("头像", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("吉祥物形象", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("吉祥物大小", substring = false).assertCountEquals(0)
        composeRule.onNodeWithText("该 Agent 的模型", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Temperature", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("最大输出 Token", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("角色与工作要求", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("简介", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("挂载技能", substring = false).performScrollTo().assertIsDisplayed()
        // 第十一轮第 7 项：主助手没有分组/启用语义，假功能行撤下。
        composeRule.onAllNodesWithText("分组", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("启用", substring = false).assertCountEquals(0)
        // 唯一全局入口行。
        composeRule.onAllNodesWithText("设置", substring = false).assertCountEquals(1)
        composeRule.onNodeWithText("设置", substring = false).performScrollTo().assertIsDisplayed()
        // 搬走的 12 行全局/项目级一行不剩（整行文案精确匹配）。
        listOf(
            "模型与用量", "Agent", "技能", "应用", "电话", "电脑（虚拟屏）",
            "自动化", "记忆", "它生成的文件", "自动备份", "最近对话", "项目空间"
        ).forEach { moved ->
            composeRule.onAllNodesWithText(moved, substring = false).assertCountEquals(0)
        }
    }

    @Test
    fun memoryAndBackupReachableFromSettings() {
        // 记忆/自动备份改从设置进：资料页「设置」行 → 设置 › 数据 › 记忆与备份。
        openMainProfile()
        composeRule.onNodeWithText("设置", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("连接与扩展", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("记忆与备份", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("本地数据备份", substring = false).assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("自动备份", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("查看它记住了什么", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("指令设定", substring = false).assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("指令设定", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("聊天总结记忆", substring = false).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun profileSettingsRowOpensSettingsPage() {
        openMainProfile()
        composeRule.onNodeWithText("设置", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("连接与扩展", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("MCP", substring = false).performScrollTo().assertIsDisplayed()
        // 名实不符的旧行与搬去资料页的虚拟形象都不在设置里。
        composeRule.onAllNodesWithText("已连接的服务", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("虚拟形象", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("工具与扩展", substring = false).assertCountEquals(0)
    }

    @Test
    fun renameAssistantFromProfilePage() {
        openMainProfile()
        // 改名入口在头卡——点头卡上的名字（「小轩」在资料页树里只出现一次）。
        composeRule.onNodeWithText("小轩", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("给主助手改名", substring = false).assertIsDisplayed()
        composeRule.onNodeWithTag("rename-field").performTextClearance()
        composeRule.onNodeWithTag("rename-field").performTextInput("阿轩")
        composeRule.onNodeWithText("保存", substring = false).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("阿轩", substring = false).assertCountEquals(1)
        composeRule.onAllNodesWithText("小轩", substring = false).assertCountEquals(0)
    }

    @Test
    fun createdAgentProfileIsIsomorphicAndIsolated() {
        // 新建 Agent 落到它自己的资料页，与主助手同一组行；改它的吉祥物大小不影响主助手。
        val agentName = "结构测试" + (System.currentTimeMillis() % 100_000)
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithContentDescription("新建").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("新建").performClick()
        composeRule.onNodeWithText("创建 Agent", substring = false).performClick()
        composeRule.onNodeWithText("Agent 名称", substring = false).performTextInput(agentName)
        composeRule.onNodeWithText("Agent 角色与工作要求", substring = false)
            .performTextInput("你是一位严谨的测试助手。")
        composeRule.onNodeWithText("保存 Agent", substring = false).performClick()
        // 落到该 Agent 资料页：头卡是它，单 Agent 行齐全。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText(agentName, substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        }
        // 第十一轮第 6 项：头像/吉祥物形象/吉祥物大小三行合并为一个入口。
        composeRule.onNodeWithText("头像与吉祥物", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("头像", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("吉祥物形象", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("吉祥物大小", substring = false).assertCountEquals(0)
        composeRule.onNodeWithText("该 Agent 的模型", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("分组", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("挂载技能", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("启用", substring = false).performScrollTo().assertIsDisplayed()
        // 点合并入口，同页把大小改成「大」，形象选项也在同一弹窗里。
        composeRule.onNodeWithText("头像与吉祥物", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("卡皮巴拉", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("大", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("完成", substring = false).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("卡皮巴拉 · 大", substring = false).performScrollTo().assertIsDisplayed()
        // 回主界面进主助手资料页：主助手大小仍是默认「中」，per-agent 隔离成立。
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithContentDescription("打开资料页").fetchSemanticsNodes().isNotEmpty()
        }
        openMainProfile()
        composeRule.onNodeWithText("头像与吉祥物", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("卡皮巴拉 · 大", substring = false).assertCountEquals(0)
    }

    @Test
    fun autoBackupSwitchLivesInSettingsAndToggles() {
        // 自动备份是软件级的，开关在设置 › 数据 › 记忆与备份。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("设置", substring = false).performClick()
        // 等抽屉内容彻底卸载再点（点得太快会被滑出的抽屉吞掉）。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithContentDescription("主助手对话").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("记忆与备份", substring = false).performScrollTo().performClick()
        repeat(3) {
            val shown = runCatching {
                composeRule.waitUntil(timeoutMillis = 10_000) {
                    composeRule.onAllNodesWithText("自动备份", substring = false).fetchSemanticsNodes().isNotEmpty()
                }
                true
            }.getOrDefault(false)
            if (shown) return@repeat
            if (composeRule.onAllNodesWithText("记忆与备份", substring = false).fetchSemanticsNodes().isNotEmpty()) {
                composeRule.onNodeWithText("记忆与备份", substring = false).performScrollTo().performClick()
            }
        }
        composeRule.onNodeWithText("本地数据备份", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("自动备份", substring = false).performScrollTo().assertIsDisplayed()
        val switch = composeRule.onNodeWithContentDescription("自动备份开关")
        switch.assertIsOn()
        switch.performClick()
        switch.assertIsOff()
        switch.performClick()
        switch.assertIsOn()
    }
}
