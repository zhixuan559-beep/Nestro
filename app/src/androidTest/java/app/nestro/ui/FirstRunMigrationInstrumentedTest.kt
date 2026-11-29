package app.nestro.ui

import app.nestro.MainActivity
import app.nestro.data.ConversationEntity
import app.nestro.data.MessageEntity
import app.nestro.data.NestroDatabase
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * M-2 老用户升级迁移回归：首开页是 P0 #1 新加的门控；首开页出现之前就用过应用的老用户，
 * 升级后重进应用应直接进主聊天，不再走首开页。
 * 种子同时写 prefs 快照与 Room（恢复两条路都可能走到，种子以哪条路进来都应触发迁移）；
 * 测完清掉种子会话，否则它留在 Room 里、让 FirstRunPageInstrumentedTest 的全新安装断言误触发迁移。
 */
class FirstRunMigrationInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun legacyUserWithOldConversationsSkipsFirstRun() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = composeRule.activity.getSharedPreferences("nestro_local", 0)
        // 先清到确定状态：旧测试可能在 Room 里留过会话。
        runBlocking {
            val database = NestroDatabase.get(context)
            val ids = database.dao().conversationIds()
            if (ids.isNotEmpty()) database.dao().deleteConversations(ids)
        }
        prefs.edit().clear().commit()
        // 种子老用户：首开页之前版本的会话（一条带消息的旧会话），prefs 快照与 Room 各一份。
        prefs.edit().putString(
            "conversations_v1",
            """[{"id":"old-conv-1","title":"帮我写个合同","updated_at":1795000000000,"project_id":"default","messages":[
              |{"id":"m1","role":"user","content":"帮我写个合同","versions":[],"active_version":0},
              |{"id":"m2","role":"assistant","content":"好的，这是合同草稿。","versions":[],"active_version":0}]}]""".trimMargin()
        ).commit()
        runBlocking {
            val dao = NestroDatabase.get(context).dao()
            dao.putConversation(ConversationEntity("old-conv-1", "帮我写个合同", 1795000000000L, "default"))
            dao.putMessages(
                listOf(
                    MessageEntity("m1", "old-conv-1", 0, "user", "帮我写个合同"),
                    MessageEntity("m2", "old-conv-1", 1, "assistant", "好的，这是合同草稿。")
                )
            )
        }
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
        // 迁移标记已落盘，名字仍是默认「小轩」（迁移不改名）。
        assertTrue(prefs.getBoolean("first_run_done_v1", false))
        assertEquals("小轩", prefs.getString("assistant_display_name_v1", "小轩"))
    }

    @After
    fun clearSeededConversations() {
        // 恢复会把种子会话写进 Room；清掉它，否则后跑的测试会把它的标题当作老用户信号。
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        runBlocking {
            val database = NestroDatabase.get(context)
            val ids = database.dao().conversationIds()
            if (ids.isNotEmpty()) database.dao().deleteConversations(ids)
        }
        context.getSharedPreferences("nestro_local", 0).edit().clear().commit()
    }
}
