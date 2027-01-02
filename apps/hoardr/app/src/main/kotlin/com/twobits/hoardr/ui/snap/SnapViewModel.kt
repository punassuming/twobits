package com.twobits.hoardr.ui.snap

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.KitTasks
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.data.ReadBatch
import com.twobits.hoardr.domain.Unsorted
import com.twobits.items.ItemType
import com.twobits.items.ReadItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class SnapState(
    val types: List<ItemType> = emptyList(),
    /** The type to file items under, or null to let the AI pick each item's type. */
    val typeId: String? = null,
    /** A shelf photo holds many items (spines on a shelf); otherwise the photos show one item. */
    val shelf: Boolean = false,
    val photos: List<File> = emptyList(),
    val reading: Boolean = false,
    val batch: ReadBatch? = null,
    val kept: Set<Int> = emptySet(),
    val message: String? = null,
    val needsKey: Boolean = false,
    /** The box the items go in, when adding a photo of a box's contents. */
    val boxId: Long? = null,
)

@HiltViewModel
class SnapViewModel
    @Inject
    constructor(
        private val repository: HoardrRepository,
        private val tasks: KitTasks,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(SnapState())
        val state: StateFlow<SnapState> = mutable.asStateFlow()

        fun start(
            typeId: String?,
            boxId: Long? = null,
        ) {
            // A photo of a box's contents shows many things.
            if (boxId != null) mutable.update { it.copy(boxId = boxId, shelf = true) }
            // Photos shared from another app (Given's Keep, the gallery) arrive ready to read.
            repository.takeShared().takeIf { it.isNotEmpty() }?.let { files -> mutable.update { it.copy(photos = it.photos + files, batch = null) } }
            viewModelScope.launch {
                repository.seedTypes()
                val types = repository.types()
                val type = types.firstOrNull { it.id == typeId }
                mutable.update { it.copy(types = types, typeId = type?.id, shelf = it.boxId != null || (type?.capture?.contains("shelf_photo") == true && it.shelf)) }
            }
        }

        fun setType(id: String?) = mutable.update { it.copy(typeId = id) }

        fun setShelf(on: Boolean) = mutable.update { it.copy(shelf = on) }

        fun newCameraFile(): File = repository.newCameraFile()

        val fileAuthority: String get() = repository.fileAuthority

        fun addPhoto(file: File) = mutable.update { it.copy(photos = it.photos + file, batch = null) }

        fun addPicked(uris: List<Uri>) {
            val files = uris.mapNotNull { repository.importPhoto(it) }
            mutable.update { it.copy(photos = it.photos + files, batch = null) }
        }

        /** A photo cropped in the strip; the read starts over with the new frame. */
        fun replacePhoto(
            index: Int,
            path: String,
        ) = mutable.update { state -> state.copy(photos = state.photos.mapIndexed { i, f -> if (i == index) File(path) else f }, batch = null) }

        fun removePhoto(index: Int) = mutable.update { state -> state.copy(photos = state.photos.filterIndexed { i, _ -> i != index }, batch = null) }

        fun clearPhotos() = mutable.update { it.copy(photos = emptyList(), batch = null, kept = emptySet()) }

        fun read() {
            val current = mutable.value
            if (current.photos.isEmpty() || current.reading) return
            mutable.update { it.copy(reading = true, message = null, needsKey = false) }
            viewModelScope.launch {
                try {
                    val batch = tasks.track("Reading your photos") { repository.readPhotos(current.photos, current.typeId, current.shelf) }
                    mutable.update {
                        it.copy(
                            batch = batch,
                            kept = batch.items.indices.toSet(),
                            message = if (batch.items.isEmpty()) "No items found. Try a closer or brighter photo." else null,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NoAiSourceException) {
                    mutable.update { it.copy(message = e.message, needsKey = true) }
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    mutable.update { it.copy(message = "Couldn't read the photos: ${e.message ?: e.javaClass.simpleName}") }
                } finally {
                    mutable.update { it.copy(reading = false) }
                }
            }
        }

        fun toggle(index: Int) = mutable.update { it.copy(kept = if (index in it.kept) it.kept - index else it.kept + index) }

        fun rename(
            index: Int,
            name: String,
        ) = mutable.update { state ->
            val batch = state.batch ?: return@update state
            state.copy(batch = batch.copy(items = batch.items.mapIndexed { i, item -> if (i == index) item.copy(name = name) else item }))
        }

        fun save(onSaved: () -> Unit) {
            val current = mutable.value
            val batch = current.batch ?: return
            val keep: List<ReadItem> = batch.items.filterIndexed { i, _ -> i in current.kept }
            if (keep.isEmpty()) return
            viewModelScope.launch {
                repository.saveRead(
                    batch,
                    keep,
                    current.shelf,
                    // With no type chosen, a read that fits none of the types waits in Unsorted.
                    fallbackType = current.typeId ?: Unsorted.ID,
                    boxId = current.boxId,
                )
                onSaved()
            }
        }
    }
