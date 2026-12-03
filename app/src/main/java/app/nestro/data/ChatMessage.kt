package app.nestro.data

/**
 * Request-only media payload resolved from an asset_id marker in a user message.
 * The payload is deliberately not written to Room; project media remains the source of truth.
 */
internal data class ChatMessageMediaPart(
    val kind: String,
    val mimeType: String,
    val dataBase64: String,
    val estimatedTokens: Int = 1_024
)

/**
 * UI-independent chat message model shared by persistence, request policy and transport.
 */
internal data class ChatMessage(
    val id: String,
    val role: String,
    val content: String,
    val versions: List<String> = emptyList(),
    val activeVersion: Int = 0,
    val mediaParts: List<ChatMessageMediaPart> = emptyList(),
    /** 本条助手回复消耗的 token（输入+输出）；历史消息与非模型回复为 null 时不显示。 */
    val tokensUsed: Int? = null
)

/**
 * 第五轮第 6 项：把本轮累计 token 附到最后一条助手消息上；无 token 或无助手消息时原样返回。
 * Room 侧暂无 token 列（加列要走数据库迁移），token 只随本机 JSON 快照持久化、当次会话内显示。
 */
internal fun attachTurnTokensToLastAssistant(history: List<ChatMessage>, tokensUsed: Int?): List<ChatMessage> {
    if (tokensUsed == null) return history
    val lastIndex = history.indexOfLast { it.role == "assistant" }
    if (lastIndex < 0) return history
    return history.toMutableList().also { it[lastIndex] = it[lastIndex].copy(tokensUsed = tokensUsed) }
}
