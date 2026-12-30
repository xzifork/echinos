package io.github.xzifork.echinos.ui.home

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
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
import io.github.xzifork.echinos.data.update.UpdateState
import io.github.xzifork.echinos.data.update.UpdateStatus
import io.github.xzifork.echinos.ui.ReceiptRow
import io.github.xzifork.echinos.ui.components.AppBar
import io.github.xzifork.echinos.ui.components.AppButton
import io.github.xzifork.echinos.ui.components.AppButtonSize
import io.github.xzifork.echinos.ui.components.AppButtonStyle
import io.github.xzifork.echinos.ui.components.AppIconButton
import io.github.xzifork.echinos.ui.components.AppSnackbarHost
import io.github.xzifork.echinos.ui.components.CaptureBar
import io.github.xzifork.echinos.ui.components.CaptureBarTestTags
import io.github.xzifork.echinos.ui.components.ListCard
import io.github.xzifork.echinos.ui.components.ListMessage
import io.github.xzifork.echinos.ui.components.LocalScreenInert
import io.github.xzifork.echinos.ui.components.ReceiptValueTestTags
import io.github.xzifork.echinos.ui.components.tapGuard
import io.github.xzifork.echinos.ui.theme.EchinosShapes
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import io.github.xzifork.echinos.ui.update.UpdateActions
import io.github.xzifork.echinos.ui.update.UpdateCard
import io.github.xzifork.echinos.ui.update.cardKind
import io.github.xzifork.echinos.ui.update.isButtonEnabled
import io.github.xzifork.echinos.ui.update.releaseSize
import io.github.xzifork.echinos.ui.update.updateProgress
import io.github.xzifork.echinos.ui.update.updateTitle
import java.time.ZoneId
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter

object HomeTestTags {
    const val SCAN_FAB = CaptureBarTestTags.SCAN
    const val IMPORT = CaptureBarTestTags.IMPORT
    const val SAVING = CaptureBarTestTags.SAVING
    /** The app bar's ⋮ button, its dot, and its menu with Export, Import, Trash and the update. */
    const val MORE = "home_more"
    const val UPDATE_DOT = "home_update_dot"
    const val MENU = "home_menu"
    const val MENU_EXPORT = "home_menu_export"
    const val MENU_IMPORT = "home_menu_import"
    const val MENU_TRASH = "home_menu_trash"
    const val MENU_UPDATE = "home_menu_update"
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
    val update: UpdateActions,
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
 * Import, Trash and the app's update; the cards about reading and about the update; the receipts (none in the trash)
 * under sticky headers, "Last added" and the months, with day stubs ([ReceiptList]); the capture bar at the bottom
 * (Photos, Scan, the saving line) and short messages just above it.
 * Tapping a row opens the receipt. During a [search] the results take the list's place, and the filters stand above the
 * capture bar. Stateless apart from whether the menu is open and where the lists are scrolled to (saveable); all events
 * go to [actions].
 *
 * @param search the open search, or null; [searchResults] is what it, or the search just before the last letter, found.
 * @param backupEnabled false while a receipt is being saved or an export or import job is not idle (running or
 *   its result is showing): the menu's Export and Import are off.
 * @param update null where nothing updates the app: neither card nor menu entry.
 * @param canInstall false while a receipt is being saved or an export or import runs: "Install" is off.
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
    update: UpdateState? = UpdateState(),
    canInstall: Boolean = true,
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
    val readingNotice = state.readingNotice.takeUnless { items.isNullOrEmpty() }
    // During a search the results need the room. An update the user has not asked for waits behind the other card.
    val showsUpdateCard = update?.showsCard == true && items != null && !isSearching &&
        (readingNotice == null || update.isCardAskedFor || update.status !is UpdateStatus.Available)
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
                    update = update,
                    canInstall = canInstall,
                    showsDot = update?.isUnseen == true && !showsUpdateCard,
                    actions = actions.menu,
                    updateActions = actions.update,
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
                    .clipToBounds()
                    // The card changes in place and moves the list: a tap meant for what was there does nothing.
                    .tapGuard(guardOnAppear = false, guardOnChange = if (showsUpdateCard) cardKind(update.status) else null),
            ) {
                if (showsUpdateCard) UpdateCard(update, canInstall, actions.update)
                if (readingNotice != null) ReadingNotice(readingNotice, actions.onUpdatePlayServicesClick)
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
    val outdated = reading == ReadingState.PLAY_SERVICES_OUTDATED
    ListCard(
        icon = R.drawable.ic_info,
        title = stringResource(if (outdated) R.string.reading_update_title else R.string.reading_internet_title),
        message = stringResource(if (outdated) R.string.reading_update_message else R.string.reading_internet_message),
        modifier = Modifier.testTag(HomeTestTags.READING_NOTICE),
        button = if (outdated) {
            {
                AppButton(
                    text = stringResource(R.string.reading_update),
                    onClick = onUpdateClick,
                    style = AppButtonStyle.Tonal,
                    size = AppButtonSize.Small,
                    modifier = Modifier.testTag(HomeTestTags.READING_UPDATE),
                )
            }
        } else {
            null
        },
    )
}

/**
 * The ⋮ button (TalkBack "More options") and its menu: Export, Import, Trash and the update. Each entry closes the menu
 * first. Export and Import are off while [backupEnabled] is false. [showsDot]: an update the user has not seen yet. The
 * menu is a separate window, so it is not shown on a screen that no longer takes input ([LocalScreenInert]).
 */
@Composable
private fun MoreMenu(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    backupEnabled: Boolean,
    update: UpdateState?,
    canInstall: Boolean,
    showsDot: Boolean,
    actions: HomeMenuActions,
    updateActions: UpdateActions,
) {
    val colors = EchinosTheme.colors
    Box {
        AppIconButton(
            icon = R.drawable.ic_more,
            contentDescription = stringResource(if (showsDot) R.string.update_more_options else R.string.home_more_options),
            onClick = {
                onOpenChange(true)
                updateActions.onMenuOpened()
            },
            modifier = Modifier.testTag(HomeTestTags.MORE),
        )
        if (showsDot) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .offset(x = 9.dp, y = (-8).dp)
                    .size(10.dp)
                    .background(colors.accent, CircleShape)
                    .testTag(HomeTestTags.UPDATE_DOT),
            )
        }
        DropdownMenu(
            expanded = open && !LocalScreenInert.current,
            onDismissRequest = { onOpenChange(false) },
            shape = EchinosShapes.card,
            containerColor = colors.surface,
            modifier = Modifier.testTag(HomeTestTags.MENU),
        ) {
            MoreMenuItem(R.drawable.ic_up, stringResource(R.string.home_menu_export), HomeTestTags.MENU_EXPORT, enabled = backupEnabled) {
                onOpenChange(false)
                actions.onExportClick()
            }
            MoreMenuItem(R.drawable.ic_down, stringResource(R.string.home_menu_import), HomeTestTags.MENU_IMPORT, enabled = backupEnabled) {
                onOpenChange(false)
                actions.onImportClick()
            }
            MoreMenuItem(R.drawable.ic_trash, stringResource(R.string.home_menu_trash), HomeTestTags.MENU_TRASH) {
                onOpenChange(false)
                actions.onTrashClick()
            }
            if (update == null) return@DropdownMenu
            val status = update.status
            val version = status.release?.version.orEmpty()
            val (text, detail) = when (status) {
                UpdateStatus.None -> stringResource(R.string.update_check) to null
                is UpdateStatus.Available, is UpdateStatus.Failed -> stringResource(R.string.update_update) to
                    status.release?.let { stringResource(R.string.update_version_short, version, releaseSize(it)) }
                is UpdateStatus.Downloading -> updateTitle(status).orEmpty() to updateProgress(status)
                is UpdateStatus.Ready, is UpdateStatus.NotUpdated -> stringResource(R.string.update_install_menu) to version
            }
            MoreMenuItem(
                icon = R.drawable.ic_update,
                text = text,
                tag = HomeTestTags.MENU_UPDATE,
                enabled = status !is UpdateStatus.Downloading && update.isButtonEnabled(canInstall),
                detail = detail,
                accented = status != UpdateStatus.None,
                // Off, but there to be read.
                disabledTextColor = if (status is UpdateStatus.Downloading) colors.fadedInk else colors.disabled,
            ) {
                onOpenChange(false)
                when (status) {
                    UpdateStatus.None -> updateActions.onCheck()
                    is UpdateStatus.Ready, is UpdateStatus.NotUpdated -> updateActions.onInstall()
                    else -> updateActions.onUpdate()
                }
            }
        }
    }
}

/** One entry of the menu, with an optional second line ([detail]); [accented] for the update that waits. */
@Composable
private fun MoreMenuItem(
    @DrawableRes icon: Int,
    text: String,
    tag: String,
    enabled: Boolean = true,
    detail: String? = null,
    accented: Boolean = false,
    disabledTextColor: Color = EchinosTheme.colors.disabled,
    onClick: () -> Unit,
) {
    val colors = EchinosTheme.colors
    val color = if (accented) colors.accent else colors.ink
    DropdownMenuItem(
        text = {
            Column {
                val style = EchinosTheme.type.body
                Text(text, style = if (accented && enabled) style.copy(fontWeight = FontWeight.Bold) else style)
                if (detail != null) {
                    Text(detail, style = EchinosTheme.type.meta, color = if (enabled) colors.fadedInk else disabledTextColor)
                }
            }
        },
        onClick = onClick,
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = enabled,
        colors = MenuDefaults.itemColors(
            textColor = color,
            leadingIconColor = color,
            disabledTextColor = disabledTextColor,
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
                update = UpdateActions({}, {}, {}, {}, {}, {}),
            ),
        )
    }
}
