package io.github.xzifork.echinos.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.ui.components.LocalScreenInert
import io.github.xzifork.echinos.ui.dayAdded
import io.github.xzifork.echinos.ui.openDownloadPage
import io.github.xzifork.echinos.ui.openPlayServicesUpdate
import io.github.xzifork.echinos.ui.openPrivacyPage
import java.time.LocalDate

/**
 * Connects [ReceiptDetailViewModel] to the stateless [ReceiptDetailScreen], in either mode.
 *
 * [onBack] leaves the screen with the app bar's back arrow (a user Back, like the system Back). [onClose] leaves it
 * because Room reports a state this screen does not show: the screen closes on its own only on what Room successfully
 * reports ([DetailContent.Closed]), never while loading or after a query failure. Before closing it calls
 * [onMovedToTrash] (opened from the list, the receipt is now in the trash) or [onRestored] (opened from the trash, the
 * receipt is now out of it; with the receipt's uuid, for the "New" mark) once, so the screen below shows the message.
 *
 * [onDateCorrected] is called after a Save that changed the receipt's date, so the list shows it at its new place.
 *
 * Share: when the view model hands over a checked share ([ReceiptSharing.pendingShare]), this starts Android's
 * share sheet with [startActivity] (the activity's own; replaced only by tests) and reports how it went: no app at all
 * (`ActivityNotFoundException`) shows "Can't share", any other failure "Couldn't open the share sheet.". Every resume
 * of the activity (for example back from the share sheet) lets Share be tapped again. A prepared report
 * ([MistakeReporting.pendingMail]) opens the mail app the same way.
 */
@Composable
fun ReceiptDetailRoute(
    viewModel: ReceiptDetailViewModel,
    onClose: () -> Unit,
    onMovedToTrash: () -> Unit = {},
    onRestored: (uuid: String?) -> Unit = {},
    onDateCorrected: (uuid: String, date: LocalDate?) -> Unit = { _, _ -> },
    onBack: () -> Unit = onClose,
    startActivity: ((Intent) -> Unit)? = null,
) {
    val content by viewModel.content.collectAsStateWithLifecycle()
    val sharing = viewModel.sharing
    val reporting = viewModel.reporting
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        sharing.onResumed()
        reporting.onResumed()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { reporting.onStopped() }
    val currentOnClose by rememberUpdatedState(onClose)
    val currentOnMovedToTrash by rememberUpdatedState(onMovedToTrash)
    val currentOnRestored by rememberUpdatedState(onRestored)
    LaunchedEffect(content) {
        val closed = content as? DetailContent.Closed ?: return@LaunchedEffect
        when (closed.reason) {
            CloseReason.MOVED_TO_TRASH -> currentOnMovedToTrash()
            CloseReason.RESTORED -> currentOnRestored(viewModel.receiptUuid)
            CloseReason.GONE -> Unit
        }
        currentOnClose()
    }

    val currentOnDateCorrected by rememberUpdatedState(onDateCorrected)
    val correctedDate = viewModel.correctedDate
    LaunchedEffect(correctedDate) {
        if (correctedDate == null) return@LaunchedEffect
        viewModel.receiptUuid?.let { currentOnDateCorrected(it, correctedDate.date) }
        viewModel.onDateCorrectionReported()
    }

    val loaded = content as? DetailContent.Loaded
    if (loaded == null) {
        // Loading (normally a few milliseconds), or about to close: a plain background, no spinner flash.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }

    val snackbarHostState = remember { SnackbarHostState() }
    SnackbarOnce(viewModel.writeFailure, snackbarHostState, viewModel::onWriteFailureShown) { failure ->
        stringResource(
            when (failure) {
                WriteFailure.MOVE_TO_TRASH -> R.string.detail_move_to_trash_failed
                WriteFailure.RESTORE -> R.string.restore_failed
                WriteFailure.DELETE_PERMANENTLY -> R.string.delete_permanently_failed
            },
        )
    }
    SnackbarOnce(sharing.shareMessage, snackbarHostState, sharing::onShareMessageShown) { message ->
        when (message) {
            ShareMessage.NO_IMAGES -> stringResource(R.string.share_no_images)
            ShareMessage.FAILED -> stringResource(R.string.share_failed)
        }
    }
    SnackbarOnce(sharing.saveMessage, snackbarHostState, sharing::onSaveMessageShown) { message ->
        when (message) {
            SaveMessage.SAVED -> stringResource(R.string.gallery_save_done, stringResource(R.string.gallery_album))
            SaveMessage.NO_IMAGES -> stringResource(R.string.gallery_save_no_images)
            SaveMessage.FAILED -> stringResource(R.string.gallery_save_failed)
        }
    }
    SnackbarOnce(reporting.message, snackbarHostState, reporting::onMessageShown) { message ->
        when (message) {
            ReportMessage.NO_IMAGES -> stringResource(R.string.share_no_images)
            ReportMessage.FAILED -> stringResource(R.string.report_failed)
            ReportMessage.NO_BROWSER -> stringResource(R.string.report_no_browser)
        }
    }
    val context = LocalContext.current
    val start = startActivity ?: { intent: Intent -> context.startActivity(intent) }
    val pendingShare = sharing.pendingShare
    // Not from a screen that no longer takes input (sliding away after Back while the files were checked): the share
    // sheet would open over the list. Its view model is cleared once it is gone.
    if (pendingShare != null && !LocalScreenInert.current) {
        val chooserTitle = stringResource(R.string.share_chooser_title)
        LaunchedEffect(pendingShare) {
            // The screen may have moved on since the files were checked (a write, the editor): then nothing starts.
            if (!sharing.onShareSheetStarting(pendingShare)) return@LaunchedEffect
            val outcome = try {
                start(ShareRequest.chooserIntent(context, pendingShare, chooserTitle))
                ShareSheetOutcome.STARTED
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No app can share images", e)
                ShareSheetOutcome.UNAVAILABLE
            } catch (e: RuntimeException) {
                // For example a share of hundreds of pages that exceeds Android's transaction limit.
                Log.w(TAG, "Could not open the share sheet", e)
                ShareSheetOutcome.FAILED
            }
            sharing.onShareSheetResult(pendingShare, outcome)
        }
    }

    val pendingMail = reporting.pendingMail
    if (pendingMail != null && !LocalScreenInert.current) {
        LaunchedEffect(pendingMail) {
            try {
                start(ReportMailRequest.intent(context, pendingMail))
                reporting.onMailAppStarted()
            } catch (e: RuntimeException) {
                // No mail app any more, or it refused.
                Log.w(TAG, "Could not open the mail app", e)
                reporting.onMailAppFailed()
            }
        }
    }

    ReceiptDetailScreen(
        receipt = loaded.receipt,
        trash = loaded.trash,
        isWriting = viewModel.isWriting,
        showMoveToTrashDialog = viewModel.isMoveToTrashDialogOpen,
        showDeletePermanentlyDialog = viewModel.isDeletePermanentlyDialogOpen,
        // Shown only once the receipt has loaded, so after process death the editor reopens with everything typed (and
        // its "Discard changes?" question) then.
        editor = viewModel.editor?.let {
            EditorUi(
                editor = it,
                isSaving = viewModel.isEditSaving,
                showSaveError = viewModel.editSaveFailed,
                showDiscardQuestion = viewModel.isDiscardDialogOpen,
                showCurrencyList = viewModel.isCurrencyListOpen,
                addedOn = dayAdded(loaded.receipt.addedAtMillis),
                today = viewModel.today,
            )
        },
        sharing = SharingUi(
            showShareUnavailable = sharing.isShareUnavailableOpen,
            pagesToSave = sharing.pagesToSave,
            isSavingToGallery = sharing.isSavingToGallery,
            saveNoSpace = sharing.saveNoSpace,
        ),
        reporting = when {
            reporting.isQuestionOpen -> ReportingUi.QUESTION
            reporting.isPreparing -> ReportingUi.PREPARING
            reporting.isNoMailAppOpen -> ReportingUi.NO_MAIL_APP
            reporting.isNoSpaceOpen -> ReportingUi.NO_SPACE
            else -> null
        },
        actions = remember(viewModel, context, onBack) {
            ReceiptDetailActions(
                onBack = onBack,
                onEditClick = viewModel::onEditClick,
                onReadAgainClick = viewModel::onReadAgainClick,
                onUpdatePlayServicesClick = { openPlayServicesUpdate(context) },
                onOpenDownloadPageClick = { openDownloadPage(context) },
                editor = viewModel.editorActions(),
                trash = viewModel.trashActions(),
                sharing = sharing.actions(),
                reporting = reporting.actions(context),
            )
        },
        snackbarHostState = snackbarHostState,
    )
}

private fun ReceiptDetailViewModel.editorActions() = EditorActions(
    onTabClick = ::onEditorTabClick,
    onTextChange = ::onEditorTextChange,
    onSuggestionClick = ::onSuggestionClick,
    onKey = ::onEditorKey,
    onSave = ::onEditSave,
    onCancel = ::onEditCancel,
    onDiscardConfirm = ::onDiscardConfirm,
    onDiscardKeepEditing = ::onDiscardKeepEditing,
    onCurrencyPicked = ::onCurrencyPicked,
    onCurrencyListOpen = ::onCurrencyListOpen,
    onCurrencyListDismiss = ::onCurrencyListDismiss,
)

private fun ReceiptDetailViewModel.trashActions() = TrashActions(
    onMoveToTrashClick = ::onMoveToTrashClick,
    onMoveToTrashConfirm = ::onMoveToTrashConfirm,
    onMoveToTrashDismiss = ::onMoveToTrashDismiss,
    onRestoreClick = ::onRestoreClick,
    onDeletePermanentlyClick = ::onDeletePermanentlyClick,
    onDeletePermanentlyConfirm = ::onDeletePermanentlyConfirm,
    onDeletePermanentlyDismiss = ::onDeletePermanentlyDismiss,
)

private fun ReceiptSharing.actions() = SharingActions(
    onShareClick = ::onShareClick,
    onShareUnavailableOk = ::onShareUnavailableOk,
    onSaveToGalleryClick = ::onSaveToGalleryClick,
    onSaveConfirm = ::onSaveConfirm,
    onSaveDismiss = ::onSaveDismiss,
    onSaveNoSpaceOk = ::onSaveNoSpaceOk,
)

private fun MistakeReporting.actions(context: Context) = ReportingActions(
    onReportClick = { onReportClick(ReportMailRequest.hasMailApp(context)) },
    onWhoSeesItClick = { if (!openPrivacyPage(context)) onNoBrowser() },
    onConfirm = ::onConfirm,
    onDismiss = ::onDismiss,
    onCancel = ::onCancel,
    onNoMailAppOk = ::onNoMailAppOk,
    onNoSpaceOk = ::onNoSpaceOk,
)

/** Shows the snackbar [text] of [message] while there is one, then calls [onShown], which clears it. */
@Composable
private fun <T : Any> SnackbarOnce(
    message: T?,
    snackbarHostState: SnackbarHostState,
    onShown: () -> Unit,
    text: @Composable (T) -> String,
) {
    if (message == null) return
    val shownText = text(message)
    LaunchedEffect(message) {
        snackbarHostState.showSnackbar(shownText)
        onShown()
    }
}

private const val TAG = "ReceiptDetailRoute"
