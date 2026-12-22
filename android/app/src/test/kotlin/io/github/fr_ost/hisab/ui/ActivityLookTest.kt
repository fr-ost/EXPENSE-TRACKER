package io.github.fr_ost.hisab.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Transaction
import org.junit.Test

/** The transactions and the transaction sheet, drawn at several sizes, for a look at them. */
class ActivityLookTest : ScreenTest() {
    /** The example ledger with what it lacks: SMS entries, an adjustment, entries still to come, long names and large amounts. */
    private fun rich(): LedgerData {
        val today = Dates.today()
        val now = System.currentTimeMillis()
        val demo = Demo.ledger(today, now)
        val food = demo.categories.first { it.kind == CategoryKind.EXPENSE && it.name == "Food" }.id
        val family = demo.categories.first { it.kind == CategoryKind.EXPENSE && it.name == "Family" }.id
        val salary = demo.categories.first { it.kind == CategoryKind.INCOME && it.name == "Salary" }.id
        val bank = demo.accounts.first { it.type == AccountType.BANK }
        val wallet = demo.accounts.first { it.type == AccountType.MOBILE_WALLET }
        val long = Account("long", "Dutch-Bangla Bank Savings Account 2", AccountType.BANK, "BDT", 500_000_00, Dates.addDays(today, -300), createdAt = now)
        fun entry(id: String, type: EntryType, amount: Long, date: String, account: String, category: String? = null, scope: ExpenseScope? = null, description: String = "", to: String? = null, counted: Boolean = false, sms: String? = null, time: String? = null, notes: String? = null, affects: Boolean = true) =
            Transaction(id, type, amount, date, time, null, account, to, null, category, counted, scope, description, notes, affectsBalance = affects, smsKey = sms, createdAt = now - 50_000L)
        return demo.copy(
            accounts = demo.accounts + long,
            transactions = demo.transactions + listOf(
                entry("sms", EntryType.EXPENSE, 1_250_50, today, wallet.id, food, ExpenseScope.PERSONAL, "KFC Dhanmondi", sms = "sms:abc:0", time = "13:05", notes = "Payment Tk 1,250.50 to KFC Dhanmondi successful. Fee Tk 0.00. Balance Tk 3,020.40. TrxID ABC123XYZ"),
                entry("adjust", EntryType.ADJUSTMENT, -320_00, Dates.addDays(today, -1), wallet.id, notes = "Counted the cash again"),
                entry("large", EntryType.INCOME, 1_234_567_89_50 / 10, Dates.addDays(today, -1), "long", salary, null, "Sale of the plot in Keraniganj, first of three instalments"),
                entry("counted", EntryType.TRANSFER, 15_000_00, Dates.addDays(today, -1), bank.id, family, ExpenseScope.FAMILY, "To my mother", to = wallet.id, counted = true),
                entry("off", EntryType.EXPENSE, 900_00, today, "long", food, ExpenseScope.FAMILY, "Paid by a friend", affects = false),
                entry("next1", EntryType.EXPENSE, 24_000_00, Dates.addDays(today, 12), bank.id, family, ExpenseScope.FAMILY, "Flight tickets"),
                entry("next2", EntryType.EXPENSE, 4_500_00, Dates.addDays(today, 20), wallet.id, food, ExpenseScope.FAMILY, "Party"),
                entry("next3", EntryType.INCOME, 50_000_00, Dates.addDays(today, 25), bank.id, salary, null, "Bonus"),
                entry("next4", EntryType.EXPENSE, 4_000_00, Dates.addDays(today, 40), bank.id, food, ExpenseScope.PERSONAL, "Membership"),
            ),
        )
    }

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    private fun bring(text: String) {
        rule.onAllNodes(hasText(text, substring = true)).onLast().performScrollTo()
        rule.waitForIdle()
    }

    private fun type(field: String, text: String) {
        rule.onAllNodes(hasSetTextAction() and (hasText(field, substring = true) or hasContentDescription(field, substring = true))).onLast().performTextInput(text)
        rule.waitForIdle()
    }

    @Test
    fun list() {
        start(rich())
        tap("Activity")
        waitFor("Upcoming")
        shoot("a1-list")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(14)
        shoot("a1b-scrolled")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(0)
        type("Search transactions", "cash")
        waitFor("match")
        shoot("a2-search")
        tap("Clear the search")
        rule.waitUntil(20_000) { !shows("match") }
        tap("Expenses")
        waitFor("match")
        shoot("a2b-expenses")
        tap("Filters")
        shoot("a3-filters")
        tap("This month")
        tap("Any account")
        shoot("a3b-accounts")
        tap("bKash")
        tap("Any category")
        shoot("a3c-categories")
        tap("Food")
        shoot("a3d-filters-set")
        bring("Highest amount")
        tap("Highest amount")
        shoot("a3e-filters-end")
        tap("Show ", exact = false)
        waitFor("Remove filter: Highest amount")
        shoot("a3g-filtered")
        tap("Export")
        shoot("a3f-export")
    }

    @Test
    fun listNothing() {
        start(rich())
        tap("Activity")
        waitFor("Upcoming")
        type("Search transactions", "zzz")
        waitFor("No matching")
        shoot("a9-nothing")
    }

    @Test
    fun listPlain() {
        start(size = "w360dp-h640dp")
        tap("Activity")
        waitFor("transactions")
        shoot("a10-plain")
        tap("Transfers")
        waitFor("Moved")
        shoot("a11-transfers")
    }

    @Test
    fun listDark() {
        start(rich(), dark = true)
        tap("Activity")
        waitFor("Upcoming")
        shoot("a4-list-dark")
        tap("Filters")
        shoot("a5-filters-dark")
        tap("This year")
        tap("Any account")
        tap("bKash")
        tap("Show ", exact = false)
        waitFor("Remove filter: bKash")
        shoot("a5b-filtered-dark")
        tap("Export")
        shoot("a5c-export-dark")
    }

    @Test
    fun listSmall() {
        start(rich(), size = "w360dp-h640dp", letters = 1.3f)
        tap("Activity")
        waitFor("Upcoming")
        shoot("a6-list-small")
        tap("Filters")
        shoot("a7-filters-small")
    }

    @Test
    fun listWide() {
        start(rich(), size = "w850dp-h392dp")
        tap("Activity")
        waitFor("transactions")
        shoot("a12-wide")
    }

    @Test
    fun empty() {
        start(rich().copy(transactions = emptyList(), checkpoints = emptyList()))
        tap("Activity")
        shoot("a8-empty")
    }

    @Test
    fun form() {
        start(rich())
        go("new")
        shoot("e1-new")
        tap("Add expense")
        shoot("e2-problems")
        tap("Income")
        shoot("e3-income")
        tap("Transfer")
        shoot("e4-transfer")
        tap("Open the calculator")
        for (key in listOf("1", "2", "0", "0", "Plus", "3", "5", "0")) tap(key)
        shoot("e5-calculator")
        tap("Equals")
        bring("Count this transfer")
        tap("Count this transfer as an expense")
        bring("counted as spending")
        shoot("e5b-transfer-counted")
    }

    @Test
    fun words() {
        start(rich())
        go("new")
        type("Amount", "350")
        type("Description", "lun")
        waitFor("Lunch with colleagues")
        bring("Add a note")
        shoot("e12-suggestions")
        tap("Lunch with colleagues")
        tap("Yesterday")
        bring("Add a note")
        tap("Add a note")
        bring("Anything worth")
        shoot("e13-filled")
    }

    @Test
    fun currencies() {
        start(rich())
        go("new")
        tap("Transfer")
        type("Amount", "12250")
        tap("To, Dutch-Bangla", exact = false)
        shoot("e14-account-picker")
        tap("Dollar account")
        type("Amount received", "100")
        bring("Amount received")
        shoot("e15-currencies")
        tap("Date, ", exact = false)
        shoot("e16-date")
    }

    @Test
    fun edit() {
        start(rich())
        go("entry:sms")
        waitFor("Edit transaction")
        shoot("e6-edit")
        bring("Added from an SMS")
        shoot("e7-edit-end")
        tap("Delete transaction")
        shoot("e8-delete")
    }

    @Test
    fun formDarkSmall() {
        start(rich(), size = "w360dp-h640dp", letters = 1.3f, dark = true)
        go("new")
        shoot("e9-new-small-dark")
        bring("Yesterday")
        shoot("e9b-new-small-dark")
        bring("Add a note")
        shoot("e9c-new-small-dark")
    }

    @Test
    fun formDark() {
        start(rich(), dark = true)
        go("new")
        tap("Transfer")
        tap("Add transfer")
        shoot("e31-problems-dark")
        tap("Open the calculator")
        for (key in listOf("1", "2", "0", "0", "Times", "3")) tap(key)
        shoot("e32-calculator-dark")
        tap("Equals")
        tap("From, ", exact = false)
        shoot("e33-accounts-dark")
        tap("Salary account", exact = false)
        bring("Count this transfer")
        tap("Count this transfer as an expense")
        bring("counted as spending")
        shoot("e34-counted-dark")
    }

    @Test
    fun formSideways() {
        start(rich(), size = "w640dp-h360dp")
        go("new")
        shoot("e10-new-sideways")
        bring("Add expense")
        tap("Add expense")
        shoot("e10b-sideways-problems")
        bring("Yesterday")
        shoot("e10c-sideways-middle")
    }

    @Test
    fun formVeryLarge() {
        start(rich(), size = "w360dp-h740dp", letters = 2f)
        go("new")
        shoot("e20-new-twice")
        bring("Yesterday")
        shoot("e20b-new-twice")
        bring("Don't change the balance")
        shoot("e20d-new-twice")
        bring("Add a note")
        shoot("e20c-new-twice")
    }

    /** Android lets small text grow more than large text: what is made to fit must still fit. */
    @Test
    fun amountsFitWithLargerLetters() {
        start(size = "w430dp-h700dp", letters = 1.3f)
        tap("Activity")
        waitFor("transactions")
        shoot("a18-figures-larger")
        go("new")
        type("Amount", "12345678.95")
        shoot("e29-amount-larger")
    }

    @Test
    fun amountsFitWithTheLargestLetters() {
        start(size = "w392dp-h700dp", letters = 2f)
        go("new")
        type("Amount", "12345678.95")
        shoot("e30-amount-largest")
    }

    @Test
    fun listVeryLarge() {
        start(rich(), size = "w360dp-h740dp", letters = 2f)
        tap("Activity")
        waitFor("transactions")
        shoot("a13-list-twice")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(2)
        shoot("a13b-list-twice")
        tap("Export")
        shoot("a13c-export-twice")
    }

    @Test
    fun hidden() {
        app.preferences.hideAmounts.value = true
        start(rich())
        tap("Activity")
        waitFor("Upcoming")
        shoot("a14-hidden")
        go("new")
        type("Amount", "350")
        shoot("e21-hidden")
        app.preferences.hideAmounts.value = false
    }

    @Test
    fun longWordsAndAmounts() {
        start(rich(), size = "w360dp-h640dp", letters = 1.3f)
        tap("Activity")
        waitFor("transactions")
        tap("Filters")
        tap("Account, Any account")
        tap("Dutch-Bangla Bank Savings Account 2")
        bring("Amount from")
        type("Amount from", "1000000")
        type("To", "99999999999")
        shoot("a16-long-filters")
        bring("From – to")
        tap("From – to")
        tap("From, Choose", exact = false)
        tap("Choose")
        bring("From – to")
        shoot("a16b-long-filters")
        tap("Clear from")
        waitFor("Show 1 transaction")
        tap("Show ", exact = false)
        waitFor("Remove filter")
        shoot("a17-long-pills")
        go("new")
        type("Amount", "999999999999.99")
        tap("Transfer")
        tap("From, ", exact = false)
        tap("Dutch-Bangla Bank Savings Account 2")
        shoot("e28-long")
        find("Swap accounts").performScrollTo()
        shoot("e28b-long")
        bring("Add a note")
        find("Add a note").performScrollTo()
        shoot("e28c-long")
    }

    @Test
    fun tablet() {
        start(rich(), size = "w900dp-h1200dp")
        tap("Activity")
        waitFor("Upcoming")
        shoot("a15-tablet")
        go("new")
        shoot("e22-tablet")
    }

    @Test
    fun hints() {
        val ledger = rich()
        val bank = ledger.accounts.first { it.type == AccountType.BANK }
        start(ledger.copy(checkpoints = ledger.checkpoints + Checkpoint("now", bank.id, Dates.today(), loggedTime = "00:00:01", balance = 90_000_00, createdAt = 1)))
        go("new")
        tap("All categories")
        shoot("e23-all-categories")
        tap("Bills")
        tap("Paid from", exact = false)
        tap(bank.name)
        tap("Time")
        shoot("e24-time")
        tap("Choose")
        tap("Yesterday")
        bring("won't change the current balance")
        shoot("e25-hint")
        go("entry:next1")
        waitFor("Edit transaction")
        shoot("e26-to-come")
    }

    @Test
    fun repeated() {
        val ledger = rich()
        val from = ledger.transactions.first { it.recurringId != null }
        start(ledger, dark = true)
        go("entry:${from.id}")
        waitFor("Edit transaction")
        bring("Recorded on")
        shoot("e27-repeated-dark")
    }

    @Test
    fun adjustment() {
        start(rich())
        go("entry:adjust")
        waitFor("Balance adjustment")
        shoot("e11-adjustment")
    }

    @Test
    fun noAccounts() {
        start(rich().copy(accounts = emptyList(), transactions = emptyList(), checkpoints = emptyList(), recurring = emptyList(), rates = emptyList()))
        go("new")
        shoot("e17-no-accounts")
    }

    @Test
    fun oneAccount() {
        val ledger = rich()
        val cash = ledger.accounts.first { it.type == AccountType.CASH }
        start(ledger.copy(accounts = listOf(cash), transactions = emptyList(), checkpoints = emptyList(), recurring = emptyList(), rates = emptyList()))
        go("new")
        tap("Transfer")
        shoot("e18-one-account")
    }
}
