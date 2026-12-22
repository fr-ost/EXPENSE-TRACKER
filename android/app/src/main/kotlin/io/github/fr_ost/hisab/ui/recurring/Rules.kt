package io.github.fr_ost.hisab.ui.recurring

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.EntryRow
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title

// What a recurring transaction is called, how it looks and what its schedule
// comes to: the page and the form say it the same way.

/** What it repeats, as a transaction on a date: what the ledger's own pieces take. */
fun Recurring.entry(date: String = startDate): Transaction = Transaction(
    id = id, type = type, amount = amount, date = date, accountId = accountId, toAccountId = toAccountId, toAmount = toAmount, categoryId = categoryId,
    countAsExpense = countAsExpense, scope = scope, description = description, notes = notes, createdAt = createdAt,
)

fun Book.title(rule: Recurring): String = title(rule.entry())

/** "Cash", or "Bank → Savings" for a transfer. */
fun Book.route(rule: Recurring): String = listOfNotNull(account(rule.accountId)?.name, account(rule.toAccountId)?.name).joinToString(" → ")

/** Why it couldn't add a transaction as things are (its account is inactive, its category archived), or null. */
fun Book.holdsBack(rule: Recurring): String? = Edits.problems(
    // Only what the rule points at is looked at, not every transaction.
    LedgerData(accounts = live.accounts, categories = live.categories),
    EntryInput(
        type = rule.type, amount = rule.amount, date = today, accountId = rule.accountId, toAccountId = rule.toAccountId, toAmount = rule.toAmount,
        categoryId = rule.categoryId, scope = rule.scope, countAsExpense = rule.countAsExpense,
    ),
    Clock(today),
).firstOrNull()?.message

/** Its amount in a list: money in with a plus, spending with a minus, a transfer between your own accounts quiet. */
@Composable
fun RuleAmount(rule: Recurring) {
    val c = Hisab.colors
    val book = LocalBook.current
    val currency = book.account(rule.accountId)?.currency ?: book.base
    val (amount, color) = when {
        rule.type == EntryType.INCOME -> book.money(rule.amount, currency, Money.Sign.ALWAYS) to c.positiveText
        rule.type == EntryType.EXPENSE || rule.countAsExpense -> book.money(-rule.amount, currency) to c.text
        else -> book.money(rule.amount, currency) to c.textSecondary
    }
    Text(amount, style = Hisab.type.amount, color = color, maxLines = 1, softWrap = false)
}

val Frequency.title: String
    get() = when (this) {
        Frequency.WEEKLY -> "Weekly"
        Frequency.MONTHLY -> "Monthly"
        Frequency.YEARLY -> "Yearly"
    }

/** "every week", in a sentence. */
val Frequency.every: String
    get() = when (this) {
        Frequency.WEEKLY -> "every week"
        Frequency.MONTHLY -> "every month"
        Frequency.YEARLY -> "every year"
    }

/** When something comes: "Tomorrow", "Friday", "3 October", "3 June 2028". */
fun comingDay(date: String, today: String): String {
    if (!Dates.isValid(date) || !Dates.isValid(today)) return date
    val long = Words.long(date) // "Friday, 3 October 2026"
    val dayAndMonth = long.substringAfter(", ").substringBeforeLast(' ')
    return when (Dates.daysBetween(date, today)) {
        0L -> "Today"
        1L -> "Tomorrow"
        in 2L..6L -> long.substringBefore(',')
        in 7L..60L -> dayAndMonth
        else -> if (date.take(4) == today.take(4)) dayAndMonth else long.substringAfter(", ")
    }
}

/** The same inside a sentence: "tomorrow", "on Friday", "on 3 October". */
fun comingOn(date: String, today: String): String = when (val day = comingDay(date, today)) {
    "Today", "Tomorrow" -> day.lowercase()
    else -> "on $day"
}

/**
 * The day a schedule is counted from when its first payment is on `first`.
 * That day itself, unless it goes on from an earlier transaction (`after`)
 * and only a shorter month brought it there: a salary of 31 August comes on
 * 30 September and then on 31 October again, not on the 30th for ever.
 */
fun countedFrom(first: String, after: String?, frequency: Frequency, today: String): String {
    if (after == null || after >= today || frequency == Frequency.WEEKLY) return first
    val next = Recurrings.occurrenceDate(after, frequency, Recurrings.firstIndexOnOrAfter(after, frequency, today))
    return if (next == first && first.takeLast(2) != after.takeLast(2)) after else first
}

/**
 * What a schedule comes to from its occurrence number `from` on, seen from
 * today: counted the way the ledger does it when the rule is saved.
 */
class Plan(start: String, frequency: Frequency, end: String?, private val today: String, from: Int) {
    private val dates = generateSequence(from) { it + 1 }.map { Recurrings.occurrenceDate(start, frequency, it) }.takeWhile { end == null || it <= end }

    /** Added as soon as it is saved: due today, or before. */
    val now: Int = dates.takeWhile { it <= today }.count()

    /** With an end: how many there are, and the last one's date. */
    val count: Int = if (end == null) 0 else dates.count()
    val last: String? = if (end == null) null else dates.lastOrNull()

    /** The next few after today. */
    fun ahead(count: Int): List<String> = dates.filter { it > today }.take(count).toList()
}

/** The transactions a rule has added so far, each to open. */
@Composable
fun AddedSheet(rule: Recurring, onClose: () -> Unit) {
    val book = LocalBook.current
    val added = remember(book, rule.id) { book.entries.newest.filter { it.recurringId == rule.id } }
    HSheet(book.title(rule), onClose, subtitle = "What it has added so far: ${Words.count(added.size, "transaction")}", scrolls = false) {
        if (added.isEmpty()) {
            EmptyState(Lucide.History, "Nothing yet", "What this adds on its dates is listed here.")
        } else {
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(added, key = { it.id }) { EntryRow(it, showDate = true) }
            }
        }
    }
}
