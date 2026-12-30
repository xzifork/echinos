package io.github.xzifork.echinos.data

import androidx.compose.runtime.Immutable
import java.io.File

/**
 * One page as it leaves the app, through Android's share sheet or into the gallery: its 1-based [number] in the
 * receipt, its stored [file], and the [displayName] and [mimeType] others see.
 */
@Immutable
data class SharedPage(val number: Int, val file: File, val displayName: String, val mimeType: String)
