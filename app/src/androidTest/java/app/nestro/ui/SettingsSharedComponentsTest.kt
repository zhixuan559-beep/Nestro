package app.nestro.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

/** 第十一轮第 5 项：设置子页共享排版组件语义标记在位（Scaffold/Card 同一标准）。 */
class SettingsSharedComponentsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun scaffoldAndGroupCardRenderWithSharedMarkers() {
        composeRule.setContent {
            SettingsPageScaffold(title = "子页标题", subtitle = "副文案") {
                SettingsGroupLabel("分组")
                SettingsGroupCard {
                    SettingsValueRow(title = "行标题", subtitle = "行说明", value = "值")
                }
            }
        }
        composeRule.onNodeWithTag("settings-page-scaffold").assertIsDisplayed()
        composeRule.onNodeWithTag("settings-group-card").assertIsDisplayed()
        composeRule.onNodeWithText("子页标题").assertIsDisplayed()
        composeRule.onNodeWithText("行标题").assertIsDisplayed()
    }
}
