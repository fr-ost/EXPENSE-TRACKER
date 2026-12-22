package io.github.fr_ost.hisab.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The entry form, and the list with its search, filters and totals. */
class EntriesTest {
    private val today = Fixture.TODAY
    private val clock = Clock(today, "15:30:00")

    @Test
    fun aNewEntryStartsOnTheUsualAccount() {
        val f = Fixture()
        val bank = f.account("City Bank", type = AccountType.BANK)
        val dollars = f.account("Payoneer", currency = "USD", type = AccountType.BANK)
        val cash = f.account("Cash")
        fun start(last: String? = null, settings: Settings = Settings()) = StartAccounts(f.data.copy(settings = settings)) { last }

        // Cash first; the account used last wins only in the usual currency.
        assertEquals(cash, start().idFor(EntryType.EXPENSE))
        assertEquals(bank, start(last = bank).idFor(EntryType.EXPENSE))
        assertEquals(cash, start(last = dollars).idFor(EntryType.EXPENSE))
        assertEquals(dollars, start(settings = Settings(incomeCurrency = "USD")).idFor(EntryType.INCOME))
        // A transfer has no usual currency.
        assertEquals(dollars, start(last = dollars).idFor(EntryType.TRANSFER))
        assertNull(StartAccounts(LedgerData()) { null }.idFor(EntryType.EXPENSE))

        val draft = EntryDraft.start(start(settings = Settings(incomeCurrency = "USD")), today)
        assertEquals(cash, draft.accountId)
        val income = draft.withType(EntryType.INCOME, start(settings = Settings(incomeCurrency = "USD")))
        assertEquals(dollars, income.accountId)
        // Picked by hand, it stays.
        assertEquals(bank, draft.withAccount(bank).withType(EntryType.INCOME, start()).accountId)
        // A transfer gets a destination by itself, never the account it comes from.
        val transfer = draft.withType(EntryType.TRANSFER, start())
        assertEquals(cash to bank, transfer.accountId to transfer.toAccountId)
        assertEquals(bank to cash, transfer.swapped().let { it.accountId to it.toAccountId })
        assertEquals(bank to cash, transfer.withAccount(bank).let { it.accountId to it.toAccountId })
    }

    @Test
    fun choosingWhereATransferGoesDoesNotPickWhereItComesFrom() {
        val f = Fixture()
        val bank = f.account("City Bank", type = AccountType.BANK)
        val cash = f.account("Cash")
        val bkash = f.account("bKash", type = AccountType.MOBILE_WALLET)
        val start = StartAccounts(f.data) { if (it == EntryType.INCOME) bank else null }
        val transfer = EntryDraft.start(start, today).withType(EntryType.TRANSFER, start)
        assertEquals(cash to bank, transfer.accountId to transfer.toAccountId)
        // Only the other side was chosen: as income it still starts on the usual account.
        assertEquals(bank, transfer.withToAccount(bkash).withType(EntryType.INCOME, start).accountId)
        // Choosing the account it comes from as the destination swaps the two: that is a choice of both.
        val swapped = transfer.withToAccount(cash)
        assertEquals(bank to cash, swapped.accountId to swapped.toAccountId)
        assertEquals(bank, swapped.withType(EntryType.EXPENSE, start).accountId)
        assertEquals(bkash, transfer.withAccount(bkash).withToAccount(cash).withType(EntryType.INCOME, start).accountId)
    }

    @Test
    fun anEarlierEntryFillsInTheRestAndNotWhatWasPicked() {
        val f = Fixture()
        val bank = f.account("City Bank", type = AccountType.BANK)
        val cash = f.account("Cash")
        val bkash = f.account("bKash", type = AccountType.MOBILE_WALLET)
        fun earlier(id: String) = f.data.transactions.first { it.id == id }
        val rickshaw = earlier(f.expense(cash, tk("60"), "2026-09-20", scope = ExpenseScope.FAMILY))
        val withdrawal = earlier(f.transfer(bank, cash, tk("5000"), "2026-09-21"))
        val start = StartAccounts(f.data) { bank }

        val filled = EntryDraft.start(start, today).like(rickshaw, f.data)
        assertEquals(listOf(cash, f.food, ExpenseScope.FAMILY), listOf(filled.accountId, filled.expenseCategoryId, filled.scope))
        // Opened from bKash's page, or bKash picked by hand: it is paid from there.
        val onBkash = EntryDraft.start(start, today, accountId = bkash)
        assertEquals(bkash, onBkash.like(rickshaw, f.data).accountId)
        assertEquals(listOf(bkash, f.food, ExpenseScope.FAMILY), EntryDraft.start(start, today).withAccount(bkash).like(rickshaw, f.data).let { listOf(it.accountId, it.expenseCategoryId, it.scope) })

        // Another suggestion instead brings its own: nothing of the first one was picked.
        assertEquals(cash to ExpenseScope.PERSONAL, filled.like(rickshaw.copy(id = "tea", scope = ExpenseScope.PERSONAL, description = "Tea"), f.data).let { it.accountId to it.scope })
        assertEquals(bkash, filled.like(rickshaw.copy(id = "tea", accountId = bkash, description = "Tea"), f.data).accountId)

        // So do the category and who it is for; the same category as then brings who it was for.
        val food = f.data.categories.first { it.id == f.food }
        val gift = food.copy(id = "gift", name = "Gift", defaultScope = null)
        val live = f.data.copy(categories = f.data.categories + gift)
        val picked = EntryDraft.start(start, today).withCategory(gift).like(rickshaw, live)
        assertEquals("gift" to ExpenseScope.PERSONAL, picked.expenseCategoryId to picked.scope)
        assertEquals(f.food to ExpenseScope.FAMILY, EntryDraft.start(start, today).withCategory(food).like(rickshaw, live).let { it.expenseCategoryId to it.scope })
        assertEquals(f.food to ExpenseScope.PERSONAL, EntryDraft.start(start, today).withScope(ExpenseScope.PERSONAL).like(rickshaw, live).let { it.expenseCategoryId to it.scope })
        // A category of the other kind says nothing about this one.
        val wage = earlier(f.income(bank, tk("50000"), "2026-09-22"))
        assertEquals(listOf(EntryType.INCOME, f.salary, "gift"), EntryDraft.start(start, today).withCategory(gift).like(wage, live).let { listOf(it.type, it.incomeCategoryId, it.expenseCategoryId) })

        // A transfer keeps its way, unless an account that was picked isn't on it.
        fun way(draft: EntryDraft) = draft.like(withdrawal, f.data).let { it.accountId to it.toAccountId }
        assertEquals(bank to cash, way(EntryDraft.start(start, today)))
        assertEquals(bank to cash, way(EntryDraft.start(start, today, accountId = cash)))
        assertEquals(bkash to cash, way(onBkash))
        val transfer = EntryDraft.start(start, today, EntryType.TRANSFER)
        assertEquals(bank to bkash, way(transfer.withToAccount(bkash)))
        assertEquals(cash to bank, way(transfer.withToAccount(bank)))
        assertEquals(bkash to cash, way(transfer.withAccount(bkash).withToAccount(cash)))
    }

    @Test
    fun anEarlierTransferWithAnAccountPutAwayAsksForThatOne() {
        val f = Fixture()
        val bank = f.account("City Bank", type = AccountType.BANK)
        val cash = f.account("Cash")
        val old = f.account("Old wallet", type = AccountType.MOBILE_WALLET)
        val into = f.transfer(bank, old, tk("500"), "2026-09-20")
        val out = f.transfer(old, cash, tk("500"), "2026-09-21")
        f.data = f.data.copy(accounts = f.data.accounts.map { if (it.id == old) it.copy(isActive = false) else it })
        fun again(id: String): Pair<String?, String?> {
            val start = StartAccounts(f.data) { null }
            return EntryDraft.start(start, today, EntryType.TRANSFER).like(f.data.transactions.first { it.id == id }, f.data).let { it.accountId to it.toAccountId }
        }
        // Started from Cash to City Bank: never from an account to itself.
        assertEquals(bank to null, again(into))
        assertEquals(null to cash, again(out))
    }

    @Test
    fun theFormSaysEverythingThatIsWrongAtOnce() {
        val f = Fixture()
        val empty = EntryDraft(date = today)
        assertEquals(mapOf("amount" to "Enter an amount.", "accountId" to "Choose an account.", "categoryId" to "Choose a category."), empty.problems(f.data, clock))
        val cash = f.account("Cash")
        val dollars = f.account("Payoneer", currency = "USD")
        val move = EntryDraft(type = EntryType.TRANSFER, amount = "0", accountId = cash, toAccountId = dollars, date = "2028-01-01")
        assertEquals(setOf("amount", "date", "toAmount"), move.problems(f.data, clock).keys)
        assertTrue(move.needsToAmount(f.data))

        val food = f.data.categories.first { it.id == f.food }
        val lunch = EntryDraft(amount = "350.5", accountId = cash, date = today, description = " Lunch ").withCategory(food)
        assertTrue(lunch.problems(f.data, clock).isEmpty())
        val saved = Edits.addTransaction(f.data, lunch.toInput(f.data), clock)
        assertEquals(Triple(tk("350.50"), "Lunch", ExpenseScope.PERSONAL), Triple(saved.amount, saved.description, saved.scope))
        assertEquals("15:30:00", saved.loggedTime)
        // Opened to change it, the amounts stand as a person writes them, never "350.5".
        assertEquals("350.50", EntryDraft.of(saved).amount)
        assertEquals(listOf("1200", "0.05"), listOf(tk("1200"), tk("0.05")).map(Money::editable))
        // Opening it again gives the same entry back.
        assertEquals(saved, Edits.updateTransaction(f.data.withRecords(listOf(saved)), saved.id, EntryDraft.of(saved).toInput(f.data), clock))
    }

    @Test
    fun anOldAdjustmentCantBecomeAnExpense() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val old = f.add(Transaction("adj", EntryType.ADJUSTMENT, tk("500"), "2026-09-01", accountId = cash, createdAt = 1))
        val draft = EntryDraft.of(f.data.transactions.single()).copy(expenseCategoryId = f.food)
        val problems = draft.problems(f.data, clock, f.data.transactions.single())
        assertTrue(problems.getValue("").contains("can't be changed"))
        assertTrue(runCatching { Edits.updateTransaction(f.data, old, draft.toInput(f.data), clock) }.isFailure)
        // It can be deleted.
        assertEquals(listOf(old), Edits.deleteTransaction(f.data, old).map { it.id })
    }

    @Test
    fun findsEntriesByWordsAmountsAndFilters() {
        val f = Fixture()
        val cash = f.account("Cash", tk("10000"))
        val bkash = f.account("bKash", tk("5000"), type = AccountType.MOBILE_WALLET)
        val dollars = f.account("Payoneer", tk("100"), currency = "USD")
        fun add(id: String, type: EntryType, amount: String, date: String, account: String = cash, to: String? = null, counted: Boolean = false, scope: ExpenseScope? = null, words: String = "", time: String? = null) =
            f.add(
                Transaction(
                    id, type, tk(amount), date, time, accountId = account, toAccountId = to, countAsExpense = counted, scope = scope, description = words,
                    categoryId = when { type == EntryType.INCOME -> f.salary; type == EntryType.EXPENSE || counted -> f.food; else -> null }, createdAt = f.data.transactions.size.toLong(),
                ),
            )
        add("lunch", EntryType.EXPENSE, "350", "2026-09-10", scope = ExpenseScope.PERSONAL, words = "Lunch at Star Kabab", time = "13:00")
        add("rent", EntryType.EXPENSE, "1250.50", "2026-09-10", bkash, scope = ExpenseScope.FAMILY, words = "বাসা ভাড়া ২০২৬", time = "09:00")
        add("pay", EntryType.INCOME, "50000", "2026-08-31")
        add("home", EntryType.TRANSFER, "2000", "2026-09-12", cash, bkash, counted = true, scope = ExpenseScope.FAMILY)
        add("move", EntryType.TRANSFER, "500", "2026-09-13", cash, bkash)
        add("usd", EntryType.EXPENSE, "10", "2026-09-14", dollars, scope = ExpenseScope.PERSONAL, words = "Domain")
        val entries = Entries(f.data)
        val fx = Conversion("BDT", mapOf("BDT" to "1", "USD" to "120"))
        fun ids(filter: EntryFilter) = entries.select(filter, fx).map { it.id }

        assertEquals(listOf("usd", "move", "home", "lunch", "rent", "pay"), ids(EntryFilter()))
        assertEquals(listOf("lunch"), ids(EntryFilter(query = "star lunch")))
        assertEquals(listOf("rent"), ids(EntryFilter(query = "1,250")))
        assertEquals(listOf("rent"), ids(EntryFilter(query = "৳1250.50")))
        assertEquals(listOf("rent"), ids(EntryFilter(query = "−৳1,250.50")), "as the list shows it")
        assertEquals(listOf("rent"), ids(EntryFilter(query = "-1250")))
        for (written in listOf("৳ 1,250", "Tk 1,250.50", "tk. 1250", "Tk1250", "BDT 1,250.50 ভাড়া")) assertEquals(listOf("rent"), ids(EntryFilter(query = written)), written)
        assertEquals(emptyList(), ids(EntryFilter(query = "tk")), "on its own it is a word like any other")
        assertEquals(listOf("rent"), ids(EntryFilter(query = "2026")))
        assertEquals(emptyList(), ids(EntryFilter(query = "1250.40")))
        assertEquals(listOf("move", "home", "rent"), ids(EntryFilter(query = "bkash")))
        assertEquals(listOf("usd", "home", "lunch", "rent"), ids(EntryFilter(kind = EntryKind.SPENDING)))
        assertEquals(listOf("move", "home"), ids(EntryFilter(kind = EntryKind.TRANSFER)))
        assertEquals(listOf("home"), ids(EntryFilter(countedTransfers = true)))
        assertEquals(listOf("home", "rent"), ids(EntryFilter(scope = ExpenseScope.FAMILY)))
        assertEquals(listOf("pay"), ids(EntryFilter().inMonth("2026-08")))
        assertEquals(listOf("move", "home", "rent"), ids(EntryFilter(accountId = bkash)))
        assertEquals(listOf("rent", "lunch"), ids(EntryFilter(from = "2026-09-10", to = "2026-09-10", sort = EntrySort.OLDEST)))
        // Amounts are compared in the main currency: $10 is ৳1,200.
        assertEquals(listOf("pay", "home", "rent", "usd", "move", "lunch"), ids(EntryFilter(sort = EntrySort.HIGHEST)))
        assertEquals(listOf("usd", "rent"), ids(EntryFilter(min = tk("1000"), max = tk("1500"))))

        assertEquals(EntryTotals(tk("50000"), tk("350") + tk("1250.50") + tk("2000") + tk("1200"), tk("500"), 6, emptyList()), entries.totals(entries.newest, fx))
        assertEquals(listOf("USD"), entries.totals(entries.newest, Conversion.only("BDT")).uncounted)

        assertEquals(listOf("Lunch at Star Kabab"), entries.suggestions("lun").map { it.description })
        assertEquals(emptyList(), entries.suggestions(""))
        assertEquals(emptyList(), entries.suggestions("lunch at star kabab"))

        val home = f.data.transactions.first { it.id == "home" }
        assertEquals(-tk("2000") to tk("2000"), home.movement(cash) to home.movement(bkash))
    }

    @Test
    fun anAdjustmentIsFoundByItsSize() {
        val f = Fixture()
        val cash = f.account("Cash", tk("10000"))
        f.expense(cash, tk("120"), "2026-09-10")
        f.add(Transaction("down", EntryType.ADJUSTMENT, -tk("320"), "2026-09-09", accountId = cash, createdAt = 1))
        val entries = Entries(f.data)
        fun ids(filter: EntryFilter) = entries.select(filter, Conversion.only("BDT")).map { it.id }
        assertEquals(listOf("down"), ids(EntryFilter(query = "320")))
        assertEquals(listOf("down"), ids(EntryFilter(min = tk("200"), max = tk("400"))))
        assertEquals("down", ids(EntryFilter(sort = EntrySort.HIGHEST)).first())
    }

    @Test
    fun findsWhatWasAddedFromAnSms() {
        val f = Fixture()
        val cash = f.account("Cash", tk("10000"))
        f.expense(cash, tk("120"), "2026-09-10")
        f.add(f.data.transactions.single().copy(id = "sms", smsKey = "sms:abc:0", createdAt = 9))
        val entries = Entries(f.data)
        assertEquals(listOf("sms"), entries.select(EntryFilter(fromSms = true), Conversion.only("BDT")).map { it.id })
        assertEquals(2, entries.select(EntryFilter(), Conversion.only("BDT")).size)
        assertEquals(1, EntryFilter(fromSms = true).count)
        assertEquals(EntryFilter(), EntryFilter(fromSms = true).cleared())
    }

    @Test
    fun filtersKnowTheMonthOrYearTheyCover() {
        assertEquals("2026-02", EntryFilter().inMonth("2026-02").month)
        assertEquals(2026, EntryFilter().inYear(2026).year)
        assertNull(EntryFilter().inYear(2026).month)
        assertNull(EntryFilter(from = "2026-02-01", to = "2026-02-27").month)
        assertEquals(0, EntryFilter(query = "x", kind = EntryKind.INCOME).count)
        assertEquals(2, EntryFilter(accountId = "a", min = 5).inYear(2026).count - 1)
        assertEquals(EntryFilter(query = "x", sort = EntrySort.LOWEST), EntryFilter(query = "x", sort = EntrySort.LOWEST, scope = ExpenseScope.FAMILY).cleared())
    }
}
