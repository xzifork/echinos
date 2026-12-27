package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/** The part of the free height a [Dock] usually takes at most. */
const val DOCK_MAX_PART = 2f / 3

/**
 * What stands at the bottom of a screen of [screenHeight], above the keyboard and the navigation bar, with a line on top. It
 * takes at most [maxPart] of the height that the status bar and they leave. Without [atBottom] something else, which stands
 * above them, follows below.
 */
@Composable
fun Dock(
    screenHeight: Dp,
    maxPart: Float,
    modifier: Modifier = Modifier,
    atBottom: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ReceiptVaultTheme.colors
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val bottom = insets.calculateBottomPadding()
    val maxHeight = bottom + (screenHeight - insets.calculateTopPadding() - bottom) * maxPart
    val sides = if (atBottom) WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom else WindowInsetsSides.Horizontal
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(colors.surface)
            .drawBehind {
                val line = 1.dp.toPx()
                drawLine(colors.hairline, Offset(0f, line / 2), Offset(size.width, line / 2), strokeWidth = line)
            }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(sides)),
        content = content,
    )
}
