package io.github.fr_ost.hisab.ui.activity

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.ui.ScreenTest
import io.github.fr_ost.hisab.ui.entry.entryLedger
import io.github.fr_ost.hisab.ui.entry.isField
import io.github.fr_ost.hisab.ui.entry.recorded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Several transactions chosen in the list and changed together. */
class SeveralTest : ScreenTest() {
    private val today = Dates.today()

    private val ledger = entryLedger(
        recorded("lunch", amount = 350_00, daysAgo = 0, words = "Lunch with Rafi", time = "13:10"),
        recorded("bazaar", amount = 1_250_50, daysAgo = 0, account = "bank", words = "Weekly bazaar", sms = "sms:x:0", time = "09:00"),
        recorded("pay", EntryType.INCOME, 50_000_00, 1, "bank", "salary", words = "Monthly pay"),
        recorded("atm", EntryType.TRANSFER, 5_000_00, 2, "bank", to = "cash", words = "From the ATM"),
        recorded("home", EntryType.TRANSFER, 2_000_00, 3, "bank", "rent", ExpenseScope.FAMILY, to = "cash", counted = true, words = "Sent home"),
    ).let { it.copy(checkpoints = listOf(Checkpoint("told", "bank", today, "09:00", balance = 121_749_50, source = CheckpointSource.SMS, smsKey = "sms:x:b", messageDate = today, messageTime = "09:00", createdAt = 9))) }

    private fun open(ledger: LedgerData = this.ledger, size: String = "w392dp-h1800dp") {
        start(ledger, size = size)
        tap("Activity")
        waitFor("Transactions")
    }

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    private fun live(id: String): Transaction? = app.repository.data.value!!.live().transactions.firstOrNull { it.id == id }

    private fun row(words: String) = find(words, exact = false)

    private fun ticked(words: String): Boolean = row(words).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On

    @Test
    fun oneCategoryForThoseItIsMeantFor() {
        open()
        tap("Select")
        assertTrue(shows("Tap the ones to change"))
        listOf("Category", "Spent for", "Delete").forEach { find(it).assertIsNotEnabled() }
        for (words in listOf("Lunch with Rafi", "Weekly bazaar", "Monthly pay")) tap(words, exact = false)
        assertTrue(shows("3 selected"))
        assertTrue("50,000 less 350 and 1,250.50", shows("Total +৳48,399.50"))
        assertTrue(ticked("Weekly bazaar") && !ticked("From the ATM"))
        shoot("several")
        tap("Category")
        assertTrue("both what came in and what was spent can have one", shows("Salary") && shows("For what came in") && shows("For spending"))
        shoot("several-category")
        tap("House rent")
        waitFor("Changed 2 transactions")
        assertTrue(shows("Category: House rent. The one that isn't spending stays as it was."))
        assertEquals(listOf("rent", "rent", "salary"), listOf("lunch", "bazaar", "pay").map { live(it)!!.categoryId })
        assertEquals("who rent is usually for comes with it", ExpenseScope.FAMILY, live("lunch")!!.scope)
        assertTrue("and nobody sees that change here: it is said", shows("2 are for Family now."))
        shoot("several-changed")
        assertFalse("done with choosing", shows("selected") || shows("Stop selecting"))

        tap("Undo")
        waitFor("Undone")
        assertEquals(listOf("food", "food"), listOf("lunch", "bazaar").map { live(it)!!.categoryId })
        assertEquals(ExpenseScope.PERSONAL, live("lunch")!!.scope)
    }

    @Test
    fun aLongPressBeginsAndBackEnds() {
        open()
        row("Lunch with Rafi").performTouchInput { longClick() }
        rule.waitForIdle()
        assertTrue(shows("1 selected"))
        assertTrue(ticked("Lunch with Rafi"))
        tap("Sent home", exact = false)
        assertTrue(shows("2 selected"))
        recreate()
        waitFor("2 selected")
        assertTrue("also after the phone was turned", ticked("Sent home"))
        tap("Lunch with Rafi", exact = false)
        assertTrue(shows("1 selected"))
        tap("Spent for")
        tap("Personal")
        waitFor("Changed 1 transaction")
        assertEquals(ExpenseScope.PERSONAL, live("home")!!.scope)

        row("Lunch with Rafi").performTouchInput { longClick() }
        rule.waitForIdle()
        assertTrue(shows("1 selected"))
        back()
        assertFalse(shows("1 selected"))
        assertTrue("still on this page", shows("Transactions", exact = true))
        assertNull(row("Lunch with Rafi").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState))
        tap("Lunch with Rafi", exact = false)
        assertTrue("a tap opens it again", shows("Edit transaction"))
    }

    @Test
    fun nothingOutOfSightIsChanged() {
        open()
        tap("Select")
        tap("Select all")
        assertTrue(shows("5 selected"))
        rule.onNode(isField("Search transactions")).performTextReplacement("a")
        rule.onNode(isField("Search transactions")).performTextReplacement("rafi")
        waitFor("1 transaction matches")
        assertTrue("only what the list shows counts", shows("1 selected"))
        tap("Delete")
        assertTrue(shows("Delete this transaction?"))
        rule.waitForIdle()
        find("Delete").performClickNow()
        waitFor("Deleted 1 transaction")
        assertNull(live("lunch"))
        assertEquals(4, app.repository.data.value!!.live().transactions.size)
    }

    @Test
    fun deletedTogetherAndBroughtBackTogether() {
        open()
        tap("Select")
        tap("Select all")
        assertTrue(shows("Select none"))
        tap("Select none")
        assertTrue(shows("Tap the ones to change"))
        tap("Weekly bazaar", exact = false)
        tap("Monthly pay", exact = false)
        find("Spent for").assertIsEnabled()
        tap("Delete")
        assertTrue(shows("Delete 2 transactions?"))
        assertTrue("its message reported a balance", shows("The balances reported by their SMS go with them."))
        find("Delete").performClickNow()
        waitFor("Deleted 2 transactions")
        assertNull(live("bazaar"))
        assertNull(live("pay"))
        assertTrue(app.repository.data.value!!.live().checkpoints.isEmpty())
        tap("Undo")
        waitFor("Undone")
        assertEquals(5, app.repository.data.value!!.live().transactions.size)
        assertEquals(listOf("told"), app.repository.data.value!!.live().checkpoints.map { it.id })
    }

    @Test
    fun saysWhenThereIsNothingToChange() {
        open()
        tap("Select")
        tap("Lunch with Rafi", exact = false)
        tap("Category")
        tap("Food")
        waitFor("Nothing changed")
        assertTrue(shows("They are in Food already."))
        tap("Select")
        tap("From the ATM", exact = false)
        find("Category").assertIsNotEnabled()
        find("Spent for").assertIsNotEnabled()
        find("Delete").assertIsEnabled()
    }

    @Test
    fun aYearOfThemAtOnce() {
        val demo = Demo.ledger(today, System.currentTimeMillis())
        open(demo, size = "w360dp-h640dp")
        shoot("activity-small")
        tap("Select")
        tap("Select all")
        val all = demo.transactions.size
        waitFor("$all selected")
        shoot("several-small")
        tap("Spent for")
        tap("Family")
        waitFor("Changed ")
        rule.waitUntil(20_000) { app.repository.data.value!!.live().transactions.filter { it.type == EntryType.EXPENSE }.all { it.scope == ExpenseScope.FAMILY } }
        tap("Undo")
        waitFor("Undone")
        assertEquals(demo.transactions.associate { it.id to it.scope }, app.repository.data.value!!.live().transactions.associate { it.id to it.scope })
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performClickNow() {
        performTouchInput { down(center); up() }
        rule.waitForIdle()
    }
}
