package com.receiptvault.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** What was typed into a text field, with its cursor. The caller of the field holds the text and may refuse or change it. */
class TypedText(text: String, selection: TextRange = TextRange(text.length)) {
    private var typed by mutableStateOf(TextFieldValue(text, selection))
    private var reported = text

    /** The value of the field while its caller holds [text]. */
    @Composable
    fun shown(text: String): TextFieldValue {
        SideEffect { reported = text }
        return if (typed.text == text) typed else TextFieldValue(text, TextRange(text.length))
    }

    /** Reports a changed text. Several changes can come before the next composition, and the last may undo the first. */
    fun onValueChange(value: TextFieldValue, onChange: (String) -> Unit) {
        typed = value
        if (value.text == reported) return
        reported = value.text
        onChange(value.text)
    }
}
