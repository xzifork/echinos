package com.receiptvault.app.ui.home

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.testutil.ScreenshotSamples
import com.receiptvault.app.testutil.applyInsets
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every state of the search, light and dark, each also at 200 % font size (`search_…_font_200_…`). The keyboard's place is
 * left empty.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class SearchScreenshotTest(private val suffix: String, private val isLarge: Boolean, private val isNight: Boolean) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(
            arrayOf<Any>("light", false, false),
            arrayOf<Any>("dark", false, true),
            arrayOf<Any>("font_200_light", true, false),
            arrayOf<Any>("font_200_dark", true, true),
        )

        private val KEYBOARD = 290.dp
        private const val SMALL_PHONE = "en-rUS-w320dp-h640dp-xxhdpi"
        private const val TABLET = "en-rUS-w1280dp-h800dp-land-xhdpi"
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val defaultTimeZone = TimeZone.getDefault()
    private val defaultLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone(HomeScreenScreenshotTest.SAMPLE_ZONE))
        Locale.setDefault(Locale.US)
        RuntimeEnvironment.setQualifiers(if (isNight) "+night" else "+notnight")
        RuntimeEnvironment.setFontScale(if (isLarge) 2f else 1f)
        composeRule.activityRule.scenario.recreate()
        composeRule.runOnUiThread { composeRule.activity.enableEdgeToEdge() }
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(defaultTimeZone)
        Locale.setDefault(defaultLocale)
    }

    private var search by mutableStateOf<Search?>(null)

    @OptIn(ExperimentalCoilApi::class)
    private fun capture(
        name: String,
        shown: Search?,
        rows: List<ReceiptRow> = ScreenshotSamples.searchRows,
        readingNotice: ReadingState? = null,
        keyboard: Dp = 0.dp,
        focused: String? = null,
    ) {
        search = shown?.copy(panel = null)
        val receiptImage = fakeReceiptBitmap().asImage()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { receiptImage },
            ) {
                ReceiptVaultTheme {
                    HomeScreen(
                        items = receiptListItems(rows, emptyList(), ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE)),
                        isSaving = false,
                        showScanHint = false,
                        onScanClick = {},
                        onImportClick = {},
                        onScanHintConfirm = {},
                        onScanHintDismiss = {},
                        readingNotice = readingNotice,
                        search = search,
                        searchResults = search?.let { remember(it) { ScreenshotSamples.searchResults(it, rows) } },
                        onSearchChange = { edit -> search = search?.let(edit) },
                    )
                }
            }
        }
        composeRule.applyInsets(keyboard)
        // As by a tap: the panel opens where the insets are known.
        search = shown
        composeRule.mainClock.advanceTimeBy(1_000)
        if (focused != null) composeRule.onNodeWithTag(focused).requestFocus()
        composeRule.mainClock.advanceTimeBy(1_000)
        captureNotBlank("search_${name}_$suffix") { composeRule.onRoot().captureRoboImage(it) }
    }

    private val oct = DateFilter(2026, 10)

    @Test
    fun list() = capture("list", null)

    @Test
    fun typing() = capture("typing", Search("market"), keyboard = KEYBOARD, focused = SearchTestTags.FIELD)

    @Test
    fun results() = capture("results", Search("market"))

    @Test
    fun dateOpen() = capture("date_open", Search(panel = SearchPanel.DATE, shownYear = 2026))

    @Test
    fun dateChosen() = capture("date_chosen", Search("market", oct, panel = SearchPanel.DATE, shownYear = 2026))

    @Test
    fun yearChosen() = capture("year_chosen", Search(date = DateFilter(2026), panel = SearchPanel.DATE, shownYear = 2026))

    @Test
    fun total() = capture(
        "total", Search(from = "40", to = "60", panel = SearchPanel.TOTAL), keyboard = KEYBOARD, focused = SearchTestTags.TO,
    )

    @Test
    fun bothFilters() = capture("both_filters", Search(date = oct, from = "40", to = "60"))

    @Test
    fun longestButtons() = capture("longest_buttons", Search(date = DateFilter(2026, 11), from = "1234.50", to = "2345.60"))

    @Test
    fun linesClosed() = capture("lines_closed", Search(date = oct), ScreenshotSamples.searchUnreadRows)

    @Test
    fun lineOpened() = capture("line_opened", Search(date = oct, openLines = setOf(SearchLine.DATE)))

    @Test
    fun otherDatesOpened() = capture("other_dates_opened", Search("market", oct, openLines = setOf(SearchLine.OTHER_DATES)))

    @Test
    fun noMatch() = capture("no_match", Search("batteries"), keyboard = KEYBOARD, focused = SearchTestTags.FIELD)

    @Test
    fun noMatchFilters() = capture("no_match_filters", Search(date = DateFilter(2026, 7), from = "40", to = "60"))

    @Test
    fun noMatchWordsAndFilter() = capture("no_match_words_and_filter", Search("bakery", DateFilter(2026, 7)))

    @Test
    fun noMatchNotRead() = capture(
        "no_match_not_read", Search("umbrella"), ScreenshotSamples.searchUnreadRows, ReadingState.PLAY_SERVICES_OUTDATED,
    )

    /** Tablets turn. */
    @Test
    @Config(qualifiers = TABLET)
    fun tabletDate() = capture("tablet_date", Search("market", oct, panel = SearchPanel.DATE, shownYear = 2026))

    @Test
    @Config(qualifiers = TABLET)
    fun tabletTotal() = capture(
        "tablet_total", Search(from = "40", to = "60", panel = SearchPanel.TOTAL), keyboard = KEYBOARD, focused = SearchTestTags.TO,
    )

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun smallDate() = capture("small_date", Search("market", oct, panel = SearchPanel.DATE, shownYear = 2026))

    /** With little height, not the first row nor the last one: between both fades. */
    @Test
    @Config(qualifiers = "en-rUS-w320dp-h480dp-xxhdpi")
    fun smallDateInTheMiddle() =
        capture("small_date_middle", Search(date = DateFilter(2026, 6), panel = SearchPanel.DATE, shownYear = 2026))

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun smallTotal() = capture(
        "small_total", Search(from = "40", to = "60", panel = SearchPanel.TOTAL), keyboard = KEYBOARD, focused = SearchTestTags.TO,
    )
}
