package io.github.xzifork.echinos.ui.detail

import android.util.Log
import androidx.compose.runtime.Immutable
import io.github.xzifork.echinos.data.EditedTotal
import io.github.xzifork.echinos.data.ReceiptEdit
import io.github.xzifork.echinos.data.ReceiptValues
import io.github.xzifork.echinos.data.ReceiptWithPages
import io.github.xzifork.echinos.data.ShownCurrency
import io.github.xzifork.echinos.data.StoredValues
import io.github.xzifork.echinos.data.capturedOn
import io.github.xzifork.echinos.data.extraction.Candidate
import io.github.xzifork.echinos.data.extraction.PaperRow
import io.github.xzifork.echinos.data.extraction.ReceiptRules
import io.github.xzifork.echinos.data.paperRows
import io.github.xzifork.echinos.ui.editableAmount
import java.time.LocalDate
import kotlinx.serialization.Serializable

enum class EditorTab { MERCHANT, TOTAL, DATE, NOTE }

/** The tabs of the values, in the order the keyboard's key and "Edit" go through them. */
private val VALUE_TABS = listOf(EditorTab.MERCHANT, EditorTab.TOTAL, EditorTab.DATE)

/** Where on the receipt a value stands: its page, and how far down that page (0 the top, 1 the end). */
@Serializable
@Immutable
data class PaperPosition(val page: Int, val fraction: Float)

/** A likely value offered as a button; [position] is null when it is not known where it was read. */
@Serializable
@Immutable
data class Suggestion(val value: String, val position: PaperPosition? = null)

/** Up to three likely values for each tab, the found one first. */
@Immutable
data class Suggestions(
    val merchants: List<Suggestion> = emptyList(),
    val totals: List<Suggestion> = emptyList(),
    val dates: List<Suggestion> = emptyList(),
) {
    companion object {
        private const val MAX = 3

        /**
         * What the rules read on the pages of [row] now. The found values stored with the receipt come first, also when
         * older rules found them. Only the stored ones when the rules fail.
         */
        fun of(row: ReceiptWithPages): Suggestions {
            val read = try {
                readNow(row)
            } catch (e: Throwable) {
                Log.w(TAG, "The rules failed on receipt ${row.receipt.id}", e)
                Suggestions()
            }
            val stored = row.receipt.values
            return Suggestions(
                merchants = offer(stored.extractedMerchant, read.merchants),
                totals = offer(stored.extractedTotal, read.totals),
                dates = offer(stored.extractedDate, read.dates),
            )
        }

        /** Every likely value the rules read on the pages of [row]. */
        private fun readNow(row: ReceiptWithPages): Suggestions {
            val pages = row.orderedPages().map { it.paperRows() }
            val reading = ReceiptRules.read(pages.flatten(), isComplete = true, row.receipt.capturedOn())
            fun placed(candidates: List<Candidate>) = candidates.map { Suggestion(it.value, positionOf(it.row, pages)) }
            return Suggestions(placed(reading.merchants), placed(reading.totals), placed(reading.dates))
        }

        private fun offer(stored: String?, read: List<Suggestion>): List<Suggestion> {
            val first = stored?.let { value -> read.firstOrNull { it.value == value } ?: Suggestion(value) }
            return (listOfNotNull(first) + read).distinctBy { it.value }.take(MAX)
        }

        /** The place of the paper's row [row], counted through all [pages], from its page's number of rows. */
        private fun positionOf(row: Int, pages: List<List<PaperRow>>): PaperPosition? {
            var first = 0
            pages.forEachIndexed { index, rows ->
                if (row < first + rows.size) return PaperPosition(index, (row - first + 0.5f) / rows.size)
                first += rows.size
            }
            return null
        }

        private const val TAG = "Suggestions"
    }
}

/**
 * One value in the editor.
 *
 * @param original what was shown when the editor opened; empty when there was nothing.
 * @param text what the field holds now.
 * @param isMissing it was neither found nor typed.
 * @param isUnsure it was shown with "?".
 * @param isChecked the user dealt with the "?": changed the value, or tapped a button or the keyboard's key on it.
 */
@Serializable
@Immutable
data class EditedValue(
    val original: String,
    val text: String = original,
    val isMissing: Boolean = false,
    val isUnsure: Boolean = false,
    val isChecked: Boolean = false,
    val suggestions: List<Suggestion> = emptyList(),
)

/**
 * The editor: one field with a tab for each value. A snapshot from when it opened, so nothing in it moves when the
 * receipt's reading finishes meanwhile, and Save stores only what the user dealt with ([toEdit]). Kept in saved state.
 *
 * @param printedSign the sign on the receipt, or null when it has none.
 * @param currency what the total is shown in.
 * @param isAmountInvalid Save was tapped with a total that is no amount; until it is changed.
 */
@Serializable
@Immutable
data class ReceiptEditor(
    val tab: EditorTab,
    val merchant: EditedValue,
    val total: EditedValue,
    val date: EditedValue,
    val note: EditedValue,
    val printedSign: String? = null,
    val originalCurrency: ShownCurrency? = null,
    val currency: ShownCurrency? = originalCurrency,
    val isAmountInvalid: Boolean = false,
) {
    fun value(tab: EditorTab): EditedValue = when (tab) {
        EditorTab.MERCHANT -> merchant
        EditorTab.TOTAL -> total
        EditorTab.DATE -> date
        EditorTab.NOTE -> note
    }

    /** The date in the field, or null without one. */
    val pickedDate: LocalDate? get() = StoredValues.date(date.text)

    /** The amount in the field in its stored form, empty without one, or null when it is no amount. */
    val amount: String? get() = if (total.text.isBlank()) "" else StoredValues.amount(total.text)

    /** Which of [tab]'s buttons the field holds, or -1. */
    fun selectedSuggestion(tab: EditorTab): Int {
        val now = if (tab == EditorTab.TOTAL) amount else value(tab).text
        return value(tab).suggestions.indexOfFirst { it.value == now }
    }

    private fun with(tab: EditorTab, change: (EditedValue) -> EditedValue): ReceiptEditor = when (tab) {
        EditorTab.MERCHANT -> copy(merchant = change(merchant))
        EditorTab.TOTAL -> copy(total = change(total), isAmountInvalid = false)
        EditorTab.DATE -> copy(date = change(date))
        EditorTab.NOTE -> copy(note = change(note))
    }

    /** The current tab's field holds [text] now. A change deals with its "?" for good. */
    fun typed(text: String): ReceiptEditor =
        if (text == value(tab).text) this else with(tab) { it.copy(text = text, isChecked = true) }

    /** One of the current tab's buttons was tapped. */
    fun suggestionTapped(value: String): ReceiptEditor = with(tab) {
        it.copy(text = if (tab == EditorTab.TOTAL) editableAmount(value) else value, isChecked = true)
    }

    /** The value of the current tab is right as it stands, if it has one. */
    fun checked(): ReceiptEditor = with(tab) { it.copy(isChecked = true) }

    /** Whether Save would store something of [tab]: it was changed, or its "?" was dealt with. A dot marks it. */
    fun isChanged(tab: EditorTab): Boolean {
        val value = value(tab)
        return isDifferent(tab) || (tab == EditorTab.TOTAL && currency != originalCurrency) || (value.isUnsure && value.isChecked)
    }

    /** Whether [tab] holds another value than when the editor opened, whatever its currency. */
    private fun isDifferent(tab: EditorTab): Boolean {
        val value = value(tab)
        return when (tab) {
            EditorTab.MERCHANT -> StoredValues.merchant(value.text) != value.original
            EditorTab.TOTAL -> amount != value.original
            EditorTab.DATE, EditorTab.NOTE -> value.text != value.original
        }
    }

    /** Whether the shop name, amount or date is another one than when the editor opened. */
    val isValueCorrected: Boolean
        get() = listOf(EditorTab.MERCHANT, EditorTab.TOTAL, EditorTab.DATE).any(::isDifferent)

    /** Whether [tab] still has its "?". */
    fun isMarked(tab: EditorTab): Boolean = value(tab).isUnsure && !isChanged(tab)

    /** Whether leaving the editor loses something. */
    val hasChanges: Boolean get() = EditorTab.entries.any(::isChanged)

    /** Whether a tab other than the current one holds a change; Save, which stores every tab, then says "Save all". */
    val hasOtherChanges: Boolean get() = EditorTab.entries.any { it != tab && isChanged(it) }

    /** The next missing or marked value after the current tab, or null when Save is next. */
    val nextTab: EditorTab?
        get() = VALUE_TABS.firstOrNull { it > tab && !isChanged(it) && (value(it).isMissing || value(it).isUnsure) }

    /**
     * What Save stores: every value that was changed, and every checked one as it was shown. Null when the total is no
     * amount.
     */
    fun toEdit(): ReceiptEdit? {
        val amount = amount ?: return null
        val isTotalChanged = isChanged(EditorTab.TOTAL)
        val total = when {
            !isTotalChanged -> null
            // An amount is stored with the currency it is shown in.
            amount.isNotEmpty() -> EditedTotal(amount, currency)
            // A currency alone never empties the total.
            total.original.isEmpty() -> null
            else -> EditedTotal("", currency.takeIf { it != originalCurrency })
        }
        return ReceiptEdit(
            merchant = merchant.text.takeIf { isChanged(EditorTab.MERCHANT) },
            date = date.text.takeIf { isChanged(EditorTab.DATE) },
            total = total,
            currency = currency.takeIf { total == null && isTotalChanged },
            note = note.text.takeIf { isChanged(EditorTab.NOTE) },
        )
    }

    /**
     * Where the receipt is shown for the current tab: near the row the value was read from, otherwise on the first page, at
     * its end for the total and at its top for the rest.
     */
    val position: PaperPosition
        get() = value(tab).suggestions.getOrNull(selectedSuggestion(tab))?.position
            ?: PaperPosition(page = 0, fraction = if (tab == EditorTab.TOTAL) 1f else 0f)

    companion object {
        /** The editor for a receipt with [values] and [note], on [tab] or on the value "Edit" opens. */
        fun of(values: ReceiptValues, note: String?, suggestions: Suggestions, tab: EditorTab? = null): ReceiptEditor {
            val editor = ReceiptEditor(
                tab = EditorTab.TOTAL,
                merchant = EditedValue(
                    original = values.merchant.orEmpty(),
                    isMissing = values.isMerchantMissing,
                    suggestions = suggestions.merchants,
                ),
                total = EditedValue(
                    original = values.total.orEmpty(),
                    text = values.total?.let(::editableAmount).orEmpty(),
                    isMissing = values.isTotalMissing,
                    isUnsure = values.isTotalUnsure,
                    suggestions = suggestions.totals,
                ),
                date = EditedValue(
                    original = values.date?.toString().orEmpty(),
                    isMissing = values.isDateMissing,
                    isUnsure = values.isDateUnsure,
                    suggestions = suggestions.dates,
                ),
                note = EditedValue(original = note.orEmpty()),
                printedSign = (values.currency as? ShownCurrency.Printed)?.sign ?: values.extractedSign ?: values.manualSign,
                originalCurrency = values.currency,
            )
            val first = tab ?: VALUE_TABS.firstOrNull { editor.value(it).isMissing }
                ?: VALUE_TABS.firstOrNull { editor.value(it).isUnsure }
                ?: EditorTab.TOTAL
            return editor.copy(tab = first)
        }
    }
}
