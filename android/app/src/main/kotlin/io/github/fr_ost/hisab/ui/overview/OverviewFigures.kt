package io.github.fr_ost.hisab.ui.overview

import androidx.compose.runtime.Immutable
import io.github.fr_ost.hisab.core.BudgetLine
import io.github.fr_ost.hisab.core.CategoryTotal
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.MonthPoint
import io.github.fr_ost.hisab.core.PeriodSummary
import io.github.fr_ost.hisab.core.ScopeTotal
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.cumulative
import io.github.fr_ost.hisab.data.Book
import kotlin.math.abs

/** Everything the overview says about one month, worked out once per change of the ledger or the month. */
@Immutable
internal class OverviewFigures(
    val month: String,
    /** How many transactions are dated in the month. */
    val count: Int,
    val now: PeriodSummary,
    /** The month before. */
    val before: PeriodSummary,
    /** The twelve months up to this one. */
    val series: List<MonthPoint>,
    val scopes: List<ScopeTotal>,
    /** The largest categories, and what is left after them. */
    val categories: List<CategoryTotal>,
    val others: Others?,
    val pace: Pace,
    val budgets: List<BudgetLine>,
    /** The newest transactions up to today, whatever the month. */
    val recent: List<Transaction>,
    /** Money in and out in currencies without a rate: in no total. */
    val uncountedIncome: List<Pair<String, Long>>,
    val uncountedSpending: List<Pair<String, Long>>,
    /** The month of the oldest transaction; null when there is none at all. */
    val first: String?,
    /** When anything here was last changed (milliseconds). */
    val changedAt: Long,
) {
    companion object {
        private const val LARGEST = 5
        const val RECENT = 6

        fun of(book: Book, month: String): OverviewFigures {
            val analytics = book.analytics
            val fx = book.fx
            val from = Dates.monthStart(month)
            val to = Dates.monthEnd(month)
            val earlier = Dates.shiftMonth(month, -1)
            val now = analytics.periodSummary(from, to, fx)
            val all = analytics.categoryTotals(from, to, fx)
            // "Others" for a single category would only hide its name.
            val largest = if (all.size <= LARGEST + 1) all else all.take(LARGEST)
            val rest = now.expenses - largest.sumOf { it.total }
            val dated = EntryFilter().inMonth(month)

            fun uncounted(kind: EntryKind): List<Pair<String, Long>> = book.entries.select(dated.copy(kind = kind), fx)
                .mapNotNull { t -> book.account(t.accountId)?.currency?.takeIf { it !in fx.rates }?.let { it to t.amount } }
                .groupBy({ it.first }, { it.second }).map { (currency, amounts) -> currency to amounts.sum() }.sortedBy { it.first }

            return OverviewFigures(
                month = month,
                count = book.entries.select(dated, fx).size,
                now = now,
                before = analytics.periodSummary(Dates.monthStart(earlier), Dates.monthEnd(earlier), fx),
                series = analytics.monthlySeries(Dates.shiftMonth(month, -11), month, fx),
                scopes = analytics.scopeTotals(from, to, fx),
                categories = largest,
                others = if (rest > 0) Others(all.size - largest.size, rest) else null,
                pace = Pace(
                    now = analytics.dailySpending(from, Dates.min(to, book.today), fx).cumulative().map { it.second },
                    before = analytics.dailySpending(Dates.monthStart(earlier), Dates.monthEnd(earlier), fx).cumulative().map { it.second },
                    length = Dates.parse(to).dayOfMonth,
                ),
                budgets = analytics.budgets(month, fx),
                recent = book.entries.newest.asSequence().filter { it.date <= book.today }.take(RECENT).toList(),
                uncountedIncome = uncounted(EntryKind.INCOME),
                uncountedSpending = uncounted(EntryKind.SPENDING),
                first = book.entries.newest.lastOrNull()?.let { Dates.monthOf(it.date) },
                changedAt = book.all.latestStamp(),
            )
        }
    }
}

/** The spending after the largest categories: how many more there are, and what they add up to. */
@Immutable
internal data class Others(val categories: Int, val total: Long)

/** A part of the spending in whole percent; one too small to show, or not quite everything, says so. */
internal fun share(part: Long, whole: Long): String {
    val percent = Math.round(Money.percentOf(part, whole) ?: 0.0)
    return when {
        percent == 0L && part > 0 -> "<1%"
        percent == 100L && part < whole -> ">99%"
        else -> "$percent%"
    }
}

/** What had been spent by the end of each day of a month (the days that have come; it has `length` in all), and of the month before. */
@Immutable
internal class Pace(val now: List<Long>, val before: List<Long>, val length: Int) {
    /** Days along the bottom: the longer of the two months. */
    val days: Int = maxOf(length, before.size)

    /** Every day has come: whole months are compared. */
    val isOver: Boolean = now.size == length

    /** Where this month stands, and where the one before stood on the same day (at its end when this one is over, or longer). */
    val spent: Long = now.lastOrNull() ?: 0L
    val spentBefore: Long = (if (isOver) null else before.getOrNull(now.size - 1)) ?: before.lastOrNull() ?: 0L

    /** Nothing at all the month before: there is nothing to compare with. */
    val isFirst: Boolean = (before.lastOrNull() ?: 0L) == 0L
    val isEmpty: Boolean = spent == 0L && isFirst
}

/** How a figure moved against the month before, as the website says it. */
internal sealed interface Change {
    data object NothingBefore : Change
    data object Same : Change
    data class By(val up: Boolean, val good: Boolean, val size: String) : Change

    companion object {
        /** In percent of what it was; more is good for income, less is good for spending. */
        fun of(now: Long, before: Long, upIsGood: Boolean): Change {
            val percent = Money.percentOf(now - before, abs(before)) ?: return NothingBefore
            return if (now == before) Same else by(percent, "%", upIsGood)
        }

        /** Two shares of income, in points. */
        fun ofRate(now: Double, before: Double): Change = by(now - before, " pts", upIsGood = true)

        private fun by(value: Double, unit: String, upIsGood: Boolean): Change {
            val size = abs(value)
            if (size < 0.05) return Same
            val words = when {
                // After next to nothing the exact number only looks like a mistake.
                size >= 1000 -> "over 999"
                // From 100 on the decimal says nothing.
                size >= 99.95 -> Math.round(size).toString()
                else -> Math.round(size * 10).let { "${it / 10}.${it % 10}" }
            }
            val up = value > 0
            return By(up, up == upIsGood, words + unit)
        }
    }
}
