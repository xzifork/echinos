package com.receiptvault.app.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.AppIconButton
import com.receiptvault.app.ui.components.DOCK_MAX_PART
import com.receiptvault.app.ui.components.Dock
import com.receiptvault.app.ui.components.InputBox
import com.receiptvault.app.ui.components.InputField
import com.receiptvault.app.ui.components.InputHint
import com.receiptvault.app.ui.components.ListMessage
import com.receiptvault.app.ui.components.isLargeFont
import com.receiptvault.app.ui.components.scrollEdgeFades
import com.receiptvault.app.ui.components.tapGuard
import com.receiptvault.app.ui.shortMonth
import com.receiptvault.app.ui.shownAmount
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultSpacing
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle as MonthStyle
import java.util.Locale

object SearchTestTags {
    /** What looks like the field and opens the search. */
    const val OPEN = "search_open"
    const val FIELD = "search_field"
    const val CLOSE = "search_close"
    const val FROM = "search_from"
    const val TO = "search_to"
    const val PREVIOUS_YEAR = "search_previous_year"
    const val NEXT_YEAR = "search_next_year"
    const val SHOWN_YEAR = "search_shown_year"
    const val WHOLE_YEAR = "search_whole_year"
    const val IN_TEXT = "search_in_text"
    const val TEXT_LINE = "search_text_line"
    const val NOTHING = "search_nothing"
    const val NOTHING_HINT = "search_nothing_hint"
    const val REMOVE_FILTERS = "search_remove_filters"

    fun filter(panel: SearchPanel) = "search_filter_${panel.name}"
    fun removeFilter(panel: SearchPanel) = "search_remove_${panel.name}"
    fun panel(panel: SearchPanel) = "search_panel_${panel.name}"
    fun month(month: Int) = "search_month_$month"
}

/** The top bar of the list with receipts: what opens the search, in place of the app's title, and [actions]. */
@Composable
fun SearchOpener(onClick: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    SearchBarRow(Modifier.padding(start = 16.dp, end = 8.dp)) {
        InputBox(
            icon = R.drawable.ic_search,
            isFocused = false,
            modifier = Modifier
                .weight(1f)
                // Not the second tap of a double tap on the "←" that was here.
                .tapGuard()
                .clip(ReceiptVaultShapes.card)
                .clickable(role = Role.Button, onClick = onClick)
                .testTag(SearchTestTags.OPEN),
        ) {
            InputHint(stringResource(R.string.search_hint))
        }
        actions()
    }
}

/**
 * The top bar of a search: "←" ([onClose]) and the field, which names the filters while it is empty. It opens with the
 * keyboard if it [wantsKeyboard], and says so ([onKeyboardOpened]).
 */
@Composable
fun SearchBar(
    search: Search,
    wantsKeyboard: Boolean,
    onKeyboardOpened: () -> Unit,
    onChange: ((Search) -> Search) -> Unit,
    onClose: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (wantsKeyboard) {
            focusRequester.requestFocus()
            onKeyboardOpened()
        }
    }
    val hint = searchHint(search)
    SearchBarRow(Modifier.padding(start = 4.dp, end = 16.dp)) {
        AppIconButton(
            icon = R.drawable.ic_back,
            contentDescription = stringResource(R.string.search_close),
            onClick = onClose,
            modifier = Modifier.testTag(SearchTestTags.CLOSE),
        )
        InputField(
            text = search.words,
            onChange = { words -> onChange { it.copy(words = words) } },
            label = hint,
            fieldTag = SearchTestTags.FIELD,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            hint = hint,
            focusRequester = focusRequester,
            // The keyboard takes the panel's place.
            onFocused = { onChange(Search::panelClosed) },
            modifier = Modifier.weight(1f),
        )
    }
}

/** As high as the app bar, so the list below never moves. */
@Composable
private fun SearchBarRow(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(ReceiptVaultTheme.colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = 56.dp)
            .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun searchHint(search: Search): String {
    val date = search.date
    val total = search.total
    return when {
        date != null && total != null -> stringResource(R.string.search_hint_both)
        date != null -> stringResource(R.string.search_hint_date, dateLabel(date))
        total != null -> total.text(R.string.search_hint_total, R.string.search_hint_total_from, R.string.search_hint_total_to)
        else -> stringResource(R.string.search_hint)
    }
}

@Composable
private fun dateLabel(date: DateFilter): String =
    if (date.month == null) yearLabel(date.year) else shortMonth(LocalContext.current, date.start)

private fun yearLabel(year: Int): String = String.format(Locale.getDefault(), "%d", year)

@Composable
private fun totalLabel(total: TotalFilter): String =
    total.text(R.string.search_total_range, R.string.search_total_from, R.string.search_total_to)

@Composable
private fun TotalFilter.text(@StringRes range: Int, @StringRes onlyFrom: Int, @StringRes onlyTo: Int): String {
    val least = from?.let { shownAmount(it, null) }
    val most = to?.let { shownAmount(it, null) }
    return when {
        least == null -> stringResource(onlyTo, most.orEmpty())
        most == null -> stringResource(onlyFrom, least)
        else -> stringResource(range, least, most)
    }
}

/**
 * The bottom of a search: the filter buttons and, while one is open, its panel, which scrolls when it is too high.
 * [years] are those the date panel can show. [captureBar] stands below while no panel is open; the keyboard covers it.
 */
@Composable
fun SearchDock(
    search: Search,
    years: List<Int>,
    screenHeight: Dp,
    onChange: ((Search) -> Search) -> Unit,
    captureBar: @Composable () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val panel = search.panel
    Dock(
        screenHeight = screenHeight,
        // The total's fields may need all the height above the keyboard.
        maxPart = if (panel == SearchPanel.TOTAL) 1f else DOCK_MAX_PART,
        atBottom = panel != null,
    ) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (filter in SearchPanel.entries) {
                FilterButton(
                    filter = filter,
                    value = when (filter) {
                        SearchPanel.DATE -> search.date?.let { dateLabel(it) }
                        SearchPanel.TOTAL -> search.total?.let { totalLabel(it) }
                    },
                    isOpen = panel == filter,
                    onClick = {
                        // The total's own field takes the keyboard over.
                        if (filter == SearchPanel.DATE || panel == filter) focusManager.clearFocus()
                        onChange { it.toggled(filter, LocalDate.now().year) }
                    },
                    onRemove = { onChange { it.without(filter) } },
                )
            }
        }
        if (panel != null) {
            // Not kept from one panel to the other.
            key(panel) {
                val scroll = rememberScrollState()
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .tapGuard()
                        .scrollEdgeFades(scroll, ReceiptVaultTheme.colors.surface, FADE)
                        .verticalScroll(scroll)
                        .testTag(SearchTestTags.panel(panel))
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                ) {
                    when (panel) {
                        SearchPanel.DATE -> DatePanel(search, years, onChange)
                        SearchPanel.TOTAL -> TotalPanel(search, onChange)
                    }
                }
            }
        }
    }
    if (panel == null) CoveredByKeyboard(captureBar)
}

/** [content] at the bottom of the screen; the keyboard slides over it. */
@Composable
private fun CoveredByKeyboard(content: @Composable () -> Unit) {
    val keyboard = WindowInsets.ime
    Layout(content, Modifier.fillMaxWidth().background(ReceiptVaultTheme.colors.surface)) { measurables, constraints ->
        val bar = measurables.single().measure(constraints.copy(minHeight = 0))
        val covered = keyboard.getBottom(this)
        layout(bar.width, maxOf(bar.height, covered)) {
            // Not there for TalkBack either once it is covered.
            if (covered < bar.height) bar.placeRelative(0, 0)
        }
    }
}

/** "Date" or "Total", or the chosen [value] with "✕"; an arrow says whether the panel [isOpen]. */
@Composable
private fun FilterButton(filter: SearchPanel, value: String?, isOpen: Boolean, onClick: () -> Unit, onRemove: () -> Unit) {
    val colors = ReceiptVaultTheme.colors
    val name = stringResource(if (filter == SearchPanel.DATE) R.string.search_date else R.string.search_total)
    val description = if (value == null) name else stringResource(R.string.search_filter_description, name, value)
    val hasRemove = value != null && !isOpen
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(ReceiptVaultShapes.button)
            .background(if (value != null) colors.accentWash else colors.surface)
            .then(
                when {
                    isOpen -> Modifier.border(2.dp, colors.accent, ReceiptVaultShapes.button)
                    value == null -> Modifier.border(1.dp, colors.fadedInk, ReceiptVaultShapes.button)
                    else -> Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = description
                    val toggle = {
                        onClick()
                        true
                    }
                    if (isOpen) collapse(action = toggle) else expand(action = toggle)
                }
                .testTag(SearchTestTags.filter(filter))
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = if (hasRemove) 0.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(value ?: name, style = ReceiptVaultTheme.type.button, color = colors.ink, maxLines = 1, softWrap = false)
            if (!hasRemove) {
                Icon(
                    painterResource(R.drawable.ic_chevron),
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(SMALL_ICON).rotate(if (isOpen) 180f else 0f),
                )
            }
        }
        if (hasRemove) {
            AppIconButton(
                icon = R.drawable.ic_close,
                contentDescription = stringResource(R.string.search_filter_remove, value),
                onClick = onRemove,
                modifier = Modifier.testTag(SearchTestTags.removeFilter(filter)),
                iconModifier = Modifier.size(SMALL_ICON),
            )
        }
    }
}

/** The size of the icons beside the filters' names. */
private val SMALL_ICON = 18.dp

/**
 * One year's months, the whole year, and the arrows to the other years with receipts, placed as in the editor's calendar.
 * Where it does not fit beside the year, "All of 2026" stands below it.
 */
@Composable
private fun DatePanel(search: Search, years: List<Int>, onChange: ((Search) -> Search) -> Unit) {
    val year = search.shownYear ?: LocalDate.now().year
    val wholeYear = DateFilter(year)
    val allOfYear = @Composable { modifier: Modifier ->
        FilterChoice(
            text = stringResource(R.string.search_all_of_year, yearLabel(year)),
            isChosen = search.date == wholeYear,
            onClick = { onChange { it.dateToggled(wholeYear) } },
            modifier = modifier.testTag(SearchTestTags.WHOLE_YEAR),
        )
    }
    BoxWithConstraints {
        val isOneRow = maxWidth >= YEAR_ROW_SPACES + YEAR_ROW_TEXTS * LocalDensity.current.fontScale
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = yearLabel(year),
                    style = ReceiptVaultTheme.type.dialogTitle,
                    color = ReceiptVaultTheme.colors.ink,
                    modifier = Modifier
                        .padding(start = 12.dp, end = 16.dp)
                        .testTag(SearchTestTags.SHOWN_YEAR),
                )
                Box(Modifier.weight(1f).padding(end = 8.dp)) { if (isOneRow) allOfYear(Modifier) }
                YearArrow(isNext = false, years.lastOrNull { it < year }, onChange)
                YearArrow(isNext = true, years.firstOrNull { it > year }, onChange)
            }
            if (!isOneRow) allOfYear(Modifier.padding(top = 8.dp).fillMaxWidth())
        }
    }
    // Where not all of it fits, the panel opens at the chosen month, clear of the fades at its edges.
    val chosenMonth = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val locale = LocalLocale.current.platformLocale
    LaunchedEffect(Unit) {
        chosenMonth.bringIntoView(with(density) { Rect(0f, -FADE.toPx(), 1f, (ReceiptVaultSpacing.touchTarget + FADE).toPx()) })
    }
    for (row in Month.entries.chunked(if (isLargeFont()) 3 else 4)) {
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (month in row) {
                val filter = DateFilter(year, month.value)
                val isChosen = search.date == filter
                FilterChoice(
                    text = month.getDisplayName(MonthStyle.SHORT_STANDALONE, locale),
                    isChosen = isChosen,
                    onClick = { onChange { it.dateToggled(filter) } },
                    modifier = Modifier
                        .weight(1f)
                        .then(if (isChosen) Modifier.bringIntoViewRequester(chosenMonth) else Modifier)
                        .testTag(SearchTestTags.month(month.value)),
                )
            }
        }
    }
}

/** What the year, "All of 2026" and the arrows need on one row: their spaces and icons, and their texts at the normal font size. */
private val YEAR_ROW_SPACES = 172.dp
private val YEAR_ROW_TEXTS = 114.dp

/** A month or the whole year. */
@Composable
private fun FilterChoice(text: String, isChosen: Boolean, onClick: () -> Unit, modifier: Modifier) {
    AppButton(
        text = text,
        onClick = onClick,
        style = if (isChosen) AppButtonStyle.Accent else AppButtonStyle.Tonal,
        modifier = modifier.semantics { selected = isChosen },
    )
}

/** The height of the panel's [scrollEdgeFades]. */
private val FADE = 32.dp

/** To [target], the nearest year with a receipt on that side; off without one. */
@Composable
private fun YearArrow(isNext: Boolean, target: Int?, onChange: ((Search) -> Search) -> Unit) {
    val pointsRight = isNext == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    AppIconButton(
        icon = R.drawable.ic_chevron,
        contentDescription = stringResource(if (isNext) R.string.search_next_year else R.string.search_previous_year),
        onClick = { onChange { it.copy(shownYear = target) } },
        enabled = target != null,
        modifier = Modifier.testTag(if (isNext) SearchTestTags.NEXT_YEAR else SearchTestTags.PREVIOUS_YEAR),
        iconModifier = Modifier.rotate(if (pointsRight) -90f else 90f),
    )
}

/** "From" and "To", side by side or, where that leaves too little room for an amount, on two lines; it opens with the keyboard on "From". */
@Composable
private fun TotalPanel(search: Search, onChange: ((Search) -> Search) -> Unit) {
    val from = remember { FocusRequester() }
    val to = remember { FocusRequester() }
    LaunchedEffect(Unit) { from.requestFocus() }
    val fromLabel = stringResource(R.string.search_from)
    val toLabel = stringResource(R.string.search_to)
    val fromField: @Composable RowScope.(labelModifier: Modifier) -> Unit = { labelModifier ->
        AmountField(
            label = fromLabel,
            text = search.from,
            fieldTag = SearchTestTags.FROM,
            focusRequester = from,
            imeAction = ImeAction.Next,
            onNext = to::requestFocus,
            onChange = { text -> onChange { it.copy(from = text) } },
            labelModifier = labelModifier,
        )
    }
    val toField: @Composable RowScope.(labelModifier: Modifier) -> Unit = { labelModifier ->
        AmountField(
            label = toLabel,
            text = search.to,
            fieldTag = SearchTestTags.TO,
            focusRequester = to,
            imeAction = ImeAction.Done,
            onNext = {},
            onChange = { text -> onChange { it.copy(to = text) } },
            labelModifier = labelModifier,
        )
    }
    val density = LocalDensity.current
    BoxWithConstraints {
        if (maxWidth >= ONE_LINE_WIDTH * density.fontScale) {
            AmountRow {
                fromField(Modifier)
                toField(Modifier.padding(start = 4.dp))
            }
        } else {
            // The fields start at the same place.
            val measurer = rememberTextMeasurer()
            val style = ReceiptVaultTheme.type.body
            val labelWidth = with(density) { listOf(fromLabel, toLabel).maxOf { measurer.measure(it, style).size.width }.toDp() }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AmountRow { fromField(Modifier.width(labelWidth)) }
                AmountRow { toField(Modifier.width(labelWidth)) }
            }
        }
    }
}

/** What "From" and "To" need side by side at the normal font size: a little less than the narrowest phone has. */
private val ONE_LINE_WIDTH = 290.dp

@Composable
private fun AmountRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun RowScope.AmountField(
    label: String,
    text: String,
    fieldTag: String,
    focusRequester: FocusRequester,
    imeAction: ImeAction,
    onNext: () -> Unit,
    onChange: (String) -> Unit,
    labelModifier: Modifier,
) {
    Text(
        text = label,
        style = ReceiptVaultTheme.type.body,
        color = ReceiptVaultTheme.colors.fadedInk,
        maxLines = 1,
        softWrap = false,
        // The field says it.
        modifier = labelModifier.clearAndSetSemantics {},
    )
    InputField(
        text = text,
        onChange = { if (Search.takesAmount(it)) onChange(it) },
        label = label,
        fieldTag = fieldTag,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
        keyboardActions = KeyboardActions(onNext = { onNext() }),
        focusRequester = focusRequester,
        modifier = Modifier.weight(1f),
    )
}

/** "Found in the text", above those results. */
@Composable
fun InTextHeader(modifier: Modifier = Modifier) {
    ListHeaderText(
        AnnotatedString(stringResource(R.string.search_in_text)),
        modifier
            .semantics { heading() }
            .testTag(SearchTestTags.IN_TEXT),
    )
}

/** "No receipts found", with how many are not read yet or a tip for words alone, and a button that removes the filters. */
@Composable
fun NothingFound(item: HomeListItem.NothingFound, onRemoveFilters: () -> Unit) {
    ListMessage(
        title = stringResource(R.string.search_nothing),
        titleTag = SearchTestTags.NOTHING,
        hint = when {
            item.unreadCount > 0 -> pluralStringResource(R.plurals.search_nothing_unread, item.unreadCount, item.unreadCount)
            item.hasWords && item.filterCount == 0 -> stringResource(R.string.search_nothing_words)
            else -> null
        },
        hintTag = SearchTestTags.NOTHING_HINT,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 32.dp, bottom = 24.dp),
    ) {
        if (item.filterCount > 0) {
            AppButton(
                text = pluralStringResource(R.plurals.search_remove_filters, item.filterCount),
                onClick = onRemoveFilters,
                style = AppButtonStyle.Tonal,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .testTag(SearchTestTags.REMOVE_FILTERS),
            )
        }
    }
}

/**
 * [marked] in at most [maxLines] lines, with its words in bold. When the first of them would be cut off, the text starts
 * shortly before it, or with it when even that is too far.
 */
@Composable
fun MarkedLine(marked: MarkedText, style: TextStyle, color: Color, maxLines: Int, modifier: Modifier = Modifier) {
    var start by remember(marked.text, marked.marks) { mutableIntStateOf(0) }
    val shown = remember(marked.text, marked.marks, start) {
        buildAnnotatedString {
            if (start > 0) append("…")
            append(marked.text, start, marked.text.length)
            val shift = length - marked.text.length
            for (mark in marked.marks) {
                if (mark.first >= start) addStyle(SpanStyle(fontWeight = FontWeight.Bold), mark.first + shift, mark.last + 1 + shift)
            }
        }
    }
    Text(
        text = shown,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            val first = marked.marks.firstOrNull()
            val shift = shown.length - marked.text.length
            if (first != null && layout.hasVisualOverflow &&
                first.last + shift >= layout.getLineEnd(layout.lineCount - 1, visibleEnd = true)
            ) {
                val before = startBefore(marked.text, first.first)
                start = if (start < before) before else first.first
            }
        },
        modifier = modifier,
    )
}

/** Where [text] starts to show what stands [at] a place: at a word, or without a space near, as in Chinese, anywhere. */
private fun startBefore(text: String, at: Int): Int {
    val lead = (at - LEAD).coerceAtLeast(0)
    val word = text.lastIndexOf(' ', lead) + 1
    return if (lead - word <= LEAD) word else if (text[lead].isLowSurrogate()) lead + 1 else lead
}

/** About how many characters stand before a word that would be cut off. */
private const val LEAD = 10
