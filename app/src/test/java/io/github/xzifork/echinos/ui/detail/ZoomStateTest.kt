package io.github.xzifork.echinos.ui.detail

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a page shows when its view gets smaller, as when the keyboard opens for a note: nothing places the page then. */
class ZoomStateTest {
    private val view = Size(379f, 640f)
    private val viewAboveTheKeyboard = Size(379f, 330f)

    /** A receipt that [view] shows whole, but that has the full width and scrolls above the keyboard. */
    private val state = ZoomState().apply {
        onContainerSize(view)
        onImageSize(Size(900f, 1755f))
    }

    private fun zoomBy(factor: Float, pan: Offset = Offset.Zero) = runBlocking {
        state.transformableState.transform { transformBy(factor, pan) }
    }

    /** Which part of the page is in the middle of [container] (0 its top, 1 its end). */
    private fun inTheMiddle(container: Size): Float {
        val content = ZoomMath.pageSize(state.imageSize, container)
        return ZoomMath.visibleArea(state.zoom, content, container).center.y / content.height
    }

    @Test
    fun aZoomedPage_keepsWhatIsInTheMiddle() {
        zoomBy(5f, pan = Offset(0f, -900f))
        val before = inTheMiddle(view)
        assertTrue("$before", before > 0.75f)

        state.onContainerSize(viewAboveTheKeyboard)
        assertEquals(5f, state.zoom.scale)
        assertEquals(before, inTheMiddle(viewAboveTheKeyboard), 0.001f)

        state.onContainerSize(view)
        assertEquals(before, inTheMiddle(view), 0.001f)
    }

    @Test
    fun aPageShownWhole_startsAtItsTop_alsoAfterAZoom() {
        zoomBy(2.5f)
        zoomBy(1 / 2.5f)
        assertEquals(Zoom.NONE, state.zoom)

        state.onContainerSize(viewAboveTheKeyboard)
        assertTrue(state.scrolls)
        assertEquals(0f, state.restAbove)
    }
}
