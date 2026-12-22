package io.github.fr_ost.hisab.ui.entry

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.KnownBalance
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.StartAccounts
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.AccountPicker
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountInput
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.Chip
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.DatePick
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.SelectInput
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.TimeInput
import io.github.fr_ost.hisab.ui.kit.TimePick
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.kit.onFirstLine
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the fields of a transaction are being filled in: some of them belong to only some places. */
enum class EntryUse {
    /** A transaction recorded now: every field. */
    ENTRY,
    /** An SMS looked over before it is added: its own date and time, no suggestions from earlier entries. */
    SMS,
    /** What a recurring entry repeats: the date is its first one, without a time or a say about the balance. */
    RECURRING,
}

/**
 * The fields of a transaction: on the transaction sheet, when an SMS is
 * looked over, and for what a recurring entry repeats. The caller keeps the
 * draft and the `problems` by field (as EntryDraft.problems names them), and
 * drops the ones that no longer stand when the draft changes (`standing`).
 * `tries` goes up with each tap on the form's button: the first problem is
 * then scrolled into view.
 */
@Composable
fun EntryFields(
    draft: EntryDraft,
    onChange: (EntryDraft) -> Unit,
    problems: Map<String, String>,
    tries: Int,
    modifier: Modifier = Modifier,
    use: EntryUse = EntryUse.ENTRY,
    /** The transaction being changed, when it is recorded already. */
    existing: Transaction? = null,
) {
    val app = LocalApp.current
    val book = LocalBook.current
    val places = remember { Places() }
    val transfer = draft.type == EntryType.TRANSFER
    val form = Form(draft, onChange, problems, places, LocalFocusManager.current)
    val order = if (transfer) TRANSFER_ORDER else ORDER
    // Problems of the caller's own fields (an end date, a fee) are the caller's to show.
    ShowFirstProblem(order.firstOrNull { it in problems } ?: "".takeIf { problems.keys.any { field -> field in EVERYWHERE } }, tries, form)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Segmented(TYPES, draft.type, { it.title }, { form.choose(draft.withType(it, StartAccounts(book.live, app.preferences::lastAccount))) })
        Box(Modifier.at(places.of("amount"))) {
            AmountField(draft.amount, { onChange(draft.copy(amount = it)) }, book.account(draft.accountId)?.currency ?: book.base, draft.type, problems["amount"])
        }
        if (!transfer) CategoryPart(form, if (draft.type == EntryType.INCOME) "Source" else "Category", existing)
        AccountsPart(form, existing)
        DatePart(form, use)
        if (use == EntryUse.ENTRY) BalancePart(form, existing)
        if (draft.type == EntryType.EXPENSE) ScopePart(form)
        if (transfer) CountedPart(form, existing)
        DescriptionPart(form, suggests = use != EntryUse.SMS && existing == null)
        NotePart(form)
        if (transfer) TransferLine(draft)
        // What is wrong with the whole of it, or with a part that isn't shown now, is still said.
        problems.filterKeys { it in EVERYWHERE && it !in order }.values.firstOrNull()?.let { Note(it, NoteTone.NEGATIVE, Lucide.CircleAlert, Modifier.at(places.of(""))) }
    }
}

/** The problems that still stand after a change: a field's own goes as soon as it is changed. */
fun Map<String, String>.standing(before: EntryDraft, now: EntryDraft): Map<String, String> {
    if (isEmpty() || before == now) return this
    val changed = buildSet {
        add("")
        if (before.type != now.type || before.countAsExpense != now.countAsExpense) addAll(listOf("categoryId", "scope", "accountId", "toAccountId", "toAmount"))
        if (before.amount != now.amount) add("amount")
        if (before.accountId != now.accountId || before.toAccountId != now.toAccountId) addAll(listOf("accountId", "toAccountId", "toAmount"))
        if (before.toAmount != now.toAmount) add("toAmount")
        if (before.categoryId != now.categoryId) addAll(listOf("categoryId", "scope"))
        if (before.scope != now.scope) add("scope")
        if (before.date != now.date) addAll(listOf("date", "time"))
        if (before.time != now.time) add("time")
        if (before.description != now.description) add("description")
        if (before.notes != now.notes) add("notes")
    }
    return filterKeys { it !in changed }
}

/** What the parts of the form share. */
private class Form(val draft: EntryDraft, val onChange: (EntryDraft) -> Unit, val problems: Map<String, String>, val places: Places, private val focus: FocusManager) {
    /** A change by a tap. The keyboard, if it was open, has done its work. */
    fun choose(to: EntryDraft) {
        leaveField()
        onChange(to)
    }

    /** Before something opens over the form too: the keyboard would come back when that closes. */
    fun leaveField() = focus.clearFocus()
}

private val TYPES = listOf(EntryType.EXPENSE, EntryType.INCOME, EntryType.TRANSFER)

internal val EntryType.title: String
    get() = when (this) {
        EntryType.EXPENSE -> "Expense"
        EntryType.INCOME -> "Income"
        EntryType.TRANSFER -> "Transfer"
        EntryType.ADJUSTMENT -> "Adjustment"
    }

// ---- The first problem in view -----------------------------------------------------

/** The fields from top to bottom, by the names their problems have. */
private val ORDER = listOf("amount", "categoryId", "accountId", "date", "time", "description", "notes")
private val TRANSFER_ORDER = listOf("amount", "accountId", "toAccountId", "toAmount", "date", "time", "categoryId", "description", "notes")

/** Everything a transaction itself can be refused for; "" is the whole of it. */
private val EVERYWHERE = TRANSFER_ORDER.toSet() + listOf("", "scope")

/** What is typed: a problem there is put right with the keyboard. */
private val TYPED = setOf("amount", "toAmount", "description", "notes")

/** Where each field is on the form, to scroll to it. */
private class Places {
    class Place {
        val requester = BringIntoViewRequester()
        var size = IntSize.Zero
    }

    private val places = HashMap<String, Place>()
    fun of(field: String): Place = places.getOrPut(field, ::Place)
}

private fun Modifier.at(place: Places.Place): Modifier = bringIntoViewRequester(place.requester).onSizeChanged { place.size = it }

@Composable
private fun ShowFirstProblem(field: String?, tries: Int, form: Form) {
    val room = with(LocalDensity.current) { 20.dp.toPx() }
    // Not again for the same tap, after the phone was turned.
    var shown by rememberSaveable { mutableIntStateOf(tries) }
    LaunchedEffect(tries) {
        if (tries == shown) return@LaunchedEffect
        shown = tries
        if (field == null) return@LaunchedEffect
        if (field !in TYPED) form.leaveField()
        // Once the problems are drawn: they make their fields higher.
        withFrameNanos { }
        val place = form.places.of(field)
        place.requester.bringIntoView(Rect(0f, -room, place.size.width.toFloat(), place.size.height + room))
    }
}

/** What a sheet opened from the form made (a new account's id), as soon as the ledger on screen has it. */
@Composable
internal fun OnMade(key: String, isThere: (String) -> Boolean, onMade: (String) -> Unit) {
    val nav = LocalNav.current
    val then by rememberUpdatedState(onMade)
    val made = nav.results[key]?.takeIf(isThere) ?: return
    LaunchedEffect(made) {
        nav.results.remove(key)
        then(made)
    }
}

// ---- Category ----------------------------------------------------------------------

@Composable
private fun CategoryPart(form: Form, label: String, existing: Transaction?) {
    val book = LocalBook.current
    val nav = LocalNav.current
    val draft = form.draft
    val key = rememberSaveable { Ids.new() }
    Box(Modifier.at(form.places.of("categoryId"))) {
        CategoryChips(label, draft.categoryKind, draft.categoryId, { form.choose(draft.withCategory(it)) }, { form.leaveField(); nav.open(Sheet.NewCategory(draft.categoryKind, key)) }, form.problems["categoryId"], kept = existing?.categoryId)
    }
    OnMade(key, { book.category(it) != null }) { id -> book.category(id)?.let { form.onChange(draft.withCategory(it)) } }
}

// ---- Accounts ----------------------------------------------------------------------

/** A transfer while there is only one account to choose. */
internal fun EntryDraft.needsAnotherAccount(book: Book): Boolean =
    type == EntryType.TRANSFER && book.accounts.count { it.isActive || it.id == accountId || it.id == toAccountId } < 2

@Composable
private fun AccountsPart(form: Form, existing: Transaction?) {
    val book = LocalBook.current
    val nav = LocalNav.current
    val draft = form.draft
    val transfer = draft.type == EntryType.TRANSFER
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val fromKey = rememberSaveable { Ids.new() }
    val toKey = rememberSaveable { Ids.new() }
    val label = when (draft.type) {
        EntryType.INCOME -> "Received in"
        EntryType.TRANSFER -> "From"
        else -> "Paid from"
    }

    Column(verticalArrangement = Arrangement.spacedBy(if (transfer) 4.dp else 0.dp)) {
        AccountInput(book.account(draft.accountId), label, form, "accountId") { picking = "from" }
        if (transfer) {
            AccountInput(book.account(draft.toAccountId), "To", form, "toAccountId", end = {
                HIconButton(Lucide.ArrowUpDown, "Swap accounts", { form.choose(draft.swapped()) }, Modifier.offset(x = 7.dp), framed = true, size = 34.dp, enabled = draft.accountId != null && draft.toAccountId != null)
            }) { picking = "to" }
            if (draft.needsAnotherAccount(book)) {
                Note("Transfers need two accounts.", modifier = Modifier.padding(top = 8.dp), action = { HButton("Add another account", { form.leaveField(); nav.open(Sheet.NewAccount(resultKey = toKey)) }, kind = ButtonKind.SECONDARY, compact = true, icon = Lucide.Plus) })
            }
        }
    }
    if (draft.needsToAmount(book.live)) ReceivedPart(form)

    // The ones it was on, inactive since: it may go back there.
    val kept = setOfNotNull(existing?.accountId, existing?.toAccountId)
    when (picking) {
        "from" -> AccountPicker(draft.accountId, { form.onChange(draft.withAccount(it)) }, { picking = null }, title = if (transfer) "From account" else label, onNew = { nav.open(Sheet.NewAccount(resultKey = fromKey)) }, kept = kept)
        "to" -> AccountPicker(draft.toAccountId, { form.onChange(draft.withToAccount(it)) }, { picking = null }, title = "To account", onNew = { nav.open(Sheet.NewAccount(resultKey = toKey)) }, kept = kept)
    }
    OnMade(fromKey, { book.account(it) != null }) { form.onChange(draft.withAccount(it)) }
    OnMade(toKey, { book.account(it) != null }) { form.onChange(draft.withToAccount(it)) }
}

@Composable
private fun AccountInput(account: Account?, label: String, form: Form, field: String, end: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    SelectInput(
        account?.name, onClick, Modifier.at(form.places.of(field)), label = label, placeholder = "Choose an account", error = form.problems[field],
        leading = account?.let { { AccountBadge(it, size = 30.dp) } }, labelEnd = end,
    )
}

/** Between two currencies: what arrived, and the rate the two amounts mean. */
@Composable
private fun ReceivedPart(form: Form) {
    val book = LocalBook.current
    val draft = form.draft
    val from = book.account(draft.accountId) ?: return
    val to = book.account(draft.toAccountId) ?: return
    AmountInput(
        draft.toAmount, { form.onChange(draft.copy(toAmount = it)) }, Modifier.at(form.places.of("toAmount")),
        label = "Amount received in ${to.name}", currency = to.currency, error = form.problems["toAmount"],
        hint = rateOf(Money.parseInput(draft.amount), from.currency, Money.parseInput(draft.toAmount), to.currency) ?: "${to.name} uses ${to.currency}.", imeAction = ImeAction.Done,
    )
}

/** "$1 = ৳122.50": what two amounts of the same worth say about their currencies, in the one worth more. */
internal fun rateOf(sent: Long?, from: String, received: Long?, to: String): String? {
    if (sent == null || received == null || sent <= 0 || received <= 0) return null
    val (dear, cheap) = if (sent <= received) from to to else to to from
    val rate = BigDecimal(maxOf(sent, received)).divide(BigDecimal(minOf(sent, received)), 2, RoundingMode.HALF_UP)
    if (rate.movePointRight(2) > BigDecimal(Money.MAX_MINOR)) return null
    return "${Money.symbol(dear)}1 = ${Money.format(rate.movePointRight(2).toLong(), cheap)}"
}

// ---- Date and time --------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DatePart(form: Form, use: EntryUse) {
    val book = LocalBook.current
    val draft = form.draft
    val today = book.today
    val yesterday = Dates.addDays(today, -1)
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val timed = use != EntryUse.RECURRING

    Column(Modifier.at(form.places.of("date"))) {
        SelectInput(
            dateName(draft.date, today), { picking = "date" }, label = if (use == EntryUse.RECURRING) "First payment" else "Date", error = form.problems["date"], trailingIcon = Lucide.CalendarDays,
            hint = "Counts from ${Words.long(draft.date).substringAfter(", ").removeSuffix(" ${today.take(4)}")}.".takeIf { use == EntryUse.ENTRY && draft.date > today },
            labelEnd = {
                FlowRow(Modifier.padding(bottom = chipRows().spacing), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = chipRows()) {
                    Chip("Today", draft.date == today, { form.choose(draft.copy(date = today)) })
                    if (use != EntryUse.RECURRING) Chip("Yesterday", draft.date == yesterday, { form.choose(draft.copy(date = yesterday)) })
                    if (timed && draft.time == null) DoingChip("Time", Lucide.Clock) { form.leaveField(); picking = "time" }
                }
            },
        )
        if (timed) {
            AnimatedVisibility(draft.time != null) {
                TimeInput(draft.time, { form.onChange(draft.copy(time = it)) }, Modifier.padding(top = 12.dp).at(form.places.of("time")), label = "Time", error = form.problems["time"])
            }
        }
    }
    when (picking) {
        "date" -> DatePick(draft.date, { form.onChange(draft.copy(date = it)); picking = null }, { picking = null }, latest = Dates.addYears(today, 1).takeIf { use != EntryUse.RECURRING })
        "time" -> TimePick(Dates.now(), { form.onChange(draft.copy(time = it)); picking = null }, { picking = null })
    }
}

/** "Tuesday, 22 December"; a day of another year is short enough to keep its year: "22 Dec 2025". */
private fun dateName(date: String, today: String): String = if (date.take(4) == today.take(4)) Words.long(date).removeSuffix(" ${date.take(4)}") else Words.medium(date)

// ---- The balance ------------------------------------------------------------------------

/** Keeping it out of the balance, and a word when the balance is known to include it already. */
@Composable
private fun BalancePart(form: Form, existing: Transaction?) {
    val c = Hisab.colors
    val book = LocalBook.current
    val draft = form.draft
    val accounts = listOfNotNull(book.account(draft.accountId), book.account(draft.toAccountId).takeIf { draft.type == EntryType.TRANSFER })
    // One recorded without a time keeps the moment it was recorded, as long as its date stays.
    val time = draft.time ?: existing?.takeIf { it.date == draft.date && it.time == null }?.loggedTime
    val settled = if (!draft.affectsBalance) emptyList() else accounts.mapNotNull { account ->
        KnownBalance.latest(account, book.summary(account.id)?.lastUpdate).takeIf { it.includes(draft.date, time, book.today) }?.let { account to it }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            ToggleRow(
                "Don't change the balance", !draft.affectsBalance, { form.choose(draft.copy(affectsBalance = !it)) },
                subtitle = if (draft.type == EntryType.TRANSFER) "Neither account's balance moves. Still listed with your transfers." else "Keeps ${accounts.firstOrNull()?.name ?: "the account"}'s balance as it is. Still counts in reports.",
            )
        }
        if (settled.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 4.dp)) {
                Icon(Lucide.History, contentDescription = null, tint = c.textTertiary, modifier = Modifier.onFirstLine(Hisab.type.small, 14.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    settled.joinToString(" and ") { (account, known) -> "${account.name}'s ${if (known.opening) "opening balance" else "latest balance update"} (${Words.within(known.date, book.today)})" } +
                        " already ${if (settled.size > 1) "include" else "includes"} this date, so it won't change the current balance.",
                    style = Hisab.type.small, color = c.textTertiary,
                )
            }
        }
    }
}

// ---- Who it was for -----------------------------------------------------------------------

@Composable
private fun ScopePart(form: Form) {
    val draft = form.draft
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Spent for", style = Hisab.type.label, color = Hisab.colors.text)
        Segmented(ExpenseScope.entries, draft.scope, Words::scope, { form.choose(draft.withScope(it)) }, mark = { ColorDot(scopeColor(it), size = 7.dp) })
    }
}

/** A transfer that is spending too, and what for. */
@Composable
private fun CountedPart(form: Form, existing: Transaction?) {
    val draft = form.draft
    HCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        ToggleRow(
            "Count this transfer as an expense", draft.countAsExpense, { form.choose(draft.copy(countAsExpense = it)) },
            subtitle = "For money that leaves your hands for good, like support sent to family. It moves between accounts once, and is also counted in spending.",
        )
        AnimatedVisibility(draft.countAsExpense) {
            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Hairline(Modifier.padding(top = 6.dp))
                CategoryPart(form, "Expense category", existing)
                ScopePart(form)
            }
        }
    }
}

// ---- Words -----------------------------------------------------------------------------------

/** What it was for. Typed before, a tap fills in the rest of it: category, account, and who it was for, unless chosen already. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DescriptionPart(form: Form, suggests: Boolean) {
    val book = LocalBook.current
    val draft = form.draft
    val place = form.places.of("description")
    var typing by remember { mutableStateOf(false) }
    Column(Modifier.at(place)) {
        TextInput(
            draft.description, { form.onChange(draft.copy(description = it.take(140))) }, Modifier.onFocusChanged { typing = it.isFocused }, label = "Description", optional = true, error = form.problems["description"],
            placeholder = when (draft.type) {
                EntryType.TRANSFER -> "e.g. ATM withdrawal"
                EntryType.INCOME -> "e.g. September salary"
                else -> "What was it for?"
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )
        if (suggests) {
            val typed = draft.description
            val found by produceState(emptyList<Transaction>(), typed, draft.type, book) {
                value = withContext(Dispatchers.Default) { book.entries.suggestions(typed, 12).sortedBy { it.type != draft.type }.take(4) }
            }
            if (typing && found.isNotEmpty()) {
                // They come up under the field, which stands just above the keyboard.
                LaunchedEffect(found) {
                    withFrameNanos { }
                    place.requester.bringIntoView()
                }
                FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = chipRows()) {
                    found.forEach { earlier ->
                        val category = book.category(earlier.categoryId)
                        DoingChip(earlier.description, if (category == null) Lucide.History else Lucide.ledger(category.icon)) { form.choose(draft.like(earlier, book.live)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotePart(form: Form) {
    val draft = form.draft
    // One that is there already stays open too, also when it is emptied to be written anew.
    var opened by rememberSaveable { mutableStateOf(draft.notes.isNotEmpty()) }
    val focus = remember { FocusRequester() }
    // Tapped a moment ago, to write: not again when the form comes back after a rotation.
    var tapped by remember { mutableStateOf(false) }
    LaunchedEffect(tapped) { if (tapped) focus.requestFocus() }
    if (opened || draft.notes.isNotEmpty() || "notes" in form.problems) {
        TextInput(
            draft.notes, { form.onChange(draft.copy(notes = it.take(2000))) }, Modifier.focusRequester(focus).at(form.places.of("notes")), label = "Notes", optional = true,
            placeholder = "Anything worth remembering", error = form.problems["notes"], singleLine = false, minLines = 3,
        )
    } else {
        DoingChip("Add a note", Lucide.StickyNote) {
            opened = true
            tapped = true
        }
    }
}

/** What a transfer does to its two accounts, in one line. */
@Composable
private fun TransferLine(draft: EntryDraft) {
    val book = LocalBook.current
    val from = book.account(draft.accountId) ?: return
    val to = book.account(draft.toAccountId) ?: return
    val sent = Money.parseInput(draft.amount)?.takeIf { it > 0 } ?: return
    val received = (if (from.currency == to.currency) sent else Money.parseInput(draft.toAmount))?.takeIf { it > 0 } ?: return
    if (from.id == to.id) return
    Note(
        listOfNotNull("${from.name} ${book.money(-sent, from.currency)}", "${to.name} ${book.money(received, to.currency, Money.Sign.ALWAYS)}", "counted as spending".takeIf { draft.countAsExpense }).joinToString(" · "),
        icon = Lucide.ArrowRight,
    )
}
