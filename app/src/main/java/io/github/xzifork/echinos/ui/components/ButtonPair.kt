package io.github.xzifork.echinos.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A dialog's two buttons, each as wide as its label, together at the end ([ButtonPair]). */
@Composable
fun DialogButtons(dismiss: @Composable () -> Unit, confirm: @Composable () -> Unit, modifier: Modifier = Modifier) =
    ButtonPair(dismiss, confirm, gap = 8.dp, sharesWidth = false, modifier)

/** A full-screen surface's two bottom buttons, each half as wide as the surface ([ButtonPair]). */
@Composable
fun SurfaceButtons(dismiss: @Composable () -> Unit, confirm: @Composable () -> Unit, modifier: Modifier = Modifier) =
    ButtonPair(dismiss, confirm, gap = 10.dp, sharesWidth = true, modifier)

/**
 * Two buttons side by side, [dismiss] on the left and [confirm] on the right, when both labels fit on one line;
 * otherwise stacked full-width, confirm on top and dismiss at the bottom (the button nearest the thumb is the harmless
 * one). With [sharesWidth] the two divide the width between them.
 */
@Composable
private fun ButtonPair(
    dismiss: @Composable () -> Unit,
    confirm: @Composable () -> Unit,
    gap: Dp,
    sharesWidth: Boolean,
    modifier: Modifier,
) {
    Layout(contents = listOf(dismiss, confirm), modifier = modifier.fillMaxWidth()) { (dismissList, confirmList), constraints ->
        val dismissMeasurable = dismissList.single()
        val confirmMeasurable = confirmList.single()
        val width = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val half = (width - gapPx) / 2
        val dismissNeeds = dismissMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val confirmNeeds = confirmMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val dismissWidth = if (sharesWidth) half else dismissNeeds
        val confirmWidth = if (sharesWidth) half else confirmNeeds
        val fits = dismissNeeds <= dismissWidth && confirmNeeds <= confirmWidth && dismissWidth + gapPx + confirmWidth <= width
        if (fits) {
            val dismissPlaceable = dismissMeasurable.measure(Constraints.fixedWidth(dismissWidth))
            val confirmPlaceable = confirmMeasurable.measure(Constraints.fixedWidth(confirmWidth))
            val height = maxOf(dismissPlaceable.height, confirmPlaceable.height)
            layout(width, height) {
                val confirmX = width - confirmWidth
                val dismissX = if (sharesWidth) 0 else confirmX - gapPx - dismissWidth
                dismissPlaceable.placeRelative(dismissX, (height - dismissPlaceable.height) / 2)
                confirmPlaceable.placeRelative(confirmX, (height - confirmPlaceable.height) / 2)
            }
        } else {
            val confirmPlaceable = confirmMeasurable.measure(Constraints.fixedWidth(width))
            val dismissPlaceable = dismissMeasurable.measure(Constraints.fixedWidth(width))
            layout(width, confirmPlaceable.height + gapPx + dismissPlaceable.height) {
                confirmPlaceable.placeRelative(0, 0)
                dismissPlaceable.placeRelative(0, confirmPlaceable.height + gapPx)
            }
        }
    }
}
