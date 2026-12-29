package com.receiptvault.app.ui.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.receiptvault.app.testutil.ThemeWithFakeImages
import com.receiptvault.app.testutil.capturePixels
import com.receiptvault.app.testutil.detailActions
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.testutil.withImage
import com.receiptvault.app.ui.theme.LightReceiptVaultColors
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How a zoomed page moves, on the whole receipt screen. Where it is, its scroll bars show. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class ZoomedPageTest {

    private companion object {
        const val PAPER = 1600
        const val LONG_PAPER = 2600
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var editor by mutableStateOf<EditorUi?>(null)

    private fun showPages(imageHeight: Int = PAPER) {
        val image = fakeReceiptBitmap(width = 900, height = imageHeight)
        val receipt = DetailSamples.scanTwoPages.withImage(image)
        composeRule.setContent {
            ThemeWithFakeImages(image) {
                ReceiptDetailScreen(receipt = receipt, isWriting = false, editor = editor, actions = detailActions())
            }
        }
        composeRule.waitForIdle()
    }

    private fun touch(gesture: TouchInjectionScope.() -> Unit) =
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput(gesture)

    private fun doubleTap() {
        touch { down(center); up(); advanceEventTime(100); down(center); up() }
        waitFrames(60)
        composeRule.waitForIdle()
    }

    /** Moves a finger by [by] within [millis] and lets go of it, or only [holds] it. */
    private fun drag(by: Offset, millis: Long, holds: Boolean = false) = touch {
        val steps = millis / 10
        down(center - by / 2f)
        repeat(steps.toInt()) { moveBy(by / steps.toFloat(), delayMillis = 10) }
        if (!holds) up()
    }

    private fun waitFrames(count: Int) = repeat(count) { composeRule.mainClock.advanceTimeByFrame() }

    private data class Bar(val start: Int, val length: Int)

    /** The bar at the right and the one below; null: there is none. */
    private data class Bars(val right: Bar?, val below: Bar?)

    private fun bars(): Bars {
        val pixels = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).capturePixels()
        fun px(dp: Int) = with(composeRule.density) { dp.dp.roundToPx() }
        fun bar(length: Int, isBar: (Int) -> Boolean) =
            (0 until length).filter(isBar).takeIf { it.isNotEmpty() }?.let { Bar(it.first(), it.last() - it.first() + 1) }
        val desk = LightReceiptVaultColors.desk
        // In the middle of the bars, 4 dp beside the page.
        return Bars(
            right = bar(pixels.height) { pixels[pixels.width - px(12), it] != desk },
            below = bar(pixels.width) { pixels[it, pixels.height - px(40)] != desk },
        )
    }

    @Test
    fun aBarShows_forEachDirectionInWhichThePageIsLarger() {
        showPages()
        assertEquals("it fits", Bars(null, null), bars())
        doubleTap()
        val zoomed = bars()
        assertTrue("$zoomed", zoomed.right != null && zoomed.below != null)
        doubleTap()
        assertEquals("back at 1x", Bars(null, null), bars())
    }

    @Test
    fun aLongPage_hasItsBarBelow_onlyWhileZoomed() {
        showPages(LONG_PAPER)
        val atOne = bars()
        assertNull(atOne.below)
        doubleTap()
        val zoomed = bars()
        assertTrue("$zoomed", zoomed.below != null && zoomed.right!!.length < atOne.right!!.length)
    }

    @Test
    fun afterAFlick_itGlidesOn_inBothDirections() {
        showPages()
        doubleTap()
        composeRule.mainClock.autoAdvance = false
        drag(Offset(-100f, -200f), millis = 60)
        waitFrames(1)
        val letGo = bars()
        waitFrames(8)
        val gliding = bars()
        waitFrames(200)
        val still = bars()
        assertTrue("$letGo, $gliding", gliding.right!!.start > letGo.right!!.start + 5 && gliding.below!!.start > letGo.below!!.start + 5)
        assertTrue("$gliding, $still", still.right!!.start > gliding.right.start && still.below!!.start >= gliding.below!!.start)
        assertEquals(still, bars().also { waitFrames(5) })
    }

    /** Up and down as at 1x: the same flick takes a long page as far. */
    @Test
    fun itGlidesAsFar_asALongPageScrolls() {
        showPages(LONG_PAPER)
        fun flicked(): Float {
            val viewer = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).fetchSemanticsNode().size.height
            val view = viewer - with(composeRule.density) { (12 + 44).dp.toPx() }
            val before = bars()
            drag(Offset(0f, -100f), millis = 60)
            composeRule.waitForIdle()
            // A pixel of the bar is as many of the page as the page is longer than the view.
            return (bars().right!!.start - before.right!!.start) * view / before.right.length
        }
        val atOne = flicked()
        doubleTap()
        val zoomed = flicked()
        assertTrue("$atOne at 1x, $zoomed zoomed", atOne > 150 && abs(zoomed - atOne) < 15)
    }

    @Test
    fun aDragHeldStill_isNoFlick() {
        showPages()
        doubleTap()
        drag(Offset(-100f, -200f), millis = 200, holds = true)
        composeRule.waitForIdle()
        val held = bars()
        touch { advanceEventTime(100); up() }
        composeRule.waitForIdle()
        assertEquals(held, bars())
    }

    /** At its left edge a flick to the right goes nowhere, not to the page before or after either; down it glides on. */
    @Test
    fun atOneEdge_itGlidesOnAlongIt_andDoesNotChangePage() {
        showPages()
        doubleTap()
        repeat(3) { drag(Offset(400f, 0f), millis = 60); composeRule.waitForIdle() }
        val atTheEdge = bars()
        composeRule.mainClock.autoAdvance = false
        drag(Offset(200f, -200f), millis = 60)
        waitFrames(1)
        val letGo = bars()
        waitFrames(200)
        assertEquals("at the edge", atTheEdge.below, bars().below)
        assertTrue("along it", bars().right!!.start > letGo.right!!.start + 10)
        composeRule.mainClock.autoAdvance = true
        repeat(4) { drag(Offset(-600f, 0f), millis = 60); composeRule.waitForIdle() }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("1 / 2")
        assertTrue("still zoomed", bars().below != null)
    }

    /** That touch does nothing else: with the next one it is no double tap. */
    @Test
    fun aTouch_stopsIt() {
        showPages()
        doubleTap()
        composeRule.mainClock.autoAdvance = false
        drag(Offset(0f, -200f), millis = 60)
        waitFrames(3)
        touch { down(center) }
        waitFrames(1)
        val stopped = bars()
        waitFrames(10)
        assertEquals("held", stopped, bars())
        touch { up(); advanceEventTime(100); down(center); up() }
        waitFrames(60)
        assertEquals("tapped", stopped, bars())
    }

    /** A second finger can join a drag to zoom; the page then stays where the fingers let go of it. */
    @Test
    fun aDrag_canBecomeAPinch_whichIsNoFlick() {
        showPages()
        doubleTap()
        val before = bars()
        drag(Offset(-50f, -100f), millis = 60, holds = true)
        composeRule.mainClock.autoAdvance = false
        touch {
            down(1, center + Offset(100f, 100f))
            repeat(6) { updatePointerBy(0, Offset(-15f, -15f)); updatePointerBy(1, Offset(15f, 15f)); move(10) }
            up(1)
            moveBy(0, Offset(-15f, -15f), 10)
            up(0)
        }
        waitFrames(1)
        val pinched = bars()
        assertTrue("$before, $pinched", pinched.right!!.length < before.right!!.length * 0.8f)
        waitFrames(60)
        assertEquals(pinched, bars())
    }

    /** Whether at 1x or zoomed: a page still moving when the editor opens shows the editor's value. */
    @Test
    fun theEditorsValue_isShown_onAMovingPageToo() {
        showPages(LONG_PAPER)
        fun setEditor(shown: EditorUi?) {
            editor = shown
            composeRule.waitForIdle()
            waitFrames(200)
        }
        fun shownByTheEditor(): Bars {
            setEditor(DetailSamples.editor(EditorTab.TOTAL))
            return bars().also { setEditor(null) }
        }
        composeRule.mainClock.autoAdvance = false
        val atRest = shownByTheEditor()
        for (zoomed in listOf(false, true)) {
            if (zoomed) doubleTap()
            drag(Offset(0f, 200f), millis = 60)
            waitFrames(3)
            assertEquals("zoomed: $zoomed", atRest, shownByTheEditor())
        }
    }
}
