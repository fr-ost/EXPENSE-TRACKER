package io.github.fr_ost.hisab.data

import androidx.compose.runtime.Immutable
import io.github.fr_ost.hisab.core.ACCOUNT_ORDER
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountSummary
import io.github.fr_ost.hisab.core.Analytics
import io.github.fr_ost.hisab.core.CATEGORY_ORDER
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Conversion
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Entries
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction

/**
 * The ledger as the screens read it, on one day: live records, balances and
 * totals, worked out once per change and away from the screen's own thread
 * (Repository.book). Amounts are written through it, so hiding them hides
 * them everywhere.
 */
@Immutable
class Book(
    /** Every record, deleted ones too: what the edit rules take. */
    val all: LedgerData,
    val today: String,
    val hidden: Boolean = false,
) {
    val live: LedgerData = all.live()
    val settings: Settings get() = live.settings
    val base: String get() = settings.baseCurrency
    val month: String = Dates.monthOf(today)

    val accounts: List<Account> = live.accounts.sortedWith(ACCOUNT_ORDER)
    val activeAccounts: List<Account> = accounts.filter { it.isActive }
    val categories: List<Category> = live.categories.sortedWith(CATEGORY_ORDER)
    private val accountById = live.accounts.associateBy { it.id }
    private val categoryById = live.categories.associateBy { it.id }
    private val entryById by lazy { live.transactions.associateBy { it.id } }

    fun account(id: String?): Account? = id?.let(accountById::get)
    fun category(id: String?): Category? = id?.let(categoryById::get)
    fun entry(id: String?): Transaction? = id?.let(entryById::get)

    /** Categories that can be chosen for a new entry. */
    fun categories(kind: CategoryKind): List<Category> = categories.filter { it.kind == kind && !it.isArchived }

    val ledger: Ledger by lazy { Ledger(live) }
    val summaries: List<AccountSummary> by lazy { ledger.summaries(today) }
    private val summaryById by lazy { summaries.associateBy { it.account.id } }
    fun summary(accountId: String?): AccountSummary? = accountId?.let(summaryById::get)

    val analytics: Analytics by lazy { Analytics(live, ledger) }
    val currencies by lazy { analytics.currencies() }
    /** Every currency in the main one, at your rates. */
    val fx: Conversion get() = currencies.conversion
    val entries: Entries by lazy { Entries(live) }

    /** The parts every screen starts with, worked out before it is shown. */
    fun prepare(): Book {
        summaries
        currencies
        entries.newest
        return this
    }

    // ---- Amounts in words ------------------------------------------------------

    /** "৳1,23,456" — or dots while amounts are hidden. */
    fun money(minor: Long, currency: String = base, sign: Money.Sign = Money.Sign.NEGATIVE, alwaysDecimals: Boolean = false): String =
        if (hidden) "${Money.symbol(currency)}••••" else Money.format(minor, currency, settings.numberFormat, alwaysDecimals, sign)

    /** For a chart's axis: "৳12.5K". */
    fun short(minor: Long, currency: String = base): String =
        if (hidden) "••" else Money.short(minor, settings.numberFormat).let { if (it.startsWith("−")) "−${Money.symbol(currency)}${it.drop(1)}" else "${Money.symbol(currency)}$it" }
}
