package io.github.fr_ost.hisab.ui.recurring

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.RecurringInput
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.StartAccounts
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.entry.EntryFields
import io.github.fr_ost.hisab.ui.entry.EntryUse
import io.github.fr_ost.hisab.ui.entry.OnMade
import io.github.fr_ost.hisab.ui.entry.standing
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.DateInput
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.serialization.json.Json

/** The end date's name among the problems, as Recurrings gives it. */
private const val END = "endDate"

/** A form half filled in is kept when the phone is turned or Android takes the app's memory back. */
private val DraftSaver = Saver<EntryDraft, String>({ Json.encodeToString(EntryDraft.serializer(), it) }, { runCatching { Json.decodeFromString(EntryDraft.serializer(), it) }.getOrNull() })

/** A new recurring transaction (empty, or like one already recorded), or one being changed. */
@Composable
fun RecurringSheet(sheet: Sheet, onClose: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    if (sheet is Sheet.EditRecurring) {
        val recorded by app.repository.data.collectAsStateWithLifecycle()
        val now = recorded?.recurring?.firstOrNull { it.id == sheet.id && !it.deleted }
        // Deleted from its own form: what it was stays on the sheet while that slides away.
        val seen = remember { arrayOf(now) }
        if (now != null) seen[0] = now
        val rule = seen[0]
        if (rule == null) LaunchedEffect(Unit) { onClose() } else RecurringForm(rule, remember(rule.id) { EntryDraft.of(rule.entry()) }, onClose, gone = now == null)
    } else {
        val like = (sheet as? Sheet.NewRecurring)?.like
        val earlier = remember { book.entry(like) }
        val start = remember { earlier?.let { EntryDraft.again(it, book.today) } ?: EntryDraft.start(StartAccounts(book.live, app.preferences::lastAccount), book.today) }
        RecurringForm(null, start, onClose, after = earlier?.date)
    }
}

/**
 * What repeats, how often, until when. It says what saving will do: when the
 * first one comes, or how many are added at once. `after` is the date of the
 * transaction it was started from: that one is recorded already, so the first
 * one is the next in line. `gone`: the rule was deleted meanwhile.
 */
@Composable
fun RecurringForm(rule: Recurring?, start: EntryDraft, onClose: () -> Unit, after: String? = null, gone: Boolean = false) {
    val app = LocalApp.current
    val book = LocalBook.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    val notices = LocalNotices.current

    /** The next in line after a transaction recorded already. */
    fun following(frequency: Frequency): String? = after?.let {
        Recurrings.occurrenceDate(it, frequency, Recurrings.firstIndexOnOrAfter(it, frequency, Dates.addDays(maxOf(it, book.today), 1)))
    }

    val first = remember(start) { following(Frequency.MONTHLY)?.let { start.copy(date = it) } ?: start }
    val id = rememberSaveable { rule?.id ?: Ids.new() }
    val createdAt = rememberSaveable { System.currentTimeMillis() }
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(first) }
    var frequency by rememberSaveable { mutableStateOf(rule?.frequency ?: Frequency.MONTHLY) }
    var ends by rememberSaveable { mutableStateOf(rule?.endDate != null) }
    var end by rememberSaveable { mutableStateOf(rule?.endDate) }
    var past by rememberSaveable { mutableStateOf(false) }
    var active by rememberSaveable { mutableStateOf(rule?.isActive ?: true) }
    var problems by rememberSaveable { mutableStateOf(emptyMap<String, String>()) }
    var tries by rememberSaveable { mutableIntStateOf(0) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }

    // A new account made from here comes back under this name.
    val accountKey = rememberSaveable { Ids.new() }

    val today = book.today
    val began = rule == null && draft.date < today && Dates.isValid(draft.date)
    val counted = remember(draft.date, frequency, today) { countedFrom(draft.date, after, frequency, today) }
    val from = remember(book, draft.date, frequency, past) {
        when {
            rule == null -> if (began && past) 0 else Recurrings.firstIndexOnOrAfter(counted, frequency, today)
            rule.startDate == draft.date && rule.frequency == frequency -> rule.occurrenceIndex
            else -> Recurrings.firstIndexOnOrAfter(draft.date, frequency, today, book.live.transactions.filter { it.recurringId == rule.id }.mapNotNull { it.occurrenceDate }.maxOrNull())
        }
    }
    // Switched on again, it goes on from today: what was missed while it was paused stays out.
    val index = if (rule != null && active && !rule.isActive) maxOf(from, Recurrings.firstIndexOnOrAfter(counted, frequency, today)) else from
    val until = if (ends) end ?: Recurrings.occurrenceDate(counted, frequency, index + if (frequency == Frequency.YEARLY) 2 else 11) else null
    val plan = remember(counted, frequency, until, today, index) { Plan(counted, frequency, until, today, index) }

    fun input() = draft.toInput(book.live).let {
        RecurringInput(
            type = it.type, amount = it.amount, accountId = it.accountId, toAccountId = it.toAccountId, toAmount = it.toAmount, categoryId = it.categoryId,
            countAsExpense = it.countAsExpense, scope = it.scope, description = it.description, notes = it.notes, frequency = frequency, startDate = counted, endDate = until,
        )
    }

    // Saved: the sheet takes a moment to slide away, with the button that did it.
    var done by rememberSaveable { mutableStateOf(false) }
    // Turned while it was closing.
    LaunchedEffect(Unit) { if (done) onClose() }

    fun save(close: () -> Unit) {
        if (done) return
        val found = LinkedHashMap(draft.problems(book.live, app.repository.clock(), rule?.entry()))
        // The usual words for a date far ahead advise to use a recurring transaction.
        if ("date" in found && Dates.isValid(draft.date)) found["date"] = "Choose a first date within a year from today."
        when {
            until == null -> Unit
            until < draft.date -> found[END] = "The end date must be after the start date."
            rule == null && plan.count == 0 -> found[END] = "Nothing would be added by then. Choose a later date."
        }
        tries++
        problems = found
        if (found.isNotEmpty()) return

        var saved: List<Synced> = emptyList()
        val outcome = app.repository.edit { data ->
            when {
                rule == null -> Recurrings.create(data, input(), today, backfill = began && past, id = id, createdAt = createdAt)
                active && !rule.isActive -> {
                    val changed = Recurrings.update(data, id, input().copy(isActive = false), today)
                    Recurrings.setActive(data.withRecords(changed), id, true, today)
                }
                else -> Recurrings.update(data, id, input().copy(isActive = active), today)
            }.also { saved = it }
        }
        val now = saved.firstOrNull() as? Recurring
        val name = now?.let(book::title).orEmpty()
        val next = now?.nextOccurrence
        val added = saved.size - 1
        val detail = listOfNotNull(
            when {
                added == 1 && began -> "One past payment has been added."
                added == 1 -> "The first one has just been added.".takeIf { rule == null } ?: "One has just been added."
                added > 1 -> "$added payments up to today have just been added."
                else -> null
            },
            when {
                now == null || !now.isActive -> "It is paused.".takeIf { now != null }
                next == null -> "There are no more after that."
                rule == null && added == 0 -> "The first one comes ${comingOn(next, today)}."
                else -> "The next one comes ${comingOn(next, today)}."
            },
        ).joinToString(" ")
        val refused = changes.say(outcome, if (rule == null) "$name repeats ${frequency.every}" else "$name saved", detail)
        val field = refused?.field
        when {
            refused == null -> { done = true; close() }
            field == null -> notices.problem(refused.message)
            else -> problems = mapOf(field to refused.message)
        }
    }

    val typed = draft != first || frequency != (rule?.frequency ?: Frequency.MONTHLY) || until != rule?.endDate || past || active != (rule?.isActive ?: true)
    HSheet(
        if (rule == null) "New recurring transaction" else "Edit recurring transaction",
        onClose,
        unsaved = typed && !gone && !done,
        footer = if (book.activeAccounts.isEmpty() && rule == null) null else { close ->
            if (rule != null) HIconButton(Lucide.Trash2, "Delete recurring transaction", { deleting = true }, tint = Hisab.colors.negativeText)
            val amount = Money.parseInput(draft.amount)?.takeIf { it > 0 && !book.hidden }
            HButton(
                when {
                    rule != null -> "Save changes"
                    amount != null -> "Add ${book.money(amount, book.account(draft.accountId)?.currency ?: book.base)} ${frequency.every}"
                    else -> "Add recurring transaction"
                },
                { save(close) }, Modifier.weight(1f), enabled = !gone,
            )
        },
    ) { close ->
        if (gone) LaunchedEffect(Unit) { close() }
        if (rule == null && book.activeAccounts.isEmpty()) {
            EmptyState(
                Lucide.Wallet, "Add an account first", "What repeats is added to one of your accounts: cash, a bank account, a mobile wallet.",
                action = { HButton("Add an account", { nav.open(Sheet.NewAccount(resultKey = accountKey)) }, icon = Lucide.Plus) },
            )
            return@HSheet
        }
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            EntryFields(
                draft,
                { now ->
                    problems = problems.standing(draft, now).let { if (now.date != draft.date) it - END else it }
                    draft = now
                },
                problems - END, tries, use = EntryUse.RECURRING, existing = rule?.entry(),
            )
            Column(Modifier.framed().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HowOften(frequency, counted) {
                    // Its first date follows, unless another one was picked by hand.
                    if (draft.date == following(frequency)) following(it)?.let { next -> draft = draft.copy(date = next) }
                    frequency = it
                    problems = problems - END - "date"
                }
                val alone = problems.keys == setOf(END)
                UntilWhen(ends, until, plan, if (rule == null) "payment" else "more payment", problems[END], if (alone) tries else 0, onEnds = { ends = it; problems = problems - END }) { end = it; problems = problems - END }
                if (began) ToggleRow("Record past payments too", past, { past = it; problems = problems - END }, subtitle = "Adds every one from ${Words.medium(draft.date)} to today. Otherwise it starts with the next one.")
                if (rule != null && rule.nextOccurrence != null) ToggleRow("Active", active, { active = it }, subtitle = if (active) null else "Paused: it adds nothing until you switch it on again.")
            }
            Comes(rule, plan, active, after)
            if (rule != null) Added(rule) { history = true }
        }
        if (deleting && rule != null) DeleteRule(rule) { deleting = false }
        if (history && rule != null) AddedSheet(rule) { history = false }
    }
    OnMade(accountKey, { book.account(it) != null }) { draft = draft.withAccount(it) }
}

/** How often, in a word and in full. */
@Composable
private fun HowOften(frequency: Frequency, start: String, onChange: (Frequency) -> Unit) {
    val c = Hisab.colors
    Text("Repeats", style = Hisab.type.label, color = c.textSecondary)
    Segmented(Frequency.entries.toList(), frequency, { it.title }, onChange)
    Text(Words.schedule(frequency, start), style = Hisab.type.small, color = c.textTertiary)
}

/** An end, if it has one, and how many (`what`) that leaves. `tries` goes up with each tap on the button while this alone is wrong: it is then scrolled into view. */
@Composable
private fun UntilWhen(ends: Boolean, until: String?, plan: Plan, what: String, problem: String?, tries: Int, onEnds: (Boolean) -> Unit, onEnd: (String) -> Unit) {
    val place = remember { BringIntoViewRequester() }
    var turnedOn by remember { mutableStateOf(false) }
    LaunchedEffect(tries) { if (tries > 0) place.bringIntoView() }
    ToggleRow("Ends on a date", ends, { onEnds(it); turnedOn = it }, subtitle = if (ends) null else "Otherwise it goes on until you pause or delete it.")
    AnimatedVisibility(ends) {
        val open = transition.currentState == EnterExitState.Visible
        LaunchedEffect(open) { if (open && turnedOn) place.bringIntoView() }
        DateInput(
            until, onEnd, LocalBook.current.today, Modifier.bringIntoViewRequester(place).padding(bottom = 6.dp), label = "Last payment on or before", error = problem,
            hint = plan.last?.let { "${Words.count(plan.count, what)}, the last on ${Words.medium(it)}." } ?: "No more are added by then.",
        )
    }
}

/** What saving does, and when the next ones come. */
@Composable
private fun Comes(rule: Recurring?, plan: Plan, active: Boolean, after: String?) {
    val today = LocalBook.current.today
    val ahead = plan.ahead(3)
    fun together(words: List<String>) = if (words.size < 2) words.joinToString() else words.dropLast(1).joinToString(", ") + " and " + words.last()
    val now = when {
        !active -> "Paused: it adds nothing until you switch it on again."
        plan.now == 1 -> if (rule == null) "The first one is added now, as you save." else "One is added now, as you save."
        plan.now > 1 -> "${plan.now} are added now, as you save."
        after != null -> "The one from ${Words.medium(after)} is recorded already: this goes on from there."
        rule != null -> "Changes count from the next one on. What it has added stays as it is."
        else -> null
    }
    val then = when {
        !active || ahead.isEmpty() -> null
        rule != null || plan.now > 0 || after != null -> "Next: ${together(ahead.map { comingDay(it, today) })}."
        // "First on 1 January, then on 1 February and 1 March."
        else -> "First ${comingOn(ahead.first(), today)}" + (if (ahead.size > 1) ", then ${comingOn(ahead[1], today)}" + ahead.drop(2).joinToString("") { " and ${comingDay(it, today)}" } else "") + "."
    }
    val text = listOfNotNull(now, then).joinToString(" ")
    if (text.isNotEmpty()) Note(text, if (plan.now > 0 && active) NoteTone.INFO else NoteTone.PLAIN, Lucide.CalendarClock)
}

/** How many it has added so far, to look at. */
@Composable
private fun Added(rule: Recurring, onOpen: () -> Unit) {
    val book = LocalBook.current
    val count = remember(book, rule.id) { book.live.transactions.count { it.recurringId == rule.id } }
    if (count == 0) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("It has added ${Words.count(count, "transaction")} so far.", style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.weight(1f))
        TextLink(if (count == 1) "See it" else "See them", onOpen)
    }
}
