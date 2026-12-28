package dev.scrybe.core.localai

import com.twobits.core.localmodels.LocalModelState
import dev.scrybe.core.datastore.AppPreferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Every recording as search by meaning reads it, and a signal when any of them changes. */
interface SearchableLibrarySource {
    suspend fun searchableRecordings(): List<SearchableRecording>

    /** Emits whenever a recording or transcript is added, changed or deleted. */
    fun changes(): Flow<Unit>
}

/** Where embedding the library stands, for AI configuration. */
sealed interface LibraryEmbeddingStatus {
    /** Nothing has run since the app started. */
    data object NotRun : LibraryEmbeddingStatus

    /** Search by meaning isn't set up: no model downloaded, or no key or Pro for the cloud model. */
    data object Unavailable : LibraryEmbeddingStatus

    data class Running(
        val done: Int,
        val total: Int,
    ) : LibraryEmbeddingStatus

    data class UpToDate(
        val total: Int,
        val newlyEmbedded: Int,
        val finishedAtMs: Long,
    ) : LibraryEmbeddingStatus

    /** The last run stopped partway: the model or service failed. */
    data object Failed : LibraryEmbeddingStatus
}

/**
 * Keeps every recording embedded ahead of time (Rich, Dec 27: "we need to pre-embed"), so search
 * by meaning and Ask don't embed the library while you wait. A run starts when the app starts,
 * a little after recordings or transcripts change, when the search-by-meaning source or model
 * changes, when a cloud key is saved or Pro starts, and when you tap Embed all now. Each run embeds only recordings that are new or
 * changed since their vectors were made; runs never overlap, and a request during a run starts
 * one more run after it.
 *
 * With a cloud source (own key or Pro), this sends each new transcript to the chosen embedding
 * model whether or not you search, which AI configuration says.
 */
@OptIn(FlowPreview::class)
@Singleton
class LibraryEmbedding
    @Inject
    constructor(
        private val searchByMeaning: SearchByMeaning,
        private val library: SearchableLibrarySource,
        private val preferences: AppPreferencesDataStore,
        private val modelManager: LocalModelManager,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val requests = Channel<Unit>(Channel.CONFLATED)
        private val _status = MutableStateFlow<LibraryEmbeddingStatus>(LibraryEmbeddingStatus.NotRun)
        val status: StateFlow<LibraryEmbeddingStatus> = _status.asStateFlow()
        private var started = false

        /** Starts keeping the library embedded; called once from the app's start. */
        @Synchronized
        fun start() {
            if (started) return
            started = true
            scope.launch {
                merge(
                    library.changes().drop(1).debounce(CHANGE_DEBOUNCE_MS),
                    preferences.searchByMeaningSource
                        .distinctUntilChanged()
                        .drop(1)
                        .map { },
                    modelManager.embeddingStates
                        .map { states -> states.values.any { it is LocalModelState.Ready } }
                        .distinctUntilChanged()
                        .drop(1)
                        .map { },
                    // A key saved after picking a cloud source, or Pro starting, makes it available.
                    searchByMeaning.cloudRouteChanges(),
                ).collect { requests.trySend(Unit) }
            }
            scope.launch { requests.receiveAsFlow().collect { runOnce() } }
            requests.trySend(Unit)
        }

        /** Embeds whatever isn't embedded yet, now; AI configuration's Embed all now. */
        fun embedNow() {
            start()
            requests.trySend(Unit)
        }

        private suspend fun runOnce() {
            if (!searchByMeaning.isAvailable()) {
                _status.value = LibraryEmbeddingStatus.Unavailable
                return
            }
            // The whole library, as a search passes it, so the same recordings' vectors are kept.
            val recordings = library.searchableRecordings()
            _status.value = LibraryEmbeddingStatus.Running(0, recordings.size)
            val embedded = searchByMeaning.embedAll(recordings) { done, total -> _status.value = LibraryEmbeddingStatus.Running(done, total) }
            _status.value =
                if (embedded == null) {
                    if (searchByMeaning.isAvailable()) LibraryEmbeddingStatus.Failed else LibraryEmbeddingStatus.Unavailable
                } else {
                    LibraryEmbeddingStatus.UpToDate(recordings.size, embedded, System.currentTimeMillis())
                }
        }

        private companion object {
            /** Waits this long after the last change, so a transcript and its edits embed once. */
            const val CHANGE_DEBOUNCE_MS = 10_000L
        }
    }
