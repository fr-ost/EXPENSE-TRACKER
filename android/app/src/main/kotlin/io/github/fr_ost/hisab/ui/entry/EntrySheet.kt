package io.github.fr_ost.hisab.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.StartAccounts
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.NavRow
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.Prose
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A transaction being recorded, or opened to look at it, change it or delete it. */
@Composable
fun EntrySheet(sheet: Sheet, onClose: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    fun start() = StartAccounts(book.live, app.preferences::lastAccount)
    when (sheet) {
        is Sheet.NewEntry -> NewEntry({ EntryDraft.start(start(), sheet.date ?: book.today, sheet.type, sheet.accountId) }, onClose)
        is Sheet.AgainEntry -> NewEntry({ book.entry(sheet.id)?.let { again(it, book, start()) } ?: EntryDraft.start(start(), book.today) }, onClose)
        is Sheet.EditEntry -> OpenedEntry(sheet.id, onClose)
        else -> Unit
    }
}

/** The same transaction, today. An account or category put away since isn't chosen again. */
private fun again(t: Transaction, book: Book, start: StartAccounts): EntryDraft {
    val same = EntryDraft.again(t, book.today)
    return EntryDraft.start(start, book.today, t.type).like(t, book.live).copy(amount = same.amount, toAmount = same.toAmount, notes = same.notes)
}

/** Keeps a half-filled form through a rotation, the lock, or Android closing the app. */
private val DraftSaver: Saver<EntryDraft, String> = Saver(save = { Json.encodeToString(it) }, restore = { runCatching { Json.decodeFromString<EntryDraft>(it) }.getOrNull() })
private val ProblemsSaver: Saver<Map<String, String>, String> = Saver(save = { Json.encodeToString(it) }, restore = { runCatching { Json.decodeFromString<Map<String, String>>(it) }.getOrNull() })

/** A form being filled in: what is in it, and what was wrong at the last try. */
@Stable
private class Filling(draft: EntryDraft) {
    var draft by mutableStateOf(draft)
        private set
    var problems by mutableStateOf(emptyMap<String, String>())
        private set
    var tries by mutableIntStateOf(0)
        private set

    fun change(to: EntryDraft) {
        problems = problems.standing(draft, to)
        draft = to
    }

    fun refuse(found: Map<String, String>) {
        problems = found
        tries++
    }

    companion object {
        val Saver: Saver<Filling, Any> = listSaver(
            save = { listOf(with(DraftSaver) { save(it.draft) }, with(ProblemsSaver) { save(it.problems) }, it.tries) },
            restore = { (draft, problems, tries) ->
                DraftSaver.restore(draft as String)?.let { restored ->
                    Filling(restored).apply {
                        this.problems = ProblemsSaver.restore(problems as String).orEmpty()
                        this.tries = tries as Int
                    }
                }
            },
        )
    }
}

// ---- A new one --------------------------------------------------------------------------

@Composable
private fun NewEntry(begin: () -> EntryDraft, onClose: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    val first = rememberSaveable(saver = DraftSaver) { begin() }
    val form = rememberSaveable(saver = Filling.Saver) { Filling(first) }
    val draft = form.draft
    // One id for the whole form: a second tap can't add it twice.
    val id = rememberSaveable { Ids.new() }
    var done by rememberSaveable { mutableStateOf(false) }
    val accountKey = rememberSaveable { Ids.new() }
    val typed = draft.amount != first.amount || draft.toAmount != first.toAmount || draft.description != first.description || draft.notes != first.notes

    fun add(close: () -> Unit) {
        if (done) return
        val found = draft.problems(book.all, app.repository.clock())
        if (found.isNotEmpty()) return form.refuse(found)
        val account = book.account(draft.accountId)
        val amount = Money.parseInput(draft.amount) ?: 0
        val refused = changes.make(
            said = if (book.hidden) "${draft.type.title} added" else "Added ${book.money(amount, account?.currency ?: book.base)}",
            detail = listOfNotNull(
                draft.description.trim().ifEmpty { book.category(draft.categoryId)?.name ?: draft.type.title },
                if (draft.type == EntryType.TRANSFER) "${account?.name} to ${book.account(draft.toAccountId)?.name}" else account?.name,
                Words.day(draft.date, book.today).takeIf { draft.date != book.today },
            ).joinToString(" · "),
        ) { data -> listOf(Edits.addTransaction(data, draft.toInput(data.live()), app.repository.clock(draft.accountId, draft.toAccountId), id)) }
        if (refused != null) return form.refuse(mapOf(refused.field.orEmpty() to refused.message))
        done = true
        draft.accountId?.let { app.preferences.rememberAccount(draft.type, it) }
        close()
    }

    // Turned while it was closing: it is added.
    LaunchedEffect(Unit) { if (done) onClose() }

    val ready = book.activeAccounts.isNotEmpty()
    HSheet(
        "New transaction",
        onClose,
        unsaved = typed && !done,
        footer = if (!ready) null else ({ close -> HButton(addLabel(draft, book), { add(close) }, Modifier.weight(1f), enabled = !draft.needsAnotherAccount(book)) }),
    ) { close ->
        if (ready) {
            Column {
                PasteInstead(unsaved = typed) { close(); nav.open(Screen.Sms) }
                EntryFields(draft, form::change, form.problems, form.tries, Modifier.padding(top = 16.dp))
            }
        } else {
            EmptyState(
                Lucide.Wallet, "Add an account first", "Transactions are recorded against an account: cash, bank, bKash, a card.",
                action = { HButton("Add account", { nav.open(Sheet.NewAccount(resultKey = accountKey)) }, icon = Lucide.Plus) },
            )
        }
    }
    OnMade(accountKey, { book.account(it) != null }) { form.change(draft.withAccount(it)) }
}

/** "Add expense · ৳1,200", without the amount while there is none, or while amounts are hidden. */
private fun addLabel(draft: EntryDraft, book: Book): String {
    val amount = Money.parseInput(draft.amount)?.takeIf { it > 0 && !book.hidden }
    return "Add ${draft.type.title.lowercase()}" + amount?.let { " · ${book.money(it, book.account(draft.accountId)?.currency ?: book.base)}" }.orEmpty()
}

/** The way to add it from its SMS. Asks first when something is typed here already. */
@Composable
private fun PasteInstead(unsaved: Boolean, onOpen: () -> Unit) {
    val c = Hisab.colors
    var asking by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(Hisab.control).background(c.surfaceSubtle).border(1.dp, c.border, Hisab.control).clickable(role = Role.Button) { if (unsaved) asking = true else onOpen() }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.MessageSquareText, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            buildAnnotatedString {
                append("Have a bank or bKash SMS? ")
                withStyle(SpanStyle(color = c.accentText)) { append("Paste it instead") }
            },
            style = Hisab.type.label, color = c.textSecondary,
        )
    }
    if (asking) {
        ConfirmDialog(
            "Discard what you typed?", "It isn't saved yet.", "Discard", cancel = "Keep editing",
            onConfirm = { asking = false; onOpen() }, onDismiss = { asking = false },
        )
    }
}

// ---- One that is recorded ---------------------------------------------------------------------

/** Opened from a list. Deleted while it is open (an Undo, another screen), it closes. */
@Composable
private fun OpenedEntry(id: String, onClose: () -> Unit) {
    val now = LocalBook.current.entry(id)
    // What it was, for the sheet to show while it slides away.
    val last = remember { arrayOfNulls<Transaction>(1) }
    var leaving by remember { mutableStateOf(false) }
    if (now != null) last[0] = now
    LaunchedEffect(now == null) {
        if (now == null && !leaving) {
            // One recorded a moment ago may not be on the screen's ledger yet.
            if (last[0] == null) delay(1_000)
            onClose()
        }
    }
    val shown = now ?: last[0] ?: return
    if (shown.type == EntryType.ADJUSTMENT) AdjustmentSheet(shown, { leaving = true }, onClose) else EditEntry(shown, { leaving = true }, onClose)
}

@Composable
private fun EditEntry(t: Transaction, onLeaving: () -> Unit, onClose: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    val form = rememberSaveable(saver = Filling.Saver) { Filling(EntryDraft.of(t)) }
    val draft = form.draft
    var done by remember { mutableStateOf(false) }
    val changed = draft.toInput(book.live) != EntryDraft.of(t).toInput(book.live)

    fun save(close: () -> Unit) {
        if (done) return
        if (changed) {
            val clock = app.repository.clock(draft.accountId, draft.toAccountId)
            val found = draft.problems(book.all, clock, t)
            if (found.isNotEmpty()) return form.refuse(found)
            val refused = changes.make("${draft.type.title} updated", book.title(draft)) { data -> Edits.changeTransaction(data, t.id, draft.toInput(data.live()), clock) }
            if (refused != null) return form.refuse(mapOf(refused.field.orEmpty() to refused.message))
        }
        done = true
        close()
    }

    fun next(sheet: Sheet, close: () -> Unit) {
        // With something changed here, the other sheet opens on top and this one waits.
        if (!changed) close()
        nav.open(sheet)
    }

    HSheet(
        "Edit transaction",
        onClose,
        unsaved = changed && !done,
        footer = { close ->
            DeleteEntry(t, onDeleted = { onLeaving(); done = true; close() })
            HButton("Save changes", { save(close) }, Modifier.weight(1f))
        },
    ) { close ->
        EntryFields(draft, form::change, form.problems, form.tries, existing = t)
        About(t, onAgain = { next(Sheet.AgainEntry(t.id), close) }, onRepeat = { next(Sheet.NewRecurring(t.id), close) })
    }
}

/** What a change is about, for the message after it: its description, or else its category. */
private fun Book.title(draft: EntryDraft): String = draft.description.trim().ifEmpty { category(draft.categoryId)?.name ?: draft.type.title }

/** Where it came from and when, and what else can be done with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(t: Transaction, onAgain: () -> Unit, onRepeat: () -> Unit) {
    val book = LocalBook.current
    val nav = LocalNav.current
    val rule = t.recurringId?.let { id -> book.live.recurring.firstOrNull { it.id == id } }
    Column(Modifier.padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rule != null) ListCard { NavRow("From a recurring transaction", Lucide.Repeat, { nav.open(Sheet.EditRecurring(rule.id)) }, subtitle = Words.schedule(rule.frequency, rule.startDate)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
            HButton("Add again", onAgain, kind = ButtonKind.SECONDARY, icon = Lucide.Copy, compact = true)
            if (rule == null) HButton("Repeat…", onRepeat, kind = ButtonKind.SECONDARY, icon = Lucide.Repeat, compact = true)
        }
        val (date, time) = Dates.local(t.createdAt)
        Prose("${if (t.smsKey != null) "Added from an SMS" else "Recorded"} on ${Words.medium(date)} at ${Words.time(time)}.", Hisab.type.small, color = Hisab.colors.textTertiary)
    }
}

/** The red bin: asks, says what goes with it, and can be taken back. */
@Composable
private fun DeleteEntry(t: Transaction, onDeleted: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    HIconButton(Lucide.Trash2, "Delete transaction", { asking = true }, tint = Hisab.colors.negativeText, size = 48.dp)
    if (asking) DeleteDialog(t, onDeleted) { asking = false }
}

@Composable
private fun DeleteDialog(t: Transaction, onDeleted: () -> Unit, onDismiss: () -> Unit) {
    val book = LocalBook.current
    val changes = LocalChanges.current
    val adjustment = t.type == EntryType.ADJUSTMENT
    val gone = remember(book, t.id) { Edits.deleteTransaction(book.all, t.id) }
    val fee = t.smsKey?.takeIf { it.endsWith(":0") }?.let { key -> book.live.transactions.firstOrNull { it.smsKey == key.dropLast(1) + "1" } }
    ConfirmDialog(
        if (adjustment) "Delete this adjustment?" else "Delete this transaction?",
        listOfNotNull(
            "Balances and reports will be recalculated without it.",
            (if (gone.size > 2) "The balances reported by its two SMS go with it." else "The balance reported by its SMS goes with it.").takeIf { gone.size > 1 },
            fee?.let { "The ${book.money(it.amount, book.account(it.accountId)?.currency ?: book.base)} fee from the same SMS stays: delete it on its own if it should go too." },
            "The recurring transaction it came from goes on.".takeIf { t.recurringId != null && book.live.recurring.any { it.id == t.recurringId && it.isActive } },
        ).joinToString(" "),
        "Delete",
        onConfirm = {
            onDismiss()
            changes.make("${t.type.title} deleted", tell = true) { data -> Edits.deleteTransaction(data, t.id) } ?: onDeleted()
        },
        onDismiss = onDismiss,
    )
}

/** A balance adjustment from earlier: looked at, or deleted. */
@Composable
private fun AdjustmentSheet(t: Transaction, onLeaving: () -> Unit, onClose: () -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val account = book.account(t.accountId)
    var asking by rememberSaveable { mutableStateOf(false) }
    HSheet("Balance adjustment", onClose) { close ->
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                FitText(book.money(t.amount, account?.currency ?: book.base, Money.Sign.ALWAYS), Hisab.type.hero, color = if (t.amount < 0) c.negativeText else c.positiveText, textAlign = TextAlign.Center)
                Text(listOfNotNull(account?.name, Words.long(t.date)).joinToString(" · "), style = Hisab.type.small, color = c.textSecondary, textAlign = TextAlign.Center)
            }
            t.notes?.let { Note(it) }
            Text(
                "Adjustments correct an account's balance without counting as income or spending. To change one, delete it and use Update balance on the account instead.",
                style = Hisab.type.small, color = c.textTertiary,
            )
            HButton("Delete adjustment", { asking = true }, Modifier.fillMaxWidth(), kind = ButtonKind.DANGER, icon = Lucide.Trash2)
        }
        if (asking) DeleteDialog(t, onDeleted = { onLeaving(); close() }) { asking = false }
    }
}
