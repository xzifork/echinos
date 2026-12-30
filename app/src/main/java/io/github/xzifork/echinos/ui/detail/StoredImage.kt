package io.github.xzifork.echinos.ui.detail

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
import io.github.xzifork.echinos.data.ImageFormat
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
    /** One decodes one part at a time, so the parts of the view have their own and never wait for the whole image. */
    private val wholeDecoder: BitmapRegionDecoder?,
    private val viewDecoder: BitmapRegionDecoder?,
    private val decoded: Bitmap?,
    /** Whether a shrunk part holds single stored pixels and not what several of them give together. */
    private val skipsPixels: Boolean = false,
) : AutoCloseable {

    private val upright = RectF(0f, 0f, width.toFloat(), height.toFloat()).also(toUpright::mapRect)

    /** The size of the image, upright. */
    val size = Size(upright.width(), upright.height())

    /** The [region] of the stored pixels, every [sample]th one of them; it does for a view as long as [needed] lies in it. */
    data class Part(val region: Rect, val needed: Rect, val sample: Int) {
        /** Whether this part shows what [other] is for, at least as sharp. */
        fun covers(other: Part): Boolean = sample <= other.sample && region.contains(other.needed)
    }

    /** The whole image, first so that it is there soon, then as sharp as it is kept in memory; one when that is the same. */
    val wholes: List<Part> = listOf(FIRST_PIXELS, MAX_PIXELS).map { most ->
        val all = Rect(0, 0, width, height)
        Part(all, all, if (decoded != null) 1 else generateSequence(1) { it * 2 }.first { pixels(all, it) <= most })
    }.distinct()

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
        if (decoded != null) return wholes.first()
        val onPage = onPage(page)
        val fromPage = Matrix().also(onPage::invert)
        val view = visible.toAndroidRectF().also(fromPage::mapRect)
        val sharpest = Integer.highestOneBit(max(1, (1 / (onPage.mapRadius(1f) * scale)).toInt()))
        return generateSequence(sharpest) { it * 2 }
            .flatMap { sample ->
                MARGINS.asSequence().map { Part(region = around(view, it, sample), needed = around(view, it / 2, sample), sample) }
            }
            .first { pixels(it.region, it.sample) <= MAX_PIXELS }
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
            ((view.right + dx).toInt() / step * step + step).coerceIn(1, width),
            ((view.bottom + dy).toInt() / step * step + step).coerceIn(1, height),
        )
    }

    private fun pixels(region: Rect, sample: Int): Long = region.width().toLong() / sample * (region.height() / sample)

    /**
     * The pixels of [region] of the image in one [bitmap]: a pixel of it stands for [sample] × [sample] of them. The first one
     * lies [shift] of the image's pixels right of and below the region's corner.
     */
    class Tile(val region: Rect, val sample: Int, val shift: Float, val bitmap: Bitmap)

    /** The pixels of [part], or null when they cannot be decoded. */
    fun decode(part: Part): List<Tile>? {
        if (decoded != null) return listOf(Tile(part.region, sample = 1, shift = 0f, decoded))
        val decoder = (if (part in wholes) wholeDecoder else viewDecoder) ?: return null
        return orNull {
            val region = part.region
            // Without the last pixels of an image that its samples do not divide: a decoder would leave them out or shrink them
            // in, as its format goes, and then the same place would lie elsewhere in each part.
            fun divided(from: Int, to: Int) = if (to - from > part.sample) to - (to - from) % part.sample else to
            val samples = Rect(region.left, region.top, divided(region.left, region.right), divided(region.top, region.bottom))
            decoder.decodeRegion(samples, BitmapFactory.Options().apply { inSampleSize = part.sample })?.let { tiles(part, it) }
        }
    }

    /** [pixels], those of [part], in bitmaps that fit in the graphics memory. */
    private fun tiles(part: Part, pixels: Bitmap): List<Tile> {
        // The pixel that is kept is the one right of and below the middle of those it stands for.
        val shift = if (skipsPixels && part.sample > 1) 0.5f else 0f
        val tiles = (0 until pixels.height step MAX_SIDE).flatMap { top ->
            (0 until pixels.width step MAX_SIDE).map { left ->
                val right = minOf(left + MAX_SIDE, pixels.width)
                val bottom = minOf(top + MAX_SIDE, pixels.height)
                val region = Rect(
                    part.region.left + left * part.sample,
                    part.region.top + top * part.sample,
                    if (right == pixels.width) part.region.right else part.region.left + right * part.sample,
                    if (bottom == pixels.height) part.region.bottom else part.region.top + bottom * part.sample,
                )
                val tile = Bitmap.createBitmap(pixels, left, top, right - left, bottom - top)
                // Moved to the graphics memory here, so that the first frame with it does not wait for that; if there is no
                // room for it there, it is drawn from where it is.
                Tile(region, part.sample, shift, tile.copy(Bitmap.Config.HARDWARE, false)?.also { tile.recycle() } ?: tile)
            }
        }
        if (tiles.none { it.bitmap === pixels }) pixels.recycle()
        return tiles
    }

    override fun close() {
        wholeDecoder?.recycle()
        viewDecoder?.recycle()
    }

    companion object {
        /** 64 MB. */
        const val MAX_PIXELS = 16_000_000L

        /** What is decoded soon: more than most screens have. */
        private const val FIRST_PIXELS = 4_000_000L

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
            val decoders = List(2) { BitmapRegionDecoder.newInstance(file.path, false) }
            val (whole, view) = decoders
            StoredImage(whole.width, whole.height, toUpright, whole, view, decoded = null, skipsPixels = format == ImageFormat.PNG)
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
            StoredImage(bitmap.width, bitmap.height, Matrix(), wholeDecoder = null, viewDecoder = null, bitmap)
        }

        /** What [read] gives; null when the file is damaged or there is no memory for it, so a bad image never ends the app. */
        private inline fun <T> orNull(read: () -> T?): T? = try {
            read()
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            // Too large, or corrupt metadata that declares a huge length.
            null
        }
    }
}
