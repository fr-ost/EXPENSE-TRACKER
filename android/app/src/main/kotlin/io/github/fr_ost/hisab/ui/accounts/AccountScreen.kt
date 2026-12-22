package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountSummary
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.defaultColor
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.EntryRow
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.BalanceChart
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ChartRow
import io.github.fr_ost.hisab.ui.kit.ChartTip
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.FigureLine
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.cramped
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title

/** How many of an account's transactions its page lists; Activity has all of them. */
private const val LISTED = 40

/** One account: what it holds and how that moved, its balance updates, and what was recorded on it. */
@Composable
fun AccountScreen(id: String) {
    val app = LocalApp.current
    val book = LocalBook.current
    val nav = LocalNav.current
    val c = Hisab.colors
    val data by app.repository.data.collectAsStateWithLifecycle()
    val recorded = data?.accounts?.firstOrNull { it.id == id && !it.deleted }
    LaunchedEffect(data != null && recorded == null) { if (data != null && recorded == null) nav.back() }
    val summary = book.summary(id)
    // Deleted: the page is on its way back. Just made: its balance is a moment behind.
    if (summary == null || recorded == null) return Page(recorded?.name.orEmpty()) {}

    val account = summary.account
    val own = remember(book, id) { book.entries.newest.filter { it.accountId == id || it.toAccountId == id } }
    val days = remember(own) { own.take(LISTED).groupBy { it.date }.toList() }
    val updates = remember(book, id) { book.ledger.balanceUpdates(id) }
    // The one made with the account says no more than its opening balance.
    val onlyFirst = updates.size == 1 && Edits.firstUpdate(book.live, account)?.id == updates.first().checkpoint.id
    val moved = own.isNotEmpty() || (updates.isNotEmpty() && !onlyFirst)
    val since = remember(book, id) { book.knownFrom(account) }
    val all = { nav.open(Screen.Activity(EntryFilter(accountId = id))) }

    Page(
        account.name,
        subtitle = "${account.type.title} · ${account.currency}",
        mark = { AccountBadge(account, size = 46.dp) },
        actions = { HIconButton(Lucide.Pencil, "Edit account", { nav.open(Sheet.EditAccount(id)) }, tint = c.text) },
        lead = { Holds(summary) },
    ) {
        if (!account.isActive) item(key = "inactive") { Inactive(account) }
        if (account.currency != book.base && book.fx.convert(0, account.currency) == null) item(key = "rate") { MissingRate(account.currency) }
        if (moved) {
            // One day is no line.
            if (since < book.today) item(key = "balance") { BalanceCard(summary, since) }
            item(key = "flow") { FlowCard(summary) }
        }
        if (updates.isNotEmpty() && !onlyFirst) item(key = "updates") { UpdatesCard(account, updates) }
        if (own.isEmpty()) {
            item(key = "nothing") {
                EmptyState(
                    Lucide.ArrowLeftRight,
                    "No transactions yet",
                    "The balance is ${if (updates.isEmpty() || onlyFirst) "the opening balance" else "the one you checked"} until you record something in ${account.name}.",
                    action = if (account.isActive) ({ HButton("New transaction", { nav.open(Sheet.NewEntry(accountId = id)) }, icon = Lucide.Plus) }) else null,
                )
            }
        } else {
            item(key = "history") {
                Row(Modifier.fillMaxWidth().padding(start = 2.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("History", style = Hisab.type.section, color = c.text, modifier = Modifier.weight(1f).semantics { heading() })
                    if (own.size > LISTED) TextLink("View all ${own.size}", all)
                }
            }
            items(days, key = { it.first }) { (date, entries) -> Day(date, entries, id) }
            if (own.size > LISTED) {
                item(key = "all") { HButton("View all ${own.size} transactions", all, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY) }
            }
        }
    }
}

@Composable
private fun Day(date: String, entries: List<Transaction>, accountId: String) {
    val book = LocalBook.current
    Column {
        GroupTitle(Words.day(date, book.today))
        Spacer(Modifier.size(6.dp))
        ListCard { entries.forEach { EntryRow(it, accountId = accountId) } }
    }
}

// ---- What it holds ---------------------------------------------------------------

/** "Balance checked today at 2:05 pm", or from an SMS: how the balance is known. One from before the opening balance no longer counts. */
internal fun AccountSummary.checkedWords(today: String): String? = lastUpdate?.takeIf { it.date >= account.openingDate }?.let { update ->
    val sms = update.source == CheckpointSource.SMS
    val time = if (sms) update.messageTime else update.time ?: update.loggedTime?.take(5)
    "${if (sms) "Balance from an SMS" else "Balance checked"} ${Words.within(update.messageDate ?: update.date, today)}${time?.let { " at ${Words.time(it)}" }.orEmpty()}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Holds(summary: AccountSummary) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val account = summary.account
    Column(Modifier.fillMaxWidth()) {
        // Said as one: what it is and how much.
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text("Current balance", style = Hisab.type.label, color = c.textTertiary)
            FitText(book.money(summary.balance, account.currency), Hisab.type.hero, Modifier.fillMaxWidth().padding(top = 2.dp), color = c.balance(summary.balance))
        }
        // What it is worth in the main currency, for one in another.
        val worth = if (account.currency == book.base) null else book.fx.convert(summary.balance, account.currency)
        val quiet = listOfNotNull(worth?.let { "About ${book.money(it)}" }, summary.checkedWords(book.today))
        quiet.forEach { Text(it, style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 2.dp)) }
        if (summary.scheduledNet != 0L) {
            Row(
                Modifier
                    .offset(x = (-4).dp)
                    .clip(Hisab.small)
                    .clickable(role = Role.Button) { nav.open(Screen.Activity(EntryFilter(accountId = account.id, from = Dates.addDays(book.today, 1)))) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.CalendarClock, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                Text("${book.money(summary.scheduledNet, account.currency, Money.Sign.ALWAYS)} scheduled after today", style = Hisab.type.small, color = c.textSecondary)
            }
        }
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HButton("Update balance", { nav.open(Sheet.UpdateBalance(account.id)) }, kind = ButtonKind.SECONDARY, icon = Lucide.Scale)
            if (account.isActive) {
                HButton("Transaction", { nav.open(Sheet.NewEntry(accountId = account.id)) }, Modifier.semantics { contentDescription = "New transaction" }, kind = ButtonKind.SECONDARY, icon = Lucide.Plus)
            }
        }
    }
}

@Composable
private fun Inactive(account: Account) {
    val changes = LocalChanges.current
    Note("This account is inactive. It still counts in your total and in reports, but it's hidden when you add transactions.", icon = Lucide.EyeOff) {
        HButton(
            "Make it active",
            { changes.make("${account.name} is active again", tell = true) { data -> data.live().accounts.filter { it.id == account.id }.map { it.copy(isActive = true) } } },
            kind = ButtonKind.SECONDARY,
            compact = true,
        )
    }
}

// ---- The balance over time ---------------------------------------------------------

/** The spans to choose from, in days. */
private val SPANS = listOf(30, 90, 365)

/** Short where the letters are too large for the whole word. */
private fun spanName(days: Int, short: Boolean): String = if (days == 365) (if (short) "1 y" else "1 year") else if (short) "$days d" else "$days days"

/** The day an account's balance is first known: its opening, or a balance update before it. */
private fun Book.knownFrom(account: Account): String =
    live.checkpoints.filter { it.accountId == account.id }.minOfOrNull { it.date }?.let { Dates.min(it, account.openingDate) } ?: account.openingDate

@Composable
private fun BalanceCard(summary: AccountSummary, since: String) {
    val c = Hisab.colors
    val book = LocalBook.current
    val account = summary.account
    // Only spans that show more than the one before.
    val spans = SPANS.filterIndexed { i, _ -> i == 0 || since <= Dates.addDays(book.today, -SPANS[i - 1].toLong()) }
    var wanted by rememberSaveable { mutableIntStateOf(90) }
    val span = spans.lastOrNull { it <= wanted } ?: spans.first()
    val from = Dates.max(since, Dates.addDays(book.today, 1L - span))
    val days = remember(book, account.id, from) { book.ledger.dailyBalances(account.id, from, book.today) }
    val lowest = days.minBy { it.second }
    val highest = days.maxBy { it.second }
    fun money(minor: Long) = book.money(minor, account.currency)

    HCard {
        val began = if (from.take(4) == book.today.take(4)) Words.short(from) else Words.medium(from)
        CardTitle("Balance", "$began – today")
        if (spans.size > 1) {
            Gap(12)
            val short = cramped()
            Segmented(spans, span, { spanName(it, short) }, { wanted = it })
        }
        Gap(16)
        val label = remember(days, span) { { i: Int -> days[i].first.let { if (span < 365) Words.short(it) else if (it.endsWith("-01")) Words.monthName(it.take(7)) else null } } }
        BalanceChart(
            days.map { it.second },
            c.palette(account.color ?: defaultColor(account.type)),
            axis = { book.short(it, account.currency) },
            label = label,
            description = "Balance of ${account.name}: ${money(days.first().second)} on $began, ${money(days.last().second)} today, lowest ${money(lowest.second)}, highest ${money(highest.second)}",
            tip = { i -> ChartTip(Words.day(days[i].first, book.today), listOf(ChartRow("Balance", money(days[i].second)))) },
        )
        if (lowest.second != highest.second) {
            Gap(14)
            FieldPair({ Extreme("Lowest", lowest, account.currency) }, { Extreme("Highest", highest, account.currency) })
        }
    }
}

@Composable
private fun Extreme(label: String, day: Pair<String, Long>, currency: String) {
    val c = Hisab.colors
    val book = LocalBook.current
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = Hisab.type.small, color = c.textTertiary)
        FitText(book.money(day.second, currency), Hisab.type.amount, Modifier.fillMaxWidth(), color = c.balance(day.second))
        Text(Words.day(day.first, book.today), style = Hisab.type.small, color = c.textTertiary)
    }
}

// ---- What went in and out ------------------------------------------------------------

/** What moved a balance over some days: `start` + `inflow` − `outflow` + `updates` = `end`. */
internal data class Flow(val start: Long, val inflow: Long, val outflow: Long, val updates: Long, val end: Long)

/** Since the opening balance. */
internal fun AccountSummary.sinceOpening() = Flow(account.openingBalance, inflow, outflow, corrections, balance)

/** From the start of `from` to the end of `to`. */
internal fun Ledger.flow(accountId: String, from: String, to: String): Flow {
    val within = entries(accountId).filter { it.date in from..to }
    val start = balance(accountId, Dates.addDays(from, -1))
    val end = balance(accountId, to)
    val inflow = within.sumOf { if (it.transactionId != null && it.amount > 0) it.amount else 0L }
    val outflow = -within.sumOf { if (it.transactionId != null && it.amount < 0) it.amount else 0L }
    return Flow(start, inflow, outflow, end - start - inflow + outflow, end)
}

/** Money in and out, this month or since the opening balance ("All time"); the lines add up to the balance. */
@Composable
private fun FlowCard(summary: AccountSummary) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val account = summary.account
    val monthStart = Dates.monthStart(book.month)
    val opened = "Opening · ${Words.medium(account.openingDate)}"
    // Opened this month: the month and all of it are the same.
    val young = account.openingDate >= monthStart
    var ever by rememberSaveable { mutableStateOf(false) }
    val whole = ever || young
    val flow = remember(book, account.id, whole) {
        if (whole) summary.sinceOpening() else book.ledger.flow(account.id, monthStart, book.today)
    }
    val filter = EntryFilter(accountId = account.id).let { if (whole) it else it.inMonth(book.month) }
    val open = { nav.open(Screen.Activity(filter)) }
    fun money(minor: Long, sign: Money.Sign = Money.Sign.NEGATIVE) = book.money(minor, account.currency, sign)

    HCard(padding = PaddingValues(vertical = 18.dp)) {
        val side = Modifier.padding(horizontal = 18.dp)
        CardTitle("Money in and out", modifier = side)
        if (!young) {
            Gap(12)
            val short = cramped()
            Segmented(listOf(false, true), ever, { if (it) "All time" else if (short) "Month" else "This month" }, { ever = it }, side)
        }
        Gap(8)
        MovedLine(if (whole) opened else "Start of ${Words.month(book.month).substringBefore(' ')}", money(flow.start), c.balance(flow.start))
        MovedLine("Money in", if (flow.inflow == 0L) money(0) else money(flow.inflow, Money.Sign.ALWAYS), if (flow.inflow == 0L) c.textTertiary else c.positiveText, onClick = open)
        MovedLine("Money out", money(-flow.outflow), if (flow.outflow == 0L) c.textTertiary else c.text, onClick = open)
        if (flow.updates != 0L) MovedLine("Balance updates", money(flow.updates, Money.Sign.ALWAYS), c.text, note = "Corrected to what you or an SMS said")
        Hairline(Modifier.padding(vertical = 6.dp), inset = 18.dp)
        MovedLine("Now", money(flow.end), c.balance(flow.end), strong = true)
    }
}

@Composable
private fun MovedLine(label: String, value: String, color: Color, note: String? = null, strong: Boolean = false, onClick: (() -> Unit)? = null) {
    val whole = if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Show the transactions", onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}
    Box(Modifier.fillMaxWidth().then(whole).padding(horizontal = 18.dp, vertical = 8.dp)) {
        FigureLine(label, value, strong = strong, valueColor = color, note = note)
    }
}

/** A currency that isn't in the totals because its rate isn't known, with the way to add it. */
@Composable
private fun MissingRate(currency: String, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    Note("$currency isn't counted in your totals yet: Hisab doesn't know its rate.", NoteTone.WARNING, Lucide.Coins, modifier) {
        HButton("Add rate", { nav.open(Sheet.EditRate(currency)) }, kind = ButtonKind.SECONDARY, compact = true)
    }
}
