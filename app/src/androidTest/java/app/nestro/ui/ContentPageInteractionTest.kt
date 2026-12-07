package app.nestro.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.nestro.data.ArtifactStore
import app.nestro.data.NestroDatabase
import app.nestro.data.KnowledgeRepository
import java.io.File
import org.junit.Rule
import org.junit.Test

class ContentPageInteractionTest {
    @get:Rule
    val composeRule = createComposeRule()

    // #1747：instrumented 套件在第 143 个用例开始后中断（/bin/sh exit code 1，无汇总、无失败码），
    // 与 #1731 卡在知识库用例的形态相同——先给用例加 120 秒上限，挂起会变成具名失败而非杀死整轮。
    @Test(timeout = 120_000)
    fun knowledgeSearchRequiresAnImportedDocumentAndAQuery() {
        val database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            NestroDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val repository = KnowledgeRepository(database)
            composeRule.setContent { KnowledgePage(repository, "interaction-test-project") }
            composeRule.onNodeWithText("测试知识库检索").assertIsNotEnabled()
            composeRule.onNodeWithText("检索测试").performTextInput("项目隔离")
            composeRule.onNodeWithText("测试知识库检索").assertIsNotEnabled()
            composeRule.onNodeWithText("＋ 导入文档").assertIsEnabled()
        } finally {
            // #1731/#1747/#1781：close() 偶发卡在 ProcessLock 上（120 秒上限才变成具名失败），
            // 内存库随进程丢弃，不在测试线程上等它；后台线程仍尝试关闭。
            Thread { runCatching { database.close() } }.start()
        }
    }

    @Test
    fun artifactLibraryShowsEmptyStateAndListsSavedGeneratedFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val projectId = "interaction-test-project"
        File(context.filesDir, "artifacts").deleteRecursively()
        try {
            var refresh by mutableIntStateOf(0)
            composeRule.setContent { key(refresh) { ArtifactLibraryPage(projectId) } }
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("还没有生成的文件").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("还没有生成的文件").assertIsDisplayed()

            ArtifactStore.save(context, projectId, "交互校验", "正文")
            composeRule.runOnIdle { refresh++ }
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("交互校验.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("交互校验.md").assertIsDisplayed()
        } finally {
            File(context.filesDir, "artifacts").deleteRecursively()
        }
    }

    @Test
    fun capabilityPageHidesCatalogAndKeepsSwitches() {
        // 第14轮项6：能力目录/内置目录/社区目录整段隐藏，只留可开关的授权项与审计。
        composeRule.setContent { CapabilityDirectoryPage(projectId = "interaction-test-project") }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("统一能力授权").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("统一能力授权").assertIsDisplayed()
        composeRule.onAllNodesWithText("验证并刷新社区目录").assertCountEquals(0)
        composeRule.onAllNodesWithText("社区目录 HTTPS 地址").assertCountEquals(0)
        composeRule.onAllNodesWithText("能力目录").assertCountEquals(0)
        composeRule.onAllNodesWithText("内置目录").assertCountEquals(0)
        composeRule.onNodeWithText("项目授权与调用审计").performScrollTo().assertIsDisplayed()
    }
}
