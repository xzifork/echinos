package io.github.xzifork.echinos.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A soft fade into [color] (the background the scrolling content sits on) at the bottom edge while more content lies
 * below, and at the top edge while content lies above, so a cut-off line reads as "there is more" rather than as a
 * broken layout. It is [height] high, but never more than a sixth of the viewport, so a short one stays readable, nor
 * more than what is left to scroll, so it shrinks to nothing towards the content's end. Put it before
 * `verticalScroll([state])` in the same chain, so it draws over the viewport, not over the scrolled content.
 */
fun Modifier.scrollEdgeFades(state: ScrollState, color: Color, height: Dp = 32.dp): Modifier =
    scrollEdgeFades({ state.value.toFloat() }, { (state.maxValue - state.value).toFloat() }, color, height)

/** The same for content that scrolls without a [ScrollState]: [restAbove] and [restBelow] are the pixels left to scroll. */
fun Modifier.scrollEdgeFades(
    restAbove: () -> Float,
    restBelow: () -> Float,
    color: Color,
    height: Dp,
): Modifier = drawWithContent {
    drawContent()
    val full = minOf(height.toPx(), size.height / 6f)
    val above = minOf(full, restAbove())
    if (above > 0f) {
        drawRect(
            brush = Brush.verticalGradient(listOf(color, color.copy(alpha = 0f)), startY = 0f, endY = above),
            size = Size(size.width, above),
        )
    }
    val below = minOf(full, restBelow())
    if (below > 0f) {
        val top = size.height - below
        drawRect(
            brush = Brush.verticalGradient(listOf(color.copy(alpha = 0f), color), startY = top, endY = size.height),
            topLeft = Offset(0f, top),
            size = Size(size.width, below),
        )
    }
}
