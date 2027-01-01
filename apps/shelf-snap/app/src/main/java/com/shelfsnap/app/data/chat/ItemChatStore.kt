package com.shelfsnap.app.data.chat

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** One line of an item's chat. [changes] lists what an assistant message changed. */
data class ItemChatMessage(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val at: Long,
    val changes: List<ItemFieldChange> = emptyList(),
    /** True once the person pressed Undo on this message's changes. */
    val undone: Boolean = false,
    /** True when this message's changes put the saved price research out of date. */
    val researchOutOfDate: Boolean = false,
    /** True for a message that says why a reply couldn't be made. */
    val isError: Boolean = false,
)

/**
 * Keeps each item's chat in a small JSON file of its own, so the chat survives leaving the item
 * without a database change. The file goes when the item is deleted.
 */
@Singleton
class ItemChatStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val gson = Gson()
        private val listType = object : TypeToken<List<ItemChatMessage>>() {}.type

        private fun fileFor(itemId: Long) = File(File(context.filesDir, DIR), "$itemId.json")

        suspend fun load(itemId: Long): List<ItemChatMessage> =
            withContext(Dispatchers.IO) {
                val file = fileFor(itemId)
                if (!file.exists()) return@withContext emptyList()
                runCatching { gson.fromJson<List<ItemChatMessage>>(file.readText(), listType) }
                    .getOrNull()
                    .orEmpty()
                    // Gson leaves a missing list null even when Kotlin says it can't be.
                    .map { it.copy(changes = it.changes.orEmpty()) }
            }

        suspend fun save(
            itemId: Long,
            messages: List<ItemChatMessage>,
        ) = withContext(Dispatchers.IO) {
            val file = fileFor(itemId)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(gson.toJson(messages.takeLast(MAX_MESSAGES)))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }

        suspend fun delete(itemId: Long) = withContext(Dispatchers.IO) { fileFor(itemId).delete() }

        private companion object {
            const val DIR = "item-chat"
            const val MAX_MESSAGES = 200
        }
    }
