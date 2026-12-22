package io.github.fr_ost.hisab.core

/** The month or year a report is about. */
sealed interface ReportPeriod {
    val from: String
    val to: String

    data class Month(val month: String) : ReportPeriod {
        override val from get() = Dates.monthStart(month)
        override val to get() = Dates.monthEnd(month)
    }

    data class Year(val year: Int) : ReportPeriod {
        override val from get() = Dates.of(year, 1, 1)
        override val to get() = Dates.of(year, 12, 31)
    }

    /** "2026-09" or "2026": in file names. */
    val key: String get() = when (this) {
        is Month -> month
        is Year -> year.toString().padStart(4, '0')
    }
}

/**
 * Everything a report says about a month or a year: the screen, the PDF and
 * the Excel file are all written from this one object, so they always agree
 * (the website's src/lib/server/services/reports.ts).
 */
data class Report(
    val period: ReportPeriod,
    val label: String,
    val currency: String,
    /** Other currencies counted, at these rates (main-currency units for one). */
    val rates: List<Pair<String, String>>,
    val summary: PeriodSummary,
    /** Year reports: one point a month (the current year up to this month, or the last one with entries). */
    val months: List<MonthPoint>,
    /** Month reports: spending on each day. */
    val daily: List<Pair<String, Long>>,
    val categories: List<CategoryTotal>,
    val incomeCategories: List<CategoryTotal>,
    val scopes: List<ScopeTotal>,
    val scopeCategories: Map<ExpenseScope, List<CategoryTotal>>,
    /** Accounts used in the period, active ones, and any that isn't empty. */
    val accounts: List<AccountActivity>,
    val highestMonth: MonthPoint?,
    /** From what you had at the start to what you had at the end. */
    val statement: Statement,
    /** Entries in the period, whatever they are and whatever their currency. */
    val count: Int,
) {
    val from: String get() = period.from
    val to: String get() = period.to
    val title: String get() = if (period is ReportPeriod.Month) "Monthly report — $label" else "Annual report — $label"

    /** Nothing at all was recorded in the period. */
    val isEmpty: Boolean get() = count == 0 && summary.adjustments == 0L

    companion object {
        fun build(analytics: Analytics, period: ReportPeriod, fx: Conversion, today: String): Report {
            val from = period.from
            val to = period.to
            val thisMonth = Dates.monthOf(today)
            val yearToDate = period is ReportPeriod.Year && from.take(4) == today.take(4)
            val dates = analytics.dates(from, to)
            val months = if (period is ReportPeriod.Year) {
                // Later months only when something is dated in them already, so the months add up to the year.
                val last = if (yearToDate) dates.fold(thisMonth) { latest, date -> Dates.max(latest, Dates.monthOf(date)) } else Dates.monthOf(to)
                analytics.monthlySeries(Dates.monthOf(from), last, fx)
            } else {
                emptyList()
            }
            return Report(
                period = period,
                label = when (period) {
                    is ReportPeriod.Month -> Words.month(period.month)
                    is ReportPeriod.Year -> if (yearToDate) "${period.year} (year to date)" else period.year.toString()
                },
                currency = fx.base,
                rates = fx.rates.filterKeys { it != fx.base }.toList().sortedBy { it.first },
                summary = analytics.periodSummary(from, to, fx),
                months = months,
                daily = if (period is ReportPeriod.Month) analytics.dailySpending(from, to, fx) else emptyList(),
                categories = analytics.categoryTotals(from, to, fx),
                incomeCategories = analytics.categoryTotals(from, to, fx, CategoryKind.INCOME),
                scopes = analytics.scopeTotals(from, to, fx),
                scopeCategories = ExpenseScope.entries.associateWith { analytics.categoryTotals(from, to, fx, CategoryKind.EXPENSE, it) },
                accounts = analytics.accountActivity(from, to).filter { it.account.isActive || it.transactionCount > 0 || it.opening != 0L || it.closing != 0L },
                highestMonth = months.filter { it.expenses > 0 }.maxWithOrNull(compareBy<MonthPoint> { it.expenses }.thenByDescending { it.month }),
                statement = analytics.statement(from, to, fx),
                count = dates.size,
            )
        }
    }
}
