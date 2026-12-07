package app.nestro.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class CapabilityDirectoryWindowSizeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun capabilityDirectoryRemainsScrollableOnPhoneAndTabletWindows() {
        val windowSize = mutableStateOf(DpSize(320.dp, 640.dp))
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(windowSize.value)
            ) {
                CapabilityDirectoryPage(projectId = "interaction-test-project")
            }
        }

        listOf(
            DpSize(320.dp, 640.dp),
            DpSize(393.dp, 852.dp),
            DpSize(673.dp, 900.dp),
            DpSize(840.dp, 900.dp),
            DpSize(1200.dp, 900.dp)
        ).forEach { size ->
            composeRule.runOnIdle { windowSize.value = size }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("统一能力授权").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("项目授权与调用审计").performScrollTo().assertIsDisplayed()
            composeRule.onAllNodesWithText("能力目录").assertCountEquals(0)
            composeRule.onAllNodesWithText("内置目录").assertCountEquals(0)
            composeRule.onAllNodesWithText("社区目录 HTTPS 地址").assertCountEquals(0)
            composeRule.onAllNodesWithText("本地能力").assertCountEquals(0)
        }
    }
}
