package io.github.xzifork.echinos.ui.detail

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.xzifork.echinos.testutil.capturePixels
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Scrolling and zooming before the page is decoded in full: every frame shows the right part of it, blurred at worst, and
 * nothing moves when the sharp pixels come. The files are real and go through the real decoders; when a decode ends is up to
 * the test. They are covered with soft spots, no two places alike, so a frame that is blurred differs little from the sharp
 * one, and a shifted or empty one a lot.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class PageSmoothnessTest {

    private companion object {
        const val PAGE = "page"
        const val SPOT = 24
    }

    /** Ends each decode [frames] frames after it began. */
    private class SlowDecoding(private val frames: Int) : CoroutineDispatcher() {
        private val running = mutableListOf<Pair<Int, Runnable>>()
        private var now = 0

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            running += now + frames to block
        }

        fun onFrame() {
            now++
            running.filter { it.first <= now }.forEach { running.remove(it); it.second.run() }
        }

        /** The oldest decode ends. */
        fun endOne() = running.removeAt(0).second.run()
        val count get() = running.size
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var file: File? by mutableStateOf(null)
    private var fraction by mutableFloatStateOf(0f)
    private var decoding by mutableStateOf(SlowDecoding(0))

    private fun spots(width: Int, height: Int): Bitmap {
        val columns = width / SPOT + 2
        val random = Random(1)
        val spots = FloatArray(columns * (height / SPOT + 2)) { random.nextFloat() }
        val pixels = IntArray(width * height) {
            val x = (it % width).toFloat() / SPOT
            val y = (it / width).toFloat() / SPOT
            val i = y.toInt() * columns + x.toInt()
            val dx = x % 1
            val dy = y % 1
            val value = (spots[i] * (1 - dx) + spots[i + 1] * dx) * (1 - dy) + (spots[i + columns] * (1 - dx) + spots[i + columns + 1] * dx) * dy
            (value * 255).toInt().let { v -> Color.rgb(v, v, v) }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun store(name: String, image: Bitmap, format: Bitmap.CompressFormat) =
        File(composeRule.activity.filesDir, name).apply { outputStream().use { image.compress(format, 100, it) } }

    private fun showPage() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDecodeDispatcher provides decoding) {
                EchinosTheme {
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
            }
        }
    }

    private fun touch(gesture: TouchInjectionScope.() -> Unit) = composeRule.onNodeWithTag(PAGE).performTouchInput(gesture)

    private class Frame(pixels: PixelMap) {
        val width = pixels.width
        val height = pixels.height
        private val light = ByteArray(width * height) { (pixels[it % width, it / width].red * 255).toInt().toByte() }
        operator fun get(x: Int, y: Int): Float = light[y * width + x].toUByte().toInt() / 255f
    }

    private fun frame() = Frame(composeRule.onNodeWithTag(PAGE).capturePixels())

    /** How far [this] lies beside [sharp], in pixels to the right and down, and how much the worst 16 × 16 of them differ. */
    private fun Frame.beside(sharp: Frame): Triple<Double, Double, Double> {
        // The least squares of: the difference is the slope times the shift.
        var xx = 0.0; var xy = 0.0; var yy = 0.0; var xd = 0.0; var yd = 0.0
        var worst = 0.0
        for (top in 16 until height - 32 step 16) for (left in 16 until width - 32 step 16) {
            var difference = 0.0
            for (y in top until top + 16 step 4) for (x in left until left + 16 step 4) {
                val dx = (sharp[x + 1, y] - sharp[x - 1, y]) / 2.0
                val dy = (sharp[x, y + 1] - sharp[x, y - 1]) / 2.0
                val d = (sharp[x, y] - this[x, y]).toDouble()
                xx += dx * dx; xy += dx * dy; yy += dy * dy; xd += dx * d; yd += dy * d
                difference += abs(d) / 16
            }
            worst = maxOf(worst, difference)
        }
        val determinant = xx * yy - xy * xy
        return Triple((xd * yy - yd * xy) / determinant, (yd * xx - xd * xy) / determinant, worst)
    }

    private fun assertSame(what: String, shown: Frame, sharp: Frame) {
        val (right, down, worst) = shown.beside(sharp)
        val found = "%s: %.2f to the right, %.2f down, at most %.3f different".format(what, right, down, worst)
        assertTrue(found, maxOf(abs(right), abs(down)) < 0.15 && worst < 0.07)
    }

    private fun endOne() {
        decoding.endOne()
        composeRule.waitForIdle()
    }

    private fun TouchInjectionScope.doubleTap() { down(center); up(); advanceEventTime(100); down(center); up() }

    /** Shrunk to a half and to a quarter; the sizes are no multiples of either. */
    @Test
    fun theShrunkAndTheSharpImage_lieOnEachOther() {
        showPage()
        val formats = mapOf("jpg" to Bitmap.CompressFormat.JPEG, "png" to Bitmap.CompressFormat.PNG, "webp" to Bitmap.CompressFormat.WEBP_LOSSLESS)
        val spots = listOf(spots(1_083, 4_001), spots(2_163, 8_191))
        for ((extension, format) in formats) for (bitmap in spots) {
            val size = "${bitmap.width} x ${bitmap.height}"
            val image = store("$size.$extension", bitmap, format)
            for ((zoomed, part) in listOf(false to 0f, true to 0.43f, true to 1f)) {
                file = null
                composeRule.waitForIdle()
                fraction = part
                file = image
                composeRule.waitForIdle()
                endOne()
                if (zoomed) touch { doubleTap() }
                composeRule.waitForIdle()
                endOne()
                val shrunk = frame()
                while (decoding.count > 0) endOne()
                assertSame("$size $extension at $part, zoomed: $zoomed", shrunk, frame())
            }
        }
    }

    /** The frames of [gesture] on the page, [zoomed] or at 1×, each decode ending [slowness] frames after it began. */
    private fun frames(image: File, slowness: Int, zoomed: Boolean, gesture: TouchInjectionScope.() -> Unit): Sequence<Frame> {
        decoding = SlowDecoding(slowness)
        file = image
        fun next() {
            composeRule.mainClock.advanceTimeByFrame()
            decoding.onFrame()
            composeRule.waitForIdle()
        }
        // The file is opened and the whole page decoded.
        repeat(30) { next() }
        if (zoomed) {
            touch { doubleTap() }
            repeat(40) { next() }
        }
        touch(gesture)
        return generateSequence { next(); frame() }.take(50)
    }

    private fun assertRightInEveryFrame(name: String, spots: Bitmap, zoomed: Boolean = false, gesture: TouchInjectionScope.() -> Unit) {
        composeRule.mainClock.autoAdvance = false
        fraction = 0.1f
        showPage()
        val image = store("page.png", spots, Bitmap.CompressFormat.PNG)
        val sameImage = image.copyTo(File(composeRule.activity.filesDir, "same.png"))
        val sharp = frames(image, slowness = 0, zoomed, gesture).toList()
        frames(sameImage, slowness = 12, zoomed, gesture).forEachIndexed { i, shown -> assertSame("$name, frame $i", shown, sharp[i]) }
        // It did move.
        assertTrue(name, sharp.first().beside(sharp.last()).third > 0.2)
    }

    /** On an image too large to keep in memory in full: a part of the view is decoded all the time. */
    @Test
    fun aFastFling_showsTheRightPart_inEveryFrame() =
        assertRightInEveryFrame("fling", spots(1_083, 16_001)) { swipeUp(durationMillis = 60) }

    @Test
    fun aFastFlingWhileZoomed_showsTheRightPart_inEveryFrame() =
        assertRightInEveryFrame("zoomed fling", spots(1_083, 16_001), zoomed = true) { swipeUp(durationMillis = 60) }

    /** On an image with more pixels than the screen: it gets sharper as it is zoomed. */
    @Test
    fun aZoom_showsTheRightPart_inEveryFrame() = assertRightInEveryFrame("zoom", spots(2_163, 8_191)) { doubleTap() }
}
