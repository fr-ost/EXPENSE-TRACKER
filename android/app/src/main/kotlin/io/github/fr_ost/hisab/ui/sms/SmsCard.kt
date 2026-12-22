package io.github.fr_ost.hisab.ui.sms

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.defaultColor
import io.github.fr_ost.hisab.core.sms.Direction
import io.github.fr_ost.hisab.core.sms.IgnoreReason
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsStatus
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.EntryRow
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.Navigator
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.iconKey
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSwitch
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.Prose
import io.github.fr_ost.hisab.ui.kit.Tag
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.kit.alreadySaid
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.kit.onFirstLine
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title

/** What the buttons of a card do. `show` opens something of one message over the page ("edit:<its key>"). */
@Stable
internal class SmsCardActions(val actions: SmsActions, private val nav: Navigator, private val show: (String) -> Unit) {
    val list: SmsList get() = actions.list

    /** Add it, or when something is missing, open its fields, which say what. */
    fun add(message: ListedSms) {
        if (message.complete) actions.run { add(listOf(message.key)) } else pick("fix", message)
    }

    fun addAnyway(message: ListedSms) = actions.run { add(listOf(message.key), allowDuplicate = true) }
    fun link(message: ListedSms, id: String) = actions.run { add(listOf(message.key), sameAs = id) }
    fun saveBalance(message: ListedSms) = actions.run { add(listOf(message.key)) }
    fun undo(message: ListedSms) = actions.run { undo(message.key) }
    fun skip(message: ListedSms) = actions.run { skip(listOf(message.key)) }
    fun takeOff(message: ListedSms) = actions.run { clearFinished(message.key) }
    fun ignoreSender(name: String) = actions.run { ignoreSender(name) }

    /** Open one of its choices: its account ("own"), a transfer's "other" side, its "category", or all of its fields ("edit", "fix"). */
    fun pick(what: String, message: ListedSms) = show("$what:${message.key}")
    fun open(entryId: String) = nav.open(Sheet.EditEntry(entryId))

    /** Make the account the message lacks, filled in from it; with `blank` some other account for it. */
    fun newAccount(message: ListedSms, other: Boolean = message.missing == SmsImport.Missing.CASH, blank: Boolean = false) {
        val suggestion = message.suggestion.takeUnless { blank }
        // An account of that name was put away: it is taken out again as it was.
        if (suggestion != null && message.sleeping != null) {
            actions.run { addAccount(suggestion, message.currency) }
            return
        }
        nav.open(Sheet.NewAccount(suggestion?.name.orEmpty(), suggestion?.type, message.currency, suggestion?.openingBalance, suggestion?.openingDate, resultKey = (if (other) OTHER_MADE else OWN_MADE) + message.key))
    }
}

/**
 * One message, as on the website: what Hisab read in it, what still has to
 * be chosen or checked, and what can be done with it. What is chosen here
 * counts at once.
 */
@Composable
internal fun SmsCard(message: ListedSms, on: SmsCardActions, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val edge = when (message.status) {
        SmsStatus.REVIEW, SmsStatus.DUPLICATE -> c.warning.copy(alpha = 0.4f)
        SmsStatus.ERROR -> c.negative.copy(alpha = 0.4f)
        else -> Color.Transparent
    }
    HCard(modifier.border(1.dp, edge, Hisab.card), padding = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().background(if (message.finished) c.surfaceSubtle else c.surface).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 6.dp)) {
            CardHead(message)
            when {
                message.balanceOnly -> BalanceOnly(message, on)
                message.finished -> Outcome(message, on)
                else -> Pending(message, on)
            }
            Gap(4)
            SmsText(message)
            CardButtons(message, on)
        }
    }
}

// ---- What it says ------------------------------------------------------------------

/** What the message is called: what happened, or whose balance it reports. */
private fun Book.nameOf(message: ListedSms): String {
    val parsed = message.item.parsed
    val owner = account(message.ownId)?.name ?: parsed.provider?.name
    return when {
        message.balanceOnly -> if (owner == null) "Balance" else "$owner balance"
        parsed.ignored != null && parsed.ignored != IgnoreReason.FAILED && message.status == SmsStatus.IGNORED -> (owner ?: message.from?.sender)?.let { "Message from $it" } ?: "Message"
        message.item.draft.description.isNotBlank() && !message.item.unreadable -> message.item.draft.description
        message.item.unreadable -> "Message"
        else -> "SMS transaction"
    }
}

/** The amount as its account is written, with its sign; null when the message has none. */
private fun Book.amountOf(message: ListedSms): String? {
    val item = message.item
    val parsed = item.parsed
    val own = account(message.ownId)
    if (message.balanceOnly) return parsed.balance?.let { money(it, own?.currency ?: parsed.balanceCurrency ?: base) }
    val draft = item.draft
    val incoming = draft.type == EntryType.TRANSFER && parsed.direction == Direction.CREDIT
    // Of a transfer into an account in another currency the message says what arrived.
    val (amount, currency) = when {
        incoming && draft.toAmount != null -> draft.toAmount to own?.currency
        draft.amount != null -> draft.amount to (if (incoming) account(draft.accountId) ?: own else own)?.currency
        else -> parsed.amount to parsed.currency
    }
    val shown = currency ?: parsed.currency ?: base
    return when {
        amount == null -> null
        draft.type == EntryType.INCOME -> money(amount, shown, Money.Sign.ALWAYS)
        draft.type == EntryType.EXPENSE -> money(-amount, shown)
        else -> money(amount, shown)
    }
}

/** Why a message was skipped; the tag beside it says that it was. */
private fun reasonOf(reason: IgnoreReason) = when (reason) {
    IgnoreReason.OTP -> "Verification code"
    IgnoreReason.REMINDER -> "A reminder or statement"
    IgnoreReason.PROMO, IgnoreReason.FAILED, IgnoreReason.NO_AMOUNT -> reason.label
}

@Composable
private fun StatusTag(message: ListedSms) {
    val (text, tone) = when {
        message.busy -> (if (message.canUndo) "Undoing…" else if (message.finished || message.balanceOnly) "Saving…" else "Adding…") to NoteTone.PLAIN
        message.balanceOnly -> "Balance" to NoteTone.INFO
        else -> when (message.status) {
            SmsStatus.READY -> "Ready" to NoteTone.POSITIVE
            SmsStatus.REVIEW -> "Check" to NoteTone.WARNING
            SmsStatus.DUPLICATE -> "Possible duplicate" to NoteTone.WARNING
            SmsStatus.ADDED -> "Added" to NoteTone.POSITIVE
            SmsStatus.EXISTS -> "Already added" to NoteTone.PLAIN
            SmsStatus.IGNORED -> "Skipped" to NoteTone.PLAIN
            SmsStatus.ERROR -> "Couldn't add" to NoteTone.NEGATIVE
        }
    }
    Tag(text, tone)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardHead(message: ListedSms) {
    val c = Hisab.colors
    val book = LocalBook.current
    val item = message.item
    val own = book.account(message.ownId)
    val provider = item.parsed.provider
    val skipped = message.status == SmsStatus.IGNORED && !message.balanceOnly
    val amount = book.amountOf(message)
    // Of a message that is no transaction it only matters why.
    val reason = item.parsed.ignored.takeIf { skipped }?.let(::reasonOf)
    val said = if (reason != null) listOf(reason) else listOfNotNull(provider?.name ?: message.from?.sender, Words.day(item.draft.date, book.today), item.draft.time?.let(Words::time))
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
        when {
            own != null -> AccountBadge(own)
            provider != null -> IconBadge(Lucide.ledger(provider.kind.iconKey), c.palette(defaultColor(provider.kind)))
            else -> IconBadge(Lucide.MessageSquareText, c.palette("gray"))
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            WordsAndAmount(
                Modifier.fillMaxWidth(),
                words = { Text(book.nameOf(message), style = Hisab.type.bodyStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() }) },
                amount = {
                    val tone = when {
                        skipped -> c.textTertiary
                        item.draft.type == EntryType.INCOME && !message.balanceOnly -> c.positiveText
                        else -> c.text
                    }
                    if (amount != null || !skipped) FitText(amount ?: "—", Hisab.type.amount.copy(fontSize = Hisab.type.section.fontSize), color = tone)
                },
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Prose(said.joinToString(" · "), Hisab.type.small, Modifier.padding(end = 8.dp), color = c.textTertiary)
                StatusTag(message)
            }
        }
    }
}

// ---- What still has to be chosen or checked --------------------------------------------

/** A message that isn't dealt with yet: its choices, what it records besides, and what speaks against adding it. */
@Composable
private fun ColumnScope.Pending(message: ListedSms, on: SmsCardActions) {
    Gap(4)
    Choices(message, on)
    SmsExtras(message, on.list, Modifier.padding(top = 4.dp))
    Remarks(message, on)
    MissingAccount(message, on)
    if (message.status == SmsStatus.DUPLICATE) Duplicate(message, on)
    message.item.error?.let { Note(it, NoteTone.NEGATIVE, Lucide.CircleAlert, Modifier.padding(top = 8.dp)) }
}

/** Which account, where it went, the category and who it was for: each a tap away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(message: ListedSms, on: SmsCardActions) {
    val c = Hisab.colors
    val book = LocalBook.current
    val draft = message.item.draft
    val enabled = !message.busy

    @Composable
    fun AccountFact(id: String?, what: String, spoken: String) {
        val account = book.account(id)
        Fact(
            account?.name ?: "Choose account", "$spoken, ${account?.name ?: "not chosen"}", { on.pick(what, message) },
            icon = account?.let { Lucide.ledger(it.icon ?: it.type.iconKey) }, tint = account?.let { c.palette(it.color ?: defaultColor(it.type)) }, missing = account == null, enabled = enabled,
        )
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (draft.type == EntryType.TRANSFER) {
            val credit = message.item.parsed.direction == Direction.CREDIT
            AccountFact(draft.accountId, if (credit) "other" else "own", "From")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.ArrowRight, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                AccountFact(draft.toAccountId, if (credit) "own" else "other", "To")
            }
        } else {
            AccountFact(draft.accountId, "own", "Account")
        }
        if (draft.type != EntryType.TRANSFER || draft.countAsExpense) {
            val category = book.category(draft.categoryId)
            Fact(
                category?.name ?: "Choose category", "Category, ${category?.name ?: "not chosen"}", { on.pick("category", message) },
                icon = category?.let { Lucide.ledger(it.icon) }, tint = category?.let { c.palette(it.color) }, missing = category == null, enabled = enabled,
            )
        }
        if (message.form.spending) {
            val family = draft.scope == ExpenseScope.FAMILY
            val scope = if (family) ExpenseScope.FAMILY else ExpenseScope.PERSONAL
            val next = if (family) ExpenseScope.PERSONAL else ExpenseScope.FAMILY
            // Two of them: a tap is the other one.
            Fact(
                Words.scope(scope), "For, ${Words.scope(scope)}", { on.list.pickScope(message, next) },
                icon = if (family) Lucide.Users else Lucide.User, tint = scopeColor(scope), action = "Make it ${Words.scope(next)}", opens = false, enabled = enabled,
            )
        }
        if (draft.type == EntryType.TRANSFER && !draft.countAsExpense) Text("Transfer, not spending", style = Hisab.type.small, color = c.textTertiary)
    }
}

/** Something Hisab filled in that a tap changes, or one of the things it may be. */
@Composable
private fun Fact(
    text: String,
    spoken: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    tint: Color? = null,
    action: String = "Change",
    missing: Boolean = false,
    opens: Boolean = true,
    enabled: Boolean = true,
) {
    val c = Hisab.colors
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            // One with a long name is as high as its target; it still doesn't touch the next.
            .padding(vertical = 4.dp)
            .clip(Hisab.small)
            .background(c.surface)
            .border(1.dp, if (missing) c.warning.copy(alpha = 0.6f) else c.borderStrong, Hisab.small)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = action, onClick = onClick)
            .semantics { contentDescription = spoken }
            .heightIn(min = 34.dp)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint ?: c.textSecondary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
        }
        // Two accounts of one bank differ at the end of their names.
        Text(text, style = Hisab.type.label, color = if (missing) c.warningText else c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).alreadySaid())
        if (opens) {
            Spacer(Modifier.width(5.dp))
            Icon(Lucide.ChevronDown, contentDescription = null, tint = if (missing) c.warningText else c.textTertiary, modifier = Modifier.size(14.dp))
        }
    }
}

/** The fee as its own expense, and the balance the message reports: each can be left out. `feeField` changes the fee where there is room for it. */
@Composable
internal fun SmsExtras(message: ListedSms, list: SmsList, modifier: Modifier = Modifier, feeField: (@Composable () -> Unit)? = null) {
    val c = Hisab.colors
    val book = LocalBook.current
    val item = message.item
    val fee = item.fee
    val reported = message.reported
    if (fee == null && reported == null) return
    Column(modifier.fillMaxWidth().clip(Hisab.control).background(c.surfaceSubtle)) {
        if (fee != null) {
            val currency = book.account(message.ownId)?.currency ?: item.parsed.currency ?: book.base
            Extra(item.includeFee, !message.busy, { on -> list.change(message.key) { it.copy(includeFee = on) } }) {
                Sentence("Also record the ", fee.amount?.let { book.money(it, currency) }, if (fee.amount == null) "fee as an expense" else " fee as an expense")
            }
            if (feeField != null && item.includeFee) Box(Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 14.dp)) { feeField() }
        }
        if (fee != null && reported != null) Hairline(inset = 14.dp)
        if (reported != null) {
            val (account, balance) = reported
            Extra(item.includeBalance, !message.busy, { on -> list.change(message.key) { it.copy(includeBalance = on) } }) {
                Sentence(if (message.older) "Save ${account.name} balance of " else "Update ${account.name} balance to ", book.money(balance, account.currency, alwaysDecimals = true))
                BalanceRemark(message)
            }
        }
    }
}

/** How the balance in the message compares with Hisab's. */
@Composable
private fun BalanceRemark(message: ListedSms) {
    val c = Hisab.colors
    val book = LocalBook.current
    val account = message.reported?.first ?: return
    val check = message.check
    when {
        message.older -> Text("It's older than ${account.name}'s latest balance, which stays current.", style = Hisab.type.small, color = c.textTertiary)
        check == null -> Unit
        check.matches -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.CircleCheck, contentDescription = null, tint = c.positiveText, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
            Text("Matches Hisab", style = Hisab.type.small, color = c.positiveText)
        }
        else -> Prose(
            "Replaces ${book.money(check.expected, check.account.currency, alwaysDecimals = true)}, what Hisab ${if (check.afterPending) "would show after adding" else "shows now"}",
            Hisab.type.small, color = c.textTertiary,
        )
    }
}

/** A sentence with its amount in stronger letters. */
@Composable
private fun Sentence(before: String, amount: String?, after: String = "") {
    val c = Hisab.colors
    Text(
        buildAnnotatedString {
            append(before)
            if (amount != null) withStyle(SpanStyle(color = c.text, fontWeight = FontWeight.Medium)) { append(amount) }
            append(after)
        },
        style = Hisab.type.small,
        color = c.textSecondary,
    )
}

@Composable
private fun Extra(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit, words: @Composable ColumnScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), content = words)
        Spacer(Modifier.width(12.dp))
        HSwitch(checked, enabled = enabled)
    }
}

/** What to check first, and when that is which account, the likely ones to choose from. */
@Composable
private fun Remarks(message: ListedSms, on: SmsCardActions) {
    val c = Hisab.colors
    val book = LocalBook.current
    if (message.remarks.isEmpty() && message.choices.isEmpty()) return
    Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(Hisab.control).background(c.warningSoft).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        message.remarks.forEach { remark ->
            Row(verticalAlignment = Alignment.Top) {
                Icon(Lucide.TriangleAlert, contentDescription = null, tint = c.warningText, modifier = Modifier.onFirstLine(Hisab.type.small, 14.dp))
                Spacer(Modifier.width(8.dp))
                Text(remark, style = Hisab.type.small, color = c.warningText)
            }
        }
        if (message.choices.isNotEmpty()) {
            if (message.remarks.none { it.endsWith("?") || it.startsWith("Choose the account") || it.startsWith("Check the account") }) Text("Which account is it about?", style = Hisab.type.small, color = c.warningText)
            AccountChips(message, message.choices, message.choices.size < book.activeAccounts.size, on)
        }
    }
}

/** The accounts it is likely about, another one, or the one it names but Hisab doesn't have. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountChips(message: ListedSms, accounts: List<Account>, more: Boolean, on: SmsCardActions) {
    val c = Hisab.colors
    val suggestion = message.suggestion?.takeIf { it.name.isNotBlank() }
    val enabled = !message.busy
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { account ->
            Fact(
                account.name, "It is ${account.name}", { on.list.pickAccount(message, account.id) },
                icon = Lucide.ledger(account.icon ?: account.type.iconKey), tint = c.palette(account.color ?: defaultColor(account.type)), action = "Choose", opens = false, enabled = enabled,
            )
        }
        if (suggestion != null) Fact("Add ${suggestion.name}", "Add ${suggestion.name} as an account", { on.newAccount(message, other = false) }, icon = Lucide.Plus, action = "Add", opens = false, enabled = enabled)
        if (more) Fact("Another", "Another account", { on.pick("own", message) }, icon = Lucide.Ellipsis, action = "Choose", opens = false, enabled = enabled)
    }
}

/** The account the message is about doesn't exist yet, or Cash for a withdrawal. */
@Composable
private fun MissingAccount(message: ListedSms, on: SmsCardActions) {
    val c = Hisab.colors
    val book = LocalBook.current
    val missing = message.missing ?: return
    val suggestion = message.suggestion
    val name = suggestion?.name.orEmpty()
    val cash = missing == SmsImport.Missing.CASH
    val parsed = message.item.parsed
    Column(Modifier.padding(top = 8.dp).fillMaxWidth().framed().padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 4.dp)) {
        Text(
            when {
                message.sleeping != null -> "$name is one of your accounts, but it isn't active."
                cash && parsed.direction == Direction.CREDIT -> "No Cash account yet for where this came from."
                cash -> "No Cash account yet for this withdrawal."
                parsed.provider == null && parsed.accountDigits != null -> "No account ending ${parsed.accountDigits} yet."
                else -> "No account for ${parsed.provider?.name ?: "this message"} yet."
            },
            style = Hisab.type.small, color = c.textSecondary,
        )
        Buttons {
            HButton(
                when {
                    message.sleeping != null -> "Use $name again"
                    name.isBlank() -> "Add an account"
                    else -> "Add $name as an account"
                },
                { on.newAccount(message) }, icon = if (message.sleeping != null) Lucide.RotateCcw else Lucide.Plus, compact = true, enabled = !message.busy,
            )
            if (book.activeAccounts.isNotEmpty()) HButton("Use another account", { on.pick(if (cash) "other" else "own", message) }, kind = ButtonKind.SECONDARY, compact = true, enabled = !message.busy)
        }
    }
}

/** Something like it is recorded already: that entry beside it, and whether it is the same one. */
@Composable
private fun Duplicate(message: ListedSms, on: SmsCardActions) {
    val c = Hisab.colors
    val book = LocalBook.current
    val similar = message.item.similar ?: return
    val recorded = book.entry(similar.id)
    Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(Hisab.control).background(c.warningSoft).padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 4.dp)) {
        Text(if (message.joins) "This looks like the other half of a transfer:" else "This looks recorded already:", style = Hisab.type.small, color = c.warningText)
        if (recorded != null) {
            Box(Modifier.padding(top = 8.dp, bottom = 8.dp).clip(Hisab.control).background(c.surface)) {
                EntryRow(recorded, showDate = true, padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp))
            }
        }
        Text(
            when {
                message.joins -> "If it is, linking makes one transfer out of the two halves."
                message.reported != null && message.item.includeBalance -> "If it's the same one, the SMS is linked to it and sets the balance."
                else -> "If it's the same one, the SMS is linked to it and nothing is added twice."
            },
            style = Hisab.type.small, color = c.warningText,
        )
        Buttons {
            HButton("Same, link it", { on.link(message, similar.id) }, compact = true, busy = message.busy)
            HButton("Add anyway", { on.addAnyway(message) }, kind = ButtonKind.SECONDARY, compact = true, enabled = !message.busy)
        }
    }
}

/** "Your balance is Tk 8,000": nothing to add, it sets the account's balance. */
@Composable
private fun ColumnScope.BalanceOnly(message: ListedSms, on: SmsCardActions) {
    val c = Hisab.colors
    val book = LocalBook.current
    val reported = message.reported
    if (reported == null) {
        if (message.item.balanceSaved) return
        Gap(8)
        Text("Which account is this balance for?", style = Hisab.type.small, color = c.textSecondary)
        val open = book.activeAccounts.count { it.id !in message.choices.map(Account::id) }
        AccountChips(message, message.choices, open > 0, on)
        return
    }
    val (account, balance) = reported
    val amount = book.money(balance, account.currency, alwaysDecimals = true)
    if (message.item.balanceSaved) {
        Saved("${account.name} balance set to $amount")
        return
    }
    Remarks(message, on)
    Gap(8)
    Sentence("Set ${account.name} balance ${message.heldOn?.let { "${Words.within(it, book.today)} " }.orEmpty()}to ", amount)
    val now = book.summary(account.id)?.balance
    Prose(
        when {
            message.older -> "It's older than ${account.name}'s latest balance, which stays current."
            message.heldOn != null -> "What is recorded after that day still counts."
            now == balance -> "That is what Hisab shows now."
            now != null -> "Replaces ${book.money(now, account.currency, alwaysDecimals = true)}, what Hisab shows now."
            else -> ""
        },
        Hisab.type.small, color = c.textTertiary,
    )
    message.item.error?.let { Note(it, NoteTone.NEGATIVE, Lucide.CircleAlert, Modifier.padding(top = 8.dp)) }
}

/** What became of a message that is dealt with: where it was recorded, or why it is no transaction. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Outcome(message: ListedSms, on: SmsCardActions) {
    val c = Hisab.colors
    val book = LocalBook.current
    val item = message.item
    if (message.status == SmsStatus.IGNORED) return
    val entry = item.addedIds.firstOrNull()?.let(book::entry)
    if (entry != null) {
        val from = book.account(entry.accountId)?.name
        val to = book.account(entry.toAccountId)?.name
        val fee = item.fee?.amount?.takeIf { item.addedIds.size > 1 }?.let { "Fee ${book.money(it, book.account(entry.accountId)?.currency ?: book.base)}" }
        // Linked to one recorded before, under its own name.
        val named = book.title(entry).takeIf { message.status == SmsStatus.EXISTS && it != item.draft.description }
        val words = when (entry.type) {
            EntryType.TRANSFER -> listOfNotNull(named, "$from → $to", if (entry.countAsExpense) book.category(entry.categoryId)?.name else "Transfer, not spending", fee)
            else -> listOfNotNull(named, from, book.category(entry.categoryId)?.name, entry.scope?.let(Words::scope), fee)
        }
        Gap(6)
        Text(words.joinToString(" · "), style = Hisab.type.small, color = c.textSecondary)
    }
    val (account, balance) = message.reported ?: return
    val amount = book.money(balance, account.currency, alwaysDecimals = true)
    if (item.balanceSaved) {
        Saved("${account.name} balance from the SMS saved: $amount")
    } else if (message.status == SmsStatus.EXISTS) {
        Gap(8)
        FlowRow(Modifier.fillMaxWidth().clip(Hisab.control).background(c.surface).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Sentence("Added before, without its balance: ", amount)
                if (message.older) Text("It's older than ${account.name}'s latest balance, which stays current.", style = Hisab.type.small, color = c.textTertiary)
            }
            HButton("Update ${account.name}", { on.saveBalance(message) }, kind = ButtonKind.SECONDARY, compact = true, busy = message.busy)
        }
    }
}

@Composable
private fun ColumnScope.Saved(text: String) {
    Gap(6)
    Row(verticalAlignment = Alignment.Top) {
        Icon(Lucide.CircleCheck, contentDescription = null, tint = Hisab.colors.positiveText, modifier = Modifier.onFirstLine(Hisab.type.small, 14.dp))
        Spacer(Modifier.width(7.dp))
        Text(text, style = Hisab.type.small, color = Hisab.colors.positiveText)
    }
}

// ---- The message itself, and what can be done with it ---------------------------------------

/** How the message begins; a tap shows all of it, to copy or to compare. */
@Composable
internal fun SmsText(message: ListedSms, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val book = LocalBook.current
    val context = LocalContext.current
    val notices = LocalNotices.current
    var open by rememberSaveable(message.key) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "fold")
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Hisab.small)
                .clickable(role = Role.Button, onClickLabel = if (open) "Hide the message" else "Show the message") { open = !open }
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Its text says amounts too.
            Text(
                if (open || book.hidden) "Message" else message.item.text.replace('\n', ' '),
                style = Hisab.type.small, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Icon(Lucide.ChevronDown, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(16.dp).rotate(turn))
        }
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(Hisab.control).background(if (message.finished) c.surface else c.surfaceSubtle).framed().padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 6.dp)) {
                SelectionContainer(Modifier.padding(end = 10.dp)) { Text(message.item.text, style = Hisab.type.small, color = c.textSecondary) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val from = message.from?.let { sms ->
                        val (date, time) = Dates.local(sms.receivedAt)
                        "From ${sms.sender} · ${Words.day(date, book.today)}, ${Words.time(time)}"
                    }
                    Prose(from ?: "Pasted by you", Hisab.type.small, Modifier.weight(1f), color = c.textTertiary)
                    HIconButton(Lucide.Copy, "Copy message", {
                        // From Android 13 on the phone says so itself.
                        if (!copyText(context, message.item.text)) notices.problem("The message couldn't be copied.") else if (Build.VERSION.SDK_INT < 33) notices.show("Message copied", kind = NoticeKind.INFO)
                    }, tint = c.textTertiary)
                }
            }
        }
    }
}

/** Buttons beside each other, or below where there is no room; with large letters they fill their targets and would touch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Buttons(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(if (LocalDensity.current.fontScale > 1.3f) 6.dp else 0.dp)) { content() }

@Composable
private fun CardButtons(message: ListedSms, on: SmsCardActions) {
    val c = Hisab.colors
    val enabled = !message.busy
    val sender = message.from?.sender
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Buttons(Modifier.weight(1f)) {
            when {
                message.finished -> {
                    val entry = message.item.addedIds.firstOrNull()
                    if (entry != null) HButton("Open", { on.open(entry) }, kind = ButtonKind.SECONDARY, icon = Lucide.Pencil, compact = true, enabled = enabled)
                    if (message.canUndo) HButton("Undo", { on.undo(message) }, kind = ButtonKind.GHOST, icon = Lucide.Undo2, compact = true, busy = message.busy)
                    if (message.status == SmsStatus.IGNORED && !message.balanceOnly) {
                        HButton("Review anyway", { on.list.change(message.key) { it.copy(anyway = true) } }, kind = ButtonKind.SECONDARY, compact = true, enabled = enabled)
                    }
                }
                message.balanceOnly -> {
                    if (message.reported != null) HButton("Save balance", { on.saveBalance(message) }, compact = true, busy = message.busy)
                    HButton("Skip", { on.skip(message) }, kind = if (message.reported != null) ButtonKind.GHOST else ButtonKind.SECONDARY, compact = true, enabled = enabled)
                }
                else -> {
                    // A possible duplicate and a missing account have their own first step.
                    if (message.status != SmsStatus.DUPLICATE && message.missing == null) HButton("Add", { on.add(message) }, compact = true, busy = message.busy)
                    HButton("Edit", { on.pick("edit", message) }, kind = ButtonKind.SECONDARY, icon = Lucide.Pencil, compact = true, enabled = enabled)
                    HButton("Skip", { on.skip(message) }, kind = ButtonKind.GHOST, compact = true, enabled = enabled)
                }
            }
        }
        if (message.finished) {
            HIconButton(Lucide.X, "Take off the list", { on.takeOff(message) }, Modifier.offset(x = 12.dp), tint = c.textTertiary, enabled = enabled)
        } else if (sender != null) {
            var open by rememberSaveable(message.key) { mutableStateOf(false) }
            Box(Modifier.offset(x = 12.dp)) {
                HIconButton(Lucide.EllipsisVertical, "More for this message", { open = true }, tint = c.textTertiary, enabled = enabled)
                // Once: while the menu fades away its row can still be tapped, and then none would wait any more for Undo to bring back.
                SmsMenu(open, { open = false }) { SmsMenuItem("Never read messages from “$sender”", Lucide.BellOff) { if (open) { open = false; on.ignoreSender(sender) } } }
            }
        }
    }
}
