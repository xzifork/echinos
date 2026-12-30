package io.github.xzifork.echinos.ui.detail

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.xzifork.echinos.testutil.ThemeWithFakeImages
import io.github.xzifork.echinos.testutil.capturePixels
import io.github.xzifork.echinos.testutil.detailActions
import io.github.xzifork.echinos.testutil.withImage
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How a zoomed page moves, on the whole receipt screen. Its image tells by its colours which part of it shows. */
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

    /** Redder to the right and greener to the bottom. */
    private fun ramps(width: Int, height: Int): Bitmap {
        val pixels = IntArray(width * height) { Color.rgb(it % width * 255 / width, it / width * 255 / height, 0) }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun showPages(imageHeight: Int = PAPER) {
        val image = ramps(width = 900, height = imageHeight)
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

    /** The place of the page in the middle of the view, and how much of its height shows, as parts of the page. */
    private data class Shown(val x: Float, val y: Float, val height: Float)

    private fun shown(): Shown {
        val pixels = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).capturePixels()
        val view = view()
        val center = view.center.round()
        // Around the middle, without the fades at the edges; the mean of many pixels is finer than one colour.
        val across = view.width.toInt() / 4
        val down = view.height.toInt() / 4
        val x = (-across until across).map { pixels[center.x + it, center.y].red }.average()
        val above = (-down until 0).map { pixels[center.x, center.y + it].green }.average()
        val below = (0 until down).map { pixels[center.x, center.y + it].green }.average()
        return Shown(x.toFloat(), ((above + below) / 2).toFloat(), ((below - above) * 4).toFloat())
    }

    /** The page's place in the pager, between its gutters and above the pill. */
    private fun view(): Rect {
        val size = composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).fetchSemanticsNode().size
        return with(composeRule.density) { Rect(16.dp.toPx(), 12.dp.toPx(), size.width - 16.dp.toPx(), size.height - 44.dp.toPx()) }
    }

    @Test
    fun afterAFlick_itGlidesOn_inBothDirections() {
        showPages()
        doubleTap()
        composeRule.mainClock.autoAdvance = false
        drag(Offset(-100f, -200f), millis = 60)
        waitFrames(1)
        val letGo = shown()
        waitFrames(8)
        val gliding = shown()
        waitFrames(200)
        val still = shown()
        assertTrue("$letGo, $gliding", gliding.x > letGo.x + 0.01f && gliding.y > letGo.y + 0.01f)
        assertTrue("$gliding, $still", still.x > gliding.x && still.y > gliding.y)
    }

    /** Up and down as at 1x: the same flick takes a long page as far, but for the few pixels until a drag begins. */
    @Test
    fun itGlidesAsFar_asALongPageScrolls() {
        showPages(LONG_PAPER)
        fun flicked(): Float {
            val before = shown()
            drag(Offset(0f, -100f), millis = 60)
            composeRule.waitForIdle()
            return (shown().y - before.y) / before.height * view().height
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
        val held = shown()
        touch { advanceEventTime(100); up() }
        composeRule.waitForIdle()
        assertEquals(held, shown())
    }

    /** Android takes a touch away, for example for its own back or home gesture: the finger did not let go of the page. */
    @Test
    fun aTouchThatAndroidTakesAway_isNoFlick() {
        showPages()
        doubleTap()
        composeRule.mainClock.autoAdvance = false
        drag(Offset(-100f, -200f), millis = 60, holds = true)
        waitFrames(1)
        val taken = shown()
        touch { cancel() }
        waitFrames(60)
        assertEquals(taken, shown())
    }

    /** At its left edge a flick to the right goes nowhere, not to the page before or after either; down it glides on. */
    @Test
    fun atOneEdge_itGlidesOnAlongIt_andDoesNotChangePage() {
        showPages()
        doubleTap()
        repeat(3) { drag(Offset(400f, 0f), millis = 60); composeRule.waitForIdle() }
        val atTheEdge = shown()
        composeRule.mainClock.autoAdvance = false
        drag(Offset(200f, -200f), millis = 60)
        waitFrames(1)
        val letGo = shown()
        waitFrames(200)
        assertEquals("at the edge", atTheEdge.x, shown().x)
        assertTrue("along it", shown().y > letGo.y + 0.01f)
        composeRule.mainClock.autoAdvance = true
        repeat(4) { drag(Offset(-600f, 0f), millis = 60); composeRule.waitForIdle() }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("1 / 2")
        assertEquals("still zoomed", atTheEdge.height, shown().height, 0.01f)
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
        val stopped = shown()
        waitFrames(10)
        assertEquals("held", stopped, shown())
        touch { up(); advanceEventTime(100); down(center); up() }
        waitFrames(60)
        assertEquals("tapped", stopped, shown())
    }

    /** Two fingers move apart until the page is hardly larger, and by [more] pixels each; it zooms once they passed the slop. */
    private fun holdPinch(more: Int) = touch {
        down(0, center - Offset(200f, 0f))
        down(1, center + Offset(200f, 0f))
        repeat((viewConfiguration.touchSlop.toInt() + more) / 5 + 1) { updatePointerBy(0, Offset(-5f, 0f)); updatePointerBy(1, Offset(5f, 0f)); move(10) }
    }

    /** Hardly visible, it would stop the page swipes. */
    @Test
    fun aSlightZoom_goesBackTo1x_andThePagesSwipe() {
        showPages()
        val atOne = shown()
        holdPinch(more = 0)
        composeRule.waitForIdle()
        val zoom = atOne.height / shown().height
        assertTrue("$zoom", zoom > 1.01f && zoom < ZoomMath.MIN_ZOOMED_SCALE)
        touch { up(0); up(1) }
        composeRule.waitForIdle()
        assertEquals(atOne, shown())
        drag(Offset(-600f, 0f), millis = 60)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("2 / 2")
    }

    @Test
    fun aZoomThatIsMeant_stays() {
        showPages()
        val atOne = shown()
        holdPinch(more = 30)
        composeRule.waitForIdle()
        val held = shown()
        assertTrue("${atOne.height / held.height}", atOne.height / held.height > 1.1f)
        touch { up(0); up(1) }
        composeRule.waitForIdle()
        assertEquals(held, shown())
    }

    /** A second finger can join a drag to zoom; the page then stays where the fingers let go of it. */
    @Test
    fun aDrag_canBecomeAPinch_whichIsNoFlick() {
        showPages()
        doubleTap()
        val before = shown()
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
        val pinched = shown()
        assertTrue("$before, $pinched", pinched.height < before.height * 0.8f)
        waitFrames(60)
        assertEquals(pinched, shown())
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
        fun shownByTheEditor(): Shown {
            setEditor(DetailSamples.editor(EditorTab.TOTAL))
            return shown().also { setEditor(null) }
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
