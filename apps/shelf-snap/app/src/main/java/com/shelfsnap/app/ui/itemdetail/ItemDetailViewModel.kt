package com.shelfsnap.app.ui.itemdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shelfsnap.app.data.chat.ItemChatStore
import com.shelfsnap.app.data.listing.ListingCopy
import com.shelfsnap.app.data.listing.ListingCopyGenerator
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.ListingStatus
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.PlatformListing
import com.shelfsnap.app.data.model.VisionModel
import com.shelfsnap.app.data.model.displayTitle
import com.shelfsnap.app.data.model.displayTitleFallback
import com.shelfsnap.app.data.remote.MarketResearchOutcome
import com.shelfsnap.app.data.remote.MarketResearchProgressTracker
import com.shelfsnap.app.data.remote.addingListing
import com.shelfsnap.app.data.remote.addingPage
import com.shelfsnap.app.data.remote.cantUsePageReason
import com.shelfsnap.app.data.remote.droppingPage
import com.shelfsnap.app.data.remote.researchExportJson
import com.shelfsnap.app.data.remote.search.ResearchTabSession
import com.shelfsnap.app.data.remote.search.ResearchTabTracker
import com.shelfsnap.app.data.repository.ItemRepository
import com.twobits.debuglog.DebugLogStore
import com.twobits.items.crop.PhotoCropper
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.ResearchTab
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** Tabs in the v2 item-detail screen. */
enum class DetailTab { DETAILS, MARKET, LIST }

/** What the last Save draft or Confirm tap did, so the screen can say so. */
enum class SaveResult { DRAFT_SAVED, CONFIRMED }

/** One finished save; [at] tells two taps of the same button apart so each gets its message. */
data class SaveNotice(
    val result: SaveResult,
    val at: Long,
)

data class ItemDetailUiState(
    val item: Item? = null,
    val tab: DetailTab = DetailTab.DETAILS,
    val isLoading: Boolean = true,
    val isAnalysing: Boolean = false,
    val isResearching: Boolean = false,
    /** Research has the AI check each listing (AI settings; on by default since Dec 31). */
    val aiReview: Boolean = true,
    val isCrossListing: Boolean = false,
    val isSaved: Boolean = false,
    /** Set when Save draft or Confirm finishes; the screen reports it once and clears it. */
    val saveNotice: SaveNotice? = null,
    val isDeleted: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    /** What the last add or drop in the research tray did, shown under the tray. */
    val trayMessage: String? = null,
    val navigateToListingSummary: Boolean = false,
    val refiningPlatforms: Set<String> = emptySet(),
    val isRefiningAll: Boolean = false,
    // Editable field mirrors
    val editTitle: String = "",
    // True once the user has actually typed into the title field this load, as opposed to it
    // merely being pre-filled with the displayTitle fallback for a blank persisted title.
    val titleEdited: Boolean = false,
    // True when editTitle holds a value derived from a completed re-analysis (rather than a
    // stale load-time fallback) and so must be persisted even though the user didn't type it.
    val titleNeedsPersist: Boolean = false,
    val editCategory: String = "",
    val editBrand: String = "",
    val editModel: String = "",
    val editDescription: String = "",
    val editCondition: Condition = Condition.GOOD,
    val editSize: String = "",
    val editColor: String = "",
    val editQuantity: String = "1",
    val editOriginalPrice: String = "",
    val editTags: List<String> = emptyList(),
    val editEstimatedValue: String = "0.00",
    val showPhotoViewer: Boolean = false,
    val viewerPhotoIndex: Int = 0,
    val editPrimaryPhotoIndex: Int = 0,
    val visionSource: String = "byok",
    val overrideVisionModel: VisionModel? = null,
    val lastAnalysisModel: VisionModel? = null,
    /** True once edits are saved and the item chat can open; the screen navigates and clears it. */
    val openChat: Boolean = false,
)

@HiltViewModel
class ItemDetailViewModel
    @Inject
    constructor(
        private val repository: ItemRepository,
        private val marketResearchProgressTracker: MarketResearchProgressTracker,
        private val researchTabTracker: ResearchTabTracker,
        private val debugLogStore: DebugLogStore,
        private val chatStore: ItemChatStore,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(ItemDetailUiState())

        /** Tray edits save one at a time; see [saveResearch]. */
        private val trayEdits = Mutex()
        val uiState: StateFlow<ItemDetailUiState> = _uiState.asStateFlow()

        /** The research tray of the run in flight: the pages the in-app browser has open or has read. */
        val liveTray: StateFlow<ResearchTabSession?> = researchTabTracker.session

        init {
            viewModelScope.launch {
                repository.observeAiReviewRuns().collect { on -> _uiState.update { it.copy(aiReview = on) } }
            }
            // A research run outlives this screen (see researchPrice), so the screen follows the
            // tracker rather than its own coroutine: the spinner shows while this item's run is
            // in flight, and a run that finishes while the screen is open refreshes it.
            viewModelScope.launch {
                marketResearchProgressTracker.state.collect { state ->
                    val id = _uiState.value.item?.id ?: return@collect
                    _uiState.update { it.copy(isResearching = state?.itemId == id) }
                }
            }
            viewModelScope.launch {
                marketResearchProgressTracker.outcomes.collect { outcome ->
                    val item = _uiState.value.item ?: return@collect
                    if (outcome.itemId != item.id) return@collect
                    marketResearchProgressTracker.takeUnseenError(item.id)
                    applyOutcome(outcome)
                }
            }
        }

        private fun applyOutcome(outcome: MarketResearchOutcome) {
            val research = outcome.research
            if (research == null) {
                _uiState.update { it.copy(error = outcome.error) }
                return
            }
            _uiState.update {
                it.copy(
                    item = it.item?.copy(marketResearch = research, updatedAt = System.currentTimeMillis()),
                    // If the model proposed an overall price and the user hasn't typed one, surface it.
                    editEstimatedValue = outcome.suggestedValue?.let { v -> "%.2f".format(v) } ?: it.editEstimatedValue,
                )
            }
        }

        fun load(itemId: Long) {
            viewModelScope.launch {
                val item = repository.getById(itemId)
                if (item != null) {
                    val source = repository.getVisionSource()
                    val researching = marketResearchProgressTracker.state.value?.itemId == itemId
                    // A run that failed after the user left the item is shown when they come back.
                    val missedError = marketResearchProgressTracker.takeUnseenError(itemId)
                    _uiState.update {
                        it.copyFromItem(item).copy(
                            visionSource = source,
                            isResearching = researching,
                            error = missedError ?: it.error,
                        )
                    }
                } else {
                    _uiState.update { it.copy(isLoading = false, error = "Item not found") }
                }
            }
        }

        private fun ItemDetailUiState.copyFromItem(item: Item) =
            copy(
                item = item,
                isLoading = false,
                // Pre-migration rows have a blank persisted title; displayTitle falls back to
                // brand+model/category so the field isn't empty on first edit. titleEdited stays
                // false until the user actually types, so an untouched fallback isn't persisted.
                editTitle = item.displayTitle,
                titleEdited = false,
                titleNeedsPersist = false,
                editCategory = item.category,
                editBrand = item.brand,
                editModel = item.model,
                editDescription = item.description,
                editCondition = item.condition,
                editSize = item.size,
                editColor = item.color,
                editQuantity = item.quantity.toString(),
                editOriginalPrice = if (item.originalPrice > 0) "%.2f".format(item.originalPrice) else "",
                editTags = item.tags,
                editEstimatedValue = "%.2f".format(item.estimatedValue),
                editPrimaryPhotoIndex = item.primaryPhotoIndex,
            )

        fun selectTab(tab: DetailTab) = _uiState.update { it.copy(tab = tab) }

        fun onOverrideVisionModelChange(model: VisionModel) = _uiState.update { it.copy(overrideVisionModel = model) }

        fun reanalyse() {
            val item = _uiState.value.item ?: return
            val modelOverride = _uiState.value.overrideVisionModel
            viewModelScope.launch {
                _uiState.update { it.copy(isAnalysing = true, error = null) }
                val result = repository.analysePhotos(item.photoPaths, modelOverride, item.primaryPhotoIndex)
                if (result.error != null) {
                    _uiState.update { it.copy(isAnalysing = false, error = result.error) }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isAnalysing = false,
                        // A fresh analysis's brand/model/category should refresh the title too,
                        // unless the user already typed one themselves. The refreshed value must
                        // actually be saved on the next persist() — titleNeedsPersist carries that
                        // signal since titleEdited is reserved for "the user typed this".
                        editTitle =
                            if (it.titleEdited) {
                                it.editTitle
                            } else {
                                result.title.ifBlank {
                                    displayTitleFallback(result.brand, result.model, result.category)
                                }
                            },
                        titleNeedsPersist = !it.titleEdited,
                        editCategory = result.category,
                        editBrand = result.brand,
                        editModel = result.model,
                        editDescription = result.description,
                        editTags = result.tags,
                        editCondition = result.condition,
                        editEstimatedValue = "%.2f".format(result.estimatedValue),
                        item = item.copy(confidencePercent = result.confidencePercent, executionMode = result.executionMode),
                        lastAnalysisModel = modelOverride ?: VisionModel.default,
                    )
                }
            }
        }

        /**
         * Runs price research and saves the result on the item.
         *
         * The run, its save and its outcome all happen on the tracker's scope, not this screen's:
         * a phone test left the item mid-run and the result was dropped, because the save used
         * to wait here and this coroutine is cancelled when the screen closes. The research is
         * saved onto the item as it is in the database at the end, so only `marketResearch`
         * changes and edits made meanwhile aren't overwritten.
         */
        fun researchPrice() {
            val current = currentEditedItem() ?: return
            if (marketResearchProgressTracker.state.value?.itemId == current.id) return
            _uiState.update { it.copy(isResearching = true, error = null) }
            researchTabTracker.start(current.id)
            _uiState.update { it.copy(trayMessage = null) }
            marketResearchProgressTracker.launchResearch(current.id) { onProgress ->
                val outcome =
                    try {
                        val result = repository.researchPrice(current, onProgress)
                        if (result.error != null) {
                            MarketResearchOutcome(current.id, error = result.error)
                        } else {
                            repository.saveMarketResearch(current.id, result.research)
                            MarketResearchOutcome(current.id, research = result.research, suggestedValue = result.suggestedValue)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        MarketResearchOutcome(current.id, error = "Research failed: ${e.message ?: e.javaClass.simpleName}")
                    }
                marketResearchProgressTracker.publish(outcome)
            }
        }

        /**
         * Saves the model you picked from "Which one is yours?" and researches again with it, so
         * the run searches that model on every marketplace and matches its listings.
         */
        fun pickModel(model: String) {
            val edited = currentEditedItem() ?: return
            if (_uiState.value.isResearching) return
            val updated = edited.copy(model = model, updatedAt = System.currentTimeMillis())
            _uiState.update { it.copy(editModel = model) }
            viewModelScope.launch {
                repository.update(updated)
                _uiState.update { it.copy(item = updated) }
                researchPrice()
            }
        }

        /**
         * Adds the listing page you opened from the research tray to the price, when it shows a
         * price Shelf Snap can use, and says what happened.
         */
        fun useListingPage(
            url: String,
            data: ListingPageData?,
        ) {
            val item = _uiState.value.item ?: return
            // The run saves its own result when it ends, which would drop a page added meanwhile.
            if (_uiState.value.isResearching) {
                _uiState.update { it.copy(trayMessage = "Pages can be added once the research finishes.") }
                return
            }
            val reason = cantUsePageReason(url, data)
            if (reason != null || data == null) {
                _uiState.update { it.copy(trayMessage = reason) }
                return
            }
            saveResearch(item.id, { it.addingPage(url, data) }) { research ->
                "Added at $%.2f. The price is now $%.2f.".format(data.price, research.averageSoldPrice)
            }
        }

        /**
         * Writes everything this item's last research kept to a JSON file in the app's cache, for
         * Debug info's export; null when there's no research or the file can't be written.
         */
        suspend fun writeResearchExport(cacheDir: File): File? {
            val item = _uiState.value.item?.takeIf { it.marketResearch.retrievedAt > 0L } ?: return null
            return withContext(Dispatchers.IO) {
                runCatching {
                    val json = researchExportJson(item, debugLogStore.readAll())
                    File(cacheDir, "research-export-${item.id}.json").apply { writeText(json) }
                }.getOrNull()
            }
        }

        /** Counts a listing from the research tray at the price the research found, with one tap. */
        fun addListing(tab: ResearchTab) {
            val item = _uiState.value.item ?: return
            if (_uiState.value.isResearching) return
            val price = tab.price?.takeIf { tab.canAdd } ?: return
            saveResearch(item.id, { it.addingListing(tab) ?: it }) { research ->
                "Added at $%.2f. The price is now $%.2f.".format(price, research.averageSoldPrice)
            }
        }

        /** Drops a listing from the price, from the research tray. */
        fun dropListing(url: String) {
            val item = _uiState.value.item ?: return
            if (_uiState.value.isResearching) return
            saveResearch(item.id, { it.droppingPage(url) }) { research ->
                if (research.comps.isEmpty()) "Dropped. No listings are left to price from." else "Dropped. The price is now $%.2f.".format(research.averageSoldPrice)
            }
        }

        /**
         * Saves one tray edit. Edits run one at a time, each on the research the last one saved, so
         * two quick drops don't each start from the same research and undo each other (Codex on #256).
         */
        private fun saveResearch(
            itemId: Long,
            edit: (MarketResearch) -> MarketResearch,
            message: (MarketResearch) -> String,
        ) {
            viewModelScope.launch {
                trayEdits.withLock {
                    val current = _uiState.value.item?.takeIf { it.id == itemId } ?: return@withLock
                    val saved = repository.saveMarketResearch(itemId, edit(current.marketResearch)) ?: return@withLock
                    _uiState.update { it.copy(item = it.item?.copy(marketResearch = saved.marketResearch), trayMessage = message(saved.marketResearch)) }
                }
            }
        }

        /** Applies a platform's suggested price to the editable asking-price field. */
        fun applySuggestedPrice(price: Double) = _uiState.update { it.copy(editEstimatedValue = "%.2f".format(price), tab = DetailTab.DETAILS) }

        fun onTitleChange(value: String) = _uiState.update { it.copy(editTitle = value, titleEdited = true) }

        fun onCategoryChange(value: String) = _uiState.update { it.copy(editCategory = value) }

        fun onBrandChange(value: String) = _uiState.update { it.copy(editBrand = value) }

        fun onModelChange(value: String) = _uiState.update { it.copy(editModel = value) }

        fun onDescriptionChange(value: String) = _uiState.update { it.copy(editDescription = value) }

        fun onConditionChange(value: Condition) = _uiState.update { it.copy(editCondition = value) }

        fun onSizeChange(value: String) = _uiState.update { it.copy(editSize = value) }

        fun onColorChange(value: String) = _uiState.update { it.copy(editColor = value) }

        fun onQuantityChange(value: String) = _uiState.update { it.copy(editQuantity = value) }

        fun onOriginalPriceChange(value: String) = _uiState.update { it.copy(editOriginalPrice = value) }

        fun onEstimatedValueChange(value: String) = _uiState.update { it.copy(editEstimatedValue = value) }

        fun addTag(tag: String) {
            val clean = tag.trim().lowercase()
            if (clean.isBlank()) return
            _uiState.update {
                if (it.editTags.contains(clean)) {
                    it
                } else {
                    it.copy(editTags = it.editTags + clean)
                }
            }
        }

        fun removeTag(tag: String) = _uiState.update { it.copy(editTags = it.editTags - tag) }

        /** Builds an Item from the current item + edited fields (without persisting). */
        private fun currentEditedItem(): Item? {
            val state = _uiState.value
            val item = state.item ?: return null
            return item.copy(
                // Only overwrite the persisted title once the user has actually edited it, or a
                // completed re-analysis produced a fresh one — otherwise a blank persisted title
                // (pre-migration rows) would freeze onto whatever displayTitle fallback happened
                // to be showing at load time, even when the user only edited an unrelated field.
                title = if (state.titleEdited || state.titleNeedsPersist) state.editTitle else item.title,
                category = state.editCategory,
                brand = state.editBrand,
                model = state.editModel,
                description = state.editDescription,
                condition = state.editCondition,
                size = state.editSize,
                color = state.editColor,
                quantity = state.editQuantity.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                originalPrice = state.editOriginalPrice.toDoubleOrNull() ?: 0.0,
                tags = state.editTags,
                estimatedValue = state.editEstimatedValue.toDoubleOrNull() ?: 0.0,
                primaryPhotoIndex = state.editPrimaryPhotoIndex,
            )
        }

        /** Saves edits and marks the item as confirmed (no longer a draft). */
        fun confirm() = persist(asDraft = false)

        /** Saves edits without confirming (stays as draft). */
        fun saveDraft() = persist(asDraft = true)

        private fun persist(asDraft: Boolean) {
            val edited = currentEditedItem() ?: return
            viewModelScope.launch {
                val updated = edited.copy(isDraft = asDraft, updatedAt = System.currentTimeMillis())
                repository.update(updated)
                _uiState.update {
                    it.copy(
                        item = updated,
                        isSaved = true,
                        saveNotice = SaveNotice(if (asDraft) SaveResult.DRAFT_SAVED else SaveResult.CONFIRMED, updated.updatedAt),
                    )
                }
            }
        }

        fun clearSaveNotice(notice: SaveNotice) = _uiState.update { if (it.saveNotice == notice) it.copy(saveNotice = null) else it }

        /** Cross-lists the item on the given platforms, generating DRAFT listings with copy. */
        fun crossList(platforms: Set<Platform>) {
            val item = _uiState.value.item ?: return
            if (platforms.isEmpty()) return
            viewModelScope.launch {
                _uiState.update { it.copy(isCrossListing = true) }
                val asking = _uiState.value.editEstimatedValue.toDoubleOrNull() ?: item.estimatedValue
                val newListings =
                    platforms
                        .filter { p -> item.listings.none { it.platformKey == p.key && it.status != ListingStatus.UNLISTED } }
                        .map { p ->
                            val copy = ListingCopyGenerator.generate(item, p)
                            PlatformListing(
                                platformKey = p.key,
                                status = ListingStatus.DRAFT,
                                price = item.marketResearch.suggestedPrices[p.key] ?: asking,
                                title = copy.title,
                                description = copy.description,
                                condition = copy.condition,
                                shipping = copy.shipping,
                            )
                        }
                val updated =
                    item.copy(
                        listings = item.listings.filter { it.status != ListingStatus.UNLISTED } + newListings,
                        updatedAt = System.currentTimeMillis(),
                    )
                repository.update(updated)
                _uiState.update { it.copy(item = updated, isCrossListing = false, navigateToListingSummary = true) }
            }
        }

        fun clearNavigateToListingSummary() = _uiState.update { it.copy(navigateToListingSummary = false) }

        /** Flips a DRAFT or ACTIVE listing to UNLISTED. */
        fun unlistPlatform(platformKey: String) {
            val item = _uiState.value.item ?: return
            viewModelScope.launch {
                val updated =
                    item.copy(
                        listings =
                            item.listings.map { l ->
                                if (l.platformKey == platformKey) l.copy(status = ListingStatus.UNLISTED) else l
                            },
                        updatedAt = System.currentTimeMillis(),
                    )
                repository.update(updated)
                _uiState.update { it.copy(item = updated) }
            }
        }

        /** Promotes a DRAFT listing to ACTIVE (user has published it on the platform). */
        fun markListingActive(platformKey: String) {
            val item = _uiState.value.item ?: return
            viewModelScope.launch {
                val updated =
                    item.copy(
                        listings =
                            item.listings.map { l ->
                                if (l.platformKey == platformKey) l.copy(status = ListingStatus.ACTIVE) else l
                            },
                        updatedAt = System.currentTimeMillis(),
                    )
                repository.update(updated)
                _uiState.update { it.copy(item = updated) }
            }
        }

        /** AI-refines the listing copy for one platform using the current item fields. */
        fun refineListing(platformKey: String) {
            viewModelScope.launch {
                _uiState.update { it.copy(error = null) }
                val error = refineListingInternal(platformKey)
                if (error != null) _uiState.update { it.copy(error = error) }
            }
        }

        /**
         * Does the actual refine for one platform: reads the current item/listing fresh from
         * [_uiState] (so a call from [refineAllListings]'s loop sees the previous platform's
         * update already applied, not a value captured once before the loop started), calls the
         * engine, persists the result. Returns the failure message, or null on success — the
         * caller decides how to surface it, rather than this function writing `error` itself:
         * [refineListing] sets it directly for one tap, [refineAllListings] aggregates it across
         * every platform in the batch. Letting each call in a loop set `error` independently
         * would mean a later platform's success silently overwrites an earlier one's failure
         * with null.
         */
        private suspend fun refineListingInternal(platformKey: String): String? {
            val item = _uiState.value.item ?: return null
            val platform = Platform.fromKey(platformKey) ?: return null
            val listing = item.listings.firstOrNull { it.platformKey == platformKey } ?: return null
            _uiState.update { it.copy(refiningPlatforms = it.refiningPlatforms + platformKey) }
            val current =
                ListingCopy(
                    title = listing.title ?: "",
                    description = listing.description ?: "",
                    condition = listing.condition ?: "",
                    shipping = listing.shipping ?: "",
                )
            val refined = repository.refineListing(item, platform, current)
            val refinedCopy = refined.listing
            val updatedItem =
                item.copy(
                    listings =
                        item.listings.map { l ->
                            if (l.platformKey == platformKey) {
                                l.copy(
                                    title = refinedCopy.title,
                                    description = refinedCopy.description,
                                    condition = refinedCopy.condition,
                                    shipping = refinedCopy.shipping,
                                )
                            } else {
                                l
                            }
                        },
                    updatedAt = System.currentTimeMillis(),
                )
            repository.update(updatedItem)
            _uiState.update { it.copy(item = updatedItem, refiningPlatforms = it.refiningPlatforms - platformKey) }
            return refined.error
        }

        /** AI-refines listing copy for all DRAFT listings, one at a time, aggregating any failures. */
        fun refineAllListings() {
            val item = _uiState.value.item ?: return
            val draftKeys = item.listings.filter { it.status == ListingStatus.DRAFT }.map { it.platformKey }
            if (draftKeys.isEmpty()) return
            viewModelScope.launch {
                _uiState.update { it.copy(isRefiningAll = true, error = null) }
                val errors = mutableListOf<String>()
                draftKeys.forEach { key -> refineListingInternal(key)?.let { errors += it } }
                val errorSummary = errors.distinct().joinToString("\n").ifBlank { null }
                _uiState.update { it.copy(isRefiningAll = false, error = errorSummary) }
            }
        }

        /** Flips a platform listing from ACTIVE → SOLD and persists. */
        fun markSold(platformKey: String) {
            val item = _uiState.value.item ?: return
            viewModelScope.launch {
                val updated =
                    item.copy(
                        listings =
                            item.listings.map { l ->
                                if (l.platformKey == platformKey) l.copy(status = ListingStatus.SOLD) else l
                            },
                        updatedAt = System.currentTimeMillis(),
                    )
                repository.update(updated)
                _uiState.update { it.copy(item = updated) }
            }
        }

        fun setListingUrl(
            platformKey: String,
            url: String,
        ) {
            val item = _uiState.value.item ?: return
            viewModelScope.launch {
                val updated =
                    item.copy(
                        listings =
                            item.listings.map { l ->
                                if (l.platformKey == platformKey) {
                                    l.copy(listingUrl = url.trim().takeIf { it.isNotBlank() })
                                } else {
                                    l
                                }
                            },
                        updatedAt = System.currentTimeMillis(),
                    )
                repository.update(updated)
                _uiState.update { it.copy(item = updated) }
            }
        }

        fun delete() {
            val item = _uiState.value.item ?: return
            viewModelScope.launch {
                repository.delete(item.id)
                chatStore.delete(item.id)
                _uiState.update { it.copy(isDeleted = true) }
            }
        }

        fun setPrimaryPhoto(index: Int) = _uiState.update { it.copy(editPrimaryPhotoIndex = index) }

        /**
         * Puts a cropped photo (or, after Full photo, the original) in place of the photo at
         * [index] and saves only the photo list, so unsaved field edits stay as they are. The
         * crop it replaces is deleted; an original photo never is.
         */
        fun replacePhoto(
            index: Int,
            newPath: String,
        ) {
            val item = _uiState.value.item ?: return
            val old = item.photoPaths.getOrNull(index) ?: return
            if (old == newPath) return
            viewModelScope.launch {
                val saved = repository.getById(item.id) ?: item
                val photos = saved.photoPaths.toMutableList()
                val at = photos.indexOf(old).takeIf { it >= 0 } ?: index.coerceAtMost(photos.lastIndex)
                if (at < 0) return@launch
                photos[at] = newPath
                repository.update(saved.copy(photoPaths = photos, updatedAt = System.currentTimeMillis()))
                _uiState.update { state ->
                    state.copy(item = state.item?.let { cur -> cur.copy(photoPaths = cur.photoPaths.map { if (it == old) newPath else it }) })
                }
                withContext(Dispatchers.IO) { PhotoCropper.deleteIfCrop(old) }
            }
        }

        /** Saves the fields as they are (keeping draft or confirmed) so the item chat starts from them. */
        fun openChat() {
            val edited = currentEditedItem() ?: return
            viewModelScope.launch {
                val updated = edited.copy(updatedAt = System.currentTimeMillis())
                repository.update(updated)
                _uiState.update { it.copy(item = updated, openChat = true) }
            }
        }

        fun chatOpened() = _uiState.update { it.copy(openChat = false) }

        /** Reads the item again after the chat changed it, so the fields show what the chat wrote. */
        fun reload() {
            val id = _uiState.value.item?.id ?: return
            viewModelScope.launch {
                val item = repository.getById(id) ?: return@launch
                _uiState.update { it.copyFromItem(item) }
            }
        }

        fun openPhotoViewer(index: Int) = _uiState.update { it.copy(showPhotoViewer = true, viewerPhotoIndex = index) }

        fun closePhotoViewer() = _uiState.update { it.copy(showPhotoViewer = false) }

        fun clearError() = _uiState.update { it.copy(error = null) }

        fun clearMessage() = _uiState.update { it.copy(message = null) }
    }
