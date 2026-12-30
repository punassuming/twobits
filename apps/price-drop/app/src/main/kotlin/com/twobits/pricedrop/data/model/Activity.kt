package com.twobits.pricedrop.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Activity-timeline event types for a watched product. */
enum class ActivityType(
    val value: String,
) {
    ADDED("added"),
    CHECKED("checked"),
    DROPPED("dropped"),
    COUPON_FOUND("coupon_found"),
    ALERT_SENT("alert_sent"),
    OPENED("opened"),

    /** A check that found no price for this item at its store; history is left alone. */
    CHECK_MISSED("check_missed"),

    /** Research read this item's price on store pages and saved it under Other sellers (Dec 30). */
    RESEARCHED("researched"),
    ;

    companion object {
        fun fromValue(v: String): ActivityType = entries.firstOrNull { it.value == v } ?: CHECKED
    }
}

@Entity(tableName = "activities")
data class Activity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val type: String,
    val detail: String = "",
    val timestamp: Long = System.currentTimeMillis(),
)
