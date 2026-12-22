package io.github.fr_ost.hisab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.defaultColor
import io.github.fr_ost.hisab.core.movement
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Pick
import io.github.fr_ost.hisab.ui.kit.PickSheet
import io.github.fr_ost.hisab.ui.kit.Prose
import io.github.fr_ost.hisab.ui.kit.Tag
import io.github.fr_ost.hisab.ui.kit.Tick
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.kit.alreadySaid
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.kit.linesFor
import io.github.fr_ost.hisab.ui.kit.onFirstLine
import io.github.fr_ost.hisab.ui.theme.Hisab

// The ledger's own things as every screen shows them: accounts, categories,
// transactions, months and currencies.

// ---- Accounts ------------------------------------------------------------------

/** What a type of account is called, and what belongs in it (ACCOUNT_TYPE_META on the website). */
val AccountType.title: String
    get() = when (this) {
        AccountType.CASH -> "Cash"
        AccountType.BANK -> "Bank"
        AccountType.MOBILE_WALLET -> "Mobile wallet"
        AccountType.CARD -> "Card"
        AccountType.EXCHANGE -> "Exchange"
        AccountType.OTHER -> "Other"
    }

val AccountType.hint: String
    get() = when (this) {
        AccountType.CASH -> "Wallet, drawer, petty cash"
        AccountType.BANK -> "Savings or current account"
        AccountType.MOBILE_WALLET -> "bKash, Nagad, Rocket…"
        AccountType.CARD -> "Credit or debit card"
        AccountType.EXCHANGE -> "Currency or crypto exchange"
        AccountType.OTHER -> "Anything else"
    }

/** The icon an account of this type has unless another was chosen. */
val AccountType.iconKey: String
    get() = when (this) {
        AccountType.CASH -> "banknote"
        AccountType.BANK -> "landmark"
        AccountType.MOBILE_WALLET -> "smartphone"
        AccountType.CARD -> "credit-card"
        AccountType.EXCHANGE -> "arrow-left-right"
        AccountType.OTHER -> "wallet"
    }

/** What an account is besides its name: "Cash" that is cash says so once. */
val Account.kind: String? get() = type.title.takeIf { !it.equals(name, ignoreCase = true) }

@Composable
fun AccountBadge(account: Account, modifier: Modifier = Modifier, size: Dp = 38.dp) =
    IconBadge(Lucide.ledger(account.icon ?: account.type.iconKey), Hisab.colors.palette(account.color ?: defaultColor(account.type)), modifier, size)

/** Choose an account; `except` leaves one out (a transfer's other side), `kept` are offered also when they are inactive. */
@Composable
fun AccountPicker(
    selected: String?, onPick: (String) -> Unit, onClose: () -> Unit, title: String = "Account", except: String? = null, onNew: (() -> Unit)? = null, inactive: Boolean = false, kept: Set<String> = emptySet(),
) {
    val book = LocalBook.current
    val shown = (if (inactive) book.accounts else book.accounts.filter { it.isActive || it.id == selected || it.id in kept }).filter { it.id != except }
    PickSheet(
        title,
        shown.map { account ->
            Pick(
                account.id,
                account.name,
                subtitle = listOfNotNull(account.kind, account.currency.takeIf { it != book.base }, "Inactive".takeIf { !account.isActive }).joinToString(" · ").ifEmpty { null },
                detail = book.summary(account.id)?.let { book.money(it.balance, account.currency) },
                leading = { AccountBadge(account, size = 36.dp) },
            )
        },
        selected,
        onPick,
        onClose,
        extra = onNew?.let { "New account" to it },
    )
}

// ---- Categories -----------------------------------------------------------------

@Composable
fun CategoryBadge(category: Category?, modifier: Modifier = Modifier, size: Dp = 38.dp) =
    IconBadge(Lucide.ledger(category?.icon ?: "circle-dashed"), Hisab.colors.palette(category?.color ?: "gray"), modifier, size)

@Composable
fun CategoryPicker(
    kind: CategoryKind, selected: String?, onPick: (String) -> Unit, onClose: () -> Unit, title: String = "Category", onNew: (() -> Unit)? = null, archived: Boolean = false, kept: String? = null,
) {
    val book = LocalBook.current
    val shown = book.categories.filter { it.kind == kind && (archived || !it.isArchived || it.id == selected || it.id == kept) }
    PickSheet(
        title,
        shown.map { Pick(it.id, it.name, subtitle = "Archived".takeIf { _ -> it.isArchived }, leading = { CategoryBadge(it, size = 36.dp) }) },
        selected,
        onPick,
        onClose,
        extra = onNew?.let { "New category" to it },
    )
}

/** Who spending was for, in its colour: violet for yourself, terracotta for the family. */
@Composable
fun scopeColor(scope: ExpenseScope): Color = Hisab.colors.palette(if (scope == ExpenseScope.FAMILY) "terracotta" else "violet")

@Composable
fun ScopeMark(scope: ExpenseScope, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ColorDot(scopeColor(scope), size = 7.dp)
        Spacer(Modifier.width(5.dp))
        Text(Words.scope(scope), style = Hisab.type.small, color = Hisab.colors.textTertiary)
    }
}

// ---- Currencies -----------------------------------------------------------------

/** The currencies an account can be in (CURRENCIES in src/lib/domain.ts). */
val CURRENCIES: List<Pair<String, String>> = listOf(
    "BDT" to "Bangladeshi taka", "USD" to "US dollar", "EUR" to "Euro", "GBP" to "British pound", "INR" to "Indian rupee", "PKR" to "Pakistani rupee",
    "AED" to "UAE dirham", "SAR" to "Saudi riyal", "MYR" to "Malaysian ringgit", "SGD" to "Singapore dollar", "CAD" to "Canadian dollar", "AUD" to "Australian dollar",
)

fun currencyName(code: String): String = CURRENCIES.firstOrNull { it.first == code }?.second ?: code

/** Choose a currency; with `none`, also "none of them" under that name. */
@Composable
fun CurrencyPicker(selected: String?, onPick: (String?) -> Unit, onClose: () -> Unit, title: String = "Currency", none: String? = null) {
    PickSheet(title, listOfNotNull(none?.let { Pick<String?>(null, it) }) + CURRENCIES.map { (code, name) -> Pick<String?>(code, name, detail = code) }, selected, onPick, onClose)
}

// ---- Transactions ---------------------------------------------------------------

/** What a transaction is called: its description, or else what it is. */
fun Book.title(t: Transaction): String = when {
    t.description.isNotBlank() -> t.description
    t.type == EntryType.TRANSFER -> category(t.categoryId)?.name?.takeIf { t.countAsExpense } ?: "Transfer"
    t.type == EntryType.ADJUSTMENT -> "Balance adjustment"
    else -> category(t.categoryId)?.name ?: "Transaction"
}

@Composable
fun EntryBadge(t: Transaction, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    val category = LocalBook.current.category(t.categoryId)
    when {
        t.type == EntryType.TRANSFER && !t.countAsExpense -> IconBadge(Lucide.ArrowLeftRight, Hisab.colors.palette("slate"), modifier, size)
        t.type == EntryType.ADJUSTMENT -> IconBadge(Lucide.Scale, Hisab.colors.palette("gray"), modifier, size)
        else -> CategoryBadge(category, modifier, size)
    }
}

/**
 * One transaction in a list, as on the website: income green with a plus,
 * spending with a minus, a transfer plain — or in and out when the list is
 * one account's (`accountId`). `onClick` opens it for editing by default.
 * `upcoming` off: a heading over the rows says it already. `onHold`: a long
 * press, which begins choosing several; while they are being chosen `ticked`
 * says whether this one is.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryRow(
    t: Transaction,
    modifier: Modifier = Modifier,
    accountId: String? = null,
    showDate: Boolean = false,
    padding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
    onClick: (() -> Unit)? = null,
    upcoming: Boolean = true,
    onHold: (() -> Unit)? = null,
    ticked: Boolean? = null,
) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val from = book.account(t.accountId)
    val to = book.account(t.toAccountId)
    val open = onClick ?: { nav.open(Sheet.EditEntry(t.id)) }

    val amount: String
    val tone: Color
    when {
        t.type == EntryType.INCOME -> { amount = book.money(t.amount, from?.currency ?: book.base, Money.Sign.ALWAYS); tone = c.positiveText }
        t.type == EntryType.EXPENSE -> { amount = book.money(-t.amount, from?.currency ?: book.base); tone = c.text }
        t.type == EntryType.ADJUSTMENT -> { amount = book.money(t.amount, from?.currency ?: book.base, Money.Sign.ALWAYS); tone = if (t.amount < 0) c.negativeText else c.positiveText }
        accountId != null && (t.accountId == accountId || t.toAccountId == accountId) -> {
            amount = book.money(t.movement(accountId), book.account(accountId)?.currency ?: book.base, Money.Sign.ALWAYS)
            tone = c.text
        }
        else -> { amount = book.money(t.amount, from?.currency ?: book.base); tone = if (t.countAsExpense) c.text else c.textSecondary }
    }

    val press = when {
        ticked != null -> Modifier.background(if (ticked) c.surfaceMuted else Color.Transparent).toggleable(value = ticked, role = Role.Checkbox) { open() }
        onHold != null -> Modifier.combinedClickable(role = Role.Button, onLongClickLabel = "Select", onLongClick = onHold, onClick = open)
        else -> Modifier.clickable(role = Role.Button, onClick = open)
    }
    Row(modifier.fillMaxWidth().then(press).heightIn(min = 56.dp).padding(padding), verticalAlignment = Alignment.CenterVertically) {
        if (ticked != null) {
            Tick(ticked)
            Spacer(Modifier.width(13.dp))
        }
        EntryBadge(t)
        Spacer(Modifier.width(13.dp))
        WordsAndAmount(
            Modifier.weight(1f),
            words = {
                // Not in a column: it would ask the marks how wide they are on one line, and the amount would give way to them.
                Row {
                    Text(book.title(t), style = Hisab.type.bodyStrong, color = c.text, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (t.recurringId != null) SmallMark(Lucide.Repeat, "Recurring")
                    if (t.smsKey != null) SmallMark(Lucide.MessageSquareText, "Added from SMS")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    val words = buildList {
                        if (showDate) add(Words.day(t.date, book.today))
                        t.time?.let { add(Words.time(it)) }
                        if (t.type == EntryType.TRANSFER) {
                            add("${from?.name.orEmpty()} → ${to?.name.orEmpty()}")
                        } else {
                            if (t.description.isNotBlank()) book.category(t.categoryId)?.let { add(it.name) }
                            // On its account's own page that goes without saying.
                            if (accountId != t.accountId) add(from?.name.orEmpty())
                        }
                    }.filter { it.isNotEmpty() }
                    if (words.isNotEmpty()) Prose(words.joinToString(" · "), Hisab.type.small, color = c.textTertiary, maxLines = linesFor(2))
                    // Personal is the usual; Family is worth a mark.
                    if (t.scope == ExpenseScope.FAMILY) ScopeMark(ExpenseScope.FAMILY)
                    if (t.countAsExpense) Tag("Counted as expense", NoteTone.INFO)
                    if (!t.affectsBalance) Tag("Not in balance")
                    if (upcoming && t.date > book.today) Tag("Upcoming", NoteTone.WARNING)
                }
            },
            amount = { FitText(amount, Hisab.type.amount, color = tone) },
        )
    }
}

/** Beside a title, in the middle of its first line. */
@Composable
private fun SmallMark(icon: ImageVector, label: String) {
    Icon(icon, contentDescription = label, tint = Hisab.colors.textTertiary, modifier = Modifier.padding(start = 6.dp).onFirstLine(Hisab.type.bodyStrong, 13.dp))
}

// ---- Months ----------------------------------------------------------------------

/** ‹ September 2026 ›. The name opens a year of months to jump to. */
@Composable
fun MonthSwitcher(month: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, latest: String = LocalBook.current.month, earliest: String = "1990-01") {
    var picking by rememberSaveable { mutableStateOf(false) }
    PeriodSwitcher(
        name = Words.month(month),
        previous = Dates.shiftMonth(month, -1).takeIf { it >= earliest }?.let { it to "Previous month, ${Words.month(it)}" },
        next = Dates.shiftMonth(month, 1).takeIf { it <= latest }?.let { it to "Next month, ${Words.month(it)}" },
        onChange = onChange,
        onName = { picking = true },
        nameAction = "Choose a month",
        modifier = modifier,
    )
    if (picking) MonthPicker(month, onPick = { onChange(it); picking = false }, onDismiss = { picking = false }, latest = latest, earliest = earliest)
}

/** A framed name with an arrow to each side: a month, a year. A null side is where it ends. */
@Composable
fun PeriodSwitcher(
    name: String,
    previous: Pair<String, String>?,
    next: Pair<String, String>?,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onName: (() -> Unit)? = null,
    nameAction: String? = null,
) {
    val c = Hisab.colors
    Row(modifier.clip(Hisab.control).framed(), verticalAlignment = Alignment.CenterVertically) {
        HIconButton(Lucide.ChevronLeft, previous?.second ?: "Nothing earlier", { previous?.let { onChange(it.first) } }, enabled = previous != null)
        Box(
            Modifier
                .weight(1f, fill = false)
                .widthIn(min = 136.dp)
                .heightIn(min = 44.dp)
                .clip(Hisab.small)
                .then(if (onName != null) Modifier.clickable(onClickLabel = nameAction, role = Role.Button, onClick = onName) else Modifier)
                .semantics { liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.Center,
        ) { Text(name, style = Hisab.type.bodyStrong, color = c.text, textAlign = TextAlign.Center, maxLines = 1) }
        HIconButton(Lucide.ChevronRight, next?.second ?: "Nothing later", { next?.let { onChange(it.first) } }, enabled = next != null)
    }
}

/** A year of months to jump to; `latest` is the last that can be chosen. */
@Composable
fun MonthPicker(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit, latest: String = LocalBook.current.month, earliest: String = "1990-01") {
    val c = Hisab.colors
    val current = LocalBook.current.month
    var year by rememberSaveable { mutableIntStateOf(selected.take(4).toIntOrNull() ?: current.take(4).toInt()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { HButton("Cancel", onDismiss, kind = ButtonKind.GHOST, compact = true) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HIconButton(Lucide.ChevronLeft, "Previous year", { year-- }, enabled = year > earliest.take(4).toInt())
                Text("$year", style = Hisab.type.heading, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                HIconButton(Lucide.ChevronRight, "Next year", { year++ }, enabled = year < latest.take(4).toInt())
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..12).chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { number ->
                            val month = Dates.of(year, number, 1).take(7)
                            val on = month == selected
                            val open = month in earliest..latest
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(Hisab.control)
                                    .background(if (on) c.ink else c.surfaceMuted.copy(alpha = if (open) 1f else 0.4f))
                                    .then(if (month == current && !on) Modifier.border(1.dp, c.accent, Hisab.control) else Modifier)
                                    .selectable(selected = on, enabled = open, role = Role.RadioButton) { onPick(month) }
                                    .semantics { contentDescription = Words.month(month) }
                                    .heightIn(min = 46.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(Words.monthName(month), style = Hisab.type.bodyStrong, color = if (on) c.onInk else if (open) c.text else c.textQuaternary, modifier = Modifier.alreadySaid()) }
                        }
                    }
                }
            }
        },
        containerColor = c.surface,
        shape = Hisab.card,
    )
}
