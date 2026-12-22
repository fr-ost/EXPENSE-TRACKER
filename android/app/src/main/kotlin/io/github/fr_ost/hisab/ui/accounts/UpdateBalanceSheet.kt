package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.RecordedBalance
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.CategoryPicker
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountHero
import io.github.fr_ost.hisab.ui.kit.DateInput
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.SelectInput
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.TimeInput
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.serialization.Serializable

/** What is typed and chosen when a balance is checked. */
@Serializable
internal data class BalanceForm(
    val amount: String = "",
    /** Null is today, also when midnight passes. */
    val date: String? = null,
    /** Null is now (today), or the end of that day. */
    val time: String? = null,
    /** The difference becomes an entry of its own instead of a correction. */
    val record: Boolean = false,
    val categoryId: String? = null,
    val scope: ExpenseScope? = null,
    val note: String = "",
)

/**
 * "The account holds exactly this much": for money that moved without being
 * recorded. Shows what Hisab has for that moment and the difference, which
 * becomes a correction or an entry of its own.
 */
@Composable
fun UpdateBalanceSheet(accountId: String, onClose: () -> Unit) {
    val book = LocalBook.current
    val account = remember(accountId) { book.account(accountId) }
    if (account == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val app = LocalApp.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    // A card normally holds less than nothing: what is owed. A wallet below zero is usually what's being put right.
    val start = remember(accountId) { BalanceForm(amount = if (account.type == AccountType.CARD && (book.summary(accountId)?.balance ?: 0) < 0) "-" else "") }
    var form by rememberSaveable(stateSaver = formSaver<BalanceForm>()) { mutableStateOf(start) }
    val newCategory = rememberSaveable { "balance-category-$accountId" }
    val problems = rememberProblems()
    var done by rememberSaveable { mutableStateOf(false) }
    // Turned while it was closing.
    LaunchedEffect(Unit) { if (done) onClose() }
    var pickingCategory by rememberSaveable { mutableStateOf(false) }

    val date = form.date ?: book.today
    val known = remember(book, accountId, date, form.time) { book.ledger.recordedAt(accountId, date, form.time, app.repository.clock(accountId)) }
    val balance = Money.parseInput(form.amount)
    val difference = balance?.minus(known.balance)
    // What fills in the history before every known balance is never spending or income.
    val asks = difference != null && difference != 0L && !known.startingPoint
    val kind = if ((difference ?: 0) < 0) CategoryKind.EXPENSE else CategoryKind.INCOME
    val category = book.category(form.categoryId)?.takeIf { it.kind == kind }

    // A category made just now, for this: who it is usually for comes with it.
    val made = nav.results[newCategory]
    LaunchedEffect(made) {
        if (made != null) {
            form = form.copy(categoryId = made, scope = null)
            problems.drop("categoryId")
            nav.results.remove(newCategory)
        }
    }

    fun save(close: () -> Unit) {
        if (done) return
        if (balance == null) return problems.show(mapOf("balance" to "Enter what the account holds."))
        var result: Edits.BalanceResult? = null
        val outcome = app.repository.edit { data ->
            Edits.setBalance(data, accountId, balance, date, form.time, app.repository.clock(accountId), form.note, form.record && asks, category?.id, form.scope ?: category?.defaultScope).also { result = it }.records
        }
        if (outcome is Outcome.Refused) return problems.show(mapOf(outcome.field.orEmpty() to outcome.message))
        done = true
        changes.say(outcome, "${account.name} balance updated", result?.let { book.said(it, account.currency) })
        close()
    }

    // A long name would make a heading of three lines.
    val brief = account.name.length <= 20
    HSheet(
        if (brief) "Update ${account.name} balance" else "Update balance",
        onClose,
        subtitle = "${if (brief) "" else "${account.name}. "}Enter what's actually there. Hisab corrects for anything that wasn't recorded.",
        unsaved = form != start && !done,
        footer = { close ->
            // A long amount goes on a line of its own, its minus with it.
            val amount = balance?.let { " · ${Money.format(it, account.currency, book.settings.numberFormat).replace("−", "−\u2060")}" }.orEmpty()
            HButton("${if (difference == 0L) "Confirm" else "Update"} balance$amount", { save(close) }, Modifier.weight(1f))
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            AmountHero(
                form.amount,
                { form = form.copy(amount = it); problems.drop("balance", "") },
                account.currency,
                problems.place("balance").padding(vertical = 6.dp),
                label = "What it holds",
                error = problems["balance"] ?: problems[""],
                signed = true,
            )
            Compared(known, difference, account, if (form.time != null) "then" else if (date == book.today) "now" else "by the end of that day")
            Moment(form.date, form.time, problems) { day, time -> form = form.copy(date = day, time = time) }
            known.next?.let { next ->
                Note(
                    "${if (next.opening) "The opening balance of" else "A balance for"} ${Words.medium(next.date)} is already known, so the balance from then on stays as it is. This only corrects what came before it.",
                    icon = Lucide.History,
                )
            }
            if (asks) {
                Difference(kind, form.record) { form = form.copy(record = it) }
                if (form.record) {
                    SelectInput(
                        category?.name,
                        { pickingCategory = true },
                        problems.place("categoryId"),
                        label = "Category",
                        placeholder = "Choose a category",
                        error = problems["categoryId"],
                        leading = category?.let { { CategoryBadge(it, size = 32.dp) } },
                    )
                    if (kind == CategoryKind.EXPENSE) ScopeInput(form.scope ?: category?.defaultScope ?: ExpenseScope.PERSONAL, "Spent for") { form = form.copy(scope = it) }
                }
            }
            Column {
                TextInput(
                    form.note,
                    { form = form.copy(note = it.take(500)) },
                    label = "Note",
                    optional = true,
                    placeholder = "e.g. Checked in the bKash app",
                    singleLine = false,
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    hint = "Transactions you add later but date before this won't change this balance.",
                )
            }
        }
    }
    if (pickingCategory) {
        CategoryPicker(
            kind,
            category?.id,
            { id -> form = form.copy(categoryId = id, scope = book.category(id)?.defaultScope); problems.drop("categoryId") },
            { pickingCategory = false },
            onNew = { nav.open(Sheet.NewCategory(kind, newCategory)) },
        )
    }
}

/** What the update did, for the message. */
private fun Book.said(result: Edits.BalanceResult, currency: String): String {
    val recorded = result.recorded
    return when {
        result.startingPoint -> "Saved as the earliest balance on record."
        result.difference == 0L -> "It matches what Hisab had."
        recorded != null -> "Recorded ${money(recorded.amount, currency)} as ${recorded.description.lowercase()}."
        else -> "Corrected by ${money(result.difference, currency, Money.Sign.ALWAYS)}."
    }
}

/** The day and time the balance was seen: now, unless said otherwise. */
@Composable
private fun Moment(date: String?, time: String?, problems: Problems, onChange: (date: String?, time: String?) -> Unit) {
    val book = LocalBook.current
    val isToday = date == null || date == book.today
    Column {
        FieldPair(
            {
                DateInput(
                    date ?: book.today, { onChange(it.takeIf { day -> day != book.today }, time); problems.drop("date", "time") }, book.today, problems.place("date"),
                    label = "As of", error = problems["date"], latest = book.today,
                )
            },
            {
                TimeInput(
                    time, { onChange(date, it); problems.drop("date", "time") }, problems.place("time"),
                    label = "Time", optional = true, error = problems["time"], placeholder = if (isToday) "Now" else "End of the day",
                )
            },
        )
        if (time == null && problems["date"] == null && problems["time"] == null) {
            Text(
                if (isToday) "Right now. Add a time if you saw this balance earlier today." else "At the end of that day, unless you add a time.",
                style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}

/** What Hisab has for that moment beside how far off it is. */
@Composable
private fun Compared(known: RecordedBalance, difference: Long?, account: Account, moment: String) {
    val c = Hisab.colors
    val book = LocalBook.current
    Column(Modifier.fillMaxWidth().clip(Hisab.control).background(c.surfaceMuted).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        FieldPair(
            {
                Column {
                    Text("In Hisab $moment", style = Hisab.type.small, color = c.textTertiary)
                    FitText(book.money(known.balance, account.currency), Hisab.type.figure, Modifier.fillMaxWidth(), color = c.balance(known.balance))
                }
            },
            {
                Column {
                    Text("Difference", style = Hisab.type.small, color = c.textTertiary)
                    when (difference) {
                        null -> Text("—", style = Hisab.type.figure, color = c.textTertiary)
                        0L -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lucide.CircleCheck, contentDescription = null, tint = c.positiveText, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Matches", style = Hisab.type.figure, color = c.positiveText)
                        }
                        else -> FitText(book.money(difference, account.currency, Money.Sign.ALWAYS), Hisab.type.figure, Modifier.fillMaxWidth(), color = c.signed(difference))
                    }
                }
            },
        )
    }
}

/** What the difference is: a correction that counts nowhere, or money spent or received without being recorded. */
@Composable
private fun Difference(kind: CategoryKind, record: Boolean, onChange: (record: Boolean) -> Unit) {
    val spent = kind == CategoryKind.EXPENSE
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Record the difference as", style = Hisab.type.label, color = Hisab.colors.text)
        Choice("Balance correction", "Fixes the balance. Not counted as spending or income.", !record) { onChange(false) }
        Choice(
            if (spent) "Unrecorded spending" else "Unrecorded income",
            if (spent) "Money you spent but didn't add. Counts in reports." else "Money you received but didn't add. Counts in reports.",
            record,
        ) { onChange(true) }
    }
}

/** One of two ways, each explained in a sentence. */
@Composable
private fun Choice(title: String, text: String, selected: Boolean, onSelect: () -> Unit) {
    val c = Hisab.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(Hisab.control)
            .background(if (selected) c.surfaceSubtle else c.surface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) c.ink else c.border, Hisab.control)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.bodyStrong, color = c.text)
            Text(text, style = Hisab.type.small, color = c.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Icon(if (selected) Lucide.CircleCheck else Lucide.CircleDashed, contentDescription = null, tint = if (selected) c.text else c.textQuaternary, modifier = Modifier.size(19.dp))
    }
}

/** Personal or Family. */
@Composable
internal fun ScopeInput(value: ExpenseScope, label: String, hint: String? = null, onPick: (ExpenseScope) -> Unit) {
    Column {
        Text(label, style = Hisab.type.label, color = Hisab.colors.text, modifier = Modifier.padding(bottom = 6.dp))
        Segmented(listOf(ExpenseScope.PERSONAL, ExpenseScope.FAMILY), value, { Words.scope(it) }, onPick)
        if (hint != null) Text(hint, style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.padding(top = 5.dp))
    }
}
