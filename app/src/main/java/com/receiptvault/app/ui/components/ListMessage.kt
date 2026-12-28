package com.receiptvault.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/** What stands in place of receipts: a title, one short line and, where one helps, a button. */
@Composable
internal fun ListMessage(
    title: String,
    titleTag: String,
    hint: String?,
    hintTag: String,
    modifier: Modifier = Modifier,
    button: @Composable () -> Unit = {},
) {
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = ReceiptVaultTheme.type.dialogTitle,
            color = colors.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(titleTag),
        )
        if (hint != null) {
            Text(
                text = hint,
                style = ReceiptVaultTheme.type.body,
                color = colors.fadedInk,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag(hintTag),
            )
        }
        button()
    }
}
