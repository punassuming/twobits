package com.twobits.hoardr.data

import android.net.Uri
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.barcode.BarcodeItem
import com.twobits.appkit.value.ValueLookup
import com.twobits.hoardr.domain.TypeAgent
import com.twobits.hoardr.domain.TypeProposal
import com.twobits.hoardr.domain.encodeFields
import com.twobits.hoardr.domain.encodePhotos
import com.twobits.hoardr.domain.factsFor
import com.twobits.hoardr.domain.fields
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
        private val valueLookup: ValueLookup,
        private val alerts: HoardrAlerts,
    ) {
        private val reader = ItemReader(ai.model(HoardrJobs.ITEM_READ))
        private val agent = TypeAgent(ai.model(HoardrJobs.TYPE_AGENT))
        private val seedLock = Mutex()
        private val background = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private var seeded = false

        /** The built-in types go in once, as editable definitions like any other type. */
        suspend fun seedTypes() =
            seedLock.withLock {
                if (seeded) return@withLock
                val existing = dao.types().map { it.id }.toSet()
                BuiltInItemTypes.all.forEachIndexed { i, type ->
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
            val hints = types.mapNotNull { type -> type.readHints.takeIf { it.isNotBlank() }?.let { "${type.id}: $it" } }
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
        ): Int {
            val known = types().map { it.id }.toSet()
            val now = System.currentTimeMillis()
            val rows =
                keep.map { read ->
                    HoardItem(
                        typeId = read.kind.takeIf { it in known } ?: fallbackType,
                        name = read.name,
                        fieldsJson = encodeFields(read.fields),
                        condition = read.condition?.wireId.orEmpty(),
                        quantity = read.quantity,
                        // A shelf photo shows many items: each keeps the shelf photo as its picture.
                        photosJson = encodePhotos(if (shelf) batch.photos.take(1) else batch.photos),
                        valueLow = read.valueLow,
                        valueHigh = read.valueHigh,
                        value = read.estimate?.let { Math.round(it * 100) / 100.0 },
                        valueBasis = read.valueBasis,
                        valueCheckedAt = if (read.estimate != null) now else 0L,
                    )
                }
            dao.insertItems(rows)
            return rows.size
        }

        suspend fun addByHand(
            typeId: String,
            name: String,
        ): Long = dao.insertItems(listOf(HoardItem(typeId = typeId, name = name.trim()))).first()

        suspend fun updateItem(item: HoardItem) = dao.updateItem(item)

        suspend fun deleteItem(item: HoardItem) {
            dao.deleteItem(item)
            // A shelf photo can be shared by many items: it goes only once no other item uses it.
            item.photos().filter { dao.countUsingPhoto(it) == 0 }.forEach(photoFiles::delete)
        }

        /**
         * Looks the item's value up from marketplace listings for the same item, read in the
         * hidden browser, with the AI only picking which listings match. When none match, falls
         * back to an AI estimate from the photos and says so. Returns what happened, for the screen.
         */
        suspend fun refreshValue(id: Long): String {
            val item = dao.item(id) ?: return "This item is gone."
            val type = types().firstOrNull { it.id == item.typeId }
            val (sourced, note) = valueLookup.lookUp(factsFor(item, type))
            if (sourced != null) {
                val updated =
                    item.copy(
                        value = sourced.value,
                        valueLow = sourced.low,
                        valueHigh = sourced.high,
                        valueBasis = sourced.basis,
                        valueSourcesJson = json.encodeToString(ValueLookup.sourcesSerializer, sourced.sources),
                        valueCheckedAt = sourced.checkedAt,
                    )
                dao.updateItem(updated)
                dao.insertValuePoint(ValuePoint(itemId = id, at = sourced.checkedAt, value = sourced.value))
                alerts.checkPassed(item, updated)
                return "Value updated from ${sourced.sources.size} listings."
            }
            val estimate = estimateFromPhotos(item, type) ?: return "No matching listings, and no photo to estimate from. $note"
            val updated =
                item.copy(
                    value = estimate.estimate?.let { Math.round(it * 100) / 100.0 } ?: item.value,
                    valueLow = estimate.valueLow,
                    valueHigh = estimate.valueHigh,
                    valueBasis = "AI estimate from the photos; no matching listings found",
                    valueSourcesJson = "[]",
                    valueCheckedAt = System.currentTimeMillis(),
                )
            dao.updateItem(updated)
            updated.value?.let { dao.insertValuePoint(ValuePoint(itemId = id, at = updated.valueCheckedAt, value = it)) }
            alerts.checkPassed(item, updated)
            return "No matching listings, so this is an AI estimate from the photos."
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

        /** Looks values up for [ids] one after another, away from the screen. */
        fun lookUpValuesInBackground(ids: List<Long>) {
            background.launch { ids.take(MAX_BACKGROUND_LOOKUPS).forEach { runCatching { refreshValue(it) } } }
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

        private companion object {
            const val MAX_VALUE_PHOTOS = 3
            const val ALERT_REFRESH_MS = 7 * 24 * 60 * 60 * 1000L
            const val MAX_ALERT_REFRESHES = 3
            const val MAX_BACKGROUND_LOOKUPS = 40
            val json = Json { ignoreUnknownKeys = true }
        }
    }
