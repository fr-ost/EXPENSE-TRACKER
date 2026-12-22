package io.github.fr_ost.hisab.ui.activity

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import io.github.fr_ost.hisab.core.Conversion
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntrySort
import io.github.fr_ost.hisab.core.EntryTotals
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The transactions of one day. `net` is its income less its spending in the main currency, or null when nothing in it counts. */
@Immutable
internal class Day(val date: String, val entries: List<Transaction>, val net: Long?)

/**
 * What the list shows for one filter: the transactions by day, the ones still
 * to come, and what they add up to. Worked out once, away from the screen's
 * own thread when the ledger is long.
 */
@Immutable
internal class Listing(val book: Book, val filter: EntryFilter) {
    private val fx: Conversion = book.fx

    /** Everything that matches, in the chosen order. */
    val entries: List<Transaction> = book.entries.select(filter, fx)
    val totals: EntryTotals = book.entries.totals(entries, fx)

    /** The part of the spending that was for the family; the rest was personal. */
    val family: Long = book.entries.totals(entries.filter { it.scope == ExpenseScope.FAMILY }, fx).spending

    /** Sorted by amount there are no days: each row says its date. */
    val byDay: Boolean = filter.sort == EntrySort.NEWEST || filter.sort == EntrySort.OLDEST

    /** Dated later than today, the soonest first. */
    val upcoming: List<Transaction> = if (!byDay) emptyList() else entries.filter { it.date > book.today }.let { if (filter.sort == EntrySort.NEWEST) it.asReversed() else it }
    val upcomingNet: Long? = net(upcoming)

    val days: List<Day> = if (!byDay) emptyList() else entries.filter { it.date <= book.today }.groupBy { it.date }.map { (date, list) -> Day(date, list, net(list)) }

    // What there is at all in the ledger: a choice that could only ever find nothing isn't offered.
    val hasAdjustments: Boolean = book.entries.newest.any { it.type == EntryType.ADJUSTMENT }
    val hasSms: Boolean = book.entries.newest.any { it.smsKey != null }
    val hasCounted: Boolean = book.entries.newest.any { it.type == EntryType.TRANSFER && it.countAsExpense }

    private fun net(list: List<Transaction>): Long? = book.entries.totals(list, fx).let { if (it.income == 0L && it.spending == 0L) null else it.income - it.spending }
}

/** Keeps a filter through a rotation, or Android closing the app. */
internal val FilterSaver: Saver<EntryFilter, String> = Saver(
    save = { Json.encodeToString(it) },
    restore = { saved -> runCatching { Json.decodeFromString<EntryFilter>(saved) }.getOrDefault(EntryFilter()) },
)

/** The name of a day in the list: "Today", "Yesterday", "Monday, 14 September", with the year when it isn't this one. */
internal fun dayName(date: String, today: String): String = when (date) {
    today -> "Today"
    Dates.addDays(today, -1) -> "Yesterday"
    else -> Words.long(date).let { if (date.take(4) == today.take(4)) it.removeSuffix(" ${date.take(4)}") else it }
}

internal val EntryKind.title: String
    get() = when (this) {
        EntryKind.ALL -> "All"
        EntryKind.SPENDING -> "Expenses"
        EntryKind.INCOME -> "Income"
        EntryKind.TRANSFER -> "Transfers"
        EntryKind.ADJUSTMENT -> "Adjustments"
    }

internal val EntrySort.title: String
    get() = when (this) {
        EntrySort.NEWEST -> "Newest first"
        EntrySort.OLDEST -> "Oldest first"
        EntrySort.HIGHEST -> "Highest amount"
        EntrySort.LOWEST -> "Lowest amount"
    }

/** The dates a filter covers: "September 2026", "2026", "Yesterday", "Since 1 Sep 2026", "1 Sep 2026 – Today"; null for any time. */
internal fun EntryFilter.period(today: String): String? {
    val month = month
    val year = year
    val from = from
    val to = to
    fun day(date: String) = if (date == today) "Today" else Words.medium(date)
    return when {
        month != null -> Words.month(month)
        year != null -> "$year"
        from != null && from == to -> if (from == Dates.addDays(today, -1)) "Yesterday" else day(from)
        from != null && to != null -> "${Words.medium(from)} – ${day(to)}"
        from != null -> "Since ${day(from).replaceFirstChar(Char::lowercase)}"
        to != null -> "Until ${day(to).replaceFirstChar(Char::lowercase)}"
        else -> null
    }
}

/** One filter that is on: its name, and the filter without it. */
internal class Pill(val name: String, val without: EntryFilter)

/** Every filter that is on, in the filter sheet's order. */
internal fun EntryFilter.pills(book: Book): List<Pill> = buildList {
    fun amount(minor: Long) = Money.format(minor, book.base, book.settings.numberFormat)
    period(book.today)?.let { add(Pill(it, copy(from = null, to = null))) }
    accountId?.let { add(Pill(book.account(it)?.name ?: "A deleted account", copy(accountId = null))) }
    categoryId?.let { add(Pill(book.category(it)?.name ?: "A deleted category", copy(categoryId = null))) }
    scope?.let { add(Pill(Words.scope(it), copy(scope = null))) }
    val least = min
    val most = max
    when {
        least != null && most != null -> add(Pill("${amount(least)} – ${amount(most)}", copy(min = null, max = null)))
        least != null -> add(Pill("≥ ${amount(least)}", copy(min = null)))
        most != null -> add(Pill("≤ ${amount(most)}", copy(max = null)))
    }
    if (countedTransfers) add(Pill("Counted as expense", copy(countedTransfers = false)))
    if (fromSms) add(Pill("From SMS", copy(fromSms = false)))
    if (sort != EntrySort.NEWEST) add(Pill(sort.title, copy(sort = EntrySort.NEWEST)))
}

/** "1,234 transactions", its digits grouped the person's way. */
internal fun Book.countOf(n: Int): String = "${Money.grouped("$n", settings.numberFormat)} ${if (n == 1) "transaction" else "transactions"}"
