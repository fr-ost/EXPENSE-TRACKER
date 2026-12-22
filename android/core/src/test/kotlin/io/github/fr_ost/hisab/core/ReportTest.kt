package io.github.fr_ost.hisab.core

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reports, budgets, account histories and the Excel file. */
class ReportTest {
    private val today = "2026-12-22"
    private val demo = Demo.ledger(today, 1_790_000_000_000)
    private val analytics = Analytics(demo)
    private val fx = analytics.currencies().conversion

    @Test
    fun aYearAddsUpToItsMonthsAndItsParts() {
        val year = Report.build(analytics, ReportPeriod.Year(2026), fx, today)
        assertEquals("2026 (year to date)", year.label)
        assertEquals(12, year.months.size)
        assertEquals(year.summary.income, year.months.sumOf { it.income })
        assertEquals(year.summary.expenses, year.months.sumOf { it.expenses })
        assertEquals(year.summary.expenses, year.scopes.sumOf { it.total })
        assertEquals(year.summary.expenses, year.categories.sumOf { it.total })
        assertEquals(year.summary.income, year.incomeCategories.sumOf { it.total })
        assertEquals(year.months.maxOf { it.expenses }, year.highestMonth?.expenses)
        for (scope in ExpenseScope.entries) assertEquals(year.scopes.first { it.scope == scope }.total, year.scopeCategories.getValue(scope).sumOf { it.total })
        val ledger = Ledger(demo)
        for (activity in year.accounts) {
            assertEquals(ledger.balance(activity.account.id, "2026-12-31"), activity.closing)
            assertEquals(activity.closing, activity.opening + activity.inflow - activity.outflow + activity.corrections)
        }
    }

    @Test
    fun aMonthHasItsDaysAndMatchesThePeriodSummary() {
        val month = Report.build(analytics, ReportPeriod.Month("2026-11"), fx, today)
        assertEquals("November 2026", month.label)
        assertEquals(30, month.daily.size)
        assertEquals(month.summary.expenses, month.daily.sumOf { it.second })
        assertEquals(month.summary.expenses, month.daily.cumulative().last().second)
        assertTrue(month.months.isEmpty())
        assertNull(month.highestMonth)
        assertTrue(Report.build(analytics, ReportPeriod.Month("2020-01"), fx, today).isEmpty)
    }

    @Test
    fun dailyBalancesEndWhereTheBalanceIs() {
        val ledger = Ledger(demo)
        for (account in demo.accounts) {
            val days = ledger.dailyBalances(account.id, "2026-11-23", today)
            assertEquals(30, days.size)
            for ((day, balance) in days) assertEquals(ledger.balance(account.id, day), balance)
        }
        assertEquals(emptyList(), ledger.dailyBalances("nobody", "2026-11-23", today))
    }

    @Test
    fun budgetsCountEverythingSpentAndSayHowTheyStand() {
        val f = Fixture()
        val cash = f.account("Cash", tk("100000"))
        f.expense(cash, tk("8000"), "2026-09-05")
        f.expense(cash, tk("500"), "2026-09-06", scope = ExpenseScope.FAMILY)
        fun put(budgets: List<Budget>) { f.data = f.data.withRecords(budgets) }
        put(Edits.setBudget(f.data, ExpenseScope.PERSONAL, "2026-07", tk("10000")))
        fun line(month: String, scope: ExpenseScope = ExpenseScope.PERSONAL) = Analytics(f.data).budgets(month, Conversion.only("BDT")).first { it.scope == scope }

        val september = line("2026-09")
        assertEquals(BudgetStatus.WARNING, september.status)
        assertEquals(tk("2000"), september.remaining)
        assertEquals("2026-07", september.since)
        assertEquals(BudgetStatus.NONE, line("2026-09", ExpenseScope.FAMILY).status)
        assertEquals(tk("500"), line("2026-09", ExpenseScope.FAMILY).spent)
        assertEquals(listOf(BudgetStatus.OK, BudgetStatus.WARNING, BudgetStatus.REACHED, BudgetStatus.OVER), listOf(79.99, 80.0, 100.0, 100.01).map(BudgetStatus::of))

        // Stopped from September on: July's doesn't come back, and July keeps it.
        put(Edits.setBudget(f.data, ExpenseScope.PERSONAL, "2026-09", 0))
        assertEquals(BudgetStatus.NONE, line("2026-09").status)
        assertEquals(tk("10000"), line("2026-08").budget)
        // Stopping where nothing was set leaves nothing behind.
        assertEquals(emptyList(), Edits.setBudget(f.data, ExpenseScope.FAMILY, "2026-09", 0))
        put(Edits.setBudget(f.data, ExpenseScope.PERSONAL, "2026-07", 0))
        assertTrue(f.data.budgets.first { it.effectiveFrom == "2026-07-01" }.deleted)
    }

    @Test
    fun balanceUpdatesSayWhatTheyReplaced() {
        val f = Fixture()
        val wallet = f.account("bKash", tk("5000"))
        f.expense(wallet, tk("100"), "2026-09-10")
        f.update(wallet, tk("4500"), "2026-09-20")
        f.update(wallet, tk("4600"), "2026-09-28", "10:00")
        f.update(wallet, tk("7000"), "2025-06-01")
        val updates = Ledger(f.data).balanceUpdates(wallet)
        assertEquals(listOf("2026-09-28", "2026-09-20", "2025-06-01"), updates.map { it.date })
        assertEquals(listOf(tk("100"), -tk("400"), 0L), updates.map { it.correction })
        assertEquals(listOf(tk("4500"), tk("4900"), tk("7000")), updates.map { it.previous })
        assertEquals(listOf(false, false, true), updates.map { it.startingPoint })
        assertEquals("10:00", updates.first().time)

        val clock = Clock("2026-09-28", "15:30:00")
        val ledger = Ledger(f.data)
        assertEquals(RecordedBalance(tk("4600"), false, null), ledger.recordedAt(wallet, "2026-09-28", null, clock))
        assertEquals(RecordedBalance.Next("2026-09-20", opening = false), ledger.recordedAt(wallet, "2026-09-15", null, clock).next)
        assertEquals(RecordedBalance.Next("2026-01-01", opening = true), ledger.recordedAt(wallet, "2025-12-01", null, clock).next)
        assertFalse(ledger.recordedAt(wallet, "2025-12-01", null, clock).startingPoint)
        assertTrue(ledger.recordedAt(wallet, "2025-01-01", null, clock).startingPoint)
    }

    @Test
    fun aDifferenceCanBeRecordedAsSpendingInsteadOfACorrection() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val clock = Clock("2026-09-28", "15:30:00")
        val result = Edits.setBalance(f.data, cash, tk("800"), "2026-09-28", null, clock, note = "counted", record = true, categoryId = f.food)
        assertEquals(-tk("200"), result.difference)
        assertEquals("Unrecorded spending", result.recorded?.description)
        assertEquals(ExpenseScope.PERSONAL, result.recorded?.scope)
        f.data = f.data.withRecords(result.records)
        val ledger = Ledger(f.data)
        assertEquals(tk("800"), ledger.balance(cash, "2026-09-28"))
        assertEquals(0L, ledger.balanceUpdates(cash).single().correction)
        val more = Edits.setBalance(f.data, cash, tk("900"), "2026-09-28", null, clock.copy(time = "16:00:00"), record = true, categoryId = f.salary)
        assertEquals(EntryType.INCOME, more.recorded?.type)
        assertTrue(runCatching { Edits.setBalance(f.data, cash, tk("900"), "2026-09-28", null, clock, record = true, categoryId = f.food) }.exceptionOrNull() is EditError)
        // Nothing to record when it agrees.
        assertNull(Edits.setBalance(f.data, cash, tk("800"), "2026-09-28", null, clock.copy(time = "17:00:00"), record = true).recorded)
        // An entry can't hold more than an amount can (a backup with one in it couldn't be read back).
        val owed = f.account("Loan", -Money.MAX_MINOR)
        val tooLarge = runCatching { Edits.setBalance(f.data, owed, Money.MAX_MINOR, "2026-09-28", null, clock, record = true, categoryId = f.salary) }.exceptionOrNull()
        assertEquals("balance", (tooLarge as? EditError)?.field)
        assertEquals(2 * Money.MAX_MINOR, Edits.setBalance(f.data, owed, Money.MAX_MINOR, "2026-09-28", null, clock).difference)
    }

    @Test
    fun theExcelFileIsWellFormedAndHoldsTheSameFigures() {
        val report = Report.build(analytics, ReportPeriod.Year(2026), fx, today)
        val bytes = reportWorkbook(demo, report, "2026-12-22T10:00:00Z")
        System.getenv("HISAB_XLSX")?.let { java.io.File(it).writeBytes(bytes) }
        val files = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        for ((name, text) in files) {
            val parsed = runCatching { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray())) }
            assertTrue(parsed.isSuccess, "$name: ${parsed.exceptionOrNull()}")
        }
        assertEquals(5, files.keys.count { it.startsWith("xl/worksheets/") })
        assertTrue(files.getValue("xl/worksheets/sheet1.xml").contains("<v>${Money.decimal(report.summary.income)}</v>"))
        // The page's own words, and the website's: a transfer is "counted as expense".
        for (word in listOf("Spending (expenses + transfers counted as expense)", "   Transfers counted as expense")) assertTrue(files.getValue("xl/worksheets/sheet1.xml").contains(word), word)
        assertTrue(files.getValue("xl/worksheets/sheet3.xml").contains(">Transactions<"))
        val entries = files.getValue("xl/worksheets/sheet5.xml")
        assertEquals(demo.live().transactions.count { it.date.startsWith("2026") } + 1, Regex("<row ").findAll(entries).count())
        assertTrue(entries.contains("state=\"frozen\"") && entries.contains("<autoFilter ref=\"A1:P1\"/>"))
    }

    @Test
    fun textInTheExcelFileCantBreakItOrRun() {
        val f = Fixture()
        val cash = f.account("Cash & <Carry>", 0)
        f.add(Transaction("x", EntryType.EXPENSE, 100, "2026-09-01", accountId = cash, categoryId = f.food, scope = ExpenseScope.PERSONAL,
            description = "=HYPERLINK(\"x\")", notes = "a\u0000b\u000Bc \uD83D\uDE00 \uD83D নোট", createdAt = 1))
        val text = ZipInputStream(ByteArrayInputStream(entriesWorkbook(f.data, f.data.transactions, "2026-09-28T00:00:00Z"))).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == "xl/worksheets/sheet1.xml" }
            zip.readBytes().toString(Charsets.UTF_8)
        }
        assertTrue(text.contains("'=HYPERLINK(&quot;x&quot;)"))
        assertTrue(text.contains("Cash &amp; &lt;Carry&gt;"))
        assertTrue(text.contains("abc \uD83D\uDE00  নোট"))
    }
}
