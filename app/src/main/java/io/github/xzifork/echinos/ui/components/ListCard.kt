package io.github.xzifork.echinos.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.ui.theme.EchinosShapes
import io.github.xzifork.echinos.ui.theme.EchinosSizes
import io.github.xzifork.echinos.ui.theme.EchinosTheme

object ListCardTestTags {
    const val TITLE = "list_card_title"
    const val MESSAGE = "list_card_message"
    const val DISMISS = "list_card_dismiss"
    const val PROGRESS = "list_card_progress"
}

/** How far the work a [ListCard] tells about is: from 0 to 1, or null while the amount is not known. */
class CardProgress(val fraction: Float?)

/**
 * A card above the list: [icon], [title], an optional [message] line, an optional [button] beside them and × when
 * [onDismiss] is set. At large font sizes the button stands below the text, and the icon and × at the top. [progress]
 * runs along the card's bottom edge. TalkBack says the title by itself when it changes while [announced] is true.
 */
@Composable
fun ListCard(
    @DrawableRes icon: Int,
    title: String,
    message: String?,
    modifier: Modifier = Modifier,
    announced: Boolean = false,
    progress: CardProgress? = null,
    onDismiss: (() -> Unit)? = null,
    button: (@Composable () -> Unit)? = null,
) {
    val colors = EchinosTheme.colors
    val titleStyle = EchinosTheme.type.body.copy(fontWeight = FontWeight.Bold)
    val large = isLargeFont()
    Box(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(EchinosShapes.card)
            .background(colors.surface)
            .then(modifier),
    ) {
        Row(
            // × brings its own space around it.
            Modifier.padding(start = 12.dp, end = if (onDismiss != null) 0.dp else 12.dp),
            verticalAlignment = if (large) Alignment.Top else Alignment.CenterVertically,
        ) {
            // At the top the icon and × are centred on the title's first line.
            val iconSpace = if (large) with(LocalDensity.current) { titleStyle.lineHeight.toDp() } else 24.dp
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 12.dp, end = 12.dp)
                    .heightIn(min = iconSpace),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = colors.ink)
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
            ) {
                Text(
                    text = title,
                    style = titleStyle,
                    color = colors.ink,
                    modifier = Modifier
                        .semantics { if (announced) liveRegion = LiveRegionMode.Polite }
                        .testTag(ListCardTestTags.TITLE),
                )
                if (message != null) {
                    Text(
                        text = message,
                        style = EchinosTheme.type.meta,
                        color = colors.fadedInk,
                        modifier = Modifier.testTag(ListCardTestTags.MESSAGE),
                    )
                }
                if (button != null && large) {
                    Box(Modifier.padding(top = 8.dp)) { button() }
                }
            }
            if (button != null && !large) {
                // Away from ×, so a slip does not close the card.
                Box(Modifier.padding(start = 8.dp, top = 12.dp, end = if (onDismiss != null) 8.dp else 0.dp, bottom = 12.dp)) {
                    button()
                }
            }
            if (onDismiss != null) {
                AppIconButton(
                    icon = R.drawable.ic_close,
                    contentDescription = stringResource(R.string.snackbar_dismiss),
                    onClick = onDismiss,
                    modifier = Modifier
                        .padding(top = if (large) maxOf(0.dp, 12.dp + (iconSpace - EchinosSizes.touchTarget) / 2) else 0.dp)
                        .testTag(ListCardTestTags.DISMISS),
                )
            }
        }
        if (progress != null) {
            val fraction = progress.fraction?.coerceIn(0f, 1f)
            val line = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(4.dp)
                .semantics {
                    progressBarRangeInfo =
                        fraction?.let { ProgressBarRangeInfo(it, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate
                }
                .testTag(ListCardTestTags.PROGRESS)
            if (fraction == null) {
                IndeterminateLine(colors.accent, colors.tray, line)
            } else {
                Canvas(line) { drawSegment(colors.tray, colors.accent, start = 0f, end = fraction) }
            }
        }
    }
}
