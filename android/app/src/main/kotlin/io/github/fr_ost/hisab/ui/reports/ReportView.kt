package io.github.fr_ost.hisab.ui.reports

import io.github.fr_ost.hisab.core.Analytics
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.CategoryTotal
import io.github.fr_ost.hisab.core.Conversion
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.PeriodSummary
import io.github.fr_ost.hisab.core.Report
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.isSpending
import io.github.fr_ost.hisab.data.Book
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * A report with what the page and the PDF say about it beyond its figures:
 * what it is compared with, each category's change, and what stands out. All
 * of it is worked out at once, away from the main thread.
 */
class ReportView private constructor(
    val report: Report,
    /** What the changes are measured against; null when nothing was recorded then. */
    val before: Before?,
    val spending: List<CategoryLine>,
    val income: List<CategoryLine>,
    val scopes: List<ScopePart>,
    /** Spending a day, and how many days had none, over the days of a month that have been. */
    val dailyAverage: Long,
    val quietDays: Int,
    /** Spending a month over the months of a year that are over, and which those are. */
    val monthlyAverage: Long,
    val monthsOver: List<String>,
    val highestDay: Day?,
    val largest: Largest?,
    /** Entries dated later than today: they are in the figures already. */
    val ahead: Int,
    /** The latest month up to now with anything in it, for an empty period to lead to. */
    val latestMonth: String?,
    private val madeFrom: WeakReference<Book>,
) {
    /** Still true: nothing has been changed since. */
    fun isFor(book: Book): Boolean = madeFrom.get() === book

    /** A day and what was spent on it. */
    data class Day(val date: String, val spent: Long, val count: Int)

    /** The single largest expense and what it is in the main currency. */
    data class Largest(val entry: Transaction, val worth: Long)

    companion object {
        fun of(book: Book, period: ReportPeriod): ReportView {
            val fx = book.fx
            val report = Report.build(book.analytics, period, fx, book.today)
            val s = report.summary

            // Days before the first entry, and days still to come, say nothing about an average.
            val began = book.entries.newest.lastOrNull()?.date ?: book.today
            val gone = report.daily.filter { it.first >= began && it.first <= book.today }
            val over = report.months.filter { it.month >= Dates.monthOf(began) && Dates.monthEnd(it.month) <= book.today }
            val before = Before.of(book, period)
            val spent = report.daily.filter { it.second > 0 }
            val within = book.live.transactions.filter { it.date in period.from..period.to && it.isSpending }
            fun worth(t: Transaction): Long? = book.account(t.accountId)?.let { fx.convert(t.amount, it.currency) }

            return ReportView(
                report = report,
                before = before,
                spending = lines(report.categories, s.expenses, report.scopes.sumOf { it.count }, before, before?.spending),
                income = lines(report.incomeCategories, s.income, countIncome(book, period, fx), before, before?.income),
                scopes = report.scopes.map { scope ->
                    val categories = report.scopeCategories[scope.scope].orEmpty()
                    // A single other one is named as well: "1 other category" would take as much room.
                    val top = if (categories.size == TOP_CATEGORIES + 1) categories else categories.take(TOP_CATEGORIES)
                    ScopePart(scope.scope, scope.total, scope.count, scope.share, top, others = scope.total - top.sumOf { it.total }, otherCount = categories.size - top.size)
                },
                dailyAverage = if (gone.isEmpty()) 0L else gone.sumOf { it.second } / gone.size,
                quietDays = gone.count { it.second == 0L },
                monthlyAverage = if (over.isEmpty()) 0L else over.sumOf { it.expenses } / over.size,
                monthsOver = over.map { it.month },
                highestDay = spent.maxWithOrNull(compareBy<Pair<String, Long>> { it.second }.thenByDescending { it.first })
                    ?.let { (date, amount) -> Day(date, amount, within.count { it.date == date }) },
                largest = within.mapNotNull { t -> worth(t)?.let { Largest(t, it) } }
                    .maxWithOrNull(compareBy<Largest> { it.worth }.thenBy { it.entry.date }.thenBy { it.entry.createdAt }),
                ahead = book.analytics.dates(period.from, period.to).count { it > book.today },
                latestMonth = book.entries.newest.firstOrNull { it.date <= Dates.monthEnd(book.month) }?.let { Dates.monthOf(it.date) },
                madeFrom = WeakReference(book),
            )
        }

        /** Categories in each of Personal and Family that are named; the rest is one line. */
        private const val TOP_CATEGORIES = 4

        private fun countIncome(book: Book, period: ReportPeriod, fx: Conversion): Int = book.live.transactions.count { t ->
            t.type == EntryType.INCOME && t.date in period.from..period.to && book.account(t.accountId)?.let { fx.convert(t.amount, it.currency) } != null
        }

        /** Every category with its share and change, and what has no category in a line of its own, so the lines add up to `total`. */
        private fun lines(totals: List<CategoryTotal>, total: Long, count: Int, before: Before?, then: Map<String, Long>?): List<CategoryLine> {
            val named = totals.map { c ->
                CategoryLine(c.category, c.total, c.count, Money.percentOf(c.total, total) ?: 0.0, before?.let { Change.of(c.total, then?.get(c.category.id) ?: 0L, it) })
            }
            val rest = total - totals.sumOf { it.total }
            val restCount = count - totals.sumOf { it.count }
            return if (rest == 0L && restCount == 0) named else named + CategoryLine(null, rest, restCount, Money.percentOf(rest, total) ?: 0.0, null)
        }
    }
}

/** One category's part of the spending or the income; no category at all is null. */
class CategoryLine(val category: Category?, val total: Long, val count: Int, val share: Double, val change: Change?)

/** Personal or Family: how much of the spending it is, its largest categories, and what the others come to. */
class ScopePart(val scope: ExpenseScope, val total: Long, val count: Int, val share: Double, val top: List<CategoryTotal>, val others: Long, val otherCount: Int)

/**
 * What a report is compared with: the month or year before it. While a period
 * isn't over, only the same days of the one before: a month that has run for
 * three days isn't "down 90%" because the last one was whole.
 */
class Before(
    val span: Span,
    val summary: PeriodSummary,
    val spending: Map<String, Long>,
    val income: Map<String, Long>,
) {
    /** The dates compared with, what they are called ("Nov", "1–22 Nov", "2025", "2025 to 22 Dec"), and how to say that there was nothing ("in Nov", "by 22 Nov"). */
    data class Span(val from: String, val to: String, val name: String, val without: String = "in $name") {
        companion object {
            /** What comes before a period that has run until a day. */
            fun of(period: ReportPeriod, until: String): Span = when (period) {
                is ReportPeriod.Month -> {
                    val month = Dates.shiftMonth(period.month, -1)
                    val start = Dates.monthStart(month)
                    val end = Dates.monthEnd(month)
                    val same = "$month-${until.takeLast(2)}"
                    when {
                        until >= period.to || same >= end -> Span(start, end, Words.monthName(month))
                        same == start -> Span(start, same, day(same), "on ${day(same)}")
                        else -> Span(start, same, "1–${day(same)}", "by ${day(same)}")
                    }
                }
                is ReportPeriod.Year -> {
                    val start = Dates.of(period.year - 1, 1, 1)
                    if (until >= period.to) {
                        Span(start, Dates.of(period.year - 1, 12, 31), "${period.year - 1}")
                    } else {
                        val same = Dates.addYears(until, -1)
                        Span(start, same, "${period.year - 1} to ${day(same)}", "by ${day(same)} ${period.year - 1}")
                    }
                }
            }

            /** "22 Nov", which no line breaks in two. */
            private fun day(iso: String): String = Words.short(iso).replace(' ', '\u00A0')
        }
    }

    companion object {
        fun of(book: Book, period: ReportPeriod): Before? = of(book.analytics, period, reach(book, period), book.entries.newest.lastOrNull()?.date ?: book.today, book.fx)

        /** The last day a period has anything to say about: its end, or today (or the last entry dated ahead) while it isn't over. */
        private fun reach(book: Book, period: ReportPeriod): String =
            if (period.to <= book.today) period.to else book.analytics.dates(period.from, period.to).fold(Dates.max(book.today, period.from), Dates::max)

        /** `began` is the day of the ledger's first entry: against a month it only knows the end of, everything would be "up 900%". */
        fun of(analytics: Analytics, period: ReportPeriod, until: String, began: String, fx: Conversion): Before? {
            val span = Span.of(period, until)
            val missing = Dates.daysBetween(began, span.from)
            if (missing > Dates.daysBetween(span.to, span.from) / 10 || analytics.dates(span.from, span.to).isEmpty()) return null
            fun totals(kind: CategoryKind) = analytics.categoryTotals(span.from, span.to, fx, kind).associate { it.category.id to it.total }
            return Before(span, analytics.periodSummary(span.from, span.to, fx), totals(CategoryKind.EXPENSE), totals(CategoryKind.INCOME))
        }
    }
}

/** How a figure changed against the period before: by how much, or in words where a percentage says nothing. */
sealed interface Change {
    /** `against` names what it is compared with: "vs Nov". */
    data class Moved(val up: Boolean, val by: String, val against: String) : Change

    /** `brief` is for a list whose title already says what it is compared with. */
    data class Said(val words: String, val brief: String) : Change

    companion object {
        fun of(now: Long, then: Long, before: Before): Change {
            if (then == 0L) return Said("Nothing ${before.span.without}", "Nothing then")
            return moved(Money.percentOf(now - then, abs(then)) ?: 0.0, "%", now == then, before)
        }

        /** The savings rate: in points, as a percentage of a percentage misleads. */
        fun ofRate(now: Double?, then: Double?, before: Before): Change? = if (now == null || then == null) null else moved(now - then, " pts", now == then, before)

        private fun moved(by: Double, unit: String, same: Boolean, before: Before): Change {
            val size = if (same) null else sizeOfChange(by)
            return if (size == null) Said("Same as ${before.span.name}", "Same") else Moved(by > 0, size + unit, "vs ${before.span.name}")
        }
    }
}

/** How large a change of so many percent or points is, in words: "29.4", "50", "345"; null when there is hardly any. */
internal fun sizeOfChange(by: Double): String? {
    val size = abs(by)
    return when {
        size < 0.05 -> null
        // After next to nothing the exact number only looks like a mistake.
        size >= 1000 -> "over 999"
        // From 100 on the decimal says nothing.
        else -> Money.percent(size, if (size >= 99.95) 0 else 1).removeSuffix("%")
    }
}
