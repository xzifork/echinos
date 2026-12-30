package io.github.xzifork.echinos.ui.backup

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.archive.ArchivePhase
import io.github.xzifork.echinos.data.archive.ExportResult
import io.github.xzifork.echinos.data.archive.ImportRefusal
import io.github.xzifork.echinos.data.archive.ImportSummary
import io.github.xzifork.echinos.data.update.AppUpdater
import io.github.xzifork.echinos.data.update.UpdateState
import io.github.xzifork.echinos.ui.components.AppButton
import io.github.xzifork.echinos.ui.components.AppButtonStyle
import io.github.xzifork.echinos.ui.components.BlockingDialog
import io.github.xzifork.echinos.ui.components.JobLine
import io.github.xzifork.echinos.ui.components.JobStage
import io.github.xzifork.echinos.ui.components.JobSurface
import io.github.xzifork.echinos.ui.components.JobSurfaceTestTags
import io.github.xzifork.echinos.ui.components.JobTone
import io.github.xzifork.echinos.ui.components.NoticeCard
import io.github.xzifork.echinos.ui.components.ProblemCodeChip
import io.github.xzifork.echinos.ui.components.ProgressDialog
import io.github.xzifork.echinos.ui.components.SegmentedProgressBar
import io.github.xzifork.echinos.ui.components.StageList
import io.github.xzifork.echinos.ui.components.StageState
import io.github.xzifork.echinos.ui.components.StatRow
import io.github.xzifork.echinos.ui.components.StatRows
import io.github.xzifork.echinos.ui.components.SurfaceButtons
import io.github.xzifork.echinos.ui.components.tapGuard
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import io.github.xzifork.echinos.ui.update.CheckForUpdatesButton
import io.github.xzifork.echinos.ui.update.CheckForUpdatesWhenShown
import io.github.xzifork.echinos.ui.update.UpdateTestTags
import io.github.xzifork.echinos.ui.update.versionAndSize

object BackupTestTags {
    const val SURFACE = "backup_surface"

    const val PROGRESS = JobSurfaceTestTags.PROGRESS

    /** The current stage: its label and its amount ("Saving the file", "120 MB of 1.2 GB"). */
    const val PHASE = JobSurfaceTestTags.CURRENT_STAGE
    const val CANCEL = "backup_cancel"

    /** "Reading the file…": the progress dialog before the preview. */
    const val READING = "backup_reading"

    /** Import on the preview. */
    const val IMPORT = "backup_import"

    /** Done or OK on a result. */
    const val OK = "backup_ok"
    const val PROBLEM_CODE = "backup_problem_code"
    const val SAVE_PICKER_UNAVAILABLE = "backup_save_picker_unavailable"
    const val OPEN_PICKER_UNAVAILABLE = "backup_open_picker_unavailable"
}

/**
 * [BackupViewModel]'s job surface while a job, the import's preview or a result is showing, and the dialogs when the
 * save or open screen cannot be shown. Drawn by AppContent above the back stack while the database is Ready, so it
 * covers every screen; an import refused because the file is newer offers [updater]'s update, which the list's card then
 * shows; its BackHandler is composed after NavDisplay's, so Back never reaches the screen beneath.
 */
@Composable
fun BackupRoute(viewModel: BackupViewModel, updater: AppUpdater? = null) {
    val state by viewModel.dialog.collectAsStateWithLifecycle()
    if ((state as? BackupDialogState.ImportError)?.reason == ImportRefusal.NEWER) CheckForUpdatesWhenShown(updater)
    state?.let {
        BackupSurface(
            state = it,
            onCancel = viewModel::onCancel,
            onDone = viewModel::onOk,
            onImport = viewModel::onConfirmImport,
            update = updater?.state?.collectAsStateWithLifecycle()?.value,
            onCheckForUpdates = { updater?.check(withDialogs = false) },
            onUpdate = {
                viewModel.onOk()
                updater?.update()
            },
        )
    }
    viewModel.blockingProblem?.let { BackupBlockingDialog(it, onOk = viewModel::onBlockingProblemAcknowledged) }
}

/** "No app can save files" / "No app can open files" with OK. */
@Composable
fun BackupBlockingDialog(problem: BackupBlockingProblem, onOk: () -> Unit) {
    when (problem) {
        BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE -> BlockingDialog(
            title = stringResource(R.string.export_picker_unavailable_title),
            message = stringResource(R.string.export_picker_unavailable_message),
            onOk = onOk,
            modifier = Modifier.testTag(BackupTestTags.SAVE_PICKER_UNAVAILABLE),
        )
        BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE -> BlockingDialog(
            title = stringResource(R.string.backup_import_picker_unavailable_title),
            message = stringResource(R.string.backup_import_picker_unavailable_message),
            onOk = onOk,
            modifier = Modifier.testTag(BackupTestTags.OPEN_PICKER_UNAVAILABLE),
        )
    }
}

/**
 * The full-screen job surface of export and import, stateless. One screen that changes in place, cross-fading 150 ms
 * between its kinds: progress → result; an import: reading the file → preview → progress → result.
 * - It fills the window on the screen background and its bottom layer consumes every pointer event its content does
 *   not take, so nothing beneath can be touched; it is a traversal group for TalkBack (the caller hides the content
 *   beneath from accessibility).
 * - Running ([BackupDialogState.Progress]): numbered stages with the segmented bar, the current amount, "Keep the app
 *   open. Leaving may stop it." and a full-width Cancel ("Cancelling…", disabled, after a tap). Only then is the
 *   screen kept on.
 * - The import's preview ([BackupDialogState.ImportQuestion]): the export date and the counts, Cancel and Import
 *   ("Nothing to import" with OK when nothing would be added); Back = Cancel. Its buttons ignore taps for a moment
 *   after it appears ([tapGuard]), so a late tap on the reading stage's Cancel never presses Import.
 * - Results: rows of labels and numbers (only the non-zero ones), at most two short lines, a problem code, and Done or OK.
 * - Back does nothing except on the preview, so it never reaches the screen beneath and never leaves the app.
 */
@Composable
fun BackupSurface(
    state: BackupDialogState,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onImport: () -> Unit = {},
    update: UpdateState? = UpdateState(),
    onCheckForUpdates: () -> Unit = {},
    onUpdate: () -> Unit = {},
) {
    if (state is BackupDialogState.ReadingFile) {
        // Not importing yet: a progress dialog over the screen, not the job surface.
        ProgressDialog(
            title = stringResource(R.string.backup_import_reading),
            cancelLabel = stringResource(R.string.backup_cancel),
            onCancel = onCancel,
            cancelTag = BackupTestTags.CANCEL,
            modifier = Modifier.testTag(BackupTestTags.READING),
        )
        return
    }
    if (state is BackupDialogState.Progress) KeepScreenOn()
    val currentState by rememberUpdatedState(state)
    val currentOnCancel by rememberUpdatedState(onCancel)
    // Takes Back while the surface shows, so it never reaches the screen beneath; on the preview it is Cancel.
    BackHandler {
        if (currentState is BackupDialogState.ImportQuestion) currentOnCancel()
    }
    Box(
        modifier
            .fillMaxSize()
            .background(EchinosTheme.colors.bg)
            .semantics { isTraversalGroup = true }
            .testTag(BackupTestTags.SURFACE),
    ) {
        // The bottom layer takes every touch the content above does not, so the surface is always hit and nothing
        // beneath it is (hit testing stops at the first sibling hit). It is a sibling of the content, not its parent,
        // because a parent consuming events would cancel its buttons' own taps.
        Spacer(
            Modifier
                .fillMaxSize()
                .consumeAllPointerInput(),
        )
        // Progress updates of the same kind change in place; only a new kind cross-fades.
        AnimatedContent(
            targetState = state,
            modifier = Modifier.fillMaxSize(),
            contentKey = { it::class },
            transitionSpec = { fadeIn(tween(CROSS_FADE_MILLIS)) togetherWith fadeOut(tween(CROSS_FADE_MILLIS)) },
            label = "backup surface",
        ) { target ->
            when (target) {
                BackupDialogState.ReadingFile -> Unit
                is BackupDialogState.Progress -> ProgressContent(target, onCancel)
                is BackupDialogState.ImportQuestion -> QuestionContent(target, onImport, onCancel, onDone)
                is BackupDialogState.ExportSaved -> ExportSavedContent(target, onDone)
                is BackupDialogState.ExportNotSaved -> ExportNotSavedContent(target, onDone)
                BackupDialogState.ExportCancelled -> CancelledContent(R.string.export_cancelled_title, onDone) {}
                is BackupDialogState.ImportDone -> ImportDoneContent(target.summary, onDone)
                is BackupDialogState.ImportError -> ImportErrorContent(target, onDone, update, onCheckForUpdates, onUpdate)
            }
        }
    }
}

private const val CROSS_FADE_MILLIS = 150

/** Consumes every change of every pointer event that reaches it (presses, moves, scrolls, not only clicks). */
private fun Modifier.consumeAllPointerInput(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent().changes.forEach { it.consume() }
        }
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** The stages of the job that [phase] belongs to, and where it stands among them. */
internal fun backupStageStates(phase: ArchivePhase): List<Pair<ArchivePhase, StageState>> =
    ArchivePhase.entries.filter { it.isImport == phase.isImport }.map { stage ->
        stage to when {
            stage < phase -> StageState.Done
            stage == phase -> StageState.Current
            else -> StageState.Upcoming
        }
    }

private val ArchivePhase.text: Int
    @StringRes get() = when (this) {
        ArchivePhase.READING -> R.string.backup_phase_reading_receipts
        ArchivePhase.WRITING -> R.string.backup_phase_writing
        ArchivePhase.VERIFYING -> R.string.backup_phase_verifying
        ArchivePhase.CHECKING -> R.string.backup_phase_checking
        ArchivePhase.ADDING -> R.string.backup_phase_adding
    }

@Composable
private fun ProgressContent(state: BackupDialogState.Progress, onCancel: () -> Unit) {
    val amount = when {
        state.phase == ArchivePhase.ADDING ->
            pluralStringResource(R.plurals.backup_progress_receipts, state.total, state.done, state.total)
        state.sizeDone != null && state.sizeTotal != null ->
            stringResource(R.string.backup_progress_size, state.sizeDone, state.sizeTotal)
        else -> null
    }
    val stages = backupStageStates(state.phase).map { (phase, stageState) ->
        val current = stageState == StageState.Current
        JobStage(
            label = stringResource(phase.text),
            state = stageState,
            detail = if (current) amount else null,
            progress = if (current) state.fraction else null,
        )
    }
    val isImport = state.phase.isImport
    JobSurface(
        title = stringResource(if (isImport) R.string.backup_import_title else R.string.export_title),
        icon = if (isImport) R.drawable.ic_down else R.drawable.ic_up,
        footer = { NoticeCard(R.drawable.ic_phone, stringResource(R.string.backup_keep_open)) },
        bottomBar = {
            AppButton(
                text = stringResource(if (state.cancelling) R.string.backup_cancelling else R.string.backup_cancel),
                onClick = onCancel,
                style = AppButtonStyle.Tonal,
                enabled = !state.cancelling,
                modifier = Modifier
                    .weight(1f)
                    .testTag(BackupTestTags.CANCEL),
            )
        },
    ) {
        SegmentedProgressBar(stages)
        StageList(stages)
    }
}

@Composable
private fun QuestionContent(
    state: BackupDialogState.ImportQuestion,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onOk: () -> Unit,
) {
    val nothing = state.toAdd == 0
    JobSurface(
        title = stringResource(if (nothing) R.string.backup_import_preview_nothing_title else R.string.backup_import_preview_title),
        icon = if (nothing) R.drawable.ic_info else R.drawable.ic_down,
        modifier = Modifier.tapGuard(),
        bottomBar = {
            if (nothing) {
                FullWidthButton(stringResource(R.string.ok), onOk)
            } else {
                SurfaceButtons(
                    dismiss = {
                        AppButton(
                            text = stringResource(R.string.backup_cancel),
                            onClick = onCancel,
                            style = AppButtonStyle.Tonal,
                            modifier = Modifier.testTag(BackupTestTags.CANCEL),
                        )
                    },
                    confirm = {
                        AppButton(
                            text = stringResource(R.string.backup_import_preview_import),
                            onClick = onImport,
                            modifier = Modifier.testTag(BackupTestTags.IMPORT),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) {
        JobLine(R.drawable.ic_file, stringResource(R.string.backup_import_preview_exported, state.exportDate))
        val counts = when {
            !nothing -> listOfNotNull(
                pluralStringResource(R.plurals.backup_import_preview_adds, state.toAdd, state.toAdd),
                if (state.present > 0) {
                    pluralStringResource(R.plurals.backup_import_preview_present, state.present, state.present)
                } else {
                    null
                },
            ).joinToString(" ")
            state.present > 0 -> pluralStringResource(R.plurals.backup_import_preview_all_present, state.present, state.present)
            else -> null
        }
        counts?.let { JobLine(R.drawable.ic_phone, it) }
    }
}

@Composable
private fun ExportSavedContent(state: BackupDialogState.ExportSaved, onDone: () -> Unit) {
    ResultSurface(
        title = stringResource(R.string.export_done_title),
        icon = R.drawable.ic_check_circle,
        button = stringResource(R.string.backup_done),
        onButton = onDone,
    ) {
        ResultRows(exportSavedRows(state))
        JobLine(R.drawable.ic_lock, stringResource(R.string.export_not_encrypted))
    }
}

/**
 * "Export failed": "Export again." (or, when text recognition did not finish, to close the app from Recents first) and
 * the problem code, like "Import failed" with its reason.
 */
@Composable
private fun ExportNotSavedContent(state: BackupDialogState.ExportNotSaved, onOk: () -> Unit) {
    ResultSurface(
        title = stringResource(R.string.export_failed_title),
        icon = R.drawable.ic_alert,
        tone = JobTone.Problem,
        button = stringResource(R.string.ok),
        onButton = onOk,
    ) {
        val message = if (state.code == ExportResult.CODE_RECOGNITION_STUCK) {
            R.string.export_failed_recognition_stuck
        } else {
            R.string.export_failed_message
        }
        JobLine(R.drawable.ic_restore, stringResource(message))
        ProblemCode(state.code)
    }
}

/**
 * "Export cancelled" / "Import cancelled" (owner decisions, 2026-12-05: export and import mirror each other, and a
 * cancelled result is never taken for a finished one): laid out like the finished result, but with the stop icon in
 * ink (never the finished result's accent check, never the failure's red) and a neutral OK instead of the filled Done.
 * [content]: nothing for an export; "Added" and "Import the file again to add the rest." for an import.
 */
@Composable
private fun CancelledContent(@StringRes title: Int, onOk: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ResultSurface(
        title = stringResource(title),
        icon = R.drawable.ic_stop,
        tone = JobTone.Neutral,
        button = stringResource(R.string.ok),
        onButton = onOk,
        buttonStyle = AppButtonStyle.Tonal,
        content = content,
    )
}

@Composable
private fun ImportDoneContent(summary: ImportSummary, onDone: () -> Unit) {
    if (summary.cancelled) {
        CancelledContent(R.string.backup_import_cancelled_title, onDone) {
            ResultRows(importDoneRows(summary))
            JobLine(R.drawable.ic_restore, stringResource(R.string.backup_import_cancelled_message))
        }
        return
    }
    ResultSurface(
        title = stringResource(R.string.backup_import_done_title),
        icon = R.drawable.ic_check_circle,
        button = stringResource(R.string.backup_done),
        onButton = onDone,
    ) {
        ResultRows(importDoneRows(summary))
        if (summary.failed > 0) JobLine(R.drawable.ic_restore, stringResource(R.string.backup_import_done_failed_hint))
    }
}

@Composable
private fun ImportErrorContent(
    state: BackupDialogState.ImportError,
    onOk: () -> Unit,
    update: UpdateState?,
    onCheckForUpdates: () -> Unit,
    onUpdate: () -> Unit,
) {
    // Only an update helps with a newer file: its button is the one to tap, and OK leaves.
    val isNewer = state.reason == ImportRefusal.NEWER
    val release = update?.status?.release
    val updateButton: (@Composable () -> Unit)? = when {
        !isNewer || update == null || update.isNewest -> null
        release == null -> {
            { CheckForUpdatesButton(update.isChecking, onCheckForUpdates, isBesideAnother = true) }
        }
        else -> {
            {
                AppButton(
                    text = stringResource(R.string.update_update),
                    onClick = onUpdate,
                    enabled = !update.isChecking,
                    modifier = Modifier.testTag(UpdateTestTags.BUTTON),
                )
            }
        }
    }
    ResultSurface(
        title = stringResource(
            if (state.reason == ImportRefusal.NO_SPACE) R.string.no_space_title else R.string.backup_import_error_title,
        ),
        icon = R.drawable.ic_alert,
        tone = JobTone.Problem,
        button = stringResource(R.string.ok),
        onButton = onOk,
        buttonStyle = if (isNewer) AppButtonStyle.Tonal else AppButtonStyle.Accent,
        actionButton = updateButton,
        modifier = Modifier.tapGuard(guardOnAppear = false, guardOnChange = (release != null) to update?.isChecking),
    ) {
        val (icon, text) = when (state.reason) {
            ImportRefusal.NOT_BACKUP -> R.drawable.ic_file to stringResource(R.string.backup_import_error_not_backup)
            ImportRefusal.NEWER -> R.drawable.ic_info to when {
                release != null -> stringResource(R.string.backup_import_error_newer_update, versionAndSize(release))
                update?.isNewest == true -> stringResource(R.string.backup_import_error_newer_newest)
                else -> stringResource(R.string.backup_import_error_newer)
            }
            ImportRefusal.DAMAGED -> R.drawable.ic_broken_image to stringResource(R.string.backup_import_error_damaged)
            ImportRefusal.UNREADABLE -> R.drawable.ic_file to stringResource(R.string.backup_import_error_unreadable)
            ImportRefusal.NO_SPACE ->
                R.drawable.ic_storage to stringResource(R.string.backup_import_error_no_space, state.amountToFree.orEmpty())
            ImportRefusal.OTHER -> R.drawable.ic_info to stringResource(R.string.backup_import_error_other)
            ImportRefusal.RECOGNITION_STUCK ->
                R.drawable.ic_restore to stringResource(R.string.backup_import_error_recognition_stuck)
        }
        JobLine(icon, text)
        ProblemCode(state.reason.code)
    }
}

@Composable
private fun ResultSurface(
    title: String,
    @DrawableRes icon: Int,
    button: String,
    onButton: () -> Unit,
    modifier: Modifier = Modifier,
    tone: JobTone = JobTone.Normal,
    buttonStyle: AppButtonStyle = AppButtonStyle.Accent,
    actionButton: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    JobSurface(
        title = title,
        icon = icon,
        tone = tone,
        modifier = modifier,
        bottomBar = {
            if (actionButton == null) {
                FullWidthButton(button, onButton, buttonStyle)
            } else {
                SurfaceButtons(
                    dismiss = {
                        AppButton(button, onButton, Modifier.testTag(BackupTestTags.OK), buttonStyle)
                    },
                    confirm = actionButton,
                    modifier = Modifier.weight(1f),
                )
            }
        },
        content = content,
    )
}

@Composable
private fun RowScope.FullWidthButton(text: String, onClick: () -> Unit, style: AppButtonStyle = AppButtonStyle.Accent) {
    AppButton(
        text = text,
        onClick = onClick,
        style = style,
        modifier = Modifier
            .weight(1f)
            .testTag(BackupTestTags.OK),
    )
}

@Composable
private fun ResultRows(rows: List<StatRow>) {
    StatRows(rows, Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun ProblemCode(code: String) {
    ProblemCodeChip(
        text = stringResource(R.string.backup_problem_code, code),
        code = code,
        modifier = Modifier.testTag(BackupTestTags.PROBLEM_CODE),
    )
}
