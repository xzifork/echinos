package io.github.xzifork.echinos.ui.detail

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.savedstate.SavedState
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import io.github.xzifork.echinos.AppContainer
import io.github.xzifork.echinos.data.GallerySaveResult
import io.github.xzifork.echinos.data.MistakeReports
import io.github.xzifork.echinos.data.OcrStatus
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.data.ReceiptFiles
import io.github.xzifork.echinos.data.ReceiptPageEntity
import io.github.xzifork.echinos.data.ReceiptRepository
import io.github.xzifork.echinos.data.ReceiptWithPages
import io.github.xzifork.echinos.data.SharedPage
import io.github.xzifork.echinos.data.ShownCurrency
import io.github.xzifork.echinos.data.TrashRetention
import io.github.xzifork.echinos.data.TrashedRef
import io.github.xzifork.echinos.data.isReadingFinished
import io.github.xzifork.echinos.data.mistakes
import io.github.xzifork.echinos.ui.CorrectedDate
import io.github.xzifork.echinos.ui.ReadStatus
import io.github.xzifork.echinos.ui.STOP_TIMEOUT_MS
import io.github.xzifork.echinos.ui.readStatus
import io.github.xzifork.echinos.ui.runInWriteScope
import io.github.xzifork.echinos.ui.savedState
import io.github.xzifork.echinos.ui.shown
import java.io.File
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The receipt screen's logic, scoped to its navigation entry (cleared when the screen leaves the back stack).
 *
 * - [mode] decides what Room's answer means: opened from the list, a receipt in the trash closes the screen
 *   ([CloseReason.MOVED_TO_TRASH]); opened from the trash, a receipt out of it closes the screen
 *   ([CloseReason.RESTORED]); no row closes it in both ([CloseReason.GONE]). Room's answer, not a write's result,
 *   closes the screen and drives the "Moved to trash" and "Receipt restored" messages, so they also hold after the
 *   screen was recreated. The screen never closes on the initial [DetailContent.Loading] or on a query failure: a
 *   failing query calls [onLoadFailed], which sets the database status to Failed, so the database-error screen replaces
 *   everything.
 * - The editor's writes, moves to the trash, restores and permanent deletes run in [writeScope] (application scope), so
 *   leaving the screen never cancels them; their outcome updates this view model's state directly (no one-shot event
 *   a rotation could lose).
 * - Whether a dialog is open, the editor with everything typed in it and whether "Discard changes?" is asking are kept
 *   in [savedStateHandle], so they survive rotation and process death. Whether a write is running, and whether it
 *   failed, live in memory only (a write cannot survive process death). None of it is stored data: the stored values
 *   change only through Save.
 * - Share and Save to gallery (opened from the list) are [sharing]'s, "Report mistake" is [reporting]'s.
 *
 * All functions are called on the main thread.
 */
class ReceiptDetailViewModel(
    private val receiptId: Long,
    private val mode: DetailMode,
    private val repository: ReceiptRepository,
    private val receiptFiles: ReceiptFiles,
    private val clock: Clock,
    private val savedStateHandle: SavedStateHandle,
    private val writeScope: CoroutineScope,
    private val onLoadFailed: () -> Unit,
    /** Copies pages to the gallery, all or nothing ([io.github.xzifork.echinos.data.GallerySaver.save]). */
    saveToGallery: suspend (List<SharedPage>) -> GallerySaveResult,
    private val reports: MistakeReports,
    /** What unread pages wait for ([io.github.xzifork.echinos.data.PageRecognition.state]). */
    reading: StateFlow<ReadingState> = MutableStateFlow(ReadingState.READING),
    /**
     * Checks the page files for Share and Save to gallery ([ShareRequest.checkPages]); replaced only by tests. Runs off
     * the main thread.
     */
    checkSharePages: (List<File?>) -> List<SharePageCheck> = { ShareRequest.checkPages(it) },
    /** The values the editor offers for a receipt; replaced only by tests. Runs off the main thread. */
    suggestionsFor: (ReceiptWithPages) -> Suggestions = Suggestions::of,
) : ViewModel() {

    /**
     * The uuid of the receipt as Room last reported it (null before its first answer, or when there is no row). When
     * the screen closes as [CloseReason.RESTORED], this is the receipt that left the trash, so the list can mark it
     * "New". Set off the main thread before [content] changes.
     */
    @Volatile
    var receiptUuid: String? = null
        private set

    /** The receipt as Room last reported it; behind a write until Room reports it. */
    private val loaded = MutableStateFlow<ReceiptWithPages?>(null)

    private val receipt: Flow<ReceiptWithPages?> = repository.observeReceipt(receiptId).onEach { loaded.value = it }

    private class Editable(val row: ReceiptWithPages, val suggestions: Suggestions)

    /**
     * The last [loaded] receipt with what the editor offers for it. On a long receipt that takes longer than everything else on
     * the screen, so it is worked out in the background as soon as the receipt is there, which does not wait for it.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val editable: SharedFlow<Editable> = loaded.filterNotNull()
        // The trash has no editor.
        .filter { mode == DetailMode.ACTIVE }
        .mapLatest { row -> Editable(row, suggestionsFor(row)) }
        .flowOn(Dispatchers.Default)
        .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    val content: StateFlow<DetailContent> = combine(receipt, reading, repository.pagesReadAgain, reports.reported, ::contentFor)
        .flowOn(Dispatchers.IO)
        .catch { e ->
            // Emits nothing: the state stays Loading, so the screen is never closed because of a failure.
            onQueryFailed(e)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DetailContent.Loading)

    private fun onQueryFailed(e: Throwable) {
        Log.e(LOAD_TAG, "Receipt query failed after the database opened; showing the database-error screen", e)
        onLoadFailed()
    }

    private var editorState by mutableStateOf(
        savedStateHandle.get<SavedState>(KEY_EDITOR)?.let { decodeFromSavedState(ReceiptEditor.serializer(), it) },
    )

    /** The editor with everything typed in it, or null while it is closed. Saved state. */
    var editor: ReceiptEditor?
        get() = editorState
        private set(value) {
            editorState = value
            savedStateHandle[KEY_EDITOR] = value?.let { encodeToSavedState(ReceiptEditor.serializer(), it) }
        }

    /** Whether the full list of currencies is open over the editor. Saved state. */
    var isCurrencyListOpen: Boolean by savedStateHandle.savedState(KEY_CURRENCY_LIST_OPEN, false)
        private set

    /** Whether "Discard changes?" is asking. Saved state. */
    var isDiscardDialogOpen: Boolean by savedStateHandle.savedState(KEY_DISCARD_DIALOG_OPEN, false)
        private set

    /** Whether the move-to-trash question is open (opened from the list). Saved state. */
    var isMoveToTrashDialogOpen: Boolean by savedStateHandle.savedState(KEY_MOVE_TO_TRASH_DIALOG_OPEN, false)
        private set

    /** Whether the delete-permanently question is open (opened from the trash). Saved state. */
    var isDeletePermanentlyDialogOpen: Boolean by savedStateHandle.savedState(KEY_DELETE_PERMANENTLY_DIALOG_OPEN, false)
        private set

    /** The editor's Save is running: its ✕, fields, Save and Back are disabled. */
    var isEditSaving: Boolean by mutableStateOf(false)
        private set

    /** The last Save failed: the editor stays open with everything typed and shows an error. */
    var editSaveFailed: Boolean by mutableStateOf(false)
        private set

    /**
     * A move to the trash, restore or permanent delete is running (or finished and the screen is about to close):
     * its buttons are disabled.
     */
    var isWriting: Boolean by mutableStateOf(false)
        private set

    /**
     * The last move, restore or permanent delete failed: the screen shows a message once, then calls
     * [onWriteFailureShown].
     */
    var writeFailure: WriteFailure? by mutableStateOf(null)
        private set

    val sharing: ReceiptSharing = ReceiptSharing(
        receiptId = receiptId,
        savedStateHandle = savedStateHandle,
        scope = viewModelScope,
        receipt = ::activeReceipt,
        isScreenBusy = { isChanging || reporting.isActive },
        checkPages = checkSharePages,
        zone = { clock.zone },
        saveToGallery = saveToGallery,
    )

    val reporting: MistakeReporting = MistakeReporting(
        savedStateHandle = savedStateHandle,
        scope = viewModelScope,
        receipt = ::activeReceipt,
        row = { loaded.value },
        isScreenBusy = { isChanging || sharing.isActive },
        planPages = sharing::planOf,
        zone = { clock.zone },
        reports = reports,
    )

    private val isChanging: Boolean get() = isWriting || editor != null || isEditorOpening || isMoveToTrashDialogOpen

    private val shownReceipt: ReceiptDetail? get() = (content.value as? DetailContent.Loaded)?.receipt

    /** The receipt, unless it is in the trash. */
    private fun activeReceipt(): ReceiptDetail? = if (mode == DetailMode.ACTIVE) shownReceipt else null

    /** "Edit" was tapped and the editor opens as soon as the receipt is read. */
    private var editorOpening: Job? = null
    private val isEditorOpening: Boolean get() = editorOpening?.isActive == true

    /**
     * "Edit" ([tab] null: the first missing value, else the first marked one, else the total), or the link beside the date:
     * opens the editor on the values the database holds now. The shown ones may still be those from before the last Save,
     * and another Save would write them back. It opens with everything it offers, so nothing in it moves later; right after
     * the receipt opened it may wait for that ([editable]), and for that of a newer row when one comes meanwhile.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun onEditClick(tab: EditorTab? = null) {
        if (isEditorOpening || !canEdit()) return
        editorOpening = viewModelScope.launch {
            val ready = receipt
                .mapLatest { row -> row?.let { editable.first { it.row == row } } }
                .catch { onQueryFailed(it) }
                .firstOrNull() ?: return@launch
            val stored = ready.row.receipt
            if (!canEdit() || stored.deletedAt != null) return@launch
            editSaveFailed = false
            isDiscardDialogOpen = false
            isCurrencyListOpen = false
            editor = ReceiptEditor.of(stored.values, stored.note, ready.suggestions, tab)
        }
    }

    /** Nothing can change in the trash, nor while the receipt is being saved to the gallery or moved to the trash. */
    private fun canEdit(): Boolean = mode == DetailMode.ACTIVE && !sharing.isSavingToGallery && !reporting.isActive && !isWriting &&
        !isMoveToTrashDialogOpen && editor == null && shownReceipt != null

    /** Today, the last day the calendar offers. */
    val today: LocalDate get() = LocalDate.now(clock)

    /** Changes the open editor; nothing changes while a Save runs. */
    private fun edit(change: (ReceiptEditor) -> ReceiptEditor) {
        val now = editor ?: return
        if (isEditSaving) return
        val changed = change(now)
        if (changed == now) return
        editor = changed
        editSaveFailed = false
    }

    fun onEditorTabClick(tab: EditorTab) = edit { it.copy(tab = tab) }

    /** The current tab's field holds [text] (a date in its stored form). */
    fun onEditorTextChange(text: String) = edit { it.typed(text) }

    fun onSuggestionClick(value: String) = edit { it.suggestionTapped(value) }

    /** The keyboard's key: the current value is right; goes to the next missing or marked value, else saves. */
    fun onEditorKey() {
        edit { it.checked() }
        val next = editor?.nextTab
        if (next != null) edit { it.copy(tab = next) } else onEditSave()
    }

    fun onCurrencyListOpen() {
        if (editor != null && !isEditSaving) isCurrencyListOpen = true
    }

    fun onCurrencyListDismiss() {
        isCurrencyListOpen = false
    }

    fun onCurrencyPicked(currency: ShownCurrency) {
        isCurrencyListOpen = false
        edit { it.copy(currency = currency) }
    }

    /** ✕ or Back in the editor: with changes, asks "Discard changes?" first. Ignored while a Save runs. */
    fun onEditCancel() {
        val now = editor ?: return
        if (isEditSaving) return
        if (now.hasChanges) isDiscardDialogOpen = true else closeEditor()
    }

    /** "Keep editing" (or Back or a tap outside the question): closes the question; everything typed stays. */
    fun onDiscardKeepEditing() {
        isDiscardDialogOpen = false
    }

    /** "Discard": closes the editor. Nothing stored is touched. */
    fun onDiscardConfirm() {
        if (!isDiscardDialogOpen || isEditSaving) return
        closeEditor()
    }

    private fun closeEditor() {
        isDiscardDialogOpen = false
        isCurrencyListOpen = false
        editor = null
        editSaveFailed = false
    }

    /**
     * Save: stores what the user changed or checked on every tab, the value of the tab that is showing included. A total
     * that is no amount opens its tab instead. The editor stays open until the write finished: on success it closes
     * ([correctedDate] then says a new date); on failure it stays open with everything typed and shows an error. If the
     * receipt no longer exists or is in the trash (0 rows), the editor closes and the screen closes through what Room
     * reports.
     */
    fun onEditSave() {
        if (isEditSaving || isDiscardDialogOpen) return
        edit { it.checked() }
        val now = editor ?: return
        val values = now.toEdit()
        if (values == null) {
            editor = now.copy(tab = EditorTab.TOTAL, isAmountInvalid = true)
            return
        }
        if (values.isEmpty) {
            closeEditor()
            return
        }
        isEditSaving = true
        editSaveFailed = false
        val isDateChanged = now.date.text != now.date.original
        viewModelScope.launch {
            val saved = runInWriteScope(
                writeScope,
                TAG,
                "Could not save the receipt's values",
                // A new correction can be reported again.
                afterSuccess = { if (now.isValueCorrected) receiptUuid?.let { reports.setReported(it, false) } },
            ) { repository.saveEdit(receiptId, values) }
            isEditSaving = false
            if (saved != null) {
                if (saved > 0 && isDateChanged) correctedDate = CorrectedDate(now.pickedDate)
                closeEditor()
            } else {
                editSaveFailed = true
            }
        }
    }

    /** A saved change of the date the list has not heard of yet; then [onDateCorrectionReported]. In memory only. */
    var correctedDate: CorrectedDate? by mutableStateOf(null)
        private set

    fun onDateCorrectionReported() {
        correctedDate = null
    }

    /**
     * "Read again": puts the failed pages back in the queue. Offered once per page and start of the app
     * ([ReceiptRepository.readAgain]).
     */
    fun onReadAgainClick() {
        if (mode != DetailMode.ACTIVE) return
        val pages = loaded.value?.let { pagesToReadAgain(it, repository.pagesReadAgain.value) }.orEmpty()
        if (pages.isEmpty()) return
        viewModelScope.launch {
            runInWriteScope(writeScope, TAG, "Could not put the pages back in the queue") { repository.readAgain(pages) }
        }
    }

    fun onMoveToTrashClick() {
        if (mode != DetailMode.ACTIVE || isWriting || sharing.isSavingToGallery || reporting.isActive) return
        isMoveToTrashDialogOpen = true
    }

    fun onMoveToTrashDismiss() {
        isMoveToTrashDialogOpen = false
    }

    /**
     * "Move to trash" in the question: moves the receipt in the application scope. On success Room reports it in the
     * trash and the screen closes through [CloseReason.MOVED_TO_TRASH]; "already in the trash, or gone" closes it the
     * same way through what Room reports. On failure a message is shown and the receipt stays.
     */
    fun onMoveToTrashConfirm() {
        isMoveToTrashDialogOpen = false
        if (mode != DetailMode.ACTIVE || isWriting) return
        startWrite(WriteFailure.MOVE_TO_TRASH, "Could not move the receipt to the trash") {
            repository.moveToTrash(receiptId)
            true
        }
    }

    /**
     * "Restore" (opened from the trash): takes the receipt out of the trash in the application scope. Room then
     * reports it outside the trash (or gone) and the screen closes. On failure a message is shown.
     */
    fun onRestoreClick() {
        if (mode != DetailMode.TRASHED || isWriting) return
        startWrite(WriteFailure.RESTORE, "Could not restore the receipt") {
            repository.restoreFromTrash(receiptId)
            true
        }
    }

    fun onDeletePermanentlyClick() {
        if (mode != DetailMode.TRASHED || isWriting) return
        isDeletePermanentlyDialogOpen = true
    }

    fun onDeletePermanentlyDismiss() {
        isDeletePermanentlyDialogOpen = false
    }

    /**
     * "Delete permanently" in the question: deletes the receipt permanently in the application scope, but only if it
     * is still in the trash with the `deleted_at` this screen shows. On success Room reports no row and the screen
     * closes; if it was restored meanwhile, the delete is skipped and the screen closes through
     * [CloseReason.RESTORED]. On failure a message is shown.
     */
    fun onDeletePermanentlyConfirm() {
        isDeletePermanentlyDialogOpen = false
        if (mode != DetailMode.TRASHED || isWriting) return
        val shown = ((content.value as? DetailContent.Loaded)?.trash ?: return).movedAtMillis
        startWrite(WriteFailure.DELETE_PERMANENTLY, "Could not delete the receipt permanently") {
            val result = repository.deletePermanently(listOf(TrashedRef(receiptId, shown)))
            check(result.failed == 0) { "The permanent delete of receipt $receiptId failed" }
            // Deleted: the screen closes through Room. Skipped (restored, or moved to the trash again with a new
            // time): Room shows what happened, and the buttons work again.
            result.deleted == 1
        }
    }

    fun onWriteFailureShown() {
        writeFailure = null
    }

    /**
     * Runs [write] in the application scope with the buttons disabled. When it returns true the buttons stay disabled
     * (the screen is about to close through Room); false enables them again; a failure enables them and shows
     * [failure] once.
     */
    private fun startWrite(failure: WriteFailure, logMessage: String, write: suspend () -> Boolean) {
        isWriting = true
        writeFailure = null
        viewModelScope.launch {
            when (runInWriteScope(writeScope, TAG, logMessage, block = write)) {
                true -> Unit
                false -> isWriting = false
                null -> {
                    isWriting = false
                    writeFailure = failure
                }
            }
        }
    }

    /** The one place that decides what Room's answer means for this screen. */
    private fun contentFor(
        row: ReceiptWithPages?,
        reading: ReadingState,
        readAgain: Set<Long>,
        reported: Set<String>,
    ): DetailContent {
        if (row == null) return DetailContent.Closed(CloseReason.GONE)
        receiptUuid = row.receipt.uuid
        val deletedAt = row.receipt.deletedAt
        if (mode == DetailMode.ACTIVE && deletedAt != null) return DetailContent.Closed(CloseReason.MOVED_TO_TRASH)
        if (mode == DetailMode.TRASHED && deletedAt == null) return DetailContent.Closed(CloseReason.RESTORED)
        return DetailContent.Loaded(
            receipt = row.toDetail(reading, readAgain, isReported = row.receipt.uuid in reported),
            trash = deletedAt?.let { TrashedReceiptInfo(it, TrashRetention.daysLeft(it, clock.millis())) },
        )
    }

    private fun ReceiptWithPages.toDetail(reading: ReadingState, readAgain: Set<Long>, isReported: Boolean): ReceiptDetail {
        val stored = orderedPages()
        val shown = if (stored.isEmpty()) {
            listOf(DetailPage(key = "no-pages", file = null))
        } else {
            stored.map { page ->
                // The page's stored path if its stored name is valid; the screen shows the page only when it exists.
                val storedFile = receiptFiles.pageFileOrNull(receipt.uuid, page.fileName)
                DetailPage(
                    key = "${page.pageIndex}/${page.fileName}",
                    file = storedFile?.takeIf { it.isFile },
                    storedFile = storedFile,
                )
            }
        }
        return ReceiptDetail(
            id = receipt.id,
            uuid = receipt.uuid,
            capturedAtMillis = receipt.capturedAt,
            addedAtMillis = receipt.addedAt,
            values = receipt.values.shown(),
            status = statusOf(this, stored, reading, readAgain),
            note = receipt.note,
            pages = shown,
            storedPageCount = stored.size,
            canReport = mode == DetailMode.ACTIVE && !isReported && isReadingFinished &&
                receipt.values.mistakes().isNotEmpty() && shown.any { it.file != null },
        )
    }

    private fun statusOf(
        row: ReceiptWithPages,
        pages: List<ReceiptPageEntity>,
        reading: ReadingState,
        readAgain: Set<Long>,
    ): DetailStatus? {
        val failed = pages.withIndex().filter { it.value.ocrStatus == OcrStatus.FAILED }.map { it.index + 1 }
        val pending = pages.count { it.ocrStatus == OcrStatus.PENDING }
        val status = readStatus(row.receipt.values, pending, failed.isNotEmpty(), reading) ?: return null
        val isUnreadable = status == ReadStatus.UNREADABLE
        return DetailStatus(
            status = status,
            reading = reading,
            failedPages = failed.takeIf { isUnreadable && it.size < pages.size }.orEmpty(),
            canReadAgain = isUnreadable && mode == DetailMode.ACTIVE && pagesToReadAgain(row, readAgain).isNotEmpty(),
        )
    }

    /** The failed pages "Read again" can help: their image is there, and it was not used on them since the app started. */
    private fun pagesToReadAgain(row: ReceiptWithPages, readAgain: Set<Long>): List<Long> = row.pages
        .filter { it.ocrStatus == OcrStatus.FAILED && it.id !in readAgain }
        .filter { receiptFiles.pageFileOrNull(row.receipt.uuid, it.fileName)?.isFile == true }
        .map { it.id }

    companion object {
        private const val TAG = "ReceiptDetailViewModel"
        private const val LOAD_TAG = "ReceiptDetailLoad"

        internal const val KEY_EDITOR = "editor"
        internal const val KEY_CURRENCY_LIST_OPEN = "currency_list_open"
        internal const val KEY_DISCARD_DIALOG_OPEN = "discard_dialog_open"
        internal const val KEY_MOVE_TO_TRASH_DIALOG_OPEN = "move_to_trash_dialog_open"
        internal const val KEY_DELETE_PERMANENTLY_DIALOG_OPEN = "delete_permanently_dialog_open"

        /** The SavedStateHandle comes from the navigation entry (its saveable state), so it survives process death. */
        fun factory(container: AppContainer, receiptId: Long, mode: DetailMode): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ReceiptDetailViewModel(
                    receiptId = receiptId,
                    mode = mode,
                    repository = container.receiptRepository,
                    receiptFiles = container.receiptFiles,
                    clock = container.clock,
                    savedStateHandle = createSavedStateHandle(),
                    writeScope = container.appScope,
                    onLoadFailed = container::markDatabaseFailed,
                    saveToGallery = container.gallerySaver::save,
                    reports = container.mistakeReports,
                    reading = container.pageRecognition.state,
                ).also { viewModel ->
                    // Text recognition reads the open receipt first.
                    container.pageRecognition.onReceiptOpened(receiptId)
                    viewModel.addCloseable { container.pageRecognition.onReceiptClosed(receiptId) }
                }
            }
        }
    }
}
