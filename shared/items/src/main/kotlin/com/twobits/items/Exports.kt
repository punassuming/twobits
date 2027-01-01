package com.twobits.items

import java.text.NumberFormat
import java.util.Locale

/** A CSV table: each cell quoted when it must be, with Windows line ends for spreadsheets. */
object Csv {
    fun table(
        header: List<String>,
        rows: List<List<String>>,
    ): String = (listOf(header) + rows).joinToString("\r\n") { row -> row.joinToString(",") { cell(it) } } + "\r\n"

    fun cell(value: String): String {
        // A leading = + - @ would run as a formula in a spreadsheet: quote and prefix it.
        val safe = if (value.firstOrNull() in FORMULA_STARTS) "'$value" else value
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || safe != value) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else {
            safe
        }
    }

    private val FORMULA_STARTS = setOf('=', '+', '-', '@')
}

/** Dollars as the apps show them: "$1,284" for whole amounts, "$12.50" otherwise. */
object Money {
    fun format(amount: Double): String {
        val fmt = NumberFormat.getCurrencyInstance(Locale.US)
        if (amount == Math.rint(amount)) fmt.maximumFractionDigits = 0
        return fmt.format(amount)
    }

    /** A low to high range, "$12–$18", or the one amount when they're equal. */
    fun range(
        low: Double?,
        high: Double?,
    ): String =
        when {
            low == null && high == null -> ""
            low == null || high == null || low == high -> format(low ?: high ?: 0.0)
            else -> "${format(low)}–${format(high)}"
        }
}
