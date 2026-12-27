package com.receiptvault.app.ui.home

import androidx.compose.runtime.Immutable
import com.receiptvault.app.data.PageText
import com.receiptvault.app.data.StoredValues
import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * What a search shows.
 *
 * @param criteria what was searched for ([Search.criteria]).
 * @param items the results; null while there is nothing to search for: the whole list shows.
 * @param years every year with a receipt, and the current one, in order.
 */
@Immutable
data class SearchResults(val criteria: String, val items: List<HomeListItem>?, val years: List<Int>)

/** The text read from one receipt's [pages], in order. */
class ReceiptText(val pages: List<PageText>) {
    /** One line per printed row. */
    val rows: String = pages.mapNotNull { it.text }.joinToString("\n")
    internal val folded: String = folded(rows)

    companion object {
        /** The texts by receipt id; those in [known] that did not change are taken over. */
        fun byReceipt(pages: List<PageText>, known: Map<Long, ReceiptText>?): Map<Long, ReceiptText> =
            pages.groupBy { it.receiptId }.mapValues { (id, own) -> known?.get(id)?.takeIf { it.pages == own } ?: ReceiptText(own) }
    }
}

/**
 * The receipts prepared for searching. [rows] are those of the list, the one added last first; [texts] is what was read from
 * them, by receipt id, or null while that is loading: then only merchants, notes and totals are found.
 */
class SearchIndex(
    rows: List<ReceiptRow>,
    private val texts: Map<Long, ReceiptText>?,
    private val zone: ZoneId,
    currentYear: Int,
) {
    private class Entry(val row: ReceiptRow, val day: LocalDate, val text: ReceiptText?) {
        /** With the currency sign, for a total typed as its row shows it: "CHF 42.85". */
        val values: String =
            folded(listOfNotNull(row.values.merchant, row.note, row.values.total?.takeWhile { !it.isDigit() }).joinToString("\n"))
    }

    // The order of the list.
    private val entries = rows.map { Entry(it, it.values.date ?: it.dayAdded(zone), texts?.get(it.id)) }
        .sortedByDescending { it.day }
    private val years = entries.mapTo(sortedSetOf(currentYear)) { it.day.year }.toList()

    /**
     * The receipts that match [search]: those by merchant, note or total, then those that need their text. One without a
     * date counts by the day it was added, as in the list.
     */
    fun search(search: Search): SearchResults {
        if (search.isEmpty) return SearchResults(search.criteria, null, years)
        val words = searchWords(search.words)
        val date = search.date
        val total = search.total
        val found = mutableListOf<HomeListItem.Receipt>()
        val foundInText = mutableListOf<HomeListItem.Receipt>()
        for (entry in entries) {
            val row = entry.row
            val others = words.filterNot { it.matches(row.amount) || it.isIn(entry.values) }
            if (others.isNotEmpty() && (entry.text == null || !others.all { it.isIn(entry.text.folded) })) continue
            if (total != null && row.amount?.let(total::contains) != true) continue
            if (date != null && entry.day !in date) continue
            (if (others.isEmpty()) found else foundInText) += entry.item(SearchMatch(words, inText = others, entry.text))
        }

        val items = mutableListOf<HomeListItem>()
        items += if (words.isEmpty()) receiptListItems(found.map { it.row }, emptyList(), zone) else found
        if (foundInText.isNotEmpty()) items += HomeListItem.InTextHeader
        items += foundInText
        // Until the texts are searched, too, nothing is said about what was not found.
        if (items.isEmpty() && texts != null) {
            // The day a receipt was added is known; its words and total are not until it is read.
            val unreadCount = if (words.isEmpty() && total == null) 0 else entries.count { !it.row.isRead }
            items += HomeListItem.NothingFound(hasWords = words.isNotEmpty(), search.filterCount, unreadCount)
        }
        return SearchResults(search.criteria, items, years)
    }

    /** With its month and year, because no header says them. */
    private fun Entry.item(match: SearchMatch) =
        HomeListItem.Receipt(row, row.ownDay(withMonth = true), addedOn = day.takeIf { row.values.date == null }, match)
}

/** Where a result matches: worked out only for the rows that are drawn. [inText] are the words that only the [text] has. */
class SearchMatch(private val words: List<SearchWord>, private val inText: List<SearchWord>, private val text: ReceiptText?) {
    /** [note] with the words in it. */
    fun inNote(note: String): MarkedText = MarkedText.of(note, words)

    /** The first line of the text that has the most of the words; null when the text was not needed. */
    val line: MarkedText? by lazy(LazyThreadSafetyMode.NONE) {
        if (inText.isEmpty()) return@lazy null
        text?.rows?.lineSequence()
            ?.map { MarkedText.of(it.replace('\t', ' ').trim(), inText) }
            ?.maxByOrNull { it.wordCount }
    }
}

/** [text] and where words were found in it. */
class MarkedText(val text: String, val marks: List<IntRange>, internal val wordCount: Int) {
    companion object {
        fun of(text: String, words: List<SearchWord>): MarkedText {
            val positions = ArrayList<Int>(text.length)
            val folded = folded(text, positions)
            var count = 0
            val marks = mutableListOf<IntRange>()
            for (word in words) {
                var at = word.findIn(folded, 0)
                if (at >= 0) count++
                while (at >= 0) {
                    val end = at + word.text.length
                    marks += positions[at]..positions[end - 1]
                    at = word.findIn(folded, end)
                }
            }
            return MarkedText(text, marks.sortedBy { it.first }, count)
        }
    }
}

/** One word of a search, as it is compared ([folded]); "42.85" is "42 85". */
class SearchWord(val text: String, private val amounts: OpenEndRange<BigDecimal>?) {
    /** One to three letters or digits are found only where a word starts, more anywhere. */
    private val isShort = text.substringBefore(' ').length <= SHORT_LENGTH

    fun isIn(folded: String): Boolean = findIn(folded, 0) >= 0

    /** Where it stands in [folded] from [start] on, or -1. */
    fun findIn(folded: String, start: Int): Int {
        var at = folded.indexOf(text, start)
        while (at > 0 && isShort && !isWordStart(folded, at)) at = folded.indexOf(text, at + 1)
        return at
    }

    /** Whether it is the [amount] (stored form) or its beginning, whatever its sign: "42" is 42.00 to 42.99, "42.8" 42.80 to 42.89. */
    fun matches(amount: String?): Boolean = amounts != null && amount != null && amount.toBigDecimal().abs() in amounts

    private companion object {
        const val SHORT_LENGTH = 3

        /** Scripts without spaces, such as Chinese, start a word at every sign. */
        fun isWordStart(folded: String, at: Int): Boolean =
            !folded[at - 1].isLetterOrDigit() || Character.isIdeographic(folded.codePointAt(at))
    }
}

/** The words of [typed]; none when it holds no letter or digit. */
fun searchWords(typed: String): List<SearchWord> = typed.split(SPACES).mapNotNull { word ->
    folded(word).trim().ifEmpty { null }?.let { SearchWord(it, amountsStartingWith(word)) }
}

private val SPACES = Regex("\\s+")

/** An amount as it is shown or printed: "42", "$1,234.50", "CA$42.8", "42,85€". */
private val AMOUNT = Regex("(?:\\p{L}{0,3}\\p{Sc})?([0-9][0-9.,]*)\\p{Sc}?")
private val DECIMALS = Regex("[.,]([0-9]{1,2})$")

private fun amountsStartingWith(word: String): OpenEndRange<BigDecimal>? {
    val digits = AMOUNT.matchEntire(word.trimStart('-', '\u2212'))?.groupValues?.get(1)?.trimEnd('.', ',') ?: return null
    val least = StoredValues.amount(digits)?.toBigDecimal() ?: return null
    val decimals = DECIMALS.find(digits)?.groupValues?.get(1)?.length ?: 0
    return least..<least + BigDecimal.ONE.movePointLeft(decimals)
}

/**
 * [text] as it is compared: in lower case and without accents and apostrophes ("Café" is "cafe", "Lowe's" is "lowes"), with
 * one space, or one line break, for whatever else is no letter or digit. [positions] gets each character's place in [text].
 */
internal fun folded(text: String, positions: MutableList<Int>? = null): String {
    val out = StringBuilder(text.length)
    fun add(char: Char, at: Int) {
        out.append(char)
        positions?.add(at)
    }
    fun addLetter(char: Char, at: Int) = when {
        char.isLetterOrDigit() -> add(char, at)
        Character.getType(char) == Character.NON_SPACING_MARK.toInt() -> Unit
        out.isNotEmpty() && out.last() != ' ' && out.last() != '\n' -> add(' ', at)
        else -> Unit
    }
    var at = 0
    while (at < text.length) {
        val char = text[at]
        when {
            char == '\n' -> if (out.isNotEmpty() && out.last() != '\n') add('\n', at)
            char == '\'' || char == '\u2019' -> Unit
            char < '\u0080' -> addLetter(char.lowercaseChar(), at)
            char.isHighSurrogate() && at + 1 < text.length && Character.isLetterOrDigit(text.codePointAt(at)) -> {
                add(char, at)
                add(text[++at], at)
            }
            else -> Normalizer.normalize(char.toString(), Normalizer.Form.NFKD).lowercase(Locale.ROOT).forEach { addLetter(it, at) }
        }
        at++
    }
    return out.toString()
}
