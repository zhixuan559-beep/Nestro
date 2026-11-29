package app.nestro.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ConversationStartupCoordinatorTest {
    @Test
    fun cancellableResultReturnsOrdinaryFailures() = runBlocking {
        val result = runCatchingCancellable<String> { error("storage unavailable") }

        assertFalse(result.isSuccess)
        assertEquals("storage unavailable", result.exceptionOrNull()?.message)
    }

    @Test
    fun cancellableResultRethrowsCoroutineCancellation() = runBlocking {
        val cancelled = CancellationException("startup cancelled")
        try {
            runCatchingCancellable<String> { throw cancelled }
            fail("Cancellation must propagate")
        } catch (actual: CancellationException) {
            assertSame(cancelled, actual)
        }
    }

    @Test
    fun startupSelectionKeepsSavedConversationWithinActiveProject() {
        val projects = listOf(
            ProjectRecord("default", "Default", "", 1L),
            ProjectRecord("work", "Work", "", 2L)
        )
        val conversations = listOf(
            ConversationRecord("default-chat", "Default chat", 1L, emptyList(), "default"),
            ConversationRecord("work-chat", "Work chat", 2L, emptyList(), "work")
        )

        val selected = resolveActiveConversationSelection(projects, conversations, "work", "work-chat")

        assertEquals("work", selected.projectId)
        assertEquals("work-chat", selected.conversationId)
    }

    @Test
    fun startupSelectionFallsBackFromArchivedProjectAndForeignConversation() {
        val projects = listOf(
            ProjectRecord("default", "Default", "", 1L),
            ProjectRecord("archived", "Archived", "", 2L, archivedAt = 3L)
        )
        val conversations = listOf(
            ConversationRecord("default-chat", "Default chat", 1L, emptyList(), "default"),
            ConversationRecord("archived-chat", "Archived chat", 2L, emptyList(), "archived")
        )

        val selected = resolveActiveConversationSelection(projects, conversations, "archived", "archived-chat")

        assertEquals("default", selected.projectId)
        assertEquals("default-chat", selected.conversationId)
    }

    @Test
    fun startupSelectionUsesFirstConversationWhenSavedConversationIsMissing() {
        val projects = listOf(ProjectRecord("work", "Work", "", 1L))
        val conversations = listOf(
            ConversationRecord("first", "First", 1L, emptyList(), "work"),
            ConversationRecord("second", "Second", 2L, emptyList(), "work")
        )

        val selected = resolveActiveConversationSelection(projects, conversations, "work", "missing")

        assertEquals("first", selected.conversationId)
    }

    // M-2 老用户升级迁移：全新安装时恢复只合成一条空消息的「旧对话」记录，不得误触发。
    @Test
    fun legacyMigrationIgnoresSynthesizedEmptyConversation() {
        val conversations = listOf(
            ConversationRecord("synth", "旧对话", 1L, emptyList(), "default")
        )

        assertFalse(shouldMigrateLegacyFirstRun(false, conversations, emptyList()))
    }

    @Test
    fun legacyMigrationIgnoresEmptyDefaultTitledConversation() {
        val conversations = listOf(
            ConversationRecord("fresh", "新对话", 1L, emptyList(), "default")
        )

        assertFalse(shouldMigrateLegacyFirstRun(false, conversations, emptyList()))
    }

    // 旧用户 prefs 路径：会话记录本身带消息。
    @Test
    fun legacyMigrationTriggersOnConversationWithMessages() {
        val conversations = listOf(
            ConversationRecord(
                "old", "帮我写个合同", 1L,
                listOf(ChatMessage("m1", "user", "帮我写个合同")),
                "default"
            )
        )

        assertTrue(shouldMigrateLegacyFirstRun(false, conversations, emptyList()))
    }

    // 旧用户 Room 路径：非当前会话的记录只带标题不带消息，靠标题信号识别。
    @Test
    fun legacyMigrationTriggersOnNonDefaultTitleWithoutMessages() {
        val conversations = listOf(
            ConversationRecord("old", "帮我写个合同", 1L, emptyList(), "default")
        )

        assertTrue(shouldMigrateLegacyFirstRun(false, conversations, emptyList()))
    }

    @Test
    fun legacyMigrationTriggersOnActiveMessages() {
        assertTrue(
            shouldMigrateLegacyFirstRun(
                false,
                listOf(ConversationRecord("old", "旧对话", 1L, emptyList(), "default")),
                listOf(ChatMessage("m1", "user", "你好"))
            )
        )
    }

    @Test
    fun legacyMigrationTriggersWhenAssistantNameWasWritten() {
        assertTrue(shouldMigrateLegacyFirstRun(true, emptyList(), emptyList()))
    }

}
