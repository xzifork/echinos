package com.receiptvault.app.ui.detail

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

    private class Piece(val part: StoredImage.Part, val tiles: List<Tile>)

    /** Not smoothed at its edges, or the desk would shine through where two tiles meet. */
    private class Tile(private val decoded: StoredImage.Tile) {
        private val paint = Paint().apply {
            shader = ImageShader(decoded.bitmap.asImageBitmap())
            isAntiAlias = false
        }

        /** Every pixel at its place: the last ones of an image whose samples do not divide it show the ones beside them. */
        fun DrawScope.draw(colorFilter: ColorFilter?) = with(decoded) {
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

    private var whole: Piece? by mutableStateOf(null)

    /** Drawn in the place of that part of [whole], when that is not sharp enough. */
    private var view: Piece? by mutableStateOf(null)

    /** Follows [inView], the part to show now. Returns only when the image cannot be decoded. */
    suspend fun load(inView: Flow<StoredImage.Part>) = coroutineScope {
        // While one part is decoded the view may move on; then the next one is for where it is by then.
        val followView = launch { inView.collect(::show) }
        for (part in image.wholes) decode(part)?.let { whole = it }
        if (whole == null) followView.cancel()
    }

    private suspend fun show(part: StoredImage.Part) {
        if ((whole?.part ?: image.wholes.first()).covers(part)) view = null
        else if (view?.part?.covers(part) != true) decode(part)?.let { view = it }
    }

    private suspend fun decode(part: StoredImage.Part): Piece? =
        withContext(dispatcher) { image.decode(part) }?.let { Piece(part, it.map(::Tile)) }

    /** Draws the page over the whole of this scope. */
    fun DrawScope.draw(colorFilter: ColorFilter?) {
        val view = view
        withTransform({ transform(Matrix().apply { setFrom(image.onPage(size)) }) }) {
            fun draw(piece: Piece) = piece.tiles.forEach { with(it) { draw(colorFilter) } }
            // Not under the view's part: an image can be see-through.
            val covered = view?.part?.region?.toComposeRect() ?: Rect.Zero
            clipRect(covered.left, covered.top, covered.right, covered.bottom, ClipOp.Difference) { whole?.let(::draw) }
            view?.let(::draw)
        }
    }
}
