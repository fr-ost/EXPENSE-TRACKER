package io.github.fr_ost.hisab.core

import io.github.fr_ost.hisab.core.Fixture.Companion.TODAY
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The website's entry rules (resolveEntry and friends), on the phone. */
class EditsTest {
    private val clock = Clock(TODAY, "12:00:00")

    private fun refused(field: String?, block: () -> Unit): String {
        val error = assertFailsWith<EditError> { block() }
        assertEquals(field, error.field, error.message)
        return error.message!!
    }

    @Test
    fun anExpenseTakesItsCategorysUsualScopeAndTheMomentItWasRecorded() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val t = Edits.addTransaction(f.data, EntryInput(EntryType.EXPENSE, tk("120"), TODAY, accountId = cash, categoryId = f.food, description = "  Lunch "), clock, id = "t1", createdAt = 5)
        assertEquals(ExpenseScope.PERSONAL, t.scope)
        assertEquals("Lunch", t.description)
        assertEquals("12:00:00", t.loggedTime)
        // A back-dated one counts at the end of its day.
        val old = Edits.addTransaction(f.data, EntryInput(EntryType.EXPENSE, tk("50"), "2026-09-01", accountId = cash, categoryId = f.food), clock)
        assertNull(old.loggedTime)
        // A time of its own wins.
        val timed = Edits.addTransaction(f.data, EntryInput(EntryType.EXPENSE, tk("50"), TODAY, "09:15", accountId = cash, categoryId = f.food), clock)
        assertEquals("09:15", timed.time)
        assertNull(timed.loggedTime)
    }

    @Test
    fun refusesEntriesThatDontAddUp() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val usd = f.account("Payoneer", 0, currency = "USD")
        fun add(input: EntryInput) = Edits.addTransaction(f.data, input, clock)
        val expense = EntryInput(EntryType.EXPENSE, tk("10"), TODAY, accountId = cash, categoryId = f.food)
        refused("amount") { add(expense.copy(amount = 0)) }
        refused("date") { add(expense.copy(date = "2027-10-01")) }
        refused("date") { add(expense.copy(date = "2026-02-30")) }
        refused("time") { add(expense.copy(time = "25:00")) }
        refused("accountId") { add(expense.copy(accountId = "nowhere")) }
        refused("categoryId") { add(expense.copy(categoryId = f.salary)) }
        refused("categoryId") { add(expense.copy(categoryId = null)) }
        refused("toAccountId") { add(EntryInput(EntryType.TRANSFER, tk("10"), TODAY, accountId = cash, toAccountId = cash)) }
        assertTrue(refused("toAmount") { add(EntryInput(EntryType.TRANSFER, tk("10"), TODAY, accountId = cash, toAccountId = usd)) }.contains("USD"))
        // Same currency: no amount received is kept.
        val other = f.account("Bank", 0)
        assertNull(add(EntryInput(EntryType.TRANSFER, tk("10"), TODAY, accountId = cash, toAccountId = other, toAmount = tk("99"))).toAmount)
        assertEquals(tk("0.08"), add(EntryInput(EntryType.TRANSFER, tk("10"), TODAY, accountId = cash, toAccountId = usd, toAmount = tk("0.08"))).toAmount)
    }

    @Test
    fun anInactiveAccountOrArchivedCategoryIsOnlyForEntriesThatAlreadyUsedIt() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val old = Edits.addTransaction(f.data, EntryInput(EntryType.EXPENSE, tk("10"), "2026-09-01", accountId = cash, categoryId = f.food), clock)
        f.add(old)
        f.data = f.data.copy(
            accounts = f.data.accounts.map { it.copy(isActive = false) },
            categories = f.data.categories.map { it.copy(isArchived = true) },
        )
        refused("accountId") { Edits.addTransaction(f.data, EntryInput(EntryType.EXPENSE, tk("10"), TODAY, accountId = cash, categoryId = f.food), clock) }
        val edited = Edits.updateTransaction(f.data, old.id, EntryInput(EntryType.EXPENSE, tk("12"), "2026-09-01", accountId = cash, categoryId = f.food), clock)
        assertEquals(tk("12"), edited.amount)
        assertEquals(old.createdAt, edited.createdAt)
    }

    @Test
    fun anEditThatLeavesTheDateAndTimeAloneKeepsItsPlace() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val first = Edits.addTransaction(f.data, EntryInput(EntryType.EXPENSE, tk("100"), TODAY, accountId = cash, categoryId = f.food), Clock(TODAY, "09:00:00"))
        f.add(first)
        val edited = Edits.updateTransaction(f.data, first.id, EntryInput(EntryType.EXPENSE, tk("120"), TODAY, accountId = cash, categoryId = f.food), Clock(TODAY, "11:00:00"))
        assertEquals("09:00:00", edited.loggedTime)
    }

    @Test
    fun deletingAnSmsEntryTakesTheBalanceItReportedWithIt() {
        val f = Fixture()
        val wallet = f.account("bKash", tk("2537"))
        val main = Transaction("m", EntryType.EXPENSE, tk("350"), TODAY, accountId = wallet, categoryId = f.food, scope = ExpenseScope.PERSONAL, smsKey = "sms:abc:0", createdAt = 1)
        val fee = main.copy(id = "f", amount = tk("5"), smsKey = "sms:abc:1")
        f.add(main)
        f.add(fee)
        f.data = f.data.copy(checkpoints = listOf(Checkpoint("b", wallet, TODAY, balance = tk("2182"), source = CheckpointSource.SMS, smsKey = "sms:abc:b", messageDate = TODAY, createdAt = 2)))
        val gone = Edits.deleteTransaction(f.data, "m")
        assertEquals(listOf("m", "b"), gone.map { it.id })
        assertTrue(gone.all { it.deleted })
        assertEquals(listOf("f"), Edits.deleteTransaction(f.data, "f").map { it.id })
        // Several at once: each as it would go alone, and nothing twice.
        val lunch = f.expense(wallet, tk("90"), TODAY)
        assertEquals(setOf("m", "f", "b", lunch), Edits.deleteTransactions(f.data, setOf("m", "f", lunch, "gone already")).map { it.id }.toSet())
        assertEquals(4, Edits.deleteTransactions(f.data, setOf("m", "f", lunch)).size)
        assertEquals(emptyList(), Edits.deleteTransactions(f.data, setOf("gone already")))
    }

    @Test
    fun theBalanceAnSmsReportedGoesWithItsEntryToAnotherAccount() {
        val f = Fixture()
        val wrong = f.account("City Bank", tk("80000"))
        val right = f.account("City Bank Savings", tk("5350"))
        val card = f.account("City Card", type = AccountType.CARD)
        val dollars = f.account("Payoneer", tk("10"), currency = "USD")
        // Added on the wrong account at 12:01, with "Balance Tk 5,000" in the message of 12:00.
        f.add(Transaction("m", EntryType.EXPENSE, tk("350"), TODAY, "12:00", accountId = wrong, categoryId = f.food, scope = ExpenseScope.PERSONAL, smsKey = "sms:abc:0", createdAt = 1))
        f.data = f.data.copy(
            checkpoints = listOf(Checkpoint("b", wrong, TODAY, loggedTime = "12:01:00", balance = tk("5000"), source = CheckpointSource.SMS, smsKey = "sms:abc:b", messageDate = TODAY, messageTime = "12:00", createdAt = 1)),
        )
        f.expense(right, tk("100"), TODAY, "13:00")
        assertEquals(tk("5000"), f.balance(wrong))
        fun moved(input: EntryInput) = f.data.withRecords(Edits.changeTransaction(f.data, "m", input, Clock(TODAY, "18:00:00")))
        val input = EntryInput(EntryType.EXPENSE, tk("350"), TODAY, "12:00", accountId = right, categoryId = f.food)

        val after = Ledger(moved(input))
        assertEquals(tk("80000"), after.balance(wrong, TODAY))
        assertEquals(tk("4900"), after.balance(right, TODAY))
        assertEquals("12:00", moved(input).checkpoints.single().time)
        // A card's message tells of a limit, and what is in taka is no balance in dollars.
        assertTrue(moved(input.copy(accountId = card)).checkpoints.single().deleted)
        assertTrue(moved(input.copy(accountId = dollars)).checkpoints.single().deleted)
        // It stays while the entry is still about its account.
        assertEquals(listOf("m"), Edits.changeTransaction(f.data, "m", input.copy(amount = tk("360"), accountId = wrong), clock).map { it.id })
        assertEquals(listOf("m"), Edits.changeTransaction(f.data, "m", EntryInput(EntryType.TRANSFER, tk("350"), TODAY, "12:00", accountId = right, toAccountId = wrong), clock).map { it.id })
    }

    @Test
    fun theBalanceOfMoneyReceivedGoesWithTheAccountItWentTo() {
        val f = Fixture()
        val cash = f.account("Cash", tk("9000"))
        val wrong = f.account("bKash", tk("300"))
        val right = f.account("Nagad", tk("200"))
        f.add(Transaction("m", EntryType.TRANSFER, tk("1000"), TODAY, "09:00", accountId = cash, toAccountId = wrong, smsKey = "sms:abc:0", createdAt = 1))
        f.data = f.data.copy(
            checkpoints = listOf(Checkpoint("b", wrong, TODAY, loggedTime = "09:00:30", balance = tk("1200"), source = CheckpointSource.SMS, smsKey = "sms:abc:b", messageDate = TODAY, messageTime = "09:00", createdAt = 1)),
        )
        val after = Ledger(f.data.withRecords(Edits.changeTransaction(f.data, "m", EntryInput(EntryType.TRANSFER, tk("1000"), TODAY, "09:00", accountId = cash, toAccountId = right), clock)))
        assertEquals(listOf(tk("8000"), tk("300"), tk("1200")), listOf(cash, wrong, right).map { after.balance(it, TODAY) })
        // Recorded as income on the wrong one, and really a transfer to the right one: still what the receiving account holds.
        val income = f.data.copy(transactions = f.data.transactions.map { it.copy(type = EntryType.INCOME, accountId = wrong, toAccountId = null, categoryId = f.salary) })
        val moved = Edits.changeTransaction(income, "m", EntryInput(EntryType.TRANSFER, tk("1000"), TODAY, "09:00", accountId = cash, toAccountId = right), clock)
        assertEquals(right, moved.filterIsInstance<Checkpoint>().single().accountId)
    }

    @Test
    fun aBankBalanceIsNeverTakenForTheCashFromIt() {
        val f = Fixture()
        val bank = f.account("City Bank", tk("80000"))
        val cash = f.account("Cash", tk("500"))
        // "Withdrawn Tk 5,000 … Balance Tk 75,000", at a cash machine.
        f.add(Transaction("m", EntryType.TRANSFER, tk("5000"), TODAY, "12:00", accountId = bank, toAccountId = cash, smsKey = "sms:abc:0", createdAt = 1))
        f.data = f.data.copy(
            checkpoints = listOf(Checkpoint("b", bank, TODAY, loggedTime = "12:01:00", balance = tk("75000"), source = CheckpointSource.SMS, smsKey = "sms:abc:b", messageDate = TODAY, messageTime = "12:00", createdAt = 1)),
        )
        // Spent at once, says the person, and in cash.
        val spent = f.data.withRecords(Edits.changeTransaction(f.data, "m", EntryInput(EntryType.EXPENSE, tk("400"), TODAY, "12:00", accountId = cash, categoryId = f.food), clock))
        assertEquals(listOf(tk("75000"), tk("100")), listOf(bank, cash).map { Ledger(spent).balance(it, TODAY) })
    }

    @Test
    fun severalGetACategoryWhereItIsMeantForThem() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val bank = f.account("Bank", tk("1000"))
        val parents = f.category("Parents", CategoryKind.EXPENSE)
        f.data = f.data.copy(categories = f.data.categories.map { if (it.id == parents) it.copy(defaultScope = ExpenseScope.FAMILY) else it })
        val bonus = f.category("Bonus", CategoryKind.INCOME)
        val lunch = f.expense(cash, tk("10"), TODAY)
        val sent = f.transfer(bank, cash, tk("20"), TODAY, countAsExpense = true)
        val moved = f.transfer(bank, cash, tk("30"), TODAY)
        val pay = f.income(bank, tk("500"), TODAY)
        val all = setOf(lunch, sent, moved, pay, "gone already")

        val spending = Edits.setCategory(f.data, all, parents)
        assertEquals(setOf(lunch, sent), spending.map { it.id }.toSet())
        assertTrue(spending.all { it.categoryId == parents && it.scope == ExpenseScope.FAMILY }, "who it is usually for comes with it, as in the form")
        val income = Edits.setCategory(f.data, all, bonus).single()
        assertEquals(pay, income.id)
        assertEquals(bonus, income.categoryId)
        assertNull(income.scope)
        assertEquals(emptyList(), Edits.setCategory(f.data, setOf(lunch), f.food), "it has that one already")

        f.data = f.data.copy(categories = f.data.categories.map { if (it.id == parents) it.copy(isArchived = true) else it })
        assertTrue(refused("categoryId") { Edits.setCategory(f.data, all, parents) }.contains("archived"))
        refused("categoryId") { Edits.setCategory(f.data, all, "nowhere") }
    }

    @Test
    fun severalAreForTheFamilyWhereTheyAreSpending() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val bank = f.account("Bank", tk("1000"))
        val lunch = f.expense(cash, tk("10"), TODAY)
        val rent = f.expense(cash, tk("40"), TODAY, scope = ExpenseScope.FAMILY)
        val sent = f.transfer(bank, cash, tk("20"), TODAY, countAsExpense = true)
        val all = setOf(lunch, rent, sent, f.transfer(bank, cash, tk("30"), TODAY), f.income(bank, tk("500"), TODAY))
        val changed = Edits.setScope(f.data, all, ExpenseScope.FAMILY)
        assertEquals(setOf(lunch, sent), changed.map { it.id }.toSet())
        assertTrue(changed.all { it.scope == ExpenseScope.FAMILY && it.categoryId == f.food })
    }

    @Test
    fun accountsHaveUniqueNamesAndKeepTheirHistory() {
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        val input = AccountInput("  cash ", AccountType.CASH, "BDT", 0, TODAY)
        refused("name") { Edits.saveAccount(f.data, input) }
        refused("name") { Edits.saveAccount(f.data, input.copy(name = "  ")) }
        refused("currency") { Edits.saveAccount(f.data, input.copy(name = "Wallet", currency = "taka")) }
        val wallet = Edits.saveAccount(f.data, input.copy(name = "My   Wallet"), createdAt = 9)
        assertEquals("My Wallet", wallet.name)
        assertEquals(10, wallet.sortOrder)
        refused("openingDate") { Edits.saveAccount(f.data, input.copy(name = "Later", openingDate = "2026-09-29"), today = TODAY) }

        f.expense(cash, tk("10"), TODAY)
        assertTrue(refused(null) { Edits.deleteAccount(f.data, cash) }.contains("Deactivate"))
        refused("currency") { Edits.saveAccount(f.data, input.copy(name = "Cash", currency = "USD"), id = cash) }
        // A balance update alone fixes the currency too.
        val counted = f.account("Counted", 0)
        f.update(counted, tk("5"), TODAY)
        refused("currency") { Edits.saveAccount(f.data, input.copy(name = "Counted", currency = "USD"), id = counted) }
        val unused = f.account("Unused", 0)
        assertEquals(listOf(unused), Edits.deleteAccount(f.data, unused).map { it.id })
    }

    @Test
    fun theBalanceMadeWithAnAccountBelongsToItsOpeningBalance() {
        val f = Fixture()
        fun save(records: List<Synced>) { f.data = f.data.withRecords(records) }
        val input = AccountInput("Nagad", AccountType.MOBILE_WALLET, "BDT", tk("500"), TODAY)
        save(Edits.addAccount(f.data, input, clock, holdsNow = true, id = "n", createdAt = 77))
        val first = Edits.firstUpdate(f.data, f.data.accounts.single())!!
        assertEquals(tk("500"), first.balance)
        // Nothing was recorded yet, so everything can still be put right, the currency too.
        assertFalse(Edits.hasHistory(f.data, "n"))
        save(Edits.changeAccount(f.data, "n", input.copy(currency = "USD", openingBalance = tk("650")), clock))
        assertEquals("USD", f.data.accounts.single().currency)
        assertEquals(listOf(first.copy(balance = tk("650"))), f.data.live().checkpoints)
        assertEquals(tk("650"), f.balance("n"))

        // One checked by hand is something recorded: it fixes the currency, and keeps what it says.
        save(listOf(Edits.updateBalance(f.data, "n", tk("600"), TODAY, null, clock, createdAt = 99)))
        assertTrue(Edits.hasHistory(f.data, "n"))
        refused("currency") { Edits.changeAccount(f.data, "n", input, clock) }
        save(Edits.changeAccount(f.data, "n", input.copy(currency = "USD", openingBalance = tk("700")), clock))
        assertEquals(tk("600"), f.balance("n"))

        // Opened on another day, nobody said what it held at the moment it was added.
        save(Edits.changeAccount(f.data, "n", input.copy(currency = "USD", openingBalance = tk("700"), openingDate = "2026-09-01"), clock))
        assertEquals(listOf(99L), f.data.live().checkpoints.map { it.createdAt })
        assertNull(Edits.firstUpdate(f.data, f.data.accounts.single()))
    }

    @Test
    fun aBalanceUpdateIsForNowOrEarlierAndSaysWhatTheLedgerHad() {
        val f = Fixture()
        val wallet = f.account("bKash", tk("5000"))
        f.expense(wallet, tk("100"), "2026-09-10")
        f.expense(wallet, tk("50"), TODAY, "11:00")
        refused("date") { Edits.updateBalance(f.data, wallet, tk("10"), "2026-09-29", null, clock) }
        refused("time") { Edits.updateBalance(f.data, wallet, tk("10"), TODAY, "18:00", clock) }
        assertEquals(tk("4900"), Ledger(f.data).recordedAt(wallet, TODAY, "10:30", clock).balance)
        assertEquals(tk("4850"), Ledger(f.data).recordedAt(wallet, TODAY, null, clock).balance)
        val update = Edits.updateBalance(f.data, wallet, tk("4700"), TODAY, "10:30", clock, note = " counted ")
        assertEquals("counted", update.note)
        f.data = f.data.copy(checkpoints = listOf(update))
        assertEquals(tk("4650"), f.balance(wallet))
    }

    @Test
    fun aBalanceOfNowHasWhatWasPlannedForTodayInIt() {
        val f = Fixture()
        val bank = f.account("Bank", tk("60000"))
        // Entered three days ahead.
        val planned = Edits.addTransaction(f.data, EntryInput(EntryType.EXPENSE, tk("10000"), TODAY, accountId = bank, categoryId = f.food), Clock("2026-09-25", "10:00:00"))
        f.data = f.data.withRecords(listOf(planned))
        assertEquals(tk("50000"), f.balance(bank))
        assertEquals(tk("50000"), Ledger(f.data).recordedAt(bank, TODAY, null, clock).balance)
        f.data = f.data.withRecords(Edits.setBalance(f.data, bank, tk("49000"), TODAY, null, clock).records)
        assertEquals(tk("49000"), f.balance(bank))
    }

    @Test
    fun anUpdateBeforeTheOpeningBalanceSeesWhatHistorySays() {
        val f = Fixture()
        val wallet = f.account("bKash", tk("5000"))
        f.expense(wallet, tk("100"), "2025-12-15")
        assertEquals(tk("5100"), Ledger(f.data).recordedAt(wallet, "2025-12-01", null, clock).balance)
    }

    @Test
    fun categoriesStartLikeTheWebsitesAndUsedOnesAreArchivedNotDeleted() {
        val starters = Edits.starterCategories(1)
        assertEquals(20, starters.size)
        assertEquals(ExpenseScope.FAMILY, starters.first { it.name == "Family" }.defaultScope)
        assertEquals(Edits.starterCategories(2).map { it.id }, starters.map { it.id })
        val f = Fixture()
        val cash = f.account("Cash", tk("1000"))
        f.expense(cash, tk("10"), TODAY)
        assertTrue(refused(null) { Edits.deleteCategory(f.data, f.food) }.contains("Archive"))
        refused("name") { Edits.saveCategory(f.data, "food", CategoryKind.EXPENSE, null, "x", "gray") }
        // The same name is fine for the other kind.
        assertEquals("Food", Edits.saveCategory(f.data, "Food", CategoryKind.INCOME, null, "x", "gray").name)
    }

    @Test
    fun budgetsAndRates() {
        val f = Fixture()
        val budget = Edits.setBudget(f.data, ExpenseScope.FAMILY, "2026-09", tk("20000")).single()
        assertEquals("FAMILY:2026-09-01", budget.id)
        f.data = f.data.copy(budgets = listOf(budget))
        assertEquals(budget, Edits.budgetFor(f.data, ExpenseScope.FAMILY, "2026-11"))
        assertNull(Edits.budgetFor(f.data, ExpenseScope.FAMILY, "2026-08"))
        assertTrue(Edits.setBudget(f.data, ExpenseScope.FAMILY, "2026-09", 0).single().deleted)
        refused("currency") { Edits.setRate(f.data, "BDT", "1") }
        refused("rate") { Edits.setRate(f.data, "USD", "abc") }
        assertEquals("122.45", Edits.setRate(f.data, "USD", "0122.450").rate)
    }
}
