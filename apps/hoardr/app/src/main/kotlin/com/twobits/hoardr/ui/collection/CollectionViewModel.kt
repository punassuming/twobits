package com.twobits.hoardr.ui.collection

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.hoardr.data.HoardItem
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.domain.GroupBy
import com.twobits.hoardr.domain.collectionCsv
import com.twobits.hoardr.domain.matches
import com.twobits.hoardr.domain.writeObsidianVault
import com.twobits.items.ItemType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** How the collection is shown (design: Table, Cards, Groups). */
enum class CollectionLayout { TABLE, CARDS, GROUPS }

data class CollectionState(
    val types: List<ItemType> = emptyList(),
    val all: List<HoardItem> = emptyList(),
    val shown: List<HoardItem> = emptyList(),
    val typeFilter: String? = null,
    val query: String = "",
    val layout: CollectionLayout = CollectionLayout.TABLE,
) {
    val groupBy: GroupBy
        get() =
            when (layout) {
                CollectionLayout.GROUPS -> GroupBy.LOCATION
                else -> if (typeFilter == null) GroupBy.TYPE else GroupBy.TYPE_FIELD
            }
}

@HiltViewModel
class CollectionViewModel
    @Inject
    constructor(
        private val repository: HoardrRepository,
    ) : ViewModel() {
        private val filter = MutableStateFlow<String?>(null)
        private val query = MutableStateFlow("")
        private val layout = MutableStateFlow(CollectionLayout.TABLE)

        init {
            viewModelScope.launch {
                repository.seedTypes()
                // Values with an alert on them are looked up again when they're a week old.
                runCatching { repository.refreshAlertedValues() }
            }
        }

        val state: StateFlow<CollectionState> =
            combine(repository.observeTypes(), repository.observeItems(), filter, query, layout) { types, items, type, q, view ->
                CollectionState(
                    types = types,
                    all = items,
                    shown = items.filter { (type == null || it.typeId == type) && matches(it, q) },
                    typeFilter = type,
                    query = q,
                    layout = view,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), CollectionState())

        fun setFilter(typeId: String?) {
            filter.value = typeId
        }

        fun setQuery(text: String) {
            query.value = text
        }

        fun setLayout(value: CollectionLayout) {
            layout.value = value
        }

        /** Writes the collection as CSV or an Obsidian vault zip in the cache, for sharing. */
        fun export(
            context: Context,
            obsidian: Boolean,
            onReady: (File) -> Unit,
        ) {
            val current = state.value
            viewModelScope.launch {
                val file =
                    withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                        if (obsidian) {
                            File(dir, "hoardr-vault.zip").also { f -> f.outputStream().use { writeObsidianVault(current.all, current.types, it) } }
                        } else {
                            File(dir, "hoardr-collection.csv").also { it.writeText(collectionCsv(current.all, current.types)) }
                        }
                    }
                onReady(file)
            }
        }

        private companion object {
            const val STOP_MS = 5_000L
        }
    }
