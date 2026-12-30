package io.github.xzifork.echinos.ui.backup

import androidx.annotation.StringRes
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.archive.ImportSummary
import io.github.xzifork.echinos.ui.components.StatRow

/** "Export finished": the receipts (always) with those in the trash, the pages, what was left out, the size. */
fun exportSavedRows(state: BackupDialogState.ExportSaved): List<StatRow> = listOfNotNull(
    StatRow(R.string.stat_receipts, state.receipts.toString()),
    rowUnlessZero(R.string.stat_in_trash, state.trashed, indent = true),
    rowUnlessZero(R.string.stat_pages, state.pages),
    rowUnlessZero(R.string.stat_pages_unreadable, state.unreadablePages, warning = true),
    rowUnlessZero(R.string.stat_receipts_unreadable, state.skippedReceipts, warning = true),
    StatRow(R.string.stat_file_size, state.size),
)

/**
 * The import result: "Added" always, with "In the trash" under it (those of them that went into the trash, like the
 * export's), then "Already on this phone" and "Couldn't add" (red) when they are not zero. After a Cancel ("Import
 * cancelled") only "Added": the receipts added until then.
 */
fun importDoneRows(summary: ImportSummary): List<StatRow> {
    val added = StatRow(R.string.stat_added, summary.added.toString())
    if (summary.cancelled) return listOf(added)
    return listOfNotNull(
        added,
        rowUnlessZero(R.string.stat_in_trash, summary.addedToTrash, indent = true),
        rowUnlessZero(R.string.stat_present, summary.present),
        rowUnlessZero(R.string.stat_failed, summary.failed, warning = true),
    )
}

private fun rowUnlessZero(@StringRes label: Int, count: Int, indent: Boolean = false, warning: Boolean = false): StatRow? =
    if (count == 0) null else StatRow(label, count.toString(), indent, warning)
