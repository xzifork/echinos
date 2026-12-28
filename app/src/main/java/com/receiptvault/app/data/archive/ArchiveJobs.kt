package com.receiptvault.app.data.archive

import android.net.Uri
import android.util.Log
import com.receiptvault.app.data.DatabaseFailedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the job surface shows. */
sealed interface ArchiveJobState {
    /** No dialog. */
    data object Idle : ArchiveJobState

    /** An export runs; [progress] is null until its first report. [cancelling] once Cancel was tapped. */
    data class Exporting(val progress: ExportProgress? = null, val cancelling: Boolean = false) : ArchiveJobState

    /** Saved, cancelled or failed. Stays until the owner taps Done or OK. */
    data class ExportFinished(val result: ExportResult) : ArchiveJobState

    /** Reading the picked file's index for the preview; nothing is changed. */
    data object ImportChecking : ArchiveJobState

    /** The preview of the picked file; the file is kept in memory only. */
    data class ImportReady(val preview: ImportPreview) : ArchiveJobState

    /** The file cannot be imported; nothing on the phone was changed. Stays until OK. */
    data class ImportRefused(val reason: ImportRefusal, val bytesToFree: Long = 0) : ArchiveJobState

    /** An import runs; [progress] is null until its first report. [cancelling] once Cancel was tapped. */
    data class Importing(val progress: ImportProgress? = null, val cancelling: Boolean = false) : ArchiveJobState

    /** Stays until the owner taps OK. */
    data class ImportFinished(val summary: ImportSummary) : ArchiveJobState
}

/**
 * Runs at most one export or import at a time, in [scope] (the application scope), so rotating the phone or the
 * activity being recreated never stops it, and holds its state for the job surface. A job starts only while the state
 * is [ArchiveJobState.Idle]; the surface covers the app while a job runs, so export and import never run together,
 * which the export's snapshot and the import's commits rely on.
 *
 * An import starts with its preview: the picked file's index is checked ([ArchiveImporter.check], nothing is written)
 * and the preview shown; only Import on it starts the import, which runs every check again. A refused file shows its
 * refusal instead of the preview.
 *
 * Cancel is cooperative ([CancelSignal]): an export or import stops at its next safe point and cleans up itself. An
 * export cancelled ends in [ArchiveJobState.ExportFinished] with a cancelled [ExportResult.Failed] ("Export
 * cancelled"); an import cancelled in either phase ends in [ArchiveJobState.ImportFinished] with
 * [ImportSummary.cancelled] set ("Import cancelled" with the receipts added so far, possibly none). Both stay until OK
 * (owner decisions, 2026-12-05: export and import mirror each other). The preview's check writes nothing, so Cancel on
 * it, or on the preview itself, ends at once (back to Idle) and a late result of the check is ignored.
 */
class ArchiveJobs(
    private val scope: CoroutineScope,
    private val exporter: ArchiveExporter,
    private val importer: ArchiveImporter,
    /** Called before an export or import that failed because a text recognition did not finish shows its result. */
    private val onRecognitionStuck: () -> Unit = {},
) {
    private val _state = MutableStateFlow<ArchiveJobState>(ArchiveJobState.Idle)
    val state: StateFlow<ArchiveJobState> = _state.asStateFlow()

    private val lock = Any()
    private var cancel: CancelSignal? = null
    private var pendingImport: Uri? = null

    /** Increases with every job, so a preview check that was cancelled cannot set a state afterwards. */
    private var generation = 0L

    /** Starts an export to [uri]. Returns false (and does nothing) unless the state is Idle. */
    fun startExport(uri: Uri): Boolean {
        val signal = CancelSignal()
        synchronized(lock) {
            if (_state.value != ArchiveJobState.Idle) return false
            cancel = signal
            generation++
            _state.value = ArchiveJobState.Exporting()
        }
        scope.launch {
            val result = try {
                exporter.export(uri, signal) { progress ->
                    _state.update { if (it is ArchiveJobState.Exporting) it.copy(progress = progress) else it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "The export stopped unexpectedly", e)
                ExportResult.Failed(ExportResult.CODE_OTHER, cancelled = false, fileDeleted = false, fileName = null)
            }
            if (result is ExportResult.Failed && result.code == ExportResult.CODE_RECOGNITION_STUCK) onRecognitionStuck()
            _state.value = ArchiveJobState.ExportFinished(result)
        }
        return true
    }

    /** The open screen returned [uri]: checks its index for the preview. Returns false unless the state is Idle. */
    fun checkImport(uri: Uri): Boolean {
        val signal = CancelSignal()
        val job: Long
        synchronized(lock) {
            if (_state.value != ArchiveJobState.Idle) return false
            cancel = signal
            job = ++generation
            _state.value = ArchiveJobState.ImportChecking
        }
        scope.launch {
            val next: ArchiveJobState = try {
                ArchiveJobState.ImportReady(importer.check(uri, signal))
            } catch (e: CancellationException) {
                throw e
            } catch (e: JobCancelledException) {
                ArchiveJobState.Idle
            } catch (e: ArchiveRefusedException) {
                Log.w(TAG, "The file cannot be imported (${e.reason.code}): ${e.message}", e)
                ArchiveJobState.ImportRefused(e.reason, e.bytesToFree)
            } catch (e: DatabaseFailedException) {
                // The database-error screen replaces everything.
                ArchiveJobState.Idle
            } catch (e: Throwable) {
                Log.e(TAG, "The file could not be checked", e)
                ArchiveJobState.ImportRefused(ImportRefusal.OTHER)
            }
            synchronized(lock) {
                if (generation != job || _state.value != ArchiveJobState.ImportChecking) return@launch
                if (next is ArchiveJobState.ImportReady) pendingImport = uri
                _state.value = next
            }
        }
        return true
    }

    /**
     * Import on the preview: starts the import of the previewed file. Its own checks decide again, so a file changed
     * since the preview is still refused before anything is added. Returns false unless a preview with something to add
     * is shown.
     */
    fun confirmImport(): Boolean {
        val signal = CancelSignal()
        val uri: Uri
        synchronized(lock) {
            val ready = _state.value as? ArchiveJobState.ImportReady ?: return false
            if (ready.preview.toAdd == 0) return false
            uri = pendingImport ?: return false
            pendingImport = null
            cancel = signal
            generation++
            _state.value = ArchiveJobState.Importing()
        }
        scope.launch {
            val next: ArchiveJobState = try {
                ArchiveJobState.ImportFinished(
                    importer.import(uri, signal) { progress ->
                        _state.update { if (it is ArchiveJobState.Importing) it.copy(progress = progress) else it }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: JobCancelledException) {
                // Cancelled while the file was checked (phase A): "Import cancelled", nothing added.
                ArchiveJobState.ImportFinished(ImportSummary(cancelled = true))
            } catch (e: ArchiveRefusedException) {
                Log.w(TAG, "The file cannot be imported (${e.reason.code}): ${e.message}", e)
                if (e.reason == ImportRefusal.RECOGNITION_STUCK) onRecognitionStuck()
                ArchiveJobState.ImportRefused(e.reason, e.bytesToFree)
            } catch (e: DatabaseFailedException) {
                ArchiveJobState.Idle
            } catch (e: Throwable) {
                Log.e(TAG, "The import stopped unexpectedly", e)
                ArchiveJobState.ImportRefused(ImportRefusal.OTHER)
            }
            _state.value = next
        }
        return true
    }

    /** "Cancel" while a job runs, or on the preview (the picked file is forgotten, nothing is added). */
    fun cancel() {
        synchronized(lock) {
            when (_state.value) {
                is ArchiveJobState.Exporting, is ArchiveJobState.Importing -> {
                    cancel?.cancel()
                    // Atomic, so a job that finishes meanwhile keeps its finished state.
                    _state.update {
                        when (it) {
                            is ArchiveJobState.Exporting -> it.copy(cancelling = true)
                            is ArchiveJobState.Importing -> it.copy(cancelling = true)
                            else -> it
                        }
                    }
                }
                ArchiveJobState.ImportChecking -> {
                    cancel?.cancel()
                    generation++
                    _state.value = ArchiveJobState.Idle
                }
                is ArchiveJobState.ImportReady -> {
                    pendingImport = null
                    _state.value = ArchiveJobState.Idle
                }
                else -> Unit
            }
        }
    }

    /** Done or OK on a finished or refused job's result, or OK on a preview with nothing to import. */
    fun acknowledge() {
        synchronized(lock) {
            when (_state.value) {
                is ArchiveJobState.ExportFinished,
                is ArchiveJobState.ImportFinished,
                is ArchiveJobState.ImportRefused,
                -> _state.value = ArchiveJobState.Idle
                is ArchiveJobState.ImportReady -> {
                    pendingImport = null
                    _state.value = ArchiveJobState.Idle
                }
                else -> Unit
            }
        }
    }

    private companion object {
        const val TAG = "ArchiveJobs"
    }
}
