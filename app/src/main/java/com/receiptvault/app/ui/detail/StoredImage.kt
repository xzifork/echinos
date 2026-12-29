package com.receiptvault.app.ui.detail

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.exifinterface.media.ExifInterface
import com.receiptvault.app.data.ImageFormat
import java.io.File
import kotlin.math.max

/**
 * A page's image file, of which only a part at a time is decoded, in its own pixels: for an image so large that it is
 * shown shrunk. Nothing is written.
 */
internal class StoredImage private constructor(
    private val decoder: BitmapRegionDecoder,
    private val rotationDegrees: Int,
    private val isFlipped: Boolean,
) : AutoCloseable {

    private val width = decoder.width
    private val height = decoder.height

    /** The [region] of the file's pixels to decode, every [sample]th one; it is enough as long as [needed] lies in it. */
    data class Part(val region: Rect, val needed: Rect, val sample: Int)

    /** Where the file's pixels lie on the page shown at the size [page]: upright, as its EXIF orientation says. */
    fun onPage(page: Size): Matrix {
        // A mirrored orientation (2, 4, 5, 7) is a horizontal flip followed by its rotation.
        val matrix = Matrix().apply { setScale(if (isFlipped) -1f else 1f, 1f); postRotate(rotationDegrees.toFloat()) }
        val upright = RectF(0f, 0f, width.toFloat(), height.toFloat()).also(matrix::mapRect)
        matrix.postConcat(Matrix().apply { setRectToRect(upright, RectF(0f, 0f, page.width, page.height), Matrix.ScaleToFit.FILL) })
        return matrix
    }

    /**
     * What to decode to show [visible] of the page (which has the size [page] at 1×) at the zoom [scale] with at least one of
     * the file's pixels for each of the screen's, where it has as many. It reaches beyond the view, so that scrolling
     * seldom has to wait, but holds at most [MAX_PIXELS].
     */
    fun partFor(visible: ComposeRect, page: Size, scale: Float): Part {
        val onPage = onPage(page)
        val fromPage = Matrix().also(onPage::invert)
        val view = visible.toAndroidRectF().also(fromPage::mapRect)
        val sharpest = Integer.highestOneBit(max(1, (1 / (onPage.mapRadius(1f) * scale)).toInt()))
        return generateSequence(sharpest) { it * 2 }
            .flatMap { sample ->
                MARGINS.asSequence().map { Part(region = around(view, it, sample), needed = around(view, it / 2, sample), sample) }
            }
            .first { it.region.width().toLong() / it.sample * (it.region.height() / it.sample) <= MAX_PIXELS }
    }

    /** [view] and [margin] times its size beyond each side, as far as the image reaches. */
    private fun around(view: RectF, margin: Float, sample: Int): Rect {
        val dx = view.width() * margin
        val dy = view.height() * margin
        // Every sample lies at the same place in each part; WebP images are only decoded from even places.
        val step = 2 * sample
        return Rect(
            (view.left - dx).toInt().coerceAtLeast(0) / step * step,
            (view.top - dy).toInt().coerceAtLeast(0) / step * step,
            (view.right + dx).toInt().coerceAtMost(width - 1) + 1,
            (view.bottom + dy).toInt().coerceAtMost(height - 1) + 1,
        )
    }

    /** The pixels of [part], or null when they cannot be decoded. */
    fun decode(part: Part): Bitmap? = try {
        decoder.decodeRegion(part.region, BitmapFactory.Options().apply { inSampleSize = part.sample })?.also(Bitmap::prepareToDraw)
    } catch (e: OutOfMemoryError) {
        null
    }

    override fun close() = decoder.recycle()

    companion object {
        /** 64 MB. */
        const val MAX_PIXELS = 16_000_000L

        private val MARGINS = listOf(1 / 2f, 1 / 4f, 1 / 8f, 1 / 16f)

        /** Null when the image cannot be decoded in parts. */
        fun open(file: File): StoredImage? = try {
            val exif = ExifInterface(file)
            val canOpen = when (ImageFormat.ofFileName(file.name)) {
                // Whether the platform turns a PNG as its EXIF data say depends on the Android version; screenshots have none.
                ImageFormat.PNG -> exif.rotationDegrees == 0 && !exif.isFlipped
                // The platform turns a HEIC image as its container says, not as its EXIF data do, and keeps all of it in memory.
                ImageFormat.HEIC -> false
                else -> true
            }
            // The variant without isShareable, which Android ignores, needs Android 12.
            @Suppress("DEPRECATION")
            if (canOpen) StoredImage(BitmapRegionDecoder.newInstance(file.path, false), exif.rotationDegrees, exif.isFlipped) else null
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            // Corrupt metadata can declare a huge length.
            null
        }
    }
}
