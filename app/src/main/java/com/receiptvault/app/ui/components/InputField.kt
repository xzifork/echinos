package com.receiptvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/**
 * An outlined field of one line, at least 48 dp high, with "Clear" while it holds text; its outline is the accent while it
 * has the focus. [hint] shows while it is empty. TalkBack reads [label].
 */
@Composable
fun InputField(
    text: String,
    onChange: (String) -> Unit,
    label: String,
    fieldTag: String,
    keyboardOptions: KeyboardOptions,
    modifier: Modifier = Modifier,
    hint: String? = null,
    @DrawableRes icon: Int? = null,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onFocused: () -> Unit = {},
) {
    val colors = ReceiptVaultTheme.colors
    var isFocused by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    // The caller holds the text and may refuse or change what was typed.
    val shown = if (typed.text == text) typed else TextFieldValue(text, TextRange(text.length))
    InputBox(icon, isFocused, modifier) {
        // The value-based overload, as in the editor.
        @Suppress("DEPRECATION")
        BasicTextField(
            value = shown,
            onValueChange = {
                typed = it
                if (it.text != text) onChange(it.text)
            },
            singleLine = true,
            textStyle = inputStyle().copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty() && hint != null) InputHint(hint, Modifier.clearAndSetSemantics {})
                    field()
                }
            },
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .onFocusChanged {
                    if (it.isFocused && !isFocused) onFocused()
                    isFocused = it.isFocused
                }
                .semantics { contentDescription = label }
                .testTag(fieldTag),
        )
        if (text.isNotEmpty()) AppIconButton(R.drawable.ic_clear, stringResource(R.string.edit_clear), onClick = { onChange("") })
    }
}

/** The outline of an [InputField], for what only looks like one, too. */
@Composable
fun InputBox(
    @DrawableRes icon: Int?,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = ReceiptVaultTheme.colors
    Row(
        modifier
            .heightIn(min = 48.dp)
            .background(colors.surface, ReceiptVaultShapes.card)
            .border(if (isFocused) 2.dp else 1.dp, if (isFocused) colors.accent else colors.fadedInk, ReceiptVaultShapes.card)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = colors.fadedInk, modifier = Modifier.size(22.dp))
        content()
    }
}

@Composable
fun InputHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = inputStyle(),
        color = ReceiptVaultTheme.colors.fadedInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun inputStyle() = ReceiptVaultTheme.type.captureButton.copy(fontWeight = FontWeight.Normal)
