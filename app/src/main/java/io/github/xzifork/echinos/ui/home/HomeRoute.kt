package io.github.xzifork.echinos.ui.home

import android.content.res.Resources
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.update.AppUpdater
import io.github.xzifork.echinos.ui.backup.BackupUi
import io.github.xzifork.echinos.ui.error.DatabaseErrorRoute
import io.github.xzifork.echinos.ui.openPlayServicesUpdate
import io.github.xzifork.echinos.ui.update.rememberUpdateActions

/**
 * Connects [HomeViewModel], the document scanner and the photo picker to the stateless [HomeScreen]. The [scanLauncher]
 * and [showPhotoPicker] are created by the caller with [rememberScanLauncher] and [rememberPhotoPicker], wired to the
 * same view model. [onReceiptClick] opens a receipt and returns whether it did (a second tap while one opens is
 * ignored), so only an opened receipt loses its "New" mark; [onTrashClick] opens the trash. [backup] connects the ⋮
 * menu's "Export" and "Import" to the save and open screens. Both are off together: while a job is not idle (running or
 * its result is showing), and while a receipt is being saved, because an export would miss it. When no app can show those
 * screens, the job surface's route shows a dialog (BackupRoute), not the list.
 *
 * [updater] gives the update's card and menu entry, null neither; "Install" is off while [canInstall] is false.
 *
 * [viewModel] is the activity-scoped instance, passed in explicitly: an instance created here with viewModel()
 * would be scoped to the navigation entry and would never see a scan or picker result delivered to the activity's
 * instance.
 */
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    scanLauncher: ScanLauncher,
    showPhotoPicker: () -> Unit,
    onReceiptClick: (receiptId: Long) -> Boolean,
    onTrashClick: () -> Unit,
    backup: BackupUi? = null,
    updater: AppUpdater? = null,
    canInstall: Boolean = true,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    // Null exactly while the backup jobs are Idle.
    val backupSurface = backup?.viewModel?.dialog?.collectAsState()?.value

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showHomeMessage(message, resources)
        }
    }

    if (state.loadFailed) {
        // The list query failed after the database opened (logged by HomeViewModel under "HomeListLoad"). The view
        // model has also set the database status to Failed, so AppContent switches to the same screen; this
        // covers the frame in between. An open failure never gets here, AppContent shows the error screen for it.
        DatabaseErrorRoute(updater, canInstall)
        return
    }
    val search = viewModel.search
    val searchResults by search.results.collectAsStateWithLifecycle()
    // Nothing is left to search: receipts that come later start with the whole list.
    val hasNone = state.receipts?.isEmpty() == true
    LaunchedEffect(hasNone) { if (hasNone) search.close() }
    val updateActions = rememberUpdateActions(updater, onList = true)
    HomeScreen(
        state = state,
        actions = remember(
            viewModel, scanLauncher, showPhotoPicker, onReceiptClick, onTrashClick, backup, updateActions, context, resources,
        ) {
            HomeActions(
                onReceiptClick = { id ->
                    if (onReceiptClick(id)) {
                        state.receipts?.firstOrNull { it.id == id }?.let { viewModel.onReceiptOpened(it.uuid) }
                    }
                },
                onReceiptsShown = viewModel.onReceiptsShown,
                onScrolledToReceipt = viewModel::onScrolledToReceipt,
                onUpdatePlayServicesClick = { openPlayServicesUpdate(context) },
                onBlockingProblemOk = viewModel::onBlockingProblemAcknowledged,
                capture = CaptureActions(
                    onScanClick = { if (viewModel.onScanClick(scanLauncher.playServicesAvailable())) scanLauncher.launch() },
                    onImportClick = { if (viewModel.onImportClick()) showPhotoPicker() },
                    onScanHintConfirm = { if (viewModel.onScanHintConfirmed()) scanLauncher.launch() },
                    onScanHintDismiss = viewModel::onScanHintDismissed,
                    onCombine = viewModel::onCombineChosen,
                    onImportSeparately = viewModel::onImportSeparatelyChosen,
                    onImportChoiceDismiss = viewModel::onImportChoiceDismissed,
                ),
                menu = HomeMenuActions(
                    onExportClick = {
                        if (backup != null && backup.viewModel.onExportClick()) {
                            backup.showSaveScreen(resources.getString(R.string.export_file_name, backup.viewModel.exportTimestamp()))
                        }
                    },
                    onImportClick = { if (backup != null && backup.viewModel.onImportClick()) backup.showOpenScreen() },
                    onTrashClick = onTrashClick,
                ),
                search = SearchActions(onOpen = viewModel::onSearchClick, onChange = search::change, onClose = search::close),
                update = updateActions,
            )
        },
        search = search.current,
        searchResults = searchResults,
        backupEnabled = backup != null && backupSurface == null && !state.isSaving,
        update = updater?.state?.collectAsStateWithLifecycle()?.value,
        canInstall = canInstall,
        snackbarHostState = snackbarHostState,
    )
}

/**
 * Shows [message] as a snackbar: a message that [stays until dismissed][HomeMessage.staysUntilDismissed] ("Couldn't
 * save the receipt.", "3 of 5 photos imported…") has a ✕ and no time limit; every other one goes after a short time.
 */
internal suspend fun SnackbarHostState.showHomeMessage(message: HomeMessage, resources: Resources) {
    val stays = message.staysUntilDismissed
    showSnackbar(
        message = message.text(resources),
        withDismissAction = stays,
        duration = if (stays) SnackbarDuration.Indefinite else SnackbarDuration.Short,
    )
}
