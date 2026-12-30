package io.github.xzifork.echinos

import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.xzifork.echinos.data.DatabaseStatus
import io.github.xzifork.echinos.data.archive.ArchiveJobState
import io.github.xzifork.echinos.data.update.UpdateDownloads
import io.github.xzifork.echinos.ui.AppContent
import io.github.xzifork.echinos.ui.backup.BackupUi
import io.github.xzifork.echinos.ui.backup.BackupViewModel
import io.github.xzifork.echinos.ui.backup.rememberOpenScreen
import io.github.xzifork.echinos.ui.backup.rememberSaveScreen
import io.github.xzifork.echinos.ui.detail.ReceiptDetailViewModel
import io.github.xzifork.echinos.ui.home.HomeViewModel
import io.github.xzifork.echinos.ui.home.rememberPhotoPicker
import io.github.xzifork.echinos.ui.home.rememberScanLauncher
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import io.github.xzifork.echinos.ui.trash.TrashViewModel
import kotlinx.coroutines.Job

class MainActivity : ComponentActivity() {

    /**
     * The start-up work this activity started ([AppContainer.openDatabase]: open, finish interrupted deletes, purge),
     * or null when it was already started in this process (a recreated activity, or the app's screen opened again).
     * Tests join it.
     */
    internal var startupJob: Job? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        opened = savedInstanceState?.getString(KEY_OPENED)?.let(Opened::valueOf)
        wasRecreated = savedInstanceState?.getBoolean(KEY_RECREATED) == true
        val container = (application as EchinosApp).container
        // The start-up work runs once per process, when the app's screen is first created, before the database check
        // below; never in a process another app started in the background to read a shared image. openDatabase() does
        // nothing when it was already started.
        startupJob = container.openDatabase()
        setContent {
            EchinosTheme {
                val databaseStatus by container.databaseStatus.collectAsStateWithLifecycle()
                // Activity-scoped and created before the database check, so the scanner's and the photo picker's
                // result launchers are registered from the first frame: a result delivered after the activity (or
                // the process) was recreated is handled even while the database opens. AppContent passes this
                // instance into the list screen.
                val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
                val scanLauncher = rememberScanLauncher(
                    onScanFinished = homeViewModel::onScanFinished,
                    onScannerUnavailable = homeViewModel::onScannerUnavailable,
                )
                val showPhotoPicker = rememberPhotoPicker(
                    onImagesPicked = homeViewModel::onImagesPicked,
                    onUnavailable = homeViewModel::onPickerUnavailable,
                )
                // The same for the backup's save and open screens: registered from the first frame.
                val backupViewModel: BackupViewModel = viewModel(factory = BackupViewModel.factory(container, applicationContext))
                val showSaveScreen = rememberSaveScreen(
                    onDocumentCreated = backupViewModel::onExportDocumentCreated,
                    onUnavailable = backupViewModel::onExportPickerUnavailable,
                )
                val showOpenScreen = rememberOpenScreen(
                    onDocumentPicked = backupViewModel::onImportDocumentPicked,
                    onUnavailable = backupViewModel::onImportPickerUnavailable,
                )
                // "Install" closes the app, so it never runs into a save, an export or an import.
                val runningSaves by container.savesInProgress.collectAsStateWithLifecycle()
                val archiveJob by container.archiveJobs.state.collectAsStateWithLifecycle()
                val canInstall = runningSaves == 0 && archiveJob !is ArchiveJobState.Running
                val fileToInstall = container.updater?.state?.collectAsStateWithLifecycle()?.value?.fileToInstall
                if (fileToInstall != null) {
                    LaunchedEffect(fileToInstall) {
                        container.updater?.onFileTaken()
                        if (canInstall) openInstaller(fileToInstall)
                    }
                }
                AppContent(
                    databaseStatus = databaseStatus,
                    homeViewModel = homeViewModel,
                    scanLauncher = scanLauncher,
                    showPhotoPicker = showPhotoPicker,
                    detailViewModelFactory = { receiptId, mode ->
                        ReceiptDetailViewModel.factory(container, receiptId, mode)
                    },
                    trashViewModelFactory = { TrashViewModel.factory(container) },
                    onCloseApp = ::closeApp,
                    backup = remember(backupViewModel, showSaveScreen, showOpenScreen) {
                        BackupUi(backupViewModel, showSaveScreen, showOpenScreen)
                    },
                    updater = container.updater,
                    canInstall = canInstall,
                )
            }
        }
    }

    /**
     * What the app itself opened last and the user has not come back from: coming back from it is not an opening of the
     * app, after which a waiting update shows its card. Kept in the saved state, because Android may close the app meanwhile.
     */
    private var opened: Opened? = null

    /** The activity was only created anew, for example when the phone turned. */
    private var wasRecreated = false

    private enum class Opened { INSTALLER, ANYTHING_ELSE }

    /** Every start of another activity goes through this or [startIntentSenderForResult]. */
    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
        opened = Opened.ANYTHING_ELSE
    }

    @Deprecated("Deprecated in Java")
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        @Suppress("DEPRECATION")
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
        opened = Opened.ANYTHING_ELSE
    }

    /** Android's installer asks "Do you want to update this app?" and closes the app when it installs. */
    private fun openInstaller(file: Uri) {
        // ACTION_VIEW would offer every app that opens APKs.
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(file, UpdateDownloads.APK_MIME_TYPE)
            // A task of its own: in the app's, "Open" on the installer's last screen takes the app for open and closes both.
            // It replaces a question left open before.
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        try {
            startActivity(intent)
            opened = Opened.INSTALLER
        } catch (e: RuntimeException) {
            Log.w(TAG, "Android's installer does not open", e)
            (application as EchinosApp).container.updater?.onNotUpdated()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_OPENED, opened?.name)
        outState.putBoolean(KEY_RECREATED, isChangingConfigurations)
    }

    /**
     * The app comes back to the screen: a text recognition run starts, so "Not read yet" ends once internet, an update of
     * Google Play services or a restart has helped. At the first start the run waits for the database
     * ([AppContainer.openDatabase]). The text file of an old report is deleted.
     */
    override fun onStart() {
        super.onStart()
        val container = (application as EchinosApp).container
        container.deleteOldReport()
        if (container.databaseStatus.value == DatabaseStatus.Ready) container.requestRecognition()
        container.updater?.onStart(isOpening = opened == null && !wasRecreated)
        wasRecreated = false
    }

    override fun onResume() {
        super.onResume()
        // Android's installer may cover the app without stopping it, so its end shows only here.
        val updater = (application as EchinosApp).container.updater
        if (opened == Opened.INSTALLER) updater?.onNotUpdated()
        opened = null
        updater?.onResume()
    }

    override fun onPause() {
        super.onPause()
        (application as EchinosApp).container.updater?.onPause()
    }

    override fun onStop() {
        super.onStop()
        (application as EchinosApp).container.updater?.onStop()
    }

    /**
     * "Close app" on the database-error screen after a failed safety copy: finishes the task, then ends the process,
     * because a failed safety copy is final for the process and only a new process tries again (Home or Back would
     * leave it running).
     */
    private fun closeApp() {
        finishAndRemoveTask()
        (application as EchinosApp).endProcess()
    }

    private companion object {
        const val TAG = "MainActivity"
        const val KEY_OPENED = "opened"
        const val KEY_RECREATED = "recreated"
    }
}
