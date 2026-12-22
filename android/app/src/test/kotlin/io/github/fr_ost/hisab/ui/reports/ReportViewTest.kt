package io.github.fr_ost.hisab.ui.reports

import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntryTotals
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Statement
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.Screen
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a report says beyond its figures, and that each figure's link shows exactly what it is made of. */
class ReportViewTest {
    private val today = "2026-09-20"

    private fun view(data: LedgerData, period: ReportPeriod, on: String = today) = ReportView.of(Book(data, on), period)
    private fun month(key: String) = ReportPeriod.Month(key)

    // ---- Figures and what they are made of ---------------------------------------

    @Test
    fun aFiguresLinkShowsWhatItIsMadeOf() {
        for (data in listOf(Demo.ledger(today, 1_790_000_000_000), crowdedLedger(today))) {
            val book = Book(data, today)
            fun Screen.totals(): EntryTotals = book.entries.totals(book.entries.select((this as Screen.Activity).filter, book.fx), book.fx)
            for (period in listOf(month("2026-09"), month("2026-08"), month("2025-12"), ReportPeriod.Year(2026), ReportPeriod.Year(2025))) {
                val view = ReportView.of(book, period)
                val s = view.report.summary
                assertEquals(period.key, s.income, view.entries { copy(kind = EntryKind.INCOME) }.totals().income)
                assertEquals(period.key, s.expenses, view.entries { copy(kind = EntryKind.SPENDING) }.totals().spending)
                assertEquals(period.key, s.transfers, view.entries { copy(kind = EntryKind.TRANSFER) }.totals().transfers)
                assertEquals(period.key, s.transferExpenses, view.entries { copy(countedTransfers = true) }.totals().spending)
                assertEquals(period.key, view.report.count, view.entries().totals().count)
                for (line in view.spending.filter { it.category != null }) {
                    val listed = view.entries { copy(kind = EntryKind.SPENDING, categoryId = line.category?.id) }.totals()
                    assertEquals(line.category?.name, line.total to line.count, listed.spending to listed.count)
                }
                for (part in view.scopes) {
                    val listed = view.entries { copy(kind = EntryKind.SPENDING, scope = part.scope) }.totals()
                    assertEquals(part.scope.name, part.total to part.count, listed.spending to listed.count)
                    for (top in part.top) assertEquals(top.total, view.entries { copy(kind = EntryKind.SPENDING, scope = part.scope, categoryId = top.category.id) }.totals().spending)
                }
                view.highestDay?.let { day ->
                    val listed = view.entries { copy(kind = EntryKind.SPENDING, from = day.date, to = day.date) }.totals()
                    assertEquals(day.spent to day.count, listed.spending to listed.count)
                }
            }
        }
    }

    @Test
    fun theListsAddUpToTheTotals() {
        for (data in listOf(Demo.ledger(today, 1_790_000_000_000), crowdedLedger(today))) {
            for (period in listOf(month("2026-09"), month("2026-08"), ReportPeriod.Year(2026))) {
                val view = view(data, period)
                val report = view.report
                assertEquals(report.summary.expenses, view.spending.sumOf { it.total })
                assertEquals(report.summary.income, view.income.sumOf { it.total })
                assertEquals(report.summary.expenses, view.scopes.sumOf { it.total })
                view.scopes.forEach { part -> assertEquals(part.total, part.top.sumOf { it.total } + part.others) }
                assertEquals(report.statement.closing, report.statement.opening + report.statement.changes.sumOf { it.amount })
                assertEquals(report.summary.netSavings, report.statement.amount(Statement.Kind.INCOME) + report.statement.amount(Statement.Kind.SPENDING))
            }
        }
    }

    @Test
    fun whatHasNoCategoryIsALineOfItsOwn() {
        val data = LedgerMaker(today).run {
            val cash = account("Cash", 1000_00)
            val food = category("Food")
            add(EntryType.EXPENSE, 300_00, "2026-09-02", cash, food)
            add(EntryType.EXPENSE, 100_00, "2026-09-03", cash)
            add(EntryType.INCOME, 50_00, "2026-09-04", cash)
            ledger()
        }
        val view = view(data, month("2026-09"))
        assertEquals(listOf("Food" to 300_00L, null to 100_00L), view.spending.map { it.category?.name to it.total })
        assertEquals(listOf(75.0, 25.0), view.spending.map { it.share })
        assertEquals(listOf(null to 1), view.income.map { it.category?.name to it.count })
    }

    // ---- What stands out --------------------------------------------------------

    @Test
    fun theHighestDayAndTheLargestExpense() {
        val data = LedgerMaker(today).run {
            val cash = account("Cash", 1000_00)
            val dollars = account("Dollars", 1000_00, "USD")
            rate("USD", "120")
            val food = category("Food")
            add(EntryType.EXPENSE, 700_00, "2026-09-02", cash, food, description = "Two on one day")
            add(EntryType.EXPENSE, 600_00, "2026-09-02", cash, food)
            add(EntryType.EXPENSE, 10_00, "2026-09-03", dollars, food, description = "Ten dollars")
            ledger()
        }
        val view = view(data, month("2026-09"))
        assertEquals(ReportView.Day("2026-09-02", 1300_00, 2), view.highestDay)
        assertEquals("Ten dollars" to 1200_00L, view.largest?.let { it.entry.description to it.worth })
    }

    @Test
    fun anAverageIsOverTheDaysThatHaveBeen() {
        val data = LedgerMaker(today).run {
            val cash = account("Cash", 1000_00)
            add(EntryType.EXPENSE, 900_00, "2026-08-22", cash)
            add(EntryType.EXPENSE, 400_00, "2026-09-05", cash)
            add(EntryType.EXPENSE, 9_000_00, "2026-09-30", cash, description = "Rent, dated ahead")
            ledger()
        }
        // Twenty days of September so far; what is dated ahead is in the figures, not in the average.
        val september = view(data, month("2026-09"))
        assertEquals(9_400_00L, september.report.summary.expenses)
        assertEquals(20_00L to 19, september.dailyAverage to september.quietDays)
        assertEquals(1, september.ahead)
        // The ledger began on 22 August: ten days of it.
        val august = view(data, month("2026-08"))
        assertEquals(90_00L to 9, august.dailyAverage to august.quietDays)
        // Of the year, August is the only month that is over.
        val year = view(data, ReportPeriod.Year(2026))
        assertEquals(900_00L to listOf("2026-08"), year.monthlyAverage to year.monthsOver)
    }

    @Test
    fun anEmptyPeriodKnowsWhereTheLatestEntriesAre() {
        val data = LedgerMaker(today).run {
            val cash = account("Cash", 1000_00)
            add(EntryType.EXPENSE, 900_00, "2026-03-12", cash)
            add(EntryType.EXPENSE, 100_00, "2026-11-12", cash)
            ledger()
        }
        val view = view(data, month("2026-06"))
        assertTrue(view.report.isEmpty)
        assertEquals("2026-03", view.latestMonth)
        assertNull(view(LedgerData(), month("2026-06")).latestMonth)
    }

    // ---- Compared with before ----------------------------------------------------

    /** A day in a name has a space that no line breaks at. */
    private fun span(period: ReportPeriod, until: String) = Before.Span.of(period, until).run { listOf(from, to, name, without).map { it.replace('\u00A0', ' ') } }

    @Test
    fun aPeriodThatIsntOverIsComparedWithTheSameDays() {
        assertEquals(listOf("2026-08-01", "2026-08-31", "Aug", "in Aug"), span(month("2026-09"), "2026-09-30"))
        assertEquals(listOf("2026-08-01", "2026-08-20", "1–20 Aug", "by 20 Aug"), span(month("2026-09"), "2026-09-20"))
        assertEquals(listOf("2026-08-01", "2026-08-01", "1 Aug", "on 1 Aug"), span(month("2026-09"), "2026-09-01"))
        assertEquals(listOf("2025-12-01", "2025-12-05", "1–5 Dec", "by 5 Dec"), span(month("2026-01"), "2026-01-05"))
        // February has no 30th: by then March has run as long as all of it.
        assertEquals(listOf("2026-02-01", "2026-02-28", "Feb", "in Feb"), span(month("2026-03"), "2026-03-30"))
        assertEquals(listOf("2025-01-01", "2025-12-31", "2025", "in 2025"), span(ReportPeriod.Year(2026), "2026-12-31"))
        assertEquals(listOf("2025-01-01", "2025-09-20", "2025 to 20 Sep", "by 20 Sep 2025"), span(ReportPeriod.Year(2026), "2026-09-20"))
        assertEquals(listOf("2027-01-01", "2027-02-28", "2027 to 28 Feb", "by 28 Feb 2027"), span(ReportPeriod.Year(2028), "2028-02-29"))
    }

    @Test
    fun onlyWhatTheLedgerKnowsIsCompared() {
        fun ledger(began: String) = LedgerMaker(today).run {
            val cash = account("Cash", 1000_00)
            val food = category("Food")
            add(EntryType.EXPENSE, 100_00, began, cash, food)
            add(EntryType.EXPENSE, 100_00, "2026-08-19", cash, food)
            add(EntryType.EXPENSE, 300_00, "2026-09-19", cash, food)
            ledger()
        }
        assertEquals(Change.Moved(true, "50%", "vs 1–20\u00A0Aug"), view(ledger("2026-08-01"), month("2026-09")).spending.single().change)
        // It began on the 15th: half of August says nothing about September.
        assertNull(view(ledger("2026-08-15"), month("2026-09")).before)
        assertNull(view(ledger("2026-08-01"), ReportPeriod.Year(2026)).before)
        // The month before the ledger began, and one with nothing in it at all.
        assertNull(view(ledger("2026-08-01"), month("2026-08")).before)
        assertNull(view(ledger("2025-08-01"), month("2025-10")).before)
        assertNotNull(view(ledger("2025-08-01"), month("2025-09")).before)
    }

    @Test
    fun changesInWords() {
        val before = view(crowdedLedger(today), month("2026-08")).before!!
        fun of(now: Long, then: Long) = Change.of(now, then, before)
        assertEquals(Change.Moved(true, "12.5%", "vs Jul"), of(1125, 1000))
        assertEquals(Change.Moved(false, "50%", "vs Jul"), of(500, 1000))
        assertEquals(Change.Moved(true, "150%", "vs Jul"), of(2500, 1000))
        // Out of the red is up.
        assertEquals(Change.Moved(true, "300%", "vs Jul"), of(2000, -1000))
        assertEquals(Change.Said("Same as Jul", "Same"), of(1000, 1000))
        assertEquals(Change.Said("Same as Jul", "Same"), of(1_000_000, 1_000_001))
        assertEquals(Change.Said("Nothing in Jul", "Nothing then"), of(1000, 0))
        assertEquals(Change.Moved(false, "4.5 pts", "vs Jul"), Change.ofRate(30.0, 34.5, before))
        assertNull(Change.ofRate(null, 34.5, before))
    }

    @Test
    fun whatIsNoLongerThereIsLeftOutQuietly() {
        // Records can point to an account or a category that isn't in the ledger (a damaged file).
        val data = LedgerMaker(today).run {
            val cash = account("Cash", 1000_00)
            add(EntryType.EXPENSE, 100_00, "2026-09-02", "gone", "gone")
            add(EntryType.EXPENSE, 200_00, "2026-09-03", cash, "gone")
            add(EntryType.INCOME, 300_00, "2026-09-03", cash, category("Salary", CategoryKind.INCOME))
            ledger()
        }
        val view = view(data, month("2026-09"))
        assertEquals(200_00L, view.report.summary.expenses)
        assertEquals(200_00L, view.spending.sumOf { it.total })
    }

    // ---- Fast enough --------------------------------------------------------------

    @Test
    fun twelveMonthsOfALongLedgerAreFast() {
        val book = Book(longLedger(today), today).prepare()
        ReportView.of(book, month("2026-09"))
        val time = measureTimeMillis { repeat(12) { back -> ReportView.of(book, month(Dates.shiftMonth("2026-08", -back.toLong()))) } }
        val year = measureTimeMillis { ReportView.of(book, ReportPeriod.Year(2025)) }
        println("Twelve months of 20,000 transactions: $time ms; a year: $year ms")
        assertTrue("$time ms", time < 6_000)
    }

    @Test
    fun aFilterCoversThePeriod() {
        val filter = (view(crowdedLedger(today), month("2026-08")).entries() as Screen.Activity).filter
        assertEquals(EntryFilter().inMonth("2026-08"), filter)
    }
}
