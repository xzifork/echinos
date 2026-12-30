package io.github.xzifork.echinos.ui.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.ui.ReadStatus
import io.github.xzifork.echinos.ui.ReceiptRow
import io.github.xzifork.echinos.ui.ShownValues
import io.github.xzifork.echinos.ui.asOneLine
import io.github.xzifork.echinos.ui.components.AppBar
import io.github.xzifork.echinos.ui.components.AppButton
import io.github.xzifork.echinos.ui.components.AppButtonSize
import io.github.xzifork.echinos.ui.components.AppButtonStyle
import io.github.xzifork.echinos.ui.components.AppIconButton
import io.github.xzifork.echinos.ui.components.AppSnackbarHost
import io.github.xzifork.echinos.ui.components.ConfirmDialog
import io.github.xzifork.echinos.ui.components.ConfirmStyle
import io.github.xzifork.echinos.ui.components.ListMessage
import io.github.xzifork.echinos.ui.components.ReceiptImage
import io.github.xzifork.echinos.ui.components.ReportShownReceipts
import io.github.xzifork.echinos.ui.components.RowHeadline
import io.github.xzifork.echinos.ui.components.RowLineSpacing
import io.github.xzifork.echinos.ui.components.RowThumbnailSize
import io.github.xzifork.echinos.ui.components.isLargeFont
import io.github.xzifork.echinos.ui.components.markedValue
import io.github.xzifork.echinos.ui.components.spokenValue
import io.github.xzifork.echinos.ui.dayAdded
import io.github.xzifork.echinos.ui.fullDay
import io.github.xzifork.echinos.ui.localDigits
import io.github.xzifork.echinos.ui.theme.EchinosTheme

object TrashTestTags {
    const val SCREEN = "trash_screen"
    const val BACK = "trash_back"
    const val EMPTY_TRASH = "trash_empty_trash"
    const val HEADER = "trash_header"
    const val COUNT = "trash_count"
    const val LIST = "trash_list"
    const val ROW = "trash_row"
    const val ROW_NOTE = "trash_row_note"
    const val ROW_DAYS_LEFT = "trash_row_days_left"
    const val ROW_DELETING_SOON = "trash_row_deleting_soon"
    const val RESTORE = "trash_restore"
    const val EMPTY_STATE = "trash_empty_state"
    const val EMPTY_TITLE = "trash_empty_title"
    const val EMPTY_HINT = "trash_empty_hint"
    const val EMPTY_DIALOG = "trash_empty_dialog"
    const val EMPTY_DIALOG_CONFIRM = "trash_empty_dialog_confirm"
    const val EMPTY_DIALOG_CANCEL = "trash_empty_dialog_cancel"
}

/**
 * The trash: "N receipts. Each is deleted permanently 30 days after it was moved here.", then one row per receipt, most
 * recently moved to the trash first, with the days left on the left (red at 3 or fewer; a red warning and "Deleting
 * soon" once the 30 days are over), its shop name, total and date, its note and a tonal Restore. "Empty trash" (red
 * text in the app bar) asks first and is hidden while the trash is empty. Tapping a row opens the receipt. Stateless;
 * all events go to the caller.
 *
 * @param rows the rows, or null while loading (nothing is shown then).
 * @param restoringIds rows whose restore is running (their Restore button is disabled and shows a spinner).
 * @param isEmptying "Empty trash" is running (its action and every Restore button are disabled).
 * @param onReceiptsShown gets the receipts now in view, from top to bottom.
 */
@Composable
fun TrashScreen(
    rows: List<TrashRow>?,
    restoringIds: Set<Long>,
    isEmptying: Boolean,
    showEmptyTrashDialog: Boolean,
    onBack: () -> Unit,
    onRowClick: (receiptId: Long) -> Unit,
    onRestore: (TrashRow) -> Unit,
    onEmptyTrashClick: () -> Unit,
    onEmptyTrashConfirm: () -> Unit,
    onEmptyTrashDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onReceiptsShown: (receiptIds: List<Long>) -> Unit = {},
) {
    val colors = EchinosTheme.colors
    Column(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag(TrashTestTags.SCREEN),
    ) {
        AppBar(
            title = stringResource(R.string.trash_title),
            navigationIcon = {
                AppIconButton(
                    icon = R.drawable.ic_back,
                    contentDescription = stringResource(R.string.detail_back),
                    onClick = onBack,
                    modifier = Modifier.testTag(TrashTestTags.BACK),
                )
            },
            actions = {
                if (!rows.isNullOrEmpty()) {
                    AppButton(
                        text = stringResource(R.string.trash_empty_action),
                        onClick = onEmptyTrashClick,
                        style = AppButtonStyle.RedText,
                        size = AppButtonSize.Small,
                        enabled = !isEmptying,
                        modifier = Modifier.testTag(TrashTestTags.EMPTY_TRASH),
                    )
                }
            },
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            when {
                rows == null -> Unit
                rows.isEmpty() -> ListMessage(
                    title = stringResource(R.string.trash_empty_title),
                    titleTag = TrashTestTags.EMPTY_TITLE,
                    hint = stringResource(R.string.trash_empty_message),
                    hintTag = TrashTestTags.EMPTY_HINT,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag(TrashTestTags.EMPTY_STATE),
                )
                else -> TrashList(rows, restoringIds, isEmptying, onRowClick, onRestore, onReceiptsShown)
            }
            AppSnackbarHost(
                snackbarHostState,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
            )
        }
    }
    if (showEmptyTrashDialog && !rows.isNullOrEmpty()) {
        ConfirmDialog(
            title = stringResource(R.string.empty_trash_dialog_title),
            message = pluralStringResource(R.plurals.empty_trash_dialog_message, rows.size, rows.size),
            confirmLabel = stringResource(R.string.empty_trash_dialog_confirm),
            dismissLabel = stringResource(R.string.delete_dialog_cancel),
            onConfirm = onEmptyTrashConfirm,
            onDismiss = onEmptyTrashDismiss,
            confirmStyle = ConfirmStyle.Red,
            modifier = Modifier.testTag(TrashTestTags.EMPTY_DIALOG),
            confirmTag = TrashTestTags.EMPTY_DIALOG_CONFIRM,
            dismissTag = TrashTestTags.EMPTY_DIALOG_CANCEL,
        )
    }
}

@Composable
private fun TrashList(
    rows: List<TrashRow>,
    restoringIds: Set<Long>,
    isEmptying: Boolean,
    onRowClick: (Long) -> Unit,
    onRestore: (TrashRow) -> Unit,
    onReceiptsShown: (List<Long>) -> Unit,
) {
    val colors = EchinosTheme.colors
    val listState = rememberLazyListState()
    // The header stands before the rows.
    ReportShownReceipts(listState, onReceiptsShown) { index -> rows.getOrNull(index - 1)?.id }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag(TrashTestTags.LIST),
        // The last row stays above the navigation bar.
        contentPadding = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).asPaddingValues().let {
            PaddingValues(bottom = it.calculateBottomPadding() + 8.dp)
        },
    ) {
        item(key = "header") {
            val count = pluralStringResource(R.plurals.trash_count, rows.size, rows.size)
            val info = stringResource(R.string.trash_info)
            Box(
                Modifier
                    .fillMaxWidth()
                    .testTag(TrashTestTags.HEADER)
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.ink)) { append(count) }
                        append(" ")
                        append(info)
                    },
                    style = EchinosTheme.type.meta,
                    color = colors.fadedInk,
                    modifier = Modifier.testTag(TrashTestTags.COUNT),
                )
            }
        }
        items(rows, key = { it.id }) { row ->
            TrashListRow(
                trash = row,
                restoring = row.id in restoringIds,
                restoreEnabled = row.id !in restoringIds && !isEmptying,
                onClick = { onRowClick(row.id) },
                onRestore = { onRestore(row) },
            )
        }
    }
}

/**
 * One receipt: the days left, the 48 × 64 dp thumbnail, then the shop name and the total ([RowHeadline]), the receipt's
 * date or, without one, the day it was added, the note, and Restore (below them with a large font).
 */
@Composable
private fun TrashListRow(
    trash: TrashRow,
    restoring: Boolean,
    restoreEnabled: Boolean,
    onClick: () -> Unit,
    onRestore: () -> Unit,
) {
    val colors = EchinosTheme.colors
    val type = EchinosTheme.type
    val context = LocalContext.current
    val row = trash.receipt
    val date = row.values.date?.let { fullDay(context, it) }
    val added = stringResource(R.string.added_on, fullDay(context, dayAdded(row.addedAtMillis)))
    val urgency = trashUrgency(trash.daysLeft)
    // Every row's button says "Restore", so TalkBack also hears which receipt it restores.
    val restoreDescription = stringResource(R.string.trash_restore_description, row.values.merchant ?: date ?: added)
    val restoringState = stringResource(R.string.trash_restoring)
    val restoreButton = @Composable {
        AppButton(
            text = stringResource(R.string.trash_restore),
            onClick = onRestore,
            style = AppButtonStyle.Tonal,
            size = AppButtonSize.Small,
            icon = R.drawable.ic_restore,
            enabled = restoreEnabled,
            // While this row's restore runs, a spinner takes the icon's place and TalkBack hears "Restoring…".
            busy = restoring,
            modifier = Modifier
                .testTag(TrashTestTags.RESTORE)
                .semantics {
                    contentDescription = restoreDescription
                    if (restoring) stateDescription = restoringState
                },
        )
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(TrashTestTags.ROW)
            .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DaysLeftStub(trash.daysLeft, urgency, rememberStubWidth())
            ReceiptImage(
                file = row.thumbnail,
                modifier = Modifier
                    .size(RowThumbnailSize)
                    .clearAndSetSemantics {},
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(top = 2.dp),
            ) {
                RowHeadline(row.values, row.status)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(top = RowLineSpacing),
                        verticalArrangement = Arrangement.spacedBy(RowLineSpacing),
                    ) {
                        if (date != null) {
                            val spoken = spokenValue(date, row.values.isDateUnsure)
                            Text(
                                text = markedValue(date, row.values.isDateUnsure),
                                style = type.meta,
                                color = colors.fadedInk,
                                modifier = Modifier.semantics { contentDescription = spoken },
                            )
                        } else {
                            if (row.status == null && row.isRead) {
                                Text(stringResource(R.string.value_no_date), style = type.meta, color = colors.fadedInk)
                            }
                            Text(text = added, style = type.meta, color = colors.fadedInk)
                        }
                        val note = row.note?.asOneLine()?.takeIf { it.isNotEmpty() }
                        if (note != null) {
                            Text(
                                text = note,
                                style = type.meta,
                                color = colors.ink,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(TrashTestTags.ROW_NOTE),
                            )
                        }
                        if (urgency == TrashUrgency.DELETING_SOON) {
                            Text(
                                text = stringResource(R.string.trash_deleted_soon),
                                style = type.meta.copy(fontWeight = FontWeight.Medium),
                                color = colors.red,
                                modifier = Modifier.testTag(TrashTestTags.ROW_DELETING_SOON),
                            )
                        }
                    }
                    if (!isLargeFont()) restoreButton()
                }
            }
        }
        // Below the row, where the word is never broken on a narrow phone.
        if (isLargeFont()) Box(Modifier.align(Alignment.End)) { restoreButton() }
    }
}

/**
 * The days-left stub's width: every row's stub is as wide as the widest label ("days left"), at least 48 dp, so the
 * thumbnails line up at any font size, also beside the warning icon.
 */
@Composable
private fun rememberStubWidth(): Dp {
    val widestLabel = pluralStringResource(R.plurals.trash_days_left_label, LABEL_WIDTH_SAMPLE)
    val textMeasurer = rememberTextMeasurer()
    val style = EchinosTheme.type.smallLabel
    return with(LocalDensity.current) {
        maxOf(48.dp, textMeasurer.measure(widestLabel, style, maxLines = 1).size.width.toDp() + 4.dp)
    }
}

/**
 * The days left: the number with "days left" under it, red at 3 or fewer; once the 30 days are over, a red
 * warning icon instead (the text column says "Deleting soon"). TalkBack reads "12 days left", or nothing for the icon.
 */
@Composable
private fun DaysLeftStub(daysLeft: Int, urgency: TrashUrgency, stubWidth: Dp) {
    val colors = EchinosTheme.colors
    val type = EchinosTheme.type
    val tint = if (urgency == TrashUrgency.NORMAL) colors.ink else colors.red
    val labelTint = if (urgency == TrashUrgency.NORMAL) colors.fadedInk else colors.red
    val description = pluralStringResource(R.plurals.trash_days_left_description, daysLeft, daysLeft)
    Column(
        Modifier
            .width(stubWidth)
            .padding(top = 3.dp)
            .testTag(TrashTestTags.ROW_DAYS_LEFT)
            .then(
                if (urgency == TrashUrgency.DELETING_SOON) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    Modifier.clearAndSetSemantics { contentDescription = description }
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (urgency == TrashUrgency.DELETING_SOON) {
            Icon(
                painter = painterResource(R.drawable.ic_alert),
                contentDescription = null,
                tint = colors.red,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(24.dp),
            )
        } else {
            Text(text = localDigits(daysLeft), style = type.dayStub, color = tint)
            Text(
                text = pluralStringResource(R.plurals.trash_days_left_label, daysLeft),
                style = type.smallLabel,
                color = labelTint,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A count whose "days left" label is the plural one, for measuring the stub's width. */
private const val LABEL_WIDTH_SAMPLE = 30

@Preview(showBackground = true)
@Composable
private fun TrashScreenPreview() {
    EchinosTheme {
        TrashScreen(
            rows = listOf(
                TrashRow(
                    ReceiptRow(2, "b", 1_795_000_000_000, 1, null, ShownValues("Shop", "$7.20"), note = "Lunch"),
                    deletedAtMillis = 1_795_100_000_000,
                    daysLeft = 30,
                ),
                TrashRow(
                    ReceiptRow(1, "a", 1_794_900_000_000, 3, null, status = ReadStatus.UNREADABLE),
                    deletedAtMillis = 1_793_000_000_000,
                    daysLeft = 0,
                ),
            ),
            restoringIds = emptySet(),
            isEmptying = false,
            showEmptyTrashDialog = false,
            onBack = {},
            onRowClick = {},
            onRestore = {},
            onEmptyTrashClick = {},
            onEmptyTrashConfirm = {},
            onEmptyTrashDismiss = {},
        )
    }
}
