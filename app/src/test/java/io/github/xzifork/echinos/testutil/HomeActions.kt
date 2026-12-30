package io.github.xzifork.echinos.testutil

import io.github.xzifork.echinos.ui.home.CaptureActions
import io.github.xzifork.echinos.ui.home.HomeActions
import io.github.xzifork.echinos.ui.home.HomeMenuActions
import io.github.xzifork.echinos.ui.home.Search
import io.github.xzifork.echinos.ui.home.SearchActions

/** The list screen's events, of which a test names only those it needs. */
fun homeActions(
    onReceiptClick: (receiptId: Long) -> Unit = {},
    onReceiptsShown: (receiptIds: List<Long>) -> Unit = {},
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
    onReceiptsShown = onReceiptsShown,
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
