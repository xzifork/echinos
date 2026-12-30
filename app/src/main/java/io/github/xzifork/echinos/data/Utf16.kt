package io.github.xzifork.echinos.data

/**
 * UTF-16 text that UTF-8 can encode. A string may hold half of a surrogate pair (cut in the middle of an emoji), which
 * neither a stored value nor a backup file may keep.
 */
object Utf16 {
    /** True when [text] has no unpaired surrogate. */
    fun isWellFormed(text: String): Boolean = text.indices.none { isLoneSurrogate(text, it) }

    /** [text] with every unpaired surrogate replaced by U+FFFD (the replacement character); unchanged otherwise. */
    fun replaceLoneSurrogates(text: String): String =
        if (isWellFormed(text)) text else String(CharArray(text.length) { if (isLoneSurrogate(text, it)) '\uFFFD' else text[it] })

    /** A high surrogate without a low one right after it, or a low one without a high one right before it. */
    private fun isLoneSurrogate(text: String, index: Int): Boolean {
        val c = text[index]
        return when {
            c.isHighSurrogate() -> text.getOrNull(index + 1)?.isLowSurrogate() != true
            c.isLowSurrogate() -> text.getOrNull(index - 1)?.isHighSurrogate() != true
            else -> false
        }
    }
}
