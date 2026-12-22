package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.defaultColor
import io.github.fr_ost.hisab.ui.CurrencyPicker
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.currencyName
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.hint
import io.github.fr_ost.hisab.ui.iconKey
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountInput
import io.github.fr_ost.hisab.ui.kit.Chip
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.DateInput
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.SelectInput
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.rateWords
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title
import kotlinx.serialization.Serializable

/** What is typed and chosen on the account form. */
@Serializable
internal data class AccountForm(
    val name: String = "",
    /** Null until one is picked: it follows the name ("bKash" is a mobile wallet). */
    val type: AccountType? = null,
    val currency: String,
    /** As typed; empty is nothing in it. */
    val opening: String = "",
    /** Null is today, also when midnight passes. */
    val date: String? = null,
    /** Null until one is picked: the type's own. */
    val color: String? = null,
    val icon: String? = null,
    val active: Boolean = true,
) {
    val kind: AccountType get() = type ?: typeOf(name) ?: AccountType.CASH
    val colorKey: String get() = color ?: defaultColor(kind)
    val iconKey: String get() = icon ?: kind.iconKey

    fun input(today: String): AccountInput? {
        val balance = if (opening.isEmpty()) 0L else Money.parseInput(opening) ?: return null
        return AccountInput(name, kind, currency, balance, date ?: today, active, icon, color)
    }
}

internal fun formOf(account: Account) = AccountForm(
    account.name, account.type, account.currency, Money.editable(account.openingBalance), account.openingDate, account.color, account.icon, account.isActive,
)

private val WALLETS = listOf("bkash", "nagad", "rocket", "upay", "tap", "cellfin", "surecash", "mcash", "okwallet", "wallet")

/** The type a name speaks of, if it does. */
internal fun typeOf(name: String): AccountType? {
    val words = name.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
    return when {
        words.any { it in listOf("card", "visa", "mastercard", "amex") } -> AccountType.CARD
        words.any { it in listOf("cash", "drawer", "purse") } -> AccountType.CASH
        words.any { it in WALLETS } -> AccountType.MOBILE_WALLET
        words.any { it in listOf("bank", "savings", "current", "dps", "fdr") } -> AccountType.BANK
        words.any { it in listOf("exchange", "binance", "crypto") } -> AccountType.EXCHANGE
        else -> null
    }
}

/** What is wrong with the form, by field. */
internal fun AccountForm.problems(data: LedgerData, id: String?, today: String): Map<String, String> {
    val found = LinkedHashMap<String, String>()
    val input = input(today) ?: copy(opening = "").input(today)?.also { found["openingBalance"] = "Enter an amount, like 1200 or 1200.50." } ?: return found
    val mend = { trying: AccountInput, field: String ->
        when (field) {
            "name" -> trying.copy(name = Ids.new())
            "currency" -> trying.copy(currency = data.live().accounts.firstOrNull { it.id == id }?.currency ?: "BDT")
            "openingDate" -> trying.copy(openingDate = today)
            "openingBalance" -> trying.copy(openingBalance = 0)
            else -> null
        }
    }
    return refusals(input, mend) { Edits.saveAccount(data, it, id, today = today) } + found
}

/** Add an account, or change one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountSheet(sheet: Sheet, onClose: () -> Unit) {
    val c = Hisab.colors
    val app = LocalApp.current
    val book = LocalBook.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    val new = sheet as? Sheet.NewAccount
    val existing = remember(sheet) { (sheet as? Sheet.EditAccount)?.let { book.account(it.id) } }
    if (new == null && existing == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val start = remember(sheet) {
        if (existing != null) formOf(existing)
        else AccountForm(new?.name.orEmpty(), new?.type, new?.currency ?: book.base, new?.opening?.let(Money::editable).orEmpty(), new?.openingDate)
    }
    var form by rememberSaveable(stateSaver = formSaver<AccountForm>()) { mutableStateOf(start) }
    val id = rememberSaveable { existing?.id ?: Ids.new() }
    val createdAt = rememberSaveable { System.currentTimeMillis() }
    val problems = rememberProblems()
    var done by rememberSaveable { mutableStateOf(false) }
    // Turned while it was closing.
    LaunchedEffect(Unit) { if (done) onClose() }
    var pickingCurrency by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    // Read from an SMS: what it held just before that message, not what it holds now.
    val fromSms = new?.opening != null
    val today = form.date == null || form.date == book.today
    val fixed = remember(book, id) { existing != null && Edits.hasHistory(book.live, id) }
    val color = c.palette(form.colorKey)

    fun save(close: () -> Unit, saidOtherwise: String? = null) {
        if (done) return
        if (existing != null && form == start) return close()
        val clock = app.repository.clock(id)
        val wrong = form.problems(app.repository.data.value ?: book.all, existing?.id, clock.today)
        val input = form.input(clock.today)
        if (wrong.isNotEmpty() || input == null) return problems.show(wrong)
        val said = saidOtherwise ?: if (existing != null) "Account updated" else "${input.name.trim()} added"
        val refused = changes.make(said) { data ->
            if (existing != null) Edits.changeAccount(data, id, input, clock) else Edits.addAccount(data, input, clock, holdsNow = !fromSms, id, createdAt)
        }
        if (refused != null) return problems.show(mapOf(refused.field.orEmpty() to refused.message))
        done = true
        if (new != null) new.resultKey?.let { nav.results[it] = id } ?: nav.open(Screen.Account(id))
        close()
    }

    HSheet(
        if (existing != null) "Edit account" else "New account",
        onClose,
        subtitle = if (existing != null) null else if (fromSms) "Filled in from the message: have a look before you add it." else "Where your money physically lives.",
        unsaved = form != start && !done,
        footer = { close ->
            if (existing != null) HIconButton(Lucide.Trash2, "Delete account", { deleting = true }, tint = c.negativeText)
            HButton(if (existing != null) "Save changes" else "Add account", { save(close) }, Modifier.weight(1f))
            if (deleting && existing != null) {
                DeleteAccount(
                    existing,
                    onDeleted = { deleting = false; done = true; close() },
                    // What else was changed on the form is saved with it.
                    onInactive = { deleting = false; form = form.copy(active = false); save(close, "${existing.name} is inactive now") },
                    onDismiss = { deleting = false },
                )
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            NameInput(
                form.name,
                { form = form.copy(name = it.take(80)); problems.drop("name", "") },
                badge = { IconBadge(Lucide.ledger(form.iconKey), color, size = 48.dp) },
                placeholder = when (form.kind) {
                    AccountType.MOBILE_WALLET -> "e.g. bKash"
                    AccountType.BANK -> "e.g. City Bank savings"
                    AccountType.CARD -> "e.g. City Bank Visa"
                    else -> "e.g. Cash wallet"
                },
                error = problems["name"] ?: problems[""],
                modifier = problems.place("name"),
            )
            TypeInput(form.kind, color) { form = form.copy(type = it) }
            AmountInput(
                form.opening,
                { form = form.copy(opening = it); problems.drop("openingBalance") },
                problems.place("openingBalance"),
                label = "Opening balance",
                currency = form.currency,
                signed = true,
                hint = listOfNotNull(
                    when {
                        existing != null -> "What it held then. To correct what it holds now, use Update balance."
                        today && !fromSms -> "What it holds right now."
                        else -> null
                    },
                    "For a credit card, make it negative: the amount you owe.".takeIf { form.kind == AccountType.CARD && !form.opening.startsWith("-") },
                ).joinToString(" ").ifEmpty { null },
                error = problems["openingBalance"],
            )
            DateInput(
                form.date ?: book.today,
                { form = form.copy(date = it.takeIf { date -> existing != null || date != book.today }); problems.drop("openingDate") },
                book.today,
                problems.place("openingDate"),
                label = "Balance as of",
                hint = if (today && existing == null && !fromSms) {
                    "To add older transactions too, choose an earlier day and what it held at the start of it."
                } else {
                    "What the account held at the start of this day. Older transactions you add later are kept as history and don't change the balance from this date on."
                },
                error = problems["openingDate"],
                latest = book.today,
            )
            if (fixed) {
                FixedInput("Currency", "${form.currency} ${currencyName(form.currency)}", "Fixed, because there are amounts in ${form.currency} on this account.")
            } else {
                val rate = book.currencies.foreign.firstOrNull { it.currency == form.currency }?.rate ?: book.live.rates.firstOrNull { it.base == book.base && it.currency == form.currency }?.rate
                SelectInput(
                    "${form.currency} ${currencyName(form.currency)}",
                    { pickingCurrency = true },
                    problems.place("currency"),
                    label = "Currency",
                    hint = when {
                        form.currency == book.base -> null
                        rate != null -> "Counted in your totals at ${book.rateWords(form.currency, rate)}."
                        else -> "You can add its rate afterwards, so it counts in your totals too."
                    },
                    error = problems["currency"],
                )
            }
            ColourInput(form.colorKey, { form = form.copy(color = it) })
            IconInput(form.iconKey, { form = form.copy(icon = it) }, IconUse.ACCOUNT, form.name, color, own = form.kind.iconKey)
            if (existing != null) ActiveInput(existing, form.active) { form = form.copy(active = it) }
        }
    }
    if (pickingCurrency) {
        CurrencyPicker(form.currency, { picked -> picked?.let { form = form.copy(currency = it); problems.drop("currency") } }, { pickingCurrency = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypeInput(value: AccountType, color: Color, onPick: (AccountType) -> Unit) {
    Column {
        Text("Type", style = Hisab.type.label, color = Hisab.colors.text)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
            AccountType.entries.forEach { type ->
                Chip(type.title, type == value, { onPick(type) }, icon = Lucide.ledger(type.iconKey), tint = if (type == value) color else null)
            }
        }
        Text(value.hint, style = Hisab.type.small, color = Hisab.colors.textTertiary)
    }
}

@Composable
private fun ActiveInput(account: Account, active: Boolean, onChange: (Boolean) -> Unit) {
    val book = LocalBook.current
    val rules = book.live.recurring.count { it.isActive && (it.accountId == account.id || it.toAccountId == account.id) }
    Column(Modifier.framed().padding(horizontal = 14.dp, vertical = 4.dp)) {
        ToggleRow(
            "Active",
            active,
            onChange,
            subtitle = if (!active && rules > 0) {
                "${Words.count(rules, "recurring transaction")} ${if (rules == 1) "uses" else "use"} it and will be paused. Its history stays in totals and reports."
            } else {
                "An inactive account stays in totals and reports, but is hidden when you add transactions."
            },
        )
    }
}

/** Asks before an account goes; one that was used can only be made inactive. */
@Composable
private fun DeleteAccount(account: Account, onDeleted: () -> Unit, onInactive: () -> Unit, onDismiss: () -> Unit) {
    val book = LocalBook.current
    val changes = LocalChanges.current
    val notices = LocalNotices.current
    val entries = book.live.transactions.count { it.accountId == account.id || it.toAccountId == account.id }
    val rules = book.live.recurring.count { it.accountId == account.id || it.toAccountId == account.id }
    val updates = book.live.checkpoints.count { it.accountId == account.id }
    val uses = listOfNotNull(
        entries.takeIf { it > 0 }?.let { Words.count(it, "transaction") },
        rules.takeIf { it > 0 }?.let { Words.count(it, "recurring transaction") },
    ).joinToString(" and ")
    when {
        uses.isEmpty() -> ConfirmDialog(
            "Delete ${account.name}?",
            "It has no transactions${if (updates > 1) ", only ${Words.count(updates, "balance update")}, which go with it" else ""}.",
            "Delete",
            onConfirm = { if (changes.make("${account.name} deleted", tell = true) { Edits.deleteAccount(it, account.id) } == null) onDeleted() else onDismiss() },
            onDismiss = onDismiss,
        )
        account.isActive -> ConfirmDialog(
            "${account.name} can't be deleted",
            "It has $uses. Make it inactive instead: it is hidden when you add transactions, and its history stays in totals and reports.",
            "Make inactive",
            danger = false,
            onConfirm = onInactive,
            onDismiss = onDismiss,
        )
        else -> LaunchedEffect(Unit) {
            notices.show("${account.name} can't be deleted", "It has $uses. It is inactive, so it's hidden when you add transactions.", NoticeKind.INFO)
            onDismiss()
        }
    }
}
