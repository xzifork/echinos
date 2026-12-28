package com.receiptvault.app.ui.backup

import com.receiptvault.app.data.archive.ExportResult
import com.receiptvault.app.data.archive.ImportRefusal
import com.receiptvault.app.data.archive.ImportSummary

/**
 * The job surface's states for its screenshots, shared by the light and dark set and the 200 % set. Sizes are as the
 * phone's formatter gives them in the app: with a no-break space.
 */
object BackupSamples {
    private const val NBSP = " "

    val exportReading = BackupDialogState.Progress(isImport = false, phase = BackupPhase.READING_RECEIPTS, fraction = null)

    val exportProgress = BackupDialogState.Progress(
        isImport = false,
        phase = BackupPhase.WRITING,
        fraction = 0.4f,
        sizeDone = "165${NBSP}MB",
        sizeTotal = "412${NBSP}MB",
    )

    val exportCancelling = exportProgress.copy(cancelling = true)

    /** Every row: receipts with some in the trash, pages, both kinds left out, the size. */
    val exportDone = BackupDialogState.ExportSaved(214, 3, 391, "412${NBSP}MB", unreadablePages = 2, skippedReceipts = 1)

    /** Not saved, with its problem code. */
    val exportFailed = BackupDialogState.ExportNotSaved(code = "export-write")

    /** Not saved because text recognition did not finish its page: close the app from Recents first. */
    val exportRecognitionStuck = BackupDialogState.ExportNotSaved(code = ExportResult.CODE_RECOGNITION_STUCK)

    /** After Cancel: the title alone. */
    val exportCancelled = BackupDialogState.ExportCancelled

    /** The picked file's index is read for the preview: a progress dialog with Cancel. */
    val importReading = BackupDialogState.ReadingFile

    /** The import's preview: the export date and the counts. */
    val importPreview = BackupDialogState.ImportQuestion("5 Dec 2026, 14:03", toAdd = 12, present = 40)

    /** The preview of a file whose receipts are all on this phone. */
    val importPreviewNothing = BackupDialogState.ImportQuestion("5 Dec 2026, 14:03", toAdd = 0, present = 52)

    /** An import before its first report: the first stage, without an amount. */
    val importStarting = BackupDialogState.Progress(isImport = true, phase = BackupPhase.CHECKING, fraction = null)

    val importChecking = BackupDialogState.Progress(
        isImport = true,
        phase = BackupPhase.CHECKING,
        fraction = 0.5f,
        sizeDone = "205${NBSP}MB",
        sizeTotal = "409${NBSP}MB",
    )

    val importProgress = BackupDialogState.Progress(true, BackupPhase.ADDING, fraction = 0.27f, done = 57, total = 214)

    /** Every row of an import's result, with some added to the trash and one that couldn't be added. */
    val importDone = BackupDialogState.ImportDone(ImportSummary(added = 10, addedToTrash = 2, present = 202, failed = 1))

    /** The same file imported again: nothing added. */
    val importDoneNothing = BackupDialogState.ImportDone(ImportSummary(present = 214))

    /** Cancelled while adding: "Added" so far. */
    val importCancelled = BackupDialogState.ImportDone(ImportSummary(added = 4, present = 53, cancelled = true))

    val errorNewer = BackupDialogState.ImportError(ImportRefusal.NEWER, null)

    val errorNoSpace = BackupDialogState.ImportError(ImportRefusal.NO_SPACE, "138${NBSP}MB")

    /** Mirrors [exportRecognitionStuck]. */
    val errorRecognitionStuck = BackupDialogState.ImportError(ImportRefusal.RECOGNITION_STUCK, null)
}
