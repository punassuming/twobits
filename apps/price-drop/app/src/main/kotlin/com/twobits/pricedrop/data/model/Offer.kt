package com.twobits.pricedrop.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A single retailer/seller offer for a watched product. Offers are refreshed on each
 * price check and compared by [effectivePrice] (lowest verified first) in Product Detail.
 */
@Entity(tableName = "offers")
data class Offer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val retailer: String,
    val seller: String = "",
    val basePrice: Double,
    val shipping: Double = 0.0,
    val fees: Double = 0.0,
    val couponCode: String = "",
    val couponDiscount: Double = 0.0,
    /** base + shipping + fees − couponDiscount, never below 0. */
    val effectivePrice: Double,
    /** "in_stock" | "out_of_stock" | "unknown". */
    val availability: String = "unknown",
    /** Match/seller confidence 0–100. */
    val confidence: Int = 0,
    val url: String = "",
    /** "web" | "shopping" | "amazon" | "manual" | "ai" — drives the source badge. */
    val source: String = "",
    val lastCheckedAt: Long = System.currentTimeMillis(),
    /** False when the source gave no shipping: [shipping] is then 0.0 but not known to be free. */
    @ColumnInfo(defaultValue = "0") val shippingKnown: Boolean = false,
    /** Its place among the item's sources ([SourceState]); blank for a store search's offer. */
    @ColumnInfo(defaultValue = "''") val state: String = "",
    /** New, used, refurbished or open box; only new until used prices arrive. */
    @ColumnInfo(defaultValue = "'new'") val condition: String = CONDITION_NEW,
    /** False for a found source you haven't seen yet, so the Sources tab marks it New. */
    @ColumnInfo(defaultValue = "1") val seen: Boolean = true,
)
