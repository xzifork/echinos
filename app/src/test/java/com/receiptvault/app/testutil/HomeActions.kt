package com.receiptvault.app.testutil

import com.receiptvault.app.ui.home.CaptureActions
import com.receiptvault.app.ui.home.HomeActions
import com.receiptvault.app.ui.home.HomeMenuActions
import com.receiptvault.app.ui.home.Search
import com.receiptvault.app.ui.home.SearchActions

/** The list screen's events, of which a test names only those it needs. */
fun homeActions(
    onReceiptClick: (receiptId: Long) -> Unit = {},
    onScrolledToReceipt: (uuid: String) -> Unit = {},
    onUpdatePlayServicesClick: () -> Unit = {},
    onBlockingProblemOk: () -> Unit = {},
    onScanClick: () -> Unit = {},
    onImportClick: () -> Unit = {},
    onScanHintConfirm: () -> Unit = {},
    onScanHintDismiss: () -> Unit = {},
    onCombine: () -> Unit = {},
    onImportSeparately: () -> Unit = {},
    onImportChoiceDismiss: () -> Unit = {},
    onExportClick: () -> Unit = {},
    onImportBackupClick: () -> Unit = {},
    onTrashClick: () -> Unit = {},
    onSearchOpen: () -> Unit = {},
    onSearchChange: ((Search) -> Search) -> Unit = {},
    onSearchClose: () -> Unit = {},
) = HomeActions(
    onReceiptClick = onReceiptClick,
    onScrolledToReceipt = onScrolledToReceipt,
    onUpdatePlayServicesClick = onUpdatePlayServicesClick,
    onBlockingProblemOk = onBlockingProblemOk,
    capture = CaptureActions(
        onScanClick = onScanClick,
        onImportClick = onImportClick,
        onScanHintConfirm = onScanHintConfirm,
        onScanHintDismiss = onScanHintDismiss,
        onCombine = onCombine,
        onImportSeparately = onImportSeparately,
        onImportChoiceDismiss = onImportChoiceDismiss,
    ),
    menu = HomeMenuActions(onExportClick = onExportClick, onImportClick = onImportBackupClick, onTrashClick = onTrashClick),
    search = SearchActions(onOpen = onSearchOpen, onChange = onSearchChange, onClose = onSearchClose),
)
