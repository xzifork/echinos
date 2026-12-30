package io.github.xzifork.echinos.ui

import android.content.Context
import android.text.format.Formatter

/** How much storage a "Not enough space" message asks the user to free ("15 MB") when [missingBytes] are missing. */
fun spaceToFree(context: Context, missingBytes: Long): String =
    Formatter.formatShortFileSize(context, roundUpToWholeMegabytes(missingBytes))

/**
 * [bytes] rounded up to whole megabytes (the SI megabytes the platform's file-size formatter uses), at least one, so
 * the advice never asks for less than is missing.
 */
internal fun roundUpToWholeMegabytes(bytes: Long): Long {
    val megabyte = 1_000_000L
    return maxOf(1L, (bytes + megabyte - 1) / megabyte) * megabyte
}
