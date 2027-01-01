package com.twobits.pricedrop.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "watched_products")
data class WatchedProduct(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val brand: String = "",
    val category: String = "",
    val currentPrice: Double = 0.0,
    val targetPrice: Double? = null,
    val alertType: String = "below_target",
    val alertThresholdPct: Int = 10,
    val imageUrl: String = "",
    val productUrl: String = "",
    @ColumnInfo(defaultValue = "''") val canonicalProductId: String = "",
    @ColumnInfo(defaultValue = "''") val model: String = "",
    @ColumnInfo(defaultValue = "''") val manufacturerPartNumber: String = "",
    @ColumnInfo(defaultValue = "''") val gtin: String = "",
    @ColumnInfo(defaultValue = "''") val ean: String = "",
    val asin: String = "",
    val upc: String = "",
    val retailers: String = "",
    // Effective-price components for the best current offer.
    val shipping: Double = 0.0,
    val fees: Double = 0.0,
    val seller: String = "",
    // Provenance: which source produced the current price + match confidence (0–100).
    val source: String = "",
    val confidence: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long = 0L,
    val lastCouponCheckedAt: Long = 0L,
    val trackedHigh: Double = 0.0,
    val trackedLow: Double = Double.MAX_VALUE,
    val trackedAvg: Double = 0.0,
    val isActive: Boolean = true,
    /**
     * Store key the price series follows (see TrackedOffer.storeKey), "*" for whichever store is
     * cheapest, or blank until the first check picks one. Pinning keeps a change of store from
     * reading as a price move.
     */
    @ColumnInfo(defaultValue = "''") val pinnedStore: String = "",
    /** Other model numbers the user marked as this same product, comma-separated (e.g. a retailer SKU). */
    @ColumnInfo(defaultValue = "''") val equivalentPartNumbers: String = "",
    /** "Tell me about used deals": used prices at or under [usedTargetPrice] send an alert (Dec 30 decision). */
    @ColumnInfo(defaultValue = "0") val usedAlerts: Boolean = false,
    /** The used price to be told about; 0 until you set one. */
    @ColumnInfo(defaultValue = "0") val usedTargetPrice: Double = 0.0,
    /** When a used search last ran for this item's alert, so the checks run it at most daily. */
    @ColumnInfo(defaultValue = "0") val usedCheckedAt: Long = 0L,
)
