package com.receiptvault.app.data.extraction

import java.time.DateTimeException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Finds the date of the purchase.
 *
 * 03/04 is the fourth of March, unless another date on the paper is one only with the day first.
 *
 * What is no date as it is printed is read as the recognizer errs: a letter for a digit, a slashed zero as an 8 or 9, a mark
 * lost or misread, a letter wrong in the month's name. Such a date comes after the printed ones that can be the purchase, but
 * not on the paper of a stay or rental, and is unsure unless the same date is printed as well. A date after the day of the
 * scan or photo is none.
 *
 * Of several dates the purchase is the one beside a time or the word "Date", or with the month's name at the top (a ride's,
 * above the card's charge); a due or return date only when there is no other, and an offer's last day never. Of a stay or
 * rental it is the day of the last payment, or else the departure, or else the latest date (the last night).
 */
internal object DateRule {

    /** The dates in order of preference, the found one first, then the other readings (03/04); and whether it may be wrong. */
    class Result(val dates: List<Candidate>, val unsure: Boolean)

    /**
     * @param capturedOn the day of the scan or photo.
     * @param isForeign whether the paper can come from a country that writes the day first.
     */
    fun find(rows: List<String>, capturedOn: LocalDate, isForeign: Boolean): Result {
        val hasStay = rows.any(STAY::containsMatchIn)
        val reader = Reader(capturedOn, isDayFirst(rows, capturedOn), isForeign, isStay = hasStay || rows.any(RENTAL::containsMatchIn))
        val dates = rows.flatMapIndexed { i, row -> reader.dates(row, i) }

        val isStay = hasStay || dates.any { it.role == Role.DEPARTURE }
        val sorted = dates.sortedWith(
            if (isStay) {
                compareBy(PrintedDate::role).thenByDescending { it.date }
            } else {
                compareBy({ it.role == Role.LATER }, { !it.isPrinted }, { !it.isLabelled }, { it.isBeforeAmount })
            },
        )
        val found = sorted.firstOrNull() ?: return Result(emptyList(), false)
        val candidates = sorted.flatMap { date -> date.readings.map { it to date.row } }
            // 12/05/26 can also be a day in 2012: offered after the other dates on the paper.
            .sortedBy { (date) -> isYearsOlder(date, found.date) }
            .map { (date, row) -> Candidate(date.toString(), row) }
        return Result(
            candidates.distinctBy { it.value },
            unsure = found.isUnsure || dates.none { it.date == found.date && it.isPrinted } ||
                isStay && dates.any { it.date != found.date } ||
                dates.any { it.role != Role.LATER && lacksADigit(it.date, found.date) },
        )
    }

    /** What a date is on the paper of a stay or rental, the likeliest day of the purchase first; elsewhere only [LATER] counts. */
    private enum class Role { PAYMENT, DEPARTURE, OTHER, LATER }

    /**
     * @param readings the days its digits can be (03/04, 26-12-05), the likeliest first.
     * @param isUnsure whether another of them is as likely.
     * @param isPrinted whether it is printed as it was read.
     * @param isLabelled whether it stands beside a time or the word "Date", or at the top with the month's name.
     */
    private class PrintedDate(
        val row: Int,
        val readings: List<LocalDate>,
        val isUnsure: Boolean,
        val isPrinted: Boolean,
        val role: Role,
        val isLabelled: Boolean,
        val isBeforeAmount: Boolean,
    ) {
        val date: LocalDate get() = readings.first()
    }

    /** Whether two dates are the same but for a digit missing in the day or month: "10/17/26" and "1/17/26". */
    private fun lacksADigit(a: LocalDate, b: LocalDate): Boolean {
        fun isPart(x: Int, y: Int) = x != y && ("$x" in "$y" || "$y" in "$x")
        return a.year == b.year &&
            (a.dayOfMonth == b.dayOfMonth && isPart(a.monthValue, b.monthValue) || a.month == b.month && isPart(a.dayOfMonth, b.dayOfMonth))
    }

    private fun isYearsOlder(date: LocalDate, than: LocalDate): Boolean = date < than.minusYears(YEARS)

    /** Whether the paper has a date that is one only with the day first ("17/10/2026"), and none that is one only with the month first. */
    private fun isDayFirst(rows: List<String>, capturedOn: LocalDate): Boolean {
        val now = capturedOn.year % 100
        val dates = rows.flatMap(NUMBERS.pattern::findAll).map { match -> parts(match).map(String::toInt) }
        return dates.none { (a, b) -> a in 1..12 && b in 13..31 } &&
            // Not "26/10/17", which can have the year first, nor "Part 30-05-88": a card or warranty ends within ten years.
            dates.any { (a, b, year) -> a in 13..31 && b in 1..12 && (year > 99 || a > now && year <= now + 10) }
    }

    private class Reader(val capturedOn: LocalDate, val dayFirst: Boolean, val isForeign: Boolean, val isStay: Boolean) {

        /** The dates on row [index]; a space read into one is taken out, unless that gives none ("10/17/20 28"). */
        fun dates(printed: String, index: Int): List<PrintedDate> {
            val row = SPACE_INSIDE.replace(printed, "")
            return dates(row, printed, index).ifEmpty { if (row == printed) emptyList() else dates(printed, printed, index) }
        }

        /** The dates on [row], as they are printed or else as they are misread. */
        private fun dates(row: String, printed: String, index: Int): List<PrintedDate> {
            val used = mutableListOf<IntRange>()
            return SHAPES.flatMap { shape ->
                generateSequence(find(row, shape, 0)) { find(row, shape, it.range.first + 1) }
                    .filter { match -> used.none { it.first <= match.range.last && match.range.first <= it.last } }
                    .mapNotNull { match ->
                        dateOf(row, index, match, readings(shape, match), isPrinted = !shape.isMisread && match.value in printed)
                            ?.also { used += match.range }
                    }.toList()
            }
        }

        private fun find(row: String, shape: Shape, from: Int): MatchResult? =
            generateSequence(shape.pattern.find(row, from)) { shape.pattern.find(row, it.range.first + 1) }
                .firstOrNull { !shape.isMisread || isDateLike(row, it, shape) }

        /** The days a match can be: in the paper's order, in the other one, and with the year first (26-12-05); null for none. */
        private fun readings(shape: Shape, match: MatchResult): List<LocalDate?> {
            val (a, b, c) = parts(match)
            fun read(day: (String, String, String) -> LocalDate?) = when (shape.order) {
                Order.MONTH_DAY_YEAR -> listOf(day(c, a, b))
                Order.DAY_MONTH_YEAR -> listOf(day(c, b, a))
                Order.YEAR_MONTH_DAY -> listOf(day(a, b, c))
                Order.NUMBERS -> {
                    val orders = listOf(day(c, a, b), day(c, b, a))
                    val isYearFirst = !shape.isMisread && a.length == 2 && c.length == 2
                    (if (dayFirst) orders.reversed() else orders) + if (isYearFirst) day(a, b, c) else null
                }
            }
            val readings = read(::day)
            return if (shape.isMisread && readings.all { it == null }) read(::dayWithZeros) else readings
        }

        /** The likeliest of [readings], in the order they come; null when none is a day up to the scan. */
        private fun dateOf(row: String, index: Int, match: MatchResult, readings: List<LocalDate?>, isPrinted: Boolean): PrintedDate? {
            fun isAhead(date: LocalDate?) = date != null && date > capturedOn
            val (own, other, anyYearFirst) = List(3) { i -> readings.getOrNull(i)?.takeUnless(::isAhead) }
            val isOwnAhead = isAhead(readings[0])
            // Beside a day after the scan ("Return by 01/09/27") only a year of now is one.
            val isAnyAhead = readings.take(2).any(::isAhead)
            val yearFirst = anyYearFirst?.takeIf { !isAnyAhead || it.year >= capturedOn.year - 1 }
            val yearLast = own ?: other
            val isOfThisYear = yearFirst != null && yearFirst > capturedOn.minusYears(1)
            val isYearFirst = yearFirst != null &&
                (yearLast == null || isLikelier(yearFirst, yearLast) || own == null && isOfThisYear && isYearsOlder(yearLast, yearFirst))
            val date = (if (isYearFirst) yearFirst else yearLast) ?: return null

            val before = row.substring(0, match.range.first)
            fun hasLabel(label: Regex) = label.find(before, startIndex = maxOf(0, before.length - LABEL_LENGTH)) != null
            if (hasLabel(EXPIRY)) return null
            val isReturn = isStay && RETURN.containsMatchIn(before)
            val isDeparture = isReturn || isDeparture(before)
            val isLater = !isReturn && hasLabel(LATER)
            return PrintedDate(
                row = index,
                readings = listOfNotNull(date, own, other, yearFirst).distinct(),
                // It has a label for a later day, or is one in the paper's order; or another reading is as likely.
                isUnsure = isOwnAhead || isLater ||
                    yearFirst != null && yearLast != null && yearFirst > yearLast && (isOfThisYear || own == null) ||
                    own != null && other != null && own != other && (isForeign || isLikelier(other, own)),
                isPrinted = isPrinted,
                role = when {
                    TotalRule.isPayment(row) && !isLater && !isOwnAhead -> Role.PAYMENT
                    isDeparture && !isOwnAhead -> Role.DEPARTURE
                    isDeparture || isLater || isYearFirst && isAnyAhead -> Role.LATER
                    else -> Role.OTHER
                },
                isLabelled = TIME_OR_LABEL.containsMatchIn(row) || index < TOP_ROWS && match.value.any(Char::isLetter),
                isBeforeAmount = AMOUNT_AT_END.containsMatchIn(row),
            )
        }

        /** Whether [other] lies only days before the scan and [date] months. */
        private fun isLikelier(other: LocalDate, date: LocalDate): Boolean =
            ChronoUnit.DAYS.between(other, capturedOn) <= RECENT_DAYS && ChronoUnit.DAYS.between(date, capturedOn) > OLD_DAYS
    }

    /** Whether the date behind [before] is the end of a stay or rental. */
    private fun isDeparture(before: String): Boolean {
        // "Arrival/Departure: 10/12/2026 - 10/14/2026": the second one.
        val both = ARRIVAL_AND_DEPARTURE.find(before) ?: return DEPARTURE.containsMatchIn(before)
        return before.substring(both.range.last + 1).any(Char::isDigit)
    }

    /** The three parts of a date, without the mark between them. */
    private fun parts(match: MatchResult): List<String> = match.groupValues.drop(1).filter { it !in "/.-" }

    /**
     * Whether a [match] of one of the [MISREAD] shapes is a date, not other numbers in a row: most of its signs are digits, and
     * the marks of a date, a year of four digits or a time or the word "Date" beside it speak for it.
     */
    private fun isDateLike(row: String, match: MatchResult, shape: Shape): Boolean {
        val groups = match.groups.drop(1).filterNotNull()
        val marks = groups.zipWithNext { a, b -> row.substring(a.range.last + 1, b.range.first).trim() }
        val numbers = groups.map { it.value }.filter { it.length < 3 || it[0] in "2Zz" }
        if (numbers.sumOf { number -> number.sumOf { sign -> if (sign.isDigit()) 1L else -1L } } < 2) return false
        val hasYear = numbers.any { it.length > 3 }
        val isBeside = TIME_OR_LABEL_BEFORE.containsMatchIn(row.substring(0, match.range.first)) ||
            TIME_BEHIND.containsMatchIn(row.substring(match.range.last + 1))
        return when (shape.order) {
            Order.MONTH_DAY_YEAR, Order.DAY_MONTH_YEAR -> hasYear || isBeside || marks[1].any { it in "'’`\"*," }
            Order.YEAR_MONTH_DAY -> marks.any { "/" in it || "-" in it }
            Order.NUMBERS -> marks[0] == marks[1] && marks[0] in listOf("/", "-", ".") ||
                (if (hasYear) isBeside || marks.any(String::isNotEmpty) else isBeside && ("/" in marks || "" !in marks))
        }
    }

    private fun day(year: String, month: String, day: String): LocalDate? = try {
        LocalDate.of(2000 + numberOf(year) % 100, if (month.length > 2) monthOf(month) else numberOf(month), numberOf(day))
    } catch (e: DateTimeException) {
        null
    }

    private fun numberOf(printed: String): Int = Misreadings.withDigits(printed).filter(Char::isDigit).toIntOrNull() ?: 0

    /** The [day] when a month or day that is none has a slashed zero read as 8 or 9 ("88/14/2026"); null when it can be several. */
    private fun dayWithZeros(year: String, month: String, day: String): LocalDate? {
        fun numbers(number: String, last: Int) =
            if (numberOf(number) in 1..last) listOf(number) else number.indices.filter { number[it] in "89" }.map { number.replaceRange(it, it + 1, "0") }
        return numbers(month, 12).flatMap { m -> numbers(day, 31).mapNotNull { d -> day(year, m, d) } }.distinct().singleOrNull()
    }

    /** The month [name] is, or the only one it differs from in one letter ("Noy"); 0 when it is none. */
    private fun monthOf(name: String): Int {
        val text = Misreadings.withLetters(name)
        fun isLike(month: String) = month.length == text.length && Misreadings.differences(month, text) <= 1
        return MONTHS.indexOfFirst { it.startsWith(text) || text == "SEPT" && it == "SEPTEMBER" }.takeIf { it >= 0 }?.plus(1)
            ?: MONTHS.indices.singleOrNull { isLike(MONTHS[it]) || isLike(MONTHS[it].take(3)) }?.plus(1) ?: 0
    }

    /** A date is unsure when another reading is at most this many days before the scan … */
    private const val RECENT_DAYS = 14L

    /** … and the date itself more than this many. */
    private const val OLD_DAYS = 31L

    /** From this many years on, an older reading is the less likely one. */
    private const val YEARS = 2L
    private const val LABEL_LENGTH = 22
    private const val TOP_ROWS = 3

    private val MONTHS = listOf(
        "JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE", "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER",
    )

    /** Its O and L are often read as digits: "0ct", "Ju1". */
    private const val MONTH_NAMES = "JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUNE?|JU[L1]Y?|AUG(?:UST)?|SEPT?(?:EMBER)?|" +
        "[O0]CT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?"
    const val MONTH_NAME = "($MONTH_NAMES)"

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    private enum class Order { MONTH_DAY_YEAR, DAY_MONTH_YEAR, YEAR_MONTH_DAY, NUMBERS }

    /** One way to write a date: its [pattern] has a group for each of the three parts, in this [order]. */
    private class Shape(val order: Order, text: String, val isMisread: Boolean = false) {
        val pattern = pattern(text)
    }

    /** A year of four digits, also with a time glued on, or of two that are not the start of a time or a misread year ("20te"). */
    private const val YEAR = "(20[0-9]{2}|(?!20[A-Z])[0-9]{2}(?![0-9]|:[0-9]{2}|[A-Z][0-9]))"
    private const val DAY = "([0-9]{1,2})(?:ST|ND|RD|TH)?"

    private val NUMBERS = Shape(Order.NUMBERS, "(?<![0-9.,$/|-])(?<!(?<![A-Z])[IL])([0-9]{1,2}) ?([/.-])\\2? ?([0-9]{1,2}) ?\\2{1,2} ?$YEAR")

    /** The ways dates are printed. */
    private val PRINTED = listOf(
        // Dec 21, 2013; Dec.21'13, also with the mark read as " or *; Dec-21-13
        Shape(Order.MONTH_DAY_YEAR, "(?<![A-Z])$MONTH_NAME\\.?[ /-]{0,2}$DAY ?['’`\"*,./-] ?$YEAR"),
        // Dec 21 2013; Jun 24 20:49:53 2018
        Shape(Order.MONTH_DAY_YEAR, "(?<![A-Z])$MONTH_NAME\\.?[ /-]{0,2}$DAY (?:[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})? ?(?:[AP]M)? ?(?:[A-Z]{3} )?)?(20[0-9]{2})(?![0-9])"),
        Shape(Order.DAY_MONTH_YEAR, "(?<![0-9])$DAY[ .,/-]{0,2}$MONTH_NAME[ .,/'’\"-]{0,3}$YEAR"),
        Shape(Order.YEAR_MONTH_DAY, "(?<![0-9.,$/])(20[0-9]{2})([/.-])([0-9]{1,2})\\2([0-9]{1,2})(?![0-9])"),
        NUMBERS,
    )

    /** A digit, or what one is misread as. */
    private const val DIGIT = "[0-9OQDELI|!\\\\TZSB)\\]]"
    private const val GAP = "[ /.,'’`\"*-]{1,3}"
    private const val MISREAD_NAME = "($MONTH_NAMES|[\\p{L}0-9]{3}|\\p{L}{4,9})"
    private const val MISREAD_YEAR = "([2Z][0OQDE89B]{1,2}$DIGIT{2}(?!$DIGIT)|[0-3OQDLI|!]$DIGIT(?![0-9A-Z:]))"

    /** What the recognizer makes of them. */
    private val MISREAD = listOf(
        Shape(Order.MONTH_DAY_YEAR, "(?<![\\p{L}0-9])$MISREAD_NAME(?:$GAP)?(?!20[0-9]{2})($DIGIT{1,2})(?:ST|ND|RD|TH)?(?:$GAP)?$MISREAD_YEAR", isMisread = true),
        Shape(Order.DAY_MONTH_YEAR, "(?<![\\p{L}0-9])($DIGIT{1,2})(?:ST|ND|RD|TH)?(?:$GAP)?$MISREAD_NAME(?:$GAP)?$MISREAD_YEAR", isMisread = true),
        // A mark can be lost between two digits each ("1018/2026"), or a slash be read as another sign beside the other one
        // ("10/1772026"). "2025-2026" is no day.
        Shape(
            Order.NUMBERS,
            "(?<![0-9$/-])(?<![A-Z](?=[A-Z]))(?!20[0-9]{2}(?![0-9]))" +
                "($DIGIT{1,2})(?:$GAP|[17RLI|](?=$DIGIT{2}/)|(?<=[0-3OQDLI|!89]$DIGIT)(?=$DIGIT{2}(?!$DIGIT)))" +
                "(?!20[0-9]{2}(?![0-9]))($DIGIT{1,2})(?:$GAP|:(?=20)|(?<=/$DIGIT{2})[17RLI|](?=20)|(?<=/$DIGIT{1,2}|$DIGIT{2})(?=20|$DIGIT{2}(?!$DIGIT)))" +
                "$MISREAD_YEAR(?![0-9-])",
            isMisread = true,
        ),
        Shape(Order.YEAR_MONTH_DAY, "(?<![0-9-])(2[089][0-9]{2})$GAP($DIGIT{1,2})$GAP($DIGIT{1,2})(?![0-9:-])", isMisread = true),
    )
    private val SHAPES = PRINTED + MISREAD

    /** A space read into the day or year: "10/1 7/2026", "10/17/202 6", "10/17/2 026", or "10/17/20 26" with only a time behind it. */
    private val SPACE_INSIDE = Regex(
        "(?<=(?<![0-9/])[0-9]{1,2}/[0-3]) (?=[0-9]/20[0-9]{2})|(?<=[/.-]20[0-9]) (?=[0-9](?![0-9:/.]))|" +
            "(?<=[/.-] ?2) (?=[089][0-9]{2}(?![0-9:/.]))|(?<=[/.-]20) (?=[0-2][0-9](?:\\s*$| [0-9]{1,2}:[0-9]))",
    )

    /** The last day of an offer, a coupon or a card, never the day of the purchase; not "Drive thru", nor when its own date stands before this one. */
    private val EXPIRY = pattern("(?:\\bEX.IR|\\bENDS\\b|(?<!\\bDR.VE[ -]{0,2})\\bTHRU\\b)(?!.*[0-9]/[0-9])")
    private val LATER = pattern(
        "ARRIV|CHECK.?IN(?![A-Z])|PICK.?UP|DELIVER|RETURN(?!ED ON)|VALID|UNTIL|THRU|THROUGH|" +
            "(?<!\\b(?:SERVED|SOLD|PRINTED|ISSUED|PREPARED|PAID) )\\bBY\\b|DUE|BIRTH|DOB|SINCE|WARRANT|EFFECTIVE",
    )

    private val RENTAL = pattern("\\bRENT(?:ALS?|ED|ING|ER)\\b")

    /** Words of a stay or rental; not "DEPARTMENT", "SELF CHECK OUT", "PICK-UP IN STORE", "Tea Room" or "Late Night". */
    private val STAY = pattern(
        "\\b(?:ARRIV|DEPART(?!MENT)|RETURNED ON|FOLIO|NIGHTS\\b|" +
            "(?:(?<!SELF[ -]?)CHECK.?(?:IN|OUT)|PICK.?UP)\\W*(?:DATE|TIME|LOCATION|RETURN|[0-9]{1,2}[/:.-]|$)|" +
            "ROOM\\W*(?:[0-9]|NO\\b|NUMBER|NAME|RATE|TYPE|CHARGE|TAX))|[0-9] NIGHT\\b",
    )

    private const val RIGHT_BEFORE_DATE = "(?:\\W*(?:DATE|TIME))*\\W*(?:(?:MON|TUE|WED|THU|FRI|SAT|SUN)[A-Z]*\\W*)?$"
    private val DEPARTURE = pattern("\\b(?:(?<!SELF[ -]?)CHECK(?:ED)?.?OUT|DEPART(?:URE|ED)?|EXIT(?:ED)?|RETURNED ON)$RIGHT_BEFORE_DATE")

    /** The end of a rental; elsewhere the last day to bring something back. Alone only at the start of the row, as rentals print it. */
    private val RETURN = pattern("(?:\\bRETURN(?= DATE)|^\\W{0,3}RETURN)$RIGHT_BEFORE_DATE")
    private val ARRIVAL_AND_DEPARTURE = pattern(
        "\\b(?:ARRIV(?:AL|E|ED)?|CHECK.?IN)(?: (?:DATE|TIME))?\\W{1,3}(?:(?:AND|TO) )?(?:DEPART(?:URE|ED)?|(?:CHECK.?)?OUT)\\b",
    )

    /** The minutes can be misread ("16:A2"). */
    private const val TIME = "(?:[0-9]:[0-9][0-9A-Z]|[0-9]{2}:[A-Z][0-9])"
    private val TIME_OR_LABEL = pattern("$TIME|DATE")
    private val TIME_OR_LABEL_BEFORE = pattern("(?:$TIME(?: ?[AP]M)?|DATE)\\W*$")
    private val TIME_BEHIND = pattern("^\\W*$DIGIT{1,2} ?[:;]$DIGIT")
    private val AMOUNT_AT_END = Regex("[0-9][.,][0-9]{2}\\s*$")
}
