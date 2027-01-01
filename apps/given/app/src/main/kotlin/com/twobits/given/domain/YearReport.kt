package com.twobits.given.domain

import com.twobits.given.data.CashGift
import com.twobits.given.data.DropOffWithItems
import com.twobits.given.data.GivenItem
import com.twobits.items.DonationCategory
import com.twobits.items.ItemCondition
import com.twobits.items.Money

/**
 * IRS Publication 561 and Form 8283's thresholds, as the design doc lists them. The report
 * supports the person's own filing; it isn't tax advice.
 */
object IrsRules {
    /** Over this much in noncash gifts in a year, Form 8283 is needed. */
    const val FORM_8283_OVER = 500.0

    /** A gift at or over this needs the charity's written acknowledgment. */
    const val ACKNOWLEDGMENT_AT = 250.0

    /** An item or group of similar items over this needs a qualified appraisal (Section B). */
    const val APPRAISAL_OVER = 5_000.0

    /** A single item not in good used condition over this needs a qualified appraisal to count. */
    const val WORN_ITEM_APPRAISAL_OVER = 500.0
}

/** What an item counts for: nothing for worn clothing and household goods, else value × quantity. */
fun countedValue(item: GivenItem): Double {
    val condition = ItemCondition.fromWireId(item.condition) ?: ItemCondition.GOOD
    val category = DonationCategory.fromWireId(item.category)
    if (category.needsGoodCondition && !condition.goodUsedOrBetter) return 0.0
    return item.valueEach.coerceAtLeast(0.0) * item.quantity.coerceAtLeast(1)
}

/** One drop-off's line in the report. */
data class DropOffLine(
    val id: Long,
    val charity: String,
    val epochDay: Long,
    val itemCount: Int,
    val value: Double,
    val hasReceipt: Boolean,
    val hasAcknowledgment: Boolean,
    /** How most of its items were valued, for the report's "Valued by" column. */
    val valuedBy: String,
)

/** A check the report makes, worded for the person, with whether it's met. */
data class IrsCheck(
    val text: String,
    val ok: Boolean,
)

data class YearReport(
    val year: Int,
    val lines: List<DropOffLine>,
    val goodsTotal: Double,
    val itemCount: Int,
    val cashTotal: Double,
    val checks: List<IrsCheck>,
) {
    val charityCount: Int get() =
        lines
            .map { it.charity.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
            .size
}

/** The year's report from its drop-offs and cash gifts, with the IRS checks for each level. */
fun yearReport(
    year: Int,
    dropOffs: List<DropOffWithItems>,
    cash: List<CashGift> = emptyList(),
): YearReport {
    val lines =
        dropOffs.map { entry ->
            DropOffLine(
                id = entry.dropOff.id,
                charity = entry.dropOff.charity,
                epochDay = entry.dropOff.epochDay,
                itemCount = entry.items.sumOf { it.quantity.coerceAtLeast(1) },
                value = entry.items.sumOf(::countedValue),
                hasReceipt = entry.dropOff.receiptPhoto.isNotBlank(),
                hasAcknowledgment = entry.dropOff.hasAcknowledgment,
                valuedBy = valuedBy(entry.items),
            )
        }
    val items = dropOffs.flatMap { it.items }
    val total = lines.sumOf { it.value }
    return YearReport(
        year = year,
        lines = lines,
        goodsTotal = total,
        itemCount = lines.sumOf { it.itemCount },
        cashTotal = cash.sumOf { it.amount.coerceAtLeast(0.0) },
        checks = irsChecks(lines, items, total),
    )
}

internal fun irsChecks(
    lines: List<DropOffLine>,
    items: List<GivenItem>,
    total: Double,
): List<IrsCheck> {
    if (lines.isEmpty()) return emptyList()
    val checks = mutableListOf<IrsCheck>()
    checks +=
        if (total > IrsRules.FORM_8283_OVER) {
            IrsCheck("Over ${Money.format(IrsRules.FORM_8283_OVER)} in goods: Form 8283 section A will be needed", ok = false)
        } else {
            IrsCheck("Goods are ${Money.format(IrsRules.FORM_8283_OVER)} or less: no Form 8283 needed", ok = true)
        }
    val missing = lines.count { !it.hasReceipt }
    checks +=
        if (missing == 0) {
            IrsCheck("Every drop-off has its charity receipt", ok = true)
        } else {
            IrsCheck("${if (missing == 1) "1 drop-off has" else "$missing drop-offs have"} no charity receipt yet", ok = false)
        }
    val needAck = lines.filter { it.value >= IrsRules.ACKNOWLEDGMENT_AT && !it.hasAcknowledgment }
    if (needAck.isNotEmpty()) {
        checks += IrsCheck("${needAck.size} gift${if (needAck.size == 1) "" else "s"} of ${Money.format(IrsRules.ACKNOWLEDGMENT_AT)} or more need the charity's written acknowledgment", ok = false)
    }
    val bigGroups =
        items
            .groupBy { DonationCategory.fromWireId(it.category) }
            .filterValues { group -> group.sumOf(::countedValue) > IrsRules.APPRAISAL_OVER }
            .keys
    checks +=
        if (bigGroups.isEmpty()) {
            IrsCheck("Qualified appraisal: not needed, no item or group over ${Money.format(IrsRules.APPRAISAL_OVER)}", ok = true)
        } else {
            IrsCheck("Qualified appraisal needed: ${bigGroups.joinToString { it.label.lowercase() }} over ${Money.format(IrsRules.APPRAISAL_OVER)} (Form 8283 section B)", ok = false)
        }
    val worn = items.filter { isWornGood(it) }
    val wornBig = worn.filter { it.valueEach > IrsRules.WORN_ITEM_APPRAISAL_OVER }
    checks +=
        when {
            wornBig.isNotEmpty() -> IrsCheck("${wornBig.size} worn item${if (wornBig.size == 1) "" else "s"} over ${Money.format(IrsRules.WORN_ITEM_APPRAISAL_OVER)} count only with a qualified appraisal", ok = false)
            worn.isNotEmpty() -> IrsCheck("${worn.size} worn clothing or household item${if (worn.size == 1) "" else "s"} count as $0", ok = true)
            else -> IrsCheck("All items marked good used condition or better", ok = true)
        }
    return checks
}

private fun isWornGood(item: GivenItem): Boolean {
    val condition = ItemCondition.fromWireId(item.condition) ?: return false
    return DonationCategory.fromWireId(item.category).needsGoodCondition && !condition.goodUsedOrBetter
}

private fun valuedBy(items: List<GivenItem>): String {
    if (items.isEmpty()) return ""
    val bases = items.map { it.valueBasis.lowercase() }
    return when {
        bases.count { "thrift" in it } * 2 >= items.size -> "Thrift prices"
        bases.count { "sold" in it || "used" in it } * 2 >= items.size -> "Used sales"
        bases.all { it.isBlank() } -> "Your values"
        else -> "Mixed"
    }
}

/**
 * The 2026 rules in plain words, shown at setup and on the report (design doc, citing Kiplinger):
 * donated goods only lower tax for people who itemize.
 */
const val RULES_2026 =
    "Donated goods only lower your tax if you itemize. The new deduction for people who take the standard deduction " +
        "(\$1,000, or \$2,000 for joint filers) covers cash gifts only, and itemizers can count only gifts above 0.5% of their income."

/** The line every report carries. */
const val NOT_TAX_ADVICE =
    "This report supports your own filing. It isn't tax advice, and every value is an estimate you confirmed."
