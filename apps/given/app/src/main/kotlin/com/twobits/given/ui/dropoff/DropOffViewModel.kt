package com.twobits.given.ui.dropoff

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.given.data.DropOff
import com.twobits.given.data.DropOffWithItems
import com.twobits.given.data.GivenItem
import com.twobits.given.data.GivenRepository
import com.twobits.given.data.ReceiptFacts
import com.twobits.items.NoAiKeyException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** A receipt photo read and waiting for the person to attach it. */
data class PendingReceipt(
    val file: File,
    val facts: ReceiptFacts?,
)

data class DropOffState(
    val entry: DropOffWithItems? = null,
    val charities: List<String> = emptyList(),
    /** The bag or box photos go into now; bag mode reads one item per photo. */
    val bag: Int = 1,
    val bagMode: Boolean = true,
    val reading: Boolean = false,
    val message: String? = null,
    val needsKey: Boolean = false,
    val receipt: PendingReceipt? = null,
)

@HiltViewModel
class DropOffViewModel
    @Inject
    constructor(
        private val repository: GivenRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(DropOffState())
        val state: StateFlow<DropOffState> = mutableState.asStateFlow()
        private var loadedId = -1L

        fun load(id: Long) {
            if (loadedId == id) return
            loadedId = id
            viewModelScope.launch {
                val charities = repository.recentCharities()
                mutableState.update { it.copy(charities = charities) }
                repository.observeDropOff(id).collect { entry ->
                    mutableState.update { state ->
                        state.copy(entry = entry, bag = maxOf(state.bag, entry?.items?.maxOfOrNull { it.bag } ?: 1))
                    }
                }
            }
        }

        private fun edit(change: (DropOff) -> DropOff) {
            val current = mutableState.value.entry?.dropOff ?: return
            viewModelScope.launch { repository.updateDropOff(change(current)) }
        }

        fun setCharity(name: String) = edit { it.copy(charity = name) }

        fun setDay(epochDay: Long) = edit { it.copy(epochDay = epochDay) }

        fun setAcknowledgment(kept: Boolean) = edit { it.copy(hasAcknowledgment = kept) }

        fun setBagMode(on: Boolean) = mutableState.update { it.copy(bagMode = on) }

        fun nextBag() = mutableState.update { it.copy(bag = it.bag + 1) }

        fun dismissMessage() = mutableState.update { it.copy(message = null, needsKey = false) }

        fun newCameraFile(): File = repository.newCameraFile()

        val fileAuthority: String get() = repository.fileAuthority

        fun addPickedPhotos(uris: List<Uri>) {
            val files = uris.mapNotNull { repository.importPhoto(it) }
            readPhotos(files)
        }

        fun readPhotos(files: List<File>) {
            val id =
                mutableState.value.entry
                    ?.dropOff
                    ?.id ?: return
            if (files.isEmpty()) return
            val state = mutableState.value
            mutableState.update { it.copy(reading = true, message = null, needsKey = false) }
            viewModelScope.launch {
                try {
                    val added = repository.readPhotos(id, files, state.bag, onePerPhoto = state.bagMode)
                    mutableState.update {
                        it.copy(message = if (added == 0) "No items found in that photo. Add one by hand, or try a clearer photo." else null)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NoAiKeyException) {
                    mutableState.update { it.copy(message = e.message, needsKey = true) }
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    mutableState.update { it.copy(message = "Couldn't read the photo: ${e.message ?: e.javaClass.simpleName}") }
                } finally {
                    mutableState.update { it.copy(reading = false) }
                }
            }
        }

        fun receiptTaken(file: File) {
            mutableState.update { it.copy(reading = true, message = null) }
            viewModelScope.launch {
                val facts =
                    try {
                        repository.readReceipt(file)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        null
                    }
                mutableState.update { it.copy(reading = false, receipt = PendingReceipt(file, facts)) }
            }
        }

        fun receiptPicked(uri: Uri) {
            repository.importPhoto(uri)?.let(::receiptTaken)
        }

        /** Attaches the pending receipt, filling in the charity and date from it where they're blank. */
        fun attachReceipt(useFacts: Boolean) {
            val pending = mutableState.value.receipt ?: return
            edit { dropOff ->
                val facts = pending.facts.takeIf { useFacts }
                dropOff.copy(
                    receiptPhoto = pending.file.path,
                    charity = dropOff.charity.ifBlank { facts?.charity.orEmpty() },
                    epochDay = facts?.date?.toEpochDay() ?: dropOff.epochDay,
                )
            }
            mutableState.update { it.copy(receipt = null) }
        }

        fun discardReceipt() = mutableState.update { it.copy(receipt = null) }

        fun updateItem(item: GivenItem) {
            viewModelScope.launch { repository.updateItem(item) }
        }

        fun deleteItem(item: GivenItem) {
            viewModelScope.launch { repository.deleteItem(item) }
        }

        fun addByHand(name: String) {
            val id =
                mutableState.value.entry
                    ?.dropOff
                    ?.id ?: return
            if (name.isBlank()) return
            viewModelScope.launch { repository.addItemByHand(id, name.trim(), mutableState.value.bag) }
        }

        fun delete(onDone: () -> Unit) {
            val id =
                mutableState.value.entry
                    ?.dropOff
                    ?.id ?: return onDone()
            viewModelScope.launch {
                repository.deleteDropOff(id)
                onDone()
            }
        }
    }
