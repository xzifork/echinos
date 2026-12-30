package io.github.xzifork.echinos.data.update

import android.net.Uri
import android.util.Log
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Looks for a newer version of the app on GitHub, has Android download it ([UpdateDownloads]), checks the file and hands
 * it to Android's installer (docs/CONSTRAINTS.md, rules 1 and 2).
 *
 * - It starts nothing by itself: [MainActivity][io.github.xzifork.echinos.MainActivity] calls [onStart], [onResume],
 *   [onPause] and [onStop], so without the app's screen only Android's download goes on. It needs no database, and
 *   opening the receipts never waits for it.
 * - Every download and every installation starts with a tap, and both ask GitHub first, so a withdrawn version is never
 *   knowingly installed. Any answer that names another version drops the file.
 * - Only a file with the SHA-256 GitHub states is ever offered for installation.
 *
 * [scope] runs on the main thread, where every function is called and the state changes; [io] takes what blocks.
 */
class AppUpdater(
    /** The app's versionName. */
    private val installed: String,
    private val memory: UpdateMemory,
    private val downloads: UpdateDownloads,
    private val askGitHub: () -> ReleaseAnswer,
    /** Whether Android's switch that lets the app install updates is on. */
    private val mayInstall: () -> Boolean,
    /** Whether the list can be shown; without it the screen itself says that nothing is newer. */
    private val hasList: () -> Boolean,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(UpdateState(installedVersion = installed))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** The one task that asks GitHub: a check, or the start of a download or an installation. */
    private var task: Job? = null
    private var taskKind = TaskKind.AUTOMATIC_CHECK

    /** Follows the download while the app's screen shows. */
    private var following: Job? = null
    private var isStarted = false

    /** Whether the app was opened, not returned to from something it opened itself. */
    private var isOpening = false

    /** Keeps the start of a download and the deletion of old ones apart, so a new one is never taken for an old one. */
    private val downloadsLock = Mutex()

    private var status: UpdateStatus
        get() = _state.value.status
        set(value) = _state.update {
            it.copy(status = value, isUnseen = value.release != null && value.release?.version != memory.menuSeenVersion)
        }

    init {
        val release = memory.release
        if (release != null) {
            if (isNewerVersion(release.version, installed)) {
                status = when {
                    memory.downloadId == null -> UpdateStatus.Available(release)
                    memory.isFileChecked -> UpdateStatus.Ready(release)
                    else -> UpdateStatus.Downloading(release)
                }
                // Also when Android closed the app while something it opened was in front: the card may have been there.
                showCardUnlessClosed()
            } else {
                // The app was updated: onStart deletes the download.
                memory.release = null
                memory.downloadId = null
                memory.afterSettings = null
            }
        }
    }

    // --- The app's screen ---

    /** @param isOpening false when the user returns from something the app itself opened, or the screen was only recreated. */
    fun onStart(isOpening: Boolean) {
        isStarted = true
        this.isOpening = isOpening
        if (isOpening) {
            when (val old = status) {
                is UpdateStatus.Failed -> status = UpdateStatus.Available(old.release)
                is UpdateStatus.NotUpdated -> status = UpdateStatus.Ready(old.release)
                else -> Unit
            }
            showCardUnlessClosed()
        }
        deleteOldDownloads()
        follow()
        val sinceLastCheck = Duration.ofMillis(clock.millis() - memory.checkedAt)
        if (sinceLastCheck.isNegative || sinceLastCheck >= CHECK_INTERVAL) checkAutomatically()
    }

    fun onResume() = continueAfterSettings()

    /** The user came back from Android's installer, or it did not open. As this still runs, the app was not updated. */
    fun onNotUpdated() {
        status = UpdateStatus.NotUpdated((status as? UpdateStatus.Ready ?: return).release)
        showCard()
    }

    /** The installer never opens over anything else, also not over the photo picker, which covers the app without stopping it. */
    fun onPause() = cancelInstallation()

    fun onStop() {
        isStarted = false
        following?.cancel()
    }

    // --- Checking ---

    /** "Check for updates". [withDialogs]: from the list's menu, where dialogs show the wait and that nothing is newer. */
    fun check(withDialogs: Boolean) {
        _state.update {
            it.copy(isChecking = true, isNewest = false, dialog = if (withDialogs) UpdateDialog.CHECKING else null)
        }
        startTask(TaskKind.CHECK) {
            val answer = ask(ANSWER_LIMIT)
            val failure = learn(answer)
            _state.update { it.copy(isChecking = false, dialog = failure) }
            when {
                failure != null -> Unit
                status.release != null -> showCard()
                withDialogs -> _state.update { it.copy(dialog = UpdateDialog.NEWEST) }
            }
        }
    }

    /**
     * One of the two screens on which only an update helps came up: it checks by itself, however old the last check is. An
     * update already known can be tapped meanwhile, because [update] asks GitHub itself.
     */
    fun checkForScreen() {
        if (status !is UpdateStatus.None && status !is UpdateStatus.Available) return
        val isBusy = task?.isActive == true
        if (isBusy && taskKind != TaskKind.AUTOMATIC_CHECK) return
        _state.update { it.copy(isChecking = status is UpdateStatus.None, isNewest = false) }
        if (!isBusy) checkAutomatically()
    }

    private fun checkAutomatically() {
        if (task?.isActive == true) return
        startTask(TaskKind.AUTOMATIC_CHECK) {
            learn(ask(ANSWER_LIMIT))
            _state.update { it.copy(isChecking = false) }
        }
    }

    /** Cancel on "Checking for updates…", or OK on a dialog. */
    fun closeDialog() {
        if (_state.value.dialog == UpdateDialog.CHECKING) task?.cancel()
        if (_state.value.dialog == UpdateDialog.PERMISSION) memory.afterSettings = null
        _state.update { it.copy(dialog = null, isChecking = false) }
    }

    /** Takes over what GitHub says is published. Returns the dialog for no answer. */
    private fun learn(answer: ReleaseAnswer): UpdateDialog? {
        val published = when (answer) {
            is ReleaseAnswer.Published -> answer.release
            ReleaseAnswer.Unreachable -> return UpdateDialog.CHECK_NO_INTERNET
            ReleaseAnswer.Refused, ReleaseAnswer.NothingPublished -> return UpdateDialog.CHECK_FAILED
        }
        memory.checkedAt = clock.millis()
        val newer = published.takeIf { isNewerVersion(it.version, installed) }
        _state.update { it.copy(isNewest = newer == null) }
        if (newer?.isSameFile(status.release) ?: (status.release == null)) return null
        following?.cancel()
        memory.release = newer
        dropDownload()
        status = if (newer == null) UpdateStatus.None else UpdateStatus.Available(newer)
        if (newer == null) _state.update { it.copy(showsCard = false) }
        return null
    }

    // --- The card and the menu ---

    private fun showCardUnlessClosed() {
        val version = status.release?.version
        _state.update { it.copy(showsCard = version != null && version != memory.closedVersion, isCardAskedFor = false) }
    }

    /** The user asked for the update: the card shows, also after ×. */
    private fun showCard() {
        memory.closedVersion = null
        _state.update { it.copy(showsCard = true, isCardAskedFor = true) }
    }

    /**
     * ×: the card goes until the user asks or, once the update went any further, until the next opening. An "Install" just
     * tapped goes no further.
     */
    fun closeCard() {
        cancelInstallation()
        if (status is UpdateStatus.Available) memory.closedVersion = status.release?.version
        _state.update { it.copy(showsCard = false, isCardAskedFor = false) }
    }

    fun onMenuOpened() {
        memory.menuSeenVersion = status.release?.version ?: return
        _state.update { it.copy(isUnseen = false) }
    }

    // --- Downloading ---

    /** "Update" or "Try again". When the update is already further, only its card shows. */
    fun update() {
        val release = status.release ?: return
        showCard()
        if (status !is UpdateStatus.Available && status !is UpdateStatus.Failed) return
        if (!mayInstall()) {
            askForPermission(AfterSettings.DOWNLOAD)
            return
        }
        status = UpdateStatus.Downloading(release)
        _state.update { it.copy(isChecking = false) }
        startTask(TaskKind.DOWNLOAD) {
            when (learn(ask(ANSWER_LIMIT))) {
                null -> status.release?.let { startDownload(it) } ?: sayNewest()
                UpdateDialog.CHECK_NO_INTERNET -> fail(UpdateFailure.NoInternet)
                else -> fail(UpdateFailure.Service)
            }
        }
    }

    private suspend fun startDownload(release: AppRelease) {
        status = UpdateStatus.Downloading(release)
        val missing = missingBytes(release)
        if (missing > 0) {
            fail(UpdateFailure.NoSpace(missing))
            return
        }
        try {
            downloadsLock.withLock { memory.downloadId = withContext(io) { downloads.start(release) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The download service does not start the download", e)
            fail(UpdateFailure.Service)
            return
        }
        follow()
    }

    /** Room for the download and the copies Android's installer makes, two on Android 11. */
    private suspend fun missingBytes(release: AppRelease): Long = 3 * release.bytes - withContext(io) { downloads.freeBytes() }

    /** Follows the download until it ends or the app's screen goes; the next [onStart] goes on. */
    private fun follow() {
        following?.cancel()
        val id = memory.downloadId
        if (!isStarted || id == null) return
        following = scope.launch {
            while (true) {
                val release = status.release ?: return@launch
                val download = withContext(io) { downloads.state(id) }
                when (download) {
                    is DownloadState.Running -> status =
                        UpdateStatus.Downloading(release, download.bytes.takeIf { it > 0 }, download.isWaitingForInternet)
                    DownloadState.Done -> {
                        if (!memory.isFileChecked) {
                            status = UpdateStatus.Downloading(release, release.bytes)
                            if (hasRightFile(id, release)) {
                                memory.isFileChecked = true
                                status = UpdateStatus.Ready(release)
                            }
                        }
                        return@launch
                    }
                    is DownloadState.Failed -> {
                        fail(if (download.isOutOfSpace) UpdateFailure.NoSpace(missingBytes(release)) else UpdateFailure.Service)
                        return@launch
                    }
                    DownloadState.Gone -> {
                        offerAgain(release)
                        return@launch
                    }
                }
                delay(FOLLOW_MILLIS)
            }
        }
    }

    /** Whether the finished file is the one GitHub names; otherwise it is dropped and the card says so. */
    private suspend fun hasRightFile(id: Long, release: AppRelease): Boolean {
        val sha256 = withContext(io) { downloads.sha256(id) }
        when (sha256) {
            release.sha256 -> return true
            null -> offerAgain(release)
            else -> fail(UpdateFailure.WrongFile)
        }
        return false
    }

    /** "Cancel" on the card. */
    fun cancelDownload() {
        val release = status.release ?: return
        task?.cancel()
        following?.cancel()
        offerAgain(release)
    }

    private fun offerAgain(release: AppRelease) {
        dropDownload()
        status = UpdateStatus.Available(release)
    }

    private fun fail(reason: UpdateFailure) {
        val release = status.release ?: return
        dropDownload()
        status = UpdateStatus.Failed(release, reason)
    }

    private fun dropDownload() {
        memory.downloadId = null
        deleteOldDownloads()
    }

    /** In the background; what is not deleted now is deleted at a later [onStart]. */
    private fun deleteOldDownloads() {
        scope.launch {
            downloadsLock.withLock {
                val current = memory.downloadId
                withContext(io) { downloads.removeAllExcept(current) }
            }
        }
    }

    // --- Installing ---

    /** "Install": asks GitHub for a few seconds, then [UpdateState.fileToInstall] is what Android's installer opens. */
    fun install() {
        val release = status.release ?: return
        if (status !is UpdateStatus.Ready && status !is UpdateStatus.NotUpdated) return
        showCard()
        if (!mayInstall()) {
            askForPermission(AfterSettings.INSTALL)
            return
        }
        _state.update { it.copy(isChecking = true) }
        startTask(TaskKind.INSTALLATION) {
            // Without an answer a downloaded update can still be installed, but not when GitHub says that none is published.
            val answer = ask(INSTALL_ANSWER_LIMIT)
            val failure = learn(answer)
            val id = memory.downloadId
            when {
                answer == ReleaseAnswer.NothingPublished -> _state.update { it.copy(dialog = failure) }
                status.release == null -> sayNewest()
                id != null && hasRightFile(id, release) -> {
                    status = UpdateStatus.Ready(release)
                    val file = withContext(io) { downloads.fileUri(id) }
                    if (file == null) offerAgain(release) else _state.update { it.copy(fileToInstall = file) }
                }
            }
            _state.update { it.copy(isChecking = false) }
        }
    }

    private fun cancelInstallation() {
        if (taskKind == TaskKind.INSTALLATION && task?.isActive == true) {
            task?.cancel()
            _state.update { it.copy(isChecking = false) }
        }
        _state.update { it.copy(fileToInstall = null) }
    }

    /** [UpdateState.fileToInstall] was handed to Android's installer, or a save or a backup began meanwhile. */
    fun onFileTaken() {
        _state.update { it.copy(fileToInstall = null) }
    }

    // --- Android's switch ---

    private fun askForPermission(next: AfterSettings) {
        memory.afterSettings = next
        _state.update { it.copy(dialog = UpdateDialog.PERMISSION) }
    }

    /** Back from Android's settings: with the switch on it goes on, otherwise the question is still there. */
    private fun continueAfterSettings() {
        val next = memory.afterSettings ?: return
        val isAllowed = mayInstall()
        if (!isAllowed && !isOpening) {
            _state.update { it.copy(dialog = UpdateDialog.PERMISSION) }
            return
        }
        memory.afterSettings = null
        _state.update { it.copy(dialog = null) }
        when {
            !isAllowed -> Unit
            next == AfterSettings.DOWNLOAD -> update()
            // Only right after the tap on "Install".
            !isOpening -> install()
        }
    }

    // --- Shared ---

    /** The version was withdrawn. */
    private fun sayNewest() {
        if (hasList()) _state.update { it.copy(dialog = UpdateDialog.NEWEST) }
    }

    private fun startTask(kind: TaskKind, block: suspend () -> Unit) {
        task?.cancel()
        taskKind = kind
        task = scope.launch { block() }
    }

    /** GitHub's answer, or that it cannot be reached after [limit]. A question that takes longer ends by itself. */
    private suspend fun ask(limit: Duration): ReleaseAnswer {
        val answer = scope.async(io) { askGitHub() }
        return withTimeoutOrNull(limit.toMillis()) { answer.await() } ?: ReleaseAnswer.Unreachable
    }

    private enum class TaskKind { AUTOMATIC_CHECK, CHECK, DOWNLOAD, INSTALLATION }

    private companion object {
        const val TAG = "AppUpdater"
        val CHECK_INTERVAL: Duration = Duration.ofHours(6)
        val ANSWER_LIMIT: Duration = Duration.ofSeconds(20)
        val INSTALL_ANSWER_LIMIT: Duration = Duration.ofSeconds(5)
        const val FOLLOW_MILLIS = 500L
    }
}
