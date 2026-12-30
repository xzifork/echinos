package io.github.xzifork.echinos.ui.detail

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.data.ReceiptValues
import io.github.xzifork.echinos.testutil.ScreenshotSamples
import io.github.xzifork.echinos.testutil.ThemeWithFakeImages
import io.github.xzifork.echinos.testutil.applyInsets
import io.github.xzifork.echinos.testutil.captureNotBlank
import io.github.xzifork.echinos.testutil.capturePixels
import io.github.xzifork.echinos.testutil.captureScreen
import io.github.xzifork.echinos.testutil.detailActions
import io.github.xzifork.echinos.testutil.fakeReceiptBitmap
import io.github.xzifork.echinos.testutil.withImage
import io.github.xzifork.echinos.ui.ReadStatus
import io.github.xzifork.echinos.ui.ShownValues
import io.github.xzifork.echinos.ui.theme.LightEchinosColors
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import kotlin.math.sign
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi screenshots of the receipt screen: the viewer, the panel with its
 * statuses, the editor and its states, the confirmations, Share's and Save to gallery's dialogs and the trashed
 * mode, each in light and dark mode. Output goes to app/build/outputs/roborazzi/ and CI uploads it.
 *
 * Locale and time zone are fixed so the dates are deterministic. The pages are files with a drawn receipt, decoded on the
 * main thread, and the thumbnails come from Coil's preview handler, so no image loading races the capture.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class ReceiptDetailScreenshotTest {

    private companion object {
        /** The height of a paper 900 wide that does not fit on the screen. */
        const val LONG_PAPER = 2600

        /** The narrow phone of the 200 % set. */
        const val NARROW_PHONE = "en-rUS-w320dp-h640dp-xxhdpi"
        const val NARROW_PHONE_DARK = "en-rUS-w320dp-h640dp-night-xxhdpi"

        const val SMALL_PHONE = "en-rUS-w360dp-h780dp-xxhdpi"
        const val SMALL_PHONE_DARK = "en-rUS-w360dp-h780dp-night-xxhdpi"

        const val TABLET = "en-rUS-w1280dp-h800dp-land-xhdpi"
        const val TABLET_DARK = "en-rUS-w1280dp-h800dp-land-night-xhdpi"
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var defaultTimeZone: TimeZone
    private lateinit var defaultLocale: Locale

    @Before
    fun setUp() {
        defaultTimeZone = TimeZone.getDefault()
        defaultLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        Locale.setDefault(Locale.US)
        composeRule.activity.enableEdgeToEdge()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(defaultTimeZone)
        Locale.setDefault(defaultLocale)
    }

    /** Shows [content] of [receipt], whose pages have a receipt [imageHeight] high as their image. */
    private fun setScreen(
        receipt: ReceiptDetail,
        imageHeight: Int = 1600,
        isDarkImage: Boolean = false,
        content: @Composable (ReceiptDetail) -> Unit,
    ) {
        val receiptImage = fakeReceiptBitmap(width = 900, height = imageHeight, isDark = isDarkImage)
        val shown = receipt.withImage(receiptImage)
        composeRule.setContent { ThemeWithFakeImages(receiptImage) { content(shown) } }
        composeRule.waitForIdle()
    }

    private fun detail(
        receipt: ReceiptDetail,
        showMoveToTrashDialog: Boolean = false,
        editor: EditorUi? = null,
        imageHeight: Int = 1600,
        isDarkImage: Boolean = false,
        initialPage: Int = 0,
        trash: TrashedReceiptInfo? = null,
        showDeletePermanentlyDialog: Boolean = false,
        showShareUnavailable: Boolean = false,
        isSavingToGallery: Boolean = false,
        pagesToSave: Int? = null,
        saveNoSpace: SaveNoSpace? = null,
        reporting: ReportingUi? = null,
    ) = setScreen(receipt, imageHeight, isDarkImage) { shown ->
        ReceiptDetailScreen(
            receipt = shown,
            isWriting = false,
            showMoveToTrashDialog = showMoveToTrashDialog,
            editor = editor,
            trash = trash,
            showDeletePermanentlyDialog = showDeletePermanentlyDialog,
            initialPage = initialPage,
            sharing = SharingUi(
                showShareUnavailable = showShareUnavailable,
                isSavingToGallery = isSavingToGallery,
                pagesToSave = pagesToSave,
                saveNoSpace = saveNoSpace,
            ),
            reporting = reporting,
            actions = detailActions(),
        )
    }

    private fun capture(name: String) =
        captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }

    // --- Active mode ---

    @Test
    fun detail_scan_light() {
        detail(DetailSamples.scanTwoPages)
        capture("detail_scan_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_scan_dark() {
        detail(DetailSamples.scanTwoPages)
        capture("detail_scan_dark")
    }

    @Test
    fun detail_long_note_light() {
        detail(DetailSamples.withLongNote)
        capture("detail_long_note_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_long_note_dark() {
        detail(DetailSamples.withLongNote)
        capture("detail_long_note_dark")
    }

    @Test
    fun detail_single_page_light() {
        detail(DetailSamples.singlePage)
        capture("detail_single_page_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_single_page_dark() {
        detail(DetailSamples.singlePage)
        capture("detail_single_page_dark")
    }

    /** Without a date, the day it was added. */
    @Test
    fun detail_no_date_light() {
        detail(DetailSamples.noDate)
        capture("detail_no_date_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_no_date_dark() {
        detail(DetailSamples.noDate)
        capture("detail_no_date_dark")
    }

    /** The scroll bar of a long page stands beside it, and nothing of the next page shows. */
    @Test
    fun detail_long_page_of_two_light() {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER)
        capture("detail_long_page_of_two_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_long_page_of_two_dark() {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER)
        capture("detail_long_page_of_two_dark")
    }

    /** A long page at its top, in the middle and at its end: it fades out at each edge beyond which it goes on. */
    private fun longPage(name: String, isDarkImage: Boolean = false) {
        detail(DetailSamples.singlePage, imageHeight = LONG_PAPER, isDarkImage = isDarkImage)
        capture("detail_long_${name}_top")
        scrollPage(0.2f)
        capture("detail_long_${name}_middle")
        scrollPage(0.9f)
        capture("detail_long_${name}_end")
    }

    /** Drags the page up (down when negative) by [part] of the viewer's height. */
    private fun scrollPage(part: Float) {
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput {
            val start = Offset(centerX, height * if (part > 0) 0.9f else 0.1f)
            swipe(start, start - Offset(0f, height * part), durationMillis = 1_000)
        }
        composeRule.waitForIdle()
    }

    /** Zooms in, or back out, at the page's left edge, so its margin stays where [marginOfThePage] looks. */
    private fun doubleTapPage() {
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { doubleClick(Offset(20.dp.toPx(), centerY)) }
        composeRule.waitForIdle()
    }

    @Test
    fun detail_long_paper_light() = longPage("paper_light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_long_paper_dark() = longPage("paper_dark")

    @Test
    fun detail_long_dark_screenshot_light() = longPage("dark_screenshot_light", isDarkImage = true)

    @Test
    @Config(qualifiers = "+night")
    fun detail_long_dark_screenshot_dark() = longPage("dark_screenshot_dark", isDarkImage = true)

    /** The viewer's pixels from top to bottom in the empty left margin of the page's paper. */
    private fun marginOfThePage(): List<Color> {
        val pixels = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).capturePixels()
        val x = with(composeRule.density) { 20.dp.roundToPx() }
        return List(pixels.height) { pixels[x, it] }
    }

    /** Whether the page's paper blends into the desk in the upper and in the lower half of the viewer. */
    private fun fadedEdges(): Pair<Boolean, Boolean> {
        val margin = marginOfThePage()
        val half = margin.size / 2
        val between = (LightEchinosColors.desk.luminance() + 0.02f)..(margin[half].luminance() - 0.02f)
        fun blends(rows: List<Color>) = rows.count { it.luminance() in between } > 5
        return blends(margin.take(half)) to blends(margin.drop(half))
    }

    /** The edges of a long page: faded only where it goes on, and never while zoomed. */
    @Test
    fun aLongPage_fadesOut_onlyWhereItGoesOn_andNotWhileZoomed() {
        detail(DetailSamples.singlePage, imageHeight = LONG_PAPER)
        assertEquals("at the top", false to true, fadedEdges())
        scrollPage(0.2f)
        assertEquals("in the middle", true to true, fadedEdges())
        scrollPage(0.9f)
        assertEquals("at the end", true to false, fadedEdges())
        doubleTapPage()
        assertEquals("zoomed", false to false, fadedEdges())
        doubleTapPage()
        assertTrue("back at 1x", fadedEdges().first)
    }

    /** Drags the pages sideways by [part] of the viewer's width (to the next page when negative) and holds them there. */
    private fun holdSwipe(part: Float) {
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput {
            down(center)
            moveBy(Offset(viewConfiguration.touchSlop * sign(part), 0f))
            moveBy(Offset(width * part, 0f))
        }
        composeRule.waitForIdle()
    }

    private fun letGo() {
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput {
            // Held still first, so letting go is no fling.
            advanceEventTime(500)
            up()
        }
        composeRule.waitForIdle()
    }

    private fun swipeToTheNextPage() {
        holdSwipe(-0.7f)
        letGo()
    }

    /** Page 1 scrolled down, half-way to page 2, and on page 2: only the bar of the page looked at is left. */
    private fun swipeFromAScrolledPage(name: String) {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER)
        scrollPage(0.2f)
        holdSwipe(-0.5f)
        capture("detail_long_swipe_half_way_$name")
        letGo()
        swipeToTheNextPage()
        capture("detail_long_swipe_page_2_$name")
    }

    @Test
    fun detail_long_swipe_light() = swipeFromAScrolledPage("light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_long_swipe_dark() = swipeFromAScrolledPage("dark")

    /** Which rows of the viewer have text at [part] of its width: how far the page there is scrolled. */
    private fun textRowsAt(part: Float): List<Boolean> {
        val pixels = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).capturePixels()
        val x = (pixels.width * part).toInt()
        // Without the fades at the edges.
        return (pixels.height / 5 until pixels.height * 4 / 5).map { pixels[x, it].luminance() < 0.4f }
    }

    /** The middle page of three, after page 1 was scrolled down. */
    private fun middlePage() {
        detail(DetailSamples.scanThreePages, imageHeight = LONG_PAPER)
        scrollPage(0.2f)
        swipeToTheNextPage()
    }

    @Test
    fun detail_long_middle_page_light() {
        middlePage()
        capture("detail_long_middle_page_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_long_middle_page_dark() {
        middlePage()
        capture("detail_long_middle_page_dark")
    }

    @Test
    fun besideAPage_nothingOfItsNeighboursShows() {
        middlePage()
        val pixels = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).capturePixels()
        fun px(dp: Int) = with(composeRule.density) { dp.dp.roundToPx() }
        fun colors(columns: IntRange) = columns.flatMap { x -> (0 until pixels.height).map { y -> pixels[x, y] } }.toSet()
        assertEquals("left", setOf(LightEchinosColors.desk), colors(0 until px(15)))
        // The page's own scroll bar ends 6 dp beside it.
        assertEquals("right", setOf(LightEchinosColors.desk), colors(pixels.width - px(9) until pixels.width))
    }

    /** Page 1 stays where it was scrolled to while a swipe is held, and when it is let go and caught before it arrives. */
    @Test
    fun aPageStillInView_staysWhereItWasScrolledTo() {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER)
        scrollPage(0.2f)
        val scrolled = textRowsAt(0.35f)
        holdSwipe(-0.55f)
        assertEquals("held", scrolled, textRowsAt(0.25f))
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput {
            advanceEventTime(500)
            up()
        }
        composeRule.mainClock.advanceTimeBy(48)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(100)
        assertEquals("caught", scrolled, textRowsAt(0.21f))
    }

    /** Page 1, scrolled away and left for page 2, comes back as it was at first and does not jump there on arriving. */
    private fun page1ComesBackAsItWas(scrolledBy: Float, editor: EditorUi? = null) {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER, editor = editor)
        val atFirst = textRowsAt(0.35f)
        scrollPage(scrolledBy)
        assertNotEquals("scrolled", atFirst, textRowsAt(0.35f))
        swipeToTheNextPage()
        holdSwipe(0.5f)
        assertEquals("on the way", atFirst, textRowsAt(0.25f))
        letGo()
        assertEquals("on arriving", atFirst, textRowsAt(0.35f))
    }

    @Test
    fun aPage_comesBackAtItsTop() = page1ComesBackAsItWas(scrolledBy = 0.2f)

    @Test
    fun thePageOfTheEditorsValue_comesBackShowingIt() =
        page1ComesBackAsItWas(scrolledBy = -0.2f, editor = DetailSamples.editor(EditorTab.TOTAL))

    /** The editor showed its value on page 1 and was closed on page 2: page 1 comes back at its top. */
    @Test
    fun thePageOfTheEditorsValue_isAtItsTopAgainOnceTheEditorIsClosed() {
        var editor by mutableStateOf<EditorUi?>(null)
        setScreen(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER) { shown ->
            ReceiptDetailScreen(
                receipt = shown,
                isWriting = false,
                showMoveToTrashDialog = false,
                editor = editor,
                actions = detailActions(),
            )
        }
        val top = textRowsAt(0.35f)
        editor = DetailSamples.editor(EditorTab.TOTAL)
        composeRule.waitForIdle()
        swipeToTheNextPage()
        editor = null
        composeRule.waitForIdle()
        holdSwipe(0.7f)
        letGo()
        assertEquals(top, textRowsAt(0.35f))
    }

    /** On a wide screen too, the last of the leaving page's scroll bar is still where it was scrolled to. */
    @Test
    @Config(qualifiers = TABLET)
    fun theLastOfALeavingScrollBar_staysWhereItWas() {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER)
        scrollPage(0.5f)
        // 11.5 dp before the page is gone, 1.5 dp of its bar are left.
        holdSwipe(-(1f - 11.5f / 1280f))
        val pixels = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).capturePixels()
        val bar = (0 until pixels.height).filter { pixels[0, it] != LightEchinosColors.desk }
        val pageTop = with(composeRule.density) { 12.dp.roundToPx() }
        assertTrue("some of the bar is left", bar.isNotEmpty())
        assertTrue("the bar went back to the top", bar.first() > pageTop + 10)
    }

    /** Beside the editor little of the page is left to read: the fades still show, and leave most of it clear. */
    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun aShortView_keepsMostOfThePageClear() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        composeRule.applyInsets()
        assertEquals(true to true, fadedEdges())
        val margin = marginOfThePage()
        val clear = margin.count { it == margin[margin.size / 2] }
        // Without the desk above and below the page.
        val page = margin.size - with(composeRule.density) { 24.dp.roundToPx() }
        assertTrue("$clear of $page rows are clear", clear > page * 0.6f)
    }

    @Test
    fun aPageThatFits_doesNotFade() {
        detail(DetailSamples.singlePage, imageHeight = 1200)
        assertEquals(false to false, fadedEdges())
    }

    /** Page 2 of 3 cannot be shown; the others still can. */
    @Test
    fun detail_page_unavailable_light() {
        detail(DetailSamples.pageUnavailable, initialPage = 1)
        capture("detail_page_unavailable_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_page_unavailable_dark() {
        detail(DetailSamples.pageUnavailable, initialPage = 1)
        capture("detail_page_unavailable_dark")
    }

    /** A receipt without stored pages: one page that cannot be shown, no pill. */
    @Test
    fun detail_no_pages_light() {
        detail(DetailSamples.noPages)
        capture("detail_no_pages_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_no_pages_dark() {
        detail(DetailSamples.noPages)
        capture("detail_no_pages_dark")
    }

    // --- The panel: marks and statuses ---

    /** A long receipt fills the width and scrolls; its total has a "?", so the link is "Check total". */
    @Test
    fun detail_check_total_light() {
        detail(DetailSamples.unsure, imageHeight = LONG_PAPER)
        capture("detail_check_total_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_check_total_dark() {
        detail(DetailSamples.unsure, imageHeight = LONG_PAPER)
        capture("detail_check_total_dark")
    }

    @Test
    fun detail_check_date_light() {
        detail(DetailSamples.unsureDate)
        capture("detail_check_date_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_check_date_dark() {
        detail(DetailSamples.unsureDate)
        capture("detail_check_date_dark")
    }

    /** The ring turns forever, so the clock is paused. */
    private fun reading(name: String) {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.unread(DetailStatus(ReadStatus.READING)))
        composeRule.mainClock.advanceTimeBy(1_000)
        capture(name)
    }

    @Test
    fun detail_reading_light() = reading("detail_reading_light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_reading_dark() = reading("detail_reading_dark")

    @Test
    fun detail_waiting_for_internet_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.NEEDS_INTERNET)))
        capture("detail_waiting_for_internet_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_waiting_for_internet_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.NEEDS_INTERNET)))
        capture("detail_waiting_for_internet_dark")
    }

    @Test
    fun detail_play_services_outdated_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED)))
        capture("detail_play_services_outdated_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_play_services_outdated_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED)))
        capture("detail_play_services_outdated_dark")
    }

    @Test
    fun detail_needs_play_services_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING)))
        capture("detail_needs_play_services_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_needs_play_services_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING)))
        capture("detail_needs_play_services_dark")
    }

    @Test
    fun detail_reading_stopped_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.STOPPED)))
        capture("detail_reading_stopped_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_reading_stopped_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.STOPPED)))
        capture("detail_reading_stopped_dark")
    }

    @Test
    fun detail_unreadable_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.UNREADABLE, canReadAgain = true)))
        capture("detail_unreadable_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_unreadable_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.UNREADABLE, canReadAgain = true)))
        capture("detail_unreadable_dark")
    }

    /** Page 2 could not be read: what page 1 says is shown below it, its total marked. */
    @Test
    fun detail_page_failed_light() {
        detail(DetailSamples.pageFailed)
        capture("detail_page_failed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_page_failed_dark() {
        detail(DetailSamples.pageFailed)
        capture("detail_page_failed_dark")
    }

    // --- The editor ---

    @Test
    fun detail_edit_merchant_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.MERCHANT), imageHeight = LONG_PAPER)
        capture("detail_edit_merchant_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_merchant_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.MERCHANT), imageHeight = LONG_PAPER)
        capture("detail_edit_merchant_dark")
    }

    /** The receipt is scrolled to the total; the button of the value in the field is marked. */
    @Test
    fun detail_edit_total_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL), imageHeight = LONG_PAPER)
        capture("detail_edit_total_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_total_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL), imageHeight = LONG_PAPER)
        capture("detail_edit_total_dark")
    }

    @Test
    fun detail_edit_date_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_date_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_dark")
    }

    /** On a narrow phone the calendar is smaller, with all seven days. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun detail_edit_date_narrow_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_narrow_light")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun detail_edit_date_narrow_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_narrow_dark")
    }

    /** Between the bars of a small phone, a month of five weeks fits. */
    private fun dateBetweenTheBars(name: String) {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        composeRule.applyInsets()
        val lastDay = composeRule.onNode(hasText("October 31, 2026", substring = true)).fetchSemanticsNode()
        val navigationBar = with(composeRule.density) { (780 - 48).dp.toPx() }
        assertTrue(lastDay.positionInRoot.y + lastDay.size.height <= navigationBar)
        capture(name)
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun detail_edit_date_small_light() = dateBetweenTheBars("detail_edit_date_small_light")

    @Test
    @Config(qualifiers = SMALL_PHONE_DARK)
    fun detail_edit_date_small_dark() = dateBetweenTheBars("detail_edit_date_small_dark")

    /** Tablets turn. */
    @Test
    @Config(qualifiers = TABLET)
    fun detail_edit_date_tablet_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_tablet_light")
    }

    @Test
    @Config(qualifiers = TABLET_DARK)
    fun detail_edit_date_tablet_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_tablet_dark")
    }

    @Test
    fun detail_edit_note_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE), imageHeight = LONG_PAPER)
        capture("detail_edit_note_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_note_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE), imageHeight = LONG_PAPER)
        capture("detail_edit_note_dark")
    }

    /** Changed tabs have a dot, and Save says "Save all"; the total lost its "?" with the tap on another button. */
    @Test
    fun detail_edit_changed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_changed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_dark")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun detail_edit_changed_narrow_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_narrow_light")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun detail_edit_changed_narrow_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_narrow_dark")
    }

    @Test
    fun detail_edit_invalid_amount_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.invalidAmount, imageHeight = LONG_PAPER)
        capture("detail_edit_invalid_amount_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_invalid_amount_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.invalidAmount, imageHeight = LONG_PAPER)
        capture("detail_edit_invalid_amount_dark")
    }

    /** Where the editor is cut off it fades out: the outline of the field does not reach the keyboard. */
    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun theEditor_fadesOut_whereItIsCutOff() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL))
        composeRule.applyInsets(keyboard = 300.dp)
        val pixels = composeRule.onNodeWithTag(ReceiptDetailTestTags.EDITOR).capturePixels()
        fun px(dp: Int) = with(composeRule.density) { dp.dp.roundToPx() }
        val end = pixels.height - px(300)
        val outline = pixels[px(17), end - px(24)]
        val atTheEnd = pixels[px(17), end - 2]
        val background = pixels[px(8), end - 2]
        assertNotEquals(outline, background)
        assertEquals(background.luminance(), atTheEnd.luminance(), 0.1f)
    }

    /** The save error above the keyboard of a narrow phone. */
    private fun saveErrorAboveTheKeyboard(name: String) {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true), imageHeight = LONG_PAPER)
        composeRule.applyInsets(keyboard = 300.dp)
        capture(name)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun detail_edit_save_failed_keyboard_light() = saveErrorAboveTheKeyboard("detail_edit_save_failed_keyboard_light")

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun detail_edit_save_failed_keyboard_dark() = saveErrorAboveTheKeyboard("detail_edit_save_failed_keyboard_dark")

    @Test
    fun detail_edit_saving_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(isSaving = true))
        capture("detail_edit_saving_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_saving_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(isSaving = true))
        capture("detail_edit_saving_dark")
    }

    @Test
    fun detail_edit_save_failed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true))
        capture("detail_edit_save_failed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_save_failed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true))
        capture("detail_edit_save_failed_dark")
    }

    @Test
    fun detail_currency_menu_light() {
        currencyMenu()
        captureScreen("detail_currency_menu_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_currency_menu_dark() {
        currencyMenu()
        captureScreen("detail_currency_menu_dark")
    }

    @Test
    fun detail_currency_list_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL).copy(showCurrencyList = true))
        capture("detail_currency_list_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_currency_list_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL).copy(showCurrencyList = true))
        capture("detail_currency_list_dark")
    }

    @Test
    fun detail_discard_dialog_light() {
        detail(DetailSamples.scanTwoPages, editor = DetailSamples.editor(EditorTab.NOTE).copy(showDiscardQuestion = true))
        captureScreen("detail_discard_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_discard_dialog_dark() {
        detail(DetailSamples.scanTwoPages, editor = DetailSamples.editor(EditorTab.NOTE).copy(showDiscardQuestion = true))
        captureScreen("detail_discard_dialog_dark")
    }

    private fun currencyMenu() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL), imageHeight = LONG_PAPER)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY).performClick()
        composeRule.waitForIdle()
    }

    // --- Confirmations ---

    @Test
    fun detail_move_to_trash_dialog_light() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("detail_move_to_trash_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_move_to_trash_dialog_dark() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("detail_move_to_trash_dialog_dark")
    }

    // --- Share ---

    @Test
    fun detail_share_unavailable_dialog_light() {
        detail(DetailSamples.scanTwoPages, showShareUnavailable = true)
        captureScreen("detail_share_unavailable_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_share_unavailable_dialog_dark() {
        detail(DetailSamples.scanTwoPages, showShareUnavailable = true)
        captureScreen("detail_share_unavailable_dialog_dark")
    }

    // --- Save to gallery ---

    /** "Saving…" with a spinner over the screen while the copies are written. The spinner turns forever, so the clock is paused. */
    private fun saving(name: String) {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.scanTwoPages, isSavingToGallery = true)
        composeRule.mainClock.advanceTimeBy(1_000)
        captureScreen(name)
    }

    @Test
    fun detail_saving_to_gallery_light() = saving("detail_saving_to_gallery_light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_saving_to_gallery_dark() = saving("detail_saving_to_gallery_dark")

    @Test
    fun detail_save_question_dialog_light() {
        detail(DetailSamples.scanTwoPages, pagesToSave = 2)
        captureScreen("detail_save_question_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_save_question_dialog_dark() {
        detail(DetailSamples.scanTwoPages, pagesToSave = 2)
        captureScreen("detail_save_question_dialog_dark")
    }

    /** "Not enough space" / "Free 12 MB, then try again." */
    @Test
    fun detail_save_no_space_dialog_light() {
        detail(DetailSamples.scanTwoPages, saveNoSpace = SaveNoSpace(12_000_000))
        captureScreen("detail_save_no_space_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_save_no_space_dialog_dark() {
        detail(DetailSamples.scanTwoPages, saveNoSpace = SaveNoSpace(12_000_000))
        captureScreen("detail_save_no_space_dialog_dark")
    }

    // --- Report mistake ---

    @Test
    fun detail_corrected_light() {
        detail(DetailSamples.corrected)
        capture("detail_corrected_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_corrected_dark() {
        detail(DetailSamples.corrected)
        capture("detail_corrected_dark")
    }

    @Test
    fun detail_corrected_with_note_light() {
        detail(DetailSamples.correctedWithNote)
        capture("detail_corrected_with_note_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_corrected_with_note_dark() {
        detail(DetailSamples.correctedWithNote)
        capture("detail_corrected_with_note_dark")
    }

    /** On a small screen "Report mistake" leaves room for the values and the beginning of the note. */
    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun detail_corrected_with_note_small_phone_light() {
        detail(DetailSamples.correctedWithNote)
        capture("detail_corrected_with_note_small_phone_light")
    }

    @Test
    fun detail_report_question_dialog_light() {
        detail(DetailSamples.corrected, reporting = ReportingUi.QUESTION)
        captureScreen("detail_report_question_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_report_question_dialog_dark() {
        detail(DetailSamples.corrected, reporting = ReportingUi.QUESTION)
        captureScreen("detail_report_question_dialog_dark")
    }

    @Test
    fun detail_report_question_two_pages_dialog_light() {
        detail(DetailSamples.scanTwoPages.copy(canReport = true), reporting = ReportingUi.QUESTION)
        captureScreen("detail_report_question_two_pages_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_report_question_two_pages_dialog_dark() {
        detail(DetailSamples.scanTwoPages.copy(canReport = true), reporting = ReportingUi.QUESTION)
        captureScreen("detail_report_question_two_pages_dialog_dark")
    }

    @Test
    fun detail_no_mail_app_dialog_light() {
        detail(DetailSamples.corrected, reporting = ReportingUi.NO_MAIL_APP)
        captureScreen("detail_no_mail_app_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_no_mail_app_dialog_dark() {
        detail(DetailSamples.corrected, reporting = ReportingUi.NO_MAIL_APP)
        captureScreen("detail_no_mail_app_dialog_dark")
    }

    private fun preparingReport(name: String) {
        // The spinner turns forever.
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.corrected, reporting = ReportingUi.PREPARING)
        composeRule.mainClock.advanceTimeBy(1_000)
        captureScreen(name)
    }

    @Test
    fun detail_preparing_report_light() = preparingReport("detail_preparing_report_light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_preparing_report_dark() = preparingReport("detail_preparing_report_dark")

    private fun reportMessage(name: String, text: Int) {
        val snackbarHostState = SnackbarHostState()
        val message = composeRule.activity.getString(text)
        // The clock is paused, so the message is captured after its fade-in and before its 4 seconds are over.
        composeRule.mainClock.autoAdvance = false
        setScreen(DetailSamples.corrected) { shown ->
            ReceiptDetailScreen(
                receipt = shown,
                isWriting = false,
                showMoveToTrashDialog = false,
                editor = null,
                actions = detailActions(),
                snackbarHostState = snackbarHostState,
            )
            LaunchedEffect(Unit) { snackbarHostState.showSnackbar(message) }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        capture(name)
    }

    @Test
    fun detail_report_failed_light() = reportMessage("detail_report_failed_light", R.string.report_failed)

    @Test
    @Config(qualifiers = "+night")
    fun detail_report_failed_dark() = reportMessage("detail_report_failed_dark", R.string.report_failed)

    @Test
    fun detail_report_no_browser_light() = reportMessage("detail_report_no_browser_light", R.string.report_no_browser)

    @Test
    @Config(qualifiers = "+night")
    fun detail_report_no_browser_dark() = reportMessage("detail_report_no_browser_dark", R.string.report_no_browser)

    // --- Trashed mode ---

    @Test
    fun detail_trashed_light() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash)
        capture("detail_trashed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_dark() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash)
        capture("detail_trashed_dark")
    }

    @Test
    fun detail_trashed_long_note_light() {
        detail(DetailSamples.withLongNote, trash = DetailSamples.inTrash)
        capture("detail_trashed_long_note_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_long_note_dark() {
        detail(DetailSamples.withLongNote, trash = DetailSamples.inTrash)
        capture("detail_trashed_long_note_dark")
    }

    @Test
    fun detail_trashed_deleting_soon_light() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash.copy(daysLeft = 0))
        capture("detail_trashed_deleting_soon_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_deleting_soon_dark() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash.copy(daysLeft = 0))
        capture("detail_trashed_deleting_soon_dark")
    }

    /** Nothing can be read again or updated for a receipt in the trash. */
    @Test
    fun detail_trashed_waiting_light() {
        detail(DetailSamples.trashedWaiting, trash = DetailSamples.inTrash)
        capture("detail_trashed_waiting_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_waiting_dark() {
        detail(DetailSamples.trashedWaiting, trash = DetailSamples.inTrash)
        capture("detail_trashed_waiting_dark")
    }

    @Test
    fun detail_delete_permanently_dialog_light() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash, showDeletePermanentlyDialog = true)
        captureScreen("detail_delete_permanently_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_delete_permanently_dialog_dark() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash, showDeletePermanentlyDialog = true)
        captureScreen("detail_delete_permanently_dialog_dark")
    }
}

/**
 * Sample receipts for the receipt screen's screenshots, shared with the 200 % set. Times are meant for the
 * America/Los_Angeles time zone the tests set.
 */
internal object DetailSamples {
    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    private fun receipt(
        id: Long,
        capturedAt: Long = millis("2026-11-29T02:42:00Z"),
        values: ShownValues = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 28)),
        status: DetailStatus? = null,
        note: String? = null,
        pages: List<DetailPage>,
        storedPageCount: Int = pages.size,
    ): ReceiptDetail {
        ScreenshotSamples.requireDateBefore(capturedAt, values)
        return ReceiptDetail(
            id = id,
            uuid = "uuid-$id",
            capturedAtMillis = capturedAt,
            addedAtMillis = capturedAt,
            values = values,
            status = status,
            note = note,
            pages = pages,
            storedPageCount = storedPageCount,
        )
    }

    private fun files(count: Int) = (0 until count).map { DetailPage("$it", File("page-$it.jpg")) }

    /** A note long enough to fill the strip at 200 % font. */
    val longNote = "Team lunch after the quarterly planning meeting. Paid with the shared card; the receipt is needed " +
        "for the expense report at the end of the month, together with the parking ticket and the taxi receipt from " +
        "the same day. Ask the office manager whether the tip counts as well."

    /** A scan with three pages. */
    val scanThreePages = receipt(id = 12, pages = files(3))

    /** A scan with two pages and a note longer than one line. */
    val scanTwoPages = receipt(id = 1, note = "Kettle. Return by 12 Dec if it leaks, with the box and the receipt", pages = files(2))

    /** One page and a note too long for the strip. */
    val withLongNote = receipt(
        id = 2,
        capturedAt = millis("2026-11-21T22:02:00Z"),
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 21)),
        note = "Paint and brushes for the hallway. Two tins left over, return unopened within 28 days.\n" +
            "Colour code on the lid: 0502-Y. The shop also mixes the same colour again if the tins run out, as long " +
            "as the receipt is kept. Ask for the trade discount next time.\n" + longNote,
        pages = files(1),
    )

    /** One page, no note: no pill, the link "Add note". */
    val singlePage = receipt(id = 3, pages = files(1))

    /** A shop name and a total, but no date. */
    val noDate = receipt(id = 13, values = ShownValues("CITY HARDWARE", "$42.85"), pages = files(1))

    /** Three pages, the second cannot be shown. */
    val pageUnavailable = receipt(
        id = 4,
        capturedAt = millis("2026-11-26T20:05:00Z"),
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 26)),
        note = "Drill, 2-year warranty. Keep the box",
        pages = listOf(DetailPage("0", File("page-0.jpg")), DetailPage("1", null), DetailPage("2", File("page-2.jpg"))),
    )

    /** No stored pages: one placeholder page. */
    val noPages = receipt(id = 5, values = ShownValues(), status = DetailStatus(ReadStatus.UNREADABLE), pages = listOf(DetailPage("no-pages", null)), storedPageCount = 0)

    /** In the trash: two pages and a note. */
    val trashed = receipt(
        id = 6,
        capturedAt = millis("2026-11-02T16:44:00Z"),
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 2)),
        note = "Duplicate scan",
        pages = files(2),
    )

    /** In the trash, and no page of it could be read yet. */
    val trashedWaiting = receipt(
        id = 11,
        capturedAt = millis("2026-11-02T16:44:00Z"),
        values = ShownValues(),
        status = DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED),
        pages = files(1),
    )

    /** Moved to the trash on 10 Nov 2026 at 21:30 (Los Angeles time), 12 days left. */
    val inTrash = TrashedReceiptInfo(movedAtMillis = millis("2026-11-11T05:30:00Z"), daysLeft = 12)

    /** A long receipt with a total that may be wrong, and no note. */
    val unsure = receipt(
        id = 7,
        values = ShownValues("BIGMART", "$171.02", LocalDate.of(2026, 10, 9), isTotalUnsure = true),
        pages = files(1),
    )

    /** [unsure] with the total corrected, so the mistake can be reported. */
    val corrected = unsure.copy(
        values = ShownValues("BIGMART", "$182.64", LocalDate.of(2026, 10, 9)),
        canReport = true,
    )

    val correctedWithNote = corrected.copy(note = "Party supplies. Return the unopened packs by the end of the month")

    /** Only the date may be wrong. */
    val unsureDate = receipt(
        id = 8,
        values = ShownValues("PIER CAFE", "$8.20", LocalDate.of(2026, 10, 11), isDateUnsure = true),
        note = "Breakfast",
        pages = files(1),
    )

    /** A receipt nothing is known of, with [status]. */
    fun unread(status: DetailStatus) = receipt(id = 9, values = ShownValues(), status = status, note = "Hallway paint, keep for warranty", pages = files(1))

    /** Two pages, the second could not be read. */
    val pageFailed = receipt(
        id = 10,
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 28), isTotalUnsure = true),
        status = DetailStatus(ReadStatus.UNREADABLE, failedPages = listOf(2), canReadAgain = true),
        note = "Hallway paint, keep for warranty",
        pages = files(2),
    )

    /** The editor on [unsure], open on [tab]. */
    fun editor(tab: EditorTab) = EditorUi(
        editor = ReceiptEditor.of(
            values = ReceiptValues(
                extractedMerchant = "BIGMART",
                extractedDate = "2026-10-09",
                extractedTotal = "171.02",
                extractedSign = "$",
                extractedTotalUnsure = true,
            ),
            note = "Party supplies. Return the unopened packs by the end of the month",
            suggestions = Suggestions(
                merchants = listOf(Suggestion("BIGMART", PaperPosition(0, 0.05f)), Suggestion("Everything for the home and the garden", PaperPosition(0, 0.08f))),
                totals = listOf("171.02", "182.64", "11.62").map { Suggestion(it, PaperPosition(0, 0.75f)) },
                dates = listOf("2026-10-09", "2026-09-10").map { Suggestion(it, PaperPosition(0, 0.6f)) },
            ),
            tab = tab,
        ),
        addedOn = LocalDate.of(2026, 10, 10),
        today = LocalDate.of(2026, 11, 29),
    )

    /** [ui] with another total tapped and the note and merchant typed over. */
    fun changed(ui: EditorUi): EditorUi {
        val typed = ui.editor.copy(tab = EditorTab.NOTE).typed("Party supplies")
            .copy(tab = EditorTab.MERCHANT).typed("Bigmart, Station Yard")
        return ui.copy(editor = typed.copy(tab = EditorTab.TOTAL).suggestionTapped("182.64"))
    }

    val invalidAmount = editor(EditorTab.TOTAL).let { it.copy(editor = it.editor.typed("171.0.2").copy(isAmountInvalid = true)) }
}
