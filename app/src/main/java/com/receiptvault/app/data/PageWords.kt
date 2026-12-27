package com.receiptvault.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The words found on a page's image, their corners in the upright image of [width] × [height]. */
internal class PageWords(val words: List<LineReconstruction.Word>, val width: Int, val height: Int)

/**
 * Reads the words of the image [file] with [recognize] (as in [PageRecognition]). It is decoded in memory, scaled down by
 * powers of two to at most [maxPixels]; with [enlarge] it is then read up to [ENLARGEMENT] times as large within them,
 * because small print is read better.
 *
 * Of an image [LONG_PAGE] times as long as it is wide, or longer, the recognizer finds almost nothing, so that is read in
 * pieces along its long side, one after another and each enlarged on its own. They overlap, so that every row stands whole
 * on one of them; what is found on two is kept once. An error on one piece is an error on the page.
 *
 * Letters printed about twice as tall as usual, as shop names and totals often are, are read badly. With [enlarge], a page
 * or piece that has some is read once more, squeezed to half their height, and [withTallRows] takes what was read better. When
 * that reading fails or the memory is too small for it, the first one stands.
 *
 * Null when the image is missing or cannot be decoded although its header was read. Throws when its header cannot be read,
 * the memory is too small, or [recognize] throws. Nothing is written.
 */
internal suspend fun readWords(
    file: File,
    enlarge: Boolean = true,
    maxPixels: Long = PageRecognition.MAX_PIXELS,
    recognize: suspend (bitmap: Bitmap, rotationDegrees: Int) -> List<LineReconstruction.Word>,
): PageWords? {
    val bitmap = decode(file, maxPixels) ?: return null
    val exif = try {
        ExifInterface(file)
    } catch (e: Exception) {
        null
    }
    val rotation = exif?.rotationDegrees ?: 0
    // A mirrored orientation (2, 4, 5, 7) is a horizontal flip followed by its rotation.
    val flip = if (exif?.isFlipped == true) -1f else 1f
    fun scale(width: Int, height: Int) =
        if (enlarge) min(ENLARGEMENT, sqrt(maxPixels.toFloat() / width / height)).coerceAtLeast(1f) else 1f

    suspend fun read(image: Bitmap, rotation: Int): List<LineReconstruction.Word> {
        val words = recognize(image, rotation)
        val tall = if (enlarge) tall(words.map(::Box)) else emptyList()
        if (tall.isEmpty()) return words
        // ML Kit gives the corners in the image before its rotation, so the letters' height can run along its width.
        val scale = if (tall.count { it.isUpright } * 2 >= tall.size) floatArrayOf(1f, SQUEEZE) else floatArrayOf(SQUEEZE, 1f)
        return try {
            val matrix = Matrix().apply { setScale(scale[0], scale[1]) }
            val squeezed = Bitmap.createBitmap(image, 0, 0, image.width, image.height, matrix, true)
            val found = recognize(squeezed, rotation).map { word -> word.withCorners { word.corners[it] / scale[it % 2] } }
            // Only now: a recognition that timed out still uses it.
            squeezed.recycle()
            withTallRows(words, found)
        } catch (e: RecognizerException) {
            words
        } catch (e: OutOfMemoryError) {
            words
        }
    }

    if (max(bitmap.width, bitmap.height) < LONG_PAGE * min(bitmap.width, bitmap.height)) {
        val scale = scale(bitmap.width, bitmap.height)
        val page = bitmap.replacedBy(Matrix().apply { setScale(flip * scale, scale) })
        val isUpright = rotation % 180 == 0
        val words = read(page, rotation)
        return PageWords(words, if (isUpright) page.width else page.height, if (isUpright) page.height else page.width)
    }

    val page = bitmap.replacedBy(Matrix().apply { setScale(flip, 1f); postRotate(rotation.toFloat()) })
    val isVertical = page.height > page.width
    val length = max(page.width, page.height)
    val pieceLength = (PIECE * min(page.width, page.height)).roundToInt()
    val overlap = OVERLAP * pieceLength
    val last = ceil((length - overlap) / (pieceLength - overlap)).toInt() - 1
    fun start(piece: Int) = ((length - pieceLength).toLong() * piece / last).toInt()

    val words = mutableListOf<LineReconstruction.Word>()
    // The middle of the overlap with the piece before: what lies before it was read there, farther from the edge.
    var from = Float.NEGATIVE_INFINITY
    for (piece in 0..last) {
        val x = if (isVertical) 0 else start(piece)
        val y = if (isVertical) start(piece) else 0
        val width = if (isVertical) page.width else pieceLength
        val height = if (isVertical) pieceLength else page.height
        val scale = scale(width, height)
        val part = Bitmap.createBitmap(page, x, y, width, height, Matrix().apply { setScale(scale, scale) }, true)
        val found = read(part, 0).map { word -> word.withCorners { word.corners[it] / scale + if (it % 2 == 0) x else y } }
        // Only now: a recognition that timed out still uses it.
        part.recycle()
        val to = if (piece == last) Float.POSITIVE_INFINITY else (start(piece) + pieceLength + start(piece + 1)) / 2f
        val before = words.toList()
        for (word in found) {
            val ends = word.corners.filterIndexed { index, _ -> index % 2 == if (isVertical) 1 else 0 }
            if (ends.average() >= to || ends.max() < from) continue
            // A word across the middle can lie more before it on one piece and more behind it on the other, and be cut off on one.
            val same = if (ends.min() >= from) emptyList() else before.filter { it.covers(word) || word.covers(it) }
            if (same.all { it.text.length < word.text.length }) {
                words -= same.toSet()
                words += word
            }
        }
        from = to
    }
    return PageWords(words, page.width, page.height)
}

private fun decode(file: File, maxPixels: Long): Bitmap? {
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Could not read the image header")
    var sample = 1
    while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) > maxPixels) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** This bitmap changed by [matrix]; it is recycled itself when that is another one. */
private fun Bitmap.replacedBy(matrix: Matrix): Bitmap =
    Bitmap.createBitmap(this, 0, 0, width, height, matrix, true).also { if (it !== this) recycle() }

/** This word with other corners, given by their index in [LineReconstruction.Word.corners]. */
private inline fun LineReconstruction.Word.withCorners(corner: (Int) -> Float) =
    LineReconstruction.Word(text, FloatArray(corners.size) { corner(it) }, confidence)

/** Whether the middle of [other] lies between this word's corners. */
private fun LineReconstruction.Word.covers(other: LineReconstruction.Word): Boolean {
    val x = (0..6 step 2).map { other.corners[it] }.average()
    val y = (1..7 step 2).map { other.corners[it] }.average()
    val sides = (0..6 step 2).map { i ->
        val (x0, y0) = corners[i] to corners[i + 1]
        val (x1, y1) = corners[(i + 2) % 8] to corners[(i + 3) % 8]
        (x1 - x0) * (y - y0) - (y1 - y0) * (x - x0)
    }
    return sides.any { it != 0.0 } && (sides.all { it >= 0 } || sides.all { it <= 0 })
}

/**
 * [words] with each tall row as it is in [squeezed], another reading of the same image, where the recognizer is clearly
 * surer of that one and it is not much shorter. All other words stay.
 */
internal fun withTallRows(words: List<LineReconstruction.Word>, squeezed: List<LineReconstruction.Word>): List<LineReconstruction.Word> {
    var result = words.map(::Box)
    val found = squeezed.map(::Box)
    val tall = tall(result).toMutableList()
    while (tall.isNotEmpty()) {
        // Word by word: a bent row is level only between neighbours.
        val row = mutableListOf(tall.removeAt(0))
        var i = 0
        while (i < row.size) {
            row += tall.filter(row[i++]::isLevelWith)
            tall -= row.toSet()
        }
        val rest = result - row.toSet()
        val other = found.filter { word ->
            row.any { it.overlaps(word) || it.isLevelWith(word) } && rest.none(word::overlaps)
        }
        if (other.isNotEmpty() && size(other) >= WHOLE * size(row) && confidence(other) > confidence(row) + SURER) result = rest + other
    }
    return result.map { it.word }
}

/** The words that stand in a row of tall letters ([TALL]). */
private fun tall(words: List<Box>): List<Box> = words.filter { word ->
    val row = words.filter { word.isLevelWith(it) }
    row.sumOf { it.word.text.length } >= 3 && word.height * row.sumOf { it.letters } >= TALL * row.sumOf { it.width }
}

private fun confidence(words: List<Box>): Double =
    words.sumOf { it.word.confidence.toDouble() * it.word.text.length } / words.sumOf { it.word.text.length }

private fun size(words: List<Box>): Int = words.sumOf { box -> box.word.text.count(Char::isLetterOrDigit) }

/** Where a word stands, measured along its own direction. */
private class Box(val word: LineReconstruction.Word) {
    private val c = word.corners
    private val x = (c[0] + c[2] + c[4] + c[6]) / 4.0
    private val y = (c[1] + c[3] + c[5] + c[7]) / 4.0
    val height = hypot(c[6] - c[0], c[7] - c[1]).toDouble()
    val width = hypot(c[2] - c[0], c[3] - c[1]).toDouble().coerceAtLeast(0.1)
    private val dx = (c[2] - c[0]) / width
    private val dy = (c[3] - c[1]) / width

    val isUpright = abs(dx) >= abs(dy)

    /** How many letters of usual width it has; a narrow one is half of one. */
    val letters = word.text.sumOf { if (it in "iljtfrI1.,:;'!|()[]/-") 0.5 else 1.0 }

    private fun down(other: Box) = abs((other.y - y) * dx - (other.x - x) * dy)

    fun isLevelWith(other: Box) = down(other) < height / 2 && max(height, other.height) < 1.4 * min(height, other.height)

    fun overlaps(other: Box) = down(other) < max(height, other.height) / 2 &&
        (width + other.width) / 2 - abs((other.x - x) * dx + (other.y - y) * dy) > min(width, other.width) / 3
}

/** Letters this many times as high as they are wide are tall; most ordinary print is below 2.5. */
private const val TALL = 2.6

/** What tall letters are squeezed to, as a part of their height. */
private const val SQUEEZE = 0.5f

/** How much surer the recognizer must be of a squeezed row than of the first reading, and how much of its text must be there. */
private const val SURER = 0.13
private const val WHOLE = 0.9

/** How many times larger than it is an image is read. */
private const val ENLARGEMENT = 2f

/** An image this many times as long as it is wide, or longer, is read in pieces. */
private const val LONG_PAGE = 3

/** How long a piece is, in widths of the page. */
private const val PIECE = 1.5f

/** The least part of a piece that lies on the next one as well. */
private const val OVERLAP = 0.2f
