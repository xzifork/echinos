package com.receiptvault.app.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.BlockingDialog
import com.receiptvault.app.ui.components.CaptureSheet
import com.receiptvault.app.ui.components.ChoiceTile
import com.receiptvault.app.ui.components.SheetButtons
import com.receiptvault.app.ui.components.SheetText
import com.receiptvault.app.ui.components.SheetTitle
import kotlinx.coroutines.flow.drop

/** The sheets and dialogs over the list: the scan hint, the question after picking several photos, a blocking problem. */
@Composable
internal fun HomeDialogs(state: HomeUiState, actions: HomeActions) {
    if (state.showScanHint) {
        ScanHintSheet(onConfirm = actions.capture.onScanHintConfirm, onDismiss = actions.capture.onScanHintDismiss)
    }
    if (state.importChoiceCount != null) {
        ImportChoiceSheet(
            count = state.importChoiceCount,
            onCombine = actions.capture.onCombine,
            onImportSeparately = actions.capture.onImportSeparately,
            onDismiss = actions.capture.onImportChoiceDismiss,
        )
    }
    state.blockingProblem?.let { BlockingProblemDialog(it, actions.onBlockingProblemOk) }
}

/** "Scanner not available" with what the user can do, or "No photo picker", with OK. */
@Composable
private fun BlockingProblemDialog(problem: HomeBlockingProblem, onOk: () -> Unit) {
    val isPicker = problem == HomeBlockingProblem.PICKER_UNAVAILABLE
    BlockingDialog(
        title = stringResource(if (isPicker) R.string.import_picker_unavailable_title else R.string.scan_unavailable_title),
        message = stringResource(
            when (problem) {
                HomeBlockingProblem.SCANNER_UNAVAILABLE -> R.string.scan_unavailable_photos
                HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES -> R.string.scan_unavailable_no_play_services
                HomeBlockingProblem.SCANNER_OUTDATED -> R.string.scan_unavailable_update
                HomeBlockingProblem.PICKER_UNAVAILABLE -> R.string.import_picker_unavailable_message
            },
        ),
        onOk = onOk,
        modifier = Modifier.testTag(if (isPicker) HomeTestTags.PICKER_UNAVAILABLE else HomeTestTags.SCANNER_UNAVAILABLE),
    )
}

/**
 * The one-time hint before the first scan. "Scan now" records it and starts the scanner; "Not now", Back, a swipe
 * down and a tap on the scrim do not record it, so it shows again next time.
 */
@Composable
private fun ScanHintSheet(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    CaptureSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag(HomeTestTags.SCAN_HINT)) {
        SheetTitle(stringResource(R.string.scan_hint_title))
        SheetText(stringResource(R.string.scan_hint_message))
        SheetText(stringResource(R.string.scan_hint_retry))
        SheetButtons {
            AppButton(
                text = stringResource(R.string.scan_hint_not_now),
                onClick = onDismiss,
                style = AppButtonStyle.AccentText,
                modifier = Modifier.testTag(HomeTestTags.SCAN_HINT_NOT_NOW),
            )
            AppButton(
                text = stringResource(R.string.scan_hint_scan_now),
                onClick = onConfirm,
                style = AppButtonStyle.Accent,
                modifier = Modifier.testTag(HomeTestTags.SCAN_HINT_OK),
            )
        }
    }
}

/**
 * "5 photos picked": one receipt with every photo as a page (in tap order), one receipt per photo, or Cancel. It
 * cannot be closed by a tap on the scrim or a swipe, so a large selection is not lost by accident; Cancel and Back
 * drop the selection.
 */
@Composable
private fun ImportChoiceSheet(count: Int, onCombine: () -> Unit, onImportSeparately: () -> Unit, onDismiss: () -> Unit) {
    CaptureSheet(
        onDismissRequest = onDismiss,
        dismissible = false,
        modifier = Modifier.testTag(HomeTestTags.IMPORT_CHOICE),
    ) {
        SheetTitle(pluralStringResource(R.plurals.import_choice_title, count, count))
        Spacer(Modifier.height(8.dp))
        ChoiceTile(
            icon = R.drawable.ic_pages,
            title = pluralStringResource(R.plurals.import_choice_combine, count, count),
            detail = stringResource(R.string.import_choice_combine_detail),
            onClick = onCombine,
            modifier = Modifier.testTag(HomeTestTags.IMPORT_COMBINE),
        )
        ChoiceTile(
            icon = R.drawable.ic_split,
            title = pluralStringResource(R.plurals.import_choice_separately, count, count),
            detail = stringResource(R.string.import_choice_separately_detail),
            onClick = onImportSeparately,
            modifier = Modifier.testTag(HomeTestTags.IMPORT_SEPARATELY),
        )
        SheetButtons {
            AppButton(
                text = stringResource(R.string.import_choice_cancel),
                onClick = onDismiss,
                style = AppButtonStyle.AccentText,
                modifier = Modifier.testTag(HomeTestTags.IMPORT_CANCEL),
            )
        }
    }
}
