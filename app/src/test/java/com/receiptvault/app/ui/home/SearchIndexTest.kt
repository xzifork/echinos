package com.receiptvault.app.ui.home

import com.receiptvault.app.data.OcrStatus
import com.receiptvault.app.data.PageText
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a search finds, and what its lines say about the receipts it cannot judge. */
class SearchIndexTest {

    private class Sample(val row: ReceiptRow, val pages: List<PageText>)

    /** [text] is what was read from its one page; [statuses] are those of its pages. */
    private fun receipt(
        id: Long,
        merchant: String? = null,
        total: String? = null,
        date: String? = null,
        note: String? = null,
        text: String? = null,
        added: String = "2026-11-28",
        isDateUnsure: Boolean = false,
        isTotalUnsure: Boolean = false,
        statuses: List<String> = listOf(OcrStatus.DONE),
        status: ReadStatus? = null,
        sign: String = "$",
    ) = Sample(
        row = ReceiptRow(
            id = id,
            uuid = "uuid-$id",
            addedAtMillis = LocalDate.parse(added).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + id,
            pageCount = statuses.size,
            thumbnail = null,
            values = ShownValues(merchant, total?.let { sign + it }, date?.let(LocalDate::parse), isTotalUnsure, isDateUnsure),
            status = status,
            isRead = OcrStatus.PENDING !in statuses,
            note = note,
            amount = total,
        ),
        pages = statuses.map { PageText(id, it, text.takeIf { _ -> it == OcrStatus.DONE }) },
    )

    private fun index(vararg samples: Sample, textsLoaded: Boolean = true) = SearchIndex(
        rows = samples.map { it.row }.sortedByDescending { it.addedAtMillis },
        texts = if (textsLoaded) ReceiptText.byReceipt(samples.flatMap { it.pages }, null) else null,
        zone = ZoneOffset.UTC,
        currentYear = 2026,
    )

    private fun SearchIndex.items(search: Search): List<HomeListItem> = search(search).items!!

    private fun List<HomeListItem>.ids(): List<Long> = filterIsInstance<HomeListItem.Receipt>().map { it.row.id }

    /** The results, without the lines. */
    private fun List<HomeListItem>.results(): List<Long> = takeWhile { it !is HomeListItem.Line }.ids()

    private fun List<HomeListItem>.lines(): Map<SearchLine, Int> =
        filterIsInstance<HomeListItem.Line>().associate { it.line to it.count }

    /** The receipts of [line], once it is opened. */
    private fun SearchIndex.opened(search: Search, line: SearchLine): List<Long> =
        items(search.copy(openLines = setOf(line))).dropWhile { (it as? HomeListItem.Line)?.line != line }.drop(1)
            .takeWhile { it is HomeListItem.Receipt }.ids()

    private fun found(sample: Sample, words: String) = sample.row.id in index(sample).items(Search(words)).results()

    // --- Matching ---

    @Test
    fun merchantNoteTotalAndText_areSearchedTogether_andAllWordsMustMatch() {
        val sample = receipt(1, "CITY HARDWARE", "42.85", note = "Hallway paint\nfor the flat", text = "BRUSH 2IN\t4.99\nTHANK YOU")
        for (words in listOf("hardware", "hallway", "42.85", "brush", "  City   PAINT 42 thank ", "flat brush")) {
            assertTrue(words, found(sample, words))
        }
        for (words in listOf("hardware lamp", "lamp", "43", "42.86", "brush 43.10")) assertFalse(words, found(sample, words))
    }

    @Test
    fun shortWords_matchOnlyTheStartOfAWord_longerOnesAnywhere() {
        val sample = receipt(1, "SUPERMARKET", text = "FAIRTRADE TEA 250G")
        for (words in listOf("mark", "s", "su", "sup", "tea", "trad", "25")) assertTrue(words, found(sample, words))
        for (words in listOf("mar", "per", "ea", "50", "50g")) assertFalse(words, found(sample, words))
        assertTrue("A later start counts, too", found(receipt(2, "SMART ART"), "art"))
    }

    @Test
    fun caseAccentsAndPunctuation_makeNoDifference() {
        for ((merchant, words) in listOf(
            "Café Zoë" to "cafe zoe", "CAFE ZOE" to "café zoë", "LOWE'S" to "lowes", "Lowe’s" to "lowe's",
            "7-ELEVEN" to "7-eleven", "7 ELEVEN" to "7-eleven", "H&M" to "h&m", "Straße 9" to "straße", "ﬁrst stop" to "first",
            "全家便利店" to "便利", "全家便利店" to "店",
        )) assertTrue("$merchant, $words", found(receipt(1, merchant), words))
        assertFalse("In this order", found(receipt(1, "ELEVEN 7"), "7-eleven"))
    }

    @Test
    fun onlyPunctuation_searchesForNothing() {
        assertTrue(Search(" - ").isEmpty)
        assertNull(index(receipt(1, "A")).search(Search("  ")).items)
    }

    @Test
    fun aNumber_findsTheTotalsThatStartWithIt() {
        fun total(amount: String, words: String) = found(receipt(1, total = amount), words)
        for (amount in listOf("42", "42.00", "42.99", "-42.50")) assertTrue(amount, total(amount, "42"))
        for (amount in listOf("41.99", "43", "4.20", "142.00", "420")) assertFalse(amount, total(amount, "42"))
        for (words in listOf("42.", "42.8", "42.85", "42,85", "$42", "$42.85", "42.85€", "CA$42", "-42", "−42.85")) {
            assertTrue(words, total("42.85", words))
        }
        for (words in listOf("42.9", "42.84")) assertFalse(words, total("42.85", words))
        assertTrue("The thousands sign", total("1234.50", "1,234"))
        assertTrue("Without it, too", total("1234.50", "1234.5"))
    }

    @Test
    fun aTotalThatWasPrintedButNotFound_isFoundInTheText() {
        val sample = receipt(1, "CITY HARDWARE", text = "TOTAL\t42.85")
        assertTrue(found(sample, "42.85"))
        assertFalse("Not a total from 42 to 43", found(sample, "2.85"))
    }

    @Test
    fun aTotalTypedAsItsRowShowsIt_findsTheReceipt() {
        for ((sign, words) in listOf("CHF " to "CHF 42.85", "CHF " to "chf 42", "F CFA " to "F CFA 42.85", "\u2212CHF " to "\u2212CHF 42.85", "CA$" to "CA$42.85", "CA$" to "CA$ 42.85", "€" to "€ 42.85")) {
            assertTrue(words, found(receipt(1, "SHOP", "42.85", sign = sign, text = "TOTAL\t42.85"), words))
        }
        assertFalse("Another currency", found(receipt(1, "SHOP", "42.85", sign = "EUR "), "CHF 42.85"))
        assertFalse("Another total", found(receipt(1, "SHOP", "42.85", sign = "CHF "), "CHF 42.86"))
        assertFalse("Only the sign, not the digits as words", found(receipt(1, "SHOP", "42.85", sign = "CHF "), "85"))
    }

    // --- Groups ---

    @Test
    fun valuesStandAboveTheText_eachNewestFirst_andEachReceiptOnce() {
        val index = index(
            receipt(1, "FRESH MARKET", date = "2026-10-03", text = "FRESH MARKET\nMARKET BAG"),
            receipt(2, "BIGMART", date = "2026-11-20", text = "GRAPES\nFARMERS MARKET EGGS\t3.99"),
            receipt(3, "NIGHT MARKET", date = null, added = "2026-11-17"),
            receipt(4, "QUICK CLEAN", date = "2026-09-12", note = "by the flower market"),
            receipt(5, "FRESH MARKET", date = "2026-11-28"),
            receipt(6, "BAKERY", date = "2026-11-28", text = "BREAD"),
            receipt(7, "HOME", date = "2026-11-21", text = "MARKET UMBRELLA"),
        )
        val items = index.items(Search("market"))
        assertEquals(listOf(5L, 3L, 1L, 4L, 7L, 2L), items.ids())
        assertEquals(4, items.indexOf(HomeListItem.InTextHeader))
        assertEquals(emptyMap<SearchLine, Int>(), items.lines())
        val inText = items.last() as HomeListItem.Receipt
        assertEquals("FARMERS MARKET EGGS 3.99", inText.match!!.line!!.text)
        assertEquals(listOf(8..13), inText.match.line!!.marks)
        assertNull("Its name matched", (items.first() as HomeListItem.Receipt).match!!.line)
        assertEquals("With the month, as no header says it", DayStub.Day(LocalDate.parse("2026-11-28"), false, withMonth = true), (items.first() as HomeListItem.Receipt).dayStub)
        assertEquals(LocalDate.parse("2026-11-17"), (items[1] as HomeListItem.Receipt).addedOn)
    }

    @Test
    fun theTextLine_isTheOneWithTheMostWordsTheValuesDoNotHave() {
        val index = index(receipt(1, "MILL GARAGE", text = "MILL GARAGE\nOIL 5W30\nFILTER OIL SET\nTOTAL"))
        val match = (index.items(Search("mill oil filter")).last() as HomeListItem.Receipt).match!!
        assertEquals("FILTER OIL SET", match.line!!.text)
        assertEquals(listOf(0..5, 7..9), match.line!!.marks)
    }

    @Test
    fun marks_countTheCharactersOfTheTextAsItStands() {
        val marked = MarkedText.of("Lowe’s & Café  déjà, café", searchWords("lowes café"))
        assertEquals(listOf("Lowe’s", "Café", "café"), marked.marks.map { marked.text.substring(it) })
    }

    @Test
    fun filtersAlone_keepTheMonthHeaders_wordsDoNot() {
        val index = index(receipt(1, "A", "50", "2026-10-03"), receipt(2, "B", "45", "2026-11-03"), receipt(3, "C", "45", "2026-11-04"))
        val byTotal = index.items(Search(from = "40"))
        assertEquals(listOf(3L, 2L, 1L), byTotal.ids())
        assertEquals(2, byTotal.count { it is HomeListItem.MonthHeader })
        assertEquals(0, index.items(Search("a", from = "40")).count { it is HomeListItem.MonthHeader })
    }

    // --- The date ---

    private val oct = DateFilter(2026, 10)

    private val dated = arrayOf(
        receipt(1, "MARKET", date = "2026-10-01"),
        receipt(2, "MARKET", date = "2026-10-31", isDateUnsure = true),
        receipt(3, "MARKET", date = "2026-11-04", isDateUnsure = true, added = "2026-11-05"),
        receipt(4, "MARKET", added = "2026-11-02"),
        receipt(5, "MARKET", date = "2026-09-30"),
        receipt(6, "MARKET", added = "2026-09-30"),
        receipt(7, "MARKET", date = "2026-09-04", isDateUnsure = true, added = "2026-09-06"),
        receipt(8, "BAKERY", date = "2026-09-04"),
        receipt(9, "MARKET", date = "2025-10-04"),
    )

    @Test
    fun aMonth_findsItsReceipts_alsoUnsureOnes_andListsTheRestThatMayBeFromIt() {
        val index = index(*dated)
        val search = Search(date = oct)
        assertEquals(listOf(2L, 1L), index.items(search).results())
        // Those added before October are not from it; with the date alone the others are not worth a line.
        assertEquals(mapOf(SearchLine.DATE to 2), index.items(search).lines())
        assertEquals("The one added soonest after it first", listOf(4L, 3L), index.opened(search, SearchLine.DATE))
    }

    @Test
    fun aYear_findsAllItsMonths() {
        assertEquals(listOf(3L, 2L, 1L, 5L, 8L, 7L), index(*dated).items(Search(date = DateFilter(2026))).results())
        assertEquals(listOf(9L), index(*dated).items(Search(date = DateFilter(2025))).results())
    }

    @Test
    fun withWords_theLinesHoldWhatTheDateLeavesOut_andOtherDatesOpensLikeTheRest() {
        val index = index(*dated)
        val search = Search("market", date = oct)
        val items = index.items(search)
        assertEquals(listOf(2L, 1L), items.results())
        assertEquals(mapOf(SearchLine.DATE to 2, SearchLine.OTHER_DATES to 4), items.lines())
        assertEquals(listOf(5L, 6L, 7L, 9L), index.opened(search, SearchLine.OTHER_DATES))
        val all = index.items(search.copy(date = null))
        assertEquals(items.results().size + items.lines().values.sum(), all.results().size)
        assertEquals(emptyMap<SearchLine, Int>(), all.lines())
        val opened = search.lineTapped(SearchLine.OTHER_DATES)
        assertEquals(search.copy(openLines = setOf(SearchLine.OTHER_DATES)), opened)
        assertEquals(search, opened.lineTapped(SearchLine.OTHER_DATES))
    }

    @Test
    fun belowTheLines_receiptsThatHaveTheWords_sayWhere_likeTheResults() {
        val index = index(
            receipt(1, "BIGMART", date = "2026-11-20", text = "GRAPES\nFARMERS MARKET EGGS\t3.99"),
            receipt(2, "QUICK CLEAN", date = "2026-09-12", note = "by the flower market"),
            receipt(3, "BIGMART", text = "MARKET BAG"),
            receipt(4, statuses = listOf(OcrStatus.PENDING)),
        )
        val items = index.items(Search("market", oct, openLines = SearchLine.entries.toSet()))
        val matches = items.filterIsInstance<HomeListItem.Receipt>().associate { it.row.id to it.match }
        assertEquals(setOf(1L, 2L, 3L, 4L), matches.keys)
        assertEquals("FARMERS MARKET EGGS 3.99", matches[1L]!!.line!!.text)
        assertEquals(listOf(8..13), matches[1L]!!.line!!.marks)
        assertNull("Its note matched", matches[2L]!!.line)
        assertEquals(listOf(14..19), matches[2L]!!.inNote("by the flower market").marks)
        assertEquals("MARKET BAG", matches[3L]!!.line!!.text)
        assertNull("Not known to have the word", matches[4L])
    }

    @Test
    fun theYears_areThoseWithAReceipt_andTheCurrentOne() {
        val index = index(receipt(1, date = "2024-05-05"), receipt(2, date = "2062-05-05"), receipt(3, added = "2025-01-01"))
        assertEquals(listOf(2024, 2025, 2026, 2062), index.search(Search()).years)
        assertEquals(listOf(2L), index.items(Search(date = DateFilter(2062, 5))).results())
    }

    // --- The total ---

    @Test
    fun totals_fromAndTo_bothIncluded_eitherMayBeEmpty() {
        val index = index(
            receipt(1, "A", "39.99"), receipt(2, "A", "40"), receipt(3, "A", "60"), receipt(4, "A", "60.01"),
            receipt(5, "A", "50", isTotalUnsure = true), receipt(6, "A", "5", isTotalUnsure = true), receipt(7, "A"), receipt(8, "A", "-50"),
        )
        fun results(search: Search) = index.items(search).results().sorted()
        assertEquals("A refund counts without its sign", listOf(2L, 3L, 5L, 8L), results(Search(from = "40", to = "60")))
        assertEquals(listOf(2L, 3L, 4L, 5L, 8L), results(Search(from = "40.")))
        assertEquals(listOf(1L, 2L, 3L, 5L, 6L, 8L), results(Search(to = "60")))
        assertEquals("The same with words", listOf(2L, 3L, 5L, 8L), results(Search("a", from = "40", to = "60")))
        val search = Search(from = "40", to = "60")
        assertEquals(mapOf(SearchLine.TOTAL to 2), index.items(search).lines())
        assertEquals(listOf(7L, 6L), index.opened(search, SearchLine.TOTAL))
    }

    @Test
    fun fromAboveTo_whileItIsTyped_neverSaysNothingFound_andTheyChangePlacesWhenThePanelCloses() {
        val index = index(receipt(1, "A", "45"))
        var search = Search(panel = SearchPanel.TOTAL)
        for ((from, to) in listOf("4" to "", "40" to "", "40" to "6", "40" to "60")) {
            search = search.copy(from = from, to = to)
            assertEquals("$from, $to", listOf(1L), index.items(search).results())
        }
        assertEquals(TotalFilter("40", null).from to null, search.copy(to = "6").total!!.let { it.from to it.to })
        assertEquals("6" to "40", search.copy(to = "6").panelClosed().let { it.from to it.to })
        assertEquals("40" to "60", search.panelClosed().let { it.from to it.to })
    }

    @Test
    fun aTotalField_takesDigitsPointsAndCommas_andFiltersOnlyWhileTheyAreAnAmount() {
        for ((typed, amounts) in listOf(
            "1.234,50" to listOf("1", "1", "1.20", "1.23", null, null, "1234.50", "1234.50"),
            "1,234.50" to listOf("1", "1", "1.20", "1.23", "1234", "1234", "1234.50", "1234.50"),
            "1,234,567" to listOf("1", "1", "1.20", "1.23", "1234", "1234", null, null, "1234567"),
            ".5" to listOf(null, null),
        )) {
            typed.indices.forEach { i ->
                val text = typed.take(i + 1)
                assertTrue(text, Search.takesAmount(text))
                assertEquals(text, amounts[i], Search(from = text).total?.from)
            }
        }
        assertTrue("Emptied", Search.takesAmount(""))
        for (text in listOf("4-", "-4", "4a", "4 0", "$4")) assertFalse(text, Search.takesAmount(text))
    }

    @Test
    fun whenThePanelCloses_aTotalFieldWithoutAnAmountIsEmptied() {
        fun closed(from: String, to: String) = Search("a", oct, from, to, SearchPanel.TOTAL).panelClosed()
        for (text in listOf("1.234", "1..2", ".", ",")) {
            assertEquals(text, Search("a", oct), closed(text, ""))
            assertEquals(text, Search("a", oct), closed("", text))
            assertEquals("The other one stays", Search("a", oct, from = "40"), closed("40", text))
            assertEquals("The other one stays", Search("a", oct, to = "60"), closed(text, "60"))
        }
        assertEquals("An amount stays as typed", Search("a", oct, "1.234,50", "2000."), closed("1.234,50", "2000."))
    }

    @Test
    fun wordsDateAndTotal_workTogether() {
        val index = index(
            receipt(1, "MARKET", "50", "2026-10-03"), receipt(2, "MARKET", "50", "2026-09-03"), receipt(3, "MARKET", "5", "2026-10-03"),
            receipt(4, "BAKERY", "50", "2026-10-03"), receipt(5, "MARKET", null, "2026-10-03"), receipt(6, "MARKET", "50", null),
            receipt(7, "MARKET", null, null), receipt(8, "MARKET", null, "2026-09-03"),
        )
        val search = Search("market", date = oct, from = "40", to = "60")
        assertEquals(listOf(1L), index.items(search).results())
        assertEquals(mapOf(SearchLine.DATE to 2, SearchLine.TOTAL to 1, SearchLine.OTHER_DATES to 1), index.items(search).lines())
        assertEquals(listOf(6L, 7L), index.opened(search, SearchLine.DATE))
        assertEquals("Everything without the words", listOf(4L, 1L), index.items(search.copy(words = "")).results())
    }

    // --- What was not read ---

    private val unread = arrayOf(
        receipt(1, "MARKET", "50", "2026-10-03", text = "EGGS"),
        receipt(2, statuses = listOf(OcrStatus.PENDING)),
        receipt(3, statuses = listOf(OcrStatus.FAILED), status = ReadStatus.UNREADABLE),
        receipt(4, "BAKERY", "9", "2026-10-04", text = "BREAD", statuses = listOf(OcrStatus.DONE, OcrStatus.FAILED)),
        receipt(5, statuses = listOf(OcrStatus.PENDING), added = "2026-09-30"),
        receipt(6, statuses = listOf(OcrStatus.DONE), status = ReadStatus.UNREADABLE, added = "2026-09-29"),
        receipt(7, "MARKET", "50", "2026-10-05", statuses = listOf(OcrStatus.PENDING, OcrStatus.PENDING)),
    )

    @Test
    fun unreadReceipts_standInTheirLines_unlessTheyMatchAnyway() {
        val index = index(*unread)
        val words = Search("market")
        assertEquals(listOf(7L, 1L), index.items(words).results())
        assertEquals(mapOf(SearchLine.UNREADABLE to 3, SearchLine.NOT_READ to 2), index.items(words).lines())
        assertEquals(listOf(3L, 4L, 6L).toSet(), index.opened(words, SearchLine.UNREADABLE).toSet())
        assertEquals(listOf(2L, 5L), index.opened(words, SearchLine.NOT_READ).sorted())

        // The partly read one is known to be from October and to have another total.
        assertEquals(listOf(7L, 4L, 1L), index.items(Search(date = oct)).results())
        assertEquals("Not those added before it", mapOf(SearchLine.UNREADABLE to 1, SearchLine.NOT_READ to 1), index.items(Search(date = oct)).lines())
        assertEquals(mapOf(SearchLine.UNREADABLE to 2, SearchLine.NOT_READ to 2), index.items(Search(from = "40")).lines())
        assertEquals("A match in what was read counts", listOf(4L), index.items(Search("bread")).results())
    }

    @Test
    fun everyReceipt_standsOnce_whateverIsSearched() {
        val all = dated.map { Sample(it.row.copy(id = it.row.id + 100, uuid = "d${it.row.id}"), it.pages.map { p -> p.copy(receiptId = p.receiptId + 100) }) } + unread
        val index = index(*all.toTypedArray())
        for (words in listOf("", "market", "x")) for (date in listOf(null, oct, DateFilter(2025))) for (from in listOf("", "40")) {
            val search = Search(words, date, from, openLines = SearchLine.entries.toSet())
            if (search.isEmpty) continue
            val items = index.items(search)
            assertEquals("$search", items.map { it.key }.distinct(), items.map { it.key })
            // Each line's number is what follows it.
            items.forEachIndexed { i, item ->
                if (item is HomeListItem.Line && item.isOpen) {
                    assertEquals("$search $item", item.count, items.drop(i + 1).takeWhile { it is HomeListItem.Receipt }.size)
                }
            }
        }
    }

    // --- No match ---

    @Test
    fun nothingFound_saysWhatWasSearched_aboveTheLines() {
        val index = index(*unread)
        assertEquals(HomeListItem.NothingFound(hasWords = true, filterCount = 0, hasUnread = true), index.items(Search("zebra")).first())
        assertEquals(mapOf(SearchLine.UNREADABLE to 3, SearchLine.NOT_READ to 3), index.items(Search("zebra")).lines())
        assertEquals(HomeListItem.NothingFound(hasWords = true, filterCount = 1, hasUnread = true), index.items(Search("zebra", oct)).first())
        assertEquals(HomeListItem.NothingFound(hasWords = false, filterCount = 1, hasUnread = false), index(receipt(1, "A", "4")).items(Search(from = "5")).single())
        assertEquals(HomeListItem.NothingFound(hasWords = false, filterCount = 2, hasUnread = false), index(receipt(1, "A", "4")).items(Search(date = oct, from = "5", to = "6")).single())
    }

    @Test
    fun whileTheTextsLoad_theValuesAreFound_andNothingIsSaidAboutTheRest() {
        val index = index(*unread, textsLoaded = false)
        assertEquals(listOf(7L, 1L), index.items(Search("market")).ids())
        assertEquals(2, index.items(Search("market")).size)
        assertEquals(emptyList<HomeListItem>(), index.items(Search("zebra")))
    }

    // --- Speed ---

    @Test
    fun fiveThousandReceipts_areSearchedFastEnough() {
        // As long as the texts of the lab's photos: about 35 lines of 25 characters.
        val shops = listOf("FRESH MARKET", "CITY HARDWARE", "Harbour Bakery", "PIER CAFE", "BIGMART")
        val samples = Array(5_000) { i ->
            val text = (0 until 35).joinToString("\n") { line -> "ITEM ${(i * 31 + line * 17) % 977} ORGANIC FOOD\t${line + 1}.${10 + i % 90}" }
            receipt(i + 1L, shops[i % 5], "${i % 200}.${10 + i % 90}", "202${i % 6}-0${1 + i % 9}-1${i % 9}", text = text)
        }
        lateinit var index: SearchIndex
        val preparing = measureTimeMillis { index = index(*samples) }
        assertTrue("Prepared in $preparing ms", preparing < 2_000)
        for (search in listOf(Search("o"), Search("or"), Search("organic"), Search("zebra"), Search("item 42 food"), Search("market", oct, "40", "60"))) {
            val millis = measureTimeMillis { index.items(search) }
            assertTrue("$search took $millis ms", millis < 300)
        }
    }
}
