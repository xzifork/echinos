package com.receiptvault.app.ui.backup

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.receiptvault.app.AppContainer
import com.receiptvault.app.data.archive.ArchiveJobState
import com.receiptvault.app.data.archive.ArchiveJobs
import com.receiptvault.app.data.archive.ArchivePhase
import com.receiptvault.app.data.archive.ArchiveProgress
import com.receiptvault.app.data.archive.ExportResult
import com.receiptvault.app.data.archive.ImportRefusal
import com.receiptvault.app.data.archive.ImportSummary
import java.time.Clock
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * What the full-screen job surface shows, ready to display; sizes and the date are formatted. Null (no surface) while
 * [ArchiveJobs] is Idle.
 */
@Immutable
sealed interface BackupDialogState {
    /** A running job: it keeps the screen on and is left only through Cancel. */
    data class Progress(
        val phase: ArchivePhase,
        /** The current stage's progress from 0 to 1, or null while it is not known (an indeterminate segment). */
        val fraction: Float?,
        /** The sizes of "120 MB of 1.2 GB": done and total; null when there are none. */
        val sizeDone: String? = null,
        val sizeTotal: String? = null,
        /** The amount of [ArchivePhase.ADDING] instead: "57 of 214 receipts". */
        val done: Int = 0,
        val total: Int = 0,
        val cancelling: Boolean = false,
    ) : BackupDialogState

    data class ExportSaved(
        val receipts: Int,
        val trashed: Int,
        val pages: Int,
        val size: String,
        val unreadablePages: Int,
        val skippedReceipts: Int,
    ) : BackupDialogState

    /**
     * "Reading the file…" while the picked file is read for the preview: a progress dialog with Cancel, not the job
     * surface, because nothing is imported yet.
     */
    data object ReadingFile : BackupDialogState

    /**
     * The import's preview: when the file was exported ([exportDate], formatted in the phone's zone), what the import
     * will add and what is already on this phone. With [toAdd] 0 it is "Nothing to import" with OK only.
     */
    data class ImportQuestion(val exportDate: String, val toAdd: Int, val present: Int) : BackupDialogState

    /** "Export failed" with "Export again." and the problem [code]. */
    data class ExportNotSaved(val code: String) : BackupDialogState

    /** "Export cancelled": nothing was saved (the unfinished file is deleted); OK only. */
    data object ExportCancelled : BackupDialogState

    data class ImportDone(val summary: ImportSummary) : BackupDialogState

    data class ImportError(val reason: ImportRefusal, val amountToFree: String?) : BackupDialogState
}

/**
 * A failure whose fix lies outside the app, shown as a dialog with OK until it is acknowledged. Kept in saved state
 * under [BackupViewModel.KEY_BLOCKING_PROBLEM] by its name.
 */
enum class BackupBlockingProblem {
    /** No app can show Android's save screen. */
    SAVE_PICKER_UNAVAILABLE,

    /** No app can show Android's open screen. */
    OPEN_PICKER_UNAVAILABLE,
}

/**
 * The export and import flows' logic (activity-scoped like HomeViewModel, so the save and open screens' results,
 * delivered to the activity, always reach it). Receives the launchers' results, calls [ArchiveJobs] (which holds every
 * job's state in memory only) and maps its state to the job surface's. A screen that cannot be opened becomes a
 * [BackupBlockingProblem] in [savedStateHandle], so its dialog survives rotation and a process killed in the
 * background. All functions are called on the main thread.
 */
class BackupViewModel(
    private val jobs: ArchiveJobs,
    private val clock: Clock,
    private val formatSize: (Long) -> String,
    /** The export time of a file for the preview, for example "5 Dec 2026, 14:03", in the phone's zone. */
    private val formatDate: (Long) -> String,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    /** True from a menu tap that opens the save or open screen until its result (or a launch failure) arrives. */
    private var launchInProgress = false

    /** The job surface to show, or null while no job, question or result is showing. */
    val dialog: StateFlow<BackupDialogState?> = jobs.state
        .map(::toDialog)
        .stateIn(viewModelScope, SharingStarted.Eagerly, toDialog(jobs.state.value))

    private val _blockingProblem = MutableStateFlow(
        savedStateHandle.get<String>(KEY_BLOCKING_PROBLEM)?.let { name ->
            BackupBlockingProblem.entries.firstOrNull { it.name == name }
        },
    )

    /** The dialog to show, or null for none. */
    val blockingProblem: StateFlow<BackupBlockingProblem?> = _blockingProblem.asStateFlow()

    /** "Export" tapped: true when the caller should open the save screen now. */
    fun onExportClick(): Boolean = startLaunch()

    /** The local date and time for the suggested file name, for example "2026-12-02-1403". */
    fun exportTimestamp(): String = FILE_TIME.format(clock.instant().atZone(clock.zone))

    /** The save screen returned: the new document, or null after Back (then nothing happens). */
    fun onExportDocumentCreated(uri: Uri?) {
        launchInProgress = false
        if (uri != null) jobs.startExport(uri)
    }

    fun onExportPickerUnavailable() {
        launchInProgress = false
        setBlockingProblem(BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE)
    }

    /** "Import" tapped: true when the caller should open the open screen now. */
    fun onImportClick(): Boolean = startLaunch()

    private fun startLaunch(): Boolean {
        if (launchInProgress || jobs.state.value != ArchiveJobState.Idle) return false
        launchInProgress = true
        return true
    }

    /** The open screen returned: the picked document, whose preview is prepared, or null after Back. */
    fun onImportDocumentPicked(uri: Uri?) {
        launchInProgress = false
        if (uri != null) jobs.checkImport(uri)
    }

    fun onConfirmImport() = jobs.confirmImport()

    fun onImportPickerUnavailable() {
        launchInProgress = false
        setBlockingProblem(BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE)
    }

    fun onBlockingProblemAcknowledged() = setBlockingProblem(null)

    fun onCancel() = jobs.cancel()

    fun onOk() = jobs.acknowledge()

    private fun setBlockingProblem(problem: BackupBlockingProblem?) {
        savedStateHandle[KEY_BLOCKING_PROBLEM] = problem?.name
        _blockingProblem.value = problem
    }

    private fun toDialog(state: ArchiveJobState): BackupDialogState? = when (state) {
        ArchiveJobState.Idle -> null
        is ArchiveJobState.Running -> toDialog(state.progress, state.cancelling)
        ArchiveJobState.ImportChecking -> BackupDialogState.ReadingFile
        is ArchiveJobState.ImportReady -> BackupDialogState.ImportQuestion(
            exportDate = formatDate(state.preview.exportedAt.epochMillis),
            toAdd = state.preview.toAdd,
            present = state.preview.present,
        )
        is ArchiveJobState.ExportFinished -> when (val result = state.result) {
            is ExportResult.Saved -> BackupDialogState.ExportSaved(
                receipts = result.receiptCount,
                trashed = result.trashedCount,
                pages = result.pageCount,
                size = formatSize(result.fileBytes),
                unreadablePages = result.unreadablePages,
                skippedReceipts = result.skippedReceipts,
            )
            is ExportResult.Failed -> if (result.cancelled) {
                BackupDialogState.ExportCancelled
            } else {
                BackupDialogState.ExportNotSaved(result.code ?: ExportResult.CODE_OTHER)
            }
        }
        is ArchiveJobState.ImportFinished -> BackupDialogState.ImportDone(state.summary)
        is ArchiveJobState.ImportRefused -> BackupDialogState.ImportError(
            reason = state.reason,
            amountToFree = if (state.reason == ImportRefusal.NO_SPACE) formatSize(state.bytesToFree) else null,
        )
    }

    private fun toDialog(progress: ArchiveProgress, cancelling: Boolean): BackupDialogState.Progress {
        val (phase, done, total) = progress
        val fraction = when (total) {
            null -> null
            0L -> 1f
            else -> (done.toFloat() / total).coerceIn(0f, 1f)
        }
        return when {
            // Nothing reported yet, or nothing to do in this stage: no amount.
            total == null || total == 0L -> BackupDialogState.Progress(phase, fraction, cancelling = cancelling)
            phase == ArchivePhase.ADDING ->
                BackupDialogState.Progress(phase, fraction, done = done.toInt(), total = total.toInt(), cancelling = cancelling)
            else ->
                BackupDialogState.Progress(phase, fraction, formatSize(done), formatSize(total), cancelling = cancelling)
        }
    }

    companion object {
        private val FILE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmm")

        /** Saved-state key of the blocking problem (a [BackupBlockingProblem] name). */
        internal const val KEY_BLOCKING_PROBLEM = "blocking_problem"

        fun factory(container: AppContainer, context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    BackupViewModel(
                        jobs = container.archiveJobs,
                        clock = container.clock,
                        // A no-break space keeps "250 MB" on one line.
                        formatSize = { bytes -> Formatter.formatShortFileSize(appContext, bytes).replace(' ', '\u00A0') },
                        // "5 Dec 2026, 14:03" in the phone's zone, locale and 12/24-hour setting.
                        formatDate = { millis ->
                            DateUtils.formatDateTime(
                                appContext,
                                millis,
                                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or
                                    DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
                            )
                        },
                        savedStateHandle = createSavedStateHandle(),
                    )
                }
            }
        }
    }
}
