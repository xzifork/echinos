package io.github.xzifork.echinos.ui.detail

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.setFrom
import androidx.compose.ui.graphics.toComposeRect
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the pages' images are decoded; replaced only by tests. */
internal val LocalDecodeDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

/**
 * What is decoded of a page's [image]: the whole page, so that wherever the user scrolls or zooms there is something to show,
 * blurred at worst; and beside it a part of the view for as long as the whole page is not there yet or not sharp enough.
 */
@Stable
internal class DecodedPage(private val image: StoredImage, private val dispatcher: CoroutineDispatcher) {

    /** One decoded part of the image, ready to be drawn. */
    class Piece(val part: StoredImage.Part, tiles: List<StoredImage.Tile>) {
        private val tiles = tiles.map { it to paintOf(it) }

        /** Not smoothed at its edges, or the desk would shine through where two tiles meet. */
        private fun paintOf(tile: StoredImage.Tile) = Paint().apply {
            shader = ImageShader(tile.bitmap.asImageBitmap())
            isAntiAlias = false
        }

        fun DrawScope.drawPiece(colorFilter: ColorFilter?) = tiles.forEach { (tile, paint) -> drawTile(tile, paint, colorFilter) }

        /** Every pixel at its place: the last ones of an image whose samples do not divide it show the ones beside them. */
        private fun DrawScope.drawTile(tile: StoredImage.Tile, paint: Paint, colorFilter: ColorFilter?) = with(tile) {
            paint.colorFilter = colorFilter
            withTransform({
                translate(region.left + shift, region.top + shift)
                scale(sample.toFloat(), sample.toFloat(), pivot = Offset.Zero)
            }) {
                val size = Size(region.width().toFloat() / sample, region.height().toFloat() / sample)
                drawContext.canvas.drawRect(Rect(Offset(-shift, -shift) / sample.toFloat(), size), paint)
            }
        }
    }

    var whole: Piece? by mutableStateOf(null)
        private set

    /** Drawn in the place of that part of [whole]; only while that is not sharp enough. */
    var view: Piece? by mutableStateOf(null)
        private set

    /** Whether there is anything to draw. */
    val isShown: Boolean get() = whole != null || view != null

    /** Follows [inView], the part to show now. Returns only when the image cannot be decoded. */
    suspend fun load(inView: Flow<StoredImage.Part>) = coroutineScope {
        // While one part is decoded the view may move on; then the next one is for where it is by then.
        val followView = launch { inView.collect(::show) }
        for (part in image.wholes) {
            decode(part)?.let {
                whole = it
                if (view?.part?.let(::isOnWhole) == true) view = null
            }
        }
        if (whole == null) followView.cancel()
    }

    private suspend fun show(part: StoredImage.Part) {
        if ((whole?.part ?: image.wholes.first()).covers(part)) view = null
        else if (view?.part?.covers(part) != true) decode(part)?.let { view = it.takeUnless { isOnWhole(part) } }
    }

    /** Whether [whole] shows what [part] is for, as sharp; then a part of the view would only take memory. */
    private fun isOnWhole(part: StoredImage.Part): Boolean = whole?.part?.covers(part) == true

    private suspend fun decode(part: StoredImage.Part): Piece? =
        withContext(dispatcher) { image.decode(part) }?.let { Piece(part, it) }

    /** Draws the page over the whole of this scope. */
    fun DrawScope.drawPage(colorFilter: ColorFilter?) {
        val view = view
        withTransform({ transform(Matrix().apply { setFrom(image.onPage(size)) }) }) {
            // Not under the view's part: an image can be see-through.
            val covered = view?.part?.region?.toComposeRect() ?: Rect.Zero
            clipRect(covered.left, covered.top, covered.right, covered.bottom, ClipOp.Difference) { whole?.run { drawPiece(colorFilter) } }
            view?.run { drawPiece(colorFilter) }
        }
    }
}
