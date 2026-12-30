package io.github.xzifork.echinos.data.archive

import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * The one place that formats and parses the backup archive's times. Pure Kotlin (plain JUnit tests).
 *
 * Format: ISO-8601 with exactly three fraction digits and an offset, `2026-11-20T18:41:07.000-05:00`; offset zero is
 * written `Z`. Years 0001–9999. Every value round-trips to the same epoch milliseconds, so `captured_at == added_at`
 * (an import without a photo time) stays exactly true after an import.
 */
object TimeCodec {

    /** A parsed time: its instant in epoch milliseconds and the offset it was written with, in whole minutes. */
    data class ParsedTime(val epochMillis: Long, val offsetMinutes: Int)

    /** The largest offset the format holds (as `java.time.ZoneOffset`): ±18:00. */
    const val MAX_OFFSET_MINUTES = 18 * 60

    private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSXXX")

    /**
     * Strict: four-digit year, two-digit month, day, hour, minute and second, an optional fraction of one to three
     * digits (never a sub-millisecond part), then `Z` or `±HH:MM` (never offset seconds).
     */
    private val PATTERN = Regex(
        """\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,3})?(?:Z|[+-]\d{2}:\d{2})""",
    )

    /** Whether [epochMillis] written with [offsetMinutes] fits the format (offset within ±18:00, year 0001–9999). */
    fun canFormat(epochMillis: Long, offsetMinutes: Int): Boolean {
        if (offsetMinutes < -MAX_OFFSET_MINUTES || offsetMinutes > MAX_OFFSET_MINUTES) return false
        val year = try {
            atOffset(epochMillis, offsetMinutes).year
        } catch (e: DateTimeException) {
            return false
        }
        return year in 1..9999
    }

    /** [epochMillis] in UTC (`…Z`): for instants the app records without an offset. */
    fun formatUtc(epochMillis: Long): String = format(epochMillis, 0)

    /** [epochMillis] as local time with [offsetMinutes] (for `captured_at`, its own recorded offset). */
    fun format(epochMillis: Long, offsetMinutes: Int): String {
        require(canFormat(epochMillis, offsetMinutes)) { "Time $epochMillis with offset $offsetMinutes cannot be written" }
        return atOffset(epochMillis, offsetMinutes).format(FORMATTER)
    }

    private fun atOffset(epochMillis: Long, offsetMinutes: Int): OffsetDateTime =
        Instant.ofEpochMilli(epochMillis).atOffset(ZoneOffset.ofTotalSeconds(offsetMinutes * 60))

    /**
     * Parses [text] strictly, or returns null when it is not a valid time of the format: no offset, more than three
     * fraction digits, offset seconds, an offset beyond ±18:00, a date or time that does not exist (30 February,
     * hour 24), or any other deviation.
     */
    fun parse(text: String): ParsedTime? {
        if (!PATTERN.matches(text)) return null
        val time = try {
            OffsetDateTime.parse(text)
        } catch (e: DateTimeParseException) {
            return null
        }
        if (time.year < 1) return null
        return ParsedTime(time.toInstant().toEpochMilli(), time.offset.totalSeconds / 60)
    }
}
