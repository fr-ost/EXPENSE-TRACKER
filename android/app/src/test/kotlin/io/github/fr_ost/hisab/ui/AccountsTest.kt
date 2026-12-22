package io.github.fr_ost.hisab.ui

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.BalanceTotals
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.accounts.flow
import io.github.fr_ost.hisab.ui.accounts.moved
import io.github.fr_ost.hisab.ui.accounts.sinceOpening
import io.github.fr_ost.hisab.ui.accounts.typeOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Accounts: adding and changing them, what they hold, and correcting it. */
class AccountsTest : LedgerFormsTest() {
    private fun account(name: String): Account = saved.accounts.first { it.name == name }

    /** Pick the first day of last month in the calendar that is open. */
    private fun pickFirstOfLastMonth(): String {
        val month = Dates.shiftMonth(today.take(7), -1)
        tap("Change to previous month")
        tap("${Words.month(month).substringBefore(' ')} 1, ${month.take(4)}", exact = false)
        tap("Choose")
        return "$month-01"
    }

    // ---- New ones ------------------------------------------------------------------

    @Test
    fun anOpeningBalanceAndItsDateAreSavedExactly() {
        start(small, open = "accounts")
        tap("New account")
        type("Name", "  City   Bank 1234 ")
        type("Opening balance", "12345.67")
        press("Balance as of", exact = false)
        val first = pickFirstOfLastMonth()
        tap("Add account")
        val made = account("City Bank 1234")
        assertEquals(12_345_67L, made.openingBalance)
        assertEquals(first, made.openingDate)
        // Known for the start of that day only: nothing is said about now.
        assertTrue(saved.checkpoints.isEmpty())
        assertEquals(12_345_67L, holds(made.id))
        // Its page opens.
        assertTrue(shows("Current balance") && shows("৳12,345.67"))
    }

    @Test
    fun whatItHoldsNowIsKeptForThisMoment() {
        start(small, open = "accounts")
        tap("New account")
        type("Name", "Nagad")
        type("Opening balance", "500")
        tap("Add account")
        val made = account("Nagad")
        assertEquals(AccountType.MOBILE_WALLET, made.type)
        assertEquals(today, made.openingDate)
        assertEquals(500_00L, saved.checkpoints.single().balance)
        assertEquals(500_00L, holds(made.id))
        // What says no more than the opening balance isn't listed as a balance update.
        assertFalse(shows("Balance updates"))
        assertTrue(shows("No transactions yet"))
        // Added by mistake: everything of it goes, and so does its page.
        tap("Undo")
        rule.waitUntil(10_000) { shows("Your accounts") }
        assertEquals(listOf("Cash", "bKash"), saved.accounts.map { it.name })
        assertTrue(saved.checkpoints.isEmpty())
    }

    @Test
    fun aCardOwesMoneyFromTheStart() {
        start(small, open = "accounts")
        tap("New account")
        type("Name", "City Bank Visa card")
        assertTrue(shows("For a credit card, make it negative", exact = false))
        type("Opening balance", "2500.5")
        press("Make it negative")
        assertTrue(shows("−2,500.5"))
        tap("Add account")
        assertEquals(-2_500_50L, account("City Bank Visa card").openingBalance)
        assertEquals(-2_500_50L, holds(account("City Bank Visa card").id))
        assertTrue(shows("−৳2,500.50"))
    }

    @Test
    fun theColourFollowsTheTypeUntilOneIsPicked() {
        start(small, open = "accounts")
        tap("New account")
        find("Green").assertIsSelected()
        type("Name", "Rocket")
        find("Rose").assertIsSelected()
        press("Bank")
        find("Blue").assertIsSelected()
        press("Violet")
        rule.onNode(hasText("Card") and isSelectable()).performScrollTo().performClick()
        find("Violet").assertIsSelected()
        tap("Add account")
        assertEquals("violet", account("Rocket").color)
        assertEquals(AccountType.CARD, account("Rocket").type)

        back()
        tap("New account")
        type("Name", "Rocket two")
        tap("Add account")
        // Never picked: it stays the type's own, whatever that becomes.
        assertNull(account("Rocket two").color)
        assertNull(account("Rocket two").icon)
    }

    @Test
    fun aNameSaysWhatTypeItIs() {
        assertEquals(AccountType.MOBILE_WALLET, typeOf("bKash personal"))
        assertEquals(AccountType.BANK, typeOf("Dutch-Bangla Bank Savings Account 2"))
        assertEquals(AccountType.CARD, typeOf("City Bank card"))
        assertEquals(AccountType.CASH, typeOf("Cash wallet"))
        assertNull(typeOf("Tapan"))
        assertNull(typeOf(""))
    }

    @Test
    fun everyProblemIsSaidAtItsFieldAndGoesWithIt() {
        start(small, open = "accounts")
        tap("New account")
        type("Opening balance", "-")
        tap("Add account")
        assertTrue(shows("Give the account a name."))
        assertTrue(shows("Enter an amount, like 1200 or 1200.50."))
        type("Name", "cash")
        assertFalse(shows("Give the account a name."))
        assertTrue(shows("Enter an amount, like 1200 or 1200.50."))
        tap("Add account")
        assertTrue(shows("You already have an account called cash."))
        assertEquals(2, saved.accounts.size)
        // Still said after the phone is turned, and nothing typed is lost.
        recreate()
        assertTrue(shows("You already have an account called cash."))
        type("Name", "Cash at home")
        type("Opening balance", "80")
        tap("Add account")
        assertEquals(80_00L, account("Cash at home").openingBalance)
    }

    @Test
    fun whatWasFilledInSurvivesTurningThePhone() {
        start(small, open = "accounts")
        tap("New account")
        type("Name", "Savings at home")
        type("Opening balance", "1234.5")
        press("Violet")
        press("Currency", exact = false)
        tap("US dollar")
        recreate()
        find("Violet").assertIsSelected()
        assertTrue(shows("USD US dollar", exact = false))
        // Closing asks first.
        tap("Close")
        assertTrue(shows("Discard what you typed?"))
        tap("Keep editing")
        tap("Add account")
        val made = account("Savings at home")
        assertEquals(listOf("USD", 1_234_50L, "violet"), listOf(made.currency, made.openingBalance, made.color))
        // Without a rate it isn't in the total, and its page says so.
        assertTrue(shows("USD isn't counted in your totals yet", exact = false))
    }

    @Test
    fun aSecondTapAddsNothing() {
        start(small, open = "accounts")
        tap("New account")
        type("Name", "Nagad")
        rule.mainClock.autoAdvance = false
        find("Add account").performClick()
        find("Add account").performClick()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1, saved.accounts.count { it.name.startsWith("Nagad") })
        assertEquals(1, saved.checkpoints.size)
    }

    @Test
    fun anAccountMadeForAnotherSheetIsHandedOver() {
        host(small, Screen.Accounts, Sheet.NewAccount("City Bank 1234", AccountType.BANK, opening = 12_345_67, openingDate = today, resultKey = "asked"))
        assertTrue(shows("Filled in from the message", exact = false))
        tap("Add account")
        val made = account("City Bank 1234")
        assertEquals(made.id, nav.results["asked"])
        assertEquals(Screen.Accounts, nav.place.screen)
        assertTrue(nav.sheets.isEmpty())
        // Just before the message, not now: the message itself still counts.
        assertEquals(12_345_67L, made.openingBalance)
        assertTrue(saved.checkpoints.isEmpty())
    }

    @Test
    fun theFirstAccountStartsFromAUsualOne() {
        start(LedgerData(categories = categories), open = "accounts")
        assertTrue(shows("Add your first account"))
        tap("bKash")
        type("Opening balance", "3000")
        tap("Add account")
        assertEquals(AccountType.MOBILE_WALLET, account("bKash").type)
        assertEquals(3_000_00L, holds(account("bKash").id))
        back()
        assertTrue(shows("Your accounts"))
        assertTrue(shows("Across 1 account"))
    }

    // ---- Changing them ---------------------------------------------------------------

    @Test
    fun theCurrencyIsFixedOnceSomethingIsRecorded() {
        start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)))), open = "accounts")
        tap("Cash")
        tap("Edit account")
        assertTrue(shows("Fixed, because there are amounts in BDT on this account."))
        tap("Close")
        back()
        // Nothing on this one yet.
        tap("bKash")
        tap("Edit account")
        press("Currency", exact = false)
        tap("Euro")
        type("Opening balance", "75.25")
        tap("Save changes")
        assertEquals("EUR", account("bKash").currency)
        assertEquals(75_25L, holds("bkash"))
        assertTrue(shows("€75.25"))
    }

    @Test
    fun aNewAccountCanStillBePutRight() {
        start(small, open = "accounts")
        tap("New account")
        type("Name", "Nagad")
        type("Opening balance", "500")
        tap("Add account")
        tap("Edit account")
        // The amount given with it follows; it isn't something that was recorded.
        assertFalse(shows("Fixed, because", exact = false))
        type("Opening balance", "650")
        tap("Save changes")
        assertEquals(650_00L, holds(account("Nagad").id))
        assertEquals(650_00L, saved.checkpoints.single().balance)
        tap("Edit account")
        press("Balance as of", exact = false)
        pickFirstOfLastMonth()
        tap("Save changes")
        assertTrue(saved.checkpoints.isEmpty())
        assertEquals(650_00L, holds(account("Nagad").id))
    }

    @Test
    fun aUsedAccountIsMadeInactiveInsteadOfDeleted() {
        start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)))), open = "accounts")
        assertTrue(shows("৳5,900"))
        tap("Cash")
        tap("Edit account")
        type("Name", "Old cash")
        tap("Delete account")
        assertTrue(shows("Cash can't be deleted"))
        assertTrue(shows("It has 1 transaction.", exact = false))
        tap("Make inactive")
        // What else was changed is saved with it.
        assertFalse(account("Old cash").isActive)
        assertTrue(shows("This account is inactive.", exact = false))
        assertFalse(shows("Transaction", exact = true))
        back()
        // Folded away, but it still counts.
        assertTrue(shows("৳5,900"))
        assertFalse(shows("Old cash", exact = true))
        tap("Inactive (1)")
        tap("Old cash")
        tap("Make it active")
        assertTrue(account("Old cash").isActive)
    }

    @Test
    fun anUnusedAccountIsDeletedAfterAskingAndComesBack() {
        start(small, open = "accounts")
        tap("bKash")
        tap("Edit account")
        tap("Delete account")
        assertTrue(shows("Delete bKash?"))
        tap("Cancel")
        assertEquals(2, saved.accounts.size)
        tap("Delete account")
        tap("Delete")
        assertEquals(listOf("Cash"), saved.accounts.map { it.name })
        assertTrue(shows("Your accounts") || shows("Total balance"))
        tap("Undo")
        assertEquals(5_000_00L, holds("bkash"))
    }

    @Test
    fun thePageOfAnAccountThatIsGoneGoesBack() {
        start(small, open = "accounts")
        tap("bKash")
        assertTrue(shows("Current balance"))
        app.repository.edit { data -> data.live().accounts.filter { it.id == "bkash" }.map { it.copy(deleted = true) } }
        rule.waitUntil(10_000) { !shows("Current balance") }
        assertTrue(shows("Total balance"))
    }

    @Test
    fun accountsMoveInTheirOrder() {
        val third = Account("nagad", "Nagad", AccountType.MOBILE_WALLET, "BDT", 0, daysAgo(3), sortOrder = 20, createdAt = 9)
        start(small.copy(accounts = small.accounts + third), open = "accounts")
        fun order() = book.activeAccounts.map { it.name }
        assertEquals(listOf("Cash", "bKash", "Nagad"), order())
        tap("Reorder")
        tap("Move Nagad up")
        assertEquals(listOf("Cash", "Nagad", "bKash"), order())
        tap("Move Cash down")
        assertEquals(listOf("Nagad", "Cash", "bKash"), order())
        assertTrue(shows("Cash is now 2 of 3"))
        tap("Done")
        assertFalse(shows("Move Cash down"))
        // The ends stay where they are.
        assertTrue(moved(listOf("a", "b"), "a", -1, { it }, { 0 }, { it, _ -> it }).isEmpty())
    }

    // ---- What they hold ----------------------------------------------------------------

    @Test
    fun theTotalCountsInactiveAccountsAndSaysWhatIsMissing() {
        val euros = Account("eur", "Euro notes", AccountType.CASH, "EUR", 250_00, daysAgo(9), sortOrder = 50, createdAt = 8)
        start(small.copy(accounts = small.accounts + euros + bkash.copy(id = "old", name = "Old wallet", openingBalance = 40_00, isActive = false, createdAt = 9)), open = "accounts")
        val totals = BalanceTotals.of(book.summaries, book.fx)
        assertEquals(6_040_00L, totals.total)
        assertTrue(shows("৳6,040"))
        assertTrue(shows("Across 4 accounts (1 inactive)"))
        assertTrue(shows("€250 in EUR (not counted)", exact = false))
        tap("Add EUR rate")
        type("1 EUR is worth", "133.5")
        tap("Save rate")
        // 250 × 133.5 = 33,375.
        assertTrue(shows("৳39,415"))
        assertTrue(shows("€1 = ৳133.5", exact = false))
    }

    @Test
    fun aTransferBetweenCurrenciesIsSeenFromBothSides() {
        val changed = Transaction("t", EntryType.TRANSFER, 100_00, daysAgo(1), accountId = "usd", toAccountId = "cash", toAmount = 12_250_00, description = "Changed", createdAt = 50)
        start(small.copy(accounts = small.accounts + dollars, transactions = listOf(changed)), open = "accounts")
        tap("Cash")
        reach("History")
        reach("Changed")
        assertTrue(shows("+৳12,250", exact = true))
        assertFalse(shows("100", exact = true))
        back()
        reach("Dollars")
        tap("Dollars")
        reach("Changed")
        assertTrue(shows("−$100", exact = true))
        assertEquals(400_00L, holds("usd"))
        assertEquals(13_250_00L, holds("cash"))
        // Worth in taka at that conversion's rate.
        reach("Current balance")
        assertTrue(shows("About ৳49,000"))
    }

    @Test
    fun whatIsScheduledIsSaidApart() {
        host(small.copy(transactions = listOf(spent("a", 200_00, Dates.addDays(today, 3)), spent("b", 50_00, today))), Screen.Account("cash"))
        assertTrue(shows("৳950"))
        tap("−৳200 scheduled after today")
        assertEquals(Screen.Activity(EntryFilter(accountId = "cash", from = Dates.addDays(today, 1))), nav.place.screen)
    }

    @Test
    fun aLongHistoryIsNeverCutSilently() {
        val many = (1..45).map { spent("$it", 1_00, daysAgo((it / 2).toLong())) }
        host(small.copy(transactions = many), Screen.Account("cash"))
        reach("View all 45 transactions")
        tap("View all 45 transactions")
        assertEquals(Screen.Activity(EntryFilter(accountId = "cash")), nav.place.screen)
    }

    @Test
    fun moneyInAndOutAddsUpToTheBalance() {
        val start = Dates.monthStart(today.take(7))
        val before = Dates.addDays(start, -1)
        val data = small.copy(
            transactions = listOf(
                spent("a", 100_00, before),
                spent("b", 30_00, start),
                Transaction("c", EntryType.INCOME, 700_00, start, accountId = "cash", categoryId = category("Salary").id, createdAt = 60),
                Transaction("d", EntryType.TRANSFER, 50_00, start, accountId = "cash", toAccountId = "bkash", createdAt = 61),
            ),
            checkpoints = listOf(Checkpoint("cp", "cash", start, balance = 1_500_00, createdAt = 90)),
        )
        val flow = Ledger(data).flow("cash", start, today)
        assertEquals(900_00L, flow.start)
        assertEquals(700_00L, flow.inflow)
        assertEquals(80_00L, flow.outflow)
        // 900 + 700 − 80 = 1,520 was recorded, 1,500 was counted.
        assertEquals(-20_00L, flow.updates)
        assertEquals(1_500_00L, flow.end)
        start(data, open = "accounts")
        tap("Cash")
        reach("Money in and out")
        reach("Now", exact = true)
        assertTrue(shows("+৳700") && shows("−৳80") && shows("−৳20"))
    }

    @Test
    fun moneyInAndOutAddsUpForEveryAccountOfAYear() {
        val demo = Demo.ledger(today, 1)
        val shown = Book(demo, today)
        // Also with something recorded from before the account was opened.
        val early = Transaction("early", EntryType.EXPENSE, 75_00, Dates.addDays(demo.accounts.first().openingDate, -5), accountId = demo.accounts.first().id, categoryId = demo.categories.first().id, createdAt = 1)
        listOf(shown, Book(demo.copy(transactions = demo.transactions + early), today)).forEach { book ->
            book.summaries.forEach { summary ->
                val account = summary.account
                listOf(summary.sinceOpening(), book.ledger.flow(account.id, Dates.monthStart(book.month), today)).forEach { flow ->
                    assertEquals(account.name, summary.balance, flow.end)
                    assertEquals(account.name, flow.end, flow.start + flow.inflow - flow.outflow + flow.updates)
                    assertTrue(account.name, flow.inflow >= 0 && flow.outflow >= 0)
                }
            }
        }
    }

    // ---- Correcting a balance -------------------------------------------------------------

    @Test
    fun aCorrectionSetsTheBalanceAndCountsNowhere() {
        start(small, open = "accounts")
        tap("Cash")
        tap("Update balance")
        assertTrue(shows("In Hisab now") && shows("৳1,000"))
        type("What it holds, ৳", "1700.25")
        assertTrue(shows("+৳700.25"))
        tap("Update balance · ৳1,700.25")
        assertEquals(1_700_25L, holds("cash"))
        assertTrue(saved.transactions.isEmpty())
        assertEquals(1_700_25L, saved.checkpoints.single().balance)
        assertTrue(shows("Cash balance updated") && shows("Corrected by +৳700.25."))
        tap("Undo")
        assertEquals(1_000_00L, holds("cash"))
        assertTrue(saved.checkpoints.isEmpty())
    }

    @Test
    fun aDifferenceCanBecomeSpendingOfItsOwn() {
        start(small, open = "accounts")
        tap("Cash")
        tap("Update balance")
        type("What it holds, ৳", "640")
        press("Unrecorded spending")
        tap("Update balance · ৳640")
        assertTrue(shows("Choose a category."))
        assertTrue(saved.checkpoints.isEmpty())
        press("Choose a category")
        tap("Food")
        assertFalse(shows("Choose a category."))
        press("Family")
        recreate()
        tap("Update balance · ৳640")
        val entry = saved.transactions.single()
        assertEquals(360_00L, entry.amount)
        assertEquals(listOf(EntryType.EXPENSE, category("Food").id, ExpenseScope.FAMILY, "Unrecorded spending", today), listOf(entry.type, entry.categoryId, entry.scope, entry.description, entry.date))
        assertEquals(640_00L, holds("cash"))
        // The entry explains it all: nothing is left to correct.
        assertEquals(0L, book.ledger.balanceUpdates("cash").single().correction)
        tap("Undo")
        assertTrue(saved.transactions.isEmpty() && saved.checkpoints.isEmpty())
    }

    @Test
    fun aBalanceBelowZeroCanBeTyped() {
        start(small.copy(accounts = listOf(cash, bkash.copy(id = "card", name = "Visa", type = AccountType.CARD, openingBalance = -800_00))), open = "accounts")
        tap("Visa")
        tap("Update balance")
        // A card that owes starts with the minus already there: only the figures are typed.
        assertTrue(shows("Make it positive"))
        field("What it holds, ৳").performClick()
        field("What it holds, ৳").performTextInput("1234.5")
        assertTrue(shows("−৳434.50"))
        tap("Make it positive")
        assertTrue(shows("+৳2,034.50"))
        tap("Make it negative")
        press("Update balance ·", exact = false)
        assertEquals(-1_234_50L, holds("card"))
    }

    @Test
    fun aDayAheadIsNotOnOfferForABalance() {
        host(small, Screen.Account("cash"), Sheet.UpdateBalance("cash"))
        press("As of", exact = false)
        find("Today, ", exact = false).assertIsEnabled()
        val tomorrow = LocalDate.parse(Dates.addDays(today, 1))
        if (tomorrow.dayOfMonth == 1) tap("Change to next month")
        find(tomorrow.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US))).assertIsNotEnabled()
        find("Choose").assertIsEnabled()
        shoot("calendar-until-today")
    }

    @Test
    fun aSecondTapCorrectsNothingTwice() {
        host(small, Screen.Account("cash"), Sheet.UpdateBalance("cash"))
        type("What it holds, ৳", "640")
        press("Unrecorded spending")
        press("Choose a category")
        tap("Food")
        rule.mainClock.autoAdvance = false
        find("Update balance · ৳640").performClick()
        find("Update balance · ৳640").performClick()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1, saved.checkpoints.size)
        assertEquals(1, saved.transactions.size)
        assertEquals(640_00L, holds("cash"))
    }

    @Test
    fun nothingIsGivenAwayWhileAmountsAreHidden() {
        val known = Checkpoint("cp", "cash", daysAgo(1), time = "18:30", balance = 900_00, createdAt = 90)
        host(small.copy(transactions = listOf(spent("a", 200_00, daysAgo(2)), spent("b", 40_00, Dates.addDays(today, 4))), checkpoints = listOf(known)), Screen.Accounts)
        app.preferences.hideAmounts.value = true
        rule.waitForIdle()
        fun look(page: String) = assertEquals(page, emptyList<String>(), rule.onAllNodes(SemanticsMatcher("anything") { true }).fetchSemanticsNodes().flatMap { it.words() }.filter { AMOUNT.containsMatchIn(it) })
        look("accounts")
        nav.open(Screen.Account("cash"))
        rule.waitForIdle()
        look("account")
        listOf("Money in and out", "Balance updates", "History").forEach { reach(it); look(it) }
        tap("Remove the balance update", exact = false)
        look("asking")
        tap("Cancel")
        nav.open(Sheet.UpdateBalance("cash"))
        rule.waitForIdle()
        look("balance")
    }

    private fun SemanticsNode.words(): List<String> =
        config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } + config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }

    @Test
    fun aLaterKnownBalanceIsSaidAndStays() {
        val known = Checkpoint("cp", "cash", daysAgo(1), time = "18:30", balance = 900_00, createdAt = 90)
        // Known since before the day that is picked below.
        val old = cash.copy(openingDate = daysAgo(90))
        start(small.copy(accounts = listOf(old, bkash), checkpoints = listOf(known)), open = "accounts")
        tap("Cash")
        tap("Update balance")
        type("What it holds, ৳", "300")
        press("As of", exact = false)
        val first = pickFirstOfLastMonth()
        assertTrue(shows("is already known, so the balance from then on stays as it is.", exact = false))
        assertTrue(shows("In Hisab by the end of that day"))
        press("Update balance ·", exact = false)
        assertEquals(900_00L, holds("cash"))
        assertEquals(300_00L, book.ledger.balance("cash", first))
    }

    @Test
    fun aBalanceKnownFromLaterThatDayCorrectsOnlyWhatCameBeforeIt() {
        val yesterday = LocalDate.parse(daysAgo(1))
        val known = Checkpoint("cp", "cash", daysAgo(1), time = "23:59", balance = 900_00, createdAt = 90)
        host(small.copy(checkpoints = listOf(known)), Screen.Account("cash"), Sheet.UpdateBalance("cash"))
        type("What it holds, ৳", "300")
        press("As of", exact = false)
        if (yesterday.dayOfMonth == yesterday.lengthOfMonth()) tap("Change to previous month")
        tap(yesterday.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US)))
        tap("Choose")
        press("Time,", exact = false)
        tap("Choose")
        assertTrue(shows("In Hisab then"))
        // The rest of that same day is corrected too: not "the days before it".
        assertTrue(shows("A balance for ${Words.medium(daysAgo(1))} is already known, so the balance from then on stays as it is. This only corrects what came before it."))
        press("Update balance ·", exact = false)
        assertEquals(900_00L, holds("cash"))
    }

    @Test
    fun aBalanceFromBeforeTheOpeningOneIsHistory() {
        val early = Checkpoint("cp", "cash", Dates.addDays(cash.openingDate, -20), balance = 200_00, createdAt = 90)
        host(small.copy(transactions = listOf(spent("a", 60_00, Dates.addDays(cash.openingDate, -10))), checkpoints = listOf(early)), Screen.Account("cash"))
        assertTrue(shows("৳1,000"))
        assertFalse(shows("Balance checked"))
        // The line starts there, and the entry before the opening balance changes nothing after it.
        val began = if (early.date.take(4) == today.take(4)) Words.short(early.date) else Words.medium(early.date)
        assertTrue(shows("৳200 on $began, ৳1,000 today, lowest ৳140, highest ৳1,000"))
        reach("Earliest balance")
        tap("Remove the balance update", exact = false)
        assertTrue(shows("A later balance is known, so the account still holds ৳1,000 now."))
        tap("Remove")
        assertEquals(1_000_00L, holds("cash"))
    }

    @Test
    fun aBalanceUpdateIsRemovedOnlyAfterAskingAndComesBack() {
        val known = Checkpoint("cp", "cash", daysAgo(1), time = "18:30", balance = 900_00, note = "Counted", createdAt = 90)
        start(small.copy(checkpoints = listOf(known)), open = "accounts")
        tap("Cash")
        reach("Balance updates")
        reach("Remove the balance update", exact = false)
        assertTrue(shows("−৳100") && shows("was ৳1,000"))
        tap("Remove the balance update", exact = false)
        assertTrue(shows("Remove this balance update?"))
        assertTrue(shows("৳1,000 now instead of ৳900.", exact = false))
        assertEquals(900_00L, holds("cash"))
        tap("Remove")
        assertEquals(1_000_00L, holds("cash"))
        tap("Undo")
        assertEquals(900_00L, holds("cash"))
    }

    private companion object {
        /** A figure of money: "৳1,000", "$20". */
        val AMOUNT = Regex("[৳$€] ?[\\d]")
    }
}
