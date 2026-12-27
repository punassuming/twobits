package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.DeepResearchInfo

/**
 * The model numbers a Deep research run turned up for an item that has none, most named first,
 * for "Which one is yours?". On Dec 25 a Sony remote with no model got six Sony remotes back
 * (RMF-TX520U, RM-YD059, RMF-TX500U, RM-YD103, RMT-TX100U, RM-YD087), and the run rightly priced
 * none of them; picking the one on the back label prices the next run (Rich's 1.34.11 run).
 *
 * Counts each set-aside or unused listing once, plus the models the answer's missing detail
 * names. A token counts when it looks like a model number, has a dash or at least five
 * characters (so "4K" and "2.4G" don't), and isn't a size or a year.
 */
internal fun candidateModels(
    info: DeepResearchInfo,
    /**
     * Titles of the listings the price used. With no model saved, other models count in the price,
     * so they belong in the picker too: Rich's Dec 27 run used an RMF-TX810U listing that the
     * picker left out.
     */
    compTitles: List<String> = emptyList(),
    max: Int = MAX_CANDIDATE_MODELS,
): List<String> {
    val counts = linkedMapOf<String, Int>()

    fun addFrom(text: String) {
        modelTokens(text).forEach { counts[it] = (counts[it] ?: 0) + 1 }
    }
    // The answer's own candidates first, so a tie keeps its order.
    info.missingDetail?.let(::addFrom)
    (info.rejected + info.unusableMatches.orEmpty()).distinctBy { it.url.ifBlank { it.title } }.forEach { addFrom(it.title) }
    compTitles.forEach(::addFrom)
    return counts.entries
        .sortedByDescending { it.value }
        .map { it.key }
        .take(max)
}

private fun modelTokens(text: String): Set<String> =
    Regex("[A-Za-z0-9][A-Za-z0-9-]*[A-Za-z0-9]")
        .findAll(text)
        .map { it.value.uppercase() }
        .filter { looksLikeModelNumber(it) && (it.contains('-') || it.length >= MIN_CANDIDATE_LENGTH) && !SIZE_OR_YEAR.matches(it) }
        .toSet()

private val SIZE_OR_YEAR = Regex("\\d+(GB|TB|MB|MM|CM|IN|K|P|HZ|W|V|MAH|OZ|LB|FT|PCS|PC|X)?")
private const val MAX_CANDIDATE_MODELS = 6
private const val MIN_CANDIDATE_LENGTH = 5
