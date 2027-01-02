package com.twobits.given.ui.dropoff

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.KitTasks
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.appkit.barcode.BarcodeItem
import com.twobits.appkit.barcode.BarcodeLookup
import com.twobits.appkit.chat.ChatField
import com.twobits.appkit.chat.ChatSubject
import com.twobits.appkit.chat.FieldChange
import com.twobits.appkit.chat.ItemChatSession
import com.twobits.appkit.chat.ItemChatStore
import com.twobits.appkit.chat.conditionChatField
import com.twobits.given.data.DropOff
import com.twobits.given.data.DropOffWithItems
import com.twobits.given.data.GivenItem
import com.twobits.given.data.GivenRepository
import com.twobits.given.data.ReceiptFacts
import com.twobits.given.pro.GivenJobs
import com.twobits.items.DonationCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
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
    /** Barcodes scanned this time, looked up and waiting to be added to the bag. */
    val scanned: List<ScannedCode> = emptyList(),
    /** Photos taken or chosen and waiting to be read, so each can be cropped first. */
    val photos: List<File> = emptyList(),
)

/** One scanned barcode: still looking up, found in a catalogue, or unknown. */
data class ScannedCode(
    val code: String,
    val item: BarcodeItem? = null,
    val lookingUp: Boolean = true,
)

@HiltViewModel
class DropOffViewModel
    @Inject
    constructor(
        private val repository: GivenRepository,
        private val barcodes: BarcodeLookup,
        private val ai: AiRouter,
        private val chatStore: ItemChatStore,
        private val tasks: KitTasks,
    ) : ViewModel() {
        /** Tell me more for one item, as in Shelf Snap; made when the item's editor asks for it. */
        fun chatFor(itemId: Long): ItemChatSession = chats.getOrPut(itemId) { newChat(itemId) }

        /** One session per item while the screen lives, so a reply that lands after the chat closed isn't lost. */
        private val chats = mutableMapOf<Long, ItemChatSession>()

        private fun newChat(itemId: Long): ItemChatSession =
            ItemChatSession(
                scope = viewModelScope,
                store = chatStore,
                appName = "Given",
                key = chatKey(itemId),
                adapter = { ai.agent(GivenJobs.ITEM_CHAT) },
                subject = { currentItem(itemId)?.let(::chatSubject) },
                apply = { changes -> currentItem(itemId)?.let { repository.updateItem(applyChat(it, changes)) } },
            )

        private fun chatKey(itemId: Long) = "given-item-$itemId"

        private fun currentItem(itemId: Long): GivenItem? =
            mutableState.value.entry
                ?.items
                ?.firstOrNull { it.id == itemId }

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
            mutableState.update { it.copy(photos = it.photos + files, message = null) }
        }

        fun addPhoto(file: File) = mutableState.update { it.copy(photos = it.photos + file, message = null) }

        fun replacePhoto(
            index: Int,
            path: String,
        ) = mutableState.update { state -> state.copy(photos = state.photos.mapIndexed { i, f -> if (i == index) File(path) else f }) }

        fun removePhoto(index: Int) {
            val removed = mutableState.value.photos.getOrNull(index) ?: return
            repository.deletePhoto(removed)
            mutableState.update { state -> state.copy(photos = state.photos.filterIndexed { i, _ -> i != index }) }
        }

        /** Reads the photos waiting in the strip; they leave it once read. */
        fun readPhotos() {
            val id =
                mutableState.value.entry
                    ?.dropOff
                    ?.id ?: return
            val files = mutableState.value.photos
            if (files.isEmpty() || mutableState.value.reading) return
            val state = mutableState.value
            mutableState.update { it.copy(reading = true, message = null, needsKey = false) }
            viewModelScope.launch {
                try {
                    val added =
                        tasks.track("Reading your photos") {
                            repository.readPhotos(id, files, state.bag, onePerPhoto = state.bagMode) { saved ->
                                mutableState.update { it.copy(photos = it.photos - saved.toSet()) }
                            }
                        }
                    mutableState.update {
                        it.copy(
                            photos = it.photos - files.toSet(),
                            message = if (added == 0) "No items found in those photos. Add one by hand, or try a clearer photo." else null,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NoAiSourceException) {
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

        /** A barcode the camera read: looked up once, a second scan of the same code is ignored. */
        fun scanned(code: String) {
            if (mutableState.value.scanned.any { it.code == code }) return
            mutableState.update { it.copy(scanned = it.scanned + ScannedCode(code)) }
            viewModelScope.launch {
                val found = runCatching { barcodes.lookUp(code) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                mutableState.update { state -> state.copy(scanned = state.scanned.map { if (it.code == code) it.copy(item = found, lookingUp = false) else it }) }
            }
        }

        fun clearScanned() = mutableState.update { it.copy(scanned = emptyList()) }

        /** Adds the scanned items that were found to the current bag, valued at thrift prices from their names. */
        fun addScanned() {
            val id =
                mutableState.value.entry
                    ?.dropOff
                    ?.id ?: return
            val found = mutableState.value.scanned.mapNotNull { it.item }
            if (found.isEmpty()) return
            val bag = mutableState.value.bag
            mutableState.update { it.copy(reading = true, scanned = emptyList(), message = null) }
            viewModelScope.launch {
                try {
                    val problem = repository.addScanned(id, found, bag)
                    if (problem is NoAiSourceException) {
                        mutableState.update { it.copy(message = "Added ${found.size} items with no value yet. Set up AI to value them, or type each value in.", needsKey = true) }
                    } else if (problem != null) {
                        mutableState.update { it.copy(message = "Added ${found.size} items with no value yet, because valuing them failed: ${problem.message ?: problem.javaClass.simpleName}. Type each value in, or try again later.") }
                    }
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
            viewModelScope.launch {
                repository.deleteItem(item)
                chats.remove(item.id)
                withContext(Dispatchers.IO) { chatStore.clear(chatKey(item.id)) }
            }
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

/** A donated item as Tell me more sees it. */
internal fun chatSubject(item: GivenItem): ChatSubject =
    ChatSubject(
        name = item.name,
        fields =
            listOf(
                ChatField("name", "Name", item.name, "Short name, like 'Men's wool coat, size L'"),
                ChatField(
                    "category",
                    "Kind",
                    item.category,
                    "Kind: " + DonationCategory.entries.joinToString { "${it.wireId} (${it.label})" },
                    DonationCategory.entries.map { it.wireId },
                ),
                conditionChatField(item.condition),
                ChatField("quantity", "How many", item.quantity.toString(), "How many, a whole number"),
                ChatField("value_each", "Value of one", String.format(Locale.US, "%.2f", item.valueEach), "Thrift-store value of one, US dollars, a number"),
            ),
        context = "A donation; values are what a thrift store would charge for it. ${item.valueBasis}".trim(),
    )

/** [changes] from the chat written onto [item]; a number that doesn't read as one is left as it was. */
internal fun applyChat(
    item: GivenItem,
    changes: List<FieldChange>,
): GivenItem =
    changes.fold(item) { out, change ->
        when (change.key) {
            "name" -> out.copy(name = change.after.ifBlank { out.name })
            "category" -> out.copy(category = change.after)
            "condition" -> out.copy(condition = change.after)
            "quantity" ->
                out.copy(
                    quantity =
                        change.after
                            .filter(Char::isDigit)
                            .toIntOrNull()
                            ?.coerceAtLeast(1) ?: out.quantity,
                )
            "value_each" ->
                out.copy(
                    valueEach =
                        change.after
                            .replace("$", "")
                            .trim()
                            .toDoubleOrNull()
                            ?.coerceAtLeast(0.0) ?: out.valueEach,
                )
            else -> out
        }
    }
