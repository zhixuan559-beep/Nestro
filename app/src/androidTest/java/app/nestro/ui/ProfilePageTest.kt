package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import org.junit.BeforeClass

/**
 * 改版第 c 步：资料页（设计图 03）——顶栏名字胶囊进，各组齐全、行点得进。
 * 真机回归第 2 轮：资料页只放助手相关的行（名字、模型与用量、专家、技能、应用、电话、
 * 电脑、自动化、文件、最近对话、项目空间）；记忆、自动备份、设置是软件级的，全部归设置页，
 * 资料页里不许再出现；改名入口在资料页「名字」行。
 */
class ProfilePageTest {
    // P0 #1 首开门控：完整应用测试先把 first_run_done_v1 置 true，否则主界面永不出现（#1806）。
    companion object {
        @JvmStatic
        @BeforeClass
        fun seedFirstRunDone() {
            FirstRunGateFixtures.seedFirstRunDone()
        }
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun profilePageListsAssistantSectionsAndNavigatesToExperts() {
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        // 资料页各组都在：名字、模型与用量、专家、技能、应用、电话、电脑、自动化、文件。
        composeRule.onNodeWithText("名字", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("模型与用量", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("专家", substring = false).performScrollTo().assertIsDisplayed()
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
        // 点「专家」行进专家页。
        composeRule.onNodeWithText("专家", substring = false).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("专家与专家团", substring = false).assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("专家与专家团", substring = false).assertIsDisplayed()
    }

    @Test
    fun renameAssistantFromProfilePage() {
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        composeRule.onNodeWithText("名字", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("给主助手改名", substring = false).assertIsDisplayed()
        composeRule.onNodeWithTag("rename-field").performTextClearance()
        composeRule.onNodeWithTag("rename-field").performTextInput("阿轩")
        composeRule.onNodeWithText("保存", substring = false).performClick()
        composeRule.waitForIdle()
        // 改完名，顶栏胶囊、资料页顶卡与「名字」行的值都应是新名字，旧名字不再出现。
        composeRule.onAllNodesWithText("阿轩", substring = false).assertCountEquals(3)
        composeRule.onAllNodesWithText("小轩", substring = false).assertCountEquals(0)
    }

    @Test
    fun autoBackupSwitchLivesInSettingsAndToggles() {
        // 真机回归第 2 轮：自动备份是软件级的，开关从资料页搬到设置 › 记忆与备份。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("设置", substring = false).performClick()
        composeRule.onNodeWithText("记忆与备份", substring = false).performScrollTo().performClick()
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
