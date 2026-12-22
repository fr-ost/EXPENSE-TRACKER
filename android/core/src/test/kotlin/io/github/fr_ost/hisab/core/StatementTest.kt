package io.github.fr_ost.hisab.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A report's statement: from the opening to the closing balance, every line of it counted by hand. */
class StatementTest {
    private fun Statement.check(): Statement {
        assertEquals(closing, opening + changes.sumOf { it.amount })
        return this
    }

    private fun Fixture.statement(period: ReportPeriod, today: String = Fixture.TODAY): Statement {
        val analytics = Analytics(data)
        return Report.build(analytics, period, analytics.currencies().conversion, today).statement.check()
    }

    private fun Fixture.rate(currency: String, rate: String) {
        data = data.withRecords(listOf(Edits.setRate(data, currency, rate)))
    }

    @Test
    fun everyKindOfChangeHasItsLine() {
        val f = Fixture()
        val cash = f.account("Cash", tk("10000"))
        val dollars = f.account("Dollar account", tk("100"), currency = "USD")
        val card = f.account("Card", -tk("5000"), type = AccountType.CARD)
        val euros = f.account("Euro account", tk("200"), currency = "EUR")
        f.account("Savings", tk("20000"), openingDate = "2026-09-15")
        f.rate("USD", "120")
        f.income(cash, tk("50000"), "2026-09-01")
        f.expense(cash, tk("2000"), "2026-09-02")
        f.expense(dollars, tk("10"), "2026-09-03")
        f.transfer(cash, card, tk("3000"), "2026-09-04", countAsExpense = true)
        f.transfer(cash, dollars, tk("2440"), "2026-09-05", toAmount = tk("20"))
        f.expense(cash, tk("500"), "2026-09-06", affectsBalance = false)
        f.update(cash, tk("52000"), "2026-09-20")
        f.income(euros, tk("50"), "2026-09-07")
        f.expense(euros, tk("5"), "2026-09-08")

        val september = f.statement(ReportPeriod.Month("2026-09"))
        assertEquals(tk("17000"), september.opening)
        assertEquals(
            listOf(
                Statement.Kind.NEW_ACCOUNTS to tk("20000"),
                Statement.Kind.INCOME to tk("50000"),
                Statement.Kind.SPENDING to -tk("6700"),
                Statement.Kind.STAYED to tk("3000"),
                Statement.Kind.OUTSIDE to tk("500"),
                Statement.Kind.CORRECTIONS to -tk("560"),
                Statement.Kind.EXCHANGE to -tk("40"),
            ),
            september.changes.map { it.kind to it.amount },
        )
        assertEquals(tk("83200"), september.closing)
        assertEquals(listOf(Statement.LeftOut("EUR", tk("50"), tk("5"), tk("245"))), september.leftOut)

        // The months around it carry on from there.
        assertEquals(september.opening, f.statement(ReportPeriod.Month("2026-08")).closing)
        assertEquals(september.closing, f.statement(ReportPeriod.Month("2026-10"), today = "2026-10-05").opening)
        // A year is its months: what was there when the first accounts were added is new in it.
        val year = f.statement(ReportPeriod.Year(2026))
        assertEquals(0L, year.opening)
        assertEquals(tk("37000"), year.amount(Statement.Kind.NEW_ACCOUNTS))
        assertEquals(september.closing, year.closing)
    }

    @Test
    fun transfersWithAnAccountThatIsNotCountedAreSaid() {
        val f = Fixture()
        val dollars = f.account("Dollar account", tk("100"), currency = "USD")
        val euros = f.account("Euro account", tk("200"), currency = "EUR")
        f.rate("USD", "120")
        f.transfer(euros, dollars, tk("50"), "2026-09-05", toAmount = tk("55"))
        f.transfer(dollars, euros, tk("11"), "2026-09-06", toAmount = tk("10"))
        val september = f.statement(ReportPeriod.Month("2026-09"))
        assertEquals(tk("5280"), september.amount(Statement.Kind.NOT_COUNTED))
        assertEquals(0L, september.amount(Statement.Kind.EXCHANGE))
        assertEquals(tk("17280"), september.closing)
        assertEquals(listOf(Statement.LeftOut("EUR", 0, 0, tk("160"))), september.leftOut)
    }

    @Test
    fun entriesFromBeforeTheOpeningBalanceDontBreakIt() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"), openingDate = "2026-09-10")
        f.expense(cash, tk("300"), "2026-08-15")
        f.expense(cash, tk("50"), "2026-09-05")
        f.expense(cash, tk("100"), "2026-09-12")
        val august = f.statement(ReportPeriod.Month("2026-08"))
        // Nothing of the account is older than August's entry, so it is new then, with what it must have held.
        assertEquals(0L, august.opening)
        assertEquals(tk("1350"), august.amount(Statement.Kind.NEW_ACCOUNTS))
        assertEquals(tk("1050"), august.closing)
        val september = f.statement(ReportPeriod.Month("2026-09"))
        assertEquals(tk("1050"), september.opening)
        assertEquals(tk("900"), september.closing)
        assertEquals(listOf(Statement.Kind.INCOME, Statement.Kind.SPENDING), september.changes.map { it.kind })
    }

    @Test
    fun theDemoLedgerAddsUpInEveryMonthAndYear() {
        for (today in listOf("2026-12-22", "2026-03-01", "2025-02-28")) {
            val demo = Demo.ledger(today, 1_790_000_000_000)
            val ledger = Ledger(demo)
            val analytics = Analytics(demo, ledger)
            val fx = analytics.currencies().conversion
            fun held(date: String) = BalanceTotals.of(demo.accounts.map { AccountSummary(it, ledger.balance(it.id, date), 0, 0, 0, 0, null, 0, null) }, fx).total
            val month = Dates.monthOf(today)
            val periods = (0..12L).map { ReportPeriod.Month(Dates.shiftMonth(month, -it)) } + (0..1).map { ReportPeriod.Year(month.take(4).toInt() - it) }
            var corrected = 0L
            for (period in periods) {
                val report = Report.build(analytics, period, fx, today)
                val s = report.statement.check()
                assertEquals(held(period.to), s.closing, period.key)
                assertEquals(held(Dates.addDays(period.from, -1)), s.opening + s.amount(Statement.Kind.NEW_ACCOUNTS), period.key)
                assertEquals(report.summary.income, s.amount(Statement.Kind.INCOME))
                assertEquals(-report.summary.expenses, s.amount(Statement.Kind.SPENDING))
                assertEquals(report.summary.adjustments, s.amount(Statement.Kind.CORRECTIONS))
                corrected += abs(s.amount(Statement.Kind.CORRECTIONS))
                // What changing dollars gave more or less than the rate says, and nothing else but a little rounding.
                val changed = demo.transactions.filter { it.toAmount != null && it.date in period.from..period.to }.sumOf { it.toAmount!! - fx.convert(it.amount, "USD")!! }
                assertTrue(abs(s.amount(Statement.Kind.EXCHANGE) - changed) <= 20, "${period.key}: ${s.amount(Statement.Kind.EXCHANGE)} and $changed")
                assertTrue(s.leftOut.isEmpty())
                assertEquals(
                    report.statement.closing,
                    BalanceTotals.of(report.accounts.map { AccountSummary(it.account, it.closing, 0, 0, 0, 0, null, 0, null) }, fx).total,
                )
            }
            assertTrue(corrected > 0)
        }
    }

    @Test
    fun aPeriodWithOnlyUncountedEntriesIsNotEmpty() {
        val f = Fixture()
        val euros = f.account("Euro account", tk("200"), currency = "EUR")
        f.expense(euros, tk("5"), "2026-09-08")
        val analytics = Analytics(f.data)
        val fx = analytics.currencies().conversion
        val report = Report.build(analytics, ReportPeriod.Month("2026-09"), fx, Fixture.TODAY)
        assertFalse(report.isEmpty)
        assertEquals(1, report.count)
        assertEquals(0L, report.summary.expenses)
        assertEquals(listOf(Statement.LeftOut("EUR", 0, tk("5"), tk("195"))), report.statement.leftOut)
        assertTrue(Report.build(analytics, ReportPeriod.Month("2026-08"), fx, Fixture.TODAY).isEmpty)
    }

    @Test
    fun theMonthsOfThisYearAddUpWithEntriesDatedAhead() {
        val f = Fixture()
        val cash = f.account("Cash", tk("10000"))
        f.expense(cash, tk("100"), "2026-02-10")
        f.expense(cash, tk("700"), "2026-11-05")
        val analytics = Analytics(f.data)
        val year = Report.build(analytics, ReportPeriod.Year(2026), analytics.currencies().conversion, Fixture.TODAY)
        assertEquals("2026-11", year.months.last().month)
        assertEquals(year.summary.expenses, year.months.sumOf { it.expenses })
        f.data = f.data.copy(transactions = f.data.transactions.dropLast(1))
        assertEquals("2026-09", Report.build(Analytics(f.data), ReportPeriod.Year(2026), Conversion.only("BDT"), Fixture.TODAY).months.last().month)
    }
}
