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
 * 改版第 c 步：资料页（设计图 03）——顶栏名字胶囊进，各组齐全、行点得进。
 * 真机回归第 2 轮：资料页只放助手相关的行（模型与用量、Agent、技能、应用、电话、
 * 电脑、自动化、文件、最近对话、项目空间）；记忆、自动备份、设置是软件级的，全部归设置页，
 * 资料页里不许再出现；改名入口在资料页头卡（点名字）。
 * 第五轮 P2：单独的「名字」卡片已删（效果图 03 里没有），分组小标题（模型/内容/数据）已补回。
 */
class ProfilePageTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun profilePageListsAssistantSectionsAndNavigatesToExperts() {
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        // 资料页各组都在：模型与用量、Agent、技能、应用、电话、电脑、自动化、文件。
        // 第五轮 P2：单独的「名字」卡片已删（头卡就是名字入口），分组小标题模型/内容/数据在位。
        composeRule.onAllNodesWithText("名字", substring = false).assertCountEquals(0)
        composeRule.onNodeWithText("模型", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("模型与用量", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("内容", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("数据", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Agent", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("技能", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("应用", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("电话", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("电脑（虚拟屏）", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("自动化", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("它生成的文件", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("最近对话", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("项目空间", substring = false).performScrollTo().assertIsDisplayed()
        // 软件级的行不许再出现在资料页：记忆、自动备份、设置。
        composeRule.onAllNodesWithText("记忆", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("自动备份", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("设置", substring = false).assertCountEquals(0)
        // 点「Agent」行进 Agent 页。
        composeRule.onNodeWithText("Agent", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("Agent 与群聊", substring = false).assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("Agent 与群聊", substring = false).assertIsDisplayed()
    }

    @Test
    fun renameAssistantFromProfilePage() {
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        // 第五轮 P2：改名入口改到头卡——点头卡上的名字（「小轩」在资料页树里只出现一次）。
        composeRule.onNodeWithText("小轩", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("给主助手改名", substring = false).assertIsDisplayed()
        composeRule.onNodeWithTag("rename-field").performTextClearance()
        composeRule.onNodeWithTag("rename-field").performTextInput("阿轩")
        composeRule.onNodeWithText("保存", substring = false).performClick()
        composeRule.waitForIdle()
        // 改完名，资料页头卡应是新名字，旧名字不再出现（「名字」卡片已删，新名字只出现一次）。
        // 第四轮 P1-B：子页已整页化、无主界面顶栏，顶栏胶囊那一处不再计入（旧版 3 处）。
        composeRule.onAllNodesWithText("阿轩", substring = false).assertCountEquals(1)
        composeRule.onAllNodesWithText("小轩", substring = false).assertCountEquals(0)
    }

    @Test
    fun autoBackupSwitchLivesInSettingsAndToggles() {
        // 真机回归第 2 轮：自动备份是软件级的，开关从资料页搬到设置 › 记忆与备份。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("设置", substring = false).performClick()
        // #1910：抽屉是全屏覆盖层，点「设置」后它还要 160ms 退出动画＋LaunchedEffect 延迟才卸载；
        // waitForIdle 等不到这个延迟，下一行点得太快会被正在滑出的抽屉吞掉——旧版设置页首层高、
        // 「记忆与备份」在折叠线下，performScrollTo 的滚动耗时正好盖过了动画；第 5 项删了首层 Key
        // 直填区后该行直接可见，点就撞上动画，表现为导航没发生（:79 用行右值「本地数据备份」照过、
        // :80 找不到「自动备份」）。等抽屉内容彻底卸载（「主助手对话」行离树）再点。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithContentDescription("主助手对话").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("记忆与备份", substring = false).performScrollTo().performClick()
        // 点进第二层是状态切换，等「自动备份」真正出现；若点仍被吞掉，补点一次（最多 3 轮）。
        // 补点只救时序竞态——开关本身不在树里时，最终断言仍会如实失败，不掩盖生产问题。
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
        // 开关默认开；点一下关、再点一下开回来，结束状态与开始一致。
        switch.assertIsOn()
        switch.performClick()
        switch.assertIsOff()
        switch.performClick()
        switch.assertIsOn()
    }
}
