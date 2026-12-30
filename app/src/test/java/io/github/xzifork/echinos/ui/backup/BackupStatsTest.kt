package io.github.xzifork.echinos.ui.backup

import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.archive.ImportSummary
import io.github.xzifork.echinos.ui.components.StatRow
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The rows of the export's and the import's result: only non-zero ones unless a row is always shown, "In the trash"
 * right under the receipts it belongs to, and what was left out or failed as a warning.
 */
class BackupStatsTest {

    @Test
    fun exportSaved_everyRow_inOrder() {
        val state = BackupDialogState.ExportSaved(214, 3, 391, "412 MB", unreadablePages = 2, skippedReceipts = 1)

        assertEquals(
            listOf(
                StatRow(R.string.stat_receipts, "214"),
                StatRow(R.string.stat_in_trash, "3", indent = true),
                StatRow(R.string.stat_pages, "391"),
                StatRow(R.string.stat_pages_unreadable, "2", warning = true),
                StatRow(R.string.stat_receipts_unreadable, "1", warning = true),
                StatRow(R.string.stat_file_size, "412 MB"),
            ),
            exportSavedRows(state),
        )
    }

    @Test
    fun exportSaved_leavesOutZeroRows_butAlwaysSaysHowManyReceipts() {
        assertEquals(
            listOf(StatRow(R.string.stat_receipts, "1"), StatRow(R.string.stat_pages, "1"), StatRow(R.string.stat_file_size, "1 MB")),
            exportSavedRows(BackupDialogState.ExportSaved(1, 0, 1, "1 MB", 0, 0)),
        )
        // An empty vault: still "Receipts 0" and the size.
        assertEquals(
            listOf(StatRow(R.string.stat_receipts, "0"), StatRow(R.string.stat_file_size, "2 KB")),
            exportSavedRows(BackupDialogState.ExportSaved(0, 0, 0, "2 KB", 0, 0)),
        )
    }

    @Test
    fun importDone_everyRow_inOrder() {
        assertEquals(
            listOf(
                StatRow(R.string.stat_added, "10"),
                StatRow(R.string.stat_in_trash, "2", indent = true),
                StatRow(R.string.stat_present, "202"),
                StatRow(R.string.stat_failed, "1", warning = true),
            ),
            importDoneRows(ImportSummary(added = 10, addedToTrash = 2, present = 202, failed = 1)),
        )
    }

    @Test
    fun importDone_alwaysShowsAdded_evenWhenItIsZero() {
        assertEquals(
            listOf(StatRow(R.string.stat_added, "0"), StatRow(R.string.stat_present, "5")),
            importDoneRows(ImportSummary(present = 5)),
        )
        assertEquals(listOf(StatRow(R.string.stat_added, "0")), importDoneRows(ImportSummary()))
    }

    @Test
    fun importCancelled_showsAddedOnly() {
        assertEquals(
            listOf(StatRow(R.string.stat_added, "4")),
            importDoneRows(ImportSummary(added = 4, addedToTrash = 1, present = 9, failed = 1, cancelled = true)),
        )
        // Cancelled while the file was checked: "Added 0".
        assertEquals(listOf(StatRow(R.string.stat_added, "0")), importDoneRows(ImportSummary(cancelled = true)))
    }
}
