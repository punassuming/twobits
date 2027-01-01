package com.twobits.pricedrop.work

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.twobits.pricedrop.data.model.Drop
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.repository.DropsRepository
import com.twobits.pricedrop.data.repository.WatchlistRepository
import com.twobits.pricedrop.data.settings.SettingsPrefs
import com.twobits.pricedrop.domain.tracking.TrackedOffer
import com.twobits.pricedrop.notifications.PriceDropNotifier
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.Calendar

/**
 * Periodic background price check. Uses a Hilt [EntryPoint] (rather than `@HiltWorker`)
 * so the app does not need a custom WorkerFactory or the AndroidX Hilt compiler.
 */
class PriceCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun watchlistRepository(): WatchlistRepository

        fun dropsRepository(): DropsRepository

        fun notifier(): PriceDropNotifier

        fun dataStore(): DataStore<Preferences>
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        return runCatching {
            val prefs = deps.dataStore().data.first()
            val quietNow = (prefs[SettingsPrefs.QUIET_HOURS] ?: false) && isQuietTime()

            val products =
                deps
                    .watchlistRepository()
                    .observeAll()
                    .first()
                    .filter { it.isActive }
            for (product in products) {
                val before = product.currentPrice
                val storeBefore = runCatching { deps.watchlistRepository().lastRecordedStore(product.id) }.getOrNull()
                runCatching { deps.watchlistRepository().refreshPrice(product.id) }
                val couponStale = System.currentTimeMillis() - product.lastCouponCheckedAt > 72 * 3_600_000L
                if (couponStale) {
                    runCatching {
                        val query = product.title.ifBlank { product.brand }
                        if (query.isNotBlank()) {
                            deps.watchlistRepository().fetchCoupons(product.id, query)
                            deps.watchlistRepository().updateCouponCheckedAt(product.id, System.currentTimeMillis())
                        }
                    }
                }
                val after = deps.watchlistRepository().getById(product.id) ?: continue
                usedDeal(deps, after)?.let { deal ->
                    val id = deps.dropsRepository().addDrop(deal)
                    if (!quietNow) deps.notifier().notifyDrop(deal.copy(id = id), after.title)
                }
                val storeAfter = runCatching { deps.watchlistRepository().lastRecordedStore(product.id) }.getOrNull()
                // A price from a newly chosen store is a new baseline, not a drop.
                if (TrackedOffer.crossesStores(storeBefore, storeAfter, after.pinnedStore)) continue
                val drop =
                    evaluate(
                        before = before,
                        after = after.currentPrice,
                        target = after.targetPrice,
                        thresholdPct = after.alertThresholdPct,
                        productId = product.id,
                        retailer = after.seller,
                    )
                if (drop != null) {
                    val id = deps.dropsRepository().addDrop(drop)
                    if (!quietNow) deps.notifier().notifyDrop(drop.copy(id = id), after.title)
                }
            }
            Result.success()
        }.getOrElse { Result.retry() }
    }

    /**
     * A used deal to tell you about, when "Tell me about used deals" is on for [product]: the daily
     * used search found a listing at or under its used target that no earlier alert already named.
     */
    private suspend fun usedDeal(
        deps: Deps,
        product: WatchedProduct,
    ): Drop? {
        if (!product.usedAlerts) return null
        val cheapest = runCatching { deps.watchlistRepository().checkUsedPrices(product.id) }.getOrNull() ?: return null
        val price = cheapest.price ?: return null
        if (price > product.usedTargetPrice) return null
        val earlier =
            deps
                .dropsRepository()
                .observeDropsForProduct(product.id)
                .first()
                .any { it.type == PriceDropNotifier.TYPE_USED_DEAL && (it.newPrice ?: Double.MAX_VALUE) <= price }
        if (earlier) return null
        return Drop(
            productId = product.id,
            type = PriceDropNotifier.TYPE_USED_DEAL,
            oldPrice = product.usedTargetPrice,
            newPrice = price,
            retailer = cheapest.marketplace,
        )
    }

    private fun evaluate(
        before: Double,
        after: Double,
        target: Double?,
        thresholdPct: Int,
        productId: Long,
        retailer: String,
    ): Drop? {
        val type =
            when {
                target != null && before > target && after <= target -> "target_hit"
                before > 0.0 && after < before && (before - after) / before * 100.0 >= thresholdPct -> "big_drop"
                else -> return null
            }
        return Drop(
            productId = productId,
            type = type,
            oldPrice = before,
            newPrice = after,
            retailer = retailer,
        )
    }

    private fun isQuietTime(): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour >= SettingsPrefs.QUIET_START_HOUR || hour < SettingsPrefs.QUIET_END_HOUR
    }
}
