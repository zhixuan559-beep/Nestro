package app.nestro.ui

import app.nestro.MainActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

/**
 * 第十一轮第 12 项：输入框＋号只做上传——图片/视频/文件/音频四类，
 * 选 Agent/群聊、选技能、添加素材都不许再出现（创建归侧边栏，选技能归技能库）。
 */
class PlusUploadMenuTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun plusMenuOnlyOffersFourUploadTypes() {
        composeRule.onNodeWithContentDescription("更多操作").performClick()
        composeRule.onNodeWithText("图片", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("视频", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("文件", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("音频", substring = false).assertIsDisplayed()
        composeRule.onAllNodesWithText("选 Agent / 群聊", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("选技能", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("添加素材", substring = false).assertCountEquals(0)
    }
}
