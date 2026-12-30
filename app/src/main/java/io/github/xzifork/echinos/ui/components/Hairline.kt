package io.github.xzifork.echinos.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.xzifork.echinos.ui.theme.EchinosTheme

/** The 1 dp line between two parts of a surface, as wide as they are. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(EchinosTheme.colors.hairline),
    )
}

/** The same line drawn along the top edge of what stands at the bottom of a screen; it takes no space. */
fun Modifier.topHairline(color: Color): Modifier = drawBehind {
    val line = 1.dp.toPx()
    drawLine(color, Offset(0f, line / 2), Offset(size.width, line / 2), strokeWidth = line)
}
