package io.github.xzifork.echinos.ui.detail

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import io.github.xzifork.echinos.data.MistakeReports
import io.github.xzifork.echinos.data.ReceiptWithPages
import io.github.xzifork.echinos.data.mistakes
import io.github.xzifork.echinos.ui.savedState
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A short message after "Report mistake", shown once. */
enum class ReportMessage {
    /** "Couldn't open the mail app.": it refused, or the report could not be prepared (no picture, no space). */
    FAILED,

    /** "No app can open web pages.", after "Who sees it". */
    NO_BROWSER,
}

/**
 * "Report mistake" ([ReceiptDetailViewModel.reporting]), offered while [ReceiptDetail.canReport]: it asks first
 * ([isQuestionOpen], saved state), prepares the report ([isPreparing]: the text file with the words of every page, read
 * once more) and hands it to the screen ([pendingMail]), which opens the mail app. Nothing is sent without the user, and
 * nothing of the receipt changes.
 *
 * The receipt counts as reported, so this is not offered again, once the mail app covered the screen ([onStopped]): the app
 * cannot know whether the mail was sent, and a list of mail apps that was closed again opened none.
 *
 * All functions are called on the main thread.
 *
 * @param receipt the receipt that may be reported now, or null (not shown, or in the trash).
 * @param row the same receipt in the database.
 * @param isScreenBusy a write, the editor, a question or a share is open or running.
 * @param planPages checks the page files ([ReceiptSharing.planOf]).
 */
class MistakeReporting(
    savedStateHandle: SavedStateHandle,
    private val scope: CoroutineScope,
    private val receipt: () -> ReceiptDetail?,
    private val row: () -> ReceiptWithPages?,
    private val isScreenBusy: () -> Boolean,
    private val planPages: suspend (ReceiptDetail) -> SharePlan?,
    private val zone: () -> ZoneId,
    private val reports: MistakeReports,
) {
    /** "Report this mistake?" is asking. Saved state. */
    var isQuestionOpen: Boolean by savedStateHandle.savedState(KEY_REPORT_QUESTION_OPEN, false)
        private set

    /** The "No app can send e-mail" dialog is open. Saved state. */
    var isNoMailAppOpen: Boolean by savedStateHandle.savedState(KEY_NO_MAIL_APP_OPEN, false)
        private set

    /** The report is being prepared: the screen shows "Preparing report…" with Cancel. In memory only. */
    var isPreparing: Boolean by mutableStateOf(false)
        private set
    private var preparing: Job? = null

    /** A prepared report: the screen opens the mail app with it, then calls [onMailAppStarted] or [onMailAppFailed]. */
    var pendingMail: ReportMail? by mutableStateOf(null)
        private set

    /** A short message the screen shows once, then calls [onMessageShown]. */
    var message: ReportMessage? by mutableStateOf(null)
        private set

    /** The receipt whose mail is on its way to the mail app, until this screen is back. In memory only. */
    private var openingMailOf: String? = null

    /** A report is asked about, prepared or on its way: nothing else starts meanwhile. */
    val isActive: Boolean
        get() = isQuestionOpen || isNoMailAppOpen || isPreparing || pendingMail != null || openingMailOf != null

    /** "Report mistake": asks, or says that [hasMailApp] is false. */
    fun onReportClick(hasMailApp: Boolean) {
        if (isActive || isScreenBusy() || receipt()?.canReport != true) return
        message = null
        if (hasMailApp) isQuestionOpen = true else isNoMailAppOpen = true
    }

    fun onNoMailAppOk() {
        isNoMailAppOpen = false
    }

    fun onDismiss() {
        isQuestionOpen = false
    }

    /** "Who sees it" found no browser. The question closes, because the message would be behind it. */
    fun onNoBrowser() {
        isQuestionOpen = false
        message = ReportMessage.NO_BROWSER
    }

    /** "Open mail app" in the question: prepares the report. */
    fun onConfirm() {
        if (!isQuestionOpen) return
        isQuestionOpen = false
        val receipt = receipt() ?: return
        val row = row() ?: return
        isPreparing = true
        preparing = scope.launch {
            val mail = try {
                prepare(receipt, row)
            } catch (e: CancellationException) {
                throw e // By onCancel, which has already closed the dialog.
            } catch (e: Exception) {
                Log.w(TAG, "Could not prepare the report of receipt ${receipt.id}", e)
                null
            }
            isPreparing = false
            pendingMail = mail
            if (mail == null) message = ReportMessage.FAILED
        }
    }

    /** The report of [receipt], or null when none of its pictures can be read. */
    private suspend fun prepare(receipt: ReceiptDetail, row: ReceiptWithPages): ReportMail? {
        val plan = planPages(receipt) as? SharePlan.Ready ?: return null
        val fileName = ShareRequest.displayName(receipt.capturedAtMillis, zone(), number = 1, total = 1, extension = "txt")
        return ReportMail(plan.pages, reports.writeFile(row, fileName), row.receipt.values.mistakes())
    }

    /** "Cancel" in "Preparing report…". */
    fun onCancel() {
        preparing?.cancel()
        isPreparing = false
    }

    fun onMailAppStarted() {
        pendingMail = null
        openingMailOf = receipt()?.uuid
    }

    fun onMailAppFailed() {
        pendingMail = null
        message = ReportMessage.FAILED
    }

    /** Another screen covers the app. */
    fun onStopped() {
        openingMailOf?.let { reports.setReported(it, true) }
    }

    /** The app is back in front. */
    fun onResumed() {
        openingMailOf = null
    }

    fun onMessageShown() {
        message = null
    }

    private companion object {
        const val TAG = "MistakeReporting"

        const val KEY_REPORT_QUESTION_OPEN = "report_question_open"
        const val KEY_NO_MAIL_APP_OPEN = "no_mail_app_open"
    }
}
