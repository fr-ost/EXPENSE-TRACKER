package io.github.fr_ost.hisab.ui.recurring

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.StartAccounts
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.EntryBadge
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.ScopeMark
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.BarAction
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HRow
import io.github.fr_ost.hisab.ui.kit.HSwitch
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.QuietNote
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.kit.onFirstLine
import io.github.fr_ost.hisab.ui.theme.Hisab

/** How many of the coming payments show before the rest is unfolded. */
private const val SHOWN = 7

/** What can be done with a rule from its row. */
private class RuleTaps(
    val open: (Recurring) -> Unit,
    val turn: (Recurring, Boolean) -> Unit,
    val skip: (Recurring) -> Unit,
    val history: (Recurring) -> Unit,
    val delete: (Recurring) -> Unit,
)

/** What repeats — rent, bills, a salary — and what it brings in the next 30 days. */
@Composable
fun RecurringScreen() {
    val app = LocalApp.current
    val book = LocalBook.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    val notices = LocalNotices.current
    val overdue by app.repository.overdue.collectAsStateWithLifecycle()

    // The rules as they are recorded: what is tapped shows at once, also while the balances of a long ledger are still being worked out.
    val recorded by app.repository.data.collectAsStateWithLifecycle()
    val rules = remember(recorded) { recorded?.recurring.orEmpty().filterNot { it.deleted }.sortedWith(compareBy<Recurring> { it.nextOccurrence ?: "9999" }.thenBy { it.createdAt }) }
    val coming = remember(recorded, book.today) { recorded?.let { Recurrings.upcoming(it, book.today) }.orEmpty() }
    // Their next one is recorded already, because its message came before its date: it isn't added again.
    val early = remember(recorded, book.today) { recorded?.let { Recurrings.recordedEarly(it, book.today) }.orEmpty() }
    val added = remember(book) { book.live.transactions.mapNotNull { it.recurringId }.groupingBy { it }.eachCount() }

    var unfolded by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var history by rememberSaveable { mutableStateOf<String?>(null) }
    var example by rememberSaveable { mutableStateOf<Example?>(null) }

    /** Changes a rule that is still as this page shows it: of two taps in one moment, the second one changes nothing more. */
    fun change(rule: Recurring, by: (LedgerData) -> List<Synced>): Outcome? =
        if (app.repository.data.value?.recurring?.contains(rule) == true) app.repository.edit(by) else null

    fun turn(rule: Recurring, on: Boolean) {
        val name = book.title(rule)
        // It would only pause itself again on its next date.
        val reason = if (on) book.holdsBack(rule) else null
        if (reason != null) {
            notices.show("$name can't go on yet.", reason, NoticeKind.PROBLEM, action = "Edit", lasts = false) { nav.open(Sheet.EditRecurring(rule.id)) }
            return
        }
        var saved: Recurring? = null
        var posted = 0
        val outcome = change(rule) { data ->
            Recurrings.setActive(data, rule.id, on, book.today).also { saved = it.firstOrNull() as? Recurring; posted = it.size - 1 }
        } ?: return
        val next = saved?.nextOccurrence
        val detail = when {
            !on -> "It adds nothing until you switch it on again."
            posted > 0 -> "Today's has just been added."
            next != null -> "The next one comes ${comingOn(next, book.today)}."
            else -> null
        }
        changes.say(outcome, if (on) "$name goes on" else "$name paused", detail, tell = true)
    }

    fun skip(rule: Recurring) {
        var saved: Recurring? = null
        val skipped = if (rule.id in early) Recurrings.afterNext(rule) else rule.nextOccurrence
        val outcome = change(rule) { data -> Recurrings.skipNext(data, rule.id, book.today).also { saved = it.firstOrNull() as? Recurring } } ?: return
        val next = saved?.nextOccurrence
        changes.say(
            outcome,
            "Skipped the one ${skipped?.let { comingOn(it, book.today) }.orEmpty()}",
            "${book.title(rule)}: ${if (next != null) "the next one comes ${comingOn(next, book.today)}." else "that was the last one."}",
            tell = true,
        )
    }

    val taps = RuleTaps(open = { nav.open(Sheet.EditRecurring(it.id)) }, turn = ::turn, skip = ::skip, history = { history = it.id }, delete = { deleting = it.id })

    Page(
        "Recurring",
        subtitle = if (rules.isEmpty()) null else "Rent, bills, subscriptions and allowances — recorded automatically when they fall due.",
        actions = { BarAction("New", { nav.open(Sheet.NewRecurring()) }, label = "New recurring transaction") },
    ) {
        overdue?.let { due -> item(key = "overdue") { Overdue(due) } }
        if (rules.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    Lucide.Repeat,
                    "Nothing recurring yet",
                    "Set up the regulars once — rent, internet, a subscription, a salary — and Hisab records each one on its date.",
                    action = { HButton("Add recurring transaction", { nav.open(Sheet.NewRecurring()) }, icon = Lucide.Plus) },
                )
            }
            item(key = "examples") { Examples { example = it } }
        } else {
            item(key = "coming") { Coming(coming, unfolded, { unfolded = !unfolded }, taps.open) }
            val row: @Composable (Recurring) -> Unit = { rule -> RuleRow(rule, added[rule.id] ?: 0, rule.id in early, menu == rule.id, { menu = if (it) rule.id else null }, taps) }
            group("Active", rules.filter { it.isActive && it.nextOccurrence != null }, row)
            group("Paused", rules.filter { !it.isActive && it.nextOccurrence != null }, row)
            group("Ended", rules.filter { it.nextOccurrence == null }, row)
        }
    }

    deleting?.let { id -> rules.firstOrNull { it.id == id }?.let { DeleteRule(it) { deleting = null } } }
    history?.let { id -> rules.firstOrNull { it.id == id }?.let { AddedSheet(it) { history = null } } }
    example?.let { RecurringForm(null, it.draft(book, app), { example = null }) }
}

private fun LazyListScope.group(title: String, rules: List<Recurring>, row: @Composable (Recurring) -> Unit) {
    if (rules.isEmpty()) return
    item(key = title) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GroupTitle(title, Modifier.padding(top = 6.dp))
            ListCard {
                rules.forEachIndexed { index, rule ->
                    key(rule.id) {
                        if (index > 0) Hairline(inset = 18.dp)
                        row(rule)
                    }
                }
            }
        }
    }
}

/** One rule: what repeats and how often, when it comes next, a switch to pause it and what else can be done. All of it opens the form. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleRow(rule: Recurring, added: Int, early: Boolean, menuOpen: Boolean, onMenu: (Boolean) -> Unit, taps: RuleTaps) {
    val c = Hisab.colors
    val book = LocalBook.current
    val name = book.title(rule)
    val next = rule.nextOccurrence
    // The next one to come: not the one that came early and is recorded.
    val coming = if (early) Recurrings.afterNext(rule) else next
    val stuck = remember(book, rule) { if (next == null) null else book.holdsBack(rule) }

    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { taps.open(rule) }.padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 5.dp)) {
        EntryBadge(rule.entry(), Modifier.padding(top = 2.dp).alpha(if (rule.isActive && next != null) 1f else 0.5f))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            WordsAndAmount(
                Modifier.padding(end = 12.dp),
                words = { Text(name, style = Hisab.type.bodyStrong, color = c.text, maxLines = 6, overflow = TextOverflow.Ellipsis) },
                amount = { RuleAmount(rule) },
            )
            FlowRow(Modifier.padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text("${Words.schedule(rule.frequency, rule.startDate)} · ${book.route(rule)}", style = Hisab.type.small, color = c.textTertiary)
                if (rule.scope == ExpenseScope.FAMILY) ScopeMark(ExpenseScope.FAMILY)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val (words, tone) = when {
                        next == null -> (rule.endDate?.let { "Ended ${Words.medium(it)}" } ?: "Ended") to c.textSecondary
                        !rule.isActive -> "Paused" to c.textSecondary
                        next <= book.today -> "Due since ${Words.medium(next)}" to c.warningText
                        coming == null -> "None after this one" to c.textSecondary
                        else -> "Next: ${comingDay(coming, book.today).let { if (it == "Tomorrow") "tomorrow" else it }}" to c.textSecondary
                    }
                    if (early && next != null) Text("The one ${comingOn(next, book.today)} is recorded already", style = Hisab.type.small, color = c.textTertiary)
                    QuietNote(words, style = Hisab.type.smallStrong, color = tone)
                    if (added > 0) Text(if (added == 1) "Added once" else "Added $added times", style = Hisab.type.small, color = c.textTertiary)
                }
                Spacer(Modifier.width(8.dp))
                if (next != null) HSwitch(rule.isActive, onChange = { taps.turn(rule, it) }, label = "$name, active")
                Box {
                    HIconButton(Lucide.EllipsisVertical, "More for $name", { onMenu(true) })
                    DropdownMenu(
                        menuOpen, { onMenu(false) },
                        shape = Hisab.control, containerColor = c.surface, tonalElevation = 0.dp, shadowElevation = 8.dp, border = BorderStroke(1.dp, c.border),
                    ) {
                        // Once: while the menu fades away its rows can still be tapped.
                        fun leave(act: (Recurring) -> Unit): () -> Unit = { if (menuOpen) { onMenu(false); act(rule) } }
                        MenuItem("Edit", Lucide.Pencil, leave(taps.open))
                        if (rule.isActive && coming != null) MenuItem("Skip the next one", Lucide.SkipForward, leave(taps.skip), detail = comingDay(coming, book.today))
                        if (added > 0) MenuItem("See what it has added", Lucide.History, leave(taps.history))
                        MenuItem("Delete", Lucide.Trash2, leave(taps.delete), danger = true)
                    }
                }
            }
            // Why it can't add anything as things are; the form, one tap away, puts it right.
            if (stuck != null) {
                Row(Modifier.padding(end = 12.dp, bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Lucide.TriangleAlert, contentDescription = null, tint = c.warningText, modifier = Modifier.onFirstLine(Hisab.type.small, 14.dp))
                    Text("It can't be added: $stuck", style = Hisab.type.small, color = c.warningText)
                }
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit, detail: String? = null, danger: Boolean = false) {
    val c = Hisab.colors
    DropdownMenuItem(
        text = {
            Column {
                Text(text, style = Hisab.type.body, color = if (danger) c.negativeText else c.text)
                if (detail != null) Text(detail, style = Hisab.type.small, color = c.textTertiary)
            }
        },
        leadingIcon = { Icon(icon, contentDescription = null, tint = if (danger) c.negativeText else c.textSecondary, modifier = Modifier.size(17.dp)) },
        onClick = onClick,
    )
}

/** Asks, then deletes a rule; what it has added stays, and Undo brings the rule back. */
@Composable
fun DeleteRule(rule: Recurring, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val changes = LocalChanges.current
    val added = remember(book, rule.id) { book.live.transactions.count { it.recurringId == rule.id } }
    ConfirmDialog(
        title = "Delete this recurring transaction?",
        text = "“${book.title(rule)}” won't be added any more." + when (added) {
            0 -> ""
            1 -> " The transaction it has added stays."
            else -> " The $added transactions it has added stay."
        },
        confirm = "Delete",
        onConfirm = {
            onDismiss()
            var found = false
            val outcome = app.repository.edit { data -> Recurrings.delete(data, rule.id).also { found = it.isNotEmpty() } }
            // Tapped twice, it is gone already.
            if (found) changes.say(outcome, "Recurring transaction deleted", "${book.title(rule)} won't be added any more.", tell = true)
        },
        onDismiss = onDismiss,
    )
}

// ---- The next 30 days ------------------------------------------------------------

/** What the coming payments add up to in the main currency; transfers between your own accounts are neither. */
class ComingTotals(coming: List<Pair<Recurring, String>>, book: Book) {
    var moneyIn = 0L
        private set
    var moneyOut = 0L
        private set

    /** Currencies without a rate: listed, but not in the totals. */
    val uncounted = sortedSetOf<String>()

    init {
        for ((rule, _) in coming) {
            val currency = book.account(rule.accountId)?.currency ?: continue
            if (rule.type == EntryType.TRANSFER && !rule.countAsExpense) continue
            val amount = book.fx.convert(rule.amount, currency)
            when {
                amount == null -> uncounted += currency
                rule.type == EntryType.INCOME -> moneyIn += amount
                else -> moneyOut += amount
            }
        }
    }
}

@Composable
private fun Coming(coming: List<Pair<Recurring, String>>, unfolded: Boolean, onFold: () -> Unit, onOpen: (Recurring) -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val totals = remember(coming, book) { ComingTotals(coming, book) }
    HCard(padding = PaddingValues(top = 16.dp, bottom = 8.dp)) {
        CardTitle("Next 30 days", if (coming.isEmpty()) "Nothing scheduled" else "${coming.size} scheduled", Modifier.padding(horizontal = 18.dp))
        if (coming.isEmpty()) {
            Text("No payments due in the next 30 days.", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
            return@HCard
        }
        val density = LocalDensity.current
        val moneyIn: @Composable (Modifier) -> Unit = {
            Total("Money in", book.money(totals.moneyIn, sign = Money.Sign.ALWAYS).takeIf { totals.moneyIn > 0 } ?: book.money(0), if (totals.moneyIn > 0) c.positiveText else c.textTertiary, it)
        }
        val moneyOut: @Composable (Modifier) -> Unit = { Total("Money out", book.money(-totals.moneyOut), if (totals.moneyOut > 0) c.text else c.textTertiary, it) }
        val around = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 10.dp)
        // Beside each other, large letters would leave a large amount no room.
        if (density.fontScale > 1.4f) Column(around, verticalArrangement = Arrangement.spacedBy(8.dp)) { moneyIn(Modifier); moneyOut(Modifier) }
        else Row(around, horizontalArrangement = Arrangement.spacedBy(16.dp)) { moneyIn(Modifier.weight(1f)); moneyOut(Modifier.weight(1f)) }
        Hairline(inset = 18.dp)
        Gap(6)
        // The day stands in a column of its own, wide enough for "28 September"; with large text it goes above the title.
        val days = with(density) { Hisab.type.small.fontSize.toDp() } * 7.5f
        val stacked = density.fontScale > 1.15f
        (if (unfolded || coming.size <= SHOWN + 1) coming else coming.take(SHOWN)).forEach { (rule, date) ->
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Edit", role = Role.Button) { onOpen(rule) }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val day: @Composable (Modifier) -> Unit = { Text(comingDay(date, book.today), style = Hisab.type.small, color = c.textTertiary, modifier = it) }
                if (!stacked) day(Modifier.width(days).padding(end = 10.dp))
                WordsAndAmount(
                    Modifier.weight(1f),
                    words = {
                        Column {
                            if (stacked) day(Modifier)
                            Text(book.title(rule), style = Hisab.type.body, color = c.text, maxLines = 6, overflow = TextOverflow.Ellipsis)
                            if (rule.type == EntryType.TRANSFER) Text(book.route(rule), style = Hisab.type.small, color = c.textTertiary)
                        }
                    },
                    amount = { RuleAmount(rule) },
                )
            }
        }
        if (coming.size > SHOWN + 1) TextLink(if (unfolded) "Show fewer" else "Show all ${coming.size}", onFold, Modifier.padding(start = 14.dp))
        for (currency in totals.uncounted) {
            Row(Modifier.padding(start = 18.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$currency isn't in the totals: it has no exchange rate.", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.weight(1f).padding(end = 10.dp))
                TextLink("Add rate", { nav.open(Sheet.EditRate(currency)) })
            }
        }
    }
}

@Composable
private fun Total(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = Hisab.type.small, color = Hisab.colors.textTertiary)
        FitText(value, Hisab.type.figure, color = color)
    }
}

/** Hisab wasn't opened for months, or the phone's date jumped ahead: it asks before adding everything that came due. */
@Composable
private fun Overdue(due: Recurrings.Due) {
    val answer = rememberOverdueAnswer()
    val them = if (due.count == 1) "it" else "them"
    Note(
        "${Words.count(due.count, "recurring transaction")} came due since ${Words.medium(due.since)}, while Hisab wasn't opened. Add $them now?",
        NoteTone.WARNING, Lucide.CalendarClock,
        action = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HButton("Add $them", answer::add, compact = true, busy = answer.working)
                HButton("Leave out", answer::leaveOut, kind = ButtonKind.GHOST, compact = true, enabled = !answer.working)
            }
        },
    )
}

// ---- Nothing yet -------------------------------------------------------------------

/** What people usually start with: a tap opens the form filled in, from the first of next month. */
enum class Example(val title: String, val type: EntryType, val category: String) {
    RENT("House rent", EntryType.EXPENSE, "Housing"),
    INTERNET("Internet bill", EntryType.EXPENSE, "Bills"),
    SCHOOL("School fees", EntryType.EXPENSE, "Education"),
    SALARY("Salary", EntryType.INCOME, "Salary"),
    ;

    val kind: CategoryKind get() = if (type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE

    fun draft(book: Book, app: HisabApplication): EntryDraft {
        val start = EntryDraft.start(StartAccounts(book.live, app.preferences::lastAccount), Dates.monthStart(Dates.shiftMonth(book.month, 1)), type).copy(description = title)
        return book.categories(kind).firstOrNull { it.name == category }?.let(start::withCategory) ?: start
    }
}

@Composable
private fun Examples(onPick: (Example) -> Unit) {
    val book = LocalBook.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupTitle("Start with one of these")
        ListCard {
            Example.entries.forEach { example ->
                HRow(
                    example.title,
                    subtitle = "Every month · you fill in the amount", subtitleLines = 3,
                    leading = { CategoryBadge(book.categories(example.kind).firstOrNull { it.name == example.category }) },
                    trailing = { Icon(Lucide.Plus, contentDescription = null, tint = Hisab.colors.textTertiary, modifier = Modifier.size(18.dp)) },
                    onClick = { onPick(example) },
                )
            }
        }
    }
}
