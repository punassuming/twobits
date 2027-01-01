package com.shelfsnap.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shelfsnap.app.data.chat.ItemChatMessage
import com.shelfsnap.app.data.chat.ItemChatRoute
import com.shelfsnap.app.data.chat.ItemChatService
import com.shelfsnap.app.data.chat.ItemChatStore
import com.shelfsnap.app.data.chat.researchOutOfDate
import com.shelfsnap.app.data.chat.undoChanges
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.repository.ItemRepository
import com.twobits.agent.ChatTurn
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ItemChatUiState(
    val item: Item? = null,
    val messages: List<ItemChatMessage> = emptyList(),
    val sending: Boolean = false,
    /** Which route the next message takes, or null before it's known. */
    val route: ItemChatRoute? = null,
    /** True once a message or an Undo changed the saved item, so the item screen reloads. */
    val changedItem: Boolean = false,
)

@HiltViewModel
class ItemChatViewModel
    @Inject
    constructor(
        private val repository: ItemRepository,
        private val service: ItemChatService,
        private val store: ItemChatStore,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(ItemChatUiState())
        val uiState: StateFlow<ItemChatUiState> = _uiState.asStateFlow()
        private var itemId: Long = -1L

        fun load(id: Long) {
            if (id == itemId) return
            itemId = id
            viewModelScope.launch {
                val item = repository.getById(id)
                val messages = store.load(id)
                _uiState.update { it.copy(item = item, messages = messages) }
                val route = runCatching { service.route() }.getOrNull()
                _uiState.update { it.copy(route = route) }
            }
        }

        fun send(text: String) {
            val trimmed = text.trim()
            if (trimmed.isEmpty() || _uiState.value.sending || itemId <= 0) return
            val userMessage = ItemChatMessage(UUID.randomUUID().toString(), fromUser = true, text = trimmed, at = System.currentTimeMillis())
            val history = historyOf(_uiState.value.messages)
            _uiState.update { it.copy(messages = it.messages + userMessage, sending = true) }
            viewModelScope.launch {
                store.save(itemId, _uiState.value.messages)
                val item = repository.getById(itemId)
                if (item == null) {
                    finishWith(errorMessage("This item was deleted."), null)
                    return@launch
                }
                val result = service.send(item, trimmed, history)
                var saved: Item? = null
                if (result.changes.isNotEmpty()) {
                    saved = result.item.copy(updatedAt = System.currentTimeMillis())
                    repository.update(saved)
                }
                val reply =
                    when {
                        result.error != null -> errorMessage(result.error)
                        else ->
                            ItemChatMessage(
                                id = UUID.randomUUID().toString(),
                                fromUser = false,
                                text = result.reply.orEmpty(),
                                at = System.currentTimeMillis(),
                                changes = result.changes,
                                researchOutOfDate = researchOutOfDate(item, result.changes),
                            )
                    }
                finishWith(reply, saved)
            }
        }

        /** Puts back what one reply changed, leaving any field edited since then alone. */
        fun undo(messageId: String) {
            val message = _uiState.value.messages.firstOrNull { it.id == messageId } ?: return
            if (message.undone || message.changes.isEmpty() || _uiState.value.sending) return
            viewModelScope.launch {
                val current = repository.getById(itemId) ?: return@launch
                val restored = undoChanges(current, message.changes).copy(updatedAt = System.currentTimeMillis())
                repository.update(restored)
                _uiState.update { state ->
                    state.copy(
                        item = restored,
                        changedItem = true,
                        messages = state.messages.map { if (it.id == messageId) it.copy(undone = true) else it },
                    )
                }
                store.save(itemId, _uiState.value.messages)
            }
        }

        fun clear() {
            if (_uiState.value.sending) return
            _uiState.update { it.copy(messages = emptyList()) }
            viewModelScope.launch { store.delete(itemId) }
        }

        private suspend fun finishWith(
            reply: ItemChatMessage,
            saved: Item?,
        ) {
            _uiState.update {
                it.copy(
                    messages = it.messages + reply,
                    sending = false,
                    item = saved ?: it.item,
                    changedItem = it.changedItem || saved != null,
                )
            }
            store.save(itemId, _uiState.value.messages)
        }

        private fun errorMessage(text: String) = ItemChatMessage(UUID.randomUUID().toString(), fromUser = false, text = text, at = System.currentTimeMillis(), isError = true)

        companion object {
            /** The most earlier messages sent with a new one; older ones are in the saved item anyway. */
            private const val HISTORY_MESSAGES = 12

            /**
             * The conversation so far for the model. A reply carries the fields it changed, so a
             * follow-up like "no, the other color" reads in context; error lines are left out.
             */
            internal fun historyOf(messages: List<ItemChatMessage>): List<ChatTurn> =
                messages
                    .filterNot { it.isError }
                    .takeLast(HISTORY_MESSAGES)
                    .map { message ->
                        if (message.fromUser) {
                            ChatTurn(ChatTurn.Role.USER, message.text)
                        } else {
                            val changed =
                                when {
                                    message.changes.isEmpty() -> ""
                                    message.undone -> " (The user undid these changes: ${message.changes.joinToString { it.label }}.)"
                                    else -> " (Changed: ${message.changes.joinToString { it.label }}.)"
                                }
                            ChatTurn(ChatTurn.Role.ASSISTANT, message.text + changed)
                        }
                    }
        }
    }
