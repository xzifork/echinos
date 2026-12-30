package io.github.xzifork.echinos.testutil

import io.github.xzifork.echinos.data.ShownCurrency
import io.github.xzifork.echinos.ui.detail.EditorActions
import io.github.xzifork.echinos.ui.detail.EditorTab
import io.github.xzifork.echinos.ui.detail.ReceiptDetailActions
import io.github.xzifork.echinos.ui.detail.ReportingActions
import io.github.xzifork.echinos.ui.detail.SharingActions
import io.github.xzifork.echinos.ui.detail.TrashActions

/** The receipt screen's events, of which a test names only those it needs. */
fun detailActions(
    onBack: () -> Unit = {},
    onEditClick: (EditorTab?) -> Unit = {},
    onReadAgainClick: () -> Unit = {},
    onUpdatePlayServicesClick: () -> Unit = {},
    onOpenDownloadPageClick: () -> Unit = {},
    editor: EditorActions = editorActions(),
    onMoveToTrashClick: () -> Unit = {},
    onMoveToTrashConfirm: () -> Unit = {},
    onMoveToTrashDismiss: () -> Unit = {},
    onRestoreClick: () -> Unit = {},
    onDeletePermanentlyClick: () -> Unit = {},
    onDeletePermanentlyConfirm: () -> Unit = {},
    onDeletePermanentlyDismiss: () -> Unit = {},
    onShareClick: () -> Unit = {},
    onShareUnavailableOk: () -> Unit = {},
    onSaveToGalleryClick: () -> Unit = {},
    onSaveConfirm: () -> Unit = {},
    onSaveDismiss: () -> Unit = {},
    onSaveNoSpaceOk: () -> Unit = {},
    onReportClick: () -> Unit = {},
    onWhoSeesItClick: () -> Unit = {},
    onReportConfirm: () -> Unit = {},
    onReportDismiss: () -> Unit = {},
    onReportCancel: () -> Unit = {},
    onNoMailAppOk: () -> Unit = {},
    onNoSpaceOk: () -> Unit = {},
) = ReceiptDetailActions(
    onBack = onBack,
    onEditClick = onEditClick,
    onReadAgainClick = onReadAgainClick,
    onUpdatePlayServicesClick = onUpdatePlayServicesClick,
    onOpenDownloadPageClick = onOpenDownloadPageClick,
    editor = editor,
    trash = TrashActions(
        onMoveToTrashClick = onMoveToTrashClick,
        onMoveToTrashConfirm = onMoveToTrashConfirm,
        onMoveToTrashDismiss = onMoveToTrashDismiss,
        onRestoreClick = onRestoreClick,
        onDeletePermanentlyClick = onDeletePermanentlyClick,
        onDeletePermanentlyConfirm = onDeletePermanentlyConfirm,
        onDeletePermanentlyDismiss = onDeletePermanentlyDismiss,
    ),
    sharing = SharingActions(
        onShareClick = onShareClick,
        onShareUnavailableOk = onShareUnavailableOk,
        onSaveToGalleryClick = onSaveToGalleryClick,
        onSaveConfirm = onSaveConfirm,
        onSaveDismiss = onSaveDismiss,
        onSaveNoSpaceOk = onSaveNoSpaceOk,
    ),
    reporting = ReportingActions(
        onReportClick = onReportClick,
        onWhoSeesItClick = onWhoSeesItClick,
        onConfirm = onReportConfirm,
        onDismiss = onReportDismiss,
        onCancel = onReportCancel,
        onNoMailAppOk = onNoMailAppOk,
        onNoSpaceOk = onNoSpaceOk,
    ),
)

/** The editor's events, of which a test names only those it needs. */
fun editorActions(
    onTabClick: (EditorTab) -> Unit = {},
    onTextChange: (String) -> Unit = {},
    onSuggestionClick: (value: String) -> Unit = {},
    onKey: () -> Unit = {},
    onSave: () -> Unit = {},
    onCancel: () -> Unit = {},
    onDiscardConfirm: () -> Unit = {},
    onDiscardKeepEditing: () -> Unit = {},
    onCurrencyPicked: (ShownCurrency) -> Unit = {},
    onCurrencyListOpen: () -> Unit = {},
    onCurrencyListDismiss: () -> Unit = {},
) = EditorActions(
    onTabClick = onTabClick,
    onTextChange = onTextChange,
    onSuggestionClick = onSuggestionClick,
    onKey = onKey,
    onSave = onSave,
    onCancel = onCancel,
    onDiscardConfirm = onDiscardConfirm,
    onDiscardKeepEditing = onDiscardKeepEditing,
    onCurrencyPicked = onCurrencyPicked,
    onCurrencyListOpen = onCurrencyListOpen,
    onCurrencyListDismiss = onCurrencyListDismiss,
)
