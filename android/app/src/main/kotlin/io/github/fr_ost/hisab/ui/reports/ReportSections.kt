package io.github.fr_ost.hisab.ui.reports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.AccountActivity
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Report
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Statement
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.FigureGrid
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.Meter
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.QuietNote
import io.github.fr_ost.hisab.ui.kit.StackedBar
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title

// A report, card by card, in the website's order. Every figure that is made
// of transactions opens them.

/** The transactions of the report's month or year, narrowed further by `change`. */
internal fun ReportView.entries(change: EntryFilter.() -> EntryFilter = { this }): Screen =
    Screen.Activity(EntryFilter(from = report.from, to = report.to).change())

internal fun LazyListScope.report(view: ReportView) {
    val report = view.report
    card("headline") { Headline(view) }
    if (report.statement.leftOut.isNotEmpty()) card("left-out") { LeftOut(report.statement.leftOut) }
    card("statement") { StatementCard(view) }
    if (report.period is ReportPeriod.Month) {
        card("days") { DailySpending(view) }
    } else {
        card("months") { IncomeAndSpending(view) }
        card("saved") { SavedByMonth(view) }
        cardRows("month-list", "Month by month", "What came in, what went out, and what was saved", report.months.size) { MonthRow(report.months[it]) }
    }
    if (report.summary.expenses > 0) {
        card("facts") { WorthKnowing(view) }
        card("scopes") { PersonalAndFamily(view) }
    }
    categories(view, "Spending by category", "No spending in this period", view.spending, EntryKind.SPENDING)
    categories(view, "Income by source", "No income in this period", view.income, EntryKind.INCOME)
    if (report.accounts.isNotEmpty()) {
        cardRows("accounts", "Account activity", "Opening balance, money in and out, and closing balance for the period", report.accounts.size) { AccountRow(report.accounts[it]) }
    }
}

/** Every category with its part of the whole and how it has changed. */
private fun LazyListScope.categories(view: ReportView, title: String, empty: String, lines: List<CategoryLine>, kind: EntryKind) {
    if (lines.isEmpty()) {
        card(title) { Section(title) { Text(empty, style = Hisab.type.body, color = Hisab.colors.textTertiary, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) } }
        return
    }
    val count = Words.count(lines.count { it.category != null }, "category", "categories")
    cardRows(title, title, count + view.before?.let { ", compared with ${it.span.name}" }.orEmpty(), lines.size) { CategoryRow(view, lines[it], kind) }
}

// ---- Pieces --------------------------------------------------------------------

/** A card with a title whose rows run to its edges. */
@Composable
internal fun Section(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    HCard(padding = PaddingValues(top = 16.dp, bottom = 8.dp)) {
        CardTitle(title, subtitle, Modifier.padding(horizontal = 18.dp).padding(bottom = 6.dp))
        content()
    }
}

/** Words and an amount that is never cut, over a quiet line across both; `onClick` shows what the amount is made of. */
@Composable
internal fun AmountRow(
    title: String,
    amount: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    strong: Boolean = false,
    color: Color = Hisab.colors.text,
    leading: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = Hisab.colors
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            WordsAndAmount(
                words = { Text(title, style = if (strong || leading != null) Hisab.type.bodyStrong else Hisab.type.body, color = c.text) },
                amount = { Text(amount, style = Hisab.type.amount, color = color, maxLines = 1, softWrap = false) },
            )
            if (note != null) Phrases(note)
        }
    }
}

/** A quiet note whose phrases ("in ৳92,000 · out ৳85,000") stay whole: one that doesn't fit starts a new line, and only one longer than a line is broken. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Phrases(note: String) {
    note.split("\n").forEach { line ->
        val phrases = line.split(" · ")
        FlowRow {
            phrases.forEachIndexed { index, phrase ->
                // A line may break after a minus sign, unless it is tied to its amount; the dot never has a line of its own.
                val words = phrase.replace("−", "−\u2060")
                Text(if (index < phrases.lastIndex) "$words\u00A0· " else words, style = Hisab.type.small, color = Hisab.colors.textTertiary)
            }
        }
    }
}

/** "↑ 12.5% vs Nov": green when it is good news, red when it isn't. `brief` leaves out what it is compared with. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChangeText(change: Change, upIsGood: Boolean, modifier: Modifier = Modifier, brief: Boolean = false) {
    val c = Hisab.colors
    when (change) {
        is Change.Said -> Text(if (brief) change.brief else change.words, modifier, style = Hisab.type.small, color = c.textTertiary)
        is Change.Moved -> {
            val color = if (change.up == upIsGood) c.positiveText else c.negativeText
            FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (change.up) Lucide.ArrowUpRight else Lucide.ArrowDownRight, contentDescription = if (change.up) "Up" else "Down", tint = color, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(change.by, style = Hisab.type.smallStrong, color = color)
                }
                if (!brief) Text(change.against, style = Hisab.type.small, color = c.textTertiary)
            }
        }
    }
}

/** "12.3%"; a part too small for that isn't nothing. */
internal fun share(percent: Double, amount: Long): String = if (amount > 0 && percent < 0.05) "under 0.1%" else Money.percent(percent)

/** "in ৳92,000 · out ৳85,000". */
internal fun inAndOut(inflow: String, outflow: String): String = "in $inflow · out $outflow"

/** "a", "a and b", "a, b and c". */
internal fun List<String>.inWords(): String = if (size < 2) joinToString() else dropLast(1).joinToString() + " and " + last()

// ---- The figures -----------------------------------------------------------------

@Composable
private fun Headline(view: ReportView) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val s = view.report.summary
    val before = view.before
    fun change(now: Long, then: (Before) -> Long): Change? = before?.let { Change.of(now, then(it), it) }
    fun others(amounts: List<Pair<String, Long>>): String? = amounts.takeIf { it.isNotEmpty() }?.joinToString(" + ") { (currency, amount) -> book.money(amount, currency) }
    val figures = listOf<@Composable () -> Unit>(
        {
            Figure("Income", book.money(s.income), change(s.income) { it.summary.income }, note = others(s.foreignIncome)?.let { "incl. $it" }) {
                nav.open(view.entries { copy(kind = EntryKind.INCOME) })
            }
        },
        {
            val parts = listOfNotNull(if (s.transferExpenses != 0L) "${book.money(s.transferExpenses)} transfers" else null, others(s.foreignExpenses))
            Figure("Spending", book.money(s.expenses), change(s.expenses) { it.summary.expenses }, upIsGood = false, note = if (parts.isEmpty()) null else "incl. ${parts.joinToString(", ")}") {
                nav.open(view.entries { copy(kind = EntryKind.SPENDING) })
            }
        },
        { Figure("Saved", book.money(s.netSavings), change(s.netSavings) { it.summary.netSavings }, color = c.balance(s.netSavings)) { nav.open(view.entries()) } },
        {
            val rate = s.savingsRate
            Figure(
                "Savings rate",
                rate?.let(Money::percent) ?: "—",
                before?.let { Change.ofRate(rate, it.summary.savingsRate, it) },
                color = if (rate != null && rate < 0) c.negativeText else c.text,
                note = if (rate == null) "No income" else null,
            )
        },
    )
    val longest = rememberTextMeasurer().let { measurer -> listOf(s.income, s.expenses, s.netSavings).maxOf { measurer.measure(book.money(it), Hisab.type.figure, maxLines = 1).size.width } }
    HCard(padding = PaddingValues(0.dp)) {
        BoxWithConstraints {
            // Side by side a long amount is set smaller. Before it gets smaller than the words around it, each figure has a line of its own.
            val room = with(LocalDensity.current) { (maxWidth / 2 - 36.dp).toPx() }
            if (longest * 0.65f <= room) {
                FigureGrid(figures)
            } else {
                Column {
                    figures.forEachIndexed { index, figure ->
                        if (index > 0) Hairline()
                        Box(Modifier.padding(horizontal = 18.dp, vertical = 15.dp)) { figure() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, change: Change?, upIsGood: Boolean = true, color: Color = Hisab.colors.text, note: String? = null, onClick: (() -> Unit)? = null) {
    val c = Hisab.colors
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(Hisab.small).clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})) {
        Text(label, style = Hisab.type.small, color = c.textTertiary)
        Box(Modifier.padding(vertical = 1.dp), contentAlignment = Alignment.CenterStart) {
            // As tall as the figure beside it, also when one is set smaller or has no ৳ in it: what is under them lines up.
            Text("৳", style = Hisab.type.figure, color = Color.Transparent, modifier = Modifier.clearAndSetSemantics {})
            FitText(value, Hisab.type.figure, color = color)
        }
        if (change != null) ChangeText(change, upIsGood)
        if (note != null) QuietNote(note)
    }
}

/** What isn't in any figure for want of an exchange rate, and how to put it in. */
@Composable
private fun LeftOut(currencies: List<Statement.LeftOut>) {
    val book = LocalBook.current
    val nav = LocalNav.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        currencies.forEach { left ->
            Note("${left.currency} has no exchange rate, so this report leaves out ${left.inWords { book.money(it, left.currency) }}.", NoteTone.WARNING, Lucide.Coins) {
                HButton("Add a rate", { nav.open(Sheet.EditRate(left.currency)) }, kind = ButtonKind.SECONDARY, compact = true)
            }
        }
    }
}

internal fun Statement.LeftOut.inWords(money: (Long) -> String): String = listOfNotNull(
    if (income != 0L) "${money(income)} of income" else null,
    if (spending != 0L) "${money(spending)} of spending" else null,
    if (closing != 0L) "${money(closing)} in your accounts" else null,
).inWords()

// ---- The statement ----------------------------------------------------------------

/** From the opening to the closing balance: the lines between add up to the difference. */
@Composable
private fun StatementCard(view: ReportView) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val report = view.report
    val s = report.summary
    val statement = report.statement
    Section("Statement", report.label) {
        AmountRow("Opening balance", book.money(statement.opening), note = view.openingNote(), strong = true, color = c.balance(statement.opening))
        statement.changes.forEach { change ->
            Hairline(inset = 18.dp)
            AmountRow(
                change.kind.title,
                book.money(change.amount, sign = Money.Sign.ALWAYS),
                note = report.noteFor(change.kind) { book.money(it) },
                color = if (change.kind == Statement.Kind.INCOME) c.signed(change.amount) else c.text,
                onClick = when (change.kind) {
                    Statement.Kind.INCOME -> ({ nav.open(view.entries { copy(kind = EntryKind.INCOME) }) })
                    Statement.Kind.SPENDING -> ({ nav.open(view.entries { copy(kind = EntryKind.SPENDING) }) })
                    Statement.Kind.STAYED -> ({ nav.open(view.entries { copy(countedTransfers = true) }) })
                    else -> null
                },
            )
        }
        Hairline(inset = 18.dp)
        AmountRow("Closing balance", book.money(statement.closing), note = view.closingNote(book), strong = true, color = c.balance(statement.closing))
        if (s.transferCount > 0) {
            Text("Not counted as income or spending", style = Hisab.type.label, color = c.textTertiary, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp))
            AmountRow(
                "Transfers between accounts",
                book.money(s.transfers),
                note = "${Words.count(s.transferCount, "move")} between your own accounts",
                color = c.textSecondary,
                onClick = { nav.open(view.entries { copy(kind = EntryKind.TRANSFER) }) },
            )
        }
        if (report.rates.isNotEmpty()) {
            Text(
                "Totals are in ${report.currency}; other currencies count at your exchange rates (${report.ratesInWords()}).",
                style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
    }
}

/** What a line of the statement is; the spending also says how much of it was transfers. */
internal fun Report.noteFor(kind: Statement.Kind, money: (Long) -> String): String = when {
    kind != Statement.Kind.SPENDING -> kind.note
    summary.transferExpenses == 0L -> "Everything recorded as an expense"
    else -> "${money(summary.directExpenses)} in expenses and ${money(summary.transferExpenses)} in transfers counted as expense"
}

internal fun ReportView.openingNote(): String = "At the start of ${Words.medium(report.from)}"

internal fun ReportView.closingNote(book: Book): String = when {
    report.to <= book.today -> "At the end of ${Words.medium(report.to)}"
    ahead == 0 -> "As of ${Words.medium(book.today)}"
    else -> "At the end of ${Words.medium(report.to)}, with ${Words.count(ahead, "transaction")} dated ahead"
}

/** "$1 = ৳122.45", which no line breaks in two. */
internal fun Report.ratesInWords(): String =
    rates.joinToString(", ") { (code, rate) -> "${Money.symbol(code)}1\u00A0=\u00A0${Money.symbol(currency)}$rate" }

// ---- What stands out ---------------------------------------------------------------

@Composable
private fun WorthKnowing(view: ReportView) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    Section("Worth knowing") {
        view.highestDay?.let { day ->
            AmountRow(
                "Highest day", book.money(day.spent), note = "${Words.day(day.date, book.today)} · ${Words.count(day.count, "transaction")}",
                leading = { IconBadge(Lucide.CalendarDays, c.palette("blue")) },
                onClick = { nav.open(view.entries { copy(kind = EntryKind.SPENDING, from = day.date, to = day.date) }) },
            )
        }
        view.report.highestMonth?.let { month ->
            AmountRow(
                "Highest month", book.money(month.expenses), note = Words.month(month.month),
                leading = { IconBadge(Lucide.CalendarDays, c.palette("blue")) },
                onClick = { nav.open(Screen.Reports(month.month)) },
            )
        }
        view.spending.firstOrNull { it.category != null }?.let { line ->
            AmountRow(
                "Largest category", book.money(line.total), note = "${line.category?.name} · ${share(line.share, line.total)} of spending",
                leading = { CategoryBadge(line.category) },
                onClick = { nav.open(view.entries { copy(kind = EntryKind.SPENDING, categoryId = line.category?.id) }) },
            )
        }
        view.largest?.let { (entry, worth) ->
            val currency = book.account(entry.accountId)?.currency ?: book.base
            AmountRow(
                "Largest expense", book.money(worth),
                note = listOfNotNull(book.title(entry), Words.day(entry.date, book.today), if (currency != book.base) book.money(entry.amount, currency) else null).joinToString(" · "),
                leading = { IconBadge(Lucide.Receipt, c.palette("slate")) },
                onClick = { nav.open(Sheet.EditEntry(entry.id)) },
            )
        }
    }
}

// ---- Where it went ------------------------------------------------------------------

@Composable
private fun PersonalAndFamily(view: ReportView) {
    val nav = LocalNav.current
    val book = LocalBook.current
    Section("Personal and Family") {
        StackedBar(
            view.scopes.map { scopeColor(it.scope) to it.total },
            Modifier.padding(horizontal = 18.dp, vertical = 6.dp).clearAndSetSemantics { contentDescription = view.scopes.joinToString(", ") { "${Words.scope(it.scope)} ${share(it.share, it.total)}" } },
        )
        view.scopes.forEachIndexed { index, part ->
            if (index > 0) Hairline(Modifier.padding(vertical = 6.dp), inset = 18.dp)
            AmountRow(
                Words.scope(part.scope), book.money(part.total), strong = true,
                note = if (part.count == 0) "Nothing spent" else "${share(part.share, part.total)} of spending · ${Words.count(part.count, "transaction")}",
                leading = { ColorDot(scopeColor(part.scope), size = 10.dp) },
                onClick = if (part.count == 0) null else ({ nav.open(view.entries { copy(kind = EntryKind.SPENDING, scope = part.scope) }) }),
            )
            part.top.forEach { total ->
                SmallRow(total.category.name, book.money(total.total), Hisab.colors.palette(total.category.color)) {
                    nav.open(view.entries { copy(kind = EntryKind.SPENDING, scope = part.scope, categoryId = total.category.id) })
                }
            }
            if (part.others != 0L) SmallRow(if (part.otherCount > 0) Words.count(part.otherCount, "other category", "other categories") else "Without a category", book.money(part.others), Hisab.colors.textQuaternary)
        }
    }
}

@Composable
private fun SmallRow(name: String, amount: String, color: Color, onClick: (() -> Unit)? = null) {
    val c = Hisab.colors
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(23.dp))
        ColorDot(color, size = 7.dp)
        Spacer(Modifier.width(10.dp))
        WordsAndAmount(
            Modifier.weight(1f),
            words = { Text(name, style = Hisab.type.small, color = c.textSecondary) },
            amount = { Text(amount, style = Hisab.type.smallAmount, color = c.text, maxLines = 1, softWrap = false) },
        )
    }
}

/** A category's part of the spending or the income; it opens its transactions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryRow(view: ReportView, line: CategoryLine, kind: EntryKind) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val onClick = line.category?.let { category -> { nav.open(view.entries { copy(kind = kind, categoryId = category.id) }) } }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(line.category)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            WordsAndAmount(
                words = { Text(line.category?.name ?: "Without a category", style = Hisab.type.bodyStrong, color = c.text) },
                amount = { Text(book.money(line.total), style = Hisab.type.amount, color = c.text, maxLines = 1, softWrap = false) },
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Text("${share(line.share, line.total)} · ${Words.count(line.count, "transaction")}", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(end = 10.dp))
                if (line.change != null) ChangeText(line.change, upIsGood = kind == EntryKind.INCOME, brief = true)
            }
            Meter((line.share / 100).toFloat(), c.palette(line.category?.color), Modifier.padding(top = 5.dp).clearAndSetSemantics {}, height = 4.dp)
        }
    }
}

// ---- Accounts ------------------------------------------------------------------------

/** An account in its own currency: what it held, what moved it, and what it held at the end. */
@Composable
private fun AccountRow(a: AccountActivity) {
    val nav = LocalNav.current
    val book = LocalBook.current
    fun money(amount: Long, sign: Money.Sign = Money.Sign.NEGATIVE) = book.money(amount, a.account.currency, sign)
    val note = listOfNotNull(
        "Opened at ${money(a.opening)}" + if (a.account.isActive) "" else " · inactive",
        if (a.inflow == 0L && a.outflow == 0L) "nothing in or out" else inAndOut(money(a.inflow), money(a.outflow)),
        if (a.corrections != 0L) "corrected ${money(a.corrections, Money.Sign.ALWAYS)}" else null,
    ).joinToString("\n")
    AmountRow(a.account.name, money(a.closing), note = note, color = Hisab.colors.balance(a.closing), leading = { AccountBadge(a.account) }, onClick = { nav.open(Screen.Account(a.account.id)) })
}
