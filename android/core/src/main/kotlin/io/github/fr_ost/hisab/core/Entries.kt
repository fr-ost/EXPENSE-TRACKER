package io.github.fr_ost.hisab.core

import kotlin.math.absoluteValue
import kotlinx.serialization.Serializable

/** Which entries: by what they count as. Spending includes transfers counted as spending. */
enum class EntryKind { ALL, SPENDING, INCOME, TRANSFER, ADJUSTMENT }

enum class EntrySort { NEWEST, OLDEST, HIGHEST, LOWEST }

/** What a list of entries is narrowed to. Dates include both ends; either may be open. */
@Serializable
data class EntryFilter(
    val query: String = "",
    val kind: EntryKind = EntryKind.ALL,
    val from: String? = null,
    val to: String? = null,
    val accountId: String? = null,
    val categoryId: String? = null,
    val scope: ExpenseScope? = null,
    /** Only transfers counted as spending. */
    val countedTransfers: Boolean = false,
    /** Amounts in paisa of the main currency (other currencies are compared at your rate). */
    val min: Long? = null,
    val max: Long? = null,
    val sort: EntrySort = EntrySort.NEWEST,
    /** Only what was added from an SMS. */
    val fromSms: Boolean = false,
) {
    /** How many things the filter sheet has set (the search, the kind and the order aside). */
    val count: Int
        get() = listOf(from != null || to != null, accountId != null, categoryId != null, scope != null, countedTransfers, min != null || max != null, fromSms).count { it }

    /** Anything at all narrows the list. */
    val narrows: Boolean get() = count > 0 || kind != EntryKind.ALL || query.isNotBlank()

    /** The filter sheet's own settings taken away; the search, the kind and the order stay. */
    fun cleared(): EntryFilter = EntryFilter(query = query, kind = kind, sort = sort)

    /** The one month the dates cover, if they do ("2026-09"). */
    val month: String?
        get() = from?.takeIf { it.endsWith("-01") }?.let(Dates::monthOf)?.takeIf { to == Dates.monthEnd(it) }

    /** The one year the dates cover, if they do. */
    val year: Int?
        get() = from?.takeIf { it.endsWith("-01-01") }?.take(4)?.toIntOrNull()?.takeIf { to == Dates.of(it, 12, 31) }

    fun inMonth(month: String): EntryFilter = copy(from = Dates.monthStart(month), to = Dates.monthEnd(month))

    fun inYear(year: Int): EntryFilter = copy(from = Dates.of(year, 1, 1), to = Dates.of(year, 12, 31))
}

/** What a list of entries adds up to, in the main currency. */
data class EntryTotals(
    val income: Long,
    /** Expenses, and transfers counted as spending. */
    val spending: Long,
    /** The other transfers. */
    val transfers: Long,
    val count: Int,
    /** Currencies without a rate: their entries are listed but not in the totals. */
    val uncounted: List<String>,
)

/** Every entry, ready to be listed, searched and added up. */
class Entries(data: LedgerData) {
    private val live = data.live()
    private val accounts = live.accounts.associateBy { it.id }
    private val categories = live.categories.associateBy { it.id }

    /** Newest first, in the ledger's own order within a day. */
    val newest: List<Transaction> = live.transactions.filter { it.accountId in accounts }.sortedWith(NEWEST)

    /** What a search looks through, for each entry: words once, and its amounts. */
    private val text: Map<String, String> by lazy {
        newest.associate { t ->
            t.id to plain(
                listOfNotNull(t.description, t.notes, categories[t.categoryId]?.name, accounts[t.accountId]?.name, t.toAccountId?.let { accounts[it]?.name })
                    .joinToString("\n"),
            )
        }
    }

    fun select(filter: EntryFilter, fx: Conversion): List<Transaction> {
        val words = words(filter.query)
        val found = newest.filter { t ->
            when (filter.kind) {
                EntryKind.ALL -> true
                EntryKind.SPENDING -> t.isSpending
                EntryKind.INCOME -> t.type == EntryType.INCOME
                EntryKind.TRANSFER -> t.type == EntryType.TRANSFER
                EntryKind.ADJUSTMENT -> t.type == EntryType.ADJUSTMENT
            } &&
                (filter.from == null || t.date >= filter.from) &&
                (filter.to == null || t.date <= filter.to) &&
                (filter.accountId == null || t.accountId == filter.accountId || t.toAccountId == filter.accountId) &&
                (filter.categoryId == null || t.categoryId == filter.categoryId) &&
                (filter.scope == null || t.scope == filter.scope) &&
                (!filter.countedTransfers || (t.type == EntryType.TRANSFER && t.countAsExpense)) &&
                (!filter.fromSms || t.smsKey != null) &&
                (filter.min == null || worth(t, fx) >= filter.min) &&
                (filter.max == null || worth(t, fx) <= filter.max) &&
                words.all { word -> word.text in text.getValue(t.id) || word.isAmountOf(t) }
        }
        return when (filter.sort) {
            EntrySort.NEWEST -> found
            EntrySort.OLDEST -> found.asReversed()
            EntrySort.HIGHEST -> found.sortedByDescending { worth(it, fx) }
            EntrySort.LOWEST -> found.sortedBy { worth(it, fx) }
        }
    }

    fun totals(entries: List<Transaction>, fx: Conversion): EntryTotals {
        var income = 0L
        var spending = 0L
        var transfers = 0L
        val uncounted = sortedSetOf<String>()
        for (t in entries) {
            val currency = accounts[t.accountId]?.currency ?: continue
            if (t.type == EntryType.ADJUSTMENT) continue
            val amount = fx.convert(t.amount, currency)
            when {
                amount == null -> uncounted += currency
                t.type == EntryType.INCOME -> income += amount
                t.isSpending -> spending += amount
                else -> transfers += amount
            }
        }
        return EntryTotals(income, spending, transfers, entries.size, uncounted.toList())
    }

    /** Descriptions used before that match what is being typed, the latest entry of each. */
    fun suggestions(typed: String, limit: Int = 4): List<Transaction> {
        val words = plain(typed).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        return newest.asSequence()
            .filter { it.type != EntryType.ADJUSTMENT && it.description.isNotBlank() }
            .filter { t -> plain(t.description).let { d -> d != plain(typed).trim() && words.all { it in d } } }
            .filter { seen.add("${it.type} ${plain(it.description)}") }
            .take(limit)
            .toList()
    }

    /** How large an entry is, in the main currency, or as it is when its currency has no rate. An adjustment downwards is as large as one upwards. */
    private fun worth(t: Transaction, fx: Conversion): Long = (accounts[t.accountId]?.let { fx.convert(t.amount, it.currency) } ?: t.amount).absoluteValue

    /** What is searched for. In "৳ 1,250" and "Tk 1,250" what only names the currency of the amount isn't. */
    private fun words(query: String): List<Word> {
        val all = plain(query).split(' ', '\n', '\t').filter { it.isNotEmpty() }.map(::Word)
        return if (all.any { it.amount != null }) all.filter { it.bare.isNotEmpty() } else all
    }

    /** One word of a search, and the amount it is, however that is written: "1250", "1,250", "−৳1250.50", "Tk1,250". */
    private class Word(val text: String) {
        /** Without what stands before an amount: its sign, and its currency's. */
        val bare: String = text.trimStart('+', '-', '−').let { word -> word.removePrefix(CURRENCIES.firstOrNull(word::startsWith).orEmpty()) }
        private val digits = bare.replace(",", "")
        val amount: Long? = Money.parse(digits)?.takeIf { it > 0 }

        /** With no decimals typed, 1250 finds 1,250.50 too. */
        private fun same(found: Long): Boolean = amount != null && found.absoluteValue.let { it == amount || ('.' !in digits && it / 100 == amount / 100) }

        fun isAmountOf(t: Transaction): Boolean = same(t.amount) || t.toAmount?.let(::same) == true
    }

    /** Lower case, with Bengali digits as 0-9. */
    private fun plain(value: String): String = buildString(value.length) {
        for (c in value.lowercase()) append(if (c in '০'..'৯') '0' + (c - '০') else c)
    }

    companion object {
        /** What people write before an amount. */
        private val CURRENCIES = listOf("tk.", "tk", "bdt", "৳", "$", "€", "£", "₹")

        private val NEWEST: Comparator<Transaction> = compareByDescending<Transaction> { it.date }
            .thenByDescending { it.time ?: it.loggedTime ?: Ledger.END_OF_DAY }
            .thenByDescending { it.createdAt }
            .thenByDescending { it.id }
    }
}

/** An expense, or a transfer counted as one. */
val Transaction.isSpending: Boolean get() = type == EntryType.EXPENSE || (type == EntryType.TRANSFER && countAsExpense)

/** The kind of category an entry has; null for one that has none (a plain transfer, an adjustment). */
val Transaction.categoryKind: CategoryKind? get() = if (type == EntryType.INCOME) CategoryKind.INCOME else if (isSpending) CategoryKind.EXPENSE else null

/** What an entry does to one account: money in is positive (a transfer in, as received), out is negative. */
fun Transaction.movement(accountId: String): Long = when {
    type == EntryType.INCOME || type == EntryType.ADJUSTMENT -> amount
    type == EntryType.TRANSFER && toAccountId == accountId -> toAmount ?: amount
    else -> -amount
}
