package io.github.fr_ost.hisab.ui.budgets

import androidx.compose.runtime.Immutable
import io.github.fr_ost.hisab.core.BudgetLine
import io.github.fr_ost.hisab.core.BudgetStatus
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.data.Book
import kotlin.math.roundToInt

/** How spending stands against a limit. A single paisa over is over, however small a part of the budget it is. */
@Immutable
internal data class Standing(val spent: Long, val budget: Long) {
    val left: Long get() = budget - spent
    private val percent: Double get() = Money.percentOf(spent, budget) ?: 0.0
    val status: BudgetStatus get() = if (left < 0) BudgetStatus.OVER else BudgetStatus.of(percent)

    /** Whole percent, but never rounded up to the 80% or 100% that isn't reached yet. */
    val used: Int get() = percent.roundToInt().let { if (it > percent && (it == 80 || it == 100)) it - 1 else it }
    val fraction: Float get() = (percent / 100).toFloat()
}

/** Null without a budget. */
internal val BudgetLine.standing: Standing? get() = budget?.let { Standing(spent, it) }

/** "Spent on yourself", "spent on your family". */
internal val ExpenseScope.whom: String get() = if (this == ExpenseScope.PERSONAL) "yourself" else "your family"

/** What can still be spent on each of `days` days: whole taka, so it never promises more than there is. */
internal fun perDay(left: Long, days: Int): Long = (left / days).let { if (it >= 100) it / 100 * 100 else it }

/** The budgets page for one month, worked out once per change. */
@Immutable
internal class BudgetFigures(
    val month: String,
    val lines: List<BudgetLine>,
    /** Spending in currencies without a rate: in neither budget. */
    val uncounted: List<Pair<String, Long>>,
    /** The days left in the month, today included; 0 in any other month. */
    val daysLeft: Int,
) {
    /** Both budgets as one, when there are two. */
    val together: Standing? = lines.mapNotNull { it.standing }.takeIf { it.size > 1 }?.let { all -> Standing(all.sumOf { it.spent }, all.sumOf { it.budget }) }

    companion object {
        fun of(book: Book, month: String): BudgetFigures = BudgetFigures(
            month = month,
            lines = book.analytics.budgets(month, book.fx),
            uncounted = book.entries.select(EntryFilter(kind = EntryKind.SPENDING).inMonth(month), book.fx)
                .mapNotNull { t -> book.account(t.accountId)?.currency?.takeIf { it !in book.fx.rates }?.let { it to t.amount } }
                .groupBy({ it.first }, { it.second }).map { (currency, amounts) -> currency to amounts.sum() }.sortedBy { it.first },
            daysLeft = if (month == book.month) Dates.daysBetween(Dates.monthEnd(month), book.today).toInt() + 1 else 0,
        )
    }
}

/** What is spent for someone in an average month: over the last three full ones, or as many as there are. */
@Immutable
internal data class Usual(val amount: Long, val months: Int) {
    companion object {
        fun of(book: Book, scope: ExpenseScope): Usual? {
            val began = book.entries.newest.lastOrNull()?.let { Dates.monthOf(it.date) } ?: return null
            val last = Dates.shiftMonth(book.month, -1)
            // The month the ledger was begun in is seldom a whole one: it only counts while there is no other.
            val first = Dates.max(Dates.shiftMonth(book.month, -3), Dates.min(Dates.shiftMonth(began, 1), last))
            if (began > last) return null
            val months = generateSequence(first) { Dates.shiftMonth(it, 1) }.takeWhile { it <= last }.count()
            val total = book.analytics.scopeTotals(Dates.monthStart(first), Dates.monthEnd(last), book.fx).first { it.scope == scope }.total
            val average = (total / months + 50) / 100 * 100
            return if (average > 0) Usual(average, months) else null
        }
    }
}
