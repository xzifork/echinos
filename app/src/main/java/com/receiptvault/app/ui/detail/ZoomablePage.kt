package com.receiptvault.app.ui.detail

import android.graphics.RectF
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.TransformableState
import androidx.compose.foundation.gestures.animateZoomBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.setFrom
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.scrollEdgeFades
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The zoom of one page. Pinch zooms around the fingers, drag moves the page while zoomed, and a double tap toggles
 * between 1× and 2.5× at the tapped point. A page too long for the screen has its full width at 1× and scrolls. All
 * clamping is in [ZoomMath].
 */
@Stable
internal class ZoomState {
    var zoom: Zoom by mutableStateOf(Zoom.NONE)
        private set

    /** The part of the page to keep in view (0 its top, 1 its end) until the user moves it; null: where it was left. */
    private var shown: Float? by mutableStateOf(0f)

    /** Size of the page's container, in pixels. */
    var containerSize: Size by mutableStateOf(Size.Zero)
        private set

    /** The decoded image's own size, in pixels; unspecified until it is loaded. */
    var imageSize: Size by mutableStateOf(Size.Unspecified)
        private set

    private val contentSize: Size get() = ZoomMath.pageSize(imageSize, containerSize)

    /** The page is longer than the screen and at 1×, so it scrolls. */
    val scrolls: Boolean get() = !zoom.isZoomed && contentSize.height > containerSize.height + 1f

    /** How many pixels of a scrolling page lie above and below the view; 0 when it does not scroll. */
    val restAbove: Float get() = if (scrolls) scrollLimit - zoom.offset.y else 0f
    val restBelow: Float get() = if (scrolls) scrollLimit + zoom.offset.y else 0f
    private val scrollLimit: Float get() = ZoomMath.maxOffset(ZoomMath.MIN_SCALE, contentSize, containerSize).y

    /** What of [stored] to decode for the view; null while the decoded image already has a pixel for each of the screen's. */
    fun partToDecode(stored: StoredImage): StoredImage.Part? =
        if (imageSize.width >= contentSize.width * zoom.scale) {
            null
        } else {
            stored.partFor(ZoomMath.visibleArea(zoom, contentSize, containerSize), contentSize, zoom.scale)
        }

    /** How much of the page the view shows (0 to 1), for the scroll bar. */
    val visiblePart: Float get() = (containerSize.height / contentSize.height).coerceIn(0f, 1f)

    val transformableState = TransformableState { centroid, zoomChange, panChange, _ ->
        shown = null
        zoom = ZoomMath.transform(zoom, centroid, zoomChange, panChange, contentSize, containerSize)
    }

    /** Scrolls a long page at 1× by [delta] pixels; returns how far it moved. */
    fun scrollBy(delta: Float): Float {
        val before = zoom.offset.y
        shown = null
        zoom = ZoomMath.transform(zoom, Offset.Unspecified, 1f, Offset(0f, delta), contentSize, containerSize)
        return zoom.offset.y - before
    }

    fun onContainerSize(size: Size) {
        containerSize = size
        settle()
    }

    fun onImageSize(size: Size) {
        imageSize = size
        settle()
    }

    /** The sizes changed: the page keeps showing what it showed, inside its new limits. */
    private fun settle() {
        val part = shown
        zoom = if (part != null) {
            Zoom(ZoomMath.MIN_SCALE, ZoomMath.offsetShowing(part, contentSize, containerSize))
        } else {
            zoom.copy(offset = ZoomMath.clampOffset(zoom.offset, zoom.scale, contentSize, containerSize))
        }
    }

    suspend fun toggleAt(point: Offset) {
        transformableState.animateZoomBy(
            zoomFactor = ZoomMath.doubleTapZoomFactor(zoom.scale),
            animationSpec = tween(durationMillis = 250),
            centroid = point,
        )
    }

    /** Back to 1×, showing the part of the page at [fraction]. */
    fun show(fraction: Float) {
        shown = fraction
        settle()
    }
}

/** A decoded part of a page, sharper than the page's shrunk image. */
private class SharpPart(val stored: StoredImage, val part: StoredImage.Part, val image: ImageBitmap)

/**
 * One page of the receipt screen: the image, fitted to the screen (or, when it is too long, to its width; it then scrolls,
 * with a scroll bar beside it, and fades into the desk where it goes on) and zoomable.
 *
 * The image is decoded at its original size, so text stays sharp when zoomed. Coil shrinks one longer than 4096 px; where
 * that has fewer pixels than the screen shows, the part in view is decoded from the file ([StoredImage]) and drawn in its
 * place. Nothing is written to disk (Coil's disk cache is off). A page whose file is missing ([file] is
 * null) or cannot be decoded shows "This page can't be shown"; nothing is deleted or changed because of it.
 *
 * @param isCurrent whether this is the settled page; only it reacts to gestures.
 * @param isInView whether any of the page is on the screen; once it is not, it goes back to 1× and to its top, or to
 *   the part to show.
 * @param onZoomedChange called with whether the current page is zoomed in, so the pager can stop page swipes.
 * @param showing the part of the page to show now (0 its top, 1 its end), or null to leave it where it is.
 */
@Composable
internal fun ZoomablePage(
    file: File?,
    contentDescription: String,
    isCurrent: Boolean,
    isInView: Boolean,
    onZoomedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    showing: PaperPosition? = null,
) {
    var failed by remember(file) { mutableStateOf(false) }
    if (file == null || failed) {
        LaunchedEffect(isCurrent) { if (isCurrent) onZoomedChange(false) }
        PageUnavailable(modifier)
        return
    }
    val zoomState = remember(file) { ZoomState() }
    val scope = rememberCoroutineScope()
    val currentOnZoomedChange by rememberUpdatedState(onZoomedChange)
    // Without a part to show, back to the top only out of view, so no page is seen to jump.
    LaunchedEffect(zoomState, isInView, showing) {
        if (showing != null || !isInView) zoomState.show(showing?.fraction ?: 0f)
    }
    val zoomed = zoomState.zoom.isZoomed
    LaunchedEffect(zoomState, isCurrent, zoomed) { if (isCurrent) currentOnZoomedChange(zoomed) }

    var isShrunk by remember(file) { mutableStateOf(false) }
    var sharpPart by remember(file) { mutableStateOf<SharpPart?>(null) }
    LaunchedEffect(zoomState, isShrunk) {
        if (!isShrunk) return@LaunchedEffect
        withContext(Dispatchers.IO) { StoredImage.open(file) }?.use { stored ->
            // While one part is decoded the view may move on; then the next one is for where it is by then.
            snapshotFlow { zoomState.partToDecode(stored) }.collect { part ->
                val shown = sharpPart?.part
                if (part == null) {
                    sharpPart = null
                } else if (part.sample != shown?.sample || !shown.region.contains(part.needed)) {
                    val bitmap = withContext(Dispatchers.IO) { stored.decode(part) }
                    if (bitmap != null) sharpPart = SharpPart(stored, part, bitmap.asImageBitmap())
                }
            }
        }
    }

    val context = LocalPlatformContext.current
    val request = remember(context, file) {
        ImageRequest.Builder(context)
            .data(file)
            // Full resolution (up to Coil's 4096 px cap) for zooming, instead of the view's size.
            .size(coil3.size.Size.ORIGINAL)
            .precision(Precision.INEXACT)
            .build()
    }
    val barColor = ReceiptVaultTheme.colors.fadedInk
    val deskColor = ReceiptVaultTheme.colors.desk
    // About 90 % brightness in dark mode, as every receipt image.
    val imageFilter = ReceiptVaultTheme.imageColorFilter
    Box(
        modifier = modifier
            .drawBehind { drawScrollBar(zoomState, barColor) }
            .clipToBounds()
            .scrollEdgeFades({ zoomState.restAbove }, { zoomState.restBelow }, deskColor, PageFade)
            .onSizeChanged { zoomState.onContainerSize(it.toSize()) }
            .pointerInput(zoomState, isCurrent) {
                if (isCurrent) {
                    detectTapGestures(onDoubleTap = { point -> scope.launch { zoomState.toggleAt(point) } })
                }
            }
            // A long page at 1×: a vertical drag scrolls it; a horizontal one is left to the pager.
            .scrollable(
                state = rememberScrollableState(zoomState::scrollBy),
                orientation = Orientation.Vertical,
                enabled = isCurrent && zoomState.scrolls,
            )
            // At 1× a one-finger drag is not consumed, so the pager can swipe; a pinch always zooms.
            .transformable(
                state = zoomState.transformableState,
                canPan = { zoomState.zoom.isZoomed },
                enabled = isCurrent,
            ),
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            colorFilter = imageFilter,
            onSuccess = { state ->
                zoomState.onImageSize(state.painter.intrinsicSize)
                isShrunk = state.result.isSampled
            },
            onError = { failed = true },
            modifier = Modifier
                .layout { measurable, constraints ->
                    val container = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    val size = ZoomMath.pageSize(zoomState.imageSize, container)
                    val image = measurable.measure(
                        Constraints.fitPrioritizingWidth(
                            minWidth = size.width.roundToInt(),
                            maxWidth = size.width.roundToInt(),
                            minHeight = size.height.roundToInt(),
                            maxHeight = size.height.roundToInt(),
                        ),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        image.place((constraints.maxWidth - image.width) / 2, (constraints.maxHeight - image.height) / 2)
                    }
                }
                .graphicsLayer {
                    val zoom = zoomState.zoom
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                }
                .drawWithContent { sharpPart?.let { drawWithSharpPart(it, imageFilter) } ?: drawContent() },
        )
    }
}

/** The page with [sharp] in the place of that part of it: not over it, for an image can be see-through. */
private fun ContentDrawScope.drawWithSharpPart(sharp: SharpPart, colorFilter: ColorFilter?) {
    val region = sharp.part.region
    val onPage = sharp.stored.onPage(size)
    val place = RectF(region).also(onPage::mapRect)
    clipRect(place.left, place.top, place.right, place.bottom, ClipOp.Difference) { this@drawWithSharpPart.drawContent() }
    withTransform({ transform(Matrix().apply { setFrom(onPage) }) }) {
        drawImage(
            image = sharp.image,
            dstOffset = IntOffset(region.left, region.top),
            dstSize = IntSize(region.width(), region.height()),
            colorFilter = colorFilter,
        )
    }
}

/** The height of a long page's fades: enough to see on white paper on the light desk, with the lines in it still legible. */
private val PageFade = 48.dp

/** The scroll bar of a long page at 1×, in the gutter right of the page. */
private fun DrawScope.drawScrollBar(state: ZoomState, color: Color) {
    if (!state.scrolls) return
    val height = (size.height * state.visiblePart).coerceAtLeast(24.dp.toPx())
    val scrolled = state.restAbove / (state.restAbove + state.restBelow)
    drawRoundRect(
        color = color,
        alpha = 0.7f,
        topLeft = Offset(size.width + 2.dp.toPx(), (size.height - height) * scrolled),
        size = Size(4.dp.toPx(), height),
        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
    )
}

/**
 * "This page can't be shown." in a dashed frame on the screen background, centred on the desk (the design's
 * "unavailable" page), for a page whose file is missing or unreadable.
 */
@Composable
private fun PageUnavailable(modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Box(modifier = modifier.padding(16.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 220.dp)
                .heightIn(max = 300.dp)
                .fillMaxSize()
                .clip(shape)
                .background(colors.bg)
                .drawBehind {
                    val stroke = 1.5.dp.toPx()
                    val corner = 4.dp.toPx()
                    drawRoundRect(
                        color = colors.fadedInk,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(
                            width = stroke,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                        ),
                    )
                }
                .padding(16.dp)
                .testTag(ReceiptDetailTestTags.PAGE_UNAVAILABLE),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_broken_image),
                contentDescription = null,
                tint = colors.fadedInk,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(R.string.detail_page_unavailable),
                style = ReceiptVaultTheme.type.body,
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
        }
    }
}
