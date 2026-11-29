package app.nestro.data

import android.content.SharedPreferences

internal data class ActiveConversationSelection(
    val projectId: String,
    val conversationId: String
)

internal fun resolveActiveConversationSelection(
    projects: List<ProjectRecord>,
    conversations: List<ConversationRecord>,
    savedProjectId: String?,
    savedConversationId: String?
): ActiveConversationSelection {
    val activeProjectId = savedProjectId?.takeIf { id ->
        projects.any { it.id == id && it.archivedAt == 0L }
    } ?: "default"
    val activeConversationId = conversations.firstOrNull {
        it.id == savedConversationId && it.projectId == activeProjectId
    }?.id ?: conversations.firstOrNull { it.projectId == activeProjectId }?.id.orEmpty()
    return ActiveConversationSelection(activeProjectId, activeConversationId)
}

/**
 * M-2 验收补（老用户升级迁移）：首开页是 P0 #1 新加的门控，老用户在它之前就已用过应用，
 * 升级后 first_run_done_v1 仍是默认 false，会被再问一次名字和第一件工作。
 * 启动恢复完成后：已有带消息的会话、已有非默认标题的会话记录、或名字键已写过，都算老用户。
 * 全新安装时恢复只会合成一条空消息的「旧对话」记录，三项信号全为假，不会误触发。
 * 注意：Room 路径下非当前会话的记录只带标题不带消息（messagesLoaded=false），
 * 故标题信号专门覆盖这条路；当前会话的消息由 activeMessages 覆盖。
 */
internal fun shouldMigrateLegacyFirstRun(
    hasAssistantDisplayName: Boolean,
    conversations: List<ConversationRecord>,
    activeMessages: List<ChatMessage>
): Boolean {
    if (hasAssistantDisplayName) return true
    if (activeMessages.isNotEmpty()) return true
    return conversations.any { record ->
        record.messages.isNotEmpty() || (record.title != "新对话" && record.title != "旧对话")
    }
}

/**
 * Restores the conversation/project snapshot and resolves the active chat
 * before Compose applies the result to screen state.
 */
internal class ConversationStartupCoordinator(
    private val persistence: ConversationPersistenceService
) {
    internal data class StartupState(
        val conversations: List<ConversationRecord>,
        val projects: List<ProjectRecord>,
        val activeProjectId: String,
        val activeConversationId: String,
        val messages: List<ChatMessage>,
        val persistedConversationVersions: Map<String, Int>,
        val databaseReady: Boolean,
        val statusMessage: String?,
        val projectStorageReadOnly: Boolean
    )

    suspend fun restore(preferences: SharedPreferences): StartupState {
        val restored = runCatchingCancellable { persistence.restore(preferences) }
        val databaseReady = restored.isSuccess
        var conversations: List<ConversationRecord>
        val projects: List<ProjectRecord>
        val statusMessage: String?
        var projectStorageReadOnly = false

        if (restored.isSuccess) {
            val data = restored.getOrThrow()
            conversations = data.conversations
            projects = data.projects
            preferences.edit().putBoolean("room_storage_initialized", true).apply()
            statusMessage = null
        } else {
            conversations = ConversationPreferencesStore.loadConversations(preferences)
            val loadedProjects = runCatchingCancellable {
                ProjectPreferencesStore.loadProjects(preferences)
            }
            if (loadedProjects.isSuccess) {
                projects = loadedProjects.getOrThrow()
                statusMessage = "本地数据库暂不可用，已回退到本机旧存储"
            } else {
                projects = listOf(ProjectRecord("default", "默认空间", "", System.currentTimeMillis()))
                projectStorageReadOnly = true
                statusMessage = "项目空间旧存储校验失败，原始数据未覆盖；项目编辑已锁定，请先导出备份并修复数据"
            }
        }

        val selection = resolveActiveConversationSelection(
            projects = projects,
            conversations = conversations,
            savedProjectId = preferences.getString("active_project_id", "default"),
            savedConversationId = preferences.getString("active_conversation_id", "")
        )
        val activeProjectId = selection.projectId
        val activeConversationId = selection.conversationId

        val activeMessages = if (databaseReady && activeConversationId.isNotBlank()) {
            persistence.loadMessages(activeConversationId).orEmpty()
        } else {
            conversations.firstOrNull { it.id == activeConversationId }?.messages.orEmpty()
        }
        if (activeConversationId.isNotBlank()) {
            conversations = conversations.map { record ->
                if (record.id == activeConversationId) {
                    record.copy(messages = activeMessages, messagesLoaded = true)
                } else record
            }
        }
        preferences.edit()
            .putString("active_project_id", activeProjectId)
            .putString("active_conversation_id", activeConversationId)
            .apply()

        return StartupState(
            conversations = conversations,
            projects = projects,
            activeProjectId = activeProjectId,
            activeConversationId = activeConversationId,
            messages = activeMessages,
            persistedConversationVersions = if (databaseReady) {
                conversations.associate { it.id to it.hashCode() }
            } else emptyMap(),
            databaseReady = databaseReady,
            statusMessage = statusMessage,
            projectStorageReadOnly = projectStorageReadOnly
        )
    }
}
