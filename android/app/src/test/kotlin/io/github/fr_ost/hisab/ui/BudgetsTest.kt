package io.github.fr_ost.hisab.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.ExpenseScope.FAMILY
import io.github.fr_ost.hisab.core.ExpenseScope.PERSONAL
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.budgets.BudgetSheet
import io.github.fr_ost.hisab.ui.budgets.BudgetsScreen
import io.github.fr_ost.hisab.ui.budgets.perDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Budgets: how they stand, and setting, changing and stopping one. */
class BudgetsTest : ScreenTest() {
    private val today = Dates.today()
    private val month = Dates.monthOf(today)
    private fun earlier(months: Long) = Dates.shiftMonth(month, -months)
    private fun later(months: Long) = Dates.shiftMonth(month, months)

    private fun ledger() = SmallLedger(today).account("cash", 1_00_000, name = "Cash")

    private fun open(ledger: SmallLedger, size: String = "w392dp-h1800dp") = open(ledger.data(), size)

    private fun open(ledger: LedgerData, size: String) {
        start(ledger, size, open = "budgets")
        rule.waitUntil(10_000) { shows("A monthly limit for Personal and for Family spending.") }
    }

    private fun assertShows(vararg texts: String) = texts.forEach { assertTrue("\"$it\" shows", shows(it)) }

    private fun budgets() = app.repository.data.value!!.live().budgets.associate { (it.scope to it.effectiveFrom) to it.amount }

    private fun type(amount: String) {
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextClearance()
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput(amount)
        rule.waitForIdle()
    }

    @Test
    fun setOne() {
        open(ledger())
        assertShows("no budget yet", "A budget is the most you want to spend on yourself in a month.")
        rule.onAllNodes(hasText("Set a budget") and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
        assertShows("Personal budget", "Counts from ${Words.month(month)} on, until you change it.")
        assertFalse("nothing to stop yet", shows("Stop this budget"))

        tap("Set budget")
        assertShows("Enter a monthly amount.")
        assertEquals(emptyMap<Any, Long>(), budgets())
        type("0")
        assertFalse("the message goes once something is typed", shows("Enter a monthly amount."))
        tap("Set budget")
        assertShows("Enter an amount above 0.")

        type("18000.50")
        tap("Set budget · ৳18,000.50")
        assertEquals(mapOf((PERSONAL to Dates.monthStart(month)) to 18_000_50L), budgets())
        rule.waitUntil(10_000) { shows("0% used · ৳18,000.50 left") }
        assertShows("Personal: ৳18,000.50 a month", "From ${Words.month(month)} on", "Set this month")
        tap("Undo")
        rule.waitUntil(10_000) { budgets().isEmpty() }
    }

    /** Sideways the button is below the amount: what is wrong with it must not stay out of sight. */
    @Test
    fun whatIsWrongComesIntoSight() {
        val spent = (1L..3L).fold(ledger().budget(PERSONAL, 9_000, earlier(2))) { all, months -> all.spend(800, Dates.monthStart(earlier(months))) }
        start(spent.data(), "w640dp-h360dp", letters = 1.3f, open = "budgets")
        rule.waitUntil(10_000) { shows("A monthly limit for Personal and for Family spending.") }
        reach("Edit", exact = true)
        tap("Edit")
        type("")
        find("Save changes").performScrollTo()
        rule.waitForIdle()
        find("Monthly budget, ৳").assertIsNotDisplayed()
        tap("Save changes")
        find("Enter a monthly amount.").assertIsDisplayed()
    }

    @Test
    fun aChangeKeepsTheMonthsBefore() {
        open(ledger().budget(FAMILY, 50_000, earlier(4)))
        tap("Edit")
        assertShows("Family budget", "৳50,000 a month", "Since ${Words.month(earlier(4))}", "The months before keep ৳50,000.")
        type("55,000")
        tap("Save changes")
        assertEquals(mapOf((FAMILY to Dates.monthStart(earlier(4))) to 50_000_00L, (FAMILY to Dates.monthStart(month)) to 55_000_00L), budgets())
        assertEquals(50_000_00L, budget(earlier(1)))
        assertEquals(55_000_00L, budget(later(5)))
    }

    private fun budget(month: String): Long? = app.repository.book.value!!.let { it.analytics.budgets(month, it.fx).first { line -> line.scope == FAMILY }.budget }

    @Test
    fun oneIsPlannedForAMonthToCome() {
        open(ledger().budget(FAMILY, 50_000, earlier(4)).spend(700, today, scope = FAMILY))
        repeat(2) { tap("Next month", exact = false) }
        rule.waitUntil(10_000) { shows("${Words.month(later(2))} is still to come.") }
        tap("Edit")
        assertShows("In ${Words.month(later(2))}", "Counts from ${Words.month(later(2))} on, until you change it.")
        type("60000")
        tap("Save changes")
        assertEquals(50_000_00L, budget(later(1)))
        assertEquals(60_000_00L, budget(later(2)))

        // Changing this month's says what is planned after it.
        repeat(2) { tap("Previous month", exact = false) }
        rule.waitUntil(10_000) { shows("1% used · ৳49,300 left") }
        tap("Edit")
        assertShows("Counts from ${Words.month(month)} until ${Words.month(later(2))}, when it becomes ৳60,000. The months before keep ৳50,000.")
        tap("Stop this budget")
        assertShows("There is no limit for family spending from ${Words.month(month)} until ${Words.month(later(2))}, when it becomes ৳60,000. The months before keep theirs.")
    }

    /** A month that is over can be put right without touching the ones after it. */
    @Test
    fun anEarlierMonthIsPutRight() {
        open(ledger().budget(FAMILY, 50_000, earlier(2)).budget(FAMILY, 0, month))
        repeat(2) { tap("Previous month", exact = false) }
        rule.waitUntil(10_000) { shows("Set this month") }
        tap("Edit")
        assertShows("In ${Words.month(earlier(2))}", "Counts from ${Words.month(earlier(2))} until ${Words.month(month)}, when it stops.")
        type("52000")
        tap("Save changes")
        assertEquals(52_000_00L, budget(earlier(2)))
        assertEquals(52_000_00L, budget(earlier(1)))
        assertNull(budget(month))
        assertNull(budget(earlier(3)))
    }

    @Test
    fun aYearAheadIsTheLast() {
        open(ledger())
        repeat(12) { tap("Next month", exact = false) }
        assertShows(Words.month(later(12)), "Nothing later")
    }

    @Test
    fun stoppingAsksFirstAndCanBeTakenBack() {
        open(ledger().budget(PERSONAL, 9_000, earlier(2)))
        tap("Edit")
        tap("Stop this budget")
        assertShows("Stop the Personal budget?", "There is no limit for personal spending from ${Words.month(month)} on. The months before keep theirs.")
        tap("Keep it")
        assertEquals(1, budgets().size)
        assertShows("Save changes")

        tap("Stop this budget")
        tap("Stop budget")
        rule.waitUntil(10_000) { shows("Personal budget stopped") }
        assertEquals("the earlier one doesn't come back", 0L, budgets()[PERSONAL to Dates.monthStart(month)])
        rule.waitUntil(10_000) { shows("no budget yet") }
        tap("Previous month", exact = false)
        rule.waitUntil(10_000) { shows("0% used · ৳9,000 left") }
        tap("Undo")
        rule.waitUntil(10_000) { budgets().size == 1 }
    }

    @Test
    fun whatWasTypedStays() {
        open(ledger().budget(PERSONAL, 9_000))
        tap("Edit")
        type("12345")
        tap("Stop this budget")
        recreate()
        assertShows("Stop the Personal budget?")
        tap("Keep it")
        tap("Save changes")
        assertEquals(12_345_00L, budgets()[PERSONAL to Dates.monthStart(month)])
    }

    @Test
    fun theChosenMonthStays() {
        open(ledger().budget(PERSONAL, 9_000, earlier(3)))
        repeat(2) { tap("Previous month", exact = false) }
        rule.waitUntil(10_000) { shows("Nothing was spent on yourself in ${Words.month(earlier(2))}.") }
        recreate()
        rule.waitUntil(10_000) { shows("Nothing was spent on yourself in ${Words.month(earlier(2))}.") }
        assertShows(Words.month(earlier(2)))
    }

    @Test
    fun whatIsUsuallySpentCanBeTaken() {
        val ledger = (1L..4L).fold(ledger()) { all, months -> all.spend(1_000 * months, Dates.monthStart(earlier(months)), scope = FAMILY) }
        open(ledger)
        val nav = alone { BudgetSheet(FAMILY, month) {} }
        rule.waitUntil(10_000) { shows("The average of the last 3 full months.") }
        assertShows("৳2,000")
        tap("Usually spent in a month")
        tap("Set budget · ৳2,000")
        assertEquals(mapOf((FAMILY to Dates.monthStart(month)) to 2_000_00L), budgets())
        assertTrue(nav.atStart)
    }

    @Test
    fun howTheyStandInWords() {
        val ends = Dates.daysBetween(Dates.monthEnd(month), today) + 1
        open(ledger().budget(PERSONAL, 1_000).budget(FAMILY, 3_000, earlier(2)).spend(850, today).spend(3_900, today, "Housing", FAMILY))
        assertShows("Both together", "৳4,750 of ৳4,000", "Over by ৳750")
        assertShows("৳850 of ৳1,000", "85% used · ৳150 left", "Set this month", "৳3,900 of ৳3,000", "Over by ৳900", "Since ${Words.monthShort(earlier(2))}")
        // On the last day of a month there is nothing to spread.
        if (ends > 1) assertShows("${Money.format(perDay(150_00, ends.toInt()), "BDT")} a day for $ends days") else assertFalse(shows("a day for"))
    }

    @Test
    fun theLimitItself() {
        open(ledger().budget(PERSONAL, 500).spend(500, today))
        assertShows("Budget reached")
        assertFalse("one budget is no pair", shows("Both together"))
        assertFalse(shows("a day for"))
    }

    @Test
    fun whatHasNoRateIsSaidToBeLeftOut() {
        open(ledger().account("euros", 90, "EUR").budget(PERSONAL, 500).spend(9, today, account = "euros"))
        assertShows("0% used · ৳500 left", "€9 spent in ${Words.month(month)} isn't in these budgets")
        val nav = alone { BudgetsScreen(null) }
        tap("Add EUR rate")
        assertEquals(Sheet.EditRate("EUR"), nav.sheets.last().sheet)
    }

    @Test
    fun everyPartOpensItsTransactions() {
        open(ledger().budget(PERSONAL, 500).spend(40, today).spend(70, Dates.monthStart(earlier(1)), "Housing", FAMILY))
        val nav = alone { BudgetsScreen(null) }
        fun spending(month: String) = EntryFilter(kind = EntryKind.SPENDING).inMonth(month)
        tap("Food")
        assertEquals(Screen.Activity(spending(month).copy(scope = PERSONAL, categoryId = SmallLedger(today).category("Food"))), nav.place.screen)
        nav.back()
        tap("View personal spending")
        assertEquals(Screen.Activity(spending(month).copy(scope = PERSONAL)), nav.place.screen)
        nav.back()
        tap("Previous month", exact = false)
        rule.waitUntil(10_000) { shows("View family spending") }
        tap("View family spending")
        assertEquals(Screen.Activity(spending(earlier(1)).copy(scope = FAMILY)), nav.place.screen)
        tap("Set a budget")
        assertEquals("for the month that is shown", Sheet.EditBudget(FAMILY, earlier(1)), nav.sheets.last().sheet)
    }

    @Test
    fun opensOnTheMonthItIsAskedFor() {
        open(ledger().budget(PERSONAL, 500, earlier(5)))
        alone { BudgetsScreen(earlier(3)) }
        rule.waitUntil(10_000) { shows(Words.month(earlier(3))) }
        alone { BudgetsScreen("nonsense") }
        rule.waitUntil(10_000) { shows(Words.month(month)) }
        assertNull(app.repository.problem.value)
    }
}
