package com.receiptvault.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS

/**
 * One row of a [StatRows] card: "label … value". [indent] makes it a sub-row of the row above it (indented 16 dp, in
 * faded ink); [warning] draws it in red (for example "Couldn't add").
 */
@Immutable
data class StatRow(
    @param:StringRes val label: Int,
    val value: String,
    val indent: Boolean = false,
    val warning: Boolean = false,
)

object StatRowsTestTags {
    const val CARD = "stat_rows"
    const val ROW = "stat_row"
}

/**
 * The results card of the full-screen surfaces: labels on the left, numbers on the right (700, tabular figures), a
 * hairline between top-level rows, sub-rows indented 16 dp in faded ink, warning rows in red. When a label and its
 * value do not fit on one line, the value moves below the label (right-aligned); a value is never truncated. Each row
 * is one TalkBack item ("label, value").
 */
@Composable
fun StatRows(rows: List<StatRow>, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(ReceiptVaultShapes.card)
            .background(colors.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(StatRowsTestTags.CARD),
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0 && !row.indent) Hairline()
            StatRowLine(row)
        }
    }
}

@Composable
private fun StatRowLine(row: StatRow) {
    val colors = ReceiptVaultTheme.colors
    val body = ReceiptVaultTheme.type.body
    val color = when {
        row.warning -> colors.red
        row.indent -> colors.fadedInk
        else -> colors.ink
    }
    val valueStyle = body.copy(
        fontWeight = if (row.indent && !row.warning) FontWeight.Medium else FontWeight.Bold,
        fontFeatureSettings = TABULAR_NUMBERS,
    )
    Layout(
        contents = listOf(
            {
                Text(
                    text = stringResource(row.label),
                    style = body.copy(fontFeatureSettings = TABULAR_NUMBERS),
                    color = color,
                    modifier = Modifier.padding(start = if (row.indent) 16.dp else 0.dp),
                )
            },
            { Text(text = row.value, style = valueStyle, color = color, textAlign = TextAlign.End) },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag(StatRowsTestTags.ROW)
            .padding(top = if (row.indent) 0.dp else 6.dp, bottom = 6.dp),
    ) { (labelList, valueList), constraints ->
        val label = labelList.single()
        val value = valueList.single()
        val width = constraints.maxWidth
        val gap = 12.dp.roundToPx()
        val valueWidth = value.maxIntrinsicWidth(Constraints.Infinity)
        val labelWidth = label.maxIntrinsicWidth(Constraints.Infinity)
        if (labelWidth + gap + valueWidth <= width) {
            val labelPlaceable = label.measure(Constraints(maxWidth = width - gap - valueWidth))
            val valuePlaceable = value.measure(Constraints(maxWidth = valueWidth))
            val height = maxOf(labelPlaceable.height, valuePlaceable.height)
            layout(width, height) {
                labelPlaceable.placeRelative(0, 0)
                valuePlaceable.placeRelative(width - valuePlaceable.width, 0)
            }
        } else {
            // The value on its own line under the label; it wraps rather than being cut if even that is too narrow.
            val labelPlaceable = label.measure(Constraints(maxWidth = width))
            val valuePlaceable = value.measure(Constraints(maxWidth = width))
            layout(width, labelPlaceable.height + valuePlaceable.height) {
                labelPlaceable.placeRelative(0, 0)
                valuePlaceable.placeRelative(width - valuePlaceable.width, labelPlaceable.height)
            }
        }
    }
}
