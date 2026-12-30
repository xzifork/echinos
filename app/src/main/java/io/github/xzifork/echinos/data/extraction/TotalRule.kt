package io.github.xzifork.echinos.data.extraction

import io.github.xzifork.echinos.data.StoredValues
import java.math.BigDecimal
import kotlin.math.abs

/**
 * Finds the total: the amount paid, a printed tip included.
 *
 * Every row is what its words name: a total, a part of it, a tax or tip, a payment, change. The paper then says the same
 * amount in several ways: beside a word for the total, as what was paid, as subtotal plus tax, as cash minus change. An amount
 * that two of these agree on comes before all others, whatever the words beside them; among equals the likelier word decides,
 * and without any word the largest amount that is not known to be something else. A total smaller than its subtotal, with
 * nothing taken off, is misread: the subtotal plus tax stands in for it.
 *
 * Amounts are compared without their minus, in cents.
 */
internal object TotalRule {

    /**
     * @param rows the paper's rows as they were read here, a lost point put back.
     * @param amounts every amount on the paper, the likeliest total first.
     * @param isFound whether the first one is filled in as the total.
     * @param unsure whether that one may be wrong.
     */
    class Result(val rows: List<String>, val amounts: List<Candidate>, val isFound: Boolean, val unsure: Boolean)

    /** @param repaired the rows whose amounts were put right ([Misreadings.withAmounts]). */
    fun find(rows: List<String>, repaired: Set<Int>): Result {
        check(rows.size < 1_000_000) { "Too many rows" }
        val result = read(rows, repaired)
        val amounts = rows.map(Amounts::withDecimals).filter { it.isNotEmpty() }
        if (!result.unsure || amounts.size < 2 || rows.any(WHOLE_CURRENCY::containsMatchIn)) return result
        val largest = amounts.flatten().maxOf { it.cents }
        val withPoints = rows.map { withLostPoint(it, largest) }
        val pointed = rows.indices.filter { withPoints[it] != rows[it] }.toSet()
        return if (pointed.isEmpty()) result else read(withPoints, repaired + pointed, pointed)
    }

    /** [row] with the point put back in "TOTAL 2150", "SALE $2150" or "TAX 1.20 BAL 2150", when that is about as much as the [largest] amount. */
    private fun withLostPoint(row: String, largest: Long): String {
        val isPaid = PAYMENT.containsMatchIn(row) && POINTLESS_PRICE.containsMatchIn(row)
        // "AMOUNT DUE BY 15 OCT 2026" ends with a year.
        if (!isTotal(row) && !isPaid || isSentence(row) || MONTH.containsMatchIn(row)) return row
        if (Amounts.withDecimals(row).isNotEmpty() && !isBalance(row)) return row
        return POINTLESS.replace(row) {
            val number = it.value
            if (number.toLong() in largest / 10..largest * 10) "${number.dropLast(2)}.${number.takeLast(2)}" else number
        }
    }

    private fun read(rows: List<String>, repaired: Set<Int>, pointed: Set<Int> = emptySet()): Result {
        val exact = Ranking(rows, repaired, pointed, rows.map(Amounts::withDecimals))
        if (exact.hasTotal) return exact.result()
        // No amount with two decimals stands beside a total word: "¥1200", "1,234" and "12.5" count there as well.
        // Whole numbers on other rows are not taken as amounts, but the total is then not the only one.
        val whole = Ranking(
            rows,
            repaired,
            pointed,
            rows.mapIndexed { i, row ->
                val belowTotal = i > 0 && isTotal(rows[i - 1]) && !Amounts.hasWords(row) && Amounts.any(rows[i - 1]).isEmpty()
                val decimals = Amounts.withDecimals(row)
                when {
                    !isTotal(row) && !belowTotal -> decimals
                    // "Please pay the total amount by 15 Oct 2026"
                    isSentence(row) -> decimals.ifEmpty { Amounts.any(row).filter { Amounts.signBeside(row, it.text) != null } }
                    else -> Amounts.any(row)
                }
            },
            otherNumbers = rows.flatMap(Amounts::wholeAtEnd),
        )
        return if (whole.hasTotal) whole.result() else exact.result()
    }

    /**
     * What the rows of the paper name, and the amounts that belong to them.
     *
     * @param otherNumbers numbers that are no amounts of the paper, but could be.
     */
    private open class Paper(val rows: List<String>, val amounts: List<List<Amount>>, val otherNumbers: List<Long>) {

        val cents = amounts.map { row -> row.map { it.cents } }

        val paymentRows = rowsWith { (PAYMENT.containsMatchIn(it) || isCard(it)) && !CHANGE.containsMatchIn(it) && !OTHER_AMOUNT.containsMatchIn(it) }

        /**
         * For each row the one with its amounts: itself, or the row below or above when that holds only amounts and does not
         * belong to the label on its other side. Such amounts stand below their labels unless most of those with a label on
         * one side only stand above it; the last item's price below its name does not count.
         */
        val amountRow: List<Int?> = run {
            val isBareLabel = rows.mapIndexed { i, row -> cents[i].isEmpty() && (isTotal(row) || LABELS.any { it.containsMatchIn(row) }) }
            fun isBareAmount(i: Int) = i in rows.indices && cents[i].isNotEmpty() && !Amounts.hasWords(rows[i])
            fun isLabel(i: Int) = isBareLabel.getOrElse(i) { false }
            val firstLabel = isBareLabel.indexOf(true)
            val bare = rows.indices.filter(::isBareAmount)
            val above = bare.count {
                // The last one belongs to the label below it, which has no other; but a card, a savings heading or a row
                // with a number of its own ("TAX ID 12-345") needs none.
                val below = rows.getOrElse(it + 1) { "" }
                val isLast = it == bare.last() && it + 1 !in paymentRows && !SAVINGS.containsMatchIn(below) && Amounts.any(below).isEmpty()
                val isItem = it < firstLabel && cents.getOrNull(it - 1)?.isEmpty() == true
                isLabel(it + 1) && (isLast || !isLabel(it - 1)) && !isItem
            }
            val side = if (above > bare.count { isLabel(it - 1) && !isLabel(it + 1) }) -1 else 1
            rows.indices.map { i ->
                when {
                    cents[i].isNotEmpty() -> i
                    // "TOTAL 12.5" has its own number, though it is no amount with two decimals.
                    isTotal(rows[i]) && Amounts.any(rows[i]).isNotEmpty() -> null
                    isBareAmount(i + side) -> i + side
                    isBareAmount(i - side) && !isLabel(i - 2 * side) && cents.getOrNull(i + side).isNullOrEmpty() -> i - side
                    else -> null
                }
            }
        }

        val taxRows = rowsWith { TAX.containsMatchIn(it) && !TAX_INCLUDED.containsMatchIn(it) && !TOTAL.containsMatchIn(it) }
        val tipRows = rowsWith { TIP.containsMatchIn(it) && !TOTAL.containsMatchIn(it) && '%' !in it }
        val tips = last(tipRows)

        /** The one tip that was given, not suggested; null when there are several, which can be a list to choose from. */
        val givenTip = all(tipRows.filterNot { SUGGESTED.containsMatchIn(rows[it]) || isListed(amountRow[it]) }).distinct().singleOrNull()

        /** Whether row [i] is one of a list of percentages with its "%" misread: "188 Gratuity 5.60" above "20% Gratuity 6.16". */
        private fun isListed(i: Int?): Boolean = i != null && PERCENTAGE.containsMatchIn(rows[i]) &&
            ((i - 1 downTo 0).takeWhile(::isPercentage) + (i + 1 until rows.size).takeWhile(::isPercentage)).any { '%' in rows[it] }

        private fun isPercentage(i: Int): Boolean = cents[i].isNotEmpty() && ('%' in rows[i] || PERCENTAGE.containsMatchIn(rows[i]))

        /** The rows that name the total, not a part of it nor what is left of it after a payment. */
        val totalRows: List<Int> = run {
            val named = rowsWith(::isTotal)
            val most = named.flatMap(::near).maxOrNull() ?: 0
            val totals = named.filterNot { isPart(it, most) || isSavings(it) }
            totals.filterNot { isBalance(rows[it]) && isLeft(it, totals) }
        }

        /** Rows with a word that can mean the total; they count only on a paper without a better one. */
        val weakRows = if (last(totalRows).isEmpty()) rowsWith(WEAK::containsMatchIn) else emptyList()

        /** The rows of the change given back: below the first total or payment, or with nothing else on them; not "OIL CHANGE". */
        val changeRows = run {
            val first = (totalRows + paymentRows).filter { near(it).isNotEmpty() }.minOrNull() ?: rows.size
            rowsWith(CHANGE::containsMatchIn).filter { it > first || cents[it].isNotEmpty() && ONLY_CHANGE.matches(Amounts.withoutAmounts(rows[it])) }
        }
        val change = last(changeRows)

        /** The amounts paid: every payment, but only their sum when that is the total and they are its parts. */
        val paid: List<Long> = run {
            val parts = last(paymentRows).distinct()
            val sum = parts.sum() - (change.maxOrNull() ?: 0)
            if (parts.size > 1 && totalRows.any { sum in near(it) }) listOf(sum) else all(paymentRows)
        }
        val cash = all(rowsWith { CASH.containsMatchIn(it) && !isTotal(it) })

        private val subtotalRows = rowsWith(SUBTOTAL::containsMatchIn)
        val subtotals = last(subtotalRows)

        /** The last row with a subtotal, and that subtotal. */
        val subtotalRow: Int? = subtotalRows.lastOrNull { (near(it).lastOrNull() ?: 0L) != 0L }
        val subtotal: Long = subtotalRow?.let { near(it).last() } ?: 0

        /**
         * The subtotal and the taxes, tips and service charges below it; null when there are none, when something is taken off
         * there, or when it is too large for an amount.
         */
        val sum: Long? = run {
            val row = subtotalRow ?: return@run null
            val isMinus = isMinus(amounts[amountRow[row]!!].last())
            if ((row + 1 until rows.size).any { DEDUCTION.containsMatchIn(rows[it]) || !isMinus && amounts[it].any(::isMinus) }) return@run null
            // A tax row can show the subtotal again, as what is taxed.
            fun below(named: Collection<Int>) = named.filter { it > row }.mapNotNull { i -> near(i).lastOrNull { it != subtotal } }
            val taxes = below(taxRows)
            // "GST 0.90", "PST 0.54", "TAXES 1.44": the last one is their sum.
            val tax = if (taxes.size > 2 && taxes.any { it * 2 == taxes.sum() }) taxes.max() else taxes.sum()
            val others = below(tipRows union rowsWith { SERVICE.containsMatchIn(it) && !TOTAL.containsMatchIn(it) } subtract taxRows)
            (subtotal + tax + others.sum()).takeIf { it > subtotal && stored(it) != null }
        }

        /** Whether a tax, a tip or something taken off stands below the subtotal, also when its amount was not read. */
        val hasExtras: Boolean = subtotalRow != null && (subtotalRow + 1 until rows.size).any {
            (TAX_OR_TIP.containsMatchIn(rows[it]) || DEDUCTION.containsMatchIn(rows[it])) && near(it).lastOrNull() != 0L
        }

        /** The taxes, tips and service charges, wherever they stand. */
        val extras = last(rowsWith { TAX_OR_TIP.containsMatchIn(it) && !SUBTOTAL.containsMatchIn(it) })

        /** What the total was rounded by. */
        val roundings = last(rowsWith { ROUNDING.containsMatchIn(it) && !TOTAL.containsMatchIn(it) }).filter { it in 1L..4L }

        /** The amounts that are called a refund. */
        val refunds: Set<Long> = rowsWith(REFUND_DUE::containsMatchIn).flatMap(cents::get).toSet()

        /** [cents] as an amount is stored; null when it is too large. */
        fun stored(cents: Long): String? = StoredValues.amount(BigDecimal.valueOf(cents, 2).toPlainString())

        fun isMinus(amount: Amount) = amount.text.startsWith('-')

        fun rowsWith(test: (String) -> Boolean): List<Int> = rows.indices.filter { test(rows[it]) }

        /** The amounts of row [i] ([amountRow]). */
        fun near(i: Int): List<Long> = amountRow[i]?.let(cents::get).orEmpty()

        /** The amounts of the [named] rows that are not 0, and the last one of each. */
        fun all(named: Collection<Int>): List<Long> = named.flatMap(::near).filter { it != 0L }
        fun last(named: Collection<Int>): List<Long> = named.mapNotNull { near(it).lastOrNull() }.filter { it != 0L }

        /**
         * "TOTAL INCL TAX 6.00" is the tax itself beside a total of more than four times that; with more it can be the total
         * after a discount. "SNAP BAL DUE 6.00" beside a larger one is what food stamps can pay.
         */
        private fun isPart(i: Int, most: Long): Boolean {
            val value = near(i).maxOrNull() ?: return false
            return FOOD_STAMPS.containsMatchIn(rows[i]) && value < most ||
                INCLUDED.containsMatchIn(rows[i]) && TAX.containsMatchIn(rows[i]) && value * 4 < most
        }

        /**
         * Whether the total on row [i] is that of a savings section beside a larger total or payment: it is what the savings
         * rows right above it add up to. Not when that amount was paid (half price).
         */
        private fun isSavings(i: Int): Boolean {
            val value = near(i).maxOrNull() ?: return false
            fun names(row: Int) = isTotal(rows[row]) || row in paymentRows
            val above = (i - 1 downTo 0).takeWhile { !names(it) && !CHANGE.containsMatchIn(rows[it]) }
            val saved = last(above.filter { SAVINGS.containsMatchIn(rows[it]) })
            val isLargest = rows.indices.none { row -> names(row) && near(row).any { it > value } }
            val change = last(rowsWith(CHANGE::containsMatchIn)) + 0L
            return !isLargest && saved.isNotEmpty() && (value == saved.first() || value == saved.sum()) &&
                all(paymentRows).none { it - value in change }
        }

        /**
         * Whether the balance on row [row] is what is left to pay: beside a larger total, or below another one, unless it is that
         * plus the tip or tax; or below a larger payment, unless it was paid itself. Of two balances without a payment between
         * them the second is the total again, with what was added or taken off.
         */
        private fun isLeft(row: Int, totals: List<Int>): Boolean {
            val left = near(row).maxOrNull() ?: return false
            // An earlier bill; its payment is not this one's.
            val earlier = all(rowsWith(EARLIER::containsMatchIn))
            val isPaid = paymentRows.any { it > row && left in near(it) }
            return !isPaid && paymentRows.any { it < row && near(it).any { payment -> payment > left && payment !in earlier } } || totals.any { other ->
                val isTotalWord = !isBalance(rows[other])
                val isBelow = other < row && (isTotalWord || paymentRows.any { it in other..row })
                all(listOf(other)).any { (isBelow || isTotalWord && it > left) && left - it !in tips + last(taxRows) }
            }
        }
    }

    /**
     * Weighs the amounts of the paper against each other.
     *
     * @param repaired the rows whose amounts were put right, [pointed] those of them that got a point back ([withLostPoint]).
     */
    private class Ranking(
        rows: List<String>,
        val repaired: Set<Int>,
        val pointed: Set<Int>,
        amounts: List<List<Amount>>,
        otherNumbers: List<Long> = emptyList(),
    ) : Paper(rows, amounts, otherNumbers) {

        /** The points of every amount for the words beside it, and the row it got them on. */
        private val points = mutableMapOf<Long, Double>()
        private val rowOf = mutableMapOf<Long, Int>()

        init {
            rows.forEachIndexed { i, row ->
                cents[i].toSet().filter { it != 0L || TOTAL.containsMatchIn(row) }.forEach { value -> give(value, i, wordPoints(i, value)) }
            }
            // "Balance due 0.00": nothing is left to pay, and the total is the other one, or else what was paid.
            val isNothingLeft = rowsWith(::isTotal).any { near(it).toSet() == setOf(0L) }
            if (isNothingLeft && points.filterValues { it >= NAMED }.keys.all { it == 0L }) all(paymentRows).forEach { points[it] = NAMED }
            if (points.any { (value, given) -> value != 0L && given >= NAMED }) points.remove(0L)
        }

        private val isNamed = points.values.any { it >= NAMED }

        /**
         * The payment that can be cash handed over: the one whose change leads to another amount, else the largest. On a paper
         * without a word for the total or a payment it is the largest amount.
         */
        private val handed: Long? = run {
            val largest = points.keys.maxOrNull().takeUnless { isNamed }
            (paid + all(rowsWith(PAYMENT_AMOUNT::containsMatchIn)) + listOfNotNull(largest)).filter { it in points }
                .filter { payment -> change.any { payment - it in points } }.maxOrNull() ?: paid.filter { it in points }.maxOrNull()
        }

        /** [handed] when it is not the total: its change leads to another amount, or it is cash without a word for the total. */
        private val cashHandedOver: Long? = handed?.takeIf {
            change.any { given -> it - given in points } || points.getValue(it) < NAMED && it in cash && changeRows.any { row -> near(row) != listOf(0L) }
        }

        /** Amounts and the total before a tip, tax or fee they are made of. */
        private val beforeExtras: Map<Long, Long> = buildMap {
            fun each(before: List<Int>, after: List<Int>, isExtra: (Int, Int, Long) -> Boolean) {
                for (row in before) for (other in after - changeRows.toSet() - row) {
                    for (total in all(listOf(row)).filter { it in points }) {
                        near(other).filter { it > total && it != cashHandedOver && isExtra(row, other, it - total) }.forEach { put(it, total) }
                    }
                }
            }
            val blankTips = tipRows.filter { near(it).isEmpty() }
            each(paymentRows + totalRows, totalRows) { _, _, extra -> extra == givenTip }
            each(totalRows, rowsWith(WEAK::containsMatchIn)) { _, _, extra -> extra in tips }
            each(totalRows, totalRows) { _, other, _ -> GRAND.containsMatchIn(rows[other]) }
            // The tip can be written by hand.
            each(paymentRows, totalRows) { row, other, _ -> blankTips.any { it in row..other } }
            each(totalRows, paymentRows) { row, other, extra ->
                extra in tips || (row + 1..other).any { extra in near(it) && !CASH.containsMatchIn(rows[it]) }
            }
        }

        init {
            fun best() = points.keys.maxWithOrNull(compareBy({ points.getValue(it) }, { it }))
            if (cashHandedOver != null) {
                val isBest = best() == cashHandedOver
                points[cashHandedOver] = HANDED_OVER
                val left = change.filter { it < cashHandedOver }.map { cashHandedOver - it }.singleOrNull()
                if (left != null && (isBest || Witness.SUM in witnesses(left))) give(left, rowOf.getValue(cashHandedOver), 0.0)
            }
            if (sum != null) {
                // The subtotal itself or less is not the total when a tax or tip stands below it.
                val misread = points.keys.filter { points.getValue(it) > 0 && isMisread(it) }
                misread.forEach { points[it] = MISREAD }
                val isSubtotal = best() == subtotal && !isConfirmed(subtotal) && cents.drop(subtotalRow!! + 1).none { subtotal in it }
                if (misread.isNotEmpty() || isSubtotal) give(sum, subtotalRow!!, 0.0)
            }
        }

        /**
         * The amount charged to a card, when it is the only payment and nothing says that it is only a part: an amount left to pay,
         * or a larger amount that is it plus something printed, or it with the first digits lost ("9.80" for 39.80).
         */
        private val charged: Long? = run {
            val largest = points.keys.maxOrNull() ?: 0
            all(rowsWith(::isCard)).distinct().singleOrNull()?.takeIf { card ->
                paid.all { it == card } && all(rowsWith(::isTotal)).isEmpty() &&
                    largest - card !in points && (largest == card || !"$largest".endsWith("$card"))
            }
        }

        private val scores: Map<Long, Double> = points.keys.associateWith(::score)

        /** Whether an amount has a word for the total, or something else that gives it. */
        val hasTotal: Boolean get() = scores.values.any { it >= NAMED }

        fun result(): Result {
            val ranked = scores.keys.sortedWith(compareByDescending<Long> { scores.getValue(it) }.thenByDescending { it })
            val total = ranked.firstOrNull() ?: return Result(rows, emptyList(), isFound = false, unsure = false)
            val isGuess = scores.getValue(total) <= 0.0 && !isPaidInFull(total)
            return Result(
                rows,
                amounts = ranked.map(::candidate).distinctBy { it.value },
                // Without any word for it the largest amount is still filled in, marked; but not one labelled "DUE" alone.
                isFound = !isGuess || rows.indices.any { total in cents[it] && !DUE.containsMatchIn(rows[it]) },
                unsure = isGuess || !isSure(total, hasRival = ranked.any { it != total && points.getValue(it) >= NAMED }),
            )
        }

        private fun give(value: Long, row: Int, given: Double) {
            if (value !in points || given > points.getValue(value)) {
                points[value] = given
                rowOf[value] = row
            }
        }

        /** The points [value] on row [i] gets for the words beside, above or below it. */
        private fun wordPoints(i: Int, value: Long): Double {
            val row = rows[i]
            // "TAX 0.80 BAL 10.80": the balance is the last one.
            val severalAmounts = cents[i].toSet().size > 1 && !(isBalance(row) && value == cents[i].last())
            val labels = listOf(i, i - 1, i + 1).filter { amountRow.getOrNull(it) == i }
            val label = labels.firstOrNull { it in totalRows }
                ?: (i - 1).takeIf { it in totalRows && amountRow[it] == null && !CASH.containsMatchIn(row) }
            return when {
                label != null && severalAmounts -> 1.0
                label != null -> (if (label == i) 4.0 else NAMED) +
                    (if (FINAL.containsMatchIn(rows[label])) 4 else if (STRONG.containsMatchIn(rows[label])) 2 else 0)
                labels.any { it in weakRows } -> 1.0
                labels.any { it in changeRows || OTHER_AMOUNT.containsMatchIn(rows[it]) } -> OTHER
                labels.any { SUBTOTAL.containsMatchIn(rows[it]) } && cents.drop(i + 1).any { below -> below.any { it > value } } -> OTHER
                else -> 0.0
            }
        }

        /** The points for its words and for everything else on the paper that gives the same amount; two of those outweigh any word. */
        private fun score(value: Long): Double {
            val given = points.getValue(value)
            if (value == cashHandedOver) return given
            val witnesses = witnesses(value)
            val isRounded = value % 5 == 0L && roundings.any { r -> listOf(value - r, value + r).any { (points[it] ?: 0.0) >= NAMED } }
            val own = given + 3 * listOf(Witness.SUM in witnesses, Witness.CHANGE in witnesses, isRounded).count { it } +
                // Without a word for it the largest amount is the total as often as one that was paid, but for a card's.
                (if (Witness.PAID in witnesses && (given > 0 || value == charged)) 1 else 0) +
                (if ((witnesses intersect PROOFS).size > 1) 4 else 0)
            return beforeExtras[value]?.let { maxOf(own, score(it) + 1) } ?: own
        }

        /** What on the paper gives [value] as the total. */
        private fun witnesses(value: Long): Set<Witness> = buildSet {
            val before = beforeExtras[value]
            if (totalRows.any { value in near(it) || before in near(it) }) add(Witness.WORD)
            // "CARD TOTAL 23.80" does not confirm itself.
            if (value in paid && (paymentRows - totalRows.toSet()).any { value in near(it) || paid.size == 1 }) add(Witness.PAID)
            val isExact = value == paid.singleOrNull() && changeRows.any { near(it) == listOf(0L) }
            if (isExact || handed != null && change.any { handed - it == value }) add(Witness.CHANGE)
            val isSum = subtotals.any { s -> (extras + extras.sum()).any { it != 0L && s + it == value } }
            val isWithExtra = before != null && cents.any { value - before in it }
            if (isSum || isWithExtra || Witness.PAID in this && value in subtotals) add(Witness.SUM)
            if (isSumOfItems(value)) add(Witness.ITEMS)
        }

        private fun isConfirmed(value: Long): Boolean = (witnesses(value) intersect PROOFS).isNotEmpty()

        /**
         * Whether [value] is the sum of the rows above it and was paid, as the last payment or by cash less its change; as good as
         * a word for the total.
         */
        private fun isPaidInFull(value: Long): Boolean = witnesses(value).let {
            Witness.ITEMS in it && Witness.PAID in it && (Witness.CHANGE in it || last(paymentRows).lastOrNull() == value)
        }

        /** Whether the last amounts of at least two rows right above [total]'s first row add up to it. */
        private fun isSumOfItems(total: Long): Boolean {
            val first = cents.indexOfFirst { total in it }
            var sum = 0L
            for (i in first - 1 downTo 0) {
                cents[i].lastOrNull()?.let { sum += it }
                if (sum == total && i < first - 1) return true
            }
            return false
        }

        /** Whether [total] is less than its parts, so misread: nothing on the paper is what was taken off. */
        private fun isMisread(total: Long): Boolean = sum != null && total < subtotal && totalRows.count { total in near(it) } < 2 &&
            !isConfirmed(total) && cents.drop(subtotalRow!! + 1).none { sum - total in it }

        /** @param hasRival whether another amount has a word for the total. */
        private fun isSure(total: Long, hasRival: Boolean): Boolean {
            val all = cents.flatten()
            if (total == 0L || total !in all || isMisread(total)) return false
            // "CASH 73.90", "CHANGE 0.00": nothing of the larger payment was given back.
            if (handed != null && handed > total && changeRows.any { near(it) == listOf(0L) }) return false
            // A tip was given below it, and nothing says whether it is in it.
            val lastRow = cents.indexOfLast { total in it }
            if (Witness.SUM !in witnesses(total) && tipRows.any { it > lastRow && givenTip in near(it) }) return false
            // "CHANGE 0.00" is often printed without a payment.
            val witnesses = if (change.isEmpty()) witnesses(total) - Witness.CHANGE else witnesses(total)
            if (Witness.WORD !in witnesses && (hasRival || total in subtotals && (hasExtras || !isPaidInFull(total)))) return false
            // Read on a single row, where the number was put right, and confirmed by no sum; two rows are not misread alike, but
            // "TOTAL $2150" and "VISA $2150" can both be printed without a point.
            val named = totalRows.filter { total in near(it) }.ifEmpty { rows.indices }
            val readOn = (named + paymentRows).filter { total in near(it) }.map { amountRow[it] }.distinct()
            val isMisreadAlike = readOn.all { it in repaired } && (readOn.size < 2 || readOn.all { it in pointed })
            if (isMisreadAlike && (witnesses - Witness.WORD - Witness.PAID).isEmpty()) return false
            if (Witness.CHANGE !in witnesses) {
                // More was paid, or "TOTAL PAYMENT 20.00" with change is the cash handed over.
                val payments = all(rowsWith { row -> PAID.containsMatchIn(row) && listOf(CHANGE, NOT_TOTAL, OTHER_AMOUNT).none { it.containsMatchIn(row) } })
                if (total !in payments && payments.any { it > total }) return false
                val isPaid = total in payments || totalRows.any { total in near(it) && PAID.containsMatchIn(rows[it]) }
                if (isPaid && change.isNotEmpty()) return false
            }
            if (witnesses.size > 1) return !hasRival || Witness.CHANGE in witnesses || Witness.SUM in witnesses
            // Printed twice is not enough beside a larger total or subtotal, unless both stand beside a total word.
            val isOnly = (all + otherNumbers).filter { it != 0L }.toSet().size == 1
            val totals = all(rowsWith { TOTAL.containsMatchIn(it) && !SAVINGS.containsMatchIn(it) })
            val isTwice = all.count { it == total } > 1 && (totalRows.count { total in near(it) } > 1 || totals.none { it > total })
            return Witness.WORD in witnesses && !hasRival && (isOnly || isTwice)
        }

        /** The row, sign and digits of [value]. */
        private fun candidate(value: Long): Candidate {
            val row = rowOf.getValue(value)
            val printed = amounts[row].firstOrNull { it.cents == value }
            val isMinus = printed?.let(::isMinus) ?: amounts[row].any(::isMinus)
            val text = printed?.text?.removePrefix("-") ?: stored(value)!!
            // "VISA -45.00" and "BALANCE -45.00" are a payment's minus, not the total's.
            val isRefund = value != 0L && (value in refunds || isMinus && isRefund(value))
            return Candidate(if (isRefund) "-$text" else text, row)
        }

        /**
         * Whether the paper gives money back: at least half of its other amounts have a minus, or the total has one and the
         * paper says so or shows no other amount.
         */
        private fun isRefund(value: Long): Boolean {
            val others = amounts.flatten().filter { it.cents != value && it.cents != 0L }
            if (others.isNotEmpty() && others.count(::isMinus) * 2 >= others.size) return true
            return (others.isEmpty() || rows.any(REFUND::containsMatchIn)) &&
                (totalRows - paymentRows.toSet()).any { i -> !isBalance(rows[i]) && amounts[i].any { it.cents == value && isMinus(it) } }
        }
    }

    /** What says that an amount is the total. */
    private enum class Witness { WORD, PAID, CHANGE, SUM, ITEMS }

    private val PROOFS = setOf(Witness.PAID, Witness.CHANGE, Witness.SUM)

    /** From this many points on, an amount stands beside a word for the total. */
    private const val NAMED = 3.0

    /** The points of an amount that is known to be something else. */
    private const val OTHER = -1.0
    private const val HANDED_OVER = -2.0

    /** The points of an amount with a word for the total that cannot be right. */
    private const val MISREAD = 1.0

    /** Whether [row] names a card or cash ("10/23/2026 VISA (0494) 152.30"), also with its amount lost; not a refund, correction or expiry. */
    fun isPayment(row: String): Boolean = listOf(CARD, CARD_OR_CASH).any { it.containsMatchIn(row) } && !NO_PAYMENT.containsMatchIn(row)

    private fun isCard(row: String): Boolean = CARD.containsMatchIn(row) || ONLY_CARD.matches(Amounts.withoutAmounts(row))

    private fun isTotal(row: String): Boolean = TOTAL.containsMatchIn(row) && !NOT_TOTAL.containsMatchIn(row) && !isHeading(row) || isBalance(row)

    /** The headings of columns: "Description  Qty  Price  Total". */
    private fun isHeading(row: String): Boolean = HEADING.containsMatchIn(row) && Amounts.withDecimals(row).isEmpty()

    private fun isSentence(row: String): Boolean = row.split(' ').count { word -> word.any(Char::isLetter) } >= 6

    /** "*** BALANCE 31.15", "BALANCE DUE 31.15", "TAX 0.80 BAL 10.80" or "PAYMENT AMOUNT 31.15"; not with any other word. */
    private fun isBalance(row: String): Boolean = BALANCE.matches(Amounts.withoutAmounts(row))

    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    private val TOTAL = words(
        "T[O0]TA?L|\\b(?:BAL(?:ANCE)?|AMOUNT|A[MN]T)\\.? ?DUE|PAYABLE|\\bNETT?\\b|GROSS AMT|BILL ?AMOUNT|PAY (?:THIS )?AMOUNT|" +
            // Not in a sentence: "agree to pay for any part".
            "PLEASE ?PAY|^[^A-Z0-9]*DUE AMOUNT|\\bTO ?PAY(?![A-Z])(?! (?:FOR|YOUR|US|BY|ANY|ALL)\\b)",
    )

    // The first star of "**** BALANCE" can be read as a letter.
    private val BALANCE = words("(?:[A-Z]\\*)?[^A-Z]*(?:(?:TAX[^A-Z]*)?BAL(?:ANCE)?(?:\\.? ?DUE)?|PAYMENT (?:AMOUNT|DUE))[^A-Z]*(?:USD[^A-Z]*)?")

    private val PAYMENT_AMOUNT = words("PAYMENT AMOUNT")

    /** A whole number at the end of its row, also before a tax letter; not behind another one ("10 15 2026"). */
    private val POINTLESS = words("(?<![0-9.,/:#-]|[0-9,] )[1-9][0-9]{2,5}(?=(?: ?[A-Z])?\\W*$)")
    private val POINTLESS_PRICE = Regex("\\p{Sc} ?[0-9]{3,6}\\W*$")
    private val MONTH = words("\\b${DateRule.MONTH_NAME}\\b")

    /** Currencies that are printed without decimals. */
    private val WHOLE_CURRENCY = words("[¥\uFFE5₩₫]|NT\\$|\\b(?:JPY|KRW|VND|ISK|CLP|IDR|HUF|TWD|RP)(?![A-Z])")
    private const val EARLIER_BILL = "PREVIOUS|\\b(?:LAST|PRIOR) (?:BILL|PAYMENT|BALANCE|STATEMENT|INVOICE)"
    private val EARLIER = words(EARLIER_BILL)

    /** Can also name something else, such as a part of the total or cash handed over. */
    private val WEAK = words(
        "^[^A-Z]*(?:AMOUNT|PAYMENT)[^A-Z]*$|FUEL (?:SALE|AMOUNT|TOTAL)|SALE AMOUNT|AMOUNT PAID|PAID AMOUNT|TOT(?:AL)? PAID|" +
            "[0-9] ITEMS? TOTAL|TOTAL FOR [0-9]+ ITEM|AUTH(?:ORIZED)? ?(?:AMOUNT|AMT)",
    )

    /** "Amount due after 03/14/2026": asked for once that day has passed; not "TOTAL AFTER MARKDOWN". */
    private const val LATE_AMOUNT = "\\bTHEREAFTER\\b|\\bAFTER:? +(?:[0-9]{1,2}(?:/|[.-][0-9]{1,2}[.-])[0-9]|${DateRule.MONTH_NAME}\\b)"

    /** With a letter misread as well ("SU8 TOTAL"), and in French and German. */
    private const val PART = "SUB|\\bS[^ ]{0,2}[B8] ?T[O0]T|SOUS|ZWISCHEN"
    private val NOT_TOTAL = words(
        "$PART|COUPON|NUMBER OF|FUEL|FOOD|BEV|\\bWINE\\b|RECIPIENT|T[O0]TAL PAID|INCLUDES|$EARLIER_BILL|$LATE_AMOUNT|REMAINING|EXC?L|DISC|QTY|" +
            "ITEM|SAV(?:E|ING)|CHANGE|TENDER|POINT|TIP\\b|TOTAL *(?:EFT|GST|TAX|VAT|#)|(?:GST|VAT|TAX) *(?:INCLUDED|PAYABLE)|" +
            // "TOTAL TAX", but not "TOTAL INCL. TAX" or "TOTAL AFTER TAX".
            "(?<!(?:INCL?[. ]{1,3}|INCLUDING |AFTER |WITH )(?:(?:TAX|VAT|[GHPQ]ST)[^A-Z0-9]{1,3}(?:AND )?)?)(?:TAX|\\b[HPQ]ST)\\b(?! *INCL)|" +
            // A weight or count ("TOTAL 7 lb", "NET WT 2150 g") and payment terms ("NET 30").
            "^[^0-9]*[0-9]+(?:[.,][0-9]+)? ?(?:LBS?|KG|OZ|PCS)\\W*$|\\bNETT? +W(?:EIGH)?T\\b|\\bNET +[1-9][05]?(?: *DAYS?)?\\W*$",
    )
    private val FOOD_STAMPS = words("\\b(?:SNAP|EBT|FS) ?BAL")
    private val GRAND = words("GRAND")
    private val STRONG = words("GRAND|ROUNDED|AFTER|INC?L")
    private val FINAL = words("DUE|PAYABLE|TO PAY")
    private val DUE = words("\\bDUE\\b")
    private const val PAYMENTS =
        "CASH(?!IER)|VISA|MASTER|CARD|PAID|DEBIT|CREDIT|AMEX|AMERICAN EXPRESS|\\bEFT(?:POS)?\\b"

    /** Not "PAYMENT AMOUNT" or "TOTAL PAYMENT": they can name the total itself, which must not confirm itself. */
    private val PAYMENT = words("$PAYMENTS|\\bTEND|\\b(?:EBT|SNAP)\\b|(?<!TOTAL |LATE )\\bPAYMENTS?\\b(?! AMOUNT)")
    private val PAID = words("$PAYMENTS|PAYMENT|CHARGED|TEND")

    /**
     * These are words of their own as well ("MC DOUBLE", "Discover Magazine"): they count only before a card's digits or stars
     * ([CARD]), or alone, also behind a date ([ONLY_CARD]).
     */
    private const val AMBIGUOUS_CARDS = "(?:DISCOVER|VS|VI|MC|AX)"
    private val CARD = words("\\b(?:VISA|MASTERCARD|AMEX)\\b(?! ?GIFT)|\\b$AMBIGUOUS_CARDS\\b\\W*(?:[*X]|[0-9]{4}(?![0-9.,]))")
    private val ONLY_CARD = words("\\W*(?:[0-9]{1,2}[/-][0-9A-Z]{2,3}(?:[/-][0-9]{2,4})?\\W+)?(?:C?CARD\\W*)?$AMBIGUOUS_CARDS\\W*")
    private val CASH = words("\\bCASH\\b")
    private val CARD_OR_CASH = words("VISA|MASTER ?CAR|AMEX|AMERICAN EXPRESS|\\b(?:DISCOVER|CASH)\\b")
    private val NO_PAYMENT = words("CORRECT|REFUND|\\bADJ|\\bEXP(?!RESS)")
    private val HEADING = words(
        "\\b(?:PRICE|QTY|QUANTITY|DESCRIPTION|DESCRI?PTI?ON|CHARGES|CREDITS|REFERENCE|ITEM|UNIT|PRODUCT|ARTIGO|D[ÉE]SIGNATION)\\b.*" +
            "\\b(?:TOTAL|DUE)\\b",
    )

    /** The minus is often lost, or not printed. */
    private val REFUND_DUE = words("REFUND (?:DUE|TOTAL|AMOUNT)|TOTAL REFUND")
    private val REFUND = words("REFUND|RETURN|CREDIT NOTE")
    private val CHANGE = words("(?<![A-Z])CHANGE(?:DUE)?(?![A-Z])")
    private val ONLY_CHANGE = words("\\W*CHANGE ?(?:DUE)?\\W*")

    /** HST, PST and QST as well, but not the time zones ("10:31 PST"). */
    private const val TAXES = "GST|(?<![0-9M] )\\b[HPQ]ST(?![A-Z])|TAX(?!ABLE)|VAT"
    private val TAX = words(TAXES)
    private val INCLUDED = words("\\bINC(?:L|\\b)")
    private val TAX_INCLUDED = words("INC?L|EXC?L|SUB")
    private val TAX_OR_TIP = words("$TAXES|TIP|GRAT|SERV")
    private val SERVICE = words("SERV")
    private val SUBTOTAL = words(PART)
    private const val SAVED = "SAV(?:E|IN)"
    private val SAVINGS = words(SAVED)
    private val DEDUCTION = words(
        "DISC(?!OVER|RETION)|COUPON|\\bOFF\\b|DEPOSIT|$SAVED|\\bREWARDS?\\b|\\bPROMO|VOUCHER|LOYALTY|STORE CREDIT",
    )
    private val OTHER_AMOUNT = words("$SAVED|\\bPOINTS?\\b|BALANCE|PAYMENT DUE|$LATE_AMOUNT")
    private val ROUNDING = words("ROUND")
    private val TIP = words("\\bTIPS?\\b|GRATUITY")
    private val SUGGESTED = words("SUGGEST|RECOMMEND|GUIDE|OPTION")

    /** "18%" at the start of a row, also as "188" or "18X". */
    private val PERCENTAGE = words("^\\W*[1-3][0-9][0-9A-Z]? ")

    private val LABELS = listOf(PAYMENT, CHANGE, TAX, SUBTOTAL, OTHER_AMOUNT, WEAK)
}
