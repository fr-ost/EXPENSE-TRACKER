package io.github.fr_ost.hisab.ui

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntrySort
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.accounts.flow
import io.github.fr_ost.hisab.ui.activity.Listing
import io.github.fr_ost.hisab.ui.budgets.BudgetFigures
import io.github.fr_ost.hisab.ui.budgets.Usual
import io.github.fr_ost.hisab.ui.overview.OverviewFigures
import io.github.fr_ost.hisab.ui.reports.Before
import io.github.fr_ost.hisab.ui.reports.ReportView
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the pages work out themselves (the overview, the reports, the budgets,
 * the list of transactions, an account's money in and out), on ledgers thrown
 * together at random: every figure is added up again here, slowly and plainly,
 * from the transactions alone, and what is listed under a figure, or opens
 * from it, must come to the same.
 */
class RandomFiguresTest {
    private fun ledger(random: Random, today: String): LedgerData {
        val categories = Edits.starterCategories(1)
        val accounts = listOf(
            Account("cash", "Cash", AccountType.CASH, "BDT", 1_000_00, Dates.addDays(today, -300), createdAt = 1),
            Account("bank", "Bank", AccountType.BANK, "BDT", 90_000_00, Dates.addDays(today, -40), createdAt = 2),
            Account("old", "Old", AccountType.BANK, "BDT", 500_00, Dates.addDays(today, -500), isActive = false, createdAt = 3),
            Account("usd", "Dollars", AccountType.OTHER, "USD", 200_00, Dates.addDays(today, -200), createdAt = 4),
            Account("eur", "Euros", AccountType.CASH, "EUR", 50_00, Dates.addDays(today, -200), createdAt = 5),
        )
        fun chance(percent: Int) = random.nextInt(100) < percent
        fun amount() = if (chance(60)) random.nextLong(1, 900) * 100 else random.nextLong(1, 50_000_00)
        // Begun a few weeks ago, or more than a year.
        val begun = if (chance(40)) random.nextLong(5, 120) else 420L
        fun day() = Dates.addDays(today, if (chance(50)) -random.nextLong(0, minOf(begun, 50)) else random.nextLong(-begun, 25))
        val transactions = List(random.nextInt(0, 500)) { n ->
            val type = when (random.nextInt(20)) { in 0..11 -> EntryType.EXPENSE; in 12..14 -> EntryType.INCOME; in 15..18 -> EntryType.TRANSFER; else -> EntryType.ADJUSTMENT }
            val (from, to) = accounts.shuffled(random)
            val counts = type == EntryType.TRANSFER && chance(40)
            val spends = type == EntryType.EXPENSE || counts
            Transaction(
                "t$n", type, if (type == EntryType.ADJUSTMENT && chance(50)) -amount() else amount(), day(), if (chance(50)) Dates.time(random.nextInt(24), random.nextInt(60)) else null,
                accountId = from.id, toAccountId = to.id.takeIf { type == EntryType.TRANSFER }, toAmount = if (type == EntryType.TRANSFER && from.currency != to.currency) amount() else null,
                // Now and then one without a category, as a damaged file may leave it.
                categoryId = if (!spends && type != EntryType.INCOME || chance(3)) null else categories.filter { it.kind == if (spends) CategoryKind.EXPENSE else CategoryKind.INCOME }.random(random).id,
                countAsExpense = counts, scope = if (spends) ExpenseScope.entries.random(random) else null, affectsBalance = type == EntryType.ADJUSTMENT || chance(90), createdAt = 10L + n,
            )
        }
        return LedgerData(
            Settings(displayName = "Nadia"), accounts, categories, transactions,
            checkpoints = List(random.nextInt(8)) { Checkpoint("c$it", accounts.random(random).id, Dates.addDays(today, -random.nextLong(0, 90)), "12:00", balance = amount(), createdAt = 1_000L + it) },
            budgets = List(random.nextInt(5)) { Dates.monthStart(Dates.shiftMonth(Dates.monthOf(today), random.nextLong(-5, 2))) }.distinct()
                .flatMap { from -> ExpenseScope.entries.filter { chance(70) }.map { Budget(Budget.idOf(it, from), it, from, if (chance(20)) 0L else amount()) } },
            // Without one of the person's own, the latest exchange gives the rate, if there was any.
            rates = if (chance(50)) listOf(Rate(Rate.idOf("BDT", "USD"), "BDT", "USD", "122.45")) else emptyList(),
        )
    }

    @Test
    fun everyFigureIsWhatItsTransactionsComeTo() {
        for (seed in 1..(System.getenv("HISAB_SEEDS")?.toInt() ?: 40)) {
            val random = Random(seed)
            val today = listOf("2026-09-16", "2026-03-01", "2028-02-29", "2026-12-31", "2027-01-01", "2026-03-31").random(random)
            val book = Book(ledger(random, today), today)
            val months = listOf(0L, 0L, -1L, -2L, -random.nextLong(3, 14), 1L).map { Dates.shiftMonth(book.month, it) }.distinct()
            try {
                for (month in months) {
                    Plain(book, Dates.monthStart(month), Dates.monthEnd(month)).run { overview(month); budgets(month); report(ReportPeriod.Month(month)); flows() }
                }
                for (year in listOf(today.take(4).toInt(), today.take(4).toInt() - 1)) Plain(book, Dates.of(year, 1, 1), Dates.of(year, 12, 31)).report(ReportPeriod.Year(year))
                usual(book)
            } catch (e: Throwable) {
                throw AssertionError("Seed $seed, on $today: ${e.message}", e)
            }
        }
    }

    /** What is dated from `from` to `to`, added up by hand. */
    private class Plain(private val book: Book, private val from: String, private val to: String) {
        private val all = book.live.transactions
        private val within = all.filter { it.date in from..to }
        private val spending = within.filter(::spends)
        private val income = within.filter { it.type == EntryType.INCOME }

        private fun currency(t: Transaction) = book.live.accounts.first { it.id == t.accountId }.currency
        private fun spends(t: Transaction) = t.type == EntryType.EXPENSE || t.type == EntryType.TRANSFER && t.countAsExpense

        /** In taka, each rounded on its own; null without a rate. */
        private fun worth(t: Transaction): Long? = when (val currency = currency(t)) {
            "BDT" -> t.amount
            else -> book.fx.rates[currency]?.let { BigDecimal(it).multiply(BigDecimal(t.amount)).setScale(0, RoundingMode.HALF_UP).toLong() }
        }

        private fun sum(of: List<Transaction>): Long = of.sumOf { worth(it) ?: 0L }
        private fun counted(of: List<Transaction>): Int = of.count { worth(it) != null }

        /** What a tap on a figure opens. */
        private fun listed(kind: EntryKind, change: EntryFilter.() -> EntryFilter = { this }) = Listing(book, EntryFilter(kind = kind, from = from, to = to).change())

        fun overview(month: String) {
            val f = OverviewFigures.of(book, month)
            assertEquals("how many", within.size, f.count)
            assertEquals("income", sum(income), f.now.income)
            assertEquals("spending", sum(spending), f.now.expenses)
            assertEquals("saved", sum(income) - sum(spending), f.now.netSavings)
            assertEquals("of it transfers", sum(spending.filter { it.type == EntryType.TRANSFER }), f.now.transferExpenses)
            for ((kind, entries, left) in listOf(Triple(EntryKind.INCOME, income, f.uncountedIncome), Triple(EntryKind.SPENDING, spending, f.uncountedSpending))) {
                assertEquals("left out", entries.filter { worth(it) == null }.groupBy(::currency).map { (currency, those) -> currency to those.sumOf { it.amount } }.sortedBy { it.first }, left)
                assertEquals("left out of the list's figures too", left.map { it.first }, listed(kind).totals.uncounted)
            }
            assertEquals("what is listed", listOf(f.now.income, f.now.expenses, sum(spending.filter { it.scope == ExpenseScope.FAMILY })), listed(EntryKind.ALL).let { listOf(it.totals.income, it.totals.spending, it.family) })

            assertEquals("the categories and the others", f.now.expenses, f.categories.sumOf { it.total } + (f.others?.total ?: 0L))
            for (part in f.categories) {
                assertEquals(part.category.name, sum(spending.filter { it.categoryId == part.category.id }), part.total)
                assertEquals("what ${part.category.name} opens", part.total, listed(EntryKind.SPENDING) { copy(categoryId = part.category.id) }.totals.spending)
            }
            assertTrue("the largest are named", f.categories.zipWithNext().all { (a, b) -> a.total >= b.total })
            for (scope in f.scopes) {
                assertEquals("${scope.scope}", sum(spending.filter { it.scope == scope.scope }), scope.total)
                assertEquals("what ${scope.scope} opens", scope.total, listed(EntryKind.SPENDING) { copy(scope = scope.scope) }.totals.spending)
            }

            val last = Dates.shiftMonth(month, -1)
            fun until(day: String) = sum(all.filter { spends(it) && it.date in Dates.monthStart(day.take(7))..day })
            f.pace.now.forEachIndexed { i, spent -> assertEquals("by day ${i + 1}", until(Dates.addDays(from, i.toLong())), spent) }
            assertEquals("only days that have come", all.isNotEmpty() && to <= book.today, all.isNotEmpty() && f.pace.now.size == Dates.parse(to).dayOfMonth)
            assertEquals("all of the month before", until(Dates.monthEnd(last)), f.pace.before.last())
            if (month == book.month) {
                assertEquals("by today", until(book.today), f.pace.spent)
                if (book.today < to) assertEquals("by the same day before", until(Dates.min("$last-${book.today.takeLast(2)}", Dates.monthEnd(last))), f.pace.spentBefore)
            }

            assertEquals(12, f.series.size)
            for (point in f.series) {
                val its = all.filter { Dates.monthOf(it.date) == point.month }
                assertEquals(point.month, sum(its.filter { it.type == EntryType.INCOME }) to sum(its.filter(::spends)), point.income to point.expenses)
            }
            val latest = all.filter { it.date <= book.today }.sortedWith(compareBy<Transaction> { it.date }.thenBy { it.time ?: "24:00" }.thenBy { it.createdAt }).asReversed()
            assertEquals("the latest", latest.take(OverviewFigures.RECENT).map { it.id }, f.recent.map { it.id })
            compared(f.before, ReportPeriod.Month(month))
        }

        fun budgets(month: String) {
            val f = BudgetFigures.of(book, month)
            for (line in f.lines) {
                val inForce = book.live.budgets.filter { it.scope == line.scope && it.effectiveFrom <= from }.maxByOrNull { it.effectiveFrom }?.amount?.takeIf { it > 0 }
                assertEquals(inForce, line.budget)
                assertEquals(sum(spending.filter { it.scope == line.scope }), line.spent)
                assertEquals(line.spent, line.categories.sumOf { it.total } + sum(spending.filter { it.scope == line.scope && it.categoryId == null }))
                assertEquals(inForce?.let { it - line.spent }, line.remaining)
            }
            f.together?.let { assertEquals(f.lines.sumOf { it.budget!! } to sum(spending), it.budget to it.spent) }
            assertEquals(if (month == book.month) generateSequence(book.today) { Dates.addDays(it, 1) }.takeWhile { it <= to }.count() else 0, f.daysLeft)
        }

        fun report(period: ReportPeriod) {
            val view = ReportView.of(book, period)
            val s = view.report.summary
            assertEquals("income", sum(income), s.income)
            assertEquals("spending", sum(spending), s.expenses)
            for ((lines, entries) in listOf(view.spending to spending, view.income to income)) {
                assertEquals("the lines", sum(entries) to counted(entries), lines.sumOf { it.total } to lines.sumOf { it.count })
                for (line in lines) {
                    val its = entries.filter { it.categoryId == line.category?.id }
                    assertEquals("${line.category?.name}", sum(its) to counted(its), line.total to line.count)
                }
            }
            assertEquals("Personal and Family", s.expenses, view.scopes.sumOf { it.total })
            for (part in view.scopes) assertEquals("${part.scope}", part.total, part.top.sumOf { it.total } + part.others)

            val began = all.minOfOrNull { it.date } ?: book.today
            val days = generateSequence(maxOf(from, began)) { Dates.addDays(it, 1) }.takeWhile { it <= minOf(to, book.today) }.toList()
            if (period is ReportPeriod.Month) {
                val each = days.map { day -> sum(spending.filter { it.date == day }) }
                assertEquals("a day", if (days.isEmpty()) 0L else each.sum() / days.size, view.dailyAverage)
                assertEquals("days without", each.count { it == 0L }, view.quietDays)
                val most = spending.groupBy { it.date }.map { (day, its) -> Triple(day, sum(its), its.size) }.filter { it.second > 0 }.sortedWith(compareByDescending<Triple<String, Long, Int>> { it.second }.thenBy { it.first })
                assertEquals("the highest day", most.firstOrNull(), view.highestDay?.let { Triple(it.date, it.spent, it.count) })
            } else {
                val over = (0L..11L).map { Dates.shiftMonth(from.take(7), it) }.filter { it >= Dates.monthOf(began) && Dates.monthEnd(it) <= book.today }
                assertEquals("the months that are over", over, view.monthsOver)
                assertEquals("a month", if (over.isEmpty()) 0L else sum(spending.filter { Dates.monthOf(it.date) in over }) / over.size, view.monthlyAverage)
            }
            assertEquals("the largest", spending.mapNotNull(::worth).maxOrNull(), view.largest?.worth)
            assertEquals("still to come", within.count { it.date > book.today }, view.ahead)
            compared(view.before, period)
        }

        /** The same days of the month or the year before; none when Hisab didn't know (nearly) all of them. */
        private fun compared(before: Before?, period: ReportPeriod) {
            val until = if (to <= book.today) to else (within.map { it.date } + maxOf(book.today, from)).max()
            val whole = until == to
            val (start, end) = when (period) {
                is ReportPeriod.Month -> Dates.shiftMonth(period.month, -1).let { Dates.monthStart(it) to if (whole) Dates.monthEnd(it) else minOf("$it-${until.takeLast(2)}", Dates.monthEnd(it)) }
                is ReportPeriod.Year -> Dates.of(period.year - 1, 1, 1) to if (whole) Dates.of(period.year - 1, 12, 31) else Dates.addYears(until, -1)
            }
            val then = all.filter { it.date in start..end }
            if (then.isEmpty()) return assertNull(before)
            if (before == null) return assertTrue("known from the start", all.minOf { it.date } > start)
            assertEquals("the same days", start to end, before.span.from to before.span.to)
            assertEquals("what they came to", sum(then.filter { it.type == EntryType.INCOME }) to sum(then.filter(::spends)), before.summary.income to before.summary.expenses)
            for ((id, total) in before.spending) assertEquals(sum(then.filter { spends(it) && it.categoryId == id }), total)
        }

        fun flows() {
            for (account in book.live.accounts) {
                val flow = book.ledger.flow(account.id, from, to)
                assertEquals("${account.name} adds up", flow.end, flow.start + flow.inflow - flow.outflow + flow.updates)
                assertEquals(book.ledger.balance(account.id, to), flow.end)
                // From the day it was opened on; before that, nothing says what it held.
                if (from < account.openingDate) continue
                val moves = within.filter { it.affectsBalance && it.type != EntryType.ADJUSTMENT }
                val into = moves.sumOf { if (it.type == EntryType.INCOME && it.accountId == account.id) it.amount else if (it.toAccountId == account.id) it.toAmount ?: it.amount else 0L }
                val out = moves.sumOf { if (it.type != EntryType.INCOME && it.accountId == account.id) it.amount else 0L }
                val put = within.filter { it.type == EntryType.ADJUSTMENT && it.accountId == account.id }.map { it.amount }
                assertEquals("${account.name} in and out", into + put.filter { it > 0 }.sum() to out - put.filter { it < 0 }.sum(), flow.inflow to flow.outflow)
            }
        }
    }

    /** The list itself: its days, what is still to come, and the order by amount. */
    @Test
    fun theDaysOfAListComeToItsFigures() {
        for (seed in 1..40) {
            val random = Random(seed)
            val book = Book(ledger(random, "2026-09-16"), "2026-09-16")
            for (filter in listOf(EntryFilter(), EntryFilter(kind = EntryKind.SPENDING), EntryFilter(accountId = "usd"), EntryFilter(sort = EntrySort.OLDEST).inMonth("2026-09"))) {
                val list = Listing(book, filter)
                assertEquals(list.entries.map { it.id }.toSet(), (list.upcoming + list.days.flatMap { it.entries }).map { it.id }.toSet())
                assertEquals(list.entries.size, list.upcoming.size + list.days.sumOf { it.entries.size })
                assertEquals("the days together", list.totals.income - list.totals.spending, (list.upcomingNet ?: 0L) + list.days.sumOf { it.net ?: 0L })
                assertTrue(list.upcoming.all { it.date > book.today } && list.days.all { day -> day.date <= book.today && day.entries.all { it.date == day.date } })
                val byAmount = Listing(book, filter.copy(sort = EntrySort.HIGHEST))
                assertEquals("the same ones by amount", list.entries.map { it.id }.toSet(), byAmount.entries.map { it.id }.toSet())
                assertEquals(list.totals, byAmount.totals)
            }
        }
    }

    /** The last three full months, without the one the ledger was begun in unless there is no other. */
    private fun usual(book: Book) {
        val first = book.live.transactions.minOfOrNull { it.date }?.take(7)
        val full = (1L..3L).map { Dates.shiftMonth(book.month, -it) }.filter { first != null && it > first }.ifEmpty { listOfNotNull(Dates.shiftMonth(book.month, -1).takeIf { it == first }) }
        for (scope in ExpenseScope.entries) {
            val spent = full.sumOf { month -> BudgetFigures.of(book, month).lines.first { it.scope == scope }.spent }
            val usual = Usual.of(book, scope)
            if (usual != null) assertEquals(full.size, usual.months)
            // To the nearest taka; nothing to go by is no suggestion.
            assertEquals(if (full.isEmpty()) 0L else BigDecimal(spent / full.size).movePointLeft(2).setScale(0, RoundingMode.HALF_UP).toLong() * 100, usual?.amount ?: 0L)
        }
    }
}
