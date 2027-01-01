package com.twobits.hoardr.domain

import com.twobits.hoardr.data.HoardItem
import com.twobits.items.FieldDef
import com.twobits.items.ItemType
import com.twobits.items.ReadItem
import com.twobits.items.ValueSpec
import com.twobits.items.ViewKind
import com.twobits.items.ViewSpec

/** Where a read goes when none of the person's types fits it; a new type can take these items later. */
object Unsorted {
    const val ID = "unsorted"

    /** What the photo read thought the item was ("film camera"), kept so a later type can claim it. */
    const val SEEN_AS = "seen_as"

    val type =
        ItemType(
            id = ID,
            name = "Unsorted",
            icon = "inbox",
            fields = listOf(FieldDef(SEEN_AS, "Looks like")),
            value = ValueSpec(match = listOf(listOf("name")), sources = listOf("sold_listings"), refreshDays = 90),
            views = listOf(ViewSpec(ViewKind.GALLERY, groupBy = SEEN_AS, sort = "name", totals = listOf("value"))),
            readHints = "Use this only when no other kind fits, and put what kind of thing the item is, in a few plain words like \"portable speaker\", in seen_as.",
        )

    /**
     * The fields to save for a read filed under Unsorted, with "Looks like" set to what the read saw:
     * the words it gave for that field, or else the kind it picked when that is another type's id.
     * The Unsorted id itself ("unsorted") says nothing about the item, so it is never saved there.
     */
    fun withSeenAs(read: ReadItem): Map<String, String> {
        val said = read.fields[SEEN_AS]?.trim().orEmpty()
        val kind =
            read.kind
                .trim()
                .takeIf { it.isNotEmpty() && !it.equals(ID, ignoreCase = true) }
                ?.replace('_', ' ')
                .orEmpty()
        val seenAs = said.takeIf { it.isNotEmpty() && !it.equals(ID, ignoreCase = true) } ?: kind
        return if (seenAs.isEmpty()) read.fields - SEEN_AS else read.fields + (SEEN_AS to seenAs)
    }

    private val stopWords = setOf("and", "the", "of", "for", "my", "a", "an", "other", "misc", "stuff", "things", "items", "collection")

    /** Plain words, with simple plurals made singular, so "Film cameras" and "film camera" share words. */
    fun words(text: String): Set<String> =
        text
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length > 2 && it !in stopWords }
            .map { w ->
                if (w.endsWith("ies") && w.length > 4) {
                    w.dropLast(3) + "y"
                } else if (w.endsWith("s") && !w.endsWith("ss")) {
                    w.dropLast(1)
                } else {
                    w
                }
            }.toSet()

    /** The unsorted items that a new [type] fits: its name's words show in what the read saw the item as, or in the item's name. */
    fun fitting(
        items: List<HoardItem>,
        type: ItemType,
    ): List<HoardItem> {
        val typeWords = words(type.name) + words(type.id)
        if (typeWords.isEmpty()) return emptyList()
        return items.filter { item ->
            item.typeId == ID && (words(item.fields()[SEEN_AS].orEmpty()) + words(item.name)).any { it in typeWords }
        }
    }
}
