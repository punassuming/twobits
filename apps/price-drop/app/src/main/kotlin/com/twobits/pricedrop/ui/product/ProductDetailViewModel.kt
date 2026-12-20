package com.twobits.pricedrop.ui.product

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.pricedrop.data.model.Activity
import com.twobits.pricedrop.data.model.Coupon
import com.twobits.pricedrop.data.model.Drop
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.PriceEvent
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.repository.DropsRepository
import com.twobits.pricedrop.data.repository.PriceCheckProgressTracker
import com.twobits.pricedrop.data.repository.WatchlistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProductDetailUiState(
    val product: WatchedProduct? = null,
    val priceHistory: List<PriceEvent> = emptyList(),
    val drops: List<Drop> = emptyList(),
    val coupons: List<Coupon> = emptyList(),
    val offers: List<Offer> = emptyList(),
    val activity: List<Activity> = emptyList(),
    val isRefreshing: Boolean = false,
    val isLoading: Boolean = true,
    val refreshError: String? = null,
)

@HiltViewModel
class ProductDetailViewModel
    @Inject
    constructor(
        private val watchlistRepo: WatchlistRepository,
        private val dropsRepo: DropsRepository,
        private val priceCheckProgressTracker: PriceCheckProgressTracker,
    ) : ViewModel() {
        private val _product = MutableStateFlow<WatchedProduct?>(null)
        val product: StateFlow<WatchedProduct?> = _product

        private val _uiState = MutableStateFlow(ProductDetailUiState())
        val uiState: StateFlow<ProductDetailUiState> = _uiState

        fun load(productId: Long) {
            viewModelScope.launch {
                val product = watchlistRepo.getById(productId)
                _product.value = product
                watchlistRepo.observePriceHistory(productId).collect { history ->
                    _uiState.value =
                        _uiState.value.copy(
                            product = product,
                            priceHistory = history,
                            isLoading = false,
                        )
                }
            }
            viewModelScope.launch {
                dropsRepo.observeDropsForProduct(productId).collect { drops ->
                    _uiState.value = _uiState.value.copy(drops = drops)
                }
            }
            viewModelScope.launch {
                watchlistRepo.observeCoupons(productId).collect { coupons ->
                    _uiState.value = _uiState.value.copy(coupons = coupons)
                }
            }
            viewModelScope.launch {
                watchlistRepo.observeOffers(productId).collect { offers ->
                    _uiState.value = _uiState.value.copy(offers = offers)
                }
            }
            viewModelScope.launch {
                watchlistRepo.observeActivity(productId).collect { activity ->
                    _uiState.value = _uiState.value.copy(activity = activity)
                }
            }
        }

        /** Pull the latest price, offers, and coupons from the Worker for this product. */
        fun refresh(productId: Long) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isRefreshing = true, refreshError = null)
                try {
                    // launchRefresh(), not calling the repository directly: this coroutine is
                    // cancelled the moment the user backs out of the product, and awaiting a job
                    // that isn't its own child stops only the awaiting here — the refresh keeps
                    // running and the footer keeps tracking it either way. See the tracker's own
                    // doc comment.
                    val error =
                        priceCheckProgressTracker
                            .launchRefresh(productId, "Refreshing price…") { updateStep ->
                                val product = watchlistRepo.getById(productId)
                                runCatching {
                                    watchlistRepo.refreshPrice(productId, force = true)
                                    updateStep("Checking offers…")
                                    watchlistRepo.refreshOffers(productId)
                                    val query = product?.title.orEmpty().ifBlank { product?.brand.orEmpty() }
                                    if (query.isNotBlank()) {
                                        updateStep("Checking coupons…")
                                        watchlistRepo.fetchCoupons(productId, query)
                                    }
                                }.exceptionOrNull()?.let { it.message ?: "Refresh failed" }
                            }.await()
                    if (error != null) {
                        _uiState.value = _uiState.value.copy(refreshError = error)
                    }
                } finally {
                    // Unconditional, covering success, a caught failure, and the footer's new
                    // cancel action alike. Only resets this screen's own local flag now — the
                    // tracker resets its own state from inside launchRefresh()'s detached scope,
                    // independent of whether this coroutine is still around to reach here.
                    _uiState.value = _uiState.value.copy(isRefreshing = false)
                }
            }
        }

        fun clearRefreshError() {
            _uiState.value = _uiState.value.copy(refreshError = null)
        }

        fun addManualCoupon(
            productId: Long,
            code: String,
            description: String,
        ) {
            viewModelScope.launch { watchlistRepo.addManualCoupon(productId, code, description) }
        }

        fun updateTargetPrice(
            productId: Long,
            target: Double?,
        ) {
            viewModelScope.launch {
                val product = watchlistRepo.getById(productId) ?: return@launch
                watchlistRepo.update(product.copy(targetPrice = target))
            }
        }

        fun dismissAllDrops(productId: Long) {
            viewModelScope.launch { dropsRepo.dismissAllForProduct(productId) }
        }

        fun setPinnedStore(
            productId: Long,
            store: String,
        ) {
            viewModelScope.launch {
                watchlistRepo.setPinnedStore(productId, store)
                val updated = watchlistRepo.getById(productId)
                _product.value = updated
                _uiState.value = _uiState.value.copy(product = updated)
            }
        }

        fun setEquivalentPartNumbers(
            productId: Long,
            partNumbers: List<String>,
        ) {
            viewModelScope.launch {
                watchlistRepo.setEquivalentPartNumbers(productId, partNumbers)
                val updated = watchlistRepo.getById(productId)
                _product.value = updated
                _uiState.value = _uiState.value.copy(product = updated)
            }
        }

        fun toggleActive(productId: Long) {
            viewModelScope.launch {
                val product = watchlistRepo.getById(productId) ?: return@launch
                watchlistRepo.update(product.copy(isActive = !product.isActive))
            }
        }
    }
