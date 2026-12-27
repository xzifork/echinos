package com.receiptvault.app.ui.home

import androidx.compose.runtime.Immutable
import com.receiptvault.app.data.StoredValues
import java.time.LocalDate
import kotlinx.serialization.Serializable

/** The panels under the filter buttons. */
enum class SearchPanel { DATE, TOTAL }

/** The lines below the results, in their order: what the search cannot judge, and what only the date leaves out. */
enum class SearchLine {
    /** The date is missing, or marked "?" and outside the chosen one. */
    DATE,

    /** The same for the total. */
    TOTAL,

    /** Everything but the date matches. */
    OTHER_DATES,

    /** A page could not be read, or nothing was found on them. */
    UNREADABLE,
    NOT_READ,
}

/** One [month] (1 to 12) of a [year], or the whole year. */
@Serializable
@Immutable
data class DateFilter(val year: Int, val month: Int? = null) {
    val start: LocalDate get() = LocalDate.of(year, month ?: 1, 1)

    operator fun contains(date: LocalDate): Boolean = date.year == year && (month == null || date.monthValue == month)
}

/**
 * Totals from [from] to [to], both in their stored form ([StoredValues.amount]) and both included; one may be null. A
 * refund counts without its sign, as it does for the words.
 */
@Immutable
data class TotalFilter(val from: String?, val to: String?) {
    private val least = from?.toBigDecimal()
    private val most = to?.toBigDecimal()

    operator fun contains(amount: String): Boolean {
        val value = amount.toBigDecimal().abs()
        return (least == null || value >= least) && (most == null || value <= most)
    }
}

/**
 * An open search: what was typed and chosen, and what is open. Kept in saved UI state only.
 *
 * @param from the text of the total panel's first field, [to] of its second.
 * @param shownYear the year the date panel shows; set while that is open.
 */
@Serializable
@Immutable
data class Search(
    val words: String = "",
    val date: DateFilter? = null,
    val from: String = "",
    val to: String = "",
    val panel: SearchPanel? = null,
    val shownYear: Int? = null,
    val openLines: Set<SearchLine> = emptySet(),
) {
    /** The chosen totals. While "To" is below "From", which it is while it is typed, only "From" counts. */
    val total: TotalFilter?
        get() {
            val least = typedAmount(from)
            val most = typedAmount(to)?.takeIf { least == null || it.toBigDecimal() >= least.toBigDecimal() }
            return if (least == null && most == null) null else TotalFilter(least, most)
        }

    val hasWords: Boolean get() = searchWords(words).isNotEmpty()
    val filterCount: Int get() = listOfNotNull(date, total).size

    /** Neither words nor a filter: the whole list shows. */
    val isEmpty: Boolean get() = !hasWords && filterCount == 0

    /** What decides which receipts are found, for telling a new search from an old one. */
    val criteria: String get() = listOf(words, date, from, to).joinToString("\n")

    /** The panel's button was tapped; the date panel opens at the chosen year or [currentYear]. */
    fun toggled(tapped: SearchPanel, currentYear: Int): Search = if (panel == tapped) {
        panelClosed()
    } else {
        panelClosed().copy(panel = tapped, shownYear = date?.year ?: currentYear)
    }

    /**
     * Without a panel. "From" and "To" are emptied when they are no amount, because they filter nothing, and change places
     * when they were typed the wrong way round.
     */
    fun panelClosed(): Search {
        val least = typedAmount(from)?.toBigDecimal()
        val most = typedAmount(to)?.toBigDecimal()
        val isReversed = least != null && most != null && most < least
        val closed = copy(panel = null, from = if (least == null) "" else from, to = if (most == null) "" else to)
        return if (isReversed) closed.copy(from = to, to = from) else closed
    }

    /** A second tap on the chosen date removes it. */
    fun dateToggled(tapped: DateFilter): Search = copy(date = tapped.takeIf { it != date })

    fun without(filter: SearchPanel): Search = when (filter) {
        SearchPanel.DATE -> copy(date = null)
        SearchPanel.TOTAL -> copy(from = "", to = "")
    }

    fun withoutFilters(): Search = copy(date = null, from = "", to = "")

    fun lineTapped(line: SearchLine): Search =
        copy(openLines = if (line in openLines) openLines - line else openLines + line)

    companion object {
        private fun typedAmount(text: String): String? = StoredValues.amount(text.trimEnd('.', ','))

        /** Whether a total field takes [text]. It filters only while it is an amount: "1.23" is, "1.234," not, "1.234,5" is. */
        fun takesAmount(text: String): Boolean = text.all { it in '0'..'9' || it == '.' || it == ',' }
    }
}
