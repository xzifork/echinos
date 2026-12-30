package io.github.xzifork.echinos.data.extraction

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [DateRule] on invented receipts. */
class DateRuleTest {

    /** A date that is one only with the day first, and not the one of the purchase. */
    private val dayFirst = "Customer since 13/01/2020"

    private fun date(paper: String, capturedOn: LocalDate = SCANNED): String? {
        val reading = readPaper(paper, capturedOn = capturedOn)
        return reading.date?.let { if (reading.isDateUnsure) "$it?" else it }
    }

    @Test
    fun theMonthStandsFirst_unlessThePaperProvesAnotherOrder() {
        assertEquals("2026-11-03", date("11/03/2026"))
        // Only one reading is a day.
        assertEquals("2026-10-25", date("25/10/2026"))
        assertEquals("2026-10-25", date("10/25/2026"))
        // Another date can only have the day first, whatever it is the date of, wherever it stands.
        for (other in listOf(dayFirst, "Return by 25/12/2026", "Lot 25.10.2026", "Valid thru 31/12/27")) {
            assertEquals(other, "2026-03-11", date("11/03/2026 14:26\n$other"))
            assertEquals(other, "2026-03-11", date("$other\n11/03/2026 14:26"))
        }
        // These prove nothing: the year can stand first, or the month does on a third date.
        for (other in listOf("Lot 25/10/17", "Lot 25/10/2026\nLot 10/25/2026", "Lot 2026-10-25", "Lot 25 Oct 2026", "Lot 09/08/2026", "Part 30-05-88")) {
            assertEquals(other, "2026-11-03", date("11/03/2026 14:26\n$other"))
        }
    }

    @Test
    fun aContradiction_marksTheDate() {
        // With the month first it lies after the scan: the other one is taken.
        assertEquals("2026-11-12?", date("12/11/2026"))
        // Another currency than the US dollar is printed.
        assertEquals("2026-11-03?", date("11/03/2026\nTOTAL 5.00 €"))
        assertEquals("2026-11-03", date("11/03/2026\nTOTAL $5.00"))
        assertEquals("2026-11-03", date("11/03/2026\nTOTAL US$5.00"))
        // … beside a whole amount as well.
        assertEquals("2026-11-03?", date("TOTAL ¥1200\n11/03/2026"))
        assertEquals("2026-11-03?", date("TOTAL Rp 45000\n11/03/2026"))
        assertEquals("2026-11-03?", date("NOODLES ¥800\nTOTAL 800\n11/03/2026"))
        assertEquals("2026-11-03", date("Candy 99¢\nPens 0.50¢\nTOTAL 5.00\n11/03/2026"))
        assertEquals("2026-11-03", date("Cable 6 Ft\nRM 204\nTOTAL 1200\n11/03/2026"))
        // The other reading is days old, this one months.
        assertEquals("2026-06-11?", date("06/11/2026", capturedOn = LocalDate.of(2026, 11, 8)))
        assertEquals("2026-06-11", date("06/11/2026", capturedOn = LocalDate.of(2026, 11, 28)))
        // Both readings are offered.
        assertEquals(listOf("2026-11-03", "2026-03-11"), readPaper("11/03/2026").dates.map { it.value })
        // One reading alone cannot be contradicted.
        assertEquals("2026-10-25", date("25/10/2026\nTOTAL 5.00 €"))
        assertEquals("2026-05-05", date("05/05/2026\nTOTAL 5.00 €"))
    }

    @Test
    fun theYearFirst_isTaken_whenOnlyThatIsRecent() {
        for (printed in listOf("26-12-05", "26/12/05", "26.12.05")) {
            assertEquals(printed, "2026-12-05?", date(printed, LocalDate.of(2026, 12, 5)))
        }
        assertEquals("2026-10-25?", date("26/10/25", capturedOn = LocalDate.of(2026, 10, 28)))
        // Both readings are offered.
        val reading = readPaper("26-12-05", capturedOn = LocalDate.of(2026, 12, 5))
        assertEquals(listOf("2026-12-05", "2005-12-26"), reading.dates.map { it.value })
        assertEquals("2026-11-26", date("26/11/26"))
    }

    @Test
    fun theYearFirst_isTaken_weeksLater_whenTheOtherReadingIsYearsOlder() {
        val reading = readPaper("26-12-05", capturedOn = LocalDate.of(2026, 12, 23))
        assertEquals(listOf("2026-12-05", "2005-12-26"), reading.dates.map { it.value })
        assertTrue(reading.isDateUnsure)
    }

    @Test
    fun aDayInThePapersOwnOrder_staysFilledIn_markedBesideAYearFirstOfThisYear() {
        val reading = readPaper("26/03/22\n$dayFirst", capturedOn = LocalDate.of(2026, 12, 23))
        assertEquals(listOf("2022-03-26", "2026-03-22", "2020-01-13"), reading.dates.map { it.value })
        assertTrue(reading.isDateUnsure)
    }

    @Test
    fun aFutureDate_isNoYearFirstOne_ofLongAgo() {
        val scan = LocalDate.of(2026, 12, 23)
        assertNull(date("Return by 01/09/27", scan))
        assertNull(date("NEXT VISIT 24/09/27 10:30", scan))
        assertEquals("2026-12-20", date("12/20/26\nNEXT VISIT 01/09/27 10:30", capturedOn = scan))
        assertEquals(listOf("2026-12-20"), readPaper("12/20/26\nReturn by 01/09/27", capturedOn = scan).dates.map { it.value })
        // One that can be of this year comes after the paper's other dates.
        assertEquals("2026-12-20", date("20/12/26\nNEXT VISIT 26/01/27 10:30\n$dayFirst", scan))
        // … and is taken when it is the only one.
        assertEquals("2025-11-28?", date("25/11/28\n$dayFirst", scan))
    }

    @Test
    fun theYearFirst_isTaken_whenOnlyThatIsADayUpToTheScan() {
        val later = LocalDate.of(2027, 1, 10)
        assertEquals("2026-11-28", date("26/11/28", later))
        assertEquals("2026-11-28", date("26-11-28"))
        assertEquals(listOf("2026-11-28"), readPaper("26/11/28", capturedOn = later).dates.map { it.value })
        // The paper's own reading lies after the scan.
        assertEquals("2026-11-28?", date("26/11/28\n$dayFirst", later))
    }

    @Test
    fun theYearFirst_isOffered_andMarksTheDate_whenItIsAsLikely() {
        fun read(printed: String) =
            readPaper(printed, capturedOn = LocalDate.of(2026, 12, 28)).let { reading ->
                reading.dates.joinToString { it.value } + if (reading.isDateUnsure) "?" else ""
            }
        // A year apart.
        assertEquals("2025-10-26, 2026-10-25?", read("26/10/25"))
        // Years ago, and the month first gives no day.
        assertEquals("2016-08-23, 2023-08-16?", read("23-08-16"))
        assertEquals("2016-08-23, 2023-08-16, 2020-01-13", read("23-08-16\n$dayFirst"))
        // An unlikely one marks nothing and stands after the paper's other dates.
        assertEquals("2026-12-05, 2026-05-12, 2012-05-26", read("12/05/26"))
        assertEquals("2026-12-05, 2026-05-12, 2026-11-20, 2012-05-26", read("Date 12/05/26\nValid from 11/20/2026"))
    }

    @Test
    fun datesAfterTheScan_areNone() {
        assertNull(date("11/29/2026"))
        assertEquals("2026-11-28", date("11/28/2026"))
        assertNull(date("31/02/2026"))
        assertNull(date("Batch 01/01/1985"))
    }

    @Test
    fun monthNames() {
        assertEquals("2013-12-21", date("Dec.21'13"))
        assertEquals("2018-06-24", date("Jun 24 20:49:53 2018"))
        assertEquals("2018-10-05", date("0ct 5, 2018"))
        assertEquals("2018-07-05", date("Ju1 5, 2018"))
        assertEquals("2018-10-05", date("5 October 2018"))
        assertEquals("2018-10-05", date("05-OCT-18"))
        assertEquals("2018-10-05", date("Fri, October 5th, 2018"))
        // Month names leave nothing to doubt.
        assertEquals("2018-10-05", date("Oct 5, 2018\nTOTAL 5.00 €"))
    }

    @Test
    fun separatorsAndGluedTimes() {
        for (printed in listOf("10-25-2026", "10.25.2026", "10–25–2026", "10/25/26", "10/25/202614:26", "2026-10-25", "2026/10/25", "10 / 25 / 2026")) {
            assertEquals(printed, "2026-10-25", date(printed))
        }
    }

    @Test
    fun rowsThatOnlyLookLikeADate_areNone() {
        for (row in listOf("Unit 02-12/13", "Ref 4021-10-25-2026-88", "1234567890", "555-0188-20", "$10.25.26", "Table 10/25", "3.50 4.20 7.70")) {
            assertNull(row, date(row))
        }
    }

    @Test
    fun aDateBesideATimeOrTheWordDate_comesFirst_andReturnDatesLast() {
        assertEquals("2026-11-20", date("Since 10/01/2020\n11/20/2026 14:26"))
        assertEquals("2026-11-20", date("Lot 10/01/2026\nDate: 11/20/2026"))
        assertEquals("2026-11-20", date("Return by 11/25/2026\nExpires 11/26/2026 09:00\n11/20/2026"))
        assertEquals("2026-11-20", date("Card valid thru 11/25/2026\nPaid 11/20/2026"))
        // A date before an amount is an item's.
        assertEquals("2026-11-20", date("Paper of 11/19/2026 3.50\n11/20/2026"))
        // The only one is taken all the same, marked.
        assertEquals("2026-11-25?", date("Return by 11/25/2026"))
        // … but never the last day of a card or an offer.
        for (row in listOf("Expires 11/25/2026", "Card valid thru 11/25/2026", "Offer ends 11/25/2026")) assertNull(row, date("KIOSK\nTea 5.00\n$row"))
        assertEquals("2026-11-25", date("11/25/2026\nExpires 11/25/2026"))
        // A card's expiry with its own date says nothing about the next one on the row.
        assertEquals("2026-11-20", date("EXPIRY 12/28 DATE 11/20/2026"))
    }

    @Test
    fun aTimeWithMisreadMinutes_stillShowsTheDateOfThePurchase() {
        assertEquals("2026-10-17", readPaper("KIOSK\n10/17/26 09:3O\n10/14/26\nTea 5.00").date)
        assertEquals("2026-10-17", readPaper("KIOSK\n10/14/26\n10/17/26 09:B0\nTea 5.00").date)
    }

    @Test
    fun aSecondDateWithADigitLess_marksTheDate() {
        for (other in listOf("1/17/26", "10/1/26", "10/7/26")) {
            val reading = readPaper("KIOSK\n10/17/26\nTea 5.00\n$other")
            assertEquals(other, "2026-10-17", reading.date)
            assertTrue(other, reading.isDateUnsure)
        }
    }

    @Test
    fun anotherDay_orADayToReturnItBy_doesNotMarkTheDate() {
        assertFalse(readPaper("KIOSK\n10/17/26\nTea 5.00\n10/14/26").isDateUnsure)
        assertFalse(readPaper("KIOSK\n10/17/26\nTea 5.00\nReturn by 10/1/26").isDateUnsure)
    }

    @Test
    fun aStayOrRental_withAnotherDate_marksTheDate() {
        val words = listOf(
            "Arrival", "Departs", "Check-in: 10/12/26", "Checkout date", "Check In Time 15:00", "Pick up 10:30", "Pickup location",
            "Folio 68", "Room 12", "Room no", "Room charge 90.00", "2 nights", "Nights: 2", "1 night",
        )
        for (row in words) {
            assertEquals(row, "2026-10-17?", date("PIER HOTEL\n$row\n10/17/26\nStay 90.00\n10/14/26"))
            // Not without another date; the same one again is none.
            if ("10/12" !in row) assertEquals(row, "2026-10-17", date("PIER HOTEL\n$row\n10/17/26\nStay 90.00\n10/17/2026"))
        }
        val others = listOf(
            "DEPARTMENT 5", "SELF CHECK OUT", "Self-checkout", "Check out our menu", "Buy online, pick-up in store", "Harbour Tea Room", "Late Night Diner",
            "Mushrooms 2.00", "Portfolio 9.00", "Restroom 4",
        )
        for (row in others) assertEquals(row, "2026-10-17", date("KIOSK\n$row\n10/17/26\nTea 5.00\n10/14/26"))
    }

    @Test
    fun aYearSplitByASpace_isOneYear() {
        for (row in listOf("10/17/202 6", "10/17/20 26", "10/17/2 026", "10-17-20 26", "10/17/202 6 16:40", "10/17/20 26 16:40")) {
            assertEquals(row, "2026-10-17?", date(row))
            // The same date read as it is, or beside something that was put right, is sure.
            assertEquals(row, "2026-10-17", date("$row\n10/17/2026"))
        }
        assertEquals("2026-10-17", date("Date: 10/17/ 2026"))
        assertEquals("2026-10-17", date("10/17/2026 0CT"))
        // The time or an amount after a year of two digits is no part of it.
        for (row in listOf("10/17/20 16:40", "10/17/20 16.40", "10/17/20 1640", "10/17/20 16-40", "10/17/20 16 40", "10/17/20 16h40")) assertEquals(row, "2020-10-17", date(row))
        // Nor is any other number; what stands alone behind it can be one.
        for (row in listOf("10/17/20 12", "10/17/20 12 14:20")) assertEquals(row, "2012-10-17?", date(row))
        // A year after the scan makes no date of it, nor one of 2020 beside the purchase.
        assertEquals("2026-10-17", date("10/17/2026\nNext visit 01/15/20 27 10:00"))
        for (row in listOf(
            "10/17/20 12 PM", "10/17/20 11am", "10/17/20 12,50", "10/17/20 26,50", "10/17/20 26 items", "10/17/20 45 items", "10/17/20 26 Pier Lane",
            "10-17-20 26 VISA", "10/17/20 45",
        )) {
            assertEquals(row, "2020-10-17", date(row))
        }
    }

    @Test
    fun aZeroReadAsEightOrNine_givesTheDate_marked() {
        assertEquals("2026-08-14?", date("88/14/2026"))
        assertEquals("2026-08-14?", date("Date 98/14/26 14:20"))
        assertEquals("2026-10-06?", date("18/86/2026"))
        assertEquals("2026-08-14?", date("14/88/2026\n$dayFirst"))
        assertEquals("2026-08-08?", date("88/88/2026"))
        // Not beside another date of the purchase, and not without an 8 or 9.
        assertEquals("2026-10-17", date("Lot 88/14/2026\n10/17/2026"))
        assertEquals("2026-08-14?", date("88/14/2026\nReturn by 10/17/2026"))
        assertNull(date("Lot 47/33/2026"))
    }

    @Test
    fun theDateOfAStay_isTheDeparture_markedBesideAnotherDate() {
        for (label in listOf("Check Out", "CHECK-OUT DATE:", "Checked out", "Departure:", "Depart: Fri,", "Departure Date/Time", "Exited:")) {
            for (date in listOf("10/14/2026", "Oct 14, 2026")) {
                assertEquals(label, "2026-10-14?", date("PIER HOTEL\nDate 10/12/2026\nArrival 10/12/2026 $label $date\nPrinted 10/16/2026 10:15"))
            }
            // The only day on the paper, also when it is printed twice.
            assertEquals(label, "2026-10-14", date("PIER HOTEL\n$label 10/14/2026"))
            assertEquals(label, "2026-10-14", date("CITY PARKING\nEntry 10/14/2026 09:10\n$label 10/14/2026 11:30"))
        }
        // Arrival and departure behind one label: the second date.
        for (dates in listOf(
            "Arrival/Departure: 10/12/2026 - 10/14/2026", "Check-in/Check-out: 10/12/2026 - 10/14/2026", "Arrival Date / Departure Date 10/12/26 10/14/26",
            "Arrival Time/Departure Time: 10/12/2026 - 10/14/2026",
            "Check In/Out: Oct 12, 2026 - Oct 14, 2026",
        )) {
            assertEquals(dates, "2026-10-14?", date("PIER HOTEL\n$dates\nPrinted 10/16/2026 10:15"))
        }
        // A departure that is still ahead is not the date, nor its digits in the other order.
        assertEquals("2026-09-30?", date("Paid 09/30/2026 10:15\nDepart 12/05/2026"))
        assertEquals("2026-02-10?", date("Paid 02/10/2026 10:15\nDepart 12/05/2026"))
        assertEquals("2026-02-10?", date("Paid 10/02/2026 10:15\nDepart 05/12/2026\n$dayFirst"))
        // Without such a label, or with a date that cannot be read behind it, the latest one that is not known to be another.
        val nights = "PIER HOTEL\n10/12/26 10:15 Room charge 90.00\n10/13/26 Room charge 90.00\n10/14/26 VISA 180.00"
        assertEquals("2026-10-14?", date(nights))
        assertEquals("2026-10-14?", date("$nights\nDeparture 1O/l4/26\nCard expires 10/15/26"))
        assertEquals("2026-10-14?", date("HARBOUR CARS\nPickup date Oct 12, 2026 Return date Oct 14, 2026"))
        // "Return" is the end of a rental only on the paper of one; a shop's is the last day to bring something back.
        for (row in listOf("Return date: 10/14/2026", "RETURN 10/14/2026")) {
            assertEquals(row, "2026-10-14?", date("HARBOUR CARS\nRental agreement\n10/12/2026 14:20\n$row"))
            assertEquals(row, "2026-10-12", date("CITY HARDWARE\n10/12/2026 14:20\n$row"))
            assertEquals(row, "2026-10-12", date("CITY HARDWARE\n$row\n10/12/2026 14:20"))
        }
        assertEquals("2026-10-14?", date("HARBOUR CARS\nRental agreement 10/01/2026\nPickup date 10/12/2026\nReturn date and time: 10/14/2026"))
        // Not a word that only starts like one, and not on another paper.
        assertEquals("2026-10-12", date("PIER BOOKS\nDate 10/12/2026\nDepartment 4 10/14/2026"))
        assertEquals("2026-10-12", date("PIER BOOKS\nSELF CHECKOUT 10/12/2026"))
        assertEquals("2026-10-12", date("PIER BOOKS\nDate 10/12/2026\nSelf checkout\n10/14/2026"))
    }

    @Test
    fun aDateWithDamagedMarks_isPutRight_marked() {
        for (row in listOf(
            "10 18:2026 16:40", "10/ 18,2026", "Date: 1018/2026", "10/182026", "Date.10/18/2026", "Till 4,10/18/2026", "2026-10--18", "2026/ 10/ 18", "2026 10-18",
            "Date 10/1826", "Date: 1018/26", "10/18-26 16:40", "4:40 PM 10/1826", "16:40 1018 2026", "DATE 10.18.\"26", "10/18-2026",
        )) {
            assertEquals(row, "2026-10-18?", date("KIOSK\n$row"))
        }
        // A 1 read as a bracket.
        for (row in listOf("Date: 1)--08-2026", "Date: 1]-08-2026")) assertEquals(row, "2026-11-08?", date("KIOSK\n$row"))
        assertEquals(listOf("2026-10-08", "2026-08-10"), readPaper("KIOSK\n10/082026").dates.map { it.value })
        assertEquals("2026-08-10?", date("KIOSK\n10/082026\n$dayFirst"))
        // Behind a date that is printed as one, but not behind a day to return it by.
        assertEquals("2026-10-17", date("KIOSK\n10 08:2026 16:40\n10/17/2026"))
        assertEquals(listOf("2026-10-17", "2026-10-08", "2026-08-10"), readPaper("KIOSK\n10 08:2026 16:40\n10/17/2026").dates.map { it.value })
        assertEquals("2026-10-18?", date("KIOSK\nReturn by 11/25/2026\nDate: 1018/2026"))
        // Other numbers: without a mark, a season, a month, an amount, a phone number, a time, no time or "Date" beside it.
        for (row in listOf(
            "Ref 10182026", "Season 2025-2026", "10/2026 16:40", "10:18 PM 1018.26", "Tel 10-1826 16:40", "16:40 10:18:26", "Ref 1018/26", "Ref 18-2026 10-7",
            "11:20 Store 0412/21", "16:40 Table 12/1024", "Trans 1018 2026", "Table 4 12 2026", "Lane 2026 10:18 AM", "Ref 77-10/18-2026-4",
        )) {
            assertNull(row, date("KIOSK\n$row"))
        }
    }

    @Test
    fun aLetterForADigit_orAWrongLetterInTheMonth_givesTheDate_marked() {
        for (row in listOf("l0/l7/2O26", "10/17/2O26", "Date 1O/17/26", "Ocr 17, 2026", "Oct l7, 2026", "17 Ocr 2026")) {
            assertEquals(row, "2026-10-17?", date("KIOSK\n$row"))
        }
        // Not when it can be two months, and not beside a date that is printed as one.
        assertNull(date("KIOSK\nJux 17, 2026"))
        assertEquals("2026-10-17", date("KIOSK\nDate l0/l4/2O26\n10/17/2026"))
    }

    @Test
    fun ofAStay_theDayOfTheLastPayment_comesBeforeTheDeparture() {
        val stay = "PIER HOTEL\nRoom 12\nArrival 10/12/2026\nDeparture 10/17/2026"
        for ((rows, day) in mapOf(
            "10/14/2026 VI VISA (4477) (90.00)" to "2026-10-14?", "2026-10-14 Visa -90.00" to "2026-10-14?", "14Oct26 Cash 90.00" to "2026-10-14?",
            // The last one; also one whose amount could not be read.
            "10/11/2026 VISA 20.00\n10/14/2026 MASTERCARD 70.00" to "2026-10-14?", "10/11/2026 VISA 20.00\n10/14/2026 AMERICAN EXPRESS" to "2026-10-14?",
            "10/19/2026 AMEX 90.00" to "2026-10-19?",
            // Paid at the departure, but the arrival is another day.
            "10/17/2026 VISA 90.00" to "2026-10-17?",
            // No payments: a charge, something put right, the card's expiry, a day after the scan.
            "10/14/2026 VS Room No Show 90.00" to "2026-10-17?", "10/14/2026 VISA correction 90.00" to "2026-10-17?", "10/14/2026 VISA Refund -90.00" to "2026-10-17?",
            "VISA Exp 10/14/2026" to "2026-10-17?", "VISA expires 10/14/2026" to "2026-10-17?", "12/14/2026 VISA 90.00" to "2026-10-17?",
        )) {
            assertEquals(rows, day, date("$stay\n$rows"))
        }
        assertEquals("2026-10-14?", date("HARBOUR CARS\nPick up date 10/12/2026\nReturn date 10/17/2026\n10/14/2026 VISA 90.00"))
        assertEquals("2026-10-17", date("PIER GARAGE\nExit 10/17/2026\n10/17/2026 VISA 9.00"))
        // Not on the paper of a shop.
        assertEquals("2026-10-17", date("KIOSK\nDate 10/17/2026 16:40\nTea 5.00\n10/14/2026 VISA 5.00"))
    }

    @Test
    fun aQuoteBeforeTheYear_andAnArrivalOrDeliveryLater() {
        assertEquals("2013-12-21", date("Dec.21\"13"))
        assertEquals("2013-12-21", date("21 Dec\"13"))
        for (label in listOf("Arrival", "Check-in", "Pick-up", "Pickup date", "Delivery", "Delivered on")) {
            assertEquals(label, "2026-10-17", readPaper("$label 10/20/2026 15:00\n10/17/2026").date)
        }
        // "CHECK IN" is no part of another word.
        for (label in listOf("CHECKING", "Checking account", "CHECK INV")) {
            assertEquals(label, "2026-10-17", date("$label 10/17/2026\nPosted 10/11/2026")?.removeSuffix("?"))
        }
    }

    @Test
    fun aDateBehindBy_isLater_onlyWhenSomethingMustBeDoneByThen() {
        for (label in listOf("Served by Anna", "Served by Christopher B", "Sold by", "Printed by", "Issued by", "Prepared by", "Paid by card")) {
            assertEquals(label, "2026-10-17", date("$label 10/17/26 14:33"))
        }
        for (label in listOf("Return by", "Pay by", "Use by", "Sell by", "Redeem by", "Exchange by", "Complete the survey by")) {
            assertEquals(label, "2026-10-17", date("$label 10/20/26\n10/17/26"))
            assertEquals(label, "2026-10-17?", date("$label 10/17/26"))
        }
    }

    @Test
    fun aDateWithTheMonthsNameAtTheTop_comesBeforeALaterNumericOneWithATime() {
        assertEquals("2026-10-17", date("Ride October 17, 2026\nTotal $18.40\nThanks for riding\nVisa 10/18/26 6:16 AM"))
        assertEquals("2026-10-17", date("Ride\nTotal $18.40\nOct 17, 2026\nVisa 10/18/26 6:16 AM"))
        // Not further down, nor as numbers, nor a due date.
        assertEquals("2026-10-18", date("Ride\nTotal $18.40\nThanks for riding\nOct 17, 2026\nVisa 10/18/26 6:16 AM"))
        assertEquals("2026-10-18", date("Ride 10/17/2026\nTotal $18.40\nVisa 10/18/26 6:16 AM"))
        assertEquals("2026-10-18", date("Due October 27, 2026\nTotal $18.40\nVisa 10/18/26 6:16 AM"))
    }

    @Test
    fun aSignOfADayFirstCountry_marksAnAmbiguousDate() {
        for (sign in listOf("VAT 1.20", "ABN 12 345 678 901", "Paid in GBP", "EUR", "AUD", "£", "€")) {
            assertEquals(sign, "2026-11-03?", date("11/03/2026\n$sign\nTOTAL 5.00"))
            assertEquals(sign, "2026-10-25", date("10/25/2026\n$sign\nTOTAL 5.00"))
        }
        for (other in listOf("GST 0.25", "HST 0.65", "Total $5.00", "PRIVATE CLUB")) {
            assertEquals(other, "2026-11-03", date("11/03/2026\n$other\nTOTAL 5.00"))
        }
    }
}
