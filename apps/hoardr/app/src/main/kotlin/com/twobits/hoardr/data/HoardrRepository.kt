package com.twobits.hoardr.data

import android.net.Uri
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.barcode.BarcodeItem
import com.twobits.appkit.value.ValueLookup
import com.twobits.appkit.value.ValueResearch
import com.twobits.hoardr.domain.TypeAgent
import com.twobits.hoardr.domain.TypeProposal
import com.twobits.hoardr.domain.Unsorted
import com.twobits.hoardr.domain.encodeFields
import com.twobits.hoardr.domain.encodePhotos
import com.twobits.hoardr.domain.factsFor
import com.twobits.hoardr.domain.fields
import com.twobits.hoardr.domain.matches
import com.twobits.hoardr.domain.noListingsBasis
import com.twobits.hoardr.domain.photos
import com.twobits.hoardr.domain.scannedFields
import com.twobits.hoardr.pro.HoardrJobs
import com.twobits.items.BuiltInItemTypes
import com.twobits.items.ItemReader
import com.twobits.items.ItemType
import com.twobits.items.ItemTypes
import com.twobits.items.PhotoFiles
import com.twobits.items.ReadItem
import com.twobits.items.ReadRequest
import com.twobits.items.ValueBasis
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Items read off photos, waiting for the person to check them, with the photos they came from. */
data class ReadBatch(
    val items: List<ReadItem>,
    val photos: List<String>,
)

@Singleton
class HoardrRepository
    @Inject
    constructor(
        private val dao: HoardrDao,
        private val photoFiles: PhotoFiles,
        private val ai: AiRouter,
        private val valueResearch: ValueResearch,
        private val alerts: HoardrAlerts,
    ) {
        private val reader = ItemReader(ai.model(HoardrJobs.ITEM_READ))
        private val agent = TypeAgent(ai.model(HoardrJobs.TYPE_AGENT))
        private val seedLock = Mutex()
        private var seeded = false

        /** The built-in types go in once, as editable definitions like any other type. */
        suspend fun seedTypes() =
            seedLock.withLock {
                if (seeded) return@withLock
                val existing = dao.types().map { it.id }.toSet()
                (BuiltInItemTypes.all + Unsorted.type).forEachIndexed { i, type ->
                    if (type.id !in existing) dao.upsertType(ItemTypeRow(type.id, ItemTypes.encode(type), builtIn = true, position = i))
                }
                seeded = true
            }

        fun observeTypes(): Flow<List<ItemType>> = dao.observeTypes().map { rows -> rows.mapNotNull { runCatching { ItemTypes.parse(it.json) }.getOrNull() } }

        fun observeItems(): Flow<List<HoardItem>> = dao.observeItems()

        fun observeItem(id: Long): Flow<HoardItem?> = dao.observeItem(id)

        suspend fun types(): List<ItemType> = dao.types().mapNotNull { runCatching { ItemTypes.parse(it.json) }.getOrNull() }

        /** Saves a type after the app's checks; returns what's wrong instead when it doesn't pass. */
        suspend fun saveType(type: ItemType): List<String> {
            val problems = ItemTypes.problems(type)
            if (problems.isNotEmpty()) return problems
            val rows = dao.types()
            val old = rows.firstOrNull { it.id == type.id }
            dao.upsertType(ItemTypeRow(type.id, ItemTypes.encode(type), builtIn = old?.builtIn ?: false, position = old?.position ?: rows.size))
            return emptyList()
        }

        /** Deletes a type only when no item uses it; the agent never deletes. */
        suspend fun deleteType(id: String): Boolean {
            if (dao.countOfType(id) > 0) return false
            dao.deleteType(id)
            return true
        }

        suspend fun proposeType(description: String): TypeProposal = agent.propose(description, types())

        fun importPhoto(uri: Uri): File? = photoFiles.import(uri)

        /** Photos another app shared to Hoardr, waiting for the snap screen to read them. */
        private val shared =
            java.util.concurrent.atomic
                .AtomicReference<List<File>>(emptyList())

        fun offerShared(files: List<File>) = shared.set(files)

        fun takeShared(): List<File> = shared.getAndSet(emptyList())

        fun newCameraFile(): File = photoFiles.newCameraFile()

        val fileAuthority: String get() = photoFiles.authority

        /**
         * Reads items off [files]: one item seen from several sides, or a shelf of many. [typeId]
         * files them all under one type; null lets the AI pick each item's type.
         */
        suspend fun readPhotos(
            files: List<File>,
            typeId: String?,
            shelf: Boolean,
        ): ReadBatch {
            val types = types().filter { typeId == null || it.id == typeId }
            val images = files.mapNotNull { photoFiles.forAi(it) }
            if (images.isEmpty()) return ReadBatch(emptyList(), emptyList())
            // Unsorted's hint is the app's own, so a read always says what an unsorted item is.
            val hints = types.mapNotNull { type -> (if (type.id == Unsorted.ID) Unsorted.type.readHints else type.readHints).takeIf { it.isNotBlank() }?.let { "${type.id}: $it" } }
            val read =
                reader.read(
                    ReadRequest(
                        jpegImages = images,
                        kinds = types.map { it.id to it.name },
                        value = ValueBasis.RESALE,
                        fieldsByKind = types.associate { it.id to it.fields },
                        note = hints.joinToString(" "),
                        manyPerPhoto = shelf,
                    ),
                )
            return ReadBatch(read.map { if (typeId != null) it.copy(kind = typeId) else it }, files.map { it.path })
        }

        /** Saves the items the person kept from a read, each under its type, with the photos. */
        suspend fun saveRead(
            batch: ReadBatch,
            keep: List<ReadItem>,
            shelf: Boolean,
            fallbackType: String,
            boxId: Long? = null,
        ): Int {
            val known = types().map { it.id }.toSet()
            val now = System.currentTimeMillis()
            val rows =
                keep.map { read ->
                    val typeId = read.kind.takeIf { it in known } ?: fallbackType
                    // An unsorted item keeps what the read saw it as, so a new type can claim it later.
                    val fields = if (typeId == Unsorted.ID) Unsorted.withSeenAs(read) else read.fields
                    HoardItem(
                        typeId = typeId,
                        name = read.name,
                        fieldsJson = encodeFields(fields),
                        condition = read.condition?.wireId.orEmpty(),
                        quantity = read.quantity,
                        // A shelf photo shows many items: each keeps the shelf photo as its picture.
                        photosJson = encodePhotos(if (shelf) batch.photos.take(1) else batch.photos),
                        valueLow = read.valueLow,
                        valueHigh = read.valueHigh,
                        value = read.estimate?.let { Math.round(it * 100) / 100.0 },
                        valueBasis = read.valueBasis,
                        valueCheckedAt = if (read.estimate != null) now else 0L,
                        boxId = boxId,
                    )
                }
            dao.insertItems(rows)
            return rows.size
        }

        /** Unsorted items that [type] fits, for "Also from your photos" on a new type. */
        suspend fun unsortedFitting(type: ItemType): List<HoardItem> = Unsorted.fitting(dao.items(), type)

        /** Moves items into another type, dropping the unsorted note. */
        suspend fun moveItems(
            ids: Collection<Long>,
            typeId: String,
        ) {
            dao.items().filter { it.id in ids }.forEach { item ->
                dao.updateItem(item.copy(typeId = typeId, fieldsJson = encodeFields(item.fields() - Unsorted.SEEN_AS)))
            }
        }

        suspend fun addByHand(
            typeId: String,
            name: String,
        ): Long = dao.insertItems(listOf(HoardItem(typeId = typeId, name = name.trim()))).first()

        suspend fun updateItem(item: HoardItem) = dao.updateItem(item)

        suspend fun deleteItem(item: HoardItem) {
            if (item.typeId == BOXES) dao.emptyBox(item.id)
            dao.deleteValuePoints(item.id)
            dao.deleteItem(item)
            // A shelf photo can be shared by many items: it goes only once no other item uses it.
            item.photos().filter { dao.countUsingPhoto(it) == 0 }.forEach(photoFiles::delete)
        }

        /**
         * Looks the item's value up from marketplace listings for the same item, read in the
         * hidden browser. The research agent picks which listings match and may search again with
         * other words; the value is worked out from their prices. When none match, falls
         * back to an AI estimate from the photos and says so. Returns what happened, for the screen.
         */
        suspend fun refreshValue(id: Long): String {
            val item = dao.item(id) ?: return "This item is gone."
            val type = types().firstOrNull { it.id == item.typeId }
            val (sourced, note) = valueResearch.lookUp(factsFor(item, type))
            if (sourced != null) {
                // A lookup takes up to a couple of minutes: save onto the item as it is now, so a chat
                // change, a crop or an edit made meanwhile isn't overwritten.
                val current = dao.item(id) ?: return "This item is gone."
                val updated =
                    current.copy(
                        value = sourced.value,
                        valueLow = sourced.low,
                        valueHigh = sourced.high,
                        valueBasis = sourced.basis,
                        valueSourcesJson = json.encodeToString(ValueLookup.sourcesSerializer, sourced.sources),
                        valueCheckedAt = sourced.checkedAt,
                    )
                dao.updateItem(updated)
                dao.insertValuePoint(ValuePoint(itemId = id, at = sourced.checkedAt, value = sourced.value))
                // A value from close variants isn't this item's own, so it sets off no alert.
                if (!sourced.close) alerts.checkPassed(current, updated)
                return "Value updated from ${sourced.sources.size} listings."
            }
            val estimate = estimateFromPhotos(item, type) ?: return "No matching listings, and no photo to estimate from. $note"
            val latest = dao.item(id) ?: return "This item is gone."
            val updated =
                latest.copy(
                    value = estimate.estimate?.let { Math.round(it * 100) / 100.0 } ?: latest.value,
                    valueLow = estimate.valueLow,
                    valueHigh = estimate.valueHigh,
                    valueBasis = noListingsBasis(note),
                    valueSourcesJson = "[]",
                    valueCheckedAt = System.currentTimeMillis(),
                )
            dao.updateItem(updated)
            updated.value?.let { dao.insertValuePoint(ValuePoint(itemId = id, at = updated.valueCheckedAt, value = it)) }
            // No alert on a guess: an alert says what listings show, so it waits for sourced values.
            return "No matching listings, so this is an AI estimate from the photos. ${note.take(NOTE_CHARS)}".trim()
        }

        /** Items with a value alert get a fresh lookup when their value is a week old, a few at a time. */
        suspend fun refreshAlertedValues(now: Long = System.currentTimeMillis()) {
            dao
                .itemsWithAlerts()
                .filter { now - it.valueCheckedAt > ALERT_REFRESH_MS }
                .sortedBy { it.valueCheckedAt }
                .take(MAX_ALERT_REFRESHES)
                .forEach { runCatching { refreshValue(it.id) } }
        }

        /** Adds scanned items to [type], each with its catalogue details. Returns their ids. */
        suspend fun addScanned(
            type: ItemType,
            found: List<BarcodeItem>,
        ): List<Long> =
            dao.insertItems(
                found.map { item ->
                    val (name, fields) = scannedFields(item, type)
                    HoardItem(typeId = type.id, name = name, fieldsJson = encodeFields(fields), notes = "Added by barcode (${item.source})")
                },
            )

        /** Every box (items of the Boxes type), by number. */
        fun observeBoxes(): Flow<List<HoardItem>> = dao.observeItems().map { items -> items.filter { it.typeId == BOXES }.sortedBy { it.fields()["box_number"]?.toIntOrNull() ?: Int.MAX_VALUE } }

        fun observeInBox(boxId: Long): Flow<List<HoardItem>> = dao.observeInBox(boxId)

        /** A new box numbered after the highest, going to [room]. */
        suspend fun addBox(room: String): Long {
            val next = (dao.items().filter { it.typeId == BOXES }.maxOfOrNull { it.fields()["box_number"]?.toIntOrNull() ?: 0 } ?: 0) + 1
            return dao
                .insertItems(listOf(HoardItem(typeId = BOXES, name = "Box $next", fieldsJson = encodeFields(mapOf("box_number" to "$next", "room" to room)))))
                .first()
        }

        suspend fun boxByNumber(number: Int): HoardItem? = dao.items().firstOrNull { it.typeId == BOXES && it.fields()["box_number"]?.toIntOrNull() == number }

        suspend fun putInBox(
            item: HoardItem,
            boxId: Long?,
        ) = dao.updateItem(item.copy(boxId = boxId))

        suspend fun setUnpacked(
            box: HoardItem,
            unpacked: Boolean,
        ) = dao.updateItem(box.copy(fieldsJson = encodeFields(box.fields() + ("unpacked" to if (unpacked) "yes" else ""))))

        /** Packed items matching [query], each with its box, for "Which box has the kettle?". */
        suspend fun findInBoxes(query: String): List<Pair<HoardItem, HoardItem>> {
            val items = dao.items()
            val boxes = items.filter { it.typeId == BOXES }.associateBy { it.id }
            val packed = items.mapNotNull { item -> item.boxId?.let { boxes[it] }?.let { box -> item to box } }
            // A box's own contents list counts too, for boxes packed from a photo of their contents.
            val byContents = boxes.values.filter { matches(it, query) && query.isNotBlank() }.map { it to it }
            return (packed.filter { matches(it.first, query) } + byContents).distinctBy { it.first.id }
        }

        fun observeValuePoints(itemId: Long): Flow<List<ValuePoint>> = dao.observeValuePoints(itemId)

        suspend fun setAlert(
            item: HoardItem,
            above: Double?,
        ) = dao.updateItem(item.copy(alertAbove = above))

        private suspend fun estimateFromPhotos(
            item: HoardItem,
            type: ItemType?,
        ): ReadItem? {
            val images = item.photos().mapNotNull { photoFiles.forAi(File(it)) }.take(MAX_VALUE_PHOTOS)
            if (images.isEmpty()) return null
            val facts = (listOf("name: ${item.name}") + item.fields().map { (k, v) -> "$k: $v" } + listOf("condition: ${item.condition}")).joinToString("; ")
            return reader
                .read(
                    ReadRequest(
                        jpegImages = images,
                        kinds = listOfNotNull(type?.let { it.id to it.name }),
                        value = ValueBasis.RESALE,
                        note = "This is one item: $facts",
                        manyPerPhoto = false,
                    ),
                ).firstOrNull()
        }

        /** Sets one field and keeps the rest. */
        suspend fun setField(
            item: HoardItem,
            key: String,
            value: String,
        ) {
            dao.updateItem(item.copy(fieldsJson = encodeFields(item.fields() + (key to value))))
        }

        companion object {
            private const val MAX_VALUE_PHOTOS = 3
            private const val ALERT_REFRESH_MS = 7 * 24 * 60 * 60 * 1000L
            private const val MAX_ALERT_REFRESHES = 3
            private const val NOTE_CHARS = 200

            /** The most value lookups one tap starts, so a big scan can't spend the month's allowance at once. */
            const val MAX_BATCH_LOOKUPS = 10
            private const val BOXES = "boxes"
            private val json = Json { ignoreUnknownKeys = true }
        }
    }
