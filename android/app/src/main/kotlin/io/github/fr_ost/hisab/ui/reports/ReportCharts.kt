package io.github.fr_ost.hisab.ui.reports

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.MonthPoint
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.kit.BarChart
import io.github.fr_ost.hisab.ui.kit.ChartLegend
import io.github.fr_ost.hisab.ui.kit.ChartRow
import io.github.fr_ost.hisab.ui.kit.ChartTip
import io.github.fr_ost.hisab.ui.kit.SignedBarChart
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.theme.Hisab

// The charts of a report. A touch shows a bar's figures, and under the chart
// a link to what is behind it: the day's transactions, the month's report.

/** The bar that is touched; another month or year starts with none. */
@Composable
private fun rememberTouched(view: ReportView): MutableState<Int?> = rememberSaveable(view.report.period.key) { mutableStateOf(null) }

@Composable
private fun <T : Any> LeadsTo(touched: T?, words: (T) -> String, onOpen: (T) -> Unit) {
    AnimatedContent(touched, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(90)) }, contentKey = { it != null }, label = "touched bar") { shown ->
        if (shown != null) TextLink(words(shown), { onOpen(shown) }, Modifier.padding(horizontal = 14.dp))
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))

/** Which months an average is over, unless that is all of them: " from May to November". */
private fun ReportView.monthsInWords(): String = when (monthsOver.size) {
    12 -> ""
    1 -> " in ${Words.month(monthsOver.single()).substringBefore(' ')}"
    else -> " from ${Words.month(monthsOver.first()).substringBefore(' ')} to ${Words.month(monthsOver.last()).substringBefore(' ')}"
}

/** To whole taka: an average is no exact amount. */
private fun rounded(minor: Long): Long = if (minor < 1000) minor else (minor + 50) / 100 * 100

@Composable
internal fun DailySpending(view: ReportView) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val days = view.report.daily
    val touched = rememberTouched(view)
    Section("Daily spending", view.report.label) {
        if (view.report.summary.expenses == 0L) {
            Quiet("No spending in this period")
            return@Section
        }
        val average = buildString {
            append("On average ${book.money(rounded(view.dailyAverage))} a day")
            if (view.quietDays > 0) append(", and nothing at all on ${Words.count(view.quietDays, "day")}")
            append(".")
        }
        val highest = view.highestDay?.let { "The highest is ${book.money(it.spent)} on ${Words.long(it.date)}. " }.orEmpty()
        BarChart(
            values = remember(view) { days.map { listOf(it.second) } },
            colors = listOf(c.chartExpense),
            axis = { book.short(it) },
            label = remember { { day -> "${day + 1}" } },
            description = "Spending on each day of ${view.report.label}. $highest$average",
            tip = { index -> days.getOrNull(index)?.let { (date, spent) -> ChartTip(Words.long(date), listOf(ChartRow("Spent", book.money(spent), c.chartExpense))) } },
            modifier = Modifier.padding(horizontal = 18.dp),
            maxBar = 16.dp,
            strongLabel = days.indexOfFirst { it.first == book.today }.takeIf { it >= 0 },
            touched = touched,
        )
        Quiet(average)
        LeadsTo(touched.value?.let(days::getOrNull)?.takeIf { it.second > 0 }, { "See the transactions of ${Words.short(it.first)}" }) { (date, _) ->
            nav.open(view.entries { copy(kind = EntryKind.SPENDING, from = date, to = date) })
        }
    }
}

@Composable
private fun monthLabel(months: List<MonthPoint>): (Int) -> String? = remember(months) { { index -> months.getOrNull(index)?.let { Words.monthName(it.month) } } }

@Composable
internal fun IncomeAndSpending(view: ReportView) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val months = view.report.months
    val s = view.report.summary
    val touched = rememberTouched(view)
    Section("Income and spending", "By month") {
        ChartLegend(listOf("Income" to c.chartIncome, "Spending" to c.chartExpense), Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp))
        BarChart(
            values = remember(view) { months.map { listOf(it.income, it.expenses) } },
            colors = listOf(c.chartIncome, c.chartExpense),
            axis = { book.short(it) },
            label = monthLabel(months),
            description = "Income and spending by month in ${view.report.label}: ${book.money(s.income)} came in and ${book.money(s.expenses)} went out" +
                view.report.highestMonth?.let { ", the most in ${Words.month(it.month)} with ${book.money(it.expenses)}" }.orEmpty() + ".",
            tip = { index ->
                months.getOrNull(index)?.let {
                    ChartTip(Words.month(it.month), listOf(ChartRow("Income", book.money(it.income), c.chartIncome), ChartRow("Spending", book.money(it.expenses), c.chartExpense), ChartRow("Saved", book.money(it.savings))))
                }
            },
            modifier = Modifier.padding(horizontal = 18.dp),
            touched = touched,
        )
        if (view.monthlyAverage > 0) Quiet("On average ${book.money(rounded(view.monthlyAverage))} was spent a month${view.monthsInWords()}.")
        LeadsTo(touched.value?.let(months::getOrNull), { "Open the report of ${Words.month(it.month)}" }) { nav.open(Screen.Reports(it.month)) }
    }
}

@Composable
internal fun SavedByMonth(view: ReportView) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val months = view.report.months
    val over = months.filter { it.savings < 0 }
    val touched = rememberTouched(view)
    Section("Saved each month", "Income minus spending") {
        ChartLegend(listOfNotNull("Saved" to c.positive, if (over.isEmpty()) null else "Overspent" to c.negative), Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp))
        SignedBarChart(
            values = remember(view) { months.map { it.savings } },
            axis = { book.short(it) },
            label = monthLabel(months),
            description = "What was saved each month in ${view.report.label}: ${book.money(view.report.summary.netSavings)} in all. " +
                if (over.isEmpty()) "No month was overspent." else "Overspent in ${over.map { Words.month(it.month) }.inWords()}.",
            tip = { index ->
                months.getOrNull(index)?.let {
                    ChartTip(
                        Words.month(it.month),
                        listOf(
                            if (it.savings < 0) ChartRow("Overspent", book.money(-it.savings), c.negative) else ChartRow("Saved", book.money(it.savings), c.positive),
                            ChartRow("Savings rate", it.savingsRate?.let(Money::percent) ?: "—"),
                        ),
                    )
                }
            },
            modifier = Modifier.padding(horizontal = 18.dp),
            touched = touched,
        )
        if (over.isNotEmpty()) Quiet("More was spent than earned in ${over.map { Words.month(it.month).substringBefore(' ') }.inWords()}.")
        LeadsTo(touched.value?.let(months::getOrNull), { "Open the report of ${Words.month(it.month)}" }) { nav.open(Screen.Reports(it.month)) }
    }
}

/** The charts' figures in a list; a month opens its own report. */
@Composable
internal fun MonthRow(m: MonthPoint) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val nothing = m.income == 0L && m.expenses == 0L
    AmountRow(
        Words.month(m.month),
        if (nothing) "—" else book.money(m.savings, sign = Money.Sign.ALWAYS),
        note = if (nothing) "No income or spending" else inAndOut(book.money(m.income), book.money(m.expenses)),
        color = if (nothing) c.textTertiary else if (m.savings < 0) c.negativeText else c.signed(m.savings),
        onClick = { nav.open(Screen.Reports(m.month)) },
    )
}
