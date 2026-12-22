package io.github.fr_ost.hisab.ui.sms

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.sms.Direction
import io.github.fr_ost.hisab.core.sms.SmsStatus
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.AccountPicker
import io.github.fr_ost.hisab.ui.CategoryPicker
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.entry.EntryFields
import io.github.fr_ost.hisab.ui.entry.EntryUse
import io.github.fr_ost.hisab.ui.entry.standing
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kind
import io.github.fr_ost.hisab.ui.kit.AmountInput
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Pick
import io.github.fr_ost.hisab.ui.kit.PickSheet
import io.github.fr_ost.hisab.ui.title
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One of a message's choices over the page: its account ("own"), a transfer's "other" side, the "category", or all of its fields ("edit"; "fix" shows at once what is missing). */
@Composable
internal fun SmsMessageSheet(what: String, message: ListedSms, on: SmsCardActions, onClose: () -> Unit) {
    val book = LocalBook.current
    val nav = LocalNav.current
    when (what) {
        "own" -> if (message.balanceOnly) {
            // A card's messages tell of limits, never of what it holds.
            PickSheet(
                "Which account is this balance for?",
                book.activeAccounts.filter { it.type != AccountType.CARD }.map { account ->
                    Pick(account.id, account.name, account.kind, book.summary(account.id)?.let { book.money(it.balance, account.currency) }) { AccountBadge(account) }
                },
                message.ownId, { on.list.pickAccount(message, it) }, onClose,
                extra = "New account" to { on.newAccount(message, other = false) },
            )
        } else {
            AccountPicker(message.ownId, { on.list.pickAccount(message, it) }, onClose, title = "Which account is it about?", onNew = { on.newAccount(message, other = false) })
        }
        "other" -> AccountPicker(
            message.otherId, { on.list.pickOther(message, it) }, onClose,
            title = if (message.item.parsed.direction == Direction.CREDIT) "Where did it come from?" else "Where did it go?",
            except = message.ownId,
            onNew = { on.newAccount(message, other = true, blank = message.missing == null) },
        )
        "category" -> CategoryPicker(
            message.form.categoryKind, message.form.categoryId, { on.list.pickCategory(message, it) }, onClose,
            onNew = { nav.open(Sheet.NewCategory(message.form.categoryKind, resultKey = CATEGORY_MADE + message.key)) },
        )
        else -> SmsEditSheet(message, complain = what == "fix", on, onClose)
    }
}

private val DraftSaver = Saver<EntryDraft, String>(save = { Json.encodeToString(it) }, restore = { Json.decodeFromString(it) })

/** The transaction a message makes, with every field, to be changed and added right here. What is changed stays on its card when the sheet is closed. */
@Composable
internal fun SmsEditSheet(message: ListedSms, complain: Boolean, on: SmsCardActions, onClose: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val list = on.list
    val fee = message.item.fee
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(message.form) }
    var feeText by rememberSaveable { mutableStateOf(message.change.fee ?: fee?.amount?.let(Money::editable).orEmpty()) }

    fun wrong(): Map<String, String> {
        val noFee = fee != null && message.item.includeFee && (Money.parseInput(feeText) ?: 0) <= 0
        return draft.problems(app.repository.data.value ?: book.live, app.repository.clock()) + if (noFee) mapOf("fee" to "Enter the fee, or switch it off.") else emptyMap()
    }

    var problems by rememberSaveable { mutableStateOf(if (complain) wrong() else emptyMap()) }
    var tries by rememberSaveable { mutableIntStateOf(if (complain) 1 else 0) }

    fun change(to: EntryDraft) {
        val now = if (to.type != draft.type) list.turned(draft, to, message) else to
        val moved = now.accountId != draft.accountId || now.toAccountId != draft.toAccountId || now.type != draft.type
        // An amount in dollars isn't one in taka: on an account in another currency it has to be typed.
        val next = if (moved) list.fitted(now, message) else now
        problems = problems.standing(draft, next)
        draft = next
        list.change(message.key) { it.copy(form = next, checked = true, pickedAccount = true) }
    }

    fun add() {
        problems = wrong()
        tries++
        if (problems.isNotEmpty()) return
        list.change(message.key) { it.copy(form = draft, checked = true, pickedAccount = true) }
        if (message.status == SmsStatus.DUPLICATE) on.addAnyway(message) else on.actions.run { add(listOf(message.key)) }
    }

    HSheet(
        "Edit before adding",
        onClose,
        subtitle = "What you change stays on the card.",
        footer = { HButton(if (message.status == SmsStatus.DUPLICATE) "Add anyway" else "Add", ::add, Modifier.fillMaxWidth(), busy = message.busy) },
    ) { close ->
        LaunchedEffect(message.finished) { if (message.finished) close() }
        val refused = message.item.error?.takeIf { message.status == SmsStatus.ERROR }
        val field = message.item.errorField
        val shown = if (refused != null && field != null) problems + (field.replace("fee.amount", "fee") to refused) else problems
        (refused?.takeIf { field == null || field.startsWith("fee.") && field != "fee.amount" } ?: shown[""])?.let {
            Note(it, NoteTone.NEGATIVE, Lucide.CircleAlert)
            Gap(12)
        }
        SmsText(message)
        Gap(6)
        list.foreignTo(draft, message)?.let {
            Note(it, NoteTone.WARNING, Lucide.TriangleAlert)
            Gap(14)
        }
        EntryFields(draft, ::change, shown, tries, use = EntryUse.SMS)
        SmsExtras(message, list, Modifier.padding(top = 18.dp)) {
            AmountInput(
                feeText,
                { now ->
                    feeText = now
                    problems = problems - "fee"
                    list.change(message.key) { it.copy(fee = now) }
                },
                label = "Fee", currency = book.account(message.ownId)?.currency ?: book.base, error = shown["fee"],
                hint = "Recorded from the same account, on the same date.",
            )
        }
        val recorded = message.item.similar?.takeIf { message.status == SmsStatus.DUPLICATE }?.let { book.entry(it.id) }
        if (recorded != null) {
            Gap(14)
            Note("“${book.title(recorded)}” looks like the same one. To link the SMS to it, close this and tap “Same, link it”.", NoteTone.WARNING, Lucide.TriangleAlert)
        }
    }
}
