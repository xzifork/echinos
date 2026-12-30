package io.github.xzifork.echinos.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.Mistake.Value.DATE
import io.github.xzifork.echinos.data.Mistake.Value.MERCHANT
import io.github.xzifork.echinos.data.Mistake.Value.TOTAL
import io.github.xzifork.echinos.data.extraction.ReceiptRules
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What counts as a mistake of the app, and what the text file of a report holds. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class MistakeReportsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val read = ReceiptValues(
        extractedMerchant = "CITY HARDWARE",
        extractedDate = "2026-11-02",
        extractedTotal = "1200",
        extractedTotalUnsure = true,
        extractionVersion = ReceiptRules.VERSION,
    )

    private fun wrong(values: ReceiptValues) = values.mistakes().map { it.value }

    @Test
    fun aCorrectedAMissedAndAnEmptiedValue_areMistakes() {
        assertEquals(emptyList<Mistake>(), read.mistakes())
        val corrected = read.copy(manualMerchant = "Pier Cafe", manualDate = "2026-11-03", manualTotal = "1200.50")
        assertEquals(
            listOf(
                Mistake(MERCHANT, "CITY HARDWARE", false, "Pier Cafe"),
                Mistake(TOTAL, "1200", true, "1200.50"),
                Mistake(DATE, "2026-11-02", false, "2026-11-03"),
            ),
            corrected.mistakes(),
        )
        assertEquals(listOf(MERCHANT, TOTAL, DATE), wrong(read.copy(manualMerchant = "", manualDate = "", manualTotal = "")))
        val missed = ReceiptValues(manualMerchant = "Pier Cafe", manualDate = "2026-11-03", manualTotal = "5")
        assertEquals(listOf(null, null, null), missed.mistakes().map { it.read })
        assertEquals("Newer rules read it right", emptyList<Any>(), wrong(corrected.copy(extractedMerchant = "Pier Cafe", extractedDate = "2026-11-03", extractedTotal = "1200.50")))
    }

    @Test
    fun aConfirmedValue_anotherSpelling_anotherCurrency_andNothingEmptied_areNone() {
        assertEquals(emptyList<Any>(), wrong(read.copy(manualTotal = "1200", manualDate = "2026-11-02")))
        assertEquals(emptyList<Any>(), wrong(read.copy(manualMerchant = "City-Hardware.")))
        assertEquals(emptyList<Any>(), wrong(read.copy(manualTotal = "1200.00", manualCurrency = "CAD")))
        assertEquals(emptyList<Any>(), wrong(ReceiptValues(manualMerchant = "", manualDate = "", manualTotal = "")))
        assertEquals("Letters of any script", listOf(MERCHANT), wrong(ReceiptValues(extractedMerchant = "星巴克", manualMerchant = "全家")))
    }

    private fun row(vararg pages: ReceiptPageEntity, values: ReceiptValues = read) = ReceiptWithPages(
        ReceiptEntity(
            id = 4711,
            uuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69",
            capturedAt = 1_794_000_000_000,
            capturedUtcOffsetMin = -480,
            addedAt = 1_794_000_000_001,
            source = ReceiptSource.SCAN,
            note = "My secret note",
            updatedAt = 1_794_000_000_002,
            values = values,
        ),
        pages.toList(),
    )

    private fun page(index: Int, status: String = OcrStatus.DONE, version: Int = PageRecognition.READING_VERSION) = ReceiptPageEntity(
        id = 4712L + index,
        receiptId = 4711,
        pageIndex = index,
        fileName = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4$index.jpg",
        ocrStatus = status,
        ocrText = "Milk\t2.50",
        ocrVersion = version,
        ocrConfidences = "90",
    )

    @Test
    fun readingIsFinished_onceEveryPageAndTheRulesAreUpToDate() {
        assertTrue(row(page(0), page(1, OcrStatus.FAILED)).isReadingFinished)
        assertFalse(row(page(0), page(1, OcrStatus.PENDING)).isReadingFinished)
        assertFalse(row(page(0, version = PageRecognition.READING_VERSION - 1)).isReadingFinished)
        assertFalse(row(page(0), values = read.copy(extractionVersion = ReceiptRules.VERSION - 1)).isReadingFinished)
    }

    /** What a report leaves out; every other column of the database is in it. */
    private val leftOut = setOf(
        "receipts.id", "receipts.uuid", "receipts.note",
        "receipt_pages.id", "receipt_pages.receipt_id", "receipt_pages.file_name",
    )

    /** The columns of the database, by table. */
    private fun columns(): Map<String, Set<String>> {
        val path = "${ReceiptDatabase::class.java.name}/${ReceiptDatabase.VERSION}.json"
        val schema = JSONObject(context.assets.open(path).use { it.readBytes().decodeToString() })
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        return (0 until entities.length()).map(entities::getJSONObject).associate { entity ->
            val fields = entity.getJSONArray("fields")
            entity.getString("tableName") to (0 until fields.length()).map { fields.getJSONObject(it).getString("columnName") }.toSet()
        }
    }

    @Test
    fun theFile_holdsEveryColumnThatIsNotLeftOut_andNothingElse() {
        val text = reportText("App: test\n", row(page(1), page(0)), emptyMap())

        val json = JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))
        val pages = json.getJSONArray("pages")
        val sent = (json.keys().asSequence().toSet() - "pages").map { "receipts.$it" } +
            pages.getJSONObject(0).keys().asSequence().map { "receipt_pages.$it" }
        assertEquals(columns().flatMap { (table, names) -> names.map { "$table.$it" } }.toSet() - leftOut, sent.toSet())
        assertEquals("1200", json.getString("extracted_total"))
        assertTrue(json.getBoolean("extracted_total_unsure"))
        assertEquals(1_794_000_000_000, json.getLong("captured_at"))
        assertTrue("In page order", pages.getJSONObject(0).getInt("page_index") == 0 && pages.getJSONObject(1).getInt("page_index") == 1)
        for (secret in listOf("secret", "4711", "4712", "3f2c8a9e", "0a1b2c3d")) assertFalse(secret, secret in text)
    }

    /** As `lab/Bench.kt` reads it. */
    @Test
    fun theWords_giveTheSameRowsAsInTheApp() {
        fun word(text: String, x: Float, y: Float) =
            LineReconstruction.Word(text, floatArrayOf(x, y, x + 60.5f, y, x + 60.5f, y + 20, x, y + 20), 0.875f)
        val pages = listOf(
            PageWords(listOf(word("Milk", 10f, 10f), word("2.50", 300f, 11f), word("#V", 10f, 60f)), 400, 600),
            PageWords(listOf(word("TOTAL", 10f, 10f), word("2.50", 300f, 12f)), 400, 600),
        )

        val text = reportText("App: test", row(page(0), page(1), page(2, OcrStatus.FAILED)), mapOf(0 to pages[0], 1 to pages[1]))

        val lines = text.lines()
        val starts = lines.indices.filter { lines[it].startsWith("#V ") }
        assertEquals(listOf("#V app 400 600 0", "#V app 400 600 0", "#V app 1 1 0"), starts.map(lines::get))
        assertTrue(lines[starts[2] + 1].startsWith("#E"))
        pages.forEachIndexed { i, page ->
            val words = lines.subList(starts[i] + 1, starts[i + 1]).map { it.split('\u0001') }.filter { it.size > 1 }
                .map { (word, corners, confidence) ->
                    LineReconstruction.Word(word, corners.split(' ').map(String::toFloat).toFloatArray(), confidence.toFloat())
                }
            val rows = LineReconstruction.rebuild(words, 400, 600)
            val inTheApp = LineReconstruction.rebuild(page.words, 400, 600)
            assertEquals(inTheApp.text to inTheApp.confidences, rows.text to rows.confidences)
        }
    }

    @Test
    fun theVersions_areThoseOfTheAppAndThePhone() {
        val versions = systemVersions(context)
        assertTrue(versions, versions.startsWith("App: io.github.xzifork.echinos.debug "))
        for (line in listOf("${RecognizerModel.BUILD}\n", "\nAndroid: ", "\nGoogle Play services: none", "\nPhone: ", "\nRegion: ")) {
            assertTrue("$line in $versions", line in versions)
        }
    }
}
