package io.github.xzifork.echinos.ui

import android.content.Context
import io.github.xzifork.echinos.R
import java.math.BigDecimal
import java.math.RoundingMode

/** "5.6 MB" or "1.2 GB": always one decimal, unlike the platform's formatter, so the text does not jump while an amount grows. */
fun fileSize(context: Context, bytes: Long): String = size(context, bytes, megabyteDecimals = 1, RoundingMode.HALF_UP)

/**
 * How much storage a "Not enough space" message asks the user to free ("15 MB", "1.3 GB") when [missingBytes] are missing:
 * rounded up, so the advice never asks for less.
 */
fun spaceToFree(context: Context, missingBytes: Long): String =
    size(context, missingBytes, megabyteDecimals = 0, RoundingMode.CEILING)

/** Never zero, and in megabytes only below 1000 of them, also after rounding. */
private fun size(context: Context, bytes: Long, megabyteDecimals: Int, rounding: RoundingMode): String {
    val megabytes = BigDecimal(bytes).movePointLeft(6).setScale(megabyteDecimals, rounding).run { max(ulp()) }
    val isGigabytes = megabytes >= BigDecimal(1000)
    val amount = if (isGigabytes) BigDecimal(bytes).movePointLeft(9).setScale(1, rounding) else megabytes
    val number = String.format(context.resources.configuration.locales[0], "%.${amount.scale()}f", amount)
    return context.getString(if (isGigabytes) R.string.size_gigabytes else R.string.size_megabytes, number)
}
