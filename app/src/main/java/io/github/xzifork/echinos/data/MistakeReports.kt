package io.github.xzifork.echinos.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.JsonWriter
import java.io.File
import java.io.StringWriter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * A value the app got wrong, in its stored forms ([StoredValues]).
 *
 * @param read what the app read, or null when it missed the value.
 * @param corrected what the user made of it; empty when they emptied it.
 */
data class Mistake(val value: Value, val read: String?, val isUnsure: Boolean, val corrected: String) {
    enum class Value {
        MERCHANT, TOTAL, DATE;

        /**
         * Whether [a] and [b], empty without a value, are the same as far as a mistake goes: a shop name that differs
         * only in capitals, spaces or punctuation is.
         */
        fun isSame(a: String, b: String): Boolean = compared(a) == compared(b)

        private fun compared(text: String): String = when (this) {
            MERCHANT -> text.filter(Char::isLetterOrDigit).lowercase()
            TOTAL -> text.removeSuffix(".00")
            DATE -> text
        }
    }
}

/**
 * Every value the user corrected, or filled in because the app missed it, against what the current rules read
 * ([Mistake.Value.isSame]). Another currency is none.
 */
fun ReceiptValues.mistakes(): List<Mistake> = listOfNotNull(
    mistake(Mistake.Value.MERCHANT, extractedMerchant, false, manualMerchant),
    mistake(Mistake.Value.TOTAL, extractedTotal, extractedTotalUnsure, manualTotal),
    mistake(Mistake.Value.DATE, extractedDate, extractedDateUnsure, manualDate),
)

private fun mistake(value: Mistake.Value, read: String?, isUnsure: Boolean, corrected: String?) =
    if (corrected == null || value.isSame(corrected, read.orEmpty())) {
        null
    } else {
        Mistake(value, read, isUnsure, corrected)
    }

/** Whether the app has finished reading this receipt, with its current reading and rules. */
val ReceiptWithPages.isReadingFinished: Boolean
    get() = receipt.values.isExtracted &&
        pages.none { it.ocrStatus == OcrStatus.PENDING || it.ocrVersion < PageRecognition.READING_VERSION }

/**
 * The reports of mistakes the user can send from their mail app: which receipts were reported, and the text file that goes
 * with the images. A report only reads the receipt; the app itself sends nothing.
 *
 * @param wordsOf the words of a receipt's pages ([PageRecognition.wordsOf]).
 * @param versions what the report runs on ([systemVersions]).
 */
class MistakeReports internal constructor(
    private val files: ReceiptFiles,
    private val preferences: AppPreferences,
    private val wordsOf: suspend (ReceiptWithPages) -> Map<Int, PageWords>,
    private val versions: () -> String,
) {
    /** The uuids of the receipts whose mistake was reported. */
    val reported: StateFlow<Set<String>> get() = preferences.reportedReceipts

    fun setReported(receiptUuid: String, isReported: Boolean) = preferences.setReported(receiptUuid, isReported)

    /** Writes the text file of a report of [row] and returns it, called [fileName]. It replaces that of the last report. */
    suspend fun writeFile(row: ReceiptWithPages, fileName: String): File {
        val words = wordsOf(row)
        return withContext(Dispatchers.IO) {
            files.newReportFile(fileName).apply { writeText(reportText(versions(), row, words)) }
        }
    }
}

/**
 * The text file of a report: [versions]; the rows of [row] in the database, as JSON; then the [words] of each page, by its
 * place, in the form `lab/run.sh` reads (`lab/Bench.kt` describes it). Left out are the note and the numbers that name the
 * receipt or its files (`id`, `receipt_id`, `uuid`, `file_name`).
 */
internal fun reportText(versions: String, row: ReceiptWithPages, words: Map<Int, PageWords>): String = buildString {
    append(versions.trimEnd()).append("\n\n")
    append(rowsAsJson(row)).append("\n")
    row.orderedPages().forEach { page ->
        val read = words[page.pageIndex]
        if (read == null) {
            append("\n#V app 1 1 0\n#E not read again\n")
        } else {
            append("\n#V app ${read.width} ${read.height} 0\n")
            read.words.forEach { append("${it.text}\u0001${it.corners.joinToString(" ")}\u0001${it.confidence}\n") }
        }
    }
}

private fun rowsAsJson(row: ReceiptWithPages): String {
    val text = StringWriter()
    val json = JsonWriter(text).apply { setIndent("  ") }
    val receipt = row.receipt
    val values = receipt.values
    json.beginObject()
    json.name("captured_at").value(receipt.capturedAt)
    json.name("captured_utc_offset_min").value(receipt.capturedUtcOffsetMin)
    json.name("added_at").value(receipt.addedAt)
    json.name("source").value(receipt.source)
    json.name("updated_at").value(receipt.updatedAt)
    json.name("deleted_at").value(receipt.deletedAt)
    json.name("extracted_merchant").value(values.extractedMerchant)
    json.name("extracted_date").value(values.extractedDate)
    json.name("extracted_total").value(values.extractedTotal)
    json.name("extracted_sign").value(values.extractedSign)
    json.name("extracted_date_unsure").value(values.extractedDateUnsure)
    json.name("extracted_total_unsure").value(values.extractedTotalUnsure)
    json.name("extraction_version").value(values.extractionVersion)
    json.name("manual_merchant").value(values.manualMerchant)
    json.name("manual_date").value(values.manualDate)
    json.name("manual_total").value(values.manualTotal)
    json.name("manual_sign").value(values.manualSign)
    json.name("manual_currency").value(values.manualCurrency)
    json.name("assumed_currency").value(values.assumedCurrency)
    json.name("pages").beginArray()
    row.orderedPages().forEach { page ->
        json.beginObject()
        json.name("page_index").value(page.pageIndex)
        json.name("ocr_status").value(page.ocrStatus)
        json.name("ocr_text").value(page.ocrText)
        json.name("ocr_attempts").value(page.ocrAttempts)
        json.name("ocr_version").value(page.ocrVersion)
        json.name("ocr_confidences").value(page.ocrConfidences)
        json.endObject()
    }
    json.endArray()
    json.endObject()
    return text.toString()
}

/** The versions of the app (and which of the two builds), Android and Google Play services; phone model; region. */
fun systemVersions(context: Context): String {
    fun versionOf(packageName: String): String = try {
        context.packageManager.getPackageInfo(packageName, 0).let { "${it.versionName} (${it.longVersionCode})" }
    } catch (e: PackageManager.NameNotFoundException) {
        "none"
    }
    return """
        App: ${context.packageName} ${versionOf(context.packageName)}, ${RecognizerModel.BUILD}
        Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
        Google Play services: ${versionOf("com.google.android.gms")}
        Phone: ${Build.MANUFACTURER} ${Build.MODEL}
        Region: ${Locale.getDefault(Locale.Category.FORMAT).country}
    """.trimIndent()
}
