package com.twobits.given.domain

import com.twobits.given.data.DropOffWithItems
import com.twobits.given.data.ReceiptFacts
import kotlin.math.abs

/**
 * The drop-offs a receipt could belong to, best first: the charity's name matching (ignoring
 * words like "thrift" or "store"), the date close to the receipt's, and no receipt saved yet.
 * A drop-off with neither a matching name nor a date within two weeks isn't offered.
 */
fun matchReceipt(
    facts: ReceiptFacts,
    dropOffs: List<DropOffWithItems>,
): List<DropOffWithItems> {
    val receiptWords = charityWords(facts.charity)
    return dropOffs
        .mapNotNull { entry ->
            val words = charityWords(entry.dropOff.charity)
            val nameScore = if (receiptWords.isEmpty() || words.isEmpty()) 0.0 else receiptWords.intersect(words).size.toDouble() / minOf(receiptWords.size, words.size)
            val days = facts.date?.let { abs(it.toEpochDay() - entry.dropOff.epochDay) }
            val dateScore = days?.let { if (it > NEAR_DAYS) 0.0 else 1.0 - it.toDouble() / (NEAR_DAYS + 1) } ?: 0.0
            if (nameScore == 0.0 && dateScore == 0.0) return@mapNotNull null
            val free = if (entry.dropOff.receiptPhoto.isBlank()) FREE_BONUS else 0.0
            entry to (nameScore * NAME_WEIGHT + dateScore + free)
        }.sortedByDescending { it.second }
        .map { it.first }
}

private val COMMON = setOf("thrift", "store", "shop", "the", "and", "of", "inc", "donation", "center", "centre", "outlet", "charity", "foundation")

internal fun charityWords(name: String): Set<String> =
    name
        .lowercase()
        .split(Regex("[^a-z0-9]+"))
        .filter { it.length > 2 && it !in COMMON }
        .toSet()

private const val NEAR_DAYS = 14
private const val NAME_WEIGHT = 2.0
private const val FREE_BONUS = 0.25
