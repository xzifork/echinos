package io.github.xzifork.echinos.data.extraction

/** Puts right what text recognition often misreads in the words and amounts around a total. */
internal object Misreadings {

    /** [row] with misread label words ("T0TAI") put right, unless it has one as it was read. */
    fun withLabels(row: String): String = if (LABEL.containsMatchIn(row)) row else WORD.replace(row) { labelWord(it.value) }

    /**
     * [row], its labels put right, with misread amounts put right as well: a letter O among the digits ("5.O0"), the same mark for
     * the thousands and the decimals ("1.234.56"), and beside a word for the total or a currency sign a space or dash in the
     * number or for its point ("TOTAL 1, 234.56", "TOTAL $1 2.50", "TOTAL 12 50").
     */
    fun withAmounts(row: String): String {
        val text = TWO_MARKS.replace(LETTER_O.replace(row, "0"), "$1,$3.$4")
        return listOf(SPLIT, SPLIT_BY_SIGN).fold(text) { read, split ->
            split.replace(read) { it.groupValues[1] + it.groupValues[2].filter(Char::isDigit) + "." + it.groupValues[3] }
        }
    }

    /** [text] in capitals, with the letters its digits and bars can be ("T0TA|"). */
    fun withLetters(text: String): String = text.uppercase().map { LETTERS[it] ?: it }.joinToString("")

    /** [text] with the digits its letters and bars can be ("O6/l7/2O26"). */
    fun withDigits(text: String): String = text.uppercase().map { DIGITS[it] ?: it }.joinToString("")

    /** How many letters are wrong, missing or extra in [read]. */
    fun differences(read: String, text: String): Int {
        var above = IntArray(text.length + 1) { it }
        read.forEachIndexed { i, letter ->
            val row = IntArray(text.length + 1)
            row[0] = i + 1
            for (j in text.indices) row[j + 1] = minOf(above[j + 1] + 1, row[j] + 1, above[j] + if (letter == text[j]) 0 else 1)
            above = row
        }
        return above.last()
    }

    /** The label word [word] was read from, with digits for letters or one letter wrong, missing or extra; else [word]. */
    private fun labelWord(word: String): String {
        val letters = withLetters(word)
        if (letters in OTHER_WORDS) return word
        return LABEL_WORDS.firstOrNull { differences(letters, it) <= 1 } ?: SHORT_WORDS.firstOrNull { withDigits(it) == withDigits(word) } ?: word
    }

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    /** The signs that are read for each other: a digit, the letter it stands for, and what else either is read as. */
    private val LOOK_ALIKES = listOf("0OQDE", "1LI|!\\T)]", "2Z", "5S", "8B")
    private val LETTERS = LOOK_ALIKES.flatMap { signs -> signs.filterNot(Char::isLetter).map { it to signs[1] } }.toMap()
    private val DIGITS = LOOK_ALIKES.flatMap { signs -> signs.map { it to signs[0] } }.toMap()

    private val LABEL_WORDS =
        listOf("TOTAL", "SUBTOTAL", "BALANCE", "AMOUNT", "PAYMENT", "CHANGE", "CREDIT", "DEBIT", "MASTERCARD", "TENDERED")

    /** Too short for another letter: only their look-alikes ("Vl5A"). */
    private val SHORT_WORDS = listOf("VISA", "CASH")

    /** Words of their own, one letter from a label word: items ("TV MOUNT"), names ("CHANG"), and plurals that name no total. */
    private val OTHER_WORDS = setOf(
        "AMOUNTS", "BALANCED", "BALANCES", "CHANCE", "CHANG", "CHANGED", "CHANGER", "CHANGES", "CHARGE", "CREDITS", "DEBI", "DEBT", "DEBUT",
        "MOUNT", "PAYMENTS", "RENDERED", "TONAL", "TOTALS", "VALANCE",
    )

    /** A label word as it is printed, also with an amount glued on ("TOTAL8.50"); not a part of "SU8TOTAL". */
    private val LABEL = pattern("(?<![a-z0-9])(?:${LABEL_WORDS.joinToString("|")})(?![a-z])")

    /** Not a word with the start of an amount glued on. */
    private val WORD = pattern("(?<![a-z0-9])[a-z][a-z0158!|]{3,10}(?![a-z0-9]|[.,][0-9])")

    /** The letter O in the decimals ("5.O0", "5.OO") or beside a currency sign ("$O.50"). */
    private val LETTER_O = pattern("(?<=[0-9][.,][0-9o]?)o(?![a-np-z])|(?<=\\$ ?)o(?=[.,][0-9])")

    /** The same mark for the thousands and the decimals. */
    private val TWO_MARKS = Regex("(?<![0-9.,])([0-9]{1,2})([.,])([0-9]{3})\\2([0-9]{2})(?![0-9.,])")

    private const val TOTAL = "(?:SUB)?TOTAL|AMOUNT|A[MN]T|BALANCE"

    /** An amount at the end of its row whose thousands or decimals are split off, and the decimals; "12,50" is printed so. */
    private const val PARTS = "([0-9]{1,4}(?!,[0-9])|[0-9]{1,3}(?:, [0-9]{3}(?=\\.)|\\. [0-9]{3}(?=,)))"

    /** Right after a word for the total, its parts or the tax; behind "DUE" no dash: it can be a date's. */
    private val SPLIT = pattern("(\\b(?:$TOTAL|TAX)\\b(?:[^a-z0-9]{0,4}| DUE\\b[^a-z0-9]{0,4}(?=[0-9]+[ ,.]))\\p{Sc}? ?)$PARTS[ .,-]{1,2}([0-9]{2})$")

    /** Behind a currency sign, "$" also read as an S; not "VISA 12-27", "TAX ID 12-34" or a card's digits. */
    private val SPLIT_BY_SIGN = pattern("((?:\\p{Sc} ?|\\bS(?=[0-9]{1,3} )))([0-9]{1,4}|[1-9][0-9]{0,2} [0-9]{1,2}(?=\\.))[ .-]([0-9]{2})$")
}
