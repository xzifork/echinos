package io.github.xzifork.echinos.ui.detail

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.xzifork.echinos.testutil.capturePixels
import io.github.xzifork.echinos.testutil.pngWithExifChunkLength
import io.github.xzifork.echinos.testutil.withExif
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A very long image is as sharp as its file, at 1× and zoomed. The files are real and go through the real decoders
 * (Robolectric's native graphics); they are covered with squares of 2 × 2 pixels, black or white at random, which are gone
 * as soon as the image is shown shrunk.
 *
 * Only one page at a time: when two images are the first ones decoded in a test process, at the same time, Robolectric's
 * native code can end the process ("JniConstants: Class not found: java/nio/FloatBuffer").
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class VeryLongImageTest {

    /** Each decode ends only when the test runs it. */
    private class PendingDecodes : CoroutineDispatcher() {
        val pending = mutableListOf<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) { pending += block }
        fun end(index: Int) = pending.removeAt(index).run()
    }

    private companion object {
        const val PAGE = "page"
        const val DESK = "desk"
        const val SQUARE = 2
        const val ZOOM = ZoomMath.DOUBLE_TAP_SCALE
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var file: File? by mutableStateOf(null)
    private var fraction by mutableFloatStateOf(0f)

    private fun isWhite(column: Int, row: Int) = ((column * 73_856_093) xor (row * 19_349_663)) * 83_492_791 ushr 31 == 0

    private fun squares(width: Int, height: Int, white: Int = Color.WHITE): Bitmap {
        val pixels = IntArray(width * height) { if (isWhite(it % width / SQUARE, it / width / SQUARE)) white else Color.BLACK }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun store(name: String, bitmap: Bitmap, format: Bitmap.CompressFormat, orientation: Int = ExifInterface.ORIENTATION_NORMAL): File {
        val bytes = ByteArrayOutputStream().also { bitmap.compress(format, 100, it) }.toByteArray()
        val extension = name.substringAfterLast('.')
        return File(composeRule.activity.filesDir, name).apply {
            writeBytes(
                if (orientation == ExifInterface.ORIENTATION_NORMAL) bytes
                else withExif(bytes, extension, mapOf(ExifInterface.TAG_ORIENTATION to "$orientation")),
            )
        }
    }

    private fun showPage() = composeRule.setContent { Page() }

    @Composable
    private fun Page() = EchinosTheme {
        ZoomablePage(
            file = file,
            contentDescription = "",
            isCurrent = true,
            isInView = true,
            onZoomedChange = {},
            modifier = Modifier.fillMaxSize().testTag(PAGE),
            showing = PaperPosition(0, fraction),
        )
    }

    /** The part of the squares in the middle of the view that have their colour, on a page of [image] pixels at [fraction]. */
    private fun rightSquares(image: Size, zoomed: Boolean): Float {
        val pixels = composeRule.onNodeWithTag(PAGE).capturePixels()
        val view = Size(pixels.width.toFloat(), pixels.height.toFloat())
        val page = ZoomMath.pageSize(image, view)
        val atOne = Zoom(1f, ZoomMath.offsetShowing(fraction, page, view))
        val zoom = if (zoomed) ZoomMath.transform(atOne, Offset.Unspecified, ZOOM, Offset.Zero, page, view) else atOne
        val visible = ZoomMath.visibleArea(zoom, page, view)
        val onScreen = page.width / image.width * zoom.scale
        var all = 0
        var right = 0
        for (row in 0 until (image.height / SQUARE).toInt()) {
            val y = (row + 0.5f) * SQUARE * onScreen - visible.top * zoom.scale
            // Without the fades at the edges.
            if (y < view.height * 0.1f || y > view.height * 0.9f) continue
            for (column in 0 until (image.width / SQUARE).toInt()) {
                val x = (column + 0.5f) * SQUARE * onScreen - visible.left * zoom.scale
                if (x < 2 || x > view.width - 2) continue
                all++
                if ((pixels[x.toInt(), y.toInt()].luminance() > 0.5f) == isWhite(column, row)) right++
            }
        }
        assertTrue("squares in view", all > 10_000)
        return right.toFloat() / all
    }

    /** Waits for the image's own pixels, which are decoded in the background. */
    private fun assertSharp(what: String, image: Size, zoomed: Boolean = false) {
        val end = System.currentTimeMillis() + 15_000
        var right = 0f
        while (System.currentTimeMillis() < end) {
            composeRule.waitForIdle()
            right = rightSquares(image, zoomed)
            if (right > 0.99f) return
            Thread.sleep(50)
        }
        throw AssertionError("$what: only $right of the squares have their colour")
    }

    private fun doubleTap() = composeRule.onNodeWithTag(PAGE).performTouchInput { doubleClick(center) }

    @Test
    fun aVeryLongScreenshot_isAsSharpAsItsFile_everywhere_andZoomed() {
        file = store("long.png", squares(1080, 12_288), Bitmap.CompressFormat.PNG)
        val image = Size(1080f, 12_288f)
        showPage()
        for (part in listOf(0f, 0.5f, 1f)) {
            fraction = part
            assertSharp("at $part", image)
            doubleTap()
            assertSharp("zoomed at $part", image, zoomed = true)
            doubleTap()
            assertSharp("back at $part", image)
        }
    }

    /** A photo is stored as the camera took it, with its orientation beside it. */
    @Test
    fun aTurnedOrMirroredImage_isAsSharp_andTheRightWayRound() {
        val upright = squares(540, 6_144)
        // What turns each stored image upright, as the EXIF standard says.
        val toUpright = mapOf(
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL to Matrix().apply { setScale(-1f, 1f) },
            ExifInterface.ORIENTATION_ROTATE_180 to Matrix().apply { setRotate(180f) },
            ExifInterface.ORIENTATION_FLIP_VERTICAL to Matrix().apply { setScale(1f, -1f) },
            ExifInterface.ORIENTATION_TRANSPOSE to Matrix().apply { setValues(floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)) },
            ExifInterface.ORIENTATION_ROTATE_90 to Matrix().apply { setRotate(90f) },
            ExifInterface.ORIENTATION_TRANSVERSE to Matrix().apply { setValues(floatArrayOf(0f, -1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)) },
            ExifInterface.ORIENTATION_ROTATE_270 to Matrix().apply { setRotate(270f) },
        )
        fraction = 0.3f
        showPage()
        for ((orientation, matrix) in toUpright) {
            val stored = Bitmap.createBitmap(upright, 0, 0, 540, 6_144, Matrix().also(matrix::invert), false)
            file = store("turned-$orientation.jpg", stored, Bitmap.CompressFormat.JPEG, orientation)
            assertSharp("orientation $orientation", Size(540f, 6_144f))
        }
        doubleTap()
        assertSharp("turned and zoomed", Size(540f, 6_144f), zoomed = true)
    }

    /** The whole image, which is not as sharp, does not show through the see-through squares, only the light desk. */
    @Test
    fun aSeeThroughWebp_isAsSharp() {
        file = store("long.webp", squares(540, 6_144, white = Color.TRANSPARENT), Bitmap.CompressFormat.WEBP_LOSSLESS)
        fraction = 0.7f
        showPage()
        assertSharp("webp", Size(540f, 6_144f))
    }

    /** Whatever the image and the screen, at every zoom: the view is covered, sharp enough, and little is in memory. */
    @Test
    fun whatIsDecoded_coversTheView_andStaysBounded() {
        val blank = Bitmap.createBitmap(4_000, 9_000, Bitmap.Config.RGB_565)
        val stored = StoredImage.open(store("size.png", blank, Bitmap.CompressFormat.PNG))!!
        for (view in listOf(Size(990f, 1_700f), Size(1_350f, 2_300f), Size(2_400f, 1_400f), Size(660f, 300f))) {
            val page = ZoomMath.pageSize(Size(4_000f, 9_000f), view)
            var scale = 1f
            while (scale <= ZoomMath.MAX_SCALE) {
                for (part in listOf(0f, 0.37f, 1f)) {
                    val zoom = Zoom(scale, ZoomMath.clampOffset(Offset(0f, page.height * scale * (0.5f - part)), scale, page, view))
                    val visible = ZoomMath.visibleArea(zoom, page, view)
                    val decoded = stored.partFor(visible, page, scale)
                    val filePixels = 4_000 / page.width
                    val inView = Rect(
                        (visible.left * filePixels).roundToInt().coerceAtLeast(0), (visible.top * filePixels).roundToInt().coerceAtLeast(0),
                        (visible.right * filePixels).roundToInt().coerceAtMost(4_000), (visible.bottom * filePixels).roundToInt().coerceAtMost(9_000),
                    )
                    val what = "$view at $scale and $part: $decoded"
                    assertTrue(what, decoded.region.contains(decoded.needed) && decoded.needed.contains(inView))
                    val pixels = decoded.region.width().toLong() * decoded.region.height() / decoded.sample / decoded.sample
                    assertTrue(what, pixels <= StoredImage.MAX_PIXELS * 1.01)
                    assertTrue(what, decoded.sample == 1 || filePixels / scale / decoded.sample > 0.95f)
                }
                scale += 0.13f
            }
        }
        stored.close()
    }

    /** The part in view is sharp, also after a scroll, while the whole image is not yet, and is decoded without the rest. */
    @Test
    fun thePartInView_doesNotWaitForTheWholeImage() {
        val decodes = PendingDecodes()
        val image = Size(1080f, 12_288f)
        file = store("long.png", squares(1080, 12_288), Bitmap.CompressFormat.PNG)
        composeRule.setContent { CompositionLocalProvider(LocalDecodeDispatcher provides decodes) { Page() } }
        fraction = 0.5f
        composeRule.waitForIdle()
        decodes.end(0)
        composeRule.waitForIdle()
        assertEquals("the whole image, shrunk, and beside it the part in view", 2, decodes.pending.size)
        repeat(2) { decodes.end(0) }
        composeRule.waitForIdle()
        assertTrue(rightSquares(image, zoomed = false) > 0.99f)
        assertEquals("the whole image is not decoded in full yet", 1, decodes.pending.size)

        fraction = 1f
        composeRule.waitForIdle()
        decodes.end(1)
        composeRule.waitForIdle()
        assertTrue(rightSquares(image, zoomed = false) > 0.99f)

        StoredImage.open(file!!)!!.use { stored ->
            val view = Size(990f, 1_700f)
            val page = ZoomMath.pageSize(stored.size, view)
            val part = stored.partFor(ComposeRect(Offset(0f, page.height / 2), view), page, 1f)
            assertTrue("$part", part.region.height() < 12_288 / 3)
        }
    }

    /** Nothing stands beside a desk that is still empty. */
    @Test
    fun theScrollBar_showsOnlyWithThePage() {
        val decodes = PendingDecodes()
        file = store("long.png", squares(1080, 12_288), Bitmap.CompressFormat.PNG)
        composeRule.setContent {
            CompositionLocalProvider(LocalDecodeDispatcher provides decodes) {
                Box(Modifier.fillMaxSize().testTag(DESK).padding(end = 20.dp)) { Page() }
            }
        }
        fun isBarShown(): Boolean {
            composeRule.waitForIdle()
            val pixels = composeRule.onNodeWithTag(DESK).capturePixels()
            val x = pixels.width - with(composeRule.density) { 16.dp.roundToPx() }
            return (0 until pixels.height).map { pixels[x, it] }.distinct().size > 1
        }
        assertFalse("before the file is open", isBarShown())
        decodes.end(0)
        assertFalse("before anything of the page is decoded", isBarShown())
        decodes.end(0)
        assertTrue("with the page", isBarShown())
    }

    /** In either order: a part of the view takes memory only until the whole page is as sharp. */
    @Test
    fun onceThePageIsSharp_thePartInViewIsLetGo() {
        val stored = StoredImage.open(store("long.png", squares(1080, 12_288), Bitmap.CompressFormat.PNG))!!
        val page = ZoomMath.pageSize(stored.size, Size(990f, 1_700f))
        val part = stored.partFor(ComposeRect(Offset.Zero, Size(990f, 1_700f)), page, 1f)
        for (isViewLast in listOf(false, true)) {
            val decodes = PendingDecodes()
            val decoded = DecodedPage(stored, decodes)
            val job = CoroutineScope(Dispatchers.Unconfined).launch { decoded.load(flowOf(part)) }
            assertFalse(decoded.isShown)
            // The whole image, shrunk, and beside it the part in view.
            assertEquals(2, decodes.pending.size)
            decodes.end(if (isViewLast) 0 else 1)
            assertTrue(decoded.isShown)
            while (decodes.pending.isNotEmpty()) decodes.end(if (isViewLast) decodes.pending.lastIndex else 0)
            assertTrue(job.isCompleted)
            assertEquals(1, decoded.whole!!.part.sample)
            assertNull("the part in view, last: $isViewLast", decoded.view)
        }
        stored.close()
    }

    /** Whatever the decoder throws (here because it is closed), so the page says that it cannot be shown and the app stays open. */
    @Test
    fun aPartThatFailsToDecode_isNull() {
        val stored = StoredImage.open(store("closed.png", squares(20, 40), Bitmap.CompressFormat.PNG))!!
        stored.close()
        assertNull(stored.decode(stored.wholes.first()))
    }

    /** What cannot be decoded in parts is decoded whole, upright, and shown. */
    @Test
    fun anImageThatCannotBeDecodedInParts_isShownWhole() {
        fraction = 0.3f
        showPage()
        // Robolectric has no HEIC decoder: a WebP under a HEIC page's name.
        file = store("page.heic", squares(540, 4_000), Bitmap.CompressFormat.WEBP_LOSSLESS)
        assertSharp("only whole", Size(540f, 4_000f))
    }

    @Test
    fun whichImagesCannotBeDecodedInParts() {
        assertNull(StoredImage.open(File(composeRule.activity.filesDir, "missing.jpg")))
        val png = store("turned.png", squares(20, 40), Bitmap.CompressFormat.PNG, ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(90, ExifInterface(png).rotationDegrees)
        assertNull(StoredImage.open(png))
        // Robolectric has no HEIC decoder: a JPEG it could decode in parts, under a HEIC page's name.
        assertNull(StoredImage.open(store("page.heic", squares(20, 40), Bitmap.CompressFormat.JPEG)))
        // ExifInterface runs out of memory on it.
        val hostile = File(composeRule.activity.filesDir, "hostile.png").apply { writeBytes(pngWithExifChunkLength(0x7FFF_FFF0)) }
        assertNull(StoredImage.open(hostile))
    }
}
