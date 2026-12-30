package io.github.xzifork.echinos.ui.detail

import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.TransformableState
import androidx.compose.foundation.gestures.animateZoomBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.ui.components.scrollEdgeFades
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The zoom of one page. Pinch zooms around the fingers, drag moves the page while zoomed, a flick lets it glide on, and a
 * double tap toggles between 1× and 2.5× at the tapped point. A page too long for the screen has its full width at 1× and
 * scrolls. All clamping is in [ZoomMath].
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

    /** The image's own size, in pixels; unspecified until the file is open. */
    var imageSize: Size by mutableStateOf(Size.Unspecified)
        private set

    private val contentSize: Size get() = ZoomMath.pageSize(imageSize, containerSize)

    /** The page is longer than the screen and at 1×, so it scrolls. */
    val scrolls: Boolean get() = !zoom.isZoomed && contentSize.height > containerSize.height + 1f

    /** How many pixels of a scrolling page lie above and below the view; 0 when it does not scroll. */
    val restAbove: Float get() = if (scrolls) scrollLimit - zoom.offset.y else 0f
    val restBelow: Float get() = if (scrolls) scrollLimit + zoom.offset.y else 0f
    private val scrollLimit: Float get() = ZoomMath.maxOffset(ZoomMath.MIN_SCALE, contentSize, containerSize).y

    /** What of [image] to decode for the view; null while the sizes are not known. */
    fun partInView(image: StoredImage): StoredImage.Part? =
        if (contentSize.isEmpty()) null else image.partFor(ZoomMath.visibleArea(zoom, contentSize, containerSize), contentSize, zoom.scale)

    /** How much of the page the view shows (0 to 1), for the scroll bar. */
    val visiblePart: Float get() = (containerSize.height / contentSize.height).coerceIn(0f, 1f)

    val transformableState = TransformableState { centroid, zoomChange, panChange, _ ->
        move(ZoomMath.transform(zoom, centroid, zoomChange, panChange, contentSize, containerSize))
    }

    /** The scrolling of a long page at 1×, and the glide of a zoomed one ([glide]). */
    val scrollableState = ScrollableState { delta -> moveBy(Offset(0f, delta)).y }

    /** Moves the page by [delta] pixels; returns how far it moved. */
    private fun moveBy(delta: Offset): Offset {
        val before = zoom.offset
        move(ZoomMath.transform(zoom, Offset.Unspecified, 1f, delta, contentSize, containerSize))
        return zoom.offset - before
    }

    /** The user moved the page to [to]. One that is whole again starts at its top if it becomes too long for the view. */
    private fun move(to: Zoom) {
        zoom = to
        shown = if (to.isZoomed || scrolls) null else 0f
    }

    /** A zoomed page glides on as [fling] lets it scroll at 1×, in each direction until its edge. */
    suspend fun glide(velocity: Velocity, fling: FlingBehavior) = scrollableState.scroll {
        val down = this
        val right = object : ScrollScope {
            override fun scrollBy(pixels: Float) = moveBy(Offset(pixels, 0f)).x
        }
        coroutineScope {
            launch { with(fling) { down.performFling(velocity.y) } }
            launch { with(fling) { right.performFling(velocity.x) } }
        }
    }

    fun onContainerSize(size: Size) {
        val before = contentSize
        containerSize = size
        settle(before)
    }

    fun onImageSize(size: Size) {
        val before = contentSize
        imageSize = size
        settle(before)
    }

    /**
     * The sizes changed, the page's from [before]: it keeps showing what it showed, inside its new limits. What is in the
     * middle of the view stays there, as the offset follows the page's size.
     */
    private fun settle(before: Size = contentSize) {
        val part = shown
        zoom = if (part != null) {
            Zoom(ZoomMath.MIN_SCALE, ZoomMath.offsetShowing(part, contentSize, containerSize))
        } else {
            val change = if (before.height > 0f) contentSize.height / before.height else 1f
            zoom.copy(offset = ZoomMath.clampOffset(zoom.offset * change, zoom.scale, contentSize, containerSize))
        }
    }

    suspend fun toggleAt(point: Offset) = zoomBy(ZoomMath.doubleTapZoomFactor(zoom.scale), point)

    /** Back to 1× from a zoom too slight to be meant. */
    suspend fun leaveSlightZoom() {
        if (zoom.isZoomed && zoom.scale < ZoomMath.MIN_ZOOMED_SCALE) zoomBy(ZoomMath.MIN_SCALE / zoom.scale, Offset.Unspecified)
    }

    private suspend fun zoomBy(factor: Float, point: Offset) =
        transformableState.animateZoomBy(factor, animationSpec = tween(durationMillis = 250), centroid = point)

    /** Back to 1×, showing the part of the page at [fraction]; the page glides no further. */
    suspend fun show(fraction: Float) {
        scrollableState.stopScroll(MutatePriority.PreventUserInput)
        shown = fraction
        settle()
    }
}

/**
 * One page of the receipt screen: the image, fitted to the screen (or, when it is too long, to its width; it then scrolls,
 * with a scroll bar beside it, and fades into the desk where it goes on) and zoomable.
 *
 * What the screen shows is decoded from the file at the sharpness it needs ([DecodedPage]). Nothing is written to disk. A
 * page whose file is missing ([file] is null) or cannot be decoded shows "This page can't be shown"; nothing is deleted or
 * changed because of it.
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
    LaunchedEffect(zoomState) {
        // Launched, as a touch may end it; it then runs again after that touch.
        snapshotFlow { zoomState.transformableState.isTransformInProgress }
            .collect { inProgress -> if (!inProgress) launch { zoomState.leaveSlightZoom() } }
    }
    val zoomed = zoomState.zoom.isZoomed
    LaunchedEffect(zoomState, isCurrent, zoomed) { if (isCurrent) currentOnZoomedChange(zoomed) }

    var decodedPage by remember(file) { mutableStateOf<DecodedPage?>(null) }
    val decodeDispatcher = LocalDecodeDispatcher.current
    LaunchedEffect(zoomState) {
        // The second way only when nothing can be decoded the first way.
        for (open in listOf(StoredImage::open, StoredImage::decodeWhole)) {
            withContext(decodeDispatcher) { open(file) }?.use { image ->
                zoomState.onImageSize(image.size)
                val page = DecodedPage(image, decodeDispatcher).also { decodedPage = it }
                page.load(snapshotFlow { zoomState.partInView(image) }.filterNotNull())
            }
        }
        failed = true
    }

    val fling = ScrollableDefaults.flingBehavior()
    val barColor = EchinosTheme.colors.fadedInk
    val deskColor = EchinosTheme.colors.desk
    // About 90 % brightness in dark mode, as every receipt image.
    val imageFilter = EchinosTheme.imageColorFilter
    Box(
        modifier = modifier
            .drawBehind { if (decodedPage?.isShown == true) drawScrollBar(zoomState, barColor) }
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
                state = zoomState.scrollableState,
                orientation = Orientation.Vertical,
                enabled = isCurrent && zoomState.scrolls,
                flingBehavior = fling,
            )
            .pointerInput(zoomState, isCurrent) {
                if (isCurrent) {
                    detectFlicksWhileZoomed(
                        zoomState,
                        onStop = { scope.launch { zoomState.scrollableState.stopScroll() } },
                        onFlick = { velocity -> scope.launch { zoomState.glide(velocity, fling) } },
                    )
                }
            }
            // At 1× a one-finger drag is not consumed, so the pager can swipe; a pinch always zooms.
            .transformable(
                state = zoomState.transformableState,
                canPan = { zoomState.zoom.isZoomed },
                enabled = isCurrent,
            ),
    ) {
        Spacer(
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
                .drawBehind { decodedPage?.run { drawPage(imageFilter) } }
                .semantics {
                    this.contentDescription = contentDescription
                    role = Role.Image
                },
        )
    }
}

/** The height of a long page's fades: enough to see on white paper on the light desk, with the lines in it still legible. */
private val PageFade = 48.dp

/**
 * Calls [onFlick] with the velocity of a finger that let go of the zoomed page it dragged, never after a pinch or when
 * Android took the touch away, and [onStop] when the page glides and is touched; as when a page scrolls at 1×, that touch
 * does nothing else. The drags themselves are those of the `transformable` after this in the chain, which has consumed them
 * when they come here.
 */
private suspend fun PointerInputScope.detectFlicksWhileZoomed(
    state: ZoomState,
    onStop: () -> Unit,
    onFlick: (Velocity) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (!state.zoom.isZoomed) return@awaitEachGesture
    if (state.scrollableState.isScrollInProgress) {
        down.consume()
        onStop()
    }
    val tracker = VelocityTracker().apply { addPointerInputChange(down) }
    var isDragged = false
    do {
        // Consumed before anything here has seen it: Android took the touch away, for its back gesture for example.
        val isTakenAway = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.isConsumed }
        val finger = awaitPointerEvent().changes.singleOrNull()
        if (isTakenAway || finger == null) return@awaitEachGesture
        tracker.addPointerInputChange(finger)
        isDragged = isDragged || finger.isConsumed
    } while (finger.pressed)
    val fastest = viewConfiguration.maximumFlingVelocity
    if (isDragged) onFlick(tracker.calculateVelocity(Velocity(fastest, fastest)))
}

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
    val colors = EchinosTheme.colors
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
                style = EchinosTheme.type.body,
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
        }
    }
}
