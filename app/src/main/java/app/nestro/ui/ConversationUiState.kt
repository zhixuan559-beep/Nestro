package app.nestro.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import app.nestro.data.ChatMessage
import app.nestro.data.ConversationRecord

/** Owns conversation list, selection, editing and paging UI state. */
@Stable
internal class ConversationUiState {
    val messages: MutableState<List<ChatMessage>> = mutableStateOf(emptyList())
    val conversations: MutableState<List<ConversationRecord>> = mutableStateOf(emptyList())
    val activeConversationId: MutableState<String> = mutableStateOf("")
    val showEditMessageDialog: MutableState<Boolean> = mutableStateOf(false)
    val editMessageId: MutableState<String> = mutableStateOf("")
    val editMessageDraft: MutableState<String> = mutableStateOf("")
}
