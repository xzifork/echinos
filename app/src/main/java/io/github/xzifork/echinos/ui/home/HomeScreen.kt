package io.github.xzifork.echinos.ui.home

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.ui.ReceiptRow
import io.github.xzifork.echinos.ui.components.AppBar
import io.github.xzifork.echinos.ui.components.AppButton
import io.github.xzifork.echinos.ui.components.AppButtonSize
import io.github.xzifork.echinos.ui.components.AppButtonStyle
import io.github.xzifork.echinos.ui.components.AppIconButton
import io.github.xzifork.echinos.ui.components.AppSnackbarHost
import io.github.xzifork.echinos.ui.components.CaptureBar
import io.github.xzifork.echinos.ui.components.CaptureBarTestTags
import io.github.xzifork.echinos.ui.components.ListMessage
import io.github.xzifork.echinos.ui.components.LocalScreenInert
import io.github.xzifork.echinos.ui.components.ReceiptValueTestTags
import io.github.xzifork.echinos.ui.components.isLargeFont
import io.github.xzifork.echinos.ui.theme.EchinosShapes
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.time.ZoneId
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter

object HomeTestTags {
    const val SCAN_FAB = CaptureBarTestTags.SCAN
    const val IMPORT = CaptureBarTestTags.IMPORT
    const val SAVING = CaptureBarTestTags.SAVING
    /** The app bar's ⋮ button, and its menu with Export, Import and Trash. */
    const val MORE = "home_more"
    const val MENU = "home_menu"
    const val MENU_EXPORT = "home_menu_export"
    const val MENU_IMPORT = "home_menu_import"
    const val MENU_TRASH = "home_menu_trash"
    const val IMPORT_CHOICE = "home_import_choice"
    const val IMPORT_COMBINE = "home_import_combine"
    const val IMPORT_SEPARATELY = "home_import_separately"
    const val IMPORT_CANCEL = "home_import_cancel"
    const val EMPTY = "home_empty"
    const val EMPTY_HINT = "home_empty_hint"
    const val LIST = "home_list"
    const val MONTH_HEADER = "home_month_header"
    const val RECEIPT_ROW = "home_receipt_row"
    const val DAY_STUB = "home_day_stub"
    const val RECEIPT_THUMBNAIL = "home_receipt_thumbnail"
    const val RECEIPT_NOTE = "home_receipt_note"
    const val RECEIPT_NEW = ReceiptValueTestTags.NEW
    const val READING_NOTICE = "home_reading_notice"
    const val READING_UPDATE = "home_reading_update"
    const val SCAN_HINT = "home_scan_hint"
    const val SCAN_HINT_OK = "home_scan_hint_ok"
    const val SCAN_HINT_NOT_NOW = "home_scan_hint_not_now"
    const val SCANNER_UNAVAILABLE = "home_scanner_unavailable"
    const val PICKER_UNAVAILABLE = "home_picker_unavailable"
}

/** What the list screen's events do; see [HomeViewModel]. */
class HomeActions(
    val onReceiptClick: (receiptId: Long) -> Unit,
    /** The receipts now in view in the list, or in what a search found, from top to bottom. */
    val onReceiptsShown: (receiptIds: List<Long>) -> Unit,
    /** The list has scrolled to [HomeUiState.scrollToReceiptUuid]. */
    val onScrolledToReceipt: (uuid: String) -> Unit,
    val onUpdatePlayServicesClick: () -> Unit,
    val onBlockingProblemOk: () -> Unit,
    val capture: CaptureActions,
    val menu: HomeMenuActions,
    val search: SearchActions,
)

/** The capture bar, the scan hint and the question after picking several photos. */
class CaptureActions(
    val onScanClick: () -> Unit,
    val onImportClick: () -> Unit,
    val onScanHintConfirm: () -> Unit,
    val onScanHintDismiss: () -> Unit,
    val onCombine: () -> Unit,
    val onImportSeparately: () -> Unit,
    val onImportChoiceDismiss: () -> Unit,
)

class HomeMenuActions(
    val onExportClick: () -> Unit,
    val onImportClick: () -> Unit,
    val onTrashClick: () -> Unit,
)

class SearchActions(
    val onOpen: () -> Unit,
    val onChange: ((Search) -> Search) -> Unit,
    val onClose: () -> Unit,
)

/**
 * The list: the search field, or the app's name while there are no receipts, with one ⋮ button whose menu has Export,
 * Import and Trash; the receipts (none in the trash) under sticky headers, "Last added" and the months, with day stubs
 * ([ReceiptList]); the capture bar at the bottom (Photos, Scan, the saving line) and short messages just above it.
 * Tapping a row opens the receipt. During a [search] the results take the list's place, and the filters stand above the
 * capture bar. Stateless apart from whether the menu is open and where the lists are scrolled to (saveable); all events
 * go to [actions].
 *
 * @param search the open search, or null; [searchResults] is what it, or the search just before the last letter, found.
 * @param backupEnabled false while a receipt is being saved or an export or import job is not idle (running or
 *   its result is showing): the menu's Export and Import are off.
 * @param initialMenuOpen whether the ⋮ menu starts open (it is saveable state); used by screenshots.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    search: Search? = null,
    searchResults: SearchResults? = null,
    backupEnabled: Boolean = true,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    listState: LazyListState = rememberLazyListState(),
    initialMenuOpen: Boolean = false,
) {
    val items = state.listItems
    var menuOpen by rememberSaveable { mutableStateOf(initialMenuOpen) }
    val colors = EchinosTheme.colors
    var headerHeight by remember { mutableIntStateOf(0) }
    StayInPlaceWhenReceiptsMove(items, listState)
    val openSearch = search.takeUnless { items.isNullOrEmpty() }
    val isSearching = openSearch != null
    ScrollToReceipt(state.scrollToReceiptUuid.takeUnless { isSearching }, items, listState, headerHeight, actions.onScrolledToReceipt)
    // What the search found, once there is something to search for.
    val isFinding = openSearch?.isEmpty == false
    val results = searchResults.takeIf { isFinding }
    val foundItems = results?.items
    val focusManager = LocalFocusManager.current
    val resultsState = rememberLazyListState()
    StartAtTopWhenSearchChanges(search, results, resultsState)
    // Only once the user opened the search, not when the field comes back.
    var wantsKeyboard by remember { mutableStateOf(false) }
    if (openSearch != null) {
        BackHandler(enabled = !LocalScreenInert.current) {
            if (openSearch.panel != null) actions.search.onChange(Search::panelClosed) else actions.search.onClose()
        }
        LeaveKeyboardAndPanel(openSearch, listOf(listState, resultsState), actions.search.onChange)
    }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        val screenHeight = maxHeight
        Column(Modifier.fillMaxSize()) {
            val more: @Composable RowScope.() -> Unit = {
                MoreMenu(
                    open = menuOpen,
                    onOpenChange = { menuOpen = it },
                    backupEnabled = backupEnabled,
                    actions = actions.menu,
                )
            }
            when {
                openSearch != null -> SearchBar(
                    search = openSearch,
                    wantsKeyboard = wantsKeyboard,
                    onKeyboardOpened = { wantsKeyboard = false },
                    onChange = actions.search.onChange,
                    onClose = actions.search.onClose,
                )
                items.isNullOrEmpty() -> AppBar(title = stringResource(R.string.home_title).takeIf { items != null }, actions = more)
                else -> SearchOpener(
                    onClick = {
                        wantsKeyboard = true
                        actions.search.onOpen()
                    },
                    actions = more,
                )
            }
            // Above the keyboard of a small phone the filters need the notice's room, too.
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds(),
            ) {
                if (state.readingNotice != null && !items.isNullOrEmpty()) {
                    ReadingNotice(state.readingNotice, actions.onUpdatePlayServicesClick)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                ) {
                    when {
                        items == null -> Unit
                        items.isEmpty() -> ListMessage(
                            title = stringResource(R.string.home_empty),
                            titleTag = HomeTestTags.EMPTY,
                            hint = stringResource(R.string.home_empty_hint),
                            hintTag = HomeTestTags.EMPTY_HINT,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        // After a killed process: the whole list would pass for the results.
                        isFinding && results == null -> Unit
                        else -> ReceiptList(
                            items = foundItems ?: items,
                            listState = if (foundItems == null) listState else resultsState,
                            onReceiptClick = { id ->
                                focusManager.clearFocus()
                                actions.onReceiptClick(id)
                            },
                            onReceiptsShown = actions.onReceiptsShown,
                            onHeaderMeasured = { headerHeight = it },
                            onSearchChange = actions.search.onChange,
                        )
                    }
                    AppSnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
                }
            }
            val captureBar = @Composable {
                CaptureBar(state.isSaving, onImportClick = actions.capture.onImportClick, onScanClick = actions.capture.onScanClick)
            }
            if (openSearch == null) {
                captureBar()
            } else {
                SearchDock(openSearch, searchResults?.years.orEmpty(), screenHeight, actions.search.onChange, captureBar)
            }
        }
    }

    HomeDialogs(state, actions)
}

/** A new search shows its first results; the same one stays where it is, also after a receipt was opened from it. */
@Composable
private fun StartAtTopWhenSearchChanges(search: Search?, results: SearchResults?, listState: LazyListState) {
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    if (search?.isEmpty != false) {
        SideEffect { shown = null }
    } else if (results != null && results.criteria != shown) {
        SideEffect {
            shown = results.criteria
            listState.requestScrollToItem(0)
        }
    }
}

/**
 * Scrolling a list closes the keyboard and the panel. When the keyboard goes, its field loses the focus and the total's
 * panel, which is made of such fields, closes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeaveKeyboardAndPanel(search: Search, lists: List<LazyListState>, onChange: ((Search) -> Search) -> Unit) {
    val focusManager = LocalFocusManager.current
    val currentOnChange by rememberUpdatedState(onChange)
    LaunchedEffect(lists) {
        // Only a scroll that starts now, not one that still runs out when the search opens.
        snapshotFlow { lists.any { it.isScrollInProgress } }.drop(1).filter { it }.collect {
            focusManager.clearFocus()
            currentOnChange(Search::panelClosed)
        }
    }
    val hasKeyboard = WindowInsets.isImeVisible
    var hadKeyboard by remember { mutableStateOf(false) }
    val isTotalOpen by rememberUpdatedState(search.panel == SearchPanel.TOTAL)
    LaunchedEffect(hasKeyboard) {
        if (hadKeyboard && !hasKeyboard) {
            focusManager.clearFocus()
            if (isTotalOpen) currentOnChange(Search::panelClosed)
        }
        hadKeyboard = hasKeyboard
    }
}

/** The card above the list: why receipts are not read yet, and "Update" when Google Play services are too old. */
@Composable
private fun ReadingNotice(reading: ReadingState, onUpdateClick: () -> Unit) {
    val colors = EchinosTheme.colors
    val outdated = reading == ReadingState.PLAY_SERVICES_OUTDATED
    val update = @Composable {
        AppButton(
            text = stringResource(R.string.reading_update),
            onClick = onUpdateClick,
            style = AppButtonStyle.Tonal,
            size = AppButtonSize.Small,
            modifier = Modifier.testTag(HomeTestTags.READING_UPDATE),
        )
    }
    val beside = !isLargeFont()
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .background(colors.surface, EchinosShapes.card)
            .testTag(HomeTestTags.READING_NOTICE)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = colors.ink)
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(if (outdated) R.string.reading_update_title else R.string.reading_internet_title),
                style = EchinosTheme.type.body.copy(fontWeight = FontWeight.Bold),
                color = colors.ink,
            )
            Text(
                text = stringResource(if (outdated) R.string.reading_update_message else R.string.reading_internet_message),
                style = EchinosTheme.type.meta,
                color = colors.fadedInk,
            )
            if (outdated && !beside) update()
        }
        if (outdated && beside) update()
    }
}

/**
 * The ⋮ button (TalkBack "More options") and its menu: Export, Import and Trash. Each entry closes the menu first.
 * Export and Import are off while [backupEnabled] is false. The menu is a separate window, so it is
 * not shown on a screen that no longer takes input ([LocalScreenInert]).
 */
@Composable
private fun MoreMenu(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    backupEnabled: Boolean,
    actions: HomeMenuActions,
) {
    Box {
        AppIconButton(
            icon = R.drawable.ic_more,
            contentDescription = stringResource(R.string.home_more_options),
            onClick = { onOpenChange(true) },
            modifier = Modifier.testTag(HomeTestTags.MORE),
        )
        DropdownMenu(
            expanded = open && !LocalScreenInert.current,
            onDismissRequest = { onOpenChange(false) },
            shape = EchinosShapes.card,
            containerColor = EchinosTheme.colors.surface,
            modifier = Modifier.testTag(HomeTestTags.MENU),
        ) {
            MoreMenuItem(R.drawable.ic_up, R.string.home_menu_export, HomeTestTags.MENU_EXPORT, enabled = backupEnabled) {
                onOpenChange(false)
                actions.onExportClick()
            }
            MoreMenuItem(R.drawable.ic_down, R.string.home_menu_import, HomeTestTags.MENU_IMPORT, enabled = backupEnabled) {
                onOpenChange(false)
                actions.onImportClick()
            }
            MoreMenuItem(R.drawable.ic_trash, R.string.home_menu_trash, HomeTestTags.MENU_TRASH) {
                onOpenChange(false)
                actions.onTrashClick()
            }
        }
    }
}

@Composable
private fun MoreMenuItem(
    @DrawableRes icon: Int,
    @StringRes text: Int,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = EchinosTheme.colors
    DropdownMenuItem(
        text = { Text(stringResource(text), style = EchinosTheme.type.body) },
        onClick = onClick,
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = enabled,
        colors = MenuDefaults.itemColors(
            textColor = colors.ink,
            leadingIconColor = colors.ink,
            disabledTextColor = colors.disabled,
            disabledLeadingIconColor = colors.disabled,
        ),
        modifier = Modifier.testTag(tag),
    )
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    val rows = listOf(
        ReceiptRow(id = 2, uuid = "b", addedAtMillis = 1_795_000_000_000, pageCount = 1, thumbnail = null, note = "Note", isNew = true),
        ReceiptRow(id = 1, uuid = "a", addedAtMillis = 1_794_900_000_000, pageCount = 3, thumbnail = null),
    )
    EchinosTheme {
        HomeScreen(
            state = HomeUiState(listItems = receiptListItems(rows, emptyList(), ZoneId.systemDefault()), isSaving = true),
            actions = HomeActions(
                onReceiptClick = {},
                onReceiptsShown = {},
                onScrolledToReceipt = {},
                onUpdatePlayServicesClick = {},
                onBlockingProblemOk = {},
                capture = CaptureActions({}, {}, {}, {}, {}, {}, {}),
                menu = HomeMenuActions({}, {}, {}),
                search = SearchActions({}, {}, {}),
            ),
        )
    }
}
