package com.twobits.appkit.chat

import android.content.Context
import com.twobits.agent.ChatTurn
import com.twobits.agent.ModelAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** One message in an item's chat, the person's or the reply with the fields it changed. */
@Serializable
data class ChatMessage(
    val fromPerson: Boolean,
    val text: String,
    val changes: List<FieldChange> = emptyList(),
    val at: Long = 0,
    /** True once the person undid this reply's changes. */
    val undone: Boolean = false,
)

/** Keeps each item's chat on the phone, one small file per item. */
class ItemChatStore(
    private val dir: File,
) {
    constructor(context: Context) : this(File(context.filesDir, "item-chat"))

    fun load(key: String): List<ChatMessage> = runCatching { json.decodeFromString(serializer, file(key).readText()) }.getOrDefault(emptyList())

    fun save(
        key: String,
        messages: List<ChatMessage>,
    ) {
        dir.mkdirs()
        file(key).writeText(json.encodeToString(serializer, messages.takeLast(MAX_KEPT)))
    }

    fun clear(key: String) {
        file(key).delete()
    }

    private fun file(key: String) = File(dir, key.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    private companion object {
        const val MAX_KEPT = 60
        val json = Json { ignoreUnknownKeys = true }
        val serializer = ListSerializer(ChatMessage.serializer())
    }
}

data class ItemChatState(
    val messages: List<ChatMessage> = emptyList(),
    val sending: Boolean = false,
    val error: String? = null,
    val needsSetup: Boolean = false,
)

/**
 * One item's chat for a screen's view model: loads and saves the messages, sends each one through
 * [ItemChatAgent] and hands the changes to [apply], which saves them on the item. Undo hands the
 * reverse changes to the same [apply].
 */
class ItemChatSession(
    private val scope: CoroutineScope,
    private val store: ItemChatStore,
    private val appName: String,
    private val key: String,
    private val adapter: () -> ModelAdapter,
    private val subject: suspend () -> ChatSubject?,
    private val apply: suspend (List<FieldChange>) -> Unit,
    private val agent: ItemChatAgent = ItemChatAgent(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutable = MutableStateFlow(ItemChatState())
    val state: StateFlow<ItemChatState> = mutable.asStateFlow()

    init {
        scope.launch { mutable.update { it.copy(messages = withContext(Dispatchers.IO) { store.load(key) }) } }
    }

    fun send(text: String) {
        val message = text.trim()
        if (message.isEmpty() || mutable.value.sending) return
        val before = mutable.value.messages
        val mine = ChatMessage(fromPerson = true, text = message, at = clock())
        mutable.update { it.copy(messages = before + mine, sending = true, error = null, needsSetup = false) }
        scope.launch {
            try {
                val current = subject() ?: error("This item is gone.")
                val reply = agent.send(appName, current, message, history(before), adapter())
                if (reply.changes.isNotEmpty()) apply(reply.changes)
                val answer = reply.reply?.let { ChatMessage(fromPerson = false, text = it, changes = reply.changes, at = clock()) }
                mutable.update { state ->
                    state.copy(
                        messages = state.messages + listOfNotNull(answer),
                        error = reply.error,
                        needsSetup = reply.needsSetup,
                    )
                }
                persist()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                mutable.update { it.copy(error = "The chat couldn't reply: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                mutable.update { it.copy(sending = false) }
            }
        }
    }

    /** Puts back what the reply at [index] changed. */
    fun undo(index: Int) {
        val message = mutable.value.messages.getOrNull(index) ?: return
        if (message.fromPerson || message.undone || message.changes.isEmpty()) return
        scope.launch {
            val now = subject()?.fields?.associate { it.key to it.value }.orEmpty()
            val (undoable, changedSince) = undoable(message.changes, now)
            if (undoable.isNotEmpty()) apply(undoable.map { it.copy(before = it.after, after = it.before) })
            mutable.update { state ->
                state.copy(
                    messages = state.messages.mapIndexed { i, m -> if (i == index) m.copy(undone = true) else m },
                    error = changedSince.takeIf { it.isNotEmpty() }?.let { "Kept ${it.joinToString { c -> c.label }}: changed again since that reply." },
                )
            }
            persist()
        }
    }

    fun clear() {
        mutable.update { ItemChatState() }
        scope.launch(Dispatchers.IO) { store.clear(key) }
    }

    fun dismissError() = mutable.update { it.copy(error = null, needsSetup = false) }

    private suspend fun persist() {
        val messages = mutable.value.messages
        withContext(Dispatchers.IO) { store.save(key, messages) }
    }

    companion object {
        /** The last few exchanges, so "and it's blue" follows from what came before. */
        fun history(messages: List<ChatMessage>): List<ChatTurn> = messages.takeLast(HISTORY).map { ChatTurn(if (it.fromPerson) ChatTurn.Role.USER else ChatTurn.Role.ASSISTANT, it.text) }

        private const val HISTORY = 8

        /**
         * The changes undo may put back: only fields that still hold what the reply wrote. A field
         * changed again since (a later reply, a hand edit) keeps its newer value.
         */
        fun undoable(
            changes: List<FieldChange>,
            current: Map<String, String>,
        ): Pair<List<FieldChange>, List<FieldChange>> = changes.partition { current[it.key] == it.after }
    }
}
