package io.github.xzifork.echinos.ui

import android.content.Context
import android.text.format.Formatter
import io.github.xzifork.echinos.R

/**
 * "5.6 MB" or "1.2 GB", never less than "0.1 MB". Always one decimal, unlike the platform's formatter, so the text does not
 * jump while an amount grows.
 */
fun fileSize(context: Context, bytes: Long): String = if (bytes < 1_000_000_000) {
    context.getString(R.string.size_megabytes, maxOf(bytes / 1e6, 0.1))
} else {
    context.getString(R.string.size_gigabytes, bytes / 1e9)
}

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
