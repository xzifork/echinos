package io.github.xzifork.echinos.ui.update

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.update.AppRelease
import io.github.xzifork.echinos.data.update.AppUpdater
import io.github.xzifork.echinos.data.update.UpdateFailure
import io.github.xzifork.echinos.data.update.UpdateStatus
import io.github.xzifork.echinos.data.update.UpdateState
import io.github.xzifork.echinos.ui.components.AppButton
import io.github.xzifork.echinos.ui.components.AppButtonSize
import io.github.xzifork.echinos.ui.components.AppButtonStyle
import io.github.xzifork.echinos.ui.components.CardProgress
import io.github.xzifork.echinos.ui.components.ListCard
import io.github.xzifork.echinos.ui.fileSize
import io.github.xzifork.echinos.ui.spaceToFree

/** The code shown for a downloaded file that is not the one GitHub names (an identifier; never translated). */
private const val WRONG_FILE_CODE = "update-file"

object UpdateTestTags {
    const val CARD = "update_card"

    /** The one button of the card, or of a screen that only an update helps. */
    const val BUTTON = "update_button"
    const val DIALOG = "update_dialog"
}

/** What the update's buttons do; see [AppUpdater]. */
class UpdateActions(
    val onCheck: () -> Unit,
    val onUpdate: () -> Unit,
    val onCancelDownload: () -> Unit,
    val onInstall: () -> Unit,
    val onCloseCard: () -> Unit,
    val onMenuOpened: () -> Unit,
)

/** @param onList whether "Check for updates" is the list's, which shows the wait and a "newest version" in dialogs. */
@Composable
fun rememberUpdateActions(updater: AppUpdater?, onList: Boolean): UpdateActions = remember(updater, onList) {
    UpdateActions(
        onCheck = { updater?.check(withDialogs = onList) },
        onUpdate = { updater?.update() },
        onCancelDownload = { updater?.cancelDownload() },
        onInstall = { updater?.install() },
        onCloseCard = { updater?.closeCard() },
        onMenuOpened = { updater?.onMenuOpened() },
    )
}

/** A screen that only an update helps checks by itself whenever it comes up. */
@Composable
fun CheckForUpdatesWhenShown(updater: AppUpdater?) {
    LifecycleStartEffect(updater) {
        updater?.checkForScreen()
        onStopOrDispose {}
    }
}

/** The button that goes with a [status][UpdateStatus], the same on the card and on the screens. */
enum class UpdateButton(@param:StringRes val label: Int) {
    UPDATE(R.string.update_update),
    CANCEL(R.string.update_cancel),
    TRY_AGAIN(R.string.update_try_again),
    INSTALL(R.string.update_install),
}

val UpdateStatus.button: UpdateButton?
    get() = when (this) {
        UpdateStatus.None -> null
        is UpdateStatus.Available -> UpdateButton.UPDATE
        is UpdateStatus.Downloading -> UpdateButton.CANCEL
        is UpdateStatus.Failed -> UpdateButton.TRY_AGAIN
        is UpdateStatus.Ready, is UpdateStatus.NotUpdated -> UpdateButton.INSTALL
    }

/** @param canInstall false while a receipt is being saved or an export or import runs: installing closes the app. */
fun UpdateState.isButtonEnabled(canInstall: Boolean): Boolean =
    !isAskedBeforeInstall && (canInstall || status.button != UpdateButton.INSTALL)

/** GitHub is asked after a tap on "Install", for a few seconds. */
val UpdateState.isAskedBeforeInstall: Boolean
    get() = isChecking && status.button == UpdateButton.INSTALL

fun UpdateButton.action(actions: UpdateActions): () -> Unit = when (this) {
    UpdateButton.UPDATE, UpdateButton.TRY_AGAIN -> actions.onUpdate
    UpdateButton.CANCEL -> actions.onCancelDownload
    UpdateButton.INSTALL -> actions.onInstall
}

@Composable
fun updateTitle(status: UpdateStatus): String? = when (status) {
    UpdateStatus.None -> null
    is UpdateStatus.Available -> stringResource(R.string.update_available)
    is UpdateStatus.Downloading ->
        stringResource(if (status.isWaitingForInternet) R.string.update_waiting else R.string.update_downloading)
    is UpdateStatus.Failed ->
        stringResource(if (status.reason is UpdateFailure.NoSpace) R.string.no_space_title else R.string.update_failed)
    is UpdateStatus.Ready -> stringResource(R.string.update_ready)
    is UpdateStatus.NotUpdated -> stringResource(R.string.update_not_updated)
}

/** The line below [updateTitle] on the card. */
@Composable
private fun updateMessage(status: UpdateStatus): String? = when (status) {
    UpdateStatus.None -> null
    is UpdateStatus.Available ->
        stringResource(R.string.update_version_detail, status.release.version, releaseSize(status.release))
    is UpdateStatus.Downloading -> updateProgress(status)
    is UpdateStatus.Failed -> updateAdvice(status.reason)
    is UpdateStatus.Ready -> stringResource(R.string.update_version, status.release.version)
    is UpdateStatus.NotUpdated ->
        stringResource(R.string.do_not_uninstall) + " " + stringResource(R.string.do_not_uninstall_reason)
}

@Composable
fun updateAdvice(reason: UpdateFailure): String = when (reason) {
    UpdateFailure.NoInternet -> stringResource(R.string.update_no_internet)
    UpdateFailure.Service -> stringResource(R.string.update_try_later)
    UpdateFailure.WrongFile -> stringResource(R.string.update_wrong_file, WRONG_FILE_CODE)
    is UpdateFailure.NoSpace -> stringResource(R.string.update_no_space, spaceToFree(LocalContext.current, reason.bytesToFree))
}

/** "1.2 MB of 5.6 MB", or null until the first bytes arrive. */
@Composable
fun updateProgress(status: UpdateStatus.Downloading): String? = status.bytes?.let {
    stringResource(R.string.backup_progress_size, fileSize(LocalContext.current, it), releaseSize(status.release))
}

/** "0.5.0 (5.6 MB)". */
@Composable
fun versionAndSize(release: AppRelease): String =
    stringResource(R.string.update_version_size, release.version, releaseSize(release))

@Composable
fun releaseSize(release: AppRelease): String = fileSize(LocalContext.current, release.bytes)

/**
 * The button of [state]'s status, with [style] and [size] of the place it stands in; null when the status has none. [busy]
 * shows a wait that nothing else there shows.
 */
fun updateButton(
    state: UpdateState,
    canInstall: Boolean,
    actions: UpdateActions,
    style: AppButtonStyle = AppButtonStyle.Tonal,
    size: AppButtonSize = AppButtonSize.Regular,
    busy: Boolean = false,
): (@Composable () -> Unit)? = state.status.button?.let { button ->
    {
        AppButton(
            text = stringResource(button.label),
            onClick = button.action(actions),
            style = style,
            size = size,
            enabled = state.isButtonEnabled(canInstall),
            busy = busy,
            stateDescription = if (busy) stringResource(R.string.update_checking) else null,
            modifier = Modifier.testTag(UpdateTestTags.BUTTON),
        )
    }
}

/**
 * "Check for updates" on a screen that only an update helps, off while GitHub is asked. [isBesideAnother]: shorter then,
 * so the two buttons stay side by side.
 */
@Composable
fun CheckForUpdatesButton(isChecking: Boolean, onCheck: () -> Unit, isBesideAnother: Boolean = false) {
    AppButton(
        text = stringResource(
            when {
                !isChecking -> R.string.update_check
                isBesideAnother -> R.string.update_checking_short
                else -> R.string.update_checking
            },
        ),
        onClick = onCheck,
        enabled = !isChecking,
        modifier = Modifier.testTag(UpdateTestTags.BUTTON),
    )
}

/** What the card shows, without the amounts: when it changes, taps are ignored for a moment. */
fun cardKind(status: UpdateStatus): Any = when (status) {
    is UpdateStatus.Downloading -> status::class to status.isWaitingForInternet
    is UpdateStatus.Failed -> status.reason
    else -> status
}

/** The update's card above the list. */
@Composable
fun UpdateCard(state: UpdateState, canInstall: Boolean, actions: UpdateActions, modifier: Modifier = Modifier) {
    val status = state.status
    val downloading = status as? UpdateStatus.Downloading
    ListCard(
        icon = R.drawable.ic_update,
        title = updateTitle(status) ?: return,
        message = updateMessage(status),
        modifier = modifier.testTag(UpdateTestTags.CARD),
        announced = status is UpdateStatus.Ready || status is UpdateStatus.NotUpdated || status is UpdateStatus.Failed,
        progress = downloading?.let { CardProgress(it.bytes?.toFloat()?.div(it.release.bytes)) }
            ?: CardProgress(null).takeIf { state.isAskedBeforeInstall },
        onDismiss = actions.onCloseCard.takeIf { downloading == null },
        // Trying again at once would not help after these; later the menu's "Update" does.
        button = updateButton(state, canInstall, actions, size = AppButtonSize.Small).takeUnless {
            status is UpdateStatus.Failed && (status.reason == UpdateFailure.Service || status.reason == UpdateFailure.WrongFile)
        },
    )
}
