package io.github.fr_ost.hisab.ui.entry

import androidx.activity.ComponentDialog
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.Changes
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Navigator
import io.github.fr_ost.hisab.ui.ScreenTest
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.shadows.ShadowDialog

/** The transaction sheet as a person uses it: what is typed is what is recorded. */
class EntrySheetTest : ScreenTest() {
    private val today = Dates.today()
    private val yesterday = Dates.addDays(today, -1)

    private val ledger: LedgerData get() = app.repository.data.value!!.live()
    private val transactions: List<Transaction> get() = ledger.transactions

    private fun open(ledger: LedgerData = entryLedger(), entry: String? = null) {
        start(ledger)
        go(if (entry == null) "new" else "entry:$entry")
        rule.waitUntil(20_000) { shows(if (entry == null) "New transaction" else "Edit transaction") }
    }

    /** A tap on something of the form, scrolled to if it has to be. */
    private fun press(text: String, exact: Boolean = true) {
        runCatching { find(text, exact).performScrollTo() }
        tap(text, exact)
    }

    private fun field(name: String) = rule.onAllNodes(isField(name)).onLast()

    private fun type(name: String, text: String) {
        runCatching { field(name).performScrollTo() }
        field(name).performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun typed(name: String): String = field(name).fetchSemanticsNode().config.getOrNull(SemanticsProperties.InputText)?.text.orEmpty()

    /** The sheet is gone (the round button of the bar is called "New transaction" too, so its own close button tells). */
    private fun closed() = rule.waitUntil(20_000) { !shows("Close", exact = true) }

    /** The phone's Back while a sheet is open: it goes to the sheet's own window. */
    private fun backInSheet() {
        rule.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun recordsAnExpenseAsTyped() {
        open()
        type("Amount", "1,250.50")
        press("House rent")
        press("Paid from", exact = false)
        tap("City Bank")
        press("Yesterday")
        type("Description", "Half of the rent")
        press("Add a note")
        type("Notes", "The rest on Friday")
        press("Add expense · ৳1,250.50")
        closed()

        val t = transactions.single()
        assertEquals(EntryType.EXPENSE, t.type)
        assertEquals(1_250_50L, t.amount)
        assertEquals("bank", t.accountId)
        assertEquals("rent", t.categoryId)
        assertEquals("a category says who it is usually for", ExpenseScope.FAMILY, t.scope)
        assertEquals(yesterday, t.date)
        assertNull(t.time)
        assertEquals("Half of the rent", t.description)
        assertEquals("The rest on Friday", t.notes)
        assertTrue(t.affectsBalance)
        assertTrue(shows("Added ৳1,250.50"))
        assertEquals("the next one starts there", "bank", app.preferences.lastAccount(EntryType.EXPENSE))

        tap("Undo")
        rule.waitUntil(20_000) { transactions.isEmpty() }
    }

    @Test
    fun recordsIncomeInItsUsualCurrency() {
        open(entryLedger().copy(settings = Settings(incomeCurrency = "USD")))
        press("Income")
        assertTrue("income starts on the account in dollars", shows("Received in, Dollar account"))
        type("Amount", "900")
        press("Salary")
        press("Don't change the balance")
        press("Add income · \$900")
        closed()

        val t = transactions.single()
        assertEquals(EntryType.INCOME, t.type)
        assertEquals("dollars", t.accountId)
        assertEquals("salary", t.categoryId)
        assertNull("income is for nobody in particular", t.scope)
        assertFalse(t.affectsBalance)
        assertEquals(today, t.date)
        assertNotNull("the moment it was recorded orders the day", t.loggedTime)
    }

    @Test
    fun recordsATransferBetweenCurrencies() {
        open()
        press("Transfer")
        type("Amount", "12250")
        press("To, City Bank")
        tap("Dollar account")
        type("Amount received", "100")
        assertTrue(shows("$1 = ৳122.50"))
        press("Time")
        tap("Choose")
        press("Count this transfer as an expense")
        press("Food")
        press("Family")
        assertTrue(shows("Cash −৳12,250 · Dollar account +$100 · counted as spending"))
        press("Add transfer · ৳12,250")
        closed()

        val t = transactions.single()
        assertEquals(EntryType.TRANSFER, t.type)
        assertEquals(listOf("cash", "dollars"), listOf(t.accountId, t.toAccountId))
        assertEquals(12_250_00L, t.amount)
        assertEquals(100_00L, t.toAmount)
        assertTrue(t.countAsExpense)
        assertEquals("food", t.categoryId)
        assertEquals(ExpenseScope.FAMILY, t.scope)
        assertTrue(Dates.isTime(t.time!!))
    }

    @Test
    fun savesNothingThatIsNotOfItsTypeAnyMore() {
        open()
        type("Amount", "300")
        press("Food")
        press("Transfer")
        press("To, City Bank")
        tap("Dollar account")
        press("Count this transfer as an expense")
        // Nothing received typed, and it is no transfer any more: neither is saved or in the way.
        press("Expense")
        press("Add expense · ৳300")
        closed()

        val t = transactions.single()
        assertEquals("the category chosen before is back", "food", t.categoryId)
        assertNull(t.toAccountId)
        assertNull(t.toAmount)
        assertFalse(t.countAsExpense)
    }

    @Test
    fun saysAllThatIsMissingAndLetsGoOfEach() {
        open()
        press("Transfer")
        press("To, City Bank")
        tap("Dollar account")
        press("Count this transfer as an expense")
        press("Add transfer")
        assertTrue(shows("Enter an amount."))
        assertTrue(shows("Dollar account uses USD. Enter the amount it received."))
        assertTrue(shows("Choose a category."))
        assertTrue(transactions.isEmpty())

        type("Amount", "50")
        assertFalse(shows("Enter an amount."))
        assertTrue("the others still stand", shows("Choose a category."))
        press("Food")
        assertFalse(shows("Choose a category."))
        type("Amount received", "1")
        assertFalse(shows("Enter the amount it received."))
        press("Add transfer · ৳50")
        closed()
        assertEquals(1, transactions.size)
    }

    @Test
    fun bringsTheFirstProblemIntoView() {
        open()
        runCatching { find("Add a note").performScrollTo() }
        press("Add expense")
        rule.waitForIdle()
        val top = rule.onAllNodes(hasText("New transaction")).onLast().fetchSemanticsNode().boundsInWindow.bottom
        val problem = find("Enter an amount.").fetchSemanticsNode().boundsInWindow
        assertTrue("the problem is under the title: ${problem.top}, $top", problem.top >= top && problem.height > 0)
    }

    @Test
    fun keepsWhatIsTypedThroughARotation() {
        open()
        press("Income")
        type("Amount", "1234.5")
        press("Salary")
        press("Yesterday")
        type("Description", "March")
        press("Add a note")
        type("Notes", "Late")
        press("Add income · ৳1,234.50")
        closed()
        val first = transactions.single()

        go("new")
        type("Amount", "77")
        press("Add expense · ৳77")
        assertTrue(shows("Choose a category."))
        type("Description", "Tea")
        recreate()
        assertEquals("77", typed("Amount"))
        assertEquals("Tea", typed("Description"))
        assertTrue("what was wrong is still said", shows("Choose a category."))
        press("Food")
        press("Add expense · ৳77")
        closed()
        val second = transactions.single { it.id != first.id }
        assertEquals(listOf("Tea", "food"), listOf(second.description, second.categoryId))
        assertEquals("Late", first.notes)
    }

    @Test
    fun keepsWhatIsTypedBehindTheLock() {
        open()
        type("Amount", "77")
        press("Food")
        type("Description", "Tea")
        app.lock.setPin("4826")
        rule.runOnUiThread { app.lock.lockNow() }
        rule.waitUntil(20_000) { !shows("Paste it instead") }
        rule.runOnUiThread { app.lock.unlock("4826") }
        rule.waitUntil(20_000) { shows("Paste it instead") }
        assertEquals(listOf("77", "Tea"), listOf(typed("Amount"), typed("Description")))
        press("Add expense · ৳77")
        closed()
        assertEquals("food", transactions.single().categoryId)
    }

    @Test
    fun aDoubleTapAddsItOnce() {
        open()
        type("Amount", "60")
        press("Food")
        val add = find("Add expense · ৳60").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread {
            add()
            add()
        }
        closed()
        assertEquals(1, transactions.size)
        tap("Undo")
        rule.waitUntil(20_000) { transactions.isEmpty() }
    }

    @Test
    fun addsOneAgainToday() {
        open(entryLedger(recorded("old", amount = 420_00, daysAgo = 40, account = "bank", scope = ExpenseScope.FAMILY, words = "Weekly bazaar", notes = "SMS text", sms = "sms:x:0", time = "10:15")), "old")
        press("Add again")
        rule.waitUntil(20_000) { shows("Paste it instead") && !shows("Edit transaction") }
        press("Add expense · ৳420")
        closed()
        val again = transactions.single { it.id != "old" }
        assertEquals(listOf(today, "bank", "food", "Weekly bazaar"), listOf(again.date, again.accountId, again.categoryId, again.description))
        assertEquals(ExpenseScope.FAMILY, again.scope)
        assertNull("the message belongs to the first one", again.smsKey)
        assertNull(again.notes)
        assertNull(again.time)
    }

    @Test
    fun changesOneAndKeepsWhatWasNotTouched() {
        open(entryLedger(recorded("sms", amount = 1_250_50, daysAgo = 3, words = "KFC", notes = "Payment Tk 1,250.50 to KFC", sms = "sms:x:0", time = "13:05")), "sms")
        assertEquals("1250.50", typed("Amount"))
        assertEquals("Payment Tk 1,250.50 to KFC", typed("Notes"))
        type("Description", "KFC with Rafi")
        press("Save changes")
        closed()
        val t = transactions.single()
        assertEquals("KFC with Rafi", t.description)
        assertEquals("Payment Tk 1,250.50 to KFC", t.notes)
        assertEquals("sms:x:0", t.smsKey)
        assertEquals("13:05", t.time)
        assertTrue(shows("Expense updated"))
    }

    @Test
    fun theAccountItWasOnStaysOnOfferWhenThatIsInactive() {
        val ledger = entryLedger(recorded("old", amount = 100_00, daysAgo = 3, account = "bank")).let { l -> l.copy(accounts = l.accounts.map { if (it.id == "bank") it.copy(isActive = false) else it }) }
        open(ledger, entry = "old")
        press("Paid from, City Bank")
        tap("Cash")
        press("Paid from, Cash")
        // Not Cash after all.
        tap("City Bank")
        assertTrue(shows("Paid from, City Bank"))
        type("Amount", "120")
        press("Save changes")
        closed()
        assertEquals("bank" to 120_00L, transactions.single().let { it.accountId to it.amount })
        // A new one can't be put there.
        go("new")
        rule.waitUntil(20_000) { shows("Paste it instead") }
        press("Paid from", exact = false)
        assertFalse(shows("City Bank", exact = true))
    }

    @Test
    fun theCategoryItHadStaysOnOfferWhenThatIsArchived() {
        val ledger = entryLedger(recorded("old", amount = 100_00, daysAgo = 3, category = "rent")).let { l -> l.copy(categories = l.categories.map { if (it.id == "rent") it.copy(isArchived = true) else it }) }
        open(ledger, entry = "old")
        press("Food")
        // Not Food after all.
        press("House rent")
        type("Amount", "120")
        press("Save changes")
        closed()
        assertEquals("rent" to 120_00L, transactions.single().let { it.categoryId to it.amount })
        // A new one can't have it.
        go("new")
        rule.waitUntil(20_000) { shows("Paste it instead") }
        assertEquals(listOf(1, 0), listOf("Food", "House rent").map { rule.onAllNodes(hasText(it) and isSelectable()).fetchSemanticsNodes().size })
    }

    @Test
    fun aNoteCanBeWrittenAnew() {
        open(entryLedger(recorded("kfc", amount = 850_00, daysAgo = 1, words = "KFC", notes = "Two buckets")), entry = "kfc")
        type("Notes", "")
        type("Notes", "Three buckets")
        press("Save changes")
        closed()
        assertEquals("Three buckets", transactions.single().notes)
    }

    @Test
    fun deletesWithItsBalanceAndBringsBothBack() {
        val message = recorded("sms", amount = 500_00, daysAgo = 2, words = "Shop", sms = "sms:x:0", time = "13:05")
        val fee = recorded("fee", amount = 5_00, daysAgo = 2, words = "Fee", sms = "sms:x:1", time = "13:05")
        val balance = Checkpoint("balance", "cash", message.date, "13:05", balance = 4_000_00, smsKey = "sms:x:b", createdAt = message.createdAt)
        open(entryLedger(message, fee).copy(checkpoints = listOf(balance)), "sms")
        press("Delete transaction")
        assertTrue(shows("The balance reported by its SMS goes with it."))
        assertTrue(shows("The ৳5 fee from the same SMS stays"))
        tap("Delete")
        closed()
        rule.waitUntil(20_000) { transactions.map { it.id } == listOf("fee") }
        assertTrue(ledger.checkpoints.isEmpty())
        assertTrue(shows("Expense deleted"))
        tap("Undo")
        rule.waitUntil(20_000) { transactions.size == 2 }
        assertEquals("balance", ledger.checkpoints.single().id)
    }

    /** Money moved between two own accounts, and both wrote of it: each message said its own balance. */
    @Test
    fun deletesATransferWithWhatBothItsMessagesReported() {
        val moved = recorded("moved", EntryType.TRANSFER, amount = 500_00, daysAgo = 2, account = "bank", to = "cash", sms = "sms:x:0", time = "13:05")
        fun reported(account: String, balance: Long, key: String) = Checkpoint(
            key, account, moved.date, "13:05", balance = balance, source = CheckpointSource.SMS, smsKey = key, messageDate = moved.date, messageTime = "13:05", createdAt = moved.createdAt,
        )
        val told = moved.copy(id = "told", smsKey = "sms:y:0", deleted = true)
        open(entryLedger(moved, told).copy(checkpoints = listOf(reported("bank", 79_000_00, "sms:x:b"), reported("cash", 6_000_00, "sms:y:b"))), "moved")
        press("Delete transaction")
        assertTrue(shows("The balances reported by its two SMS go with it."))
        tap("Delete")
        closed()
        rule.waitUntil(20_000) { transactions.isEmpty() }
        assertEquals(listOf(80_000_00L, 5_000_00L), listOf("bank", "cash").map { Ledger(ledger).balance(it, today) })
    }

    @Test
    fun closesWhenItsTransactionIsGone() {
        open(entryLedger(recorded("old", amount = 60_00, daysAgo = 3)), "old")
        app.repository.edit { data -> Edits.deleteTransaction(data, "old") }
        closed()
    }

    @Test
    fun asksBeforeLosingWhatWasTyped() {
        open()
        type("Amount", "60")
        backInSheet()
        assertTrue(shows("Discard what you typed?"))
        tap("Keep editing")
        assertEquals("60", typed("Amount"))
        tap("Close")
        tap("Discard")
        closed()
        assertTrue(transactions.isEmpty())
    }

    @Test
    fun closesWithoutAskingWhenNothingWasTyped() {
        open()
        press("Food")
        tap("Close")
        closed()
    }

    @Test
    fun fillsInFromAnEarlierOne() {
        open(entryLedger(recorded("rent", amount = 24_000_00, daysAgo = 35, account = "bank", category = "rent", scope = ExpenseScope.FAMILY, words = "Rent of the flat")))
        type("Amount", "25000")
        type("Description", "flat")
        rule.waitUntil(20_000) { shows("Rent of the flat") }
        press("Rent of the flat")
        press("Add expense · ৳25,000")
        closed()
        val t = transactions.single { it.id != "rent" }
        assertEquals(listOf("Rent of the flat", "bank", "rent"), listOf(t.description, t.accountId, t.categoryId))
        assertEquals(ExpenseScope.FAMILY, t.scope)
        assertEquals(25_000_00L, t.amount)
    }

    @Test
    fun whatWasChosenByHandStaysWhenAnEarlierOneFillsInTheRest() {
        start(entryLedger(recorded("kfc", amount = 850_00, daysAgo = 6, account = "cash", words = "KFC, Dhanmondi")), open = "accounts")
        tap("City Bank")
        tap("Transaction")
        rule.waitUntil(20_000) { shows("Paste it instead") }
        assertTrue("started from the bank's own page", shows("Paid from, City Bank"))
        type("Amount", "640")
        type("Description", "KFC")
        rule.waitUntil(20_000) { shows("KFC, Dhanmondi") }
        press("KFC, Dhanmondi")
        assertTrue("it is still paid from there", shows("Paid from, City Bank"))
        press("Add expense · ৳640")
        closed()
        val t = transactions.single { it.id != "kfc" }
        assertEquals(listOf("KFC, Dhanmondi", "bank", "food"), listOf(t.description, t.accountId, t.categoryId))
    }

    @Test
    fun worksOutTheAmountOfASum() {
        open()
        type("Amount", "1200")
        press("Open the calculator")
        for (key in listOf("Plus", "3", "5", "0", "Times", "2")) press(key)
        assertEquals("1900", typed("Amount"))
        press("Equals")
        assertFalse(shows("Equals"))
        // Back puts it away too, and only it: like a keyboard.
        press("Open the calculator")
        assertTrue(shows("Equals"))
        backInSheet()
        assertFalse(shows("Equals"))
        assertEquals("1900", typed("Amount"))
        press("Food")
        press("Add expense · ৳1,900")
        closed()
        assertEquals(1_900_00L, transactions.single().amount)
    }

    @Test
    fun opensNoKeyboardByItselfAndPutsItAwayWhenSomethingIsChosen() {
        open()
        field("Amount").assertIsNotFocused()
        // The field is as narrow as its digits: a tap beside them is meant for it too.
        field("Amount").performTouchInput { click(centerLeft - Offset(60.dp.toPx(), 0f)) }
        field("Amount").assertIsFocused()
        type("Amount", "350")
        field("Amount").assertIsFocused()
        press("Food")
        field("Amount").assertIsNotFocused()
        type("Description", "Lunch")
        press("Paid from", exact = false)
        tap("City Bank")
        field("Description").assertIsNotFocused()
        press("Add a note")
        field("Notes").assertIsFocused()
        recreate()
        field("Notes").assertIsNotFocused()
    }

    @Test
    fun explainsWhatABalanceAlreadyIncludes() {
        val update = Checkpoint("balance", "cash", today, loggedTime = "00:00:01", balance = 4_000_00, createdAt = System.currentTimeMillis())
        open(entryLedger().copy(checkpoints = listOf(update)))
        val told = "Cash's latest balance update (today) already includes this date, so it won't change the current balance."
        assertFalse("what is recorded now comes after it", shows(told))
        press("Yesterday")
        assertTrue(shows(told))
        press("Don't change the balance")
        assertFalse("it changes no balance at all", shows(told))
        press("Don't change the balance")
        press("Paid from", exact = false)
        tap("City Bank")
        assertFalse("another account has its own balance", shows(told))
    }

    @Test
    fun anEntryRecordedRightAfterABalanceUpdateChangedTheBalance() {
        val update = Checkpoint("balance", "cash", today, loggedTime = "00:00:20", balance = 4_000_00, createdAt = 5)
        val after = recorded("tea", amount = 30_00, daysAgo = 0, words = "Tea").copy(loggedTime = "00:00:40")
        open(entryLedger(after).copy(checkpoints = listOf(update)), "tea")
        assertEquals(3_970_00L, app.repository.book.value!!.summary("cash")!!.balance)
        assertFalse(shows("already includes this date"))
    }

    @Test
    fun saysWhenADateToComeCounts() {
        open(entryLedger(recorded("next", amount = 60_00, daysAgo = -40)), "next")
        val date = Dates.addDays(today, 40)
        assertTrue(shows("Counts from ${Words.long(date).substringAfter(", ").removeSuffix(" ${today.take(4)}")}."))
    }

    @Test
    fun showsAnAdjustmentToDeleteOnly() {
        start(entryLedger(recorded("fixed", EntryType.ADJUSTMENT, -320_00, 4, notes = "Counted again")))
        go("entry:fixed")
        rule.waitUntil(20_000) { shows("Balance adjustment") }
        assertTrue(shows("−৳320"))
        assertTrue(shows("Counted again"))
        assertFalse(shows("Save changes"))
        press("Delete adjustment")
        tap("Delete")
        rule.waitUntil(20_000) { transactions.isEmpty() }
        rule.waitUntil(20_000) { !shows("Delete adjustment") }
    }

    @Test
    fun asksForAnAccountFirst() {
        start(entryLedger().copy(accounts = emptyList()))
        go("new")
        assertTrue(shows("Add an account first"))
        assertFalse(shows("Add expense"))
    }

    /** The form on its own, with a navigator whose sheets are looked at instead of shown. */
    private fun openAlone(ledger: LedgerData): Navigator {
        val nav = Navigator()
        val changes = Changes(app, Notices())
        start(ledger)
        activity {
            it.setContent {
                val book by app.repository.book.collectAsState()
                HisabTheme {
                    CompositionLocalProvider(LocalApp provides app, LocalBook provides book!!, LocalNav provides nav, LocalChanges provides changes) { EntrySheet(Sheet.NewEntry()) {} }
                }
            }
        }
        return nav
    }

    @Test
    fun choosesACategoryMadeFromTheForm() {
        val nav = openAlone(entryLedger())
        type("Amount", "90")
        press("New category")
        val asked = nav.sheets.single().sheet as Sheet.NewCategory
        assertEquals(CategoryKind.EXPENSE, asked.kind)
        // Told of it a moment before the ledger on screen has it.
        rule.runOnUiThread { nav.results[asked.resultKey!!] = "books" }
        app.repository.edit { data -> listOf(data.categories.first { it.id == "food" }.copy(id = "books", name = "Books", defaultScope = ExpenseScope.FAMILY)) }
        rule.waitUntil(20_000) { shows("Books") }
        assertEquals("90", typed("Amount"))
        press("Add expense · ৳90")
        rule.waitUntil(20_000) { transactions.isNotEmpty() }
        val t = transactions.single()
        assertEquals("books", t.categoryId)
        assertEquals("a category brings who it is usually for", ExpenseScope.FAMILY, t.scope)
        assertTrue("asked for once", nav.results.isEmpty())
    }

    @Test
    fun choosesAnAccountMadeFromTheForm() {
        val one = entryLedger()
        val nav = openAlone(one.copy(accounts = one.accounts.take(1)))
        press("Transfer")
        type("Amount", "700")
        press("Add another account")
        val asked = nav.sheets.single().sheet as Sheet.NewAccount
        app.repository.edit { _ -> listOf(one.accounts.first().copy(id = "wallet", name = "Wallet")) }
        rule.runOnUiThread { nav.results[asked.resultKey!!] = "wallet" }
        rule.waitUntil(20_000) { shows("To, Wallet") }
        assertFalse(shows("Transfers need two accounts."))
        press("Add transfer · ৳700")
        rule.waitUntil(20_000) { transactions.isNotEmpty() }
        assertEquals(listOf("cash", "wallet"), transactions.single().let { listOf(it.accountId, it.toAccountId) })
    }

    @Test
    fun aTransferNeedsTwoAccounts() {
        val one = entryLedger()
        open(one.copy(accounts = one.accounts.take(1)))
        press("Transfer")
        assertTrue(shows("Transfers need two accounts."))
        assertTrue(shows("Add another account"))
    }

    @Test
    fun saysWhatItRepeats() {
        val rule = Recurring("rule", EntryType.EXPENSE, 219_00, "cash", categoryId = "food", scope = ExpenseScope.PERSONAL, frequency = Frequency.WEEKLY, startDate = "2027-01-04", createdAt = 1)
        open(entryLedger(recorded("music", amount = 219_00, daysAgo = 5, words = "Music", rule = "rule")).copy(recurring = listOf(rule)), "music")
        find("From a recurring transaction", exact = false).performScrollTo()
        assertTrue(shows("Weekly on Monday"))
        assertFalse("it repeats already", shows("Repeat…"))
    }
}
