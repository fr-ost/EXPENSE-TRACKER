package io.github.fr_ost.hisab.core

import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsParser
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Typing amounts, and dates and numbers in words: the website's rules, in any phone language. */
class WordsAndTypingTest {
    @Test
    fun keepsWhatAnAmountCanBeOfWhatWasTyped() {
        // The website's own cases (tests/unit/money-dates.test.ts).
        assertEquals("1200.55", Money.typed("1,200.555"))
        assertEquals("12", Money.typed("00012"))
        assertEquals("0.5", Money.typed(".5"))
        assertEquals("1.23", Money.typed("1.2.3"))
        assertEquals("", Money.typed("abc"))
        assertEquals("12.", Money.typed("12."))
        assertEquals("1250.50", Money.typed("১,২৫০.৫০"))
        assertEquals("1250.50", Money.typed("৳1,250.50"))
        assertEquals("0", Money.typed("0"))
        assertEquals("0.", Money.typed("0."))
        assertEquals("123456789012", Money.typed("1234567890123"))
        assertEquals("-500", Money.typed("-500", signed = true))
        assertEquals("-500", Money.typed("−500", signed = true))
        assertEquals("500", Money.typed("-500"))
        assertEquals("-", Money.typed("-", signed = true))
        assertEquals("12,34,567.5", Money.grouped("1234567.5", NumberFormat.SOUTH_ASIAN))
        assertEquals("1,234,567.", Money.grouped("1234567.", NumberFormat.INTERNATIONAL))
        assertEquals("−12,000", Money.grouped("-12000", NumberFormat.SOUTH_ASIAN))
        // Every way through typing an amount reads as one.
        var field = ""
        for (key in "5543.51") {
            field = Money.typed(field + key)
            assertTrue(Money.parseInput(field) != null, field)
        }
        assertEquals(tk("5543.51"), Money.parseInput(field))
    }

    @Test
    fun shortNumbersForCharts() {
        // Not the website's "1.3L": a balance that hardly moves has a line at 1.25L and the next at 1.3L.
        assertEquals("1.25L", Money.short(tk("125000")))
        assertEquals("1.2Cr", Money.short(tk("12000000")))
        assertEquals("1.5M", Money.short(tk("1500000"), NumberFormat.INTERNATIONAL))
        assertEquals("20K", Money.short(tk("20000")))
        assertEquals("−12.5K", Money.short(tk("12500") * -1))
        assertEquals("949.6", Money.short(tk("949.60")))
        assertEquals("2.5", Money.short(tk("2.50")))
        assertEquals("1.06M", Money.short(tk("1060000"), NumberFormat.INTERNATIONAL))
        assertEquals("0", Money.short(0))
        assertEquals("56.3%", Money.percent(56.31))
        assertEquals("40%", Money.percent(40.0))
        assertEquals("−12.5%", Money.percent(-12.5))
        assertEquals("0%", Money.percent(-0.01))
    }

    @Test
    fun saysDaysTheWayPeopleDo() {
        val today = "2026-09-28"
        assertEquals("Today", Words.day(today, today))
        assertEquals("Yesterday", Words.day("2026-09-27", today))
        assertEquals("Tomorrow", Words.day("2026-09-29", today))
        assertEquals("Fri, 25 Sep", Words.day("2026-09-25", today))
        assertEquals("28 Sep 2025", Words.day("2025-09-28", today))
        assertEquals("nonsense", Words.day("nonsense", today))
        assertEquals("on 22 Sep", Words.within("2026-09-22", today))
        assertEquals("Monday, 28 September 2026", Words.long(today))
        assertEquals("September 2026", Words.month("2026-09"))
        assertEquals("Sep", Words.monthName("2026-09"))
        assertEquals("2:05 pm", Words.time("14:05"))
        assertEquals("12:30 am", Words.time("00:30"))
        assertEquals("Monthly on the 3rd", Words.schedule(Frequency.MONTHLY, "2026-01-03"))
        assertEquals("Monthly on the 31st (or the month's last day)", Words.schedule(Frequency.MONTHLY, "2026-01-31"))
        assertEquals("Monthly on the 11th", Words.schedule(Frequency.MONTHLY, "2026-01-11"))
        assertEquals("Weekly on Monday", Words.schedule(Frequency.WEEKLY, today))
        assertEquals("Yearly on 3 June", Words.schedule(Frequency.YEARLY, "2026-06-03"))
        assertEquals("1 entry", Words.count(1, "entry", "entries"))
    }

    @Test
    fun aPhoneSetToBanglaWritesTheSameDates() {
        val before = Locale.getDefault()
        try {
            for (language in listOf("bn-BD", "ar-EG", "fa-IR", "tr-TR", "ne-NP", "my-MM")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                assertEquals("2026-09-05", Dates.of(2026, 9, 5), language)
                assertEquals("04:07", Dates.time(4, 7), language)
                assertTrue(Dates.isTime(Dates.now()), language)
                assertTrue(Dates.isTimeWithSeconds(Dates.now(seconds = true)), language)
                assertTrue(Dates.isValid(Dates.today()), language)
                val (date, time) = Dates.local(1_790_000_000_000)
                assertTrue(Dates.isValid(date) && Dates.isTime(time), language)
                assertEquals("Mon, 28 Sep", Words.day("2026-09-28", "2026-09-01"), language)
                assertEquals("৳1,23,456.50", Money.format(tk("123456.50")), language)
                assertEquals("56.3%", Money.percent(56.31), language)
                val read = SmsParser.parse(
                    "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00. TrxID BIT9CD5E6F at 28/09/2026 10:05",
                    "2026-09-28",
                    ReceivedAt("2026-09-28", "10:06"),
                )
                assertEquals("2026-09-28" to "10:05", read.date to read.time, language)
                assertEquals("HIGH", read.confidence.name, language)
                val demo = Demo.ledger("2026-09-28", 1_790_000_000_000)
                assertTrue(demo.transactions.all { Dates.isValid(it.date) && (it.time == null || Dates.isTime(it.time)) }, language)
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun addsUpInTheAmountField() {
        assertEquals(tk("1900"), Calc.evaluate("1200 + 350 × 2"))
        assertEquals(tk("1550"), Calc.evaluate("1200+350"))
        assertEquals(tk("1200"), Calc.evaluate("1200+"))
        assertEquals(tk("33.33"), Calc.evaluate("100÷3"))
        assertEquals(tk("250"), Calc.evaluate("1000 − 500 − 250"))
        assertEquals(tk("0.50"), Calc.evaluate(".5"))
        assertEquals(-tk("50"), Calc.evaluate("100-150"))
        assertNull(Calc.evaluate(""))
        assertNull(Calc.evaluate("5÷0"))
        assertNull(Calc.evaluate("5++5"))
        assertNull(Calc.evaluate("1 2"))
    }

    @Test
    fun knowsWhenAKnownBalanceAlreadyIncludesAnEntry() {
        val today = "2026-09-28"
        val account = Account("a", "Cash", AccountType.CASH, "BDT", 0, "2026-09-01", createdAt = 1)
        fun update(date: String, time: String?, logged: String? = null) = Checkpoint("c", "a", date, time, logged, 0, createdAt = 2)
        val opening = KnownBalance.latest(account, null)
        assertEquals(KnownBalance("2026-09-01", "00:00", opening = true), opening)
        assertTrue(opening.includes("2026-08-31", null, today))
        assertFalse(opening.includes("2026-09-01", null, today))
        assertFalse(opening.includes("2026-09-01", "00:00", today))
        // An update from before the opening balance isn't the latest one.
        assertTrue(KnownBalance.latest(account, update("2026-08-01", null)).opening)

        val now = KnownBalance.latest(account, update(today, "14:05"))
        assertTrue(now.includes(today, "09:30", today))
        assertTrue(now.includes(today, "14:05", today))
        assertFalse(now.includes(today, "14:06", today))
        assertFalse(now.includes(today, null, today))
        assertTrue(now.includes("2026-09-27", null, today))
        // Entered as "now": it holds from the moment it was entered.
        assertTrue(KnownBalance.latest(account, update(today, null, "15:30:12")).includes(today, "12:00", today))
        // What was recorded later in that very minute came after it, as in the ledger.
        assertFalse(KnownBalance.latest(account, update(today, null, "15:30:12")).includes(today, "15:30:40", today))
        assertTrue(KnownBalance.latest(account, update(today, null, "15:30:12")).includes(today, "15:30:05", today))
        assertTrue(KnownBalance.latest(account, update(today, null, "15:30:12")).includes(today, "15:30", today))

        val endOfDay = KnownBalance.latest(account, update("2026-09-20", null))
        assertTrue(endOfDay.includes("2026-09-20", null, today))
        assertTrue(endOfDay.includes("2026-09-20", "23:59", today))
        assertFalse(endOfDay.includes("2026-09-21", "00:01", today))
    }
}
