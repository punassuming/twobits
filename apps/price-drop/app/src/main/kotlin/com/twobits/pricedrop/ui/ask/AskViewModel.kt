package com.twobits.pricedrop.ui.ask

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.core.pro.ExecutionMode
import com.twobits.pricedrop.data.local.ChatMessageDao
import com.twobits.pricedrop.data.local.LocalModelManager
import com.twobits.pricedrop.data.model.ChatMessageEntity
import com.twobits.pricedrop.data.provider.AiFeature
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.data.repository.AskProgressTracker
import com.twobits.pricedrop.data.repository.WatchlistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatMessage(
    val role: String,
    val content: String,
    val executionMode: String? = null,
)

data class AskUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isLoading: Boolean = false,
)

@HiltViewModel
class AskViewModel
    @Inject
    constructor(
        private val api: PriceDropApiClient,
        private val chatMessageDao: ChatMessageDao,
        private val providerSettings: ProviderSettingsStore,
        private val localModelManager: LocalModelManager,
        private val localAskSession: LocalAskSession,
        private val askProgressTracker: AskProgressTracker,
        private val watchlistRepository: WatchlistRepository,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(AskUiState())
        val uiState: StateFlow<AskUiState> = _uiState

        val input = MutableStateFlow("")

        init {
            chatMessageDao
                .observeAll()
                .onEach { entities ->
                    _uiState.value =
                        _uiState.value.copy(
                            messages = entities.map { ChatMessage(it.role, it.content, it.executionMode) },
                        )
                }.launchIn(viewModelScope)
        }

        fun onInputChange(text: String) {
            input.value = text
        }

        fun send() {
            val text = input.value.trim()
            if (text.isBlank() || _uiState.value.isLoading) return
            input.value = ""
            // The chat so far plus this question, built here rather than read back from the
            // screen's list once the question is saved: that list updates from the database a
            // moment later, so reading it then sent the model the chat without this question, and
            // it answered the one before (Rich, Dec 27).
            val history = chatHistoryFor(_uiState.value.messages, text)
            _uiState.value = _uiState.value.copy(isLoading = true)
            viewModelScope.launch {
                val isLocal = providerSettings.getFeatureSource(AiFeature.ASK) == ExecutionMode.LOCAL
                try {
                    // launchSend(), not calling the chat APIs directly: this coroutine is
                    // cancelled the moment the user backs out of the Ask screen, and awaiting a
                    // job that isn't its own child stops only the awaiting here — the reply keeps
                    // generating and the footer keeps tracking it either way. See the tracker's
                    // own doc comment.
                    askProgressTracker
                        .launchSend(if (isLocal) "Thinking locally…" else "Asking…") {
                            chatMessageDao.insert(ChatMessageEntity(role = "user", content = text))
                            val reply =
                                runCatching {
                                    if (isLocal) {
                                        sendLocal(text)
                                    } else {
                                        api.chat(SYSTEM_PROMPT, history, searchStores = { query ->
                                            storeSearchResultText(query, watchlistRepository.searchProductsWithStatus(query))
                                        })
                                    }
                                }.getOrElse { e ->
                                    "Sorry — I couldn't reach the shopping assistant. ${e.message.orEmpty()}".trim()
                                }
                            chatMessageDao.insert(
                                ChatMessageEntity(
                                    role = "assistant",
                                    content = reply,
                                    executionMode = if (isLocal) ExecutionMode.LOCAL.name else null,
                                ),
                            )
                        }.await()
                } finally {
                    // Unconditional, covering success and the footer's new cancel action alike.
                    // Only resets this screen's own local flag now — the tracker resets its own
                    // state from inside launchSend()'s detached scope, independent of whether
                    // this coroutine is still around to reach here.
                    _uiState.value = _uiState.value.copy(isLoading = false)
                }
            }
        }

        private suspend fun sendLocal(text: String): String {
            val modelFile =
                localModelManager.selectedLlm.value?.let { localModelManager.llmFile(it) }
                    ?: localModelManager.anyLlmReady()?.let { localModelManager.llmFile(it) }
                    ?: error("No local model downloaded. Go to Settings → AI → Ask to download one.")
            return localAskSession.send(text, modelFile, SYSTEM_PROMPT)
        }

        fun clearHistory() {
            localAskSession.close()
            viewModelScope.launch {
                chatMessageDao.deleteAll()
            }
        }

        override fun onCleared() {
            localAskSession.close()
            super.onCleared()
        }

        private companion object {
            const val SYSTEM_PROMPT =
                "You are PriceDrop's shopping assistant. Help the user find products, compare prices, " +
                    "judge whether a deal is good, and decide what to track. Be concise and factual. " +
                    "Always answer the user's latest message; earlier messages are only context, and a " +
                    "new product question starts a new topic. Give only links that appear in this chat, " +
                    "in store search results or in live web context below, and never invent links, prices " +
                    "or stock. When you have no search results for links or live prices, say so and suggest " +
                    "PriceDrop's Search or pasting the product's link there. Never claim a coupon works " +
                    "unless it is verified. Prefer actionable product suggestions over long prose."
        }
    }
