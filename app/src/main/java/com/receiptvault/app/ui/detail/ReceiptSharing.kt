package com.receiptvault.app.ui.detail

import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.SharedPage
import com.receiptvault.app.ui.savedState
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A short message after Share, shown once. */
enum class ShareMessage {
    /** "No images to share.": no page can be read, or the receipt has no stored pages. */
    NO_IMAGES,

    /** "Couldn't open the share sheet.": starting it failed (other than no app at all). */
    FAILED,
}

/**
 * "Save 3 pages to gallery?", asked before every save: [count] is the number of pages that can be read, which the save
 * copies.
 */
@Immutable
data class SaveQuestion(val count: Int)

/** A short message after Save to gallery, shown once. */
enum class SaveMessage {
    /** "Saved to the Receipt Vault folder.": every readable page is in the gallery. */
    SAVED,

    /** "No images to save.": no page can be read. */
    NO_IMAGES,

    /** "Couldn't save to gallery. Try again.": the page check or the save failed. */
    FAILED,
}

/** The "Not enough space" dialog after Save to gallery: [bytesToFree] is how much more the pages need, when known. */
@Immutable
data class SaveNoSpace(val bytesToFree: Long?)

/** How starting the share sheet for a [SharePlan.Ready] went ([ReceiptSharing.onShareSheetResult]). */
enum class ShareSheetOutcome {
    STARTED,

    /** No app can receive images (`ActivityNotFoundException`): the "Can't share" dialog. */
    UNAVAILABLE,

    /** Any other failure to start it (for example a too-large transaction): "Couldn't open the share sheet.". */
    FAILED,
}

/**
 * The two ways a receipt's pages leave the app ([ReceiptDetailViewModel.sharing]), offered while it is opened from the
 * list. Both check every page file off the main thread first and take the pages that can be read. Nothing is written in
 * the app: no file, no row.
 *
 * - Share: [onShareClick] hands the checked pages to the screen ([pendingShare]), which starts Android's share sheet and
 *   reports back ([onShareSheetResult]), or says "No images to share." when none can be read. Further taps are ignored
 *   until the activity resumes ([onResumed]) or the attempt failed. The "Can't share" dialog is saved state.
 * - Save to gallery: [onSaveToGalleryClick] always asks first ([saveQuestion], saved state; "No images to save." when
 *   none can be read). Its Save checks again (asking again when the number changed) and copies the pages to the gallery
 *   in [scope] ([isSavingToGallery]): the screen shows a blocking progress dialog and ignores Back meanwhile, then
 *   "Saved to the Receipt Vault folder.", "Couldn't save to gallery. Try again." or the "Not enough space"
 *   ([saveNoSpace], saved state). If [scope] ends during the save, the save is cancelled; [saveToGallery] then leaves
 *   nothing of it behind unless it was already publishing, which it finishes.
 *
 * A check that finishes after the screen moved on ([isScreenBusy], or no [receipt] any more) is dropped. All functions
 * are called on the main thread.
 *
 * @param receipt the receipt whose pages may leave the app now, or null (not shown, or in the trash).
 * @param isScreenBusy a move, restore or delete is running, or the editor or the move-to-trash question is open.
 * @param checkPages [ShareRequest.checkPages]; runs off the main thread.
 * @param zone the phone's current zone, for the names other apps see.
 * @param saveToGallery copies pages to the gallery, all or nothing ([com.receiptvault.app.data.GallerySaver.save]).
 */
class ReceiptSharing(
    private val receiptId: Long,
    savedStateHandle: SavedStateHandle,
    private val scope: CoroutineScope,
    private val receipt: () -> ReceiptDetail?,
    private val isScreenBusy: () -> Boolean,
    private val checkPages: (List<File?>) -> List<SharePageCheck>,
    private val zone: () -> ZoneId,
    private val saveToGallery: suspend (List<SharedPage>) -> GallerySaveResult,
) {
    /** The "Can't share" dialog is open: no app on the phone can receive images. Saved state. */
    var isShareUnavailableOpen: Boolean by savedStateHandle.savedState(KEY_SHARE_UNAVAILABLE_OPEN, false)
        private set

    /** A short message the screen shows once, then calls [onShareMessageShown]. */
    var shareMessage: ShareMessage? by mutableStateOf(null)
        private set

    /** A share whose files were checked: the screen starts the share sheet, then calls [onShareSheetResult]. */
    var pendingShare: SharePlan.Ready? by mutableStateOf(null)
        private set

    /**
     * Ignores further Share taps once one was taken: until the activity resumes (after the share sheet) or the attempt
     * failed. In memory only.
     */
    private var shareStarting = false
    private var shareJob: Job? = null

    /** Whether Share's page check is running (tests wait for it to finish). */
    internal val isShareCheckRunning: Boolean get() = shareJob?.isActive == true

    private var saveCount: Int? by savedStateHandle.savedState(KEY_SAVE_COUNT, null)

    /** "Save 3 pages to gallery?" is asking (null: no question). Saved state. */
    var saveQuestion: SaveQuestion?
        get() = saveCount?.let(::SaveQuestion)
        private set(value) {
            saveCount = value?.count
        }

    /**
     * A save to the gallery runs (its files are checked again, then copied): the screen shows its blocking progress
     * dialog and ignores Back. In memory only.
     */
    var isSavingToGallery: Boolean by mutableStateOf(false)
        private set

    /** A short message the screen shows once, then calls [onSaveMessageShown]. */
    var saveMessage: SaveMessage? by mutableStateOf(null)
        private set

    private var isSaveNoSpaceOpen: Boolean by savedStateHandle.savedState(KEY_SAVE_NO_SPACE_OPEN, false)
    private var saveBytesToFree: Long? by savedStateHandle.savedState(KEY_SAVE_NO_SPACE_BYTES, null)

    /** The "Not enough space" dialog after a save (null: no dialog). Saved state. */
    var saveNoSpace: SaveNoSpace?
        get() = if (isSaveNoSpaceOpen) SaveNoSpace(saveBytesToFree) else null
        private set(value) {
            isSaveNoSpaceOpen = value != null
            saveBytesToFree = value?.bytesToFree
        }

    /** The page check before the question, or the save itself. */
    private var saveJob: Job? = null

    /** Whether Save to gallery's page check or save is running (tests wait for it to finish). */
    internal val isSaveRunning: Boolean get() = saveJob?.isActive == true

    /**
     * Share: checks every page file, then shares the pages that can be read, or says "No images to share." when none
     * can. Ignored while a share is starting (a double tap).
     */
    fun onShareClick() {
        if (shareStarting || isShareCheckRunning || isSavingToGallery || pendingShare != null || isShareUnavailableOpen) return
        val receipt = receipt() ?: return
        shareStarting = true
        shareMessage = null
        shareJob = scope.launch {
            val plan = planOf(receipt)
            if (!isShareStillWanted()) {
                // The screen moved on meanwhile: no message or share sheet.
                shareStarting = false
                return@launch
            }
            when (plan) {
                null -> failShare(ShareMessage.FAILED)
                SharePlan.NoImages -> failShare(ShareMessage.NO_IMAGES)
                // The pages that can be read, without a question.
                is SharePlan.Ready -> pendingShare = plan
            }
        }
    }

    /**
     * The screen is about to start the share sheet for [plan]: true when it still may. False when the screen moved on
     * since the files were checked; the share is then dropped and Share works again.
     */
    fun onShareSheetStarting(plan: SharePlan.Ready): Boolean {
        if (pendingShare != plan) return false
        if (isShareStillWanted()) return true
        pendingShare = null
        shareStarting = false
        return false
    }

    /** The screen tried to start the share sheet for [plan]. */
    fun onShareSheetResult(plan: SharePlan.Ready, outcome: ShareSheetOutcome) {
        if (pendingShare != plan) return
        pendingShare = null
        when (outcome) {
            // The flag stays until the activity resumes, so a tap while the share sheet opens starts nothing.
            ShareSheetOutcome.STARTED -> Unit
            ShareSheetOutcome.UNAVAILABLE -> {
                shareStarting = false
                isShareUnavailableOpen = true
            }
            ShareSheetOutcome.FAILED -> failShare(ShareMessage.FAILED)
        }
    }

    private fun failShare(message: ShareMessage) {
        shareStarting = false
        shareMessage = message
    }

    /** The activity resumed (for example back from the share sheet): Share can be tapped again. */
    fun onResumed() {
        shareStarting = false
    }

    /** OK on "Can't share". */
    fun onShareUnavailableOk() {
        isShareUnavailableOpen = false
    }

    fun onShareMessageShown() {
        shareMessage = null
    }

    /**
     * "To gallery": checks every page file, then asks "Save 3 pages to gallery?" (the pages that can be read), or says
     * "No images to save.". Ignored while a check or save runs or the question is open (a double tap asks once).
     */
    fun onSaveToGalleryClick() {
        if (isSaveRunning || isSavingToGallery || saveQuestion != null || saveNoSpace != null) return
        val receipt = receipt() ?: return
        saveMessage = null
        saveJob = scope.launch {
            val plan = planToSave(receipt) ?: return@launch
            // Not over a write, the editor or another question that came up meanwhile.
            if (isSaveStillWanted()) saveQuestion = SaveQuestion(plan.pages.size)
        }
    }

    /** Cancel (or Back, or a tap outside) on the question: nothing is saved. */
    fun onSaveDismiss() {
        saveQuestion = null
    }

    /**
     * Save in the question: the progress dialog shows at once; the files are checked again (after a pause or process
     * death the saved number may be stale), then the readable pages are copied to the gallery; a changed number asks
     * again. The outcome is a message, or the "Not enough space" dialog.
     */
    fun onSaveConfirm() {
        val question = saveQuestion ?: return
        if (isSaveRunning || isSavingToGallery) return
        val receipt = receipt() ?: return
        saveQuestion = null
        saveMessage = null
        isSavingToGallery = true
        saveJob = scope.launch {
            try {
                val plan = planToSave(receipt) ?: return@launch
                when {
                    plan.pages.size != question.count -> saveQuestion = SaveQuestion(plan.pages.size)
                    // The screen may have moved on while the files were checked: then nothing is saved.
                    isSaveStillWanted() -> save(plan)
                }
            } finally {
                isSavingToGallery = false
            }
        }
    }

    private suspend fun save(plan: SharePlan.Ready) {
        val result = try {
            saveToGallery(plan.pages)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Save to gallery of receipt $receiptId failed", e)
            GallerySaveResult.Failed
        }
        when (result) {
            is GallerySaveResult.Saved -> saveMessage = SaveMessage.SAVED
            is GallerySaveResult.NoSpace -> saveNoSpace = SaveNoSpace(result.bytesToFree)
            GallerySaveResult.Failed -> saveMessage = SaveMessage.FAILED
        }
    }

    fun onSaveMessageShown() {
        saveMessage = null
    }

    /** OK (or Back, or a tap outside) on "Not enough space". */
    fun onSaveNoSpaceOk() {
        saveNoSpace = null
    }

    /** Whether a checked share may still go ahead: the screen has not moved on, and no save asks or says anything. */
    private fun isShareStillWanted(): Boolean =
        receipt() != null && !isScreenBusy() && saveQuestion == null && saveNoSpace == null

    /** The same for a save and its question: also not while Share starts or says it can't share. */
    private fun isSaveStillWanted(): Boolean = isShareStillWanted() && pendingShare == null && !isShareUnavailableOpen

    /** The readable pages of [receipt] for a save, or null after saying why there are none. */
    private suspend fun planToSave(receipt: ReceiptDetail): SharePlan.Ready? {
        val plan = planOf(receipt)
        if (plan is SharePlan.Ready) return plan
        saveMessage = if (plan == null) SaveMessage.FAILED else SaveMessage.NO_IMAGES
        return null
    }

    /** Checks every stored page of [receipt] and plans what leaves the app; null when the check failed. */
    private suspend fun planOf(receipt: ReceiptDetail): SharePlan? = try {
        val files = if (receipt.storedPageCount == 0) emptyList() else receipt.pages.map { it.storedFile }
        withContext(Dispatchers.IO) { ShareRequest.plan(checkPages(files), receipt.capturedAtMillis, zone()) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not check the pages of receipt $receiptId", e)
        null
    }

    private companion object {
        const val TAG = "ReceiptSharing"

        const val KEY_SHARE_UNAVAILABLE_OPEN = "share_unavailable_open"
        const val KEY_SAVE_COUNT = "save_count"
        const val KEY_SAVE_NO_SPACE_OPEN = "save_no_space_open"
        const val KEY_SAVE_NO_SPACE_BYTES = "save_no_space_bytes"
    }
}
