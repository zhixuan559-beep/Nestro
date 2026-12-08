package app.nestro.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.nestro.data.ArtifactStore
import app.nestro.data.GeneratedFilesRepository
import app.nestro.media.MediaProjectStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class ArtifactLibraryWindowSizeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun clearArtifacts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.filesDir, "artifacts").deleteRecursively()
        File(context.filesDir, "media-editor/artifact-ui-project").deleteRecursively()
        File(context.filesDir, "media-editor/window-test-project").deleteRecursively()
    }

    @After
    fun removeArtifacts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.filesDir, "artifacts").deleteRecursively()
        File(context.filesDir, "media-editor/artifact-ui-project").deleteRecursively()
        File(context.filesDir, "media-editor/window-test-project").deleteRecursively()
    }

    @Test
    fun listsRealGeneratedFilesAcrossStoresAndHandlesDeletion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val projectId = "artifact-ui-project"
        val savedDoc = ArtifactStore.save(context, projectId, "Keep Plan", "# first version")
        val exportedVideo = MediaProjectStore.exportFile(context, projectId, UUID.randomUUID().toString())
        exportedVideo.writeBytes(byteArrayOf(0, 0, 0, 24, 102, 116, 121, 112))

        val loaded = GeneratedFilesRepository.list(context, projectId)
        assertEquals(2, loaded.size)
        assertTrue(loaded.any { it.displayName == "Keep Plan.md" })
        assertTrue(loaded.any { it.displayName == exportedVideo.name })

        composeRule.setContent { ArtifactLibraryPage(projectId) }
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Keep Plan.md").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText(exportedVideo.name).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("2 个文件").assertIsDisplayed()
        composeRule.onNodeWithText("Keep Plan.md").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(exportedVideo.name).performScrollTo().assertIsDisplayed()

        // 真实删除一项并确认
        composeRule.onNodeWithContentDescription("删除 Keep Plan.md").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("确认删除").performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Keep Plan.md").fetchSemanticsNodes().isEmpty()
        }
        assertTrue(ArtifactStore.list(context, projectId).isEmpty())

        // 外部直接删文件后数据源不崩溃、自动消失
        assertTrue(exportedVideo.delete())
        assertTrue(GeneratedFilesRepository.list(context, projectId).isEmpty())
    }

    @Test
    fun artifactLibraryRemainsScrollableAcrossPhoneFoldableAndTabletWidths() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ArtifactStore.save(context, "window-test-project", "Window Doc", "# body")
        val windowSize = mutableStateOf(DpSize(320.dp, 640.dp))
        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(windowSize.value)) {
                ArtifactLibraryPage("window-test-project")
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
            // 文件列表异步加载：先等节点真出现再滚动，防模拟器负载下 performScrollTo 找不到节点（CI #2267）
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithText("Window Doc.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("生成的文件").assertIsDisplayed()
            composeRule.onNodeWithText("Window Doc.md").performScrollTo().assertIsDisplayed()
            composeRule.onAllNodesWithText("产物名称").assertCountEquals(0)
        }
    }
}
