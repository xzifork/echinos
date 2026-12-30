package io.github.xzifork.echinos.ui.error

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.DatabaseBackupFailure
import io.github.xzifork.echinos.data.update.AppUpdater
import io.github.xzifork.echinos.data.update.UpdateState
import io.github.xzifork.echinos.data.update.UpdateStatus
import io.github.xzifork.echinos.ui.components.AppButton
import io.github.xzifork.echinos.ui.components.AppButtonStyle
import io.github.xzifork.echinos.ui.components.SafetyLine
import io.github.xzifork.echinos.ui.components.SafetyScreen
import io.github.xzifork.echinos.ui.components.doNotUninstallLine
import io.github.xzifork.echinos.ui.spaceToFree
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import io.github.xzifork.echinos.ui.update.CheckForUpdatesButton
import io.github.xzifork.echinos.ui.update.CheckForUpdatesWhenShown
import io.github.xzifork.echinos.ui.update.UpdateActions
import io.github.xzifork.echinos.ui.update.UpdateButton
import io.github.xzifork.echinos.ui.update.button
import io.github.xzifork.echinos.ui.update.isAskedBeforeInstall
import io.github.xzifork.echinos.ui.update.rememberUpdateActions
import io.github.xzifork.echinos.ui.update.updateAdvice
import io.github.xzifork.echinos.ui.update.updateButton
import io.github.xzifork.echinos.ui.update.updateProgress
import io.github.xzifork.echinos.ui.update.updateTitle
import io.github.xzifork.echinos.ui.update.versionAndSize

/** The code shown for a database that cannot be used (an identifier; never translated). */
private const val OPEN_FAILED_CODE = "db-unusable"

object DatabaseErrorTestTags {
    const val SCREEN = "database_error"
    const val NEXT_STEP = "database_error_next_step"
    const val CLOSE = "database_error_close"
}

/** [DatabaseErrorScreen] with the app's updates: except when only space is missing, it checks whenever it comes up. */
@Composable
fun DatabaseErrorRoute(
    updater: AppUpdater?,
    canInstall: Boolean,
    failure: DatabaseBackupFailure? = null,
    onClose: () -> Unit = {},
) {
    val update = updater?.state?.collectAsStateWithLifecycle()?.value
    if (failure?.reason != DatabaseBackupFailure.Reason.NO_SPACE) CheckForUpdatesWhenShown(updater)
    DatabaseErrorScreen(
        updateActions = rememberUpdateActions(updater, onList = false),
        failure = failure,
        onClose = onClose,
        update = update,
        canInstall = canInstall,
    )
}

/**
 * The one screen shown instead of the app when the receipts cannot be opened: "Receipts can't be opened", then not to
 * uninstall (uninstalling deletes all receipts), then one line on what to do.
 * - [failure] null: the database cannot be used (a newer schema left by a newer build, after installing an older build
 *   over it, or a corrupt file): an update, which is found, downloaded and installed right here, or a code to report.
 * - [failure] set: the safety copy that must precede a database upgrade could not be made, so the database was not
 *   opened: how much storage to free when space was the cause; otherwise to close and reopen the app, with a code to
 *   report, or with the update once one is found. "Close app" ends the process ([onClose]): the failure is fixed for the
 *   life of the process, so only a new start tries again.
 *
 * [update] null: nothing updates the app, so no button offers it.
 *
 * Stateless; showing it never touches a file. Its buttons ignore taps for a moment after they change.
 */
@Composable
fun DatabaseErrorScreen(
    updateActions: UpdateActions,
    modifier: Modifier = Modifier,
    failure: DatabaseBackupFailure? = null,
    onClose: () -> Unit = {},
    update: UpdateState? = UpdateState(),
    canInstall: Boolean = true,
) {
    val noSpace = failure?.reason == DatabaseBackupFailure.Reason.NO_SPACE
    val step = nextStep(failure, update)
    val isInstallNext = update?.status?.button == UpdateButton.INSTALL
    val updateButton: (@Composable () -> Unit)? = when {
        noSpace || update == null -> null
        update.status != UpdateStatus.None -> updateButton(
            update,
            canInstall,
            updateActions,
            style = if (isInstallNext || (failure == null && update.status !is UpdateStatus.Downloading)) {
                AppButtonStyle.Accent
            } else {
                AppButtonStyle.Tonal
            },
            busy = update.isAskedBeforeInstall,
        )
        failure != null || update.isNewest -> null
        else -> {
            { CheckForUpdatesButton(update.isChecking, updateActions.onCheck) }
        }
    }
    val closeButton: (@Composable () -> Unit)? = if (failure == null) {
        null
    } else {
        {
            AppButton(
                text = stringResource(R.string.database_error_close),
                onClick = onClose,
                style = if (isInstallNext) AppButtonStyle.Tonal else AppButtonStyle.Accent,
                modifier = Modifier.testTag(DatabaseErrorTestTags.CLOSE),
            )
        }
    }
    SafetyScreen(
        icon = R.drawable.ic_alert,
        title = stringResource(R.string.database_error_title),
        lines = listOf(
            doNotUninstallLine(),
            SafetyLine(icon = step.icon, text = AnnotatedString(step.text), tag = DatabaseErrorTestTags.NEXT_STEP),
        ),
        button = closeButton ?: updateButton,
        otherButton = updateButton.takeIf { closeButton != null },
        buttonsKind = if (noSpace) null else update?.status?.button to update?.isChecking,
        modifier = modifier.testTag(DatabaseErrorTestTags.SCREEN),
    )
}

private class NextStep(@param:DrawableRes val icon: Int, val text: String)

@Composable
private fun nextStep(failure: DatabaseBackupFailure?, update: UpdateState?): NextStep {
    if (failure?.reason == DatabaseBackupFailure.Reason.NO_SPACE) {
        val space = spaceToFree(LocalContext.current, failure.missingBytes)
        return NextStep(R.drawable.ic_storage, stringResource(R.string.database_error_no_space, space))
    }
    return when (val status = update?.status) {
        null, UpdateStatus.None -> when {
            failure != null ->
                NextStep(R.drawable.ic_restore, stringResource(R.string.database_error_code, failure.reason.code))
            update?.isNewest == true ->
                NextStep(R.drawable.ic_info, stringResource(R.string.database_error_newest, OPEN_FAILED_CODE))
            else -> NextStep(R.drawable.ic_update, stringResource(R.string.database_error_next_step, OPEN_FAILED_CODE))
        }
        is UpdateStatus.Available -> versionAndSize(status.release).let { version ->
            if (failure != null) {
                NextStep(R.drawable.ic_restore, stringResource(R.string.database_error_code_update, version))
            } else {
                NextStep(R.drawable.ic_update, stringResource(R.string.database_error_update, version, OPEN_FAILED_CODE))
            }
        }
        is UpdateStatus.Downloading -> {
            val title = updateTitle(status).orEmpty()
            val progress = updateProgress(status)
            NextStep(
                R.drawable.ic_update,
                if (progress == null) title else stringResource(R.string.update_progress_line, title, progress),
            )
        }
        is UpdateStatus.Failed ->
            NextStep(R.drawable.ic_update, "${updateTitle(status)}. ${updateAdvice(status.reason)}")
        is UpdateStatus.Ready ->
            NextStep(R.drawable.ic_update, stringResource(R.string.update_ready_line, status.release.version))
        // The line above already says not to uninstall the app.
        is UpdateStatus.NotUpdated -> NextStep(R.drawable.ic_update, "${updateTitle(status)}.")
    }
}

@Preview(showBackground = true)
@Composable
private fun DatabaseErrorScreenPreview() {
    EchinosTheme { DatabaseErrorScreen(UpdateActions({}, {}, {}, {}, {}, {})) }
}

@Preview(showBackground = true)
@Composable
private fun DatabaseErrorScreenNoSpacePreview() {
    EchinosTheme {
        DatabaseErrorScreen(
            UpdateActions({}, {}, {}, {}, {}, {}),
            failure = DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000),
        )
    }
}
