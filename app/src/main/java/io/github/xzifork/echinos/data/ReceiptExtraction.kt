package io.github.xzifork.echinos.data

import android.util.Log
import io.github.xzifork.echinos.data.extraction.PaperRow
import io.github.xzifork.echinos.data.extraction.Reading
import io.github.xzifork.echinos.data.extraction.ReceiptRules
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Currency
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Runs the rules ([ReceiptRules]) on every receipt whose pages are read and stores what they found. Part of a text
 * recognition run ([PageRecognition]), which checks before each write that the database is Ready.
 *
 * It writes only the `extracted_` columns, the version of the rules and, once, the assumed currency: never a value of the
 * user's, nor `updated_at`. When the rules fail on a receipt, the version is stored all the same, so one receipt can
 * never keep the others from being read; a stopped run or a failed write stores nothing, and a later run repeats it.
 */
class ReceiptExtraction(
    private val dao: ReceiptDao,
    /** The currency of the phone's region now ([regionCurrency]). */
    private val currency: () -> String?,
    /** The rules; replaceable only by tests. */
    private val read: (rows: List<PaperRow>, isComplete: Boolean, capturedOn: LocalDate) -> Reading = ReceiptRules::read,
) {
    /** Reads every receipt that needs it; [write] runs each write, or throws when nothing may be written. */
    suspend fun extractAll(write: suspend (block: suspend () -> Unit) -> Unit) {
        while (true) {
            val next = dao.nextReceiptToExtract(ReceiptRules.VERSION) ?: return
            val receipt = next.receipt
            val reading = try {
                val rows = next.orderedPages().flatMap { it.paperRows() }
                read(rows, next.pages.all { it.ocrStatus == OcrStatus.DONE }, receipt.capturedOn())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "The rules failed on receipt ${receipt.id}; it keeps what was found before", e)
                null
            }
            currentCoroutineContext().ensureActive()
            write {
                if (reading == null) {
                    dao.storeExtractionFailure(receipt.id, ReceiptRules.VERSION)
                } else {
                    dao.storeExtraction(
                        id = receipt.id,
                        merchant = reading.merchant,
                        date = reading.date,
                        total = reading.total,
                        sign = reading.sign,
                        dateUnsure = reading.isDateUnsure,
                        totalUnsure = reading.isTotalUnsure,
                        assumedCurrency = currency().takeIf { reading.sign == null },
                        version = ReceiptRules.VERSION,
                    )
                }
            }
        }
    }

    private companion object {
        const val TAG = "ReceiptExtraction"
    }
}

/** The rows read on this page; none when it was not read. */
fun ReceiptPageEntity.paperRows(): List<PaperRow> = ocrText?.let { ReceiptRules.rows(it, ocrConfidences) }.orEmpty()

/** The day of the scan or photo, where it was taken. */
fun ReceiptEntity.capturedOn(): LocalDate =
    Instant.ofEpochMilli(capturedAt).atOffset(ZoneOffset.ofTotalSeconds(capturedUtcOffsetMin * 60)).toLocalDate()

/** The currency code of [locale]'s region, by default the phone's; null when it has none, or one whose amounts cannot be stored (three decimals). */
fun regionCurrency(locale: Locale = Locale.getDefault(Locale.Category.FORMAT)): String? = try {
    Currency.getInstance(locale)
} catch (e: IllegalArgumentException) {
    null // A locale without a country.
}?.takeIf { it.defaultFractionDigits in 0..2 }?.currencyCode?.takeIf(StoredValues::isCurrency)
