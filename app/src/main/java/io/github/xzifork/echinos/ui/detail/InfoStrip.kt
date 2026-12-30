package io.github.xzifork.echinos.ui.detail

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.ui.ReadStatus
import io.github.xzifork.echinos.ui.ShownValues
import io.github.xzifork.echinos.ui.components.AppButton
import io.github.xzifork.echinos.ui.components.AppButtonSize
import io.github.xzifork.echinos.ui.components.AppButtonStyle
import io.github.xzifork.echinos.ui.components.MerchantText
import io.github.xzifork.echinos.ui.components.ReadStatusLine
import io.github.xzifork.echinos.ui.components.TotalText
import io.github.xzifork.echinos.ui.components.isLargeFont
import io.github.xzifork.echinos.ui.components.markedValue
import io.github.xzifork.echinos.ui.components.scrollEdgeFades
import io.github.xzifork.echinos.ui.components.spokenValue
import io.github.xzifork.echinos.ui.components.text
import io.github.xzifork.echinos.ui.components.topHairline
import io.github.xzifork.echinos.ui.dayAdded
import io.github.xzifork.echinos.ui.fullDay
import io.github.xzifork.echinos.ui.localDigits
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import io.github.xzifork.echinos.ui.theme.TABULAR_NUMBERS

/**
 * The panel below the viewer, never over the image, so it cannot clash with pan gestures: the shop name and the total,
 * the date (the day it was added when it has none), and one link beside it: "Check total", else "Check date", else "Add
 * note". Above them, why a value is missing or marked ([DetailStatus]), with what helps; while every value is empty, no
 * shop name and total.
 *
 * It shows the whole note, takes at most [maxHeight] (about a third of the screen), and its text scrolls inside (fading
 * at an edge with more beyond it), while its buttons stay at the bottom, in thumb reach: "Edit", "To gallery" and
 * "Share" (the last two only with an image), and above them "Report mistake" ([ReceiptDetail.canReport]). In the trash
 * ([trash] set) nothing can be edited: the red banner stands first, and Restore takes the buttons' place.
 *
 * The panel draws under the navigation bar and pads its content by it.
 */
@Composable
internal fun InfoStrip(
    receipt: ReceiptDetail,
    trash: TrashedReceiptInfo?,
    isWriting: Boolean,
    actions: ReceiptDetailActions,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = EchinosTheme.colors
    val type = EchinosTheme.type
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(colors.surface)
            .topHairline(colors.hairline)
            .testTag(ReceiptDetailTestTags.INFO_STRIP)
            .windowInsetsPadding(
                WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                    .union(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            )
            .padding(start = 16.dp, top = 8.dp, end = 16.dp),
    ) {
        val textScroll = rememberScrollState()
        Column(
            Modifier
                .weight(1f, fill = false)
                // When the capped panel cuts its text, the cut edge fades, so it reads as "scroll for more".
                .scrollEdgeFades(textScroll, colors.surface)
                .verticalScroll(textScroll),
        ) {
            if (trash != null) TrashBanner(trash)
            receipt.status?.let { status ->
                StatusBlock(status, trash != null, actions)
            }
            val values = receipt.values
            if (!values.isEmpty || receipt.status == null) ValuesLine(values)
            DateLine(
                text = values.date?.let { fullDay(LocalContext.current, it) }
                    ?: stringResource(R.string.added_on, fullDay(LocalContext.current, dayAdded(receipt.addedAtMillis))),
                isUnsure = values.isDateUnsure,
                link = when {
                    trash != null -> null
                    values.isTotalUnsure -> EditorTab.TOTAL
                    values.isDateUnsure -> EditorTab.DATE
                    receipt.note == null -> EditorTab.NOTE
                    else -> null
                },
                onLinkClick = actions.onEditClick,
                isAboveNote = receipt.note != null,
            )
            if (receipt.note != null) {
                Text(
                    text = receipt.note,
                    style = type.body,
                    color = colors.ink,
                    modifier = Modifier
                        .padding(top = LineSpacing)
                        .testTag(ReceiptDetailTestTags.NOTE),
                )
            }
        }
        if (trash != null) {
            AppButton(
                text = stringResource(R.string.trash_restore),
                onClick = actions.trash.onRestoreClick,
                style = AppButtonStyle.Accent,
                icon = R.drawable.ic_restore,
                enabled = !isWriting,
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .fillMaxWidth()
                    .testTag(ReceiptDetailTestTags.RESTORE),
            )
        } else if (!receipt.hasImage) {
            // Without its image, nothing to share or save: "Edit" alone.
            EditButton(
                onClick = { actions.onEditClick(null) },
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    // The text button's own padding is pulled back, so its icon lines up with the text above.
                    .offset(x = (-12).dp),
            )
        } else {
            if (receipt.canReport) ReportLine(actions.reporting.onReportClick)
            StripButtons(
                edit = { EditButton(onClick = { actions.onEditClick(null) }) },
                saveToGallery = {
                    AppButton(
                        text = stringResource(R.string.detail_save_to_gallery),
                        onClick = actions.sharing.onSaveToGalleryClick,
                        style = AppButtonStyle.InkText,
                        size = AppButtonSize.Small,
                        icon = R.drawable.ic_download,
                        contentDescription = stringResource(R.string.detail_save_to_gallery_description),
                        modifier = Modifier.testTag(ReceiptDetailTestTags.SAVE_TO_GALLERY),
                    )
                },
                share = {
                    AppButton(
                        text = stringResource(R.string.detail_share),
                        onClick = actions.sharing.onShareClick,
                        // Secondary to "Edit": ink, not the accent.
                        style = AppButtonStyle.InkText,
                        size = AppButtonSize.Small,
                        icon = R.drawable.ic_share,
                        modifier = Modifier.testTag(ReceiptDetailTestTags.SHARE),
                    )
                },
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun EditButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(
        text = stringResource(R.string.detail_edit),
        onClick = onClick,
        style = AppButtonStyle.AccentText,
        size = AppButtonSize.Small,
        icon = R.drawable.ic_pen,
        modifier = modifier.testTag(ReceiptDetailTestTags.EDIT),
    )
}

/** Between the panel's lines of text. */
private val LineSpacing = 4.dp

/** The shop name and the total, 19 sp; the total below the name with a large font. */
@Composable
private fun ValuesLine(values: ShownValues) {
    val style = EchinosTheme.type.dialogTitle
    if (isLargeFont()) {
        MerchantText(values, style, Modifier.padding(top = 4.dp))
        TotalText(values, style)
    } else {
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MerchantText(values, style, Modifier.weight(1f))
            TotalText(values, style)
        }
    }
}

/**
 * The date in lighter colour, and the one [link] ([LinkRow]). Above a note the row is only as high as its text.
 */
@Composable
private fun DateLine(text: String, isUnsure: Boolean, link: EditorTab?, onLinkClick: (EditorTab) -> Unit, isAboveNote: Boolean) {
    val type = EchinosTheme.type
    val spoken = spokenValue(text, isUnsure)
    val date = @Composable { modifier: Modifier ->
        Text(
            text = markedValue(text, isUnsure),
            style = type.body.copy(fontFeatureSettings = TABULAR_NUMBERS),
            color = EchinosTheme.colors.fadedInk,
            modifier = modifier
                .testTag(ReceiptDetailTestTags.DATE)
                .semantics { contentDescription = spoken },
        )
    }
    if (link == null) {
        date(Modifier.padding(top = LineSpacing))
        return
    }
    LinkRow(
        text = { date(Modifier) },
        link = stringResource(
            when (link) {
                EditorTab.TOTAL -> R.string.detail_check_total
                EditorTab.DATE -> R.string.detail_check_date
                else -> R.string.detail_add_note
            },
        ),
        onLinkClick = { onLinkClick(link) },
        linkTag = ReceiptDetailTestTags.LINK,
        modifier = Modifier.padding(top = if (isAboveNote) LineSpacing else 0.dp),
        isOnlyAsHighAsText = isAboveNote,
    )
}

/** "Did the app get it wrong?" and "Report mistake". */
@Composable
private fun ReportLine(onReportClick: () -> Unit) {
    LinkRow(
        text = {
            Text(
                text = stringResource(R.string.report_line),
                style = EchinosTheme.type.body,
                color = EchinosTheme.colors.ink,
            )
        },
        link = stringResource(R.string.report_action),
        onLinkClick = onReportClick,
        linkTag = ReceiptDetailTestTags.REPORT,
        modifier = Modifier.testTag(ReceiptDetailTestTags.REPORT_LINE),
    )
}

/**
 * [text], and a [link] at the end of its row (on its own row, at the start, when it does not fit).
 *
 * @param isOnlyAsHighAsText the link then reaches over the rows around it.
 */
@Composable
private fun LinkRow(
    text: @Composable () -> Unit,
    link: String,
    onLinkClick: () -> Unit,
    linkTag: String,
    modifier: Modifier = Modifier,
    isOnlyAsHighAsText: Boolean = false,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        text()
        AppButton(
            text = link,
            onClick = onLinkClick,
            style = AppButtonStyle.AccentText,
            size = AppButtonSize.Small,
            modifier = Modifier
                // Its label ends where the total ends, or starts where the text starts, beside the button's own padding.
                .layout { measurable, constraints ->
                    val padding = 12.dp.roundToPx()
                    val button = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + 2 * padding))
                    val height = if (isOnlyAsHighAsText) minOf(button.height, 21.sp.roundToPx()) else button.height
                    layout((button.width - 2 * padding).coerceAtLeast(0), height) {
                        button.placeRelative(-padding, (height - button.height) / 2)
                    }
                }
                .testTag(linkTag),
        )
    }
}

/** Why a value is missing or marked, one line on what helps, and the button for it (none in the trash). */
@Composable
private fun StatusBlock(status: DetailStatus, isInTrash: Boolean, actions: ReceiptDetailActions) {
    val type = EchinosTheme.type
    val isWaiting = status.status == ReadStatus.WAITING
    val isOutdated = isWaiting && status.reading == ReadingState.PLAY_SERVICES_OUTDATED
    val button: (@Composable () -> Unit)? = when {
        isInTrash -> null
        status.canReadAgain -> { -> StatusButton(R.string.reading_again, actions.onReadAgainClick) }
        isOutdated -> { -> StatusButton(R.string.reading_update, actions.onUpdatePlayServicesClick) }
        else -> null
    }
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(top = if (button == null) 4.dp else 0.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ReadStatusLine(
            status = status.status,
            style = type.dialogTitle,
            iconSize = 22.dp,
            modifier = Modifier
                .heightIn(min = if (button == null) 36.dp else 48.dp)
                .padding(end = 8.dp),
            text = if (status.failedPages.isEmpty()) {
                stringResource(status.status.text)
            } else {
                pluralStringResource(
                    R.plurals.reading_failed_pages,
                    status.failedPages.size,
                    status.failedPages.joinToString(", ") { localDigits(it) },
                )
            },
        )
        button?.invoke()
    }
    val line = when {
        status.status == ReadStatus.NEEDS_PLAY_SERVICES -> R.string.reading_no_play_services_line
        !isWaiting -> null
        isOutdated -> R.string.reading_update_line
        status.reading == ReadingState.NEEDS_INTERNET -> R.string.reading_internet_line
        else -> R.string.reading_stopped_line
    }
    if (line != null) {
        Text(
            text = stringResource(line),
            style = type.body,
            color = EchinosTheme.colors.ink,
            modifier = Modifier.testTag(ReceiptDetailTestTags.STATUS_LINE),
        )
    }
    if (status.status == ReadStatus.NEEDS_PLAY_SERVICES && !isInTrash) {
        StatusButton(
            text = R.string.reading_open_download_page,
            onClick = actions.onOpenDownloadPageClick,
            modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
        )
    }
}

@Composable
private fun StatusButton(@StringRes text: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(
        text = stringResource(text),
        onClick = onClick,
        style = AppButtonStyle.Tonal,
        size = AppButtonSize.Small,
        modifier = modifier.testTag(ReceiptDetailTestTags.STATUS_BUTTON),
    )
}

/**
 * The active panel's buttons: [edit] at the start, [saveToGallery] and [share] together at the end of one row, each
 * text button's own 12 dp padding pulled back on the row's outer edges so its icon and text line up with the strip's
 * text (the total ends where Share's label ends). Where they do not fit on one row (large font sizes,
 * narrow screens), "Edit" stays alone at the start and "To gallery" and Share move to a second row at the end, in
 * thumb reach; only where those two do not fit side by side either do all three stack in the row's order, at the start,
 * instead of clipping. The busy spinner takes the icon's place and width, so a running save never changes the layout.
 */
@Composable
private fun StripButtons(
    edit: @Composable () -> Unit,
    saveToGallery: @Composable () -> Unit,
    share: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(edit, saveToGallery, share), modifier = modifier.fillMaxWidth()) { lists, constraints ->
        val (editMeasurable, galleryMeasurable, shareMeasurable) = lists.map { it.single() }
        val width = constraints.maxWidth
        val pullBack = 12.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        // The outer buttons may reach 12 dp past the row's edges (their own padding there is empty).
        val available = width + 2 * pullBack
        val editWidth = editMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val galleryWidth = galleryMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val shareWidth = shareMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        when {
            // One row: "Edit" … "To gallery" Share.
            editWidth + gap + galleryWidth + shareWidth <= available -> {
                val edit = editMeasurable.measure(Constraints.fixedWidth(editWidth))
                val gallery = galleryMeasurable.measure(Constraints.fixedWidth(galleryWidth))
                val shareButton = shareMeasurable.measure(Constraints.fixedWidth(shareWidth))
                val height = maxOf(edit.height, gallery.height, shareButton.height)
                layout(width, height) {
                    edit.placeRelative(-pullBack, (height - edit.height) / 2)
                    val shareX = width - shareWidth + pullBack
                    shareButton.placeRelative(shareX, (height - shareButton.height) / 2)
                    gallery.placeRelative(shareX - galleryWidth, (height - gallery.height) / 2)
                }
            }
            // Two rows: "Edit" at the start; "To gallery" Share at the end of the second row.
            galleryWidth + shareWidth <= available -> {
                val edit = editMeasurable.measure(Constraints(maxWidth = available))
                val gallery = galleryMeasurable.measure(Constraints.fixedWidth(galleryWidth))
                val shareButton = shareMeasurable.measure(Constraints.fixedWidth(shareWidth))
                val second = maxOf(gallery.height, shareButton.height)
                layout(width, edit.height + second) {
                    edit.placeRelative(-pullBack, 0)
                    val shareX = width - shareWidth + pullBack
                    shareButton.placeRelative(shareX, edit.height + (second - shareButton.height) / 2)
                    gallery.placeRelative(shareX - galleryWidth, edit.height + (second - gallery.height) / 2)
                }
            }
            // Stacked: each as wide as its label needs, up to the row (a longer label wraps inside its button).
            else -> {
                val maxWidth = available.coerceAtLeast(0)
                val placeables = listOf(editMeasurable, galleryMeasurable, shareMeasurable)
                    .map { it.measure(Constraints(maxWidth = maxWidth)) }
                layout(width, placeables.sumOf { it.height }) {
                    var y = 0
                    placeables.forEach {
                        it.placeRelative(-pullBack, y)
                        y += it.height
                    }
                }
            }
        }
    }
}

/** A date and time with weekday and year, in the phone's own format and current time zone. */
@Composable
private fun detailDateTime(millis: Long): String = DateUtils.formatDateTime(
    LocalContext.current,
    millis,
    DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
        DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
)

/** "In the trash, 12 days left" (or "In the trash. Deleting soon.") in red, and "Moved …", on the red wash. */
@Composable
private fun TrashBanner(trash: TrashedReceiptInfo) {
    val colors = EchinosTheme.colors
    val type = EchinosTheme.type
    Column(
        Modifier
            .padding(top = 4.dp, bottom = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.redWash)
            .testTag(ReceiptDetailTestTags.TRASH_BANNER)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = if (trash.daysLeft > 0) {
                pluralStringResource(R.plurals.trashed_banner, trash.daysLeft, trash.daysLeft)
            } else {
                stringResource(R.string.trashed_banner_soon)
            },
            style = type.body.copy(fontWeight = FontWeight.Bold),
            color = colors.red,
        )
        Text(
            text = stringResource(R.string.detail_moved_to_trash_at, detailDateTime(trash.movedAtMillis)),
            style = type.meta,
            color = colors.ink,
            modifier = Modifier.testTag(ReceiptDetailTestTags.MOVED_TO_TRASH_LINE),
        )
    }
}
