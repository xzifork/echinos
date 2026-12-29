package com.receiptvault.app.ui.detail

import android.graphics.RectF
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.setFrom
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Where the pages' images are decoded; replaced only by tests. */
internal val LocalDecodeDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

/**
 * What is decoded of a page's [image]: first the part in view, then the whole page as sharp as one bitmap can hold it, so
 * that there is something wherever the user scrolls or zooms next, and from then on a part of the view whenever the whole
 * page is not sharp enough for it.
 */
@Stable
internal class DecodedPage(private val image: StoredImage, private val dispatcher: CoroutineDispatcher) {

    private class Piece(val part: StoredImage.Part, val bitmap: ImageBitmap)

    private var whole: Piece? by mutableStateOf(null)

    /** Drawn in the place of that part of [whole], when that is not sharp enough. */
    private var view: Piece? by mutableStateOf(null)

    /** Follows [inView], the part to show now. Returns only when nothing of the image can be decoded. */
    suspend fun load(inView: Flow<StoredImage.Part>) {
        show(inView.first())
        whole = view?.takeIf { it.part.covers(image.whole) } ?: decode(image.whole)
        if (view == null && whole == null) return
        // While one part is decoded the view may move on; then the next one is for where it is by then.
        inView.collect(::show)
    }

    private suspend fun show(part: StoredImage.Part) {
        if (whole?.part?.covers(part) == true) view = null
        else if (view?.part?.covers(part) != true) decode(part)?.let { view = it }
    }

    private suspend fun decode(part: StoredImage.Part): Piece? =
        withContext(dispatcher) { image.decode(part) }?.let { Piece(part, it.asImageBitmap()) }

    /** Draws the page over the whole of this scope. */
    fun DrawScope.draw(colorFilter: ColorFilter?) {
        val onPage = image.onPage(size)
        fun draw(piece: Piece) = withTransform({ transform(Matrix().apply { setFrom(onPage) }) }) {
            drawImage(
                image = piece.bitmap,
                dstOffset = IntOffset(piece.part.region.left, piece.part.region.top),
                dstSize = IntSize(piece.part.region.width(), piece.part.region.height()),
                colorFilter = colorFilter,
            )
        }
        val view = view
        // Not under the view's part: an image can be see-through.
        val covered = view?.let { RectF(it.part.region).also(onPage::mapRect) } ?: RectF()
        clipRect(covered.left, covered.top, covered.right, covered.bottom, ClipOp.Difference) { whole?.let(::draw) }
        view?.let(::draw)
    }
}
