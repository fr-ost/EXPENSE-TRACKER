package io.github.fr_ost.hisab.ui.activity

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntrySort
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalIsRoot
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Navigator
import io.github.fr_ost.hisab.ui.ScreenTest
import io.github.fr_ost.hisab.ui.entry.entryLedger
import io.github.fr_ost.hisab.ui.entry.isField
import io.github.fr_ost.hisab.ui.entry.recorded
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list of transactions as a person uses it, against a small ledger added up by hand. */
class ActivityTest : ScreenTest() {
    private val today = Dates.today()

    private val ledger = entryLedger(
        recorded("lunch", amount = 350_00, daysAgo = 0, words = "Lunch with Rafi", time = "13:10"),
        recorded("bazaar", amount = 1_250_50, daysAgo = 0, account = "bank", scope = ExpenseScope.FAMILY, words = "Weekly bazaar", notes = "Fish and rice", sms = "sms:x:0", time = "09:00"),
        recorded("pay", EntryType.INCOME, 50_000_00, 1, "bank", "salary", words = "Monthly pay"),
        recorded("atm", EntryType.TRANSFER, 5_000_00, 2, "bank", to = "cash", words = "From the ATM"),
        recorded("home", EntryType.TRANSFER, 2_000_00, 3, "bank", "rent", ExpenseScope.FAMILY, to = "cash", counted = true, words = "Sent home"),
        recorded("abroad", amount = 20_00, daysAgo = 40, account = "dollars", words = "Hosting"),
    )

    /** The list of a ledger, on a phone tall enough to show all of it. */
    private fun open(ledger: LedgerData = this.ledger) {
        start(ledger, size = "w392dp-h1800dp")
        tap("Activity")
        waitFor("Transactions")
    }

    private fun press(text: String, exact: Boolean = true) {
        runCatching { find(text, exact).performScrollTo() }
        tap(text, exact)
    }

    private fun type(name: String, text: String) {
        val field = rule.onAllNodes(isField(name)).onLast()
        runCatching { field.performScrollTo() }
        field.performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun search(words: String) = type("Search transactions", words)

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    /** Which of the ledger's transactions are on the page. */
    private fun listed(): Set<String> = app.repository.book.value!!.entries.newest.filter { it.description.isNotEmpty() && shows(it.description) }.map { it.id }.toSet()

    private fun waitForOnly(vararg ids: String) {
        val wanted = ids.toSet()
        runCatching { rule.waitUntil(10_000) { listed() == wanted } }
        assertEquals(wanted, listed())
    }

    private fun scrolledTo(): Float = rule.onAllNodes(hasScrollToNodeAction()).onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    @Test
    fun goesByDayAndAddsUp() {
        open(ledger.copy(rates = listOf(Rate("rate", "BDT", "USD", "120"))))
        assertTrue(shows("6 transactions", exact = true))
        assertTrue(shows("Today", exact = true) && shows("Yesterday", exact = true))
        assertTrue(shows("Total −৳1,600.50"))
        assertTrue(shows("Total +৳50,000"))
        assertTrue("today's two, the one sent home, and 20 dollars at 120", shows("৳6,000.50"))
        assertTrue(shows("+৳43,999.50"))
        assertFalse(shows("no rate is set"))
        assertTrue(shows("−$20"))
    }

    @Test
    fun saysWhenACurrencyHasNoRate() {
        open()
        assertTrue(shows("Without amounts in USD: no rate is set."))
        assertTrue("everything but the dollars", shows("৳3,600.50"))
    }

    @Test
    fun findsByWordsAmountsAccountsAndNotes() {
        open()
        for ((words, found) in listOf(
            "rafi" to setOf("lunch"), "1,250.50" to setOf("bazaar"), "1250" to setOf("bazaar"), "৳350" to setOf("lunch"), "RICE" to setOf("bazaar"), "city" to setOf("bazaar", "pay", "atm", "home"),
            "house" to setOf("home"), "$20" to setOf("abroad"), "city sent" to setOf("home"), "৩৫০" to setOf("lunch"), "Tk 1,250.50" to setOf("bazaar"),
        )) {
            search(words)
            waitForOnly(*found.toTypedArray())
        }
        assertTrue("what is found is counted", shows("1 transaction matches"))
        tap("Clear the search")
        waitFor("6 transactions")
        search("nothing like it")
        waitFor("No matching transactions")
        tap("Clear filters")
        waitFor("6 transactions")
    }

    /** The filters opened before the search has run: it is part of them all the same. */
    @Test
    fun whatWasJustTypedIsSearchedToo() {
        open()
        search("city")
        tap("Filters")
        waitFor("Show 4 transactions")
        press("Show 4 transactions")
        waitForOnly("bazaar", "pay", "atm", "home")
    }

    @Test
    fun narrowsByKind() {
        open()
        press("Expenses")
        waitForOnly("lunch", "bazaar", "home", "abroad")
        assertTrue("Personal and Family add up to it", shows("৳3,250.50", exact = true) && shows("৳350", exact = true))
        press("Transfers")
        waitForOnly("atm", "home")
        press("Income")
        waitForOnly("pay")
        assertFalse("there are none", shows("Adjustments"))
        press("All")
        waitForOnly("lunch", "bazaar", "pay", "atm", "home", "abroad")
        // A figure opens what it is made of.
        press("Spending")
        waitForOnly("lunch", "bazaar", "home", "abroad")
        rule.onNode(hasText("Family") and hasText("৳3,250.50")).performClick()
        waitForOnly("bazaar", "home")
        assertTrue(shows("Remove filter: Family"))
        tap("Clear all")
        press("Transfers")
        waitForOnly("atm", "home")
        rule.onAllNodes(hasText("Counted as expense") and hasText("৳2,000")).onFirst().performClick()
        waitForOnly("home")
        assertTrue(shows("Remove filter: Counted as expense"))
    }

    @Test
    fun aTapPutsTheKeyboardAway() {
        open()
        search("city")
        waitForOnly("bazaar", "pay", "atm", "home")
        rule.onNode(isField("Search transactions")).assertIsFocused()
        press("Expenses")
        rule.onNode(isField("Search transactions")).assertIsNotFocused()
        waitForOnly("bazaar", "home")
    }

    @Test
    fun opensNothingFromAFigureOfNothing() {
        open(entryLedger(recorded("lunch", amount = 350_00, daysAgo = 0, words = "Lunch with Rafi")))
        rule.onNode(hasText("Spending") and hasText("৳350")).assertHasClickAction()
        rule.onNode(hasText("Income") and hasText("৳0")).assertHasNoClickAction()
    }

    @Test
    fun filtersByAccountAmountAndSms() {
        open()
        tap("Filters")
        waitFor("Filter transactions")
        press("Account, Any account")
        tap("City Bank")
        waitFor("Show 4 transactions")
        type("Amount from", "3000")
        type("To", "2,000")
        // Typed the wrong way round it still means from 2,000 to 3,000.
        waitFor("Show 1 transaction")
        assertTrue("nothing changes under the sheet yet", "lunch" in listed())
        press("Show 1 transaction")
        waitForOnly("home")
        assertTrue(shows("Remove filter: City Bank") && shows("Remove filter: ৳2,000 – ৳3,000"))

        tap("Remove filter: ৳2,000 – ৳3,000")
        waitForOnly("bazaar", "pay", "atm", "home")
        tap("Filters, 1 on")
        press("Only from SMS")
        waitFor("Show 1 transaction")
        press("Show 1 transaction")
        waitForOnly("bazaar")
        tap("Clear all")
        waitForOnly("lunch", "bazaar", "pay", "atm", "home", "abroad")
        assertTrue(shows("Filters", exact = true))
    }

    @Test
    fun filtersByDateCategoryAndPerson() {
        open()
        val month = Dates.monthOf(Dates.addDays(today, -40))
        openedOn(EntryFilter().inMonth(month))
        val inMonth = ledger.transactions.filter { Dates.monthOf(it.date) == month }.map { it.id }
        waitForOnly(*inMonth.toTypedArray())
        tap("Filters, 1 on")
        press("Any time")
        press("Category, Any category")
        tap("House rent")
        press("Family")
        waitFor("Show 1 transaction")
        press("Show 1 transaction")
        waitForOnly("home")
        assertTrue(shows("Remove filter: House rent") && shows("Remove filter: Family"))
    }

    @Test
    fun clearsEverythingOnTheSheet() {
        open()
        tap("Filters")
        press("From – to")
        press("Lowest amount")
        assertFalse(isChosen("Any time"))
        tap("Clear all")
        assertTrue(isChosen("Any time") && isChosen("Newest first"))
        assertFalse("nothing left to clear", shows("Clear all"))
    }

    private fun showsAnAmount() = rule.onAllNodes(SemanticsMatcher("has an amount in it") { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("৳[0-9]") in it.text } }).fetchSemanticsNodes().isNotEmpty()

    private fun isChosen(name: String) = rule.onAllNodes(hasText(name) and isSelected()).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun sortsByAmount() {
        open()
        tap("Filters")
        press("Highest amount")
        press("Show 6 transactions")
        waitFor("Remove filter: Highest amount")
        assertFalse("no days when it goes by amount", shows("Total +৳50,000"))
        val rows = listOf("Monthly pay", "From the ATM", "Sent home", "Weekly bazaar", "Lunch with Rafi").map { find(it, exact = false).fetchSemanticsNode().positionInRoot.y }
        assertEquals(rows.sorted(), rows)
        tap("Remove filter: Highest amount")
        waitFor("Total +৳50,000")
    }

    @Test
    fun putsWhatIsToComeOnTop() {
        val ahead = (1L..5L).map { recorded("next$it", amount = it * 100_00, daysAgo = -it, words = "Bill $it") }
        open(ledger.copy(transactions = ledger.transactions + ahead))
        assertTrue(shows("Upcoming", exact = true))
        assertTrue(shows("Total −৳1,500"))
        assertTrue("the soonest first", shows("Bill 1") && shows("Bill 3"))
        assertFalse("the rest is folded away", shows("Bill 4"))
        tap("Show all 5 upcoming")
        assertTrue(shows("Bill 5"))
        recreate()
        assertTrue("still unfolded", shows("Bill 5"))
        tap("Show fewer")
        assertFalse(shows("Bill 5"))
    }

    @Test
    fun goesToADate() {
        // Every third day has three transactions; five more are still to come, folded to three.
        val behind = (0L..75L step 3).flatMap { day -> (1..3).map { recorded("day$day no$it", amount = it * 100L, daysAgo = day, words = "Number $it, $day days ago") } }
        val ahead = (1L..5L).map { recorded("next$it", amount = 100, daysAgo = -it, words = "Bill $it") }
        start(entryLedger(*(behind + ahead).toTypedArray()))
        tap("Activity")
        waitFor("transactions")
        tap("Go to a date")
        tap("Change to previous month")
        val chosen = LocalDate.parse(today).minusMonths(1).withDayOfMonth(15)
        tap(chosen.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)), exact = false)
        tap("Choose")
        // That day, or the last one before it that has any, at the top of the list.
        val there = behind.map { it.date }.filter { it <= "$chosen" }.max()
        rule.waitUntil(20_000) { shows(dayName(there, today), exact = true) }
        val list = rule.onAllNodes(hasScrollToNodeAction()).onFirst().fetchSemanticsNode().boundsInRoot
        assertEquals(list.top, find(dayName(there, today)).fetchSemanticsNode().boundsInRoot.top, with(rule.density) { 7.dp.toPx() })
        recreate()
        rule.waitUntil(20_000) { shows(dayName(there, today), exact = true) }
    }

    @Test
    fun keepsItsSearchFiltersAndPlace() {
        start()
        tap("Activity")
        waitFor("transactions")
        press("Expenses")
        waitFor("transactions match")
        reach("That's all")
        val place = scrolledTo()
        assertTrue(place > 0)
        tap("Accounts")
        assertFalse(shows("That's all"))
        tap("Activity")
        rule.waitUntil(20_000) { shows("That's all") }
        assertEquals("where it was left", place, scrolledTo())
        recreate()
        rule.waitUntil(20_000) { shows("That's all") }
        assertEquals("after a rotation too", place, scrolledTo())
        // Its tab tapped again: to the top, where the tabs still say what is shown.
        tap("Activity")
        waitFor("transactions match")
        search("biryani")
        waitFor("Biryani")
        recreate()
        waitFor("Biryani")
        assertTrue(shows("transactions match"))
    }

    /** The page as a figure elsewhere opens it, on top of another one. */
    private fun openedOn(filter: EntryFilter) = activity { activity ->
        activity.setContent {
            val book by app.repository.book.collectAsState()
            HisabTheme(false) {
                CompositionLocalProvider(LocalApp provides app, LocalBook provides book!!, LocalNav provides Navigator(), LocalIsRoot provides false) { ActivityScreen(filter) }
            }
        }
    }

    @Test
    fun opensOnAFilter() {
        open()
        openedOn(EntryFilter(query = "a", kind = EntryKind.SPENDING, accountId = "bank", sort = EntrySort.OLDEST))
        waitForOnly("bazaar", "home")
        assertTrue(shows("Remove filter: City Bank") && shows("Remove filter: Oldest first"))
        assertEquals("a", rule.onNode(isField("Search transactions")).fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        assertTrue(shows("Back", exact = true))
    }

    @Test
    fun saysHowManyItTakesOut() {
        open()
        press("Transfers")
        waitForOnly("atm", "home")
        tap("Export")
        assertTrue(shows("Export matching transactions"))
        assertTrue(shows("2 transactions, oldest first"))
        assertTrue(shows("CSV") && shows("Excel"))
        assertFalse(shows("hidden"))
    }

    @Test
    fun saysThatAFileShowsHiddenAmounts() {
        app.preferences.hideAmounts.value = true
        open()
        tap("Export")
        shoot("export-hidden")
        assertTrue(shows("Your amounts are hidden on the screen, but a file shows them."))
    }

    @Test
    fun offersTheFirstStepWhenThereIsNothing() {
        open(entryLedger())
        assertTrue(shows("No transactions yet"))
        assertFalse("nothing to search yet", shows("Search transactions"))
        tap("Add your first transaction")
        assertTrue(shows("Paste it instead"))
    }

    @Test
    fun aLongLedgerIsListedToItsEnd() {
        val demo = Demo.ledger(today, System.currentTimeMillis())
        val years = (0 until 20_000).map { recorded("t$it", amount = 100L * (it + 1), daysAgo = (it / 40).toLong(), account = demo.accounts.first().id, category = null, scope = ExpenseScope.PERSONAL, words = "Number $it") }
        start(demo.copy(transactions = years, checkpoints = emptyList()))
        tap("Activity")
        waitFor("20,000 transactions")
        search("19999")
        waitFor("Number 19999")
        tap("Clear the search")
        waitFor("20,000 transactions")
        // What is above the list, 500 days and their transactions come before its end.
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(1 + 500 + 20_000)
        assertTrue(shows("That's all 20,000 transactions."))
        assertTrue("the first day there is", shows("Number 199"))
        tap("Accounts")
        tap("Activity")
        assertTrue("it is there again at once, where it was left", shows("That's all 20,000 transactions."))
        assertTrue(showsAnAmount())
        tap("Accounts")
        app.preferences.hideAmounts.value = true
        rule.waitUntil(20_000) { app.repository.book.value?.hidden == true }
        tap("Activity")
        assertFalse("hidden meanwhile, not even for a moment", showsAnAmount())
        rule.waitUntil(20_000) { shows("৳••••") }
        app.preferences.hideAmounts.value = false
    }
}
