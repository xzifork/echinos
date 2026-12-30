package io.github.xzifork.echinos.data.archive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.ReceiptDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every column of every entity in the current schema (`ReceiptDatabase.VERSION`, read from the committed schema JSON)
 * has a decided archive treatment in [columnMapping]. A later step that adds a column fails here until
 * it decides how backups treat it: export it (with a new `format_version`, an older-version reader and a fixture
 * archive) or record why it is not exported.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveColumnCoverageTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** How the archive treats every column of the current schema. */
    private val columnMapping = mapOf(
        "receipts.id" to "not exported (local row id); sets the order of \"receipts\"; a new id on import",
        "receipts.uuid" to "\"uuid\"",
        "receipts.captured_at" to "the instant of \"captured_at\"",
        "receipts.captured_utc_offset_min" to "the offset of \"captured_at\"",
        "receipts.added_at" to "\"added_at\" (UTC)",
        "receipts.source" to "\"source\"",
        "receipts.note" to "\"note\" (imported through StoredValues.note)",
        "receipts.updated_at" to "\"updated_at\" (UTC)",
        "receipts.deleted_at" to "\"deleted_at\" (UTC) or null; an expired one is not imported",
        "receipts.extracted_merchant" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_date" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_total" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_sign" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_date_unsure" to "not exported; 0 on import",
        "receipts.extracted_total_unsure" to "not exported; 0 on import",
        "receipts.extraction_version" to "not exported; 0 on import, so the rules run on the receipt",
        "receipts.manual_merchant" to "\"manual_merchant\" (not in version 1: NULL)",
        "receipts.manual_date" to "\"manual_date\" (not in version 1: NULL)",
        "receipts.manual_total" to "\"manual_total\" (not in version 1: NULL)",
        "receipts.manual_sign" to "\"manual_sign\" (not in version 1: NULL)",
        "receipts.manual_currency" to "\"manual_currency\" (not in version 1: NULL)",
        "receipts.assumed_currency" to "\"assumed_currency\" (not in version 1: NULL)",
        "receipt_pages.id" to "not exported (local row id)",
        "receipt_pages.receipt_id" to "implied by nesting in \"pages\"",
        "receipt_pages.page_index" to "the position in \"pages\"; the entry is <position + 1>.<ext>",
        "receipt_pages.file_name" to "\"id\" plus the extension of \"file\"",
        "receipt_pages.ocr_status" to "not exported (read again from the image); an imported page starts 'pending'",
        "receipt_pages.ocr_text" to "not exported (read again from the image); NULL on import",
        "receipt_pages.ocr_attempts" to "not exported; 0 on import",
        "receipt_pages.ocr_version" to "not exported (which reading made the text); 0 on import",
        "receipt_pages.ocr_confidences" to "not exported (belongs to the text); NULL on import",
    )

    private fun schemaColumns(): Set<String> {
        val path = "${ReceiptDatabase::class.java.name}/${ReceiptDatabase.VERSION}.json"
        val schema = JSONObject(context.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) })
        val database = schema.getJSONObject("database")
        assertEquals(ReceiptDatabase.VERSION, database.getInt("version"))
        val entities = database.getJSONArray("entities")
        return buildSet {
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                val fields = entity.getJSONArray("fields")
                for (j in 0 until fields.length()) add("$table.${fields.getJSONObject(j).getString("columnName")}")
            }
        }
    }

    @Test
    fun everySchemaColumnHasAnArchiveMapping() {
        val columns = schemaColumns()
        assertTrue("The schema has no columns?", columns.size >= 13)
        val unmapped = columns - columnMapping.keys
        assertTrue(
            "Columns without a decided archive treatment (add them to columnMapping and update " +
                "export/import, the format version and the round-trip test): $unmapped",
            unmapped.isEmpty(),
        )
    }

    @Test
    fun theMappingNamesNoColumnThatDoesNotExist() {
        val stale = columnMapping.keys - schemaColumns()
        assertTrue("Mapped columns that are not in the schema: $stale", stale.isEmpty())
    }
}
