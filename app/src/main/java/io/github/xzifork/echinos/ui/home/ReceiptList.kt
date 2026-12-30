package io.github.xzifork.echinos.ui.home

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.ui.asOneLine
import io.github.xzifork.echinos.ui.components.ReceiptImage
import io.github.xzifork.echinos.ui.components.RowHeadline
import io.github.xzifork.echinos.ui.components.RowLineSpacing
import io.github.xzifork.echinos.ui.components.RowThumbnailSize
import io.github.xzifork.echinos.ui.components.UNSURE_MARK
import io.github.xzifork.echinos.ui.components.isLargeFont
import io.github.xzifork.echinos.ui.components.spokenValues
import io.github.xzifork.echinos.ui.formatDay
import io.github.xzifork.echinos.ui.fullDay
import io.github.xzifork.echinos.ui.localDigits
import io.github.xzifork.echinos.ui.shortDay
import io.github.xzifork.echinos.ui.theme.EchinosTheme

/** The lazy list's content type of a header (also used to find its height). */
private const val HEADER_TYPE = "header"
private const val RECEIPT_TYPE = "receipt"

/** The receipts, or what a search found, under sticky headers. */
@Composable
internal fun ReceiptList(
    items: List<HomeListItem>,
    listState: LazyListState,
    onReceiptClick: (Long) -> Unit,
    onReceiptsShown: (receiptIds: List<Long>) -> Unit,
    onHeaderMeasured: (heightPx: Int) -> Unit,
    onSearchChange: ((Search) -> Search) -> Unit,
) {
    ReportShownReceipts(items, listState, onReceiptsShown)
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(HomeTestTags.LIST),
        state = listState,
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        for (item in items) {
            when (item) {
                is HomeListItem.Receipt -> item(key = item.key, contentType = RECEIPT_TYPE) {
                    ReceiptListRow(item, onClick = { onReceiptClick(item.row.id) })
                }
                is HomeListItem.NothingFound -> item(key = item.key, contentType = item.key) {
                    NothingFound(item, onRemoveFilters = { onSearchChange(Search::withoutFilters) })
                }
                HomeListItem.InTextHeader -> stickyHeader(key = item.key, contentType = HEADER_TYPE) { InTextHeader() }
                HomeListItem.LastAddedHeader, is HomeListItem.MonthHeader -> stickyHeader(key = item.key, contentType = HEADER_TYPE) {
                    ListHeader(item, Modifier.onSizeChanged { onHeaderMeasured(it.height) })
                }
            }
        }
    }
}

/** Calls [onShown] with the ids of the receipts in view, from top to bottom, now and whenever they change. */
@Composable
private fun ReportShownReceipts(items: List<HomeListItem>, listState: LazyListState, onShown: (List<Long>) -> Unit) {
    val currentItems by rememberUpdatedState(items)
    val currentOnShown by rememberUpdatedState(onShown)
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { (currentItems.getOrNull(it.index) as? HomeListItem.Receipt)?.row?.id }
        }.collect { currentOnShown(it) }
    }
}

/**
 * "Last added", or "November 2026" in the phone's own month-and-year format, month in 700 and the year in 400. A month
 * is hidden from TalkBack: every row's label already says its full date.
 */
@Composable
private fun ListHeader(item: HomeListItem, modifier: Modifier = Modifier) {
    val month = item as? HomeListItem.MonthHeader
    ListHeaderText(
        text = if (month == null) AnnotatedString(stringResource(R.string.home_last_added)) else monthLabel(month),
        modifier = modifier
            .testTag(HomeTestTags.MONTH_HEADER)
            .then(if (month == null) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics {}),
    )
}

@Composable
internal fun ListHeaderText(text: AnnotatedString, modifier: Modifier = Modifier) {
    val colors = EchinosTheme.colors
    Text(
        text = text,
        style = EchinosTheme.type.rowTime,
        color = colors.ink,
        modifier = modifier
            .fillMaxWidth()
            .background(colors.bg)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
    )
}

@Composable
private fun monthLabel(item: HomeListItem.MonthHeader): AnnotatedString {
    val colors = EchinosTheme.colors
    val label = DateUtils.formatDateTime(
        LocalContext.current,
        item.labelMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_SHOW_YEAR,
    )
    val year = localDigits(item.yearMonth.year)
    val yearStart = label.lastIndexOf(year)
    return buildAnnotatedString {
        if (yearStart < 0) {
            append(label)
        } else {
            append(label.substring(0, yearStart))
            withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = colors.fadedInk)) { append(year) }
            append(label.substring(yearStart + year.length))
        }
    }
}

/**
 * One receipt, at least 76 dp high: the day stub, the 48 × 64 dp thumbnail (from the top), then the shop name and the
 * total ([RowHeadline]), the day it was added when it has no date, up to two lines of the note, the line of the text a
 * search found and the page count when there are several. One click target, labelled for TalkBack "‹values›, ‹date›, ‹n
 * pages›[, note: …][, in the text: …][, new]"; the stub and the thumbnail are hidden from TalkBack.
 */
@Composable
private fun ReceiptListRow(item: HomeListItem.Receipt, onClick: () -> Unit) {
    val row = item.row
    val colors = EchinosTheme.colors
    val type = EchinosTheme.type
    val context = LocalContext.current
    val pages = pluralStringResource(R.plurals.receipt_page_count, row.pageCount, row.pageCount)
    // No header above a match says the year.
    val added = item.addedOn?.let { stringResource(R.string.added_on, if (item.match == null) shortDay(context, it) else fullDay(context, it)) }
    // Line breaks become spaces, so a note's first line is never cut short just because a second line follows.
    val note = row.note?.asOneLine()?.takeIf { it.isNotEmpty() }
    val spoken = spokenValues(context.resources, row.values, row.status, row.values.date?.let { fullDay(context, it) }, added)
    var label = stringResource(R.string.home_row_description, spoken, pages)
    if (note != null) label = stringResource(R.string.home_row_description_note, label, note)
    val found = item.match?.line
    if (found != null) label = stringResource(R.string.search_row_description_text, label, found.text)
    if (row.isNew) label = stringResource(R.string.home_row_description_new, label)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (row.isNew) {
                    Modifier
                        .background(colors.accentWash)
                        .drawBehind { drawRect(colors.accent, size = Size(4.dp.toPx(), size.height)) }
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(HomeTestTags.RECEIPT_ROW)
            .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DayStubColumn(item.dayStub)
        ReceiptImage(
            file = row.thumbnail,
            modifier = Modifier
                .size(RowThumbnailSize)
                .testTag(HomeTestTags.RECEIPT_THUMBNAIL)
                .clearAndSetSemantics {},
        )
        Column(
            Modifier
                .weight(1f)
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(RowLineSpacing),
        ) {
            RowHeadline(row.values, row.status, row.isNew)
            val details = @Composable {
                if (added != null) Text(text = added, style = type.meta, color = colors.fadedInk)
                if (note != null) {
                    MarkedLine(
                        marked = remember(note, item.match) { item.match?.inNote(note) ?: MarkedText(note, emptyList(), 0) },
                        style = type.meta,
                        color = colors.ink,
                        maxLines = 2,
                        modifier = Modifier.testTag(HomeTestTags.RECEIPT_NOTE),
                    )
                }
                if (found != null) {
                    MarkedLine(found, type.meta, colors.fadedInk, maxLines = 1, Modifier.testTag(SearchTestTags.TEXT_LINE))
                }
            }
            when {
                row.pageCount <= 1 -> details()
                isLargeFont() -> {
                    details()
                    Text(text = pages, style = type.meta, color = colors.fadedInk)
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(RowLineSpacing)) { details() }
                    Text(text = pages, style = type.meta, color = colors.fadedInk)
                }
            }
        }
    }
}

/**
 * The receipt's day: the number (lighter and with "?" when it may be wrong) and the weekday, or the month and
 * year; nothing when the row above shows the same day; "–" without a date. At least 48 dp wide, and with a large font
 * wide enough for a year and for a "?" that ends before the thumbnail. Hidden from TalkBack (the row's label has the date).
 */
@Composable
private fun DayStubColumn(stub: DayStub) {
    val colors = EchinosTheme.colors
    val type = EchinosTheme.type
    val textMeasurer = rememberTextMeasurer()
    val markStyle = type.rowTime.copy(fontWeight = FontWeight.Medium)
    // Every row's stub has the same width, so the thumbnails line up at any font size.
    val stubWidth = with(LocalDensity.current) {
        val day = textMeasurer.measure(localDigits(WIDEST_DAY), type.dayStub, maxLines = 1).size.width.toDp()
        val mark = textMeasurer.measure(UNSURE_MARK, markStyle, maxLines = 1).size.width.toDp()
        // The "?" stands beside the centred number and may use 10 dp of the gap before the thumbnail.
        // "Oct 2026" may take two lines, but neither word is ever broken.
        val year = textMeasurer.measure(WIDEST_YEAR, type.smallLabel, maxLines = 1).size.width.toDp()
        maxOf(48.dp, year + 1.dp, day + (mark + 1.dp - 10.dp) * 2)
    }
    Column(
        Modifier
            .width(stubWidth)
            .padding(top = 3.dp)
            .testTag(HomeTestTags.DAY_STUB)
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val label = when (stub) {
            is DayStub.Day -> {
                Row {
                    Text(
                        text = localDigits(stub.date.dayOfMonth),
                        style = if (stub.isUnsure) type.dayStub.copy(fontWeight = FontWeight.Normal) else type.dayStub,
                        color = colors.ink,
                        modifier = Modifier.alignByBaseline(),
                    )
                    if (stub.isUnsure) {
                        Text(
                            text = UNSURE_MARK,
                            style = markStyle,
                            color = colors.fadedInk,
                            modifier = Modifier
                                .alignByBaseline()
                                // Beside the number, so the number stays centred over the weekday.
                                .layout { measurable, _ ->
                                    val mark = measurable.measure(Constraints())
                                    layout(0, mark.height) { mark.place(1.dp.roundToPx(), 0) }
                                },
                        )
                    }
                }
                formatDay(
                    LocalContext.current,
                    stub.date,
                    if (stub.withMonth) {
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_ABBREV_MONTH or
                            DateUtils.FORMAT_SHOW_YEAR
                    } else {
                        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
                    },
                )
            }
            is DayStub.NoDate -> {
                Text(text = "–", style = type.dayStub.copy(fontWeight = FontWeight.Normal), color = colors.fadedInk)
                if (stub.isRead) stringResource(R.string.value_no_date) else null
            }
            DayStub.SameDay -> null
        }
        if (label != null) Text(text = label, style = type.smallLabel, color = colors.fadedInk, textAlign = TextAlign.Center)
    }
}

/** The widest day number in tabular figures: any two digits. */
private const val WIDEST_DAY = 28
private const val WIDEST_YEAR = "2028"

/**
 * When receipts moved because they were read, the list stays where it is instead of following the topmost visible one to
 * its new place.
 */
@Composable
internal fun StayInPlaceWhenReceiptsMove(items: List<HomeListItem>?, listState: LazyListState) {
    val shown = remember(listState) { arrayOfNulls<List<HomeListItem>>(1) }
    val before = shown[0]
    if (before !== items) {
        shown[0] = items
        val top = listState.firstVisibleItemIndex
        if (before != null && items != null && before.getOrNull(top)?.key != items.getOrNull(top)?.key &&
            before.receiptIds() == items.receiptIds()
        ) {
            SideEffect { listState.requestScrollToItem(top, listState.firstVisibleItemScrollOffset) }
        }
    }
}

private fun List<HomeListItem>.receiptIds(): Set<Long> = mapNotNullTo(HashSet()) { (it as? HomeListItem.Receipt)?.row?.id }

/**
 * Scrolls to a newly saved or corrected receipt ([target], a uuid; null: none) once its row is in [items], below its
 * pinned header, and then calls [onScrolled] with it. While the row is not there yet, nothing happens.
 */
@Composable
internal fun ScrollToReceipt(
    target: String?,
    items: List<HomeListItem>?,
    listState: LazyListState,
    headerHeight: Int,
    onScrolled: (uuid: String) -> Unit,
) {
    val currentOnScrolled by rememberUpdatedState(onScrolled)
    LaunchedEffect(target, items) {
        if (target == null) return@LaunchedEffect
        // Room's update with the new row arrives after the save returns: until then, the target just waits.
        val index = items?.indexOfFirst { it is HomeListItem.Receipt && it.row.uuid == target } ?: -1
        if (index < 0) return@LaunchedEffect
        if (items?.getOrNull(index - 1).let { it != null && it !is HomeListItem.Receipt }) {
            // The first row under its header: its own header goes to the top, the row right below it.
            listState.animateScrollToItem(index - 1)
        } else {
            // Leave the row below the header that will be pinned over the top of the list.
            val pinnedHeight = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.contentType == HEADER_TYPE }?.size ?: headerHeight
            listState.animateScrollToItem(index, scrollOffset = -pinnedHeight)
        }
        currentOnScrolled(target)
    }
}
