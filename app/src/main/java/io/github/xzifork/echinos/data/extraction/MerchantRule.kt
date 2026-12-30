package io.github.xzifork.echinos.data.extraction

import java.text.Normalizer
import kotlin.math.abs

/**
 * Finds the shop's name: a chain of a short list, else the first line that can be a name, as it is printed.
 *
 * A line can be a name unless it holds nothing but the words of a receipt ([LABELS]), numbers, an address or a sentence; what
 * a receipt says of itself behind the name is cut off. A paper often prints its name more than once, and what it says
 * again puts the first line right ([again]).
 *
 * The list holds only chains whose receipts are known to give a wrong or incomplete name by the first line (a survey,
 * coupon or slogan stands on top, the logo is misread, or the name runs over several rows). A shop is added only when a
 * real receipt shows the problem, and only by what no item, street, gift card or other shop prints: the name is never
 * marked as unsure, so a wrong one is worse than a missing one. What is known of a shop is an entry of [CHAINS], all of them
 * compared alike: no rule is made for a single shop.
 */
internal object MerchantRule {

    /**
     * The names in order of preference, the found one first; empty when no line can be a name. A row the recognizer is not
     * sure of is a name only when it is a chain's, or when a surer row has it as well.
     */
    fun find(paper: List<PaperRow>): List<Candidate> {
        val rows = paper.map { it.text }
        val lines = lines(paper)
        val name = byName(rows) ?: byText(rows) ?: thanked(lines.firstOrNull(), rows) ?: again(lines, paper)
        return (listOfNotNull(name) + lines).distinctBy { letters(it.value) }
    }

    /**
     * A chain's name alone on a row, or on two or three rows below each other, above the first row with an amount. Not right
     * above a price, where it is an item; and on a paper with a gift card, which another shop may have sold, only at the top.
     */
    private fun byName(rows: List<String>): Candidate? {
        val end = aboveAmounts(rows)
        val top = rows.take(if (isPrice(rows, end)) maxOf(1, end - 1) else end)
        val lastStart = if (hasGiftCard(rows)) 0 else top.lastIndex
        for (length in 1..3) {
            top.windowed(length).take(lastStart + 1).forEachIndexed { i, part ->
                val name = ARTICLE.replace(withoutWelcome(part.joinToString(" ")), "")
                // "She||" and "| Walmart"
                val reads = listOf(name, BRANCH.replace(name, "")).flatMap { listOf(it, it.replace(BARS, "")) }.map(::looks)
                val chain = CHAINS.find { chain -> chain.names.any { text -> reads.any { isLike(it, text) } } }
                // A row without a word is no part of a name: table 7 above another shop's "Eleven".
                if (chain != null && part.all(LETTER::containsMatchIn)) return Candidate(chain.name, i)
            }
        }
        return null
    }

    /**
     * What only that chain prints, anywhere on the paper: beside other words on a row, or alone on two rows. Not as a part of a
     * word, a longer domain or an e-mail address, nor on a paper with a gift card, which another shop may have sold. A name alone
     * not where the row says that it is something else: the value of a label ("Drop-off: McDonald's"), or another kind of shop
     * ("McDonalds Farm Shop").
     */
    private fun byText(rows: List<String>): Candidate? {
        if (hasGiftCard(rows)) return null
        val letters = rows.map(::looksWithoutPoints)
        rows.forEachIndexed { i, row ->
            // Nearly every row ends here: looking at each part of a row takes long.
            if (!ANY_TEXT.containsMatchIn(letters[i] + letters.getOrElse(i + 1) { "" })) return@forEachIndexed
            val ends = TEXT_END.findAll(row).map { it.range.first + 1 }.toList()
            val parts = TEXT_START.findAll(row).map { it.range.first }
                .flatMap { start -> ends.filter { it in start + 1..start + LONGEST_TEXT }.map { start until it } }.filter { '@' !in row.substring(it) }
            // Two rows that each hold a word, as with a name.
            val bothRows = rows.getOrNull(i + 1)?.takeIf(LETTER::containsMatchIn)?.let { looks("$row $it") }
            val reads = parts.associateBy { looks(row.substring(it)) }
            val chain = CHAINS.find { chain ->
                chain.texts.any { text ->
                    bothRows?.let(text::matches) == true || reads.any { (read, part) -> text.matches(read) && !(read in chain.names && isOther(row, part)) }
                }
            }
            if (chain != null) return Candidate(chain.name, i)
        }
        return null
    }

    /** Whether the name at [part] of [row] is not that of the paper's shop. */
    private fun isOther(row: String, part: IntRange): Boolean =
        ANOTHER_SHOP.containsMatchIn(row.substring(part.last + 1)) || ':' in OWNER.replace(ASIDE.replace(row.substring(0, part.first), ""), "")

    /** Whether [read] is the name [text], a letter wrong, missing or extra for every ten of it. */
    private fun isLike(read: String, text: String): Boolean {
        val mistakes = text.length / 10
        return abs(read.length - text.length) <= mistakes && Misreadings.differences(read, text) <= mistakes
    }

    /** Whether a gift card stands beside or above an amount. */
    private fun hasGiftCard(rows: List<String>): Boolean = rows.indices.any {
        GIFT_CARD.containsMatchIn(rows[it]) && (Amounts.withDecimals(rows[it]).isNotEmpty() || isPrice(rows, it + 1))
    }

    /** Whether row [i] is an amount alone. */
    private fun isPrice(rows: List<String>, i: Int): Boolean =
        i < rows.size && Amounts.withDecimals(rows[i]).isNotEmpty() && !Amounts.hasWords(rows[i])

    /**
     * The lines that can be a name, top to bottom; those behind a page number or "Store:" last: that is often a branch.
     */
    private fun lines(paper: List<PaperRow>): List<Candidate> {
        val rows = paper.map { it.text }
        return rows.indices.take(maxOf(MIN_LINES, aboveAmounts(rows))).filter { isRead(paper[it]) || isRepeated(it, paper) }.mapNotNull { i ->
            // "Grill" above a price is an item.
            val next = rows.getOrNull(i + 1)?.takeIf { isRead(paper[i + 1]) && SHOP_TYPE.matches(it) && !isPrice(rows, i + 2) }
            nameOn(rows[i])?.let { name -> Candidate(if (next == null) name else "${name.trimEnd('.', ',')} ${next.trim { it in STRAY_SIGNS }}", i) }
        }.sortedBy { ASIDE.containsMatchIn(rows[it.row]) }
    }

    /** Whether the recognizer is sure enough of [row]. */
    private fun isRead(row: PaperRow): Boolean = (row.confidence ?: 100) >= MIN_CONFIDENCE

    /** Whether a row that was read surely enough has the text of row [i] as well. */
    private fun isRepeated(i: Int, paper: List<PaperRow>): Boolean {
        val text = letters(paper[i].text)
        return text.count(Char::isLetter) >= 3 && spellings(paper, i).any { (other, percent) -> other == text && percent >= MIN_CONFIDENCE }
    }

    /** The name [row] is, without a greeting, date, number or label beside it; null when it can be none. */
    private fun nameOn(row: String): String? {
        val line = withoutWelcome(row).trim()
        val printed = withoutLabels(OWNER.replace(ASIDE.replace(line, ""), "").trim())
        val name = withLetterO(withoutSigns(printed))
        // "Taxi receipt 12", "Your order 12"
        val isLabel = isLabel(name) || printed != line && (SHOP_TYPE.matches(name) || words(name).all(::isLabelWord))
        val canBeName = !isLabel && ':' !in name && LETTER.findAll(name).count() >= 3 && Amounts.withDecimals(row).isEmpty() &&
            !POSTCODE.containsMatchIn(row) && listOf(NUMBERS, CITY, ADDRESS, NO_NAME, SENTENCE).none { it.containsMatchIn(name) }
        return name.takeIf { canBeName }
    }

    /**
     * [line] without what a receipt says of itself behind the name: from the first label with a number ("Cashier 12"), long
     * number, "#12", "(12)" or phone number on, or a title ("Pier Cafe Tax Invoice").
     */
    private fun withoutLabels(line: String): String {
        val words = WORD.findAll(line).toList()
        fun before(i: Int) = line.substring(words.getOrNull(i - 1)?.run { range.last + 1 } ?: 0, words[i].range.first)
        val end = words.indices.find { i ->
            val labels = words.drop(i).map { letters(it.value) }.takeWhile { it in LABELS }
            val next = i + labels.size
            when {
                labels.isNotEmpty() -> next < words.size && isNumber(words[next].value) && " - " !in before(next) &&
                    !SHOP_TYPE.matches(line.substring(words[next].range.last + 1)) ||
                    labels.first() in ONLY_TITLES || labels.size > 1 && labels.any { it in TITLES }
                !isNumber(words[i].value) -> false
                else -> before(i).any { it in "#(" } || words.getOrNull(i + 1)?.value?.let(MONTH::matches) == true || PHONE.matchesAt(line, words[i].range.first) ||
                    i > 0 && !isNumber(words[i - 1].value) && words[i].value.count(Char::isDigit) > 3 &&
                    // "Hotel 1000 Seattle"
                    (i == words.lastIndex || !SHOP_TYPE.matches(line.substring(0, words[i].range.first)))
            }
        }
        if (end == null) return line
        // "Harbour Books, Inc. Invoice"
        return line.take(words[end].range.first - before(end).length) + before(end).takeWhile { it == '.' }
    }

    /** Whether [text] holds nothing but the words of a receipt and numbers, or three of its [LABELS]. */
    private fun isLabel(text: String): Boolean {
        val words = words(text)
        val labels = words.count { letters(it) in LABELS || isMisread(it) }
        // "T.G.I. Friday", "The Breakdown" and "Pick n Pay" are names; "Rece ipt" is not.
        return labels > 0 && words.all(::isLabelWord) && !ARTICLE.containsMatchIn(text) && !AND.containsMatchIn(text) || labels > 2 || isMisread(text)
    }

    /** The words of [text] that are no numbers nor single letters; but three of those are initials. */
    private fun words(text: String): List<String> {
        val words = WORD.findAll(text).map { it.value }.filterNot(::isNumber).toList()
        return if (words.count { it.length == 1 } > 2) words else words.filter { it.length > 1 }
    }

    private fun isLabelWord(word: String): Boolean = letters(word) in LABELS || letters(word) in BOTH || isMisread(word)

    /** Whether [text] is one of the long [LABELS] with one letter wrong or a space inside. */
    private fun isMisread(text: String): Boolean {
        val word = letters(text)
        return LABELS.any { it.length > 6 && word != it + "S" && Misreadings.differences(word, it) <= 1 }
    }

    private fun isNumber(word: String): Boolean = word.any(Char::isDigit) && word.count { !it.isDigit() } <= 3

    /** [name] with the zeros inside its words put right ("P0ST 0ffice"). */
    private fun withLetterO(name: String): String =
        WORD_WITH_ZERO.replace(name) { ZERO_IN_SMALL_LETTERS.replace(it.value, "o").replace('0', 'O') }

    private val WORD_WITH_ZERO = Regex("(?<![A-Za-z0-9:.,#$])[A-Za-z0']*[A-Za-z][A-Za-z0']*(?![A-Za-z0-9])")
    private val ZERO_IN_SMALL_LETTERS = Regex("(?<=[a-z]0{0,3})0")

    private fun aboveAmounts(rows: List<String>): Int = rows.indexOfFirst { AMOUNT.containsMatchIn(it) }.let { if (it < 0) rows.size else it }

    /** [name] without stray signs at its end; a frame around it ("*CITY HARDWARE*") stays. */
    private fun withoutSigns(name: String): String =
        if (name.firstOrNull()?.isLetterOrDigit() == true) name.trimEnd { it in STRAY_SIGNS } else name

    /**
     * The name in "Thank you for shopping at Harbour Books", unless [first] is a part of it, stands on another row as well or is
     * the same with two letters wrong.
     */
    private fun thanked(first: Candidate?, rows: List<String>): Candidate? {
        val now = letters(first?.value.orEmpty())
        val others = rows.filterIndexed { i, _ -> i != first?.row }.map { letters(it) }
        return rows.withIndex().firstNotNullOfOrNull { (i, row) -> THANKS.find(row)?.let { Candidate(it.groupValues[1].trim(), i) } }?.takeIf {
            val name = letters(it.value)
            name.length > 3 && !words(it.value).all(::isLabelWord) && !SENTENCE.containsMatchIn(it.value.lowercase()) &&
                (first == null || name !in now && Misreadings.differences(name, now) > 2 && others.none { row -> now in row })
        }
    }

    /**
     * The first of the [lines] as the paper prints it another time: with the rows below it, when another row holds them as one
     * name; as a line below it that says more; else with the letters of a surer row, when one is wrong, or two in a long name.
     */
    private fun again(lines: List<Candidate>, paper: List<PaperRow>): Candidate? {
        val first = lines.firstOrNull() ?: return null
        val read = letters(first.value)
        val sure = paper[first.row].confidence ?: 100
        val most = if (read.length < 12) 1 else 2
        for (count in 3 downTo 1) {
            val rows = first.row..first.row + count
            val below = paper.drop(first.row + 1).take(count).map { withoutSigns(it.text) }
            val name = (listOf(first.value) + below).joinToString(" ")
            val isPrinted = letters(name).length > SHORT && below.all { LETTER.containsMatchIn(it) && !isLabel(it) } &&
                paper.filterIndexed { i, _ -> i !in rows }.any { '@' !in it.text && letters(name) in letters(it.text) }
            if (isPrinted && rows.last < paper.size) return Candidate(name, first.row)
        }
        // "Lantern City Lights" below "GLANTERN".
        val longer = lines.filter { it.row - first.row in 1..5 && (paper[it.row].confidence ?: 0) > sure }.find { line ->
            val starts = parts(line.value).runningReduce(String::plus).dropLast(1)
            starts.any { it.length > SHORT && read !in it && Misreadings.differences(it, read) in 1..most }
        }
        if (longer != null) return longer
        val others = spellings(paper, first.row)
        val copy = others.filter { (text, percent) -> Misreadings.differences(text, read) <= most && isCleaner(text, first.value, percent - sure) }
            .minWithOrNull(compareBy({ Misreadings.differences(it.first, read) }, { -it.second }))
        if (copy == null || others.any { it.first == read }) return first
        val spelled = respell(first.value, copy.first) ?: return first
        val printed = if (' ' in spelled) null else asPrinted(copy.first, paper)
        return Candidate(printed ?: spelled, first.row)
    }

    /**
     * The words that spell [copy] on a row, for a logo read as one word ("LATERNCITY" and "LANTERN CITY"); not those of a web
     * address read with gaps.
     */
    private fun asPrinted(copy: String, paper: List<PaperRow>): String? = paper.firstNotNullOfOrNull { row ->
        val words = row.text.split(' ')
        words.indices.firstNotNullOfOrNull { i ->
            words.drop(i).runningReduce { a, b -> "$a $b" }.filter { '.' !in it && letters(it) == copy }
                .map { it.trim { sign -> !sign.isLetterOrDigit() } }.find { ' ' in it }
        }
    }

    /**
     * Whether [copy] is the better reading of the logo [name], by how much [surer] its row was read. An emblem beside a logo
     * or a web address is often read as a letter ("OLANTERN", "LANTERNO"); else letters are lost more often than added.
     */
    private fun isCleaner(copy: String, name: String, surer: Int): Boolean {
        val read = letters(name)
        // Not "W Harbour", whose first letter is a word, nor "Harbour Books" beside "the Harbour Book Club".
        val isWithoutEmblem = copy == read.drop(1) && letters(name.substringBefore(' ')).length > 1 ||
            surer > 0 && copy == read.dropLast(1) && read.last() !in "S${copy.last()}"
        return copy.length > SHORT && copy.count(Char::isDigit) <= read.count(Char::isDigit) &&
            (isWithoutEmblem || surer >= MARGIN && copy.length >= read.length && copy.drop(1) !in listOf(read, read.drop(1)))
    }

    /** [name] with the letters of [copy], shared out so that every word changes least; null when a word would be another one. */
    private fun respell(name: String, copy: String): String? {
        var rest = copy
        var isSame = true
        val spelled = PART_OF_WORD.replace(name) { match ->
            val word = match.value
            val old = letters(word)
            val oldRest = letters(name.substring(match.range.last + 1))
            val new = rest.take((rest.length downTo 0).minBy { Misreadings.differences(rest.take(it), old) + Misreadings.differences(rest.drop(it), oldRest) })
            rest = rest.removePrefix(new)
            isSame = isSame && Misreadings.differences(new, old) * 2 <= old.length
            if (new == old) word else if (word.any(Char::isLowerCase)) new.take(1) + new.drop(1).lowercase() else new
        }
        return spelled.takeIf { isSame }
    }

    /** What the rows but [except] spell, up to nine words together, and how sure the row is. Not rows with an amount, a street or a person. */
    private fun spellings(paper: List<PaperRow>, except: Int): List<Pair<String, Int>> =
        paper.filterIndexed { i, _ -> i != except }
            .filter { row -> Amounts.withDecimals(row.text).isEmpty() && listOf(ADDRESS, PERSON).none { it.containsMatchIn(row.text) } }
            .flatMap { row ->
                val parts = parts(row.text)
                parts.indices.flatMap { i -> parts.drop(i).take(9).runningReduce(String::plus) }.map { it to (row.confidence ?: 0) }
            }

    /** The [letters] of the words of [text], also of those in a web address ("www.harbourbooks.com"). */
    private fun parts(text: String): List<String> =
        text.split(WORD_BORDER).filterNot { it.lowercase() in NO_PART }.map { letters(it) }.filter { it.isNotEmpty() }

    /** [row] without "Welcome to" at its start, also with a letter misread or a space inside. */
    private fun withoutWelcome(row: String): String {
        val greeting = GREETING.find(row) ?: return row
        return if (Misreadings.differences(letters(greeting.groupValues[1]), "WELCOME") <= 1) row.substring(greeting.range.last + 1) else row
    }

    /** Capital letters and digits only, or what is in [others], so case, accents, spaces and punctuation do not count. */
    private fun letters(text: String, others: String = ""): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it in others }

    /** The [letters] of [text], those that look alike being the same ("She||"), and the points of an address. */
    private fun looks(text: String): String = letters(Misreadings.withLetters(OTHER_POINT.replace(text, "")), ".#").replace('I', 'L')

    /** The same without any point: whatever part of [text] is looked at, its [looks] without the points are in this. */
    private fun looksWithoutPoints(text: String): String = letters(Misreadings.withLetters(text)).replace('I', 'L')

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    /** Not inside a web address; above the list, which needs it. */
    private val OTHER_POINT = pattern("(?<![a-z0-9])\\.|\\.(?![a-z0-9])")

    /** Any digit, as [looks] gives it; above the list, which needs it. */
    private val ANY_DIGIT = looks("0123456789").toSet().joinToString("", "[", "]")

    /** A shop with the [names] that stand alone on a row, and the [texts] that no other shop prints; "#" is any digit, as [looks] gives it. */
    private class Chain(val name: String, names: List<String> = emptyList(), texts: List<String> = emptyList()) {
        val names = names.map(::looks)
        val texts = texts.map { Regex(looks(it).replace(".", "\\.").replace("#", ANY_DIGIT)) }
        val textsWithoutPoints = texts.map { looks(it).replace(".", "").replace("#", ANY_DIGIT) }
    }

    private val CHAINS = listOf(
        Chain("7-Eleven", names = listOf("7-Eleven")),
        Chain("Albertsons", names = listOf("Albertsons"), texts = listOf("albertsons.com")),
        Chain("ASDA", texts = listOf("Shopping at ASDA", "ASDA saving you money every day")),
        Chain("Avis", texts = listOf("avis.com")),
        Chain("Buca di Beppo", names = listOf("Buca di Beppo")),
        Chain("Carl's Jr.", names = listOf("Carl's Jr.")),
        Chain("Chipotle Mexican Grill", names = listOf("Chipotle Mexican Grill"), texts = listOf("chipotle.com")),
        Chain("Costco", names = listOf("Costco", "Costco Wholesale"), texts = listOf("Member 11##########")),
        Chain("Embassy Suites", texts = listOf("embassysuites.com")),
        Chain("Five Guys", names = listOf("Five Guys")),
        Chain("H&M", texts = listOf("hm.com")),
        Chain("Hertz", texts = listOf("renting from Hertz")),
        Chain("Home Depot", names = listOf("Home Depot"), texts = listOf("How doers", "How doers get more done", "More saving. More doing.", "homedepot.com")),
        Chain("IHOP", names = listOf("IHOP")),
        Chain("Kroger", texts = listOf("Kroger Plus Customer")),
        Chain("Lyft", texts = listOf("Lyft fare", "Lyft Ride Receipt")),
        Chain("McDonald's", names = listOf("McDonald's", "McDonald's Restaurant"), texts = listOf("McDonald's", "mcdvoice.com", "mcdonalds.ca", "mcdonalds-survey.ca")),
        Chain("Rite Aid", names = listOf("Rite Aid", "Rite Aid Pharmacy")),
        Chain("Shell", names = listOf("Shell")),
        Chain("Target", texts = listOf("Expect more. Pay less.")),
        Chain("Tesco", texts = listOf("tesco.com", "tescoviews.com")),
        Chain("Uber", texts = listOf("Uber Total", "for choosing Uber")),
        Chain("Walgreens", texts = listOf("Shopping at Walgreens", "walgreens.com", "mywalgreens.com")),
        Chain("Walmart", names = listOf("Walmart", "Walmart Supercenter", "WM Supercenter"), texts = listOf("Save money. Live better.", "survey.walmart.com")),
        Chain("Whole Foods Market", names = listOf("Whole Foods Market")),
        Chain("WinCo Foods", texts = listOf("wincofoods.com")),
        Chain("Yoshinoya", texts = listOf("Download the Yoshinoya App", "yoshinoyaamerica.com")),
    )

    /** Any text of any chain, without its points ([looksWithoutPoints]). */
    private val ANY_TEXT = Regex(CHAINS.flatMap { it.textsWithoutPoints }.joinToString("|"))

    /** What can be a letter or an edge. */
    private val BARS = Regex("[|!)\\]\\\\]")

    /** No text is longer, spaces that were read into it included; keeps the search fast. */
    private const val LONGEST_TEXT = 40
    private val TEXT_START = pattern("(?<![a-z0-9@-])(?<!@[a-z0-9.-]{1,$LONGEST_TEXT})[a-z0-9]")
    private val TEXT_END = pattern("[a-z0-9](?![a-z0-9-]|\\.[a-z])")

    private val GIFT_CARD = pattern("gift ?card|gift ?crd|gftcrd|e-?gift")

    private val GREETING = pattern("^(.{6,12}?)\\s+t[o0](?:\\s+|$)")
    private val ARTICLE = pattern("^\\s*the\\s+")

    /** Printed so only in names. */
    private val AND = pattern("[a-z] ['’]?n['’]? [a-z]")
    private val BRANCH = pattern("[\\s,]*(?:store|no\\.?|#|st#)?\\s*[#:]?\\s*[0-9]+\\s*$")

    /** A name with no more letters is too short to be known by all but one of them. */
    private const val SHORT = 5

    /** A row read surer by less than this says nothing about a letter. */
    private const val MARGIN = 3

    /** Below it a row's letters are mostly guessed. */
    private const val MIN_CONFIDENCE = 45

    /** A name is looked for on at least this many lines, also when amounts start higher up. */
    private const val MIN_LINES = 3
    private val LETTER = Regex("[A-Za-z]")
    private val AMOUNT = Regex("[0-9]+[.,]\\s?[0-9]{2}(?![0-9])")
    private val WORD = Regex("[\\p{L}\\p{M}0-9]+(?:['’][\\p{L}\\p{M}]+)*")

    /** Without an apostrophe or hyphen, so that these stay where they are printed. */
    private val PART_OF_WORD = Regex("[\\p{L}\\p{M}0-9]+")
    private val WORD_BORDER = Regex("[\\s./@_:]+")
    private val NO_PART = setOf("www", "com", "net", "org")

    /** What stands before the shop's name, not before another one's. */
    private val OWNER = pattern("^\\W*(?:from|property|company(?: name)?|shop|restaurant|merchant|hotel|business|sold by)\\s*:")

    /** "Page 1 of 2" or "Store:". */
    private val ASIDE = pattern("^\\W*page\\W*(?:no\\b\\W*)?[0-9l]{1,3}\\b(?:\\s*(?:of|/)\\s*[0-9l]{1,3}\\b)?\\W*|^\\W*store\\s*:")

    /** What edges and stains are read as; not the signs that can belong to a name ("Yum!", "Bar +"). */
    private const val STRAY_SIGNS = ":|\\/_~^<>=*•·- "

    /** Not "Food" or "Store", which stand on receipts as well. */
    private const val SHOP_TYPES = "hotel|inn|suites|foods|stores|market|drug ?mart|pharmacy|books|bookshop|indian|restaurant|cafe|bar|grill|kitchen|pizza|deli|" +
        "cleaners|printing|cabs?|taxi|bakery|diner|drugs|outlet|postal service|supermarket"
    private val SHOP_TYPE = pattern("\\W*(?:(?:$SHOP_TYPES)\\b\\W*)+")
    private val ANOTHER_SHOP = pattern("\\b(?!restaurant)(?:$SHOP_TYPES|shop)\\W*$")

    private fun list(text: String) = text.trimIndent().split(Regex("\\s+")).toSet()

    /** The words a receipt says of itself and of its sale. */
    private val LABELS = list(
        """
        ABN ACCOUNT ACCT ADULT AGREEMENT AMOUNT AMT APPROVAL APPROVED ARRIVAL ARRIVE AUTH AUTHORIZATION BAGGAGE BALANCE BATCH BILL BILLING
        BOARDING BREAKDOWN CARD CARDS CASH CASHIER CHANGE CHARGE CHARGES CHECK CHECKED CHECKOUT CHILD CHK CLERK CLOSED CODE CONFIRMATION
        CONTACT COPY COST COVERS CREDIT CREDITS CUSTOMER DATE DEBIT DELIVERED DELIVERY DEPARTURE DESCRIPTION DETAILS DINE DISCOUNT DRIVER
        DUE DUPLICATE EAT EMAIL ENTRY EXPIRES FACTURE FARE FAX FEE FOLIO GRATUITY GST GUEST GUESTS HOST HST ID INFORMATION INV INVOICE
        ISSUED ITEM ITEMS LANE LOCATION MANAGER MEMBER MEMBERS MERCHANT MGR MID MONTHLY NO NR NUM NUMBER OPENED OPERATOR ORDER ORDERED
        ORDERS PAGE PAID PASSENGER PAX PAY PAYMENT PC PERIOD PH PHONE PIECES PO POINTS PRICE PRINTED PROPERTY PST PUMP PURCHASE QTY QUANTITY
        RATE RECEIPT RECEIVED RECORD REF REFERENCE REFUND REG REGISTER REPRINT REPRINTED RESERVATION RESERVATIONS RETURN RETURNS ROOM SALE
        SALES SEAT SEATING SEQ SERVED SERVER SETTLEMENT SHIFT SHIPMENT SHOPPING SLIP SOLD STATEMENT STORE SUBTOTAL SUMMARY TABLE TAKEAWAY
        TAKEOUT TAX TAXABLE TBL TEL TELEPHONE TENDER TERMINAL THRU TICKET TID TILL TIME TIP TOTAL TRAN TRANS TRANSACTION TYPE UNIT VAT VISA
        VOUCHER WELCOME
        AM PM MON MONDAY TUE TUES TUESDAY WED WEDNESDAY THU THUR THURS THURSDAY FRI FRIDAY SAT SATURDAY SUN SUNDAY
        JAN JANUARY FEB FEBRUARY MAR MARCH APR APRIL MAY JUN JUNE JUL JULY AUG AUGUST SEP SEPT SEPTEMBER OCT OCTOBER NOV NOVEMBER DEC DECEMBER
        """,
    )

    /** These stand in names as well, and mean nothing without one of the [LABELS] ("Service charge", "Harbour Service"). */
    private val BOTH = list(
        """
        A ABBREVIATED ADDRESS AN AND AS AT AWAY BACK BOOKINGS BY CALL CARE CELL COMMERCIAL COMPANY CONTINUED DAILY DRAFT DRIVE ELECTRONIC
        ENJOY ENQUIRIES FINAL FOR FORM FORMA FREE FROM FULL GO HELP HERE IN INFO IS IT LINE MEAL MOBILE MY NAME NEW NIGHTS OF OFFICE ON
        ONLINE ONLY OPEN OR ORIGINAL OUR OUT PASS PERSON PICK PICKUP PLACE POS PRINT PRO PROFORMA READY REGULAR RENTAL REPAIR REPORT
        RESTAURANT RETAIL RIDE SAVE SAVINGS SERVICE SIMPLIFIED STANDARD STATION SUPPORT TAKE TAKEN TEXT THE THIS TO TODAY TOLL TRIP UP US
        VEHICLE WITH YOUR
        """,
    )

    /** The words that say what the paper is, also behind the name ("Pier Cafe Tax Invoice"). */
    private val TITLES = setOf("INVOICE", "RECEIPT", "FOLIO", "STATEMENT", "BILL", "SUMMARY", "ACCOUNT", "PERIOD")
    private val ONLY_TITLES = setOf("INVOICE", "RESERVATIONS", "TELEPHONE")

    /** Words that stand on a receipt but in no name, and headings. */
    private val NO_NAME = pattern(
        "receipt|invoice|transaction|sub.?total|credit car[a-z]{0,2}\\b|boarding pass|[a-z]ed by\\b|items sold|customer satisfaction|gift cert|" +
            "store #|\\b(?:cashier|server|qty|chk|approved|survey|feedback|coupons?|re-?print|expires|dear customer|valued customer)\\b|since [0-9]{4}|" +
            "www|blogspot|\\.\\s?com\\b|\\S@|@\\S|^\\W*(?:host|order|chk|tbl)\\b|^\\W*restaurant\\W*$|^\\W*(?:to.?go|client|enjoy)\\b[\\W0-9]*$|see back|" +
            "\\b(?:address|copy|form|number|order|summary)\\W*$",
    )

    /** Whose name stands on the row: "Cashier Joanna" is not how "Joanne" is spelled. */
    private val PERSON = pattern("\\b(?:cashier|clerk|server|waiter|waitress|host|hostess|operator|associate|driver|manager|mgr|guest(?! ?house)|(?:served|sold|assisted) by)\\b")

    /** Not "for riding with Anna" or "for visiting today". */
    private val THANKS = pattern(
        "thank(?:s| ?you) for (?:your )?(?:shopping|choosing|visiting|using|dining|staying|renting|stopping|flying|" +
            "(?:purchase|visit)(?= (?:at|with|to|in|from)\\b))" +
            "(?: (?:at|with|by|to|in|from|the|here))*+ +(?-i:(?=\\p{Lu}))([^0-9.!,?*:|]{3,40})(?![0-9:|])",
    )

    /** Somebody is spoken to, or says something. */
    private val SENTENCE = pattern(
        "(?-i:\\bus\\b)|\\b(?:you|yours?|we|are|was|must|thanks?|thank ?you)\\b|\\bplease [a-z]|\\b(?:buy one|up to|free trip)\\b|" +
            "^\\W*(?:get|give|take|enjoy|save|celebrate) (?:a|an|the|our|up|[0-9$])\\b|" +
            // "Pay by mail" and "3 messages", but not "Bank of the West".
            "(?-i:^\\W*(?:[A-Z][a-z]+(?= [a-z]{2,} [a-z])(?: [a-z]+)*|[0-9]+) [a-z]{4,}\\b)",
    )

    private val PHONE = Regex("[0-9]{3}[^0-9A-Za-z]{0,3}[0-9]{3}[^0-9A-Za-z][0-9]{4}")

    private val MONTH = pattern(DateRule.MONTH_NAME)

    /** Numbers no name has: a phone, a date, a time and "1 of 2". */
    private val NUMBERS = Regex("$PHONE|[0-9] of [0-9]|[0-9]{1,2}[/-][0-9]{1,2}[/-][0-9]{2}|[0-9]{1,2}:[0-9]{2}")

    /** "Springfield, XY 12345" */
    private val POSTCODE = pattern("\\b[A-Z]{2}\\s+[0-9]{5}")

    /**
     * "Springfield, OR", also with a phone or store number behind it; without MD, PA and "CO.", which end names as well
     * ("Anna Hill, MD").
     */
    private val CITY = Regex(
        "^[^A-Za-z]*[A-Za-z][A-Za-z. ]*, ?(?:A[KLRZ]|C[AT]|CO(?!\\.)|D[CE]|FL|GA|HI|I[ADLN]|K[SY]|LA|M[AEINOST]|N[CDEHJMVY]|O[HKR]|RI|S[CD]|T[NX]|" +
            "UT|V[AT]|W[AIVY])\\b\\.?(?: USA?\\b|[^A-Z]*[A-Z]?[^A-Z]*$)",
    )

    private const val STREET = "(?:street|st|ave|avenue|road|rd|blvd|hwy|highway|suite|drive|dr)"

    /** A street word alone is in many names ("High Street Bakery"): it needs a number beside it or stands at the end. */
    private val ADDRESS = pattern(
        "p\\. ?o\\. ?box|^[0-9]{3,}\\s+[A-Z0-9_]+|^[0-9]+\\s+[0-9]|" +
            "(?<!^)\\b$STREET\\W*$|\\b[0-9]+\\b.*(?<!^)\\b$STREET\\b|(?<!^)\\b$STREET\\b.*\\b[0-9]+\\b",
    )
}
