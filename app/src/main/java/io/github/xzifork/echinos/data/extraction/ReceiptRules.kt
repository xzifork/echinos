package io.github.xzifork.echinos.data.extraction

import io.github.xzifork.echinos.data.StoredValues
import java.time.LocalDate

/**
 * One printed row of the paper.
 *
 * @param confidence how sure the recognizer is of it, in percent; null when that is not known.
 */
data class PaperRow(val text: String, val confidence: Int? = null)

/**
 * One value a rule read from the paper.
 *
 * @param value its stored form ([StoredValues]).
 * @param row the row it stands on: an index into the paper's rows ([ReceiptRules.rows]).
 */
data class Candidate(val value: String, val row: Int)

/**
 * What the rules read from a receipt's text. Every list starts with the likeliest value; the ones after it are offered
 * in the editor.
 */
class Reading(
    val merchants: List<Candidate>,
    val dates: List<Candidate>,
    val isDateUnsure: Boolean,
    val totals: List<Candidate>,
    val isTotalUnsure: Boolean,
    /** The currency sign printed beside the total, else beside the paper's other amounts; null when there is none. */
    val sign: String?,
    /** Whether the first of [totals] is the total; false when the paper only has amounts that are not called one. */
    private val isTotalFound: Boolean,
) {
    val merchant: String? get() = merchants.firstOrNull()?.value
    val date: String? get() = dates.firstOrNull()?.value
    val total: String? get() = totals.firstOrNull()?.value?.takeIf { isTotalFound }
}

/**
 * The rules that find a receipt's shop name, date and total in its recognized text. Pure functions; every value they
 * return is in its stored form.
 */
object ReceiptRules {

    /**
     * The version of the rules. Raise it with every change that can change a result: every receipt is then read again
     * from its stored text, and the user's own values stay.
     */
    const val VERSION = 9

    /**
     * The rows of one page, top to bottom: its stored text and confidences
     * ([io.github.xzifork.echinos.data.LineReconstruction] made them). A confidence belongs to the row in
     * its place, so they count only when there is one for every row.
     */
    fun rows(text: String, confidences: String? = null): List<PaperRow> {
        val rows = text.split('\n').map { row -> DASHES.replace(row.replace('\t', ' '), "-").trim().take(MAX_ROW_LENGTH) }
        val percents = confidences?.split(' ')?.map { it.toIntOrNull() }?.takeIf { it.size == rows.size }
        return rows.mapIndexed { i, row -> PaperRow(row, percents?.get(i)) }
    }

    /**
     * @param paper the rows of all its pages ([rows]), in page order.
     * @param isComplete whether every page was read; otherwise the total is unsure, as it may be on the missing page.
     * @param capturedOn the day of the scan or photo.
     */
    fun read(paper: List<PaperRow>, isComplete: Boolean, capturedOn: LocalDate): Reading {
        val rows = paper.map { it.text }
        val labelled = rows.map(Misreadings::withLabels)
        val repaired = labelled.map(Misreadings::withAmounts)
        val totals = TotalRule.find(repaired, rows.indices.filter { amounts(repaired[it]) != amounts(labelled[it]) }.toSet())
        val totalSign = totals.amounts.firstOrNull()?.let { Amounts.signBeside(totals.rows[it.row], it.value) }
        val signs = repaired.flatMap(Amounts::signs)
        val isForeign = (signs + listOfNotNull(totalSign)).any { it !in US_DOLLAR } || rows.any(DAY_FIRST_COUNTRY::containsMatchIn)
        val dates = DateRule.find(rows, capturedOn, isForeign)
        return Reading(
            merchants = MerchantRule.find(paper).map { Candidate(StoredValues.merchant(it.value), it.row) },
            dates = dates.dates,
            isDateUnsure = dates.unsure,
            totals = totals.amounts,
            isTotalFound = totals.isFound,
            isTotalUnsure = totals.unsure || !isComplete,
            sign = totalSign ?: signs.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
        )
    }

    /** What is read on [row]: a space behind a point ("40. 00") changes no number. */
    private fun amounts(row: String): List<String> = Amounts.withDecimals(row).map { it.text }

    /** Longer than any printed row; keeps the rules fast on a page that is no receipt. */
    private const val MAX_ROW_LENGTH = 200

    private val US_DOLLAR = setOf("$", "US$", "USD")

    /** What countries that write the day first print, also without an amount. */
    private val DAY_FIRST_COUNTRY = Regex("\\b(?:VAT|ABN|GBP|EUR|AUD)\\b|[£€]", RegexOption.IGNORE_CASE)
    private val DASHES = Regex("[‐‑‒–—−]")
}
