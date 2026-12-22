package io.github.fr_ost.hisab.ui

import io.github.fr_ost.hisab.core.BalanceTotals
import io.github.fr_ost.hisab.core.BudgetStatus
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.ExpenseScope.FAMILY
import io.github.fr_ost.hisab.core.ExpenseScope.PERSONAL
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.budgets.BudgetFigures
import io.github.fr_ost.hisab.ui.budgets.Standing
import io.github.fr_ost.hisab.ui.budgets.Usual
import io.github.fr_ost.hisab.ui.budgets.perDay
import io.github.fr_ost.hisab.ui.budgets.standing
import io.github.fr_ost.hisab.ui.overview.Attention
import io.github.fr_ost.hisab.ui.overview.Change
import io.github.fr_ost.hisab.ui.overview.Others
import io.github.fr_ost.hisab.ui.overview.OverviewFigures
import io.github.fr_ost.hisab.ui.overview.greeting
import io.github.fr_ost.hisab.ui.overview.share
import io.github.fr_ost.hisab.ui.reports.ReportView
import java.time.Instant
import java.time.ZoneId
import kotlin.system.measureNanoTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the overview and the budgets say, against figures worked out by hand (amounts in paisa). */
class OverviewFiguresTest {
    private val today = "2026-09-18"
    private fun ledger() = SmallLedger(today).account("cash", 1_000)
    private fun figures(ledger: SmallLedger, month: String = "2026-09") = OverviewFigures.of(Book(ledger.data(), today), month)

    /** Dollars at 122.50, euros without a rate, and a transfer that is spending too. */
    private fun mixed() = ledger().account("old", 500, active = false).account("dollars", 100, "USD").account("euros", 50, "EUR")
        .rate("USD", "122.50")
        .earn(1_000, "2026-09-01").earn(10, "2026-09-02", "dollars").earn(5, "2026-09-03", "euros")
        .spend(300, "2026-09-04").spend(200, "2026-09-05", "Housing", FAMILY).spend(2, "2026-09-06", account = "dollars").spend(7, "2026-09-07", account = "euros")
        .move(400, "2026-09-08", "cash", "old", counts = FAMILY).move(50, "2026-09-09", "cash", "old")

    @Test
    fun aMonthInSeveralCurrencies() {
        val f = figures(mixed().earn(500, "2026-08-01"))
        assertEquals(2_225_00L, f.now.income)
        assertEquals(listOf("USD" to 10_00L), f.now.foreignIncome)
        assertEquals(1_145_00L, f.now.expenses)
        assertEquals(400_00L, f.now.transferExpenses)
        assertEquals(listOf("USD" to 2_00L), f.now.foreignExpenses)
        assertEquals(1_080_00L, f.now.netSavings)
        assertEquals(48.53, f.now.savingsRate!!, 0.01)
        assertEquals("the euros are said to be left out", listOf("EUR" to 5_00L), f.uncountedIncome)
        assertEquals(listOf("EUR" to 7_00L), f.uncountedSpending)
        assertEquals(9, f.count)

        val before = f.before!!.summary
        assertEquals(500_00L, before.income)
        assertEquals(0L, before.expenses)
        assertEquals(Change.By(up = true, good = true, size = "345%"), Change.of(f.now.income, before.income, upIsGood = true))
        assertEquals(Change.NothingBefore, Change.of(f.now.expenses, before.expenses, upIsGood = false))

        assertEquals(mapOf(PERSONAL to 545_00L, FAMILY to 600_00L), f.scopes.associate { it.scope to it.total })
        assertEquals(listOf("Food" to 545_00L, "Housing" to 200_00L), f.categories.map { it.category.name to it.total })
        assertEquals("the transfer has no category, and isn't lost", Others(0, 400_00L), f.others)
        assertEquals("the parts are all of the spending", f.now.expenses, f.categories.sumOf { it.total } + f.others!!.total)
    }

    @Test
    fun aRunningMonthIsComparedWithTheSameDaysOfTheOneBefore() {
        val ledger = ledger().spend(100, "2026-07-01").spend(40, "2026-08-01").spend(60, "2026-08-18").spend(5_000, "2026-08-19").spend(150, "2026-09-10")
        figures(ledger).before!!.let {
            assertEquals("not with the rent of the 19th, which is still to come this month", 100_00L, it.summary.expenses)
            assertEquals("1–18\u00A0Aug", it.span.name)
        }
        figures(ledger, "2026-08").before!!.let {
            assertEquals("a month that is over is compared with all of the one before", 100_00L, it.summary.expenses)
            assertEquals("Jul", it.span.name)
        }
        assertNull("the ledger begins there", figures(ledger, "2026-07").before)
        assertNull("nothing can be said of days before the first entry", figures(ledger().spend(40, "2026-08-15").spend(150, "2026-09-10")).before)
        for (month in listOf("2026-07", "2026-08", "2026-09")) {
            val book = Book(ledger.data(), today)
            assertEquals("the report compares the same", ReportView.of(book, ReportPeriod.Month(month)).before?.span, OverviewFigures.of(book, month).before?.span)
        }
    }

    @Test
    fun theTotalCountsEveryAccountThatHasARate() {
        val book = Book(ledger().account("old", 500, active = false).account("dollars", 100, "USD").account("euros", 50, "EUR").rate("USD", "122.50").data(), today)
        val totals = BalanceTotals.of(book.summaries, book.fx)
        assertEquals(13_750_00L, totals.total)
        assertEquals(listOf("BDT" to 1_500_00L, "EUR" to 50_00L, "USD" to 100_00L), totals.byCurrency.map { it.first to it.second }.sortedBy { it.first })
        assertNull(totals.byCurrency.first { it.first == "EUR" }.third)
    }

    @Test
    fun howAFigureMoved() {
        fun moved(now: Long, before: Long, upIsGood: Boolean = true) = Change.of(now * 100, before * 100, upIsGood)
        assertEquals(Change.NothingBefore, moved(50, 0))
        assertEquals(Change.NothingBefore, moved(0, 0))
        assertEquals(Change.Same, moved(80, 80))
        assertEquals("too little to say", Change.Same, moved(100_001, 100_000))
        assertEquals(Change.By(true, true, "29.4%"), moved(1_19_016, 92_000))
        assertEquals("more spending isn't good", Change.By(true, false, "10%"), moved(110, 100, upIsGood = false))
        assertEquals(Change.By(false, true, "3%"), moved(97, 100, upIsGood = false))
        assertEquals("all of it gone", Change.By(false, false, "100%"), moved(0, 100))
        assertEquals("from minus to plus is up", Change.By(true, true, "150%"), moved(50, -100))
        assertEquals("deeper below zero is down", Change.By(false, false, "50%"), moved(-150, -100))
        assertEquals("rounded up to a hundred, without a decimal", Change.By(true, true, "100%"), moved(19_999, 10_000))
        assertEquals("after next to nothing", Change.By(true, true, "over 999%"), moved(1_23_94_658, 2_000))
        assertEquals(Change.By(true, true, "15.9 pts"), Change.ofRate(52.4, 36.5))
        assertEquals(Change.By(false, false, "14.4 pts"), Change.ofRate(36.5, 50.9))
        assertEquals(Change.Same, Change.ofRate(36.5, 36.5))
    }

    @Test
    fun partsOfTheSpending() {
        assertEquals("42%", share(24_000, 56_653))
        assertEquals("<1%", share(1, 10_000))
        assertEquals(">99%", share(9_999, 10_000))
        assertEquals("100%", share(10_000, 10_000))
        assertEquals("0%", share(0, 10_000))
    }

    @Test
    fun onlyTheLargestCategoriesAreNamedAndTheRestIsCounted() {
        val names = listOf("Food", "Transport", "Housing", "Bills", "Education", "Medical", "Shopping")
        val six = names.take(6).foldIndexed(ledger()) { i, all, name -> all.spend(700L - i * 100, "2026-09-02", name) }
        figures(six).let {
            assertEquals("a single other one is named too", 6, it.categories.size)
            assertNull(it.others)
        }
        val seven = names.foldIndexed(ledger()) { i, all, name -> all.spend(700L - i * 100, "2026-09-02", name) }
        figures(seven).let {
            assertEquals(names.take(5), it.categories.map { part -> part.category.name })
            assertEquals(Others(2, 300_00L), it.others)
        }
    }

    @Test
    fun thePaceStopsTodayAndComparesTheSameDay() {
        val spending = ledger().spend(100, "2026-08-01").spend(40, "2026-08-18").spend(500, "2026-08-31").spend(60, "2026-09-02").spend(25, "2026-09-18").spend(999, "2026-09-25")
        figures(spending).pace.let {
            assertEquals("eighteen days have come", 18, it.now.size)
            assertEquals(85_00L, it.spent)
            assertEquals("by the 18th of August", 140_00L, it.spentBefore)
            assertEquals("August is the longer one", 31, it.days)
            assertFalse(it.isOver)
        }
        figures(spending, "2026-08").pace.let {
            assertTrue(it.isOver)
            assertEquals(31, it.now.size)
            assertEquals("all of August", 640_00L, it.spent)
            assertTrue("nothing in July", it.isFirst)
            assertFalse(it.isEmpty)
        }
        // The 30th of a month after February: all of February counts.
        val march = SmallLedger("2026-03-30").account("cash", 0).spend(10, "2026-02-28").spend(5, "2026-03-01")
        OverviewFigures.of(Book(march.data(), march.today), "2026-03").pace.let {
            assertEquals(10_00L, it.spentBefore)
            assertEquals(31, it.days)
        }
        assertTrue(figures(ledger()).pace.isEmpty)
    }

    @Test
    fun theLatestAreNotFromTheFuture() {
        val ledger = (1..9).fold(ledger()) { all, day -> all.spend(day.toLong(), "2026-09-0$day") }.spend(77, "2026-09-19")
        val f = figures(ledger, "2026-01")
        assertEquals(listOf(9L, 8L, 7L, 6L, 5L, 4L), f.recent.map { it.amount / 100 })
        assertEquals("a month before anything was recorded", 0, f.count)
        assertEquals("2026-09", f.first)
        assertNull(figures(ledger()).first)
    }

    @Test
    fun budgetsAtEveryStep() {
        fun at(spent: Long) = figures(ledger().budget(PERSONAL, 10_000).spend(spent, "2026-09-02")).budgets.first { it.scope == PERSONAL }.standing!!
        assertEquals(BudgetStatus.OK to 79, at(7_900).let { it.status to it.used })
        assertEquals(BudgetStatus.WARNING to 80, at(8_000).let { it.status to it.used })
        assertEquals(BudgetStatus.REACHED to 100, at(10_000).let { it.status to it.used })
        assertEquals(BudgetStatus.OVER to 120, at(12_000).let { it.status to it.used })
        assertEquals(2_000_00L, at(8_000).left)
        assertEquals(-2_000_00L, at(12_000).left)
        // Never rounded up to a step that isn't reached.
        assertEquals(BudgetStatus.OK to 79, Standing(79_96, 100_00).let { it.status to it.used })
        assertEquals(BudgetStatus.WARNING to 99, Standing(99_99, 100_00).let { it.status to it.used })
        assertEquals("98% as the website rounds it", 98, Standing(50_774_00, 52_000_00).used)
        assertEquals("one paisa too much is too much", BudgetStatus.OVER, Standing(5_00_00_000_01, 5_00_00_000_00).status)
        assertNull("no budget for the family", figures(ledger().budget(PERSONAL, 10_000)).budgets.first { it.scope == FAMILY }.standing)
    }

    @Test
    fun bothBudgetsTogether() {
        val ledger = ledger().account("euros", 90, "EUR").budget(PERSONAL, 1_000).budget(FAMILY, 3_000, "2026-06").spend(400, "2026-09-02").spend(1_500, "2026-09-03", "Housing", FAMILY).spend(9, "2026-09-04", account = "euros")
        val book = Book(ledger.data(), today)
        BudgetFigures.of(book, "2026-09").let {
            assertEquals(Standing(1_900_00, 4_000_00), it.together)
            assertEquals("the 18th to the 30th", 13, it.daysLeft)
            assertEquals(listOf("EUR" to 9_00L), it.uncounted)
            assertEquals(listOf("2026-09", "2026-06"), it.lines.map { line -> line.since })
        }
        BudgetFigures.of(book, "2026-08").let {
            assertNull("only the family had one in August", it.together)
            assertEquals(0, it.daysLeft)
        }
        BudgetFigures.of(book, "2027-02").let { assertEquals("they go on", Standing(0, 4_000_00), it.together) }
    }

    @Test
    fun whatIsLeftForEachDay() {
        assertEquals("৳450 a day for 8 days", 450_00L, perDay(3_606_00, 8))
        assertEquals("never more than there is", 33_00L, perDay(100_00, 3))
        assertEquals("less than a taka a day", 50L, perDay(1_50, 3))
    }

    @Test
    fun whatIsUsuallySpent() {
        fun usual(ledger: SmallLedger, scope: ExpenseScope = PERSONAL) = Usual.of(Book(ledger.data(), today), scope)
        val spending = ledger().spend(9_999, "2026-05-10").spend(100, "2026-06-01").spend(200, "2026-07-15").spend(401, "2026-08-31").spend(5_000, "2026-09-01").spend(90, "2026-08-02", "Housing", FAMILY)
        assertEquals("June, July and August, not May and not this month", Usual(234_00, 3), usual(spending))
        assertEquals(Usual(30_00, 3), usual(spending, FAMILY))
        assertEquals("begun in July: only August is a full month", Usual(300_00, 1), usual(ledger().spend(50, "2026-07-20").spend(300, "2026-08-02")))
        assertEquals("begun last month", Usual(300_00, 1), usual(ledger().spend(300, "2026-08-02")))
        assertNull("begun this month", usual(ledger().spend(300, "2026-09-02")))
        assertNull(usual(ledger()))
    }

    @Test
    fun theGreetingFollowsTheClock() {
        assertEquals("Good evening, Nadia Rahman", greeting("04:59:59", "Nadia Rahman"))
        assertEquals("Good morning, Nadia Rahman", greeting("05:00:00", " Nadia Rahman "))
        assertEquals("Good morning", greeting("11:59", ""))
        assertEquals("Good afternoon", greeting("12:00", "  "))
        assertEquals("Good afternoon", greeting("16:59", ""))
        assertEquals("Good evening", greeting("17:00", ""))
    }

    @Test
    fun whatNeedsAttentionComesInOrderAndNeverMoreThanThree() {
        val due = Recurrings.Due(3, "2026-01-01")
        val old = Attention.BackupOld(null)
        assertEquals(emptyList<Attention>(), Attention.of(0, false, null, false, 0, 0, null))
        assertEquals(listOf(Attention.Unreadable(2), Attention.Overdue(due), Attention.SmsLost), Attention.of(2, true, due, true, 5, 9, old))
        assertEquals(listOf(Attention.Damaged, Attention.Waiting(5), old), Attention.of(0, true, null, false, 5, 0, old))
        assertEquals(listOf(Attention.Late(2), old), Attention.of(0, false, null, false, 0, 2, old))
        assertEquals("one can be late by chance", emptyList<Attention>(), Attention.of(0, false, null, false, 0, 1, null))
    }

    @Test
    fun aBackupIsOnlyAskedForWhenThereIsSomethingToLose() {
        val place = Backups.Place("content://x", "Hisab", isFolder = true)
        fun on(day: String): Long = Dates.parse(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = Instant.now().toEpochMilli()
        fun said(state: Backups.State, changedAt: Long = now, transactions: Int = 100, byHand: Long? = null) = Attention.ofBackup(state, byHand, today, changedAt, transactions)

        assertNull("just begun", said(Backups.State(), transactions = 29))
        assertEquals(Attention.BackupOld(null), said(Backups.State(), transactions = 30))
        assertEquals(Attention.BackupFailed("No room"), said(Backups.State(place, on(today), "No room"), transactions = 1))
        assertNull("the first is being written", said(Backups.State(place)))
        assertNull("a month isn't over", said(Backups.State(place, on("2026-08-20"))))
        assertEquals(Attention.BackupOld("2026-08-19"), said(Backups.State(place, on("2026-08-19"))))
        assertNull("nothing was recorded since", said(Backups.State(place, on("2026-08-01")), changedAt = on("2026-07-30")))
        assertNull("a file saved by hand is one, too", said(Backups.State(), byHand = on("2026-08-20")))
        assertEquals(Attention.BackupOld("2026-08-19"), said(Backups.State(), byHand = on("2026-08-19")))
        assertNull("the newest of them counts", said(Backups.State(place, on("2026-08-01")), byHand = on(today)))
    }

    /** The page is worked out again after every change: with 20,000 transactions that must not be felt. */
    @Test
    fun aLargeLedgerIsWorkedOutQuickly() {
        val small = SmallLedger(today).account("cash", 1_000).account("bank", 50_000).account("dollars", 900, "USD").rate("USD", "122.50").budget(PERSONAL, 20_000).budget(FAMILY, 50_000)
        val categories = listOf("Food", "Transport", "Housing", "Bills", "Education", "Medical", "Shopping", "Gifts").map { small.category(it) }
        val transactions = List(20_000) { i ->
            val date = Dates.addDays(today, -(i / 8L))
            val transfer = i % 10 == 0
            Transaction(
                "t$i", if (transfer) EntryType.TRANSFER else if (i % 25 == 1) EntryType.INCOME else EntryType.EXPENSE, 100L + i % 9_000, date, time = "10:${10 + i % 50}",
                accountId = if (i % 7 == 0) "bank" else if (i % 31 == 0 && !transfer) "dollars" else "cash", toAccountId = if (transfer) (if (i % 7 == 0) "cash" else "bank") else null,
                categoryId = if (transfer || i % 25 == 1) null else categories[i % categories.size], scope = if (transfer || i % 25 == 1) null else if (i % 3 == 0) FAMILY else PERSONAL, createdAt = i.toLong(),
            )
        }
        val data: LedgerData = small.data().copy(transactions = transactions)
        // The first rounds also load and warm up the code.
        val rounds = List(12) {
            val book = Book(data, today).prepare()
            measureNanoTime { OverviewFigures.of(book, "2026-09") } / 1_000_000.0 to measureNanoTime { BudgetFigures.of(book, "2026-09") } / 1_000_000.0
        }
        println("overview: first ${rounds.first().first} ms, then ${rounds.drop(4).minOf { it.first }}..${rounds.drop(4).maxOf { it.first }} ms; budgets: first ${rounds.first().second} ms, then ${rounds.drop(4).maxOf { it.second }} ms")
        assertTrue("overview: ${rounds.map { it.first }}", rounds.drop(4).map { it.first }.sorted()[4] < 100)
        assertTrue("budgets: ${rounds.map { it.second }}", rounds.drop(4).map { it.second }.sorted()[4] < 100)
    }
}
