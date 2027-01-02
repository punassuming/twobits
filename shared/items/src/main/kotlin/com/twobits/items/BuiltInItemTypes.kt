package com.twobits.items

/**
 * The types Hoardr ships with (doc "Use cases and item types"). They're definitions like any
 * other, so a person can edit them; none is hard-coded in the screens.
 */
object BuiltInItemTypes {
    val music =
        ItemType(
            id = "music",
            name = "Music",
            icon = "album",
            fields =
                listOf(
                    FieldDef("artist", "Artist", required = true),
                    FieldDef("title", "Title", required = true),
                    FieldDef("format", "Format", FieldKind.CHOICE, choices = listOf("CD", "Vinyl", "Cassette", "Other")),
                    FieldDef("year", "Year", FieldKind.NUMBER),
                    FieldDef("barcode", "Barcode", FieldKind.BARCODE),
                ),
            value = ValueSpec(match = listOf(listOf("barcode"), listOf("artist", "title", "format")), sources = listOf("sold_listings"), refreshDays = 180),
            capture = listOf(CaptureMode.BARCODE, CaptureMode.SHELF_PHOTO, CaptureMode.PHOTO, CaptureMode.MANUAL),
            views = listOf(ViewSpec(ViewKind.TABLE, groupBy = "format", sort = "artist")),
            readHints = "Read artist and title from the spine or cover; the barcode is on the back.",
        )

    val movies =
        ItemType(
            id = "movies",
            name = "Movies",
            icon = "movie",
            fields =
                listOf(
                    FieldDef("title", "Title", required = true),
                    FieldDef("format", "Format", FieldKind.CHOICE, choices = listOf("DVD", "Blu-ray", "4K UHD", "VHS", "Other")),
                    FieldDef("year", "Year", FieldKind.NUMBER),
                    FieldDef("barcode", "Barcode", FieldKind.BARCODE),
                ),
            value = ValueSpec(match = listOf(listOf("barcode"), listOf("title", "format")), sources = listOf("sold_listings"), refreshDays = 180),
            capture = listOf(CaptureMode.BARCODE, CaptureMode.SHELF_PHOTO, CaptureMode.PHOTO, CaptureMode.MANUAL),
            views = listOf(ViewSpec(ViewKind.TABLE, groupBy = "format", sort = "title")),
            readHints = "Read the title from the spine; the format shows by the case colour and logo.",
        )

    val collectibles =
        ItemType(
            id = "collectibles",
            name = "Collectibles",
            icon = "star",
            fields =
                listOf(
                    FieldDef("maker", "Maker"),
                    FieldDef("edition", "Edition"),
                    FieldDef("grade", "Grade"),
                    FieldDef("paid", "Paid", FieldKind.MONEY),
                ),
            value = ValueSpec(match = listOf(listOf("name", "edition", "grade")), sources = listOf("sold_listings"), refreshDays = 90),
            views = listOf(ViewSpec(ViewKind.GALLERY, groupBy = "maker", sort = "name", totals = listOf("value", "paid"))),
            readHints = "Read the maker and edition from the item or its box; a grade shows on a grading label.",
        )

    val furniture =
        ItemType(
            id = "furniture",
            name = "Furniture and household",
            icon = "chair",
            fields =
                listOf(
                    FieldDef("room", "Room", FieldKind.LOCATION),
                    FieldDef("material", "Material"),
                    FieldDef("size", "Size"),
                    FieldDef("serial", "Serial number"),
                    FieldDef("replacement", "Replacement cost", FieldKind.MONEY),
                ),
            value = ValueSpec(match = listOf(listOf("name", "material")), sources = listOf("used_listings"), refreshDays = 365),
            views = listOf(ViewSpec(ViewKind.GROUPED, groupBy = "room", sort = "name", totals = listOf("value", "replacement"))),
            readHints = "Read any maker's label or serial plate; guess the material from the photo.",
        )

    val electronics =
        ItemType(
            id = "electronics",
            name = "Electronics",
            icon = "devices",
            fields =
                listOf(
                    FieldDef("brand", "Brand"),
                    FieldDef("model", "Model"),
                    FieldDef("serial", "Serial number"),
                    FieldDef("barcode", "Barcode", FieldKind.BARCODE),
                ),
            value = ValueSpec(match = listOf(listOf("barcode"), listOf("brand", "model")), sources = listOf("sold_listings"), refreshDays = 90),
            capture = listOf(CaptureMode.PHOTO, CaptureMode.BARCODE, CaptureMode.MANUAL),
            views = listOf(ViewSpec(ViewKind.GALLERY, groupBy = "brand", sort = "name", totals = listOf("value"))),
            readHints = "Read the brand and the model name or number from the item, its label or its box; the serial is on a label or plate.",
        )

    val boxes =
        ItemType(
            id = "boxes",
            name = "Boxes",
            icon = "inventory",
            fields =
                listOf(
                    FieldDef("box_number", "Box number", FieldKind.NUMBER, required = true),
                    FieldDef("room", "Goes to room", FieldKind.LOCATION),
                    FieldDef("contents", "Contents"),
                    FieldDef("unpacked", "Unpacked", FieldKind.YES_NO),
                ),
            value = null,
            views = listOf(ViewSpec(ViewKind.TABLE, groupBy = "room", sort = "box_number", totals = emptyList())),
            readHints = "List what you can see in the box as contents, separated by commas.",
        )

    val all: List<ItemType> = listOf(music, movies, collectibles, furniture, electronics, boxes)
}

/**
 * The kinds of donated goods Given sorts items into, with IRS Publication 561's rule that
 * clothing and household goods count only in good used condition or better.
 */
enum class DonationCategory(
    val wireId: String,
    val label: String,
    /** True where the good-used-condition rule applies. */
    val needsGoodCondition: Boolean,
) {
    CLOTHING("clothing", "Clothing", true),
    HOUSEHOLD("household", "Household goods", true),
    FURNITURE("furniture", "Furniture", true),
    ELECTRONICS("electronics", "Electronics", true),
    BOOKS("books", "Books and media", false),
    TOYS("toys", "Toys and games", false),
    OTHER("other", "Other", false),
    ;

    companion object {
        fun fromWireId(id: String?): DonationCategory {
            val clean = id?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireId == clean || it.label.lowercase() == clean }
                ?: when {
                    listOf("cloth", "shoe", "footwear", "apparel", "accessor").any { it in clean } -> CLOTHING
                    "book" in clean || "media" in clean || "dvd" in clean || "cd" == clean -> BOOKS
                    "toy" in clean || "game" in clean -> TOYS
                    "furnit" in clean -> FURNITURE
                    "electr" in clean -> ELECTRONICS
                    "house" in clean || "kitchen" in clean || "decor" in clean -> HOUSEHOLD
                    else -> OTHER
                }
        }
    }
}
