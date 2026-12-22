package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.theme.Hisab

/**
 * The month at a glance: income, spending, what was saved and the share of
 * income that is, each with how it moved against the month before. A figure
 * opens the transactions it is made of; the definitions are one tap away.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MonthCard(figures: OverviewFigures, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    var explaining by rememberSaveable { mutableStateOf(false) }
    val month = figures.month
    val now = figures.now
    val before = figures.before
    val current = month == book.month
    val inMonth = EntryFilter().inMonth(month)
    val vs = "vs ${Words.monthName(before.from.take(7))}"
    val nothing = if (current) "Nothing last month" else "Nothing the month before"
    val same = if (current) "Same as last month" else "Same as the month before"

    @Composable
    fun Moved(change: Change) = ChangeLine(change, vs, nothing, same)

    HCard(modifier, padding = PaddingValues(0.dp)) {
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(Words.month(month), style = Hisab.type.label, color = c.textSecondary, modifier = Modifier.semantics { heading() })
            Row(
                Modifier.outset(8.dp).clip(Hisab.small).clickable(role = Role.Button) { explaining = true }.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Info, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("How these are calculated", style = Hisab.type.label, color = c.textTertiary)
            }
        }
        Hairline()
        if (figures.count == 0) {
            NothingRecorded(figures)
            return@HCard
        }
        TwoByTwo(
            { quarter ->
                Figure("Income", book.money(now.income), "See the income", { nav.open(Screen.Activity(inMonth.copy(kind = EntryKind.INCOME))) }, quarter) {
                    Moved(Change.of(now.income, before.income, upIsGood = true))
                    Including(now.foreignIncome, figures.uncountedIncome)
                }
            },
            { quarter ->
                Figure("Spending", book.money(now.expenses), "See the spending", { nav.open(Screen.Activity(inMonth.copy(kind = EntryKind.SPENDING))) }, quarter) {
                    Moved(Change.of(now.expenses, before.expenses, upIsGood = false))
                    if (now.transferExpenses != 0L) Quiet("incl. ${book.money(now.transferExpenses)} transfers")
                    Including(now.foreignExpenses, figures.uncountedSpending)
                }
            },
            { quarter ->
                Figure("Saved", book.money(now.netSavings), "See the month's transactions", { nav.open(Screen.Activity(inMonth)) }, quarter, c.balance(now.netSavings)) {
                    Moved(Change.of(now.netSavings, before.netSavings, upIsGood = true))
                }
            },
            { quarter ->
                val rate = now.savingsRate
                val rateBefore = before.savingsRate
                Figure("Savings rate", rate?.let { Money.percent(it) } ?: "—", "See the month's report", { nav.open(Screen.Reports(month)) }, quarter, if (rate != null && rate < 0) c.negativeText else c.text) {
                    when {
                        rate == null -> Quiet(if (current) "No income this month" else "No income that month")
                        rateBefore != null -> Moved(Change.ofRate(rate, rateBefore))
                    }
                }
            },
        )
    }
    if (explaining) Definitions(figures) { explaining = false }
}

/** Four parts in two rows between hairlines; with very large letters on a narrow phone, where half the width can't hold an amount, one under the other. */
@Composable
private fun TwoByTwo(vararg parts: @Composable (Modifier) -> Unit) {
    val density = LocalDensity.current
    val width = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    if (width / density.fontScale < 230.dp) {
        parts.forEachIndexed { i, part ->
            if (i > 0) Hairline()
            part(Modifier.fillMaxWidth())
        }
        return
    }
    parts.toList().chunked(2).forEachIndexed { i, (first, second) ->
        if (i > 0) Hairline()
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            first(Modifier.weight(1f).fillMaxHeight())
            Box(Modifier.width(1.dp).fillMaxHeight().background(Hisab.colors.border))
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** One of the four: all of its quarter can be tapped. */
@Composable
private fun Figure(label: String, value: String, action: String, onClick: () -> Unit, quarter: Modifier, color: Color = Hisab.colors.text, notes: @Composable ColumnScope.() -> Unit) {
    Column(
        quarter.clickable(onClickLabel = action, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = Hisab.type.small, color = Hisab.colors.textTertiary)
        FitText(value, Hisab.type.figure, Modifier.evenLine(), color = color)
        notes()
    }
}

/** As tall with a ৳, which most phones draw from a taller font, as without: what stands below lines up in both columns. */
private fun Modifier.evenLine(): Modifier = layout { measurable, constraints ->
    val text = measurable.measure(constraints)
    val above = 20.sp.roundToPx()
    val baseline = text[FirstBaseline]
    val top = if (baseline == AlignmentLine.Unspecified) 0 else (above - baseline).coerceAtLeast(0)
    layout(text.width, maxOf(above + 9.sp.roundToPx(), top + text.height)) { text.place(0, top) }
}

@Composable
private fun Quiet(text: String) = Text(text, style = Hisab.type.small, color = Hisab.colors.textTertiary)

/** What came in or went out in other currencies: counted at their rates, or left out for want of one. */
@Composable
private fun Including(counted: List<Pair<String, Long>>, leftOut: List<Pair<String, Long>>) {
    val book = LocalBook.current
    if (counted.isNotEmpty()) Quiet("incl. ${counted.joinToString(" + ") { (currency, amount) -> book.money(amount, currency) }}")
    if (leftOut.isNotEmpty()) Quiet("without ${leftOut.joinToString(" + ") { (currency, amount) -> book.money(amount, currency) }}: no rate")
}

/**
 * "↗ 29.4% vs Nov", green when that is good and red when it isn't; the arrow
 * is spoken too. One text, which only breaks before "vs": the height of its
 * quarter is asked for before it is laid out, and only a text answers exactly.
 */
@Composable
private fun ChangeLine(change: Change, vs: String, nothing: String, same: String) {
    val c = Hisab.colors
    when (change) {
        Change.NothingBefore -> Quiet(nothing)
        Change.Same -> Quiet(same)
        is Change.By -> {
            val tone = if (change.good) c.positiveText else c.negativeText
            val arrow = InlineTextContent(Placeholder(16.sp, 14.sp, PlaceholderVerticalAlign.TextCenter)) {
                Icon(if (change.up) Lucide.ArrowUpRight else Lucide.ArrowDownRight, contentDescription = null, tint = tone, modifier = Modifier.fillMaxHeight())
            }
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = tone, fontWeight = FontWeight.Medium)) {
                        appendInlineContent("arrow", if (change.up) "Up " else "Down ")
                        append(change.size.unbroken())
                    }
                    append(" ${vs.unbroken()}")
                },
                style = Hisab.type.small,
                color = c.textTertiary,
                inlineContent = mapOf("arrow" to arrow),
            )
        }
    }
}

/** A month without a single transaction: words, not zeros. */
@Composable
private fun NothingRecorded(figures: OverviewFigures) {
    val book = LocalBook.current
    val nav = LocalNav.current
    val first = figures.first
    val name = Words.month(figures.month)
    if (first != null && figures.month < first) {
        EmptyState(Lucide.CalendarClock, "Nothing in $name", "Your first transaction is from ${Words.month(first)}. Older ones can still be added.")
    } else {
        EmptyState(
            Lucide.Receipt,
            if (figures.month == book.month) "Nothing recorded this month yet" else "Nothing recorded in $name",
            "Add what you spend, earn and move, also from days that have passed.",
            action = { HButton("Add transaction", { nav.open(Sheet.NewEntry()) }, icon = Lucide.Plus, compact = true) },
        )
    }
}

/** What each figure counts, in the website's words. */
@Composable
private fun Definitions(figures: OverviewFigures, onClose: () -> Unit) {
    val book = LocalBook.current
    val nav = LocalNav.current
    val now = figures.now
    val time = if (figures.month == book.month) "this month" else "in ${Words.month(figures.month)}"
    HSheet("How these are calculated", onClose) { close ->
        Definition("Income", "Everything recorded as income.")
        Definition("Spending", "Expenses, plus transfers you marked “count as expense”${if (now.transferExpenses != 0L) " (${book.money(now.transferExpenses)} $time)" else ""}.")
        Definition("Transfers", "Moving money between your own accounts (${book.money(now.transfers)} $time) changes balances, not spending.")
        Definition("Saved and savings rate", "Income minus spending, and that as a share of income.")
        Hairline()
        Gap(14)
        Text(
            "Totals are in ${book.base}; other currencies count at your rates. Corrections from balance updates are not counted as income or spending.",
            style = Hisab.type.small, color = Hisab.colors.textTertiary,
        )
        if (book.currencies.foreign.isNotEmpty()) EndLink("Your rates") { nav.open(Screen.Rates); close() }
    }
}

@Composable
private fun Definition(term: String, meaning: String) {
    Text(term, style = Hisab.type.bodyStrong, color = Hisab.colors.text)
    Text(meaning, style = Hisab.type.body, color = Hisab.colors.textSecondary)
    Gap(14)
}
