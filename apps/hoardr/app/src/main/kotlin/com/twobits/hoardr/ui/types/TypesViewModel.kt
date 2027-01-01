package com.twobits.hoardr.ui.types

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.hoardr.data.HoardItem
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.domain.TypeProposal
import com.twobits.items.FieldDef
import com.twobits.items.ItemType
import com.twobits.items.ViewSpec
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** A drafted type on its way from the agent's card to the editor ("Edit first"); never saved here. */
@Singleton
class DraftTypes
    @Inject
    constructor() {
        var draft: ItemType? = null
    }

/** A type with how many items use it. */
data class TypeCount(
    val type: ItemType,
    val count: Int,
)

@HiltViewModel
class TypesViewModel
    @Inject
    constructor(
        private val repository: HoardrRepository,
        private val drafts: DraftTypes,
    ) : ViewModel() {
        val types: StateFlow<List<TypeCount>> =
            combine(repository.observeTypes(), repository.observeItems()) { types, items ->
                types.map { type -> TypeCount(type, items.filter { it.typeId == type.id }.sumOf { it.quantity.coerceAtLeast(1) }) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

        val proposal = MutableStateFlow<TypeProposal?>(null)

        /** Unsorted items the drafted type fits, and whether to move them in when it's created. */
        val strays = MutableStateFlow<List<HoardItem>>(emptyList())
        val moveStrays = MutableStateFlow(true)
        val thinking = MutableStateFlow(false)
        val message = MutableStateFlow<String?>(null)

        init {
            viewModelScope.launch { repository.seedTypes() }
        }

        /** Asks the agent for a type; its draft shows as a card and saves nothing. */
        fun describe(text: String) {
            if (text.isBlank()) return
            thinking.value = true
            message.value = null
            viewModelScope.launch {
                try {
                    val drafted = repository.proposeType(text)
                    proposal.value = drafted
                    strays.value =
                        drafted.type
                            ?.takeIf { drafted.changes == null }
                            ?.let { repository.unsortedFitting(it) }
                            .orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NoAiSourceException) {
                    message.value = e.message
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    message.value = "Couldn't draft a type: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    thinking.value = false
                }
            }
        }

        /** Creates the drafted type: the person's tap is what saves it. */
        fun create(onDone: () -> Unit) {
            val type = proposal.value?.type ?: return
            viewModelScope.launch {
                val problems = repository.saveType(type)
                if (problems.isEmpty()) {
                    if (moveStrays.value && strays.value.isNotEmpty()) repository.moveItems(strays.value.map { it.id }, type.id)
                    strays.value = emptyList()
                    proposal.value = null
                    onDone()
                } else {
                    message.value = problems.joinToString("; ")
                }
            }
        }

        /** Hands the draft to the editor without saving it. */
        fun editFirst(): String? {
            val type = proposal.value?.type ?: return null
            drafts.draft = type
            return type.id
        }

        // The editor's state: a type being built or changed.
        val editing = MutableStateFlow<ItemType?>(null)
        val editorProblems = MutableStateFlow<List<String>>(emptyList())
        private var editingId: String? = "\u0000"

        fun loadEditor(id: String?) {
            if (editingId == id) return
            editingId = id
            viewModelScope.launch {
                val draft = drafts.draft?.takeIf { it.id == id }
                drafts.draft = null
                editing.value = draft ?: repository.types().firstOrNull { it.id == id } ?: ItemType(id = "", name = "", views = listOf(ViewSpec()))
            }
        }

        fun editType(change: (ItemType) -> ItemType) {
            editing.value = editing.value?.let(change)
        }

        fun addField(field: FieldDef) = editType { it.copy(fields = it.fields + field) }

        fun saveEditor(onDone: () -> Unit) {
            val type = editing.value ?: return
            val withId = if (type.id.isBlank()) type.copy(id = idFrom(type.name)) else type
            viewModelScope.launch {
                val problems = repository.saveType(withId)
                editorProblems.value = problems
                if (problems.isEmpty()) onDone()
            }
        }

        fun deleteType(onDone: () -> Unit) {
            val id = editing.value?.id ?: return
            viewModelScope.launch {
                if (repository.deleteType(id)) onDone() else editorProblems.value = listOf("Items still use this type: move or delete them first.")
            }
        }

        private companion object {
            const val STOP_MS = 5_000L
        }
    }

/** A type or field id from a name: "Film cameras" is film_cameras. */
fun idFrom(name: String): String {
    val base =
        name
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(MAX_ID)
    return if (base.firstOrNull()?.isLetter() == true) base else "t_$base".take(MAX_ID)
}

private const val MAX_ID = 40
