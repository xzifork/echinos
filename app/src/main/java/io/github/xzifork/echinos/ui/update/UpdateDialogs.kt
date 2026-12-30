package io.github.xzifork.echinos.ui.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.update.AppUpdater
import io.github.xzifork.echinos.data.update.UpdateDialog
import io.github.xzifork.echinos.ui.components.BlockingDialog
import io.github.xzifork.echinos.ui.components.ConfirmDialog
import io.github.xzifork.echinos.ui.components.ConfirmStyle
import io.github.xzifork.echinos.ui.components.ProgressDialog

/** [UpdateDialogs] of [updater], with Android's settings. */
@Composable
fun UpdateDialogsRoute(updater: AppUpdater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    UpdateDialogs(
        dialog = state.dialog,
        installedVersion = state.installedVersion,
        onClose = updater::closeDialog,
        onOpenSettings = { openInstallSettings(context) },
    )
}

/** Android's switch that lets this app install updates. */
private fun openInstallSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)),
        )
    } catch (e: ActivityNotFoundException) {
        Log.w("UpdateDialogs", "This phone has no such settings screen", e)
    }
}

/** The wait and the outcome of "Check for updates", and the question before the first update. */
@Composable
fun UpdateDialogs(dialog: UpdateDialog?, installedVersion: String, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    val modifier = Modifier.testTag(UpdateTestTags.DIALOG)
    when (dialog) {
        null -> Unit
        UpdateDialog.CHECKING -> ProgressDialog(
            title = stringResource(R.string.update_checking),
            cancelLabel = stringResource(R.string.update_cancel),
            onCancel = onClose,
            modifier = modifier,
        )
        UpdateDialog.NEWEST -> BlockingDialog(
            title = stringResource(R.string.update_newest),
            message = stringResource(R.string.update_version, installedVersion),
            onOk = onClose,
            modifier = modifier,
        )
        UpdateDialog.CHECK_NO_INTERNET, UpdateDialog.CHECK_FAILED -> BlockingDialog(
            title = stringResource(R.string.update_check_failed),
            message = stringResource(
                if (dialog == UpdateDialog.CHECK_FAILED) R.string.update_try_later else R.string.update_no_internet,
            ),
            onOk = onClose,
            modifier = modifier,
        )
        UpdateDialog.PERMISSION -> ConfirmDialog(
            title = stringResource(R.string.update_permission_title, stringResource(R.string.app_name)),
            message = stringResource(R.string.update_permission_message),
            confirmLabel = stringResource(R.string.update_permission_settings),
            dismissLabel = stringResource(R.string.update_permission_not_now),
            onConfirm = onOpenSettings,
            onDismiss = onClose,
            confirmStyle = ConfirmStyle.Ink,
            modifier = modifier,
        )
    }
}
