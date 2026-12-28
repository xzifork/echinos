package com.receiptvault.app.ui.components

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
 * broken layout. It is [height] high, but never more than a sixth of the viewport, so a short one stays readable.
 * Nothing is drawn while everything fits. Put it before `verticalScroll([state])` in the same chain, so
 * it draws over the viewport, not over the scrolled content.
 */
fun Modifier.scrollEdgeFades(state: ScrollState, color: Color, height: Dp = 32.dp): Modifier =
    scrollEdgeFades({ state.canScrollBackward }, { state.canScrollForward }, color, height)

/** The same for content that scrolls without a [ScrollState]: [moreAbove] and [moreBelow] say what lies beyond an edge. */
fun Modifier.scrollEdgeFades(
    moreAbove: () -> Boolean,
    moreBelow: () -> Boolean,
    color: Color,
    height: Dp,
): Modifier = drawWithContent {
    drawContent()
    val fade = minOf(height.toPx(), size.height / 6f)
    if (fade <= 0f) return@drawWithContent
    if (moreAbove()) {
        drawRect(
            brush = Brush.verticalGradient(listOf(color, color.copy(alpha = 0f)), startY = 0f, endY = fade),
            size = Size(size.width, fade),
        )
    }
    if (moreBelow()) {
        val top = size.height - fade
        drawRect(
            brush = Brush.verticalGradient(listOf(color.copy(alpha = 0f), color), startY = top, endY = size.height),
            topLeft = Offset(0f, top),
            size = Size(size.width, fade),
        )
    }
}
