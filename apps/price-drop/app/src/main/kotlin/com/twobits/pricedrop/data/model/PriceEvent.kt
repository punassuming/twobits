package com.twobits.pricedrop.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "price_events")
data class PriceEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    /** Observed list price at this point in time. */
    val price: Double,
    /** Estimated effective price (base + shipping + fees − coupon) when known; else equals [price]. */
    val effectivePrice: Double = price,
    val retailer: String = "",
    val recordedAt: Long = System.currentTimeMillis(),
    /**
     * Where the point came from: [PROVENANCE_LOCAL] for PriceDrop's own checks, or
     * [PROVENANCE_EXTERNAL] for history imported from a provider before the item was added.
     * Tracked low, high and average use local points only.
     */
    @ColumnInfo(defaultValue = "'local_observation'") val provenance: String = PROVENANCE_LOCAL,
) {
    val isLocal: Boolean get() = provenance == PROVENANCE_LOCAL

    companion object {
        const val PROVENANCE_LOCAL = "local_observation"
        const val PROVENANCE_EXTERNAL = "external_history"
    }
}
