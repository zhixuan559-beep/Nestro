package app.nestro.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.LinkedHashMap

internal data class ChatRequestContextAssembly(
    val recalledCount: Int,
    val recallSources: List<ConversationRecallSource>,
    val systemContext: String
)

/** Builds the bounded, project-scoped context used by a single chat request. */
internal class ChatRequestContextAssembler(
    private val retrieveMemory: suspend (String, String, String) -> ConversationRecallResult,
    private val retrieveUserMemory: suspend (String, String) -> String,
    private val cacheTtlMillis: Long = 60_000L,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val memoryVersion: (String) -> String = { projectId ->
        val token = UserMemoryStore.mutationVersion(projectId)
        "${token.projectVersion}:${token.globalVersion}"
    },
    private val conversationRecallVersion: suspend (String, String) -> String = { _, _ -> "" }
) {
    private data class CachedAssembly(val storedAt: Long, val value: ChatRequestContextAssembly)
    private val assemblyCache = object : LinkedHashMap<String, CachedAssembly>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedAssembly>?): Boolean =
            size > 64
    }

    suspend fun assemble(
        projectId: String,
        conversationId: String,
        prompt: String,
        requestHistory: List<ChatMessage>,
        baseSystemContext: String
    ): ChatRequestContextAssembly {
        // 历史对话召回仍按词组门控；用户记忆召回常开（第五轮）——本地 BM25 已有界
        // （每项目上限 200 条、取前 6 条 ≤2600 字），不增加模型调用；偏好必须在
        // 普通提问里也能被想起来，不再按「我的偏好」等词组门控。
        val recallEnabled = ChatContextRetrievalPolicy.shouldRetrieveConversation(prompt)
        val recallQuery = requestHistory.takeLast(8)
            .joinToString("\n") { it.content.take(500) }
            .take(2_400)
        val userMemoryQuery = buildMemoryRecallQuery(
            requestHistory.filter { it.role == "user" }.takeLast(7).map { it.content },
            prompt
        )
        // Cache the final assembled prompt context, not merely embeddings. The key
        // covers every input that affects retrieval or the final system context.
        // Historical recall depends on the whole project corpus, not only current input.
        val recallCorpusVersion = if (recallEnabled) {
            conversationRecallVersion(projectId, conversationId)
        } else ""
        val cacheKey = UserMemoryStore.fingerprint(buildString {
            append(projectId).append('|').append(conversationId).append('|')
            append(prompt).append('|').append(recallEnabled).append('|')
            append(baseSystemContext).append('|').append(recallQuery).append('|').append(userMemoryQuery).append('|')
            append(memoryVersion(projectId)).append('|').append(recallCorpusVersion)
        })
        synchronized(assemblyCache) {
            val cached = assemblyCache[cacheKey]
            if (cached != null && nowMillis() - cached.storedAt in 0..cacheTtlMillis) return cached.value
            if (cached != null) assemblyCache.remove(cacheKey)
        }

        val assembled = coroutineScope {
            val recallTask = if (recallEnabled) async {
                retrieveMemory(projectId, conversationId, recallQuery)
            } else null
            // 用户记忆每次都召回（第五轮常开）：本地有界查询，无模型调用。
            val userMemoryTask = async {
                retrieveUserMemory(projectId, userMemoryQuery)
            }

            val recall = recallTask?.await() ?: ConversationRecallResult("", emptyList())
            val memoryContext = userMemoryTask.await()
            val systemContext = listOf(
                baseSystemContext,
                recall.context,
                memoryContext
            ).filter { it.isNotBlank() }.joinToString("\n\n").take(8_000)

            ChatRequestContextAssembly(
                recalledCount = recall.hitCount,
                recallSources = recall.sources,
                systemContext = systemContext
            )
        }
        synchronized(assemblyCache) {
            assemblyCache[cacheKey] = CachedAssembly(nowMillis(), assembled)
        }
        return assembled
    }
}
