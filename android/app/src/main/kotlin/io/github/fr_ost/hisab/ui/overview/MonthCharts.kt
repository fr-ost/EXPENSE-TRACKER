package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.kit.BarChart
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ChartLegend
import io.github.fr_ost.hisab.ui.kit.ChartLine
import io.github.fr_ost.hisab.ui.kit.ChartRow
import io.github.fr_ost.hisab.ui.kit.ChartTip
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.LineChart
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlin.math.abs

/** Income and spending side by side for the twelve months up to this one. The month touched says its figures, and its report is one tap further. */
@Composable
internal fun CashFlowCard(figures: OverviewFigures, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val series = figures.series
    val touched = remember(figures) { mutableStateOf<Int?>(null) }
    val month = touched.value?.let { series.getOrNull(it)?.month } ?: figures.month
    HCard(modifier, padding = ENDS_IN_LINK) {
        CardTitle("Cash flow", if (figures.month == book.month) "Income and spending, last 12 months" else "Income and spending, 12 months to ${Words.month(figures.month)}")
        ChartLegend(listOf("Income" to c.chartIncome, "Spending" to c.chartExpense), Modifier.padding(top = 14.dp, bottom = 8.dp))
        BarChart(
            values = series.map { listOf(it.income, it.expenses) },
            colors = listOf(c.chartIncome, c.chartExpense),
            axis = { book.short(it) },
            label = { Words.monthName(series[it].month) },
            description = cashFlowInWords(book, figures),
            tip = {
                val point = series[it]
                ChartTip(
                    Words.month(point.month),
                    listOf(
                        ChartRow("Income", book.money(point.income), c.chartIncome),
                        ChartRow("Spending", book.money(point.expenses), c.chartExpense),
                        ChartRow("Saved", book.money(point.savings)),
                    ),
                )
            },
            strongLabel = series.lastIndex,
            touched = touched,
        )
        EndLink("Report for ${Words.month(month)}") { nav.open(Screen.Reports(month)) }
    }
}

/** The bars for someone who can't see them: every month that had anything. */
private fun cashFlowInWords(book: Book, figures: OverviewFigures): String = buildString {
    append("Income and spending by month.")
    figures.series.filter { it.income != 0L || it.expenses != 0L }.forEach {
        append(" ${Words.month(it.month)}: income ${book.money(it.income)}, spending ${book.money(it.expenses)}.")
    }
}

/** What had been spent by each day, against the month before: "am I spending faster than usual?", in words first. */
@Composable
internal fun PaceCard(figures: OverviewFigures, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val book = LocalBook.current
    val pace = figures.pace
    val earlier = Dates.shiftMonth(figures.month, -1)
    val names = Words.monthShort(figures.month) to Words.monthShort(earlier)
    val more = pace.spent - pace.spentBefore
    // The same day of the month before, or its last when it is shorter.
    val against = if (pace.isOver) "in ${Words.month(earlier).unbroken()}" else "by ${Words.short(Dates.min(Dates.addDays(Dates.monthStart(earlier), pace.now.size - 1L), Dates.monthEnd(earlier))).unbroken()}"
    HCard(modifier) {
        CardTitle("Spending pace", "Running total by day, against ${if (pace.isOver) "the month before" else "last month"}")
        Text(
            buildAnnotatedString {
                when {
                    pace.isFirst -> append("Nothing was spent in ${Words.month(earlier)}")
                    more == 0L -> append("As much as $against")
                    else -> {
                        withStyle(SpanStyle(color = if (more > 0) c.negativeText else c.positiveText, fontWeight = FontWeight.Medium)) { append("${book.money(abs(more))} ${if (more > 0) "more" else "less"}") }
                        append(" than $against")
                    }
                }
            },
            style = Hisab.type.body,
            color = c.textSecondary,
            modifier = Modifier.padding(top = 12.dp),
        )
        ChartLegend(listOf(names.first to c.chartExpense, names.second to c.chartMuted), Modifier.padding(top = 10.dp, bottom = 8.dp))
        LineChart(
            lines = listOf(
                ChartLine(List(pace.days) { pace.before.getOrNull(it) }, c.chartMuted, strong = false),
                ChartLine(List(pace.days) { pace.now.getOrNull(it) }, c.chartExpense),
            ),
            axis = { book.short(it) },
            label = { "${it + 1}" },
            description = paceInWords(book, figures, earlier),
            tip = {
                ChartTip(
                    "Day ${it + 1}",
                    listOfNotNull(
                        pace.now.getOrNull(it)?.let { spent -> ChartRow(names.first, book.money(spent), c.chartExpense) },
                        pace.before.getOrNull(it)?.let { spent -> ChartRow(names.second, book.money(spent), c.chartMuted) },
                    ),
                )
            },
        )
    }
}

private fun paceInWords(book: Book, figures: OverviewFigures, earlier: String): String {
    val pace = figures.pace
    val whole = "In all of ${Words.month(earlier)}: ${book.money(pace.before.lastOrNull() ?: 0L)}."
    if (pace.isOver) return "Spending by day. In all of ${Words.month(figures.month)}: ${book.money(pace.spent)}. $whole"
    return "Spending by day. By day ${pace.now.size} of ${Words.month(figures.month)}: ${book.money(pace.spent)}. By the same day the month before: ${book.money(pace.spentBefore)}. $whole"
}
