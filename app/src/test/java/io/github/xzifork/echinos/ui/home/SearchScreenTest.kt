package io.github.xzifork.echinos.ui.home

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.testutil.ScreenshotSamples
import io.github.xzifork.echinos.testutil.applyInsets
import io.github.xzifork.echinos.testutil.homeActions
import io.github.xzifork.echinos.ui.components.AppBarTestTags
import io.github.xzifork.echinos.ui.components.CaptureBarTestTags
import io.github.xzifork.echinos.ui.dayAdded
import io.github.xzifork.echinos.ui.fullDay
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the search does on the screen; [SearchIndexTest] checks what it finds. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class SearchScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var search by mutableStateOf<Search?>(null)
    private var isListLoaded by mutableStateOf(true)
    private var hasResults by mutableStateOf(true)
    private var rows by mutableStateOf(ScreenshotSamples.searchRows)
    private var scrollTarget by mutableStateOf<String?>(null)
    private val listState = LazyListState()
    private val opened = mutableListOf<Long>()

    @Before
    fun setUp() = composeRule.activity.enableEdgeToEdge()

    @Composable
    private fun Home() = EchinosTheme {
        HomeScreen(
            state = HomeUiState(
                listItems = if (isListLoaded) receiptListItems(rows, emptyList(), ZoneId.of("America/Los_Angeles")) else null,
                readingNotice = ReadingState.PLAY_SERVICES_OUTDATED,
                scrollToReceiptUuid = scrollTarget,
            ),
            actions = homeActions(
                onReceiptClick = { opened += it },
                onSearchOpen = { search = Search() },
                onSearchChange = { edit -> search = search?.let(edit) },
                onSearchClose = { search = null },
                onScrolledToReceipt = { scrollTarget = null },
            ),
            search = search,
            searchResults = search?.takeIf { hasResults }?.let { remember(it, rows) { ScreenshotSamples.searchResults(it, rows) } },
            listState = listState,
        )
    }

    private fun setHome(initial: Search? = null) {
        search = initial
        composeRule.setContent { Home() }
        composeRule.applyInsets()
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag)
    private fun click(tag: String) = node(tag).performClick()
    private fun assertGone(tag: String) = composeRule.onAllNodesWithTag(tag).assertCountEquals(0)

    private fun back() {
        composeRule.waitForIdle()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun rowCount() = composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().size

    @Test
    fun theField_standsInTheTitlesPlace_onlyWithReceipts() {
        rows = emptyList()
        setHome()
        node(AppBarTestTags.TITLE).assertIsDisplayed()
        assertGone(SearchTestTags.OPEN)
        rows = ScreenshotSamples.searchRows
        composeRule.waitForIdle()
        node(SearchTestTags.OPEN).assertTextEquals("Search receipts").assertIsDisplayed()
        node(HomeTestTags.MORE).assertIsDisplayed()
        assertGone(AppBarTestTags.TITLE)
        // The last receipt gone during a search: no search without receipts.
        search = Search("market")
        rows = emptyList()
        composeRule.waitForIdle()
        node(AppBarTestTags.TITLE).assertIsDisplayed()
        assertGone(SearchTestTags.FIELD)
    }

    @Test
    fun aTap_opensTheSearch_typingShrinksTheList_andTheArrowEndsIt() {
        setHome()
        click(SearchTestTags.OPEN)
        node(SearchTestTags.FIELD).assertIsFocused().assertContentDescriptionEquals("Search receipts")
        assertGone(HomeTestTags.MORE)
        node(HomeTestTags.READING_NOTICE).assertIsDisplayed()
        assertTrue("The whole list, until something is typed", rowCount() > 4)
        node(SearchTestTags.FIELD).performTextInput("bigmart")
        assertEquals(1, rowCount())
        assertEquals("bigmart", search!!.words)
        composeRule.onNodeWithTag("home_receipt_row").performClick()
        assertEquals(listOf(32L), opened)
        node(SearchTestTags.FIELD).assertIsNotFocused()

        click(SearchTestTags.CLOSE)
        assertNull(search)
        node(SearchTestTags.OPEN).assertIsDisplayed()
        node(HomeTestTags.SCAN_FAB).assertIsDisplayed()
    }

    @Test
    fun aLetterTypedAndDeletedAtOnce_doesNotComeBack() {
        setHome(Search("market"))
        // With another cursor: a change back to exactly the shown text, cursor included, before the next frame is still
        // lost, because BasicTextField does not report it.
        node(SearchTestTags.FIELD).performTextInputSelection(TextRange(0))
        val setText = node(SearchTestTags.FIELD).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        // Both before the next composition.
        composeRule.runOnUiThread {
            setText(AnnotatedString("markets"))
            setText(AnnotatedString("market"))
        }
        composeRule.waitForIdle()
        assertEquals("market", search!!.words)
    }

    @Test
    fun aResultWithoutADate_saysTheYearItWasAdded() {
        rows = listOf(ScreenshotSamples.searchRows.first().run { copy(values = values.copy(date = null)) })
        setHome(Search(rows.single().values.merchant!!))
        val day = fullDay(composeRule.activity, dayAdded(rows.single().addedAtMillis, ZoneId.of("America/Los_Angeles")))
        assertTrue(day, day.endsWith(", 2026"))
        composeRule.onNodeWithText("Added $day", useUnmergedTree = true).assertIsDisplayed()
        val spoken = node(HomeTestTags.RECEIPT_ROW).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertTrue(spoken, "Added $day" in spoken)
    }

    @Test
    fun theSecondTapOfADoubleTapOnTheArrow_doesNotOpenTheSearchAgain() {
        setHome(Search("market"))
        composeRule.mainClock.autoAdvance = false
        val arrow = node(SearchTestTags.CLOSE).fetchSemanticsNode().boundsInRoot.center
        click(SearchTestTags.CLOSE)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onRoot().performTouchInput { down(arrow); up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(search)
    }

    @Test
    fun theKeyboard_coversTheCaptureBar_andTheButtonsLieOnIt() {
        setHome()
        click(SearchTestTags.OPEN)
        composeRule.applyInsets(keyboard = 300.dp)
        node(CaptureBarTestTags.BAR).assertIsNotDisplayed()
        val screen = composeRule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(screen.bottom - 308.dp, node(SearchTestTags.filter(SearchPanel.DATE)).getUnclippedBoundsInRoot().bottom)

        // Back closes the keyboard: the field lets go, and the search stays.
        composeRule.applyInsets()
        node(CaptureBarTestTags.BAR).assertIsDisplayed()
        node(SearchTestTags.FIELD).assertIsNotFocused()
        assertEquals(node(CaptureBarTestTags.BAR).getUnclippedBoundsInRoot().top - 8.dp, node(SearchTestTags.filter(SearchPanel.DATE)).getUnclippedBoundsInRoot().bottom)
        back()
        assertNull(search)
    }

    @Test
    fun theSearchKey_closesTheKeyboard() {
        setHome()
        click(SearchTestTags.OPEN)
        node(SearchTestTags.FIELD).performTextInput("market")
        node(SearchTestTags.FIELD).performImeAction()
        node(SearchTestTags.FIELD).assertIsNotFocused()
        assertEquals("market", search!!.words)
    }

    /** The table of the plan. */
    @Test
    fun buttonsAndTheEmptyField_nameTheFilters() {
        setHome(Search())
        val date = SearchTestTags.filter(SearchPanel.DATE)
        val total = SearchTestTags.filter(SearchPanel.TOTAL)
        for ((filters, texts) in listOf(
            Search() to Triple("Date", "Total", "Search receipts"),
            Search(date = DateFilter(2026, 10)) to Triple("Oct 2026", "Total", "Search in Oct 2026"),
            Search(date = DateFilter(2026)) to Triple("2026", "Total", "Search in 2026"),
            Search(from = "40", to = "60") to Triple("Date", "40 – 60", "Search totals 40 – 60"),
            Search(from = "40") to Triple("Date", "From 40", "Search totals from 40"),
            Search(to = "1234.5") to Triple("Date", "Up to 1,234.50", "Search totals up to 1,234.50"),
            Search(date = DateFilter(2026, 10), from = "40") to Triple("Oct 2026", "From 40", "Search with 2 filters"),
        )) {
            search = filters
            composeRule.waitForIdle()
            node(date).assertTextEquals(texts.first)
            node(total).assertTextEquals(texts.second)
            node(SearchTestTags.FIELD).assertContentDescriptionEquals(texts.third)
        }
        node(date).assertContentDescriptionEquals("Date, Oct 2026")
        node(SearchTestTags.removeFilter(SearchPanel.DATE)).assertContentDescriptionEquals("Remove Oct 2026")
    }

    @Test
    fun aMonth_filtersAtOnce_aSecondTapRemovesIt_andTheCrossDoes_whileTheTextOpensThePanel() {
        setHome(Search())
        val button = SearchTestTags.filter(SearchPanel.DATE)
        val remove = SearchTestTags.removeFilter(SearchPanel.DATE)
        click(button)
        click(SearchTestTags.month(10))
        assertEquals(DateFilter(java.time.LocalDate.now().year, 10), search!!.date)
        assertGone(remove)
        assertGone(CaptureBarTestTags.BAR)
        click(SearchTestTags.month(10))
        assertNull(search!!.date)
        click(SearchTestTags.month(9))
        click(button)
        assertGone(SearchTestTags.panel(SearchPanel.DATE))
        assertEquals(9, search!!.date!!.month)
        click(button)
        node(SearchTestTags.panel(SearchPanel.DATE)).assertIsDisplayed()
        assertEquals("The text only opens the panel", 9, search!!.date!!.month)
        click(button)
        click(remove)
        assertNull(search!!.date)
        assertGone(SearchTestTags.panel(SearchPanel.DATE))
    }

    @Test
    fun theArrows_reachTheYearsWithReceipts_andAllOfAYearIsAFilter() {
        val old = rows.first().let { it.copy(id = 1, uuid = "old", values = it.values.copy(date = java.time.LocalDate.of(2019, 2, 3))) }
        val future = rows.first().let { it.copy(id = 2, uuid = "future", values = it.values.copy(date = java.time.LocalDate.of(2062, 2, 3))) }
        rows = rows + old + future
        setHome(Search(date = DateFilter(2026, 10)))
        click(SearchTestTags.filter(SearchPanel.DATE))
        node(SearchTestTags.SHOWN_YEAR).assertTextEquals("2026")
        click(SearchTestTags.PREVIOUS_YEAR)
        node(SearchTestTags.SHOWN_YEAR).assertTextEquals("2019")
        node(SearchTestTags.PREVIOUS_YEAR).assertIsNotEnabled()
        assertEquals("Only looking", DateFilter(2026, 10), search!!.date)
        node(SearchTestTags.WHOLE_YEAR).assertTextEquals("All of 2019")
        click(SearchTestTags.WHOLE_YEAR)
        assertEquals(DateFilter(2019), search!!.date)
        assertEquals(1, rowCount())
        click(SearchTestTags.NEXT_YEAR)
        click(SearchTestTags.NEXT_YEAR)
        node(SearchTestTags.SHOWN_YEAR).assertTextEquals("2062")
        node(SearchTestTags.NEXT_YEAR).assertIsNotEnabled()
        click(SearchTestTags.month(2))
        assertEquals(DateFilter(2062, 2), search!!.date)
        // Opened again, it shows the chosen year.
        back()
        click(SearchTestTags.filter(SearchPanel.DATE))
        node(SearchTestTags.SHOWN_YEAR).assertTextEquals("2062")
        node(SearchTestTags.PREVIOUS_YEAR).assertIsEnabled()
    }

    @Test
    fun theTotal_opensOnFrom_goesOnToTo_andClosesWithItsKeyboard() {
        setHome(Search())
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        node(SearchTestTags.FROM).assertIsFocused()
        composeRule.applyInsets(keyboard = 300.dp)
        node(SearchTestTags.FROM).performTextInput("40")
        node(SearchTestTags.FROM).performTextInput("x")
        assertEquals("40", search!!.from)
        node(SearchTestTags.FROM).performTextClearance()
        for (sign in "1.234,50") node(SearchTestTags.FROM).performTextInput(sign.toString())
        node(SearchTestTags.filter(SearchPanel.TOTAL)).assertTextEquals("From 1,234.50")
        node(SearchTestTags.FROM).performTextClearance()
        node(SearchTestTags.FROM).performTextInput("40")
        node(SearchTestTags.FROM).performImeAction()
        node(SearchTestTags.TO).assertIsFocused().performTextInput("6")
        node(SearchTestTags.filter(SearchPanel.TOTAL)).assertTextEquals("From 40")
        assertGone(SearchTestTags.NOTHING)
        node(SearchTestTags.TO).performTextInput("0")
        node(SearchTestTags.filter(SearchPanel.TOTAL)).assertTextEquals("40 – 60")
        node(SearchTestTags.TO).performTextClearance()
        node(SearchTestTags.TO).performTextInput("5")

        // The phone's Back closes the keyboard, and with it the panel.
        composeRule.applyInsets()
        assertGone(SearchTestTags.panel(SearchPanel.TOTAL))
        node(SearchTestTags.filter(SearchPanel.TOTAL)).assertTextEquals("5 – 40")
        // What is no amount does not wait there unseen.
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        node(SearchTestTags.FROM).performTextClearance()
        node(SearchTestTags.FROM).performTextInput("1.234")
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        node(SearchTestTags.filter(SearchPanel.TOTAL)).assertTextEquals("Up to 40")
        assertEquals("", search!!.from)
        back()
        assertNull(search)
    }

    @Test
    fun theField_takesTheKeyboardOver_andOnlyOnePanelIsOpen() {
        setHome(Search())
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        click(SearchTestTags.filter(SearchPanel.DATE))
        assertGone(SearchTestTags.panel(SearchPanel.TOTAL))
        node(SearchTestTags.panel(SearchPanel.DATE)).assertIsDisplayed()
        click(SearchTestTags.FIELD)
        node(SearchTestTags.FIELD).assertIsFocused()
        assertNull(search!!.panel)
        composeRule.applyInsets(keyboard = 300.dp)
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        node(SearchTestTags.FROM).assertIsFocused()
        node(SearchTestTags.panel(SearchPanel.TOTAL)).assertIsDisplayed()
    }

    @Test
    fun back_closesThePanel_thenEndsTheSearch() {
        setHome(Search("market"))
        click(SearchTestTags.filter(SearchPanel.DATE))
        back()
        assertGone(SearchTestTags.panel(SearchPanel.DATE))
        assertEquals("market", search!!.words)
        back()
        assertNull(search)
    }

    @Test
    fun scrollingTheResults_closesThePanelAndTheKeyboard() {
        setHome(Search())
        click(SearchTestTags.filter(SearchPanel.DATE))
        node(HomeTestTags.LIST).performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertNull(search!!.panel)
        search = Search("a")
        click(SearchTestTags.FIELD)
        node(HomeTestTags.LIST).performTouchInput { swipeUp() }
        node(SearchTestTags.FIELD).assertIsNotFocused()
        assertEquals("a", search!!.words)
    }

    @Test
    fun theFirstSwipe_doesNotJumpBackToTheTop_whenItEmptiesATextThatIsNoAmount() {
        rows = ScreenshotSamples.searchUnreadRows
        setHome(Search(date = DateFilter(2026)))
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        node(SearchTestTags.FROM).performTextInput("1..2")
        node(HomeTestTags.LIST).performTouchInput {
            down(center)
            moveBy(Offset(0f, -100f))
        }
        composeRule.waitForIdle()
        assertEquals("", search!!.from)
        val scrolled = node(HomeTestTags.LIST).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue("$scrolled", scrolled > 0f)
    }

    @Test
    fun nothingFound_saysWhatHelps_andRemovesTheFilters() {
        setHome(Search("batteries"))
        node(SearchTestTags.NOTHING).assertTextEquals("No receipts found")
        node(SearchTestTags.NOTHING_HINT).assertTextEquals("Try fewer letters, the total or a word on the receipt.")
        assertGone(SearchTestTags.REMOVE_FILTERS)

        rows = ScreenshotSamples.searchUnreadRows
        composeRule.waitForIdle()
        node(SearchTestTags.NOTHING_HINT).assertTextEquals("120 receipts not read yet.")
        rows = ScreenshotSamples.searchUnreadRows.dropLast(119)
        search = Search(from = "4000")
        composeRule.waitForIdle()
        node(SearchTestTags.NOTHING_HINT).assertTextEquals("1 receipt not read yet.")
        node(SearchTestTags.REMOVE_FILTERS).assertIsDisplayed()

        rows = ScreenshotSamples.searchRows
        search = Search("bakery", DateFilter(2026, 7), from = "40")
        composeRule.waitForIdle()
        assertGone(SearchTestTags.NOTHING_HINT)
        node(SearchTestTags.REMOVE_FILTERS).assertTextEquals("Remove filters")
        click(SearchTestTags.REMOVE_FILTERS)
        assertEquals("bakery", search!!.words)
        assertEquals(1, rowCount())

        search = Search(from = "4000")
        composeRule.waitForIdle()
        assertGone(SearchTestTags.NOTHING_HINT)
        node(SearchTestTags.REMOVE_FILTERS).assertIsDisplayed().assertTextEquals("Remove filter")
    }

    @Test
    fun aResultFromItsNote_showsTheWordsInBold() {
        setHome(Search("flower"))
        val note = composeRule.onNodeWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].single()
        assertEquals(listOf("flower"), note.spanStyles.map { note.text.substring(it.start, it.end) })
    }

    @Test
    fun aResultFromTheText_showsItsLine_alsoToTalkBack() {
        setHome(Search("farmers"))
        composeRule.onNodeWithTag(SearchTestTags.TEXT_LINE, useUnmergedTree = true).assertTextEquals("FARMERS MARKET EGGS 12CT")
        val label = node(HomeTestTags.RECEIPT_ROW).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        assertTrue(label, label.endsWith("in the text: FARMERS MARKET EGGS 12CT"))
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h891dp")
    fun aMatchThatWouldBeCutOff_isShown() {
        val note = "Lorem ipsum dolor sit amet, ".repeat(6) + "warranty until spring"
        rows = listOf(rows.first().copy(note = note))
        setHome(Search("warranty"))
        assertTrue(shownNote(), shownNote().startsWith("…") && shownNote().indexOf("warranty") in 1..20)

        // Without spaces, as in Chinese, and with a character of two halves where it is cut.
        for (sign in listOf("全", "𠮷")) {
            rows = listOf(rows.first().copy(note = sign.repeat(200) + "便利店"))
            search = Search("便利店")
            composeRule.waitForIdle()
            assertTrue(shownNote(), Regex("…($sign){4,10}便利店").matches(shownNote()))
        }
        rows = listOf(rows.first().copy(note = "Paid. " + "全".repeat(200) + "便利店"))
        composeRule.waitForIdle()
        assertTrue(shownNote(), Regex("…全{4,10}便利店").matches(shownNote()))
    }

    /** In the text's one line, large letters leave no room for what stands before the match. */
    @Test
    @Config(qualifiers = "en-rUS-w320dp-h891dp", fontScale = 2f)
    fun aMatchThatWouldStillBeCutOff_startsTheLine() {
        rows = listOf(rows.first().copy(note = "全".repeat(200) + "便利店便利店便利店便利店"))
        setHome(Search("便利店便利店便利店"))
        assertTrue(shownNote(), shownNote().startsWith("…便利店"))
    }

    private fun shownNote() = composeRule.onNodeWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).fetchSemanticsNode()
        .config[SemanticsProperties.Text].single().text

    @Test
    fun theList_isWhereItWas_andEachNewSearchStartsAtItsTop() {
        rows = List(60) { i -> ScreenshotSamples.searchRows.first().copy(id = i + 100L, uuid = "many-$i") }
        setHome()
        node(HomeTestTags.LIST).performScrollToIndex(30)
        composeRule.waitForIdle()
        val position = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        click(SearchTestTags.OPEN)
        node(SearchTestTags.FIELD).performTextInput("fresh")
        fun firstShown() = composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().first().boundsInRoot.top
        val top = firstShown()
        val resultCount = rowCount()
        node(HomeTestTags.LIST).performScrollToIndex(20)
        // New receipts leave the results where they are; a new word does not.
        node(SearchTestTags.FIELD).performTextInput(" market")
        composeRule.waitForIdle()
        assertEquals(top, firstShown())
        assertEquals(resultCount, rowCount())
        click(SearchTestTags.CLOSE)
        assertEquals(position, listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset)
    }

    /** After a killed process the list and then the results come later than the search. */
    @Test
    fun aRestoredFilter_showsNoList_untilItsFirstResults_andThenTheOldPlace() {
        rows = List(60) { i -> ScreenshotSamples.searchRows.first().copy(id = i + 100L, uuid = "many-$i", note = "Note $i.") }
        val tester = StateRestorationTester(composeRule)
        search = Search("fresh")
        tester.setContent { Home() }
        composeRule.applyInsets()
        node(HomeTestTags.LIST).performScrollToIndex(30)
        composeRule.waitForIdle()
        val before = firstNote()
        assertEquals("Note 30.", before.first)
        isListLoaded = false
        hasResults = false
        tester.emulateSavedInstanceStateRestore()
        composeRule.applyInsets()
        assertEquals(0, rowCount())
        isListLoaded = true
        composeRule.waitForIdle()
        node(SearchTestTags.FIELD).assertIsDisplayed().assertIsNotFocused()
        assertEquals("Not the whole list, which would pass for the results", 0, rowCount())
        hasResults = true
        composeRule.waitForIdle()
        assertEquals(before, firstNote())
        // With nothing to search for, the whole list needs no results.
        hasResults = false
        search = Search()
        composeRule.waitForIdle()
        assertTrue(rowCount() > 0)
    }

    /** The first note shown, and its place. */
    private fun firstNote() = composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).fetchSemanticsNodes()
        .first().let { it.config[SemanticsProperties.Text].single().text to it.boundsInRoot.top }

    @Test
    fun theKeyboard_opensOnlyWithTheSearch_notWhenTheFieldComesBack() {
        setHome()
        click(SearchTestTags.OPEN)
        node(SearchTestTags.FIELD).assertIsFocused()
        click(SearchTestTags.filter(SearchPanel.DATE))
        isListLoaded = false
        composeRule.waitForIdle()
        isListLoaded = true
        composeRule.waitForIdle()
        node(SearchTestTags.FIELD).assertIsNotFocused()
        node(SearchTestTags.panel(SearchPanel.DATE)).assertIsDisplayed()
        // The next search opens with it again.
        click(SearchTestTags.CLOSE)
        click(SearchTestTags.OPEN)
        node(SearchTestTags.FIELD).assertIsFocused()
    }

    @Test
    fun aScrollTarget_waitsForTheEndOfTheSearch() {
        rows = List(60) { i -> ScreenshotSamples.searchRows.first().copy(id = i + 100L, uuid = "many-$i") }
        setHome(Search("fresh"))
        scrollTarget = "many-40"
        composeRule.waitForIdle()
        assertEquals("many-40", scrollTarget)
        assertEquals(0, listState.firstVisibleItemIndex)
        click(SearchTestTags.CLOSE)
        composeRule.waitForIdle()
        assertNull(scrollTarget)
        assertTrue(listState.firstVisibleItemIndex > 30)
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h480dp", fontScale = 2f)
    fun onASmallPhone_everyMonthAndBothAmountsCanBeReached() {
        setHome(Search())
        click(SearchTestTags.filter(SearchPanel.DATE))
        node(SearchTestTags.SHOWN_YEAR).assertIsDisplayed()
        node(SearchTestTags.month(12)).performScrollTo().performClick()
        assertEquals(12, search!!.date!!.month)
        // Opened again, the panel is at the chosen month.
        click(SearchTestTags.filter(SearchPanel.DATE))
        click(SearchTestTags.filter(SearchPanel.DATE))
        node(SearchTestTags.month(12)).assertIsDisplayed()
        node(SearchTestTags.SHOWN_YEAR).assertIsNotDisplayed()
        node(SearchTestTags.filter(SearchPanel.DATE)).assertIsDisplayed()
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        composeRule.applyInsets(keyboard = 170.dp)
        node(SearchTestTags.TO).performScrollTo().assertIsDisplayed()
        node(SearchTestTags.FROM).assertIsDisplayed()
    }

    private fun assertTheTotalFields(areOnOneLine: Boolean) {
        setHome(Search(from = "1234.50", to = "2345.60"))
        composeRule.applyInsets(keyboard = 290.dp)
        click(SearchTestTags.filter(SearchPanel.TOTAL))
        val from = node(SearchTestTags.FROM).getUnclippedBoundsInRoot()
        val to = node(SearchTestTags.TO).getUnclippedBoundsInRoot()
        if (areOnOneLine) {
            assertEquals(from.top, to.top)
        } else {
            assertTrue("$from, $to", to.top >= from.bottom)
            assertEquals(from.left, to.left)
            node(SearchTestTags.FROM).performImeAction()
            node(SearchTestTags.TO).assertIsFocused().assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp")
    fun fromAndTo_standOnOneLine_alsoOnASmallPhone() = assertTheTotalFields(areOnOneLine = true)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp", fontScale = 2f)
    fun fromAndTo_standOnTwoLines_whereTheyDoNotFitOnOne() = assertTheTotalFields(areOnOneLine = false)

    /** "All of 2026" is as high as a month, clear of the year and the arrows, beside or below them. */
    private fun assertAllOfTheYear(isBesideTheYear: Boolean) {
        setHome(Search())
        click(SearchTestTags.filter(SearchPanel.DATE))
        composeRule.waitForIdle()
        fun bounds(tag: String) = node(tag).getUnclippedBoundsInRoot()
        val button = bounds(SearchTestTags.WHOLE_YEAR)
        val year = bounds(SearchTestTags.SHOWN_YEAR)
        val month = bounds(SearchTestTags.month(1))
        assertEquals(month.bottom - month.top, button.bottom - button.top)
        if (isBesideTheYear) {
            assertTrue("$year $button", button.left - year.right >= 12.dp && button.top < year.bottom)
            assertTrue("$button", bounds(SearchTestTags.PREVIOUS_YEAR).left - button.right >= 7.dp)
        } else {
            assertTrue("$year $button", button.top >= year.bottom && button.left == month.left)
        }
        assertTrue("$button $month", button.bottom <= month.top)
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp", fontScale = 1.08f)
    fun allOfTheYear_standsBesideTheYear_whereItJustFits() = assertAllOfTheYear(isBesideTheYear = true)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp", fontScale = 2f)
    fun allOfTheYear_standsBelowTheYear_whereItDoesNotFitBeside() = assertAllOfTheYear(isBesideTheYear = false)
}
