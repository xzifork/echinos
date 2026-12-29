package com.receiptvault.app.ui.detail

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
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
 * A page's image file, open to be decoded part by part: its size comes from the file's header, its pixels only when they
 * are asked for ([open]). One that the platform cannot decode that way has a single part, all of it, decoded at once
 * ([decodeWhole]). Nothing is written.
 */
internal class StoredImage private constructor(
    /** The size of the pixels as they are stored. */
    private val width: Int,
    private val height: Int,
    /** Turns and mirrors them as the EXIF orientation says. */
    private val toUpright: Matrix,
    private val decoder: BitmapRegionDecoder?,
    private val decoded: Bitmap?,
) : AutoCloseable {

    private val upright = RectF(0f, 0f, width.toFloat(), height.toFloat()).also(toUpright::mapRect)

    /** The size of the image, upright. */
    val size = Size(upright.width(), upright.height())

    /** The [region] of the stored pixels, every [sample]th one of them; it does for a view as long as [needed] lies in it. */
    data class Part(val region: Rect, val needed: Rect, val sample: Int) {
        /** Whether this part shows what [other] is for, at least as sharp. */
        fun covers(other: Part): Boolean = sample <= other.sample && region.contains(other.needed)
    }

    /** The whole image, as sharp as it fits in a bitmap of [MAX_SIDE]. */
    val whole: Part = Rect(0, 0, width, height).let { all ->
        Part(all, all, generateSequence(1) { it * 2 }.first { max(width, height) <= MAX_SIDE.toLong() * it })
    }

    /** Where the stored pixels lie on the page shown at the size [page]. */
    fun onPage(page: Size): Matrix = Matrix(toUpright).apply {
        postConcat(Matrix().apply { setRectToRect(upright, RectF(0f, 0f, page.width, page.height), Matrix.ScaleToFit.FILL) })
    }

    /**
     * What to decode to show [visible] of the page (which has the size [page] at 1×) at the zoom [scale] with at least one of
     * the stored pixels for each of the screen's, where there are as many. It reaches beyond the view, so that scrolling
     * seldom has to wait, but holds at most [MAX_PIXELS].
     */
    fun partFor(visible: ComposeRect, page: Size, scale: Float): Part {
        if (decoder == null) return whole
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
    fun decode(part: Part): Bitmap? {
        if (decoder == null) return decoded
        return try {
            val pixels = decoder.decodeRegion(part.region, BitmapFactory.Options().apply { inSampleSize = part.sample }) ?: return null
            // Moved to the graphics memory here, so that the first frame with it does not wait for that; if there is no room
            // for it there, it is drawn from where it is.
            if (max(pixels.width, pixels.height) > MAX_SIDE) return pixels
            pixels.copy(Bitmap.Config.HARDWARE, false)?.also { pixels.recycle() } ?: pixels
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    override fun close() {
        decoder?.recycle()
    }

    companion object {
        /** 64 MB. */
        const val MAX_PIXELS = 16_000_000L

        /** The longest side of a bitmap that every phone's graphics memory takes. */
        private const val MAX_SIDE = 4096

        private val MARGINS = listOf(1 / 2f, 1 / 4f, 1 / 8f, 1 / 16f)

        /** Opens [file] to decode parts of it; null when that cannot be done, or not without holding all of it in memory. */
        fun open(file: File): StoredImage? = orNull {
            val format = ImageFormat.ofFileName(file.name)
            // The platform turns a HEIC image as its container says, not as its EXIF data do, and keeps all of it in memory.
            if (format == ImageFormat.HEIC) return null
            val exif = ExifInterface(file)
            val isTurned = exif.rotationDegrees != 0 || exif.isFlipped
            // Whether the platform turns a PNG as its EXIF data say depends on the Android version; screenshots have none.
            if (format == ImageFormat.PNG && isTurned) return null
            // A mirrored orientation (2, 4, 5, 7) is a horizontal flip followed by its rotation.
            val toUpright = Matrix().apply { setScale(if (exif.isFlipped) -1f else 1f, 1f); postRotate(exif.rotationDegrees.toFloat()) }
            // The variant without isShareable, which Android ignores, needs Android 12.
            @Suppress("DEPRECATION")
            val decoder = BitmapRegionDecoder.newInstance(file.path, false)
            StoredImage(decoder.width, decoder.height, toUpright, decoder, decoded = null)
        }

        /** Decodes all of [file] at once, for one that [open] cannot open; the platform turns it upright itself. Null when it cannot. */
        fun decodeWhole(file: File): StoredImage? = orNull {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val longest = max(info.size.width, info.size.height)
                if (longest > MAX_SIDE) {
                    decoder.setTargetSize(
                        (info.size.width.toLong() * MAX_SIDE / longest).toInt().coerceAtLeast(1),
                        (info.size.height.toLong() * MAX_SIDE / longest).toInt().coerceAtLeast(1),
                    )
                }
                // A damaged image is shown as far as it goes.
                decoder.setOnPartialImageListener { true }
            }
            StoredImage(bitmap.width, bitmap.height, Matrix(), decoder = null, bitmap)
        }

        private inline fun orNull(open: () -> StoredImage?): StoredImage? = try {
            open()
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            // Too large, or corrupt metadata that declares a huge length.
            null
        }
    }
}
