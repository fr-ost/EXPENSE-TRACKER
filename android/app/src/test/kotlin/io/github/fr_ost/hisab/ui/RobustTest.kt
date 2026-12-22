package io.github.fr_ost.hisab.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.core.net.toUri
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Store
import java.io.File
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** What happens to a phone in a pocket: buttons pressed twice, the phone turned while a sheet closes, midnight in the middle of something, everything erased or replaced under what is open. */
class RobustTest : LedgerFormsTest() {
    @get:Rule val temporary = TemporaryFolder()

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    /** Two taps, the second one handled before the screen has drawn what the first one did: a slow phone, still saving, has both waiting. */
    private fun tapTwice(text: String) {
        val tap = find(text).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        activity {
            tap()
            tap()
        }
    }

    // ---- Twice ------------------------------------------------------------------------

    @Test
    fun aBudgetSavedWithTwoTapsIsTakenBackWithOne() {
        start(small, open = "budgets")
        waitFor("Set a budget")
        rule.onAllNodes(hasText("Set a budget") and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("9000")
        rule.waitForIdle()
        tapTwice("Set budget · ৳9,000")
        assertEquals(9_000_00L, saved.budgets.single().amount)
        tap("Undo")
        assertEquals(emptyList<Long>(), saved.budgets.map { it.amount })
    }

    @Test
    fun aBudgetStoppedWithTwoTapsIsTakenBackWithOne() {
        start(small.withRecords(Edits.setBudget(small, ExpenseScope.PERSONAL, Dates.monthOf(today), 9_000_00)), open = "budgets")
        tap("Edit")
        tap("Stop this budget")
        tapTwice("Stop budget")
        assertEquals(0L, saved.budgets.sumOf { it.amount })
        tap("Undo")
        assertEquals(9_000_00L, saved.budgets.single().amount)
    }

    @Test
    fun anotherMainCurrencyChosenWithTwoTapsIsTakenBackWithOne() {
        more(small, "Settings")
        tap("Main currency, BDT", exact = false)
        tap("US dollar", exact = false)
        tapTwice("Use USD from now on")
        assertEquals("USD", saved.settings.baseCurrency)
        tap("Undo")
        assertEquals("BDT", saved.settings.baseCurrency)
    }

    @Test
    fun anAccountDeletedWithTwoTapsCanStillComeBack() {
        start(small, open = "accounts")
        tap("bKash")
        tap("Edit account")
        tap("Delete account")
        tapTwice("Delete")
        assertEquals(listOf("Cash"), saved.accounts.map { it.name })
        assertTrue(shows("Undo"))
        tap("Undo")
        assertEquals(2, saved.accounts.size)
    }

    @Test
    fun aCategoryDeletedWithTwoTapsCanStillComeBack() {
        more(small, "Categories")
        reach("Transport")
        tap("Transport")
        tap("Delete category")
        tapTwice("Delete")
        assertFalse(saved.categories.any { it.name == "Transport" })
        assertTrue(shows("Undo"))
        tap("Undo")
        assertTrue(saved.categories.any { it.name == "Transport" })
    }

    @Test
    fun aTransactionDeletedWithTwoTapsCanStillComeBack() {
        start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)))), open = "activity")
        tap("Lunch a", exact = false)
        tap("Delete transaction")
        tapTwice("Delete")
        assertTrue(saved.transactions.isEmpty())
        tap("Undo")
        assertEquals(listOf("a"), saved.transactions.map { it.id })
    }

    @Test
    fun aBalanceUpdateRemovedWithTwoTapsCanStillComeBack() {
        val known = Checkpoint("cp", "cash", daysAgo(1), time = "18:30", balance = 900_00, note = "Counted", createdAt = 90)
        start(small.copy(checkpoints = listOf(known)), open = "accounts")
        tap("Cash")
        reach("Balance updates")
        reach("Remove the balance update", exact = false)
        tap("Remove the balance update", exact = false)
        tapTwice("Remove")
        assertTrue(saved.checkpoints.isEmpty())
        tap("Undo")
        assertEquals(900_00L, holds("cash"))
    }

    @Test
    fun anAccountMadeActiveWithTwoTapsIsTakenBackWithOne() {
        start(small.copy(accounts = listOf(cash, bkash.copy(isActive = false))), open = "accounts")
        tap("Inactive (1)")
        tap("bKash")
        tapTwice("Make it active")
        assertTrue(saved.accounts.all { it.isActive })
        tap("Undo")
        assertFalse(saved.accounts.first { it.id == "bkash" }.isActive)
    }

    // ---- Turned while it closes ----------------------------------------------------------

    /** Turned just as this button was tapped: what it saved is saved, and its sheet isn't there again with a button that does nothing. */
    private fun turnedWhileClosing(button: String, title: String) {
        rule.mainClock.autoAdvance = false
        find(button).performClick()
        rule.mainClock.advanceTimeByFrame()
        activity { it.recreate() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertFalse("The sheet is closed", shows(title))
    }

    @Test
    fun anAccountSheetStaysClosed() {
        start(small, open = "accounts")
        tap("Cash")
        tap("Edit account")
        type("Name", "Purse")
        turnedWhileClosing("Save changes", "Balance as of")
        assertEquals("Purse", saved.accounts.first { it.id == "cash" }.name)
    }

    @Test
    fun aBalanceSheetStaysClosed() {
        start(small, open = "accounts")
        tap("Cash")
        tap("Update balance")
        type("What it holds, ৳", "640")
        turnedWhileClosing("Update balance · ৳640", "Enter what's actually there.")
        assertEquals(640_00L, holds("cash"))
    }

    @Test
    fun aCategorySheetStaysClosed() {
        more(small, "Categories")
        reach("Transport")
        tap("Transport")
        type("Name", "Rickshaw")
        turnedWhileClosing("Save changes", "Edit category")
        assertTrue(saved.categories.any { it.name == "Rickshaw" })
    }

    @Test
    fun aRateSheetStaysClosed() {
        more(small.copy(accounts = small.accounts + dollars), "Exchange rates")
        tap("US dollar", exact = false)
        type("1 USD is worth", "121")
        turnedWhileClosing("Save rate", "1 USD is worth")
        assertEquals("121", saved.rates.single().rate)
    }

    // ---- Turned with a question open -----------------------------------------------------

    @Test
    fun whatHisabReadsIsStillSaidAfterTurningThePhone() {
        start(small, open = "sms")
        tap("Turn on automatic reading")
        assertTrue(shows("Read bank and wallet SMS?"))
        recreate()
        assertTrue(shows("Read bank and wallet SMS?"))
        tap("Agree")
        activity { assertTrue(Manifest.permission.READ_SMS in shadowOf(it).lastRequestedPermission.requestedPermissions) }
    }

    // ---- Changed under what is open -------------------------------------------------------

    /** What is recorded while a chart shows changes its figures, not whether it can be touched. */
    @Test
    fun aChartCanStillBeTouchedAfterAnEntry() {
        start(small.copy(transactions = listOf(spent("a", 900_00, daysAgo(2)))))
        fun touch() {
            waitFor("Report for ${Words.month(book.month)}")
            rule.onNode(hasContentDescription("Income and spending by month", substring = true)).performTouchInput { click(center) }
            rule.waitForIdle()
            assertFalse("The bars of another month were touched", shows("Report for ${Words.month(book.month)}"))
        }
        touch()
        // So little that the axis stays as it is.
        app.repository.edit { listOf(spent("b", 1_00, today)) }
        rule.waitUntil(20_000) { book.live.transactions.size == 2 }
        rule.waitForIdle()
        touch()
    }

    // ---- A phone in another language ------------------------------------------------------

    private fun language(tag: String, qualifiers: String, test: () -> Unit) {
        val usual = Locale.getDefault()
        try {
            RuntimeEnvironment.setQualifiers("+$qualifiers")
            Locale.setDefault(Locale.forLanguageTag(tag))
            test()
        } finally {
            Locale.setDefault(usual)
        }
    }

    /** Number keys type 0 to 9 on every phone, also where the calendar is written in other digits. */
    @Test
    fun aDateCanBeTypedOnAPhoneInBangla() = language("bn-BD", "bn-rBD") {
        start(small, open = "new")
        tap("Date", exact = false)
        val typing = app.resources.getIdentifier("m3c_date_picker_switch_to_input_mode", "string", app.packageName)
        rule.onNodeWithContentDescription(app.getString(typing)).performClick()
        rule.waitForIdle()
        shoot("robust-bangla-date")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("15082024")
        rule.waitForIdle()
        shoot("robust-bangla-date-typed")
        tap("Choose")
        assertTrue(shows("15 Aug 2024"))
    }

    /** Hisab's words and figures are English: turned around, "24 Sep" reads "Sep 24" and the minus stands behind the amount. */
    @Test
    fun theWordsRunLeftToRightOnAPhoneInArabic() = language("ar", "ar-ldrtl") {
        start(small.copy(transactions = listOf(spent("a", 9000_00, daysAgo(2)))), open = "accounts")
        shoot("robust-arabic")
        assertTrue(find("Overview").getBoundsInRoot().left < find("More").getBoundsInRoot().left)
        val lines = mutableListOf<TextLayoutResult>()
        find("−৳3,000", exact = false).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(lines)
        assertEquals(ResolvedTextDirection.Ltr, lines.first().getParagraphDirection(0))
    }

    // ---- Refused -------------------------------------------------------------------------

    /** The phone's storage takes nothing more, until `then` is done. */
    private fun withoutRoom(then: () -> Unit) {
        val file = app.getDatabasePath(Store.NAME)
        app.store.close()
        val aside = File(file.path + ".aside").also { assertTrue(file.renameTo(it)) }
        assertTrue(File(file, "in the way").mkdirs())
        try {
            then()
        } finally {
            assertTrue(file.deleteRecursively() && aside.renameTo(file))
        }
    }

    @Test
    fun aMainCurrencyThatCannotBeSavedSaysSo() {
        more(small.copy(accounts = emptyList()), "Settings")
        tap("Main currency, BDT", exact = false)
        tap("US dollar", exact = false)
        withoutRoom {
            tap("Use USD from now on")
            assertTrue(shows("Nothing was changed."))
        }
        assertEquals("BDT", saved.settings.baseCurrency)
    }

    /** What came due long ago was added; the phone is full when that is taken back. */
    @Test
    fun anUndoThatDidNotHappenIsNotSaidToHave() {
        val rent = Recurring(
            "rent", EntryType.EXPENSE, 100_00L, accountId = "cash", categoryId = category("Housing").id, scope = ExpenseScope.FAMILY,
            description = "Rent", frequency = Frequency.MONTHLY, startDate = daysAgo(200), nextOccurrence = daysAgo(200), createdAt = 1,
        )
        start(small.copy(recurring = listOf(rent)))
        app.repository.newDay()
        waitFor("Add them")
        tap("Add them")
        rule.waitUntil(20_000) { shows("Undo") }
        val added = saved.transactions.size
        assertTrue("$added added", added > 1)
        withoutRoom {
            tap("Undo")
            rule.waitUntil(20_000) { shows("Undone") || shows("Nothing was changed.") }
            assertFalse(shows("Undone"))
        }
        assertEquals(added, saved.transactions.size)
    }

    // ---- Erased, or replaced ---------------------------------------------------------------

    private fun erase() {
        reach("Erase everything…")
        tap("Erase everything…")
        field("Type DELETE to go on").performTextInput("DELETE")
        tap("Erase everything")
        rule.waitUntil(20_000) { app.repository.data.value!!.accounts.isEmpty() }
        rule.waitForIdle()
    }

    @Test
    fun aNameLeftOpenIsNotWrittenAfterErasing() {
        more(small, "Settings")
        field("Your name").performTextReplacement("Karim")
        erase()
        assertTrue("Hisab begins afresh", app.repository.data.value!!.isEmpty())
        shoot("robust-erased-name")
        assertTrue("The first start shows", shows("Look around with example data"))
    }

    @Test
    fun whatWasErasedDoesNotComeBackWithAnOldUndo() {
        start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)))), open = "activity")
        tap("Lunch a", exact = false)
        tap("Delete transaction")
        tap("Delete")
        assertTrue(shows("Undo"))
        runBlocking { app.startOver() }
        rule.waitUntil(20_000) { app.repository.book.value!!.all.isEmpty() }
        rule.waitForIdle()
        shoot("robust-erased-undo")
        val undo = shows("Undo")
        if (undo) tap("Undo")
        assertEquals("Nothing of before is back", 0, app.repository.data.value!!.transactions.size)
        assertFalse("An Undo of what is gone isn't offered", undo)
    }

    @Test
    fun anOldUndoChangesNothingInARestoredLedger() {
        val before = small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2))))
        start(before, open = "activity")
        val file = Backup.read(app.repository.backupText("test")) as Backup.Read.Ok
        tap("Lunch a", exact = false)
        tap("Delete transaction")
        tap("Delete")
        assertTrue(saved.transactions.isEmpty())
        runBlocking { app.backups.restore(file) }
        rule.waitForIdle()
        assertEquals(900_00L, holds("cash"))
        if (shows("Undo")) tap("Undo")
        assertEquals("The lunch is there once", 900_00L, holds("cash"))
    }

    // ---- Midnight ------------------------------------------------------------------------

    @Test
    fun aFileIsSavedAlthoughMidnightPassedAndTheWindowIsAnotherOne() {
        val usual = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT+12"))
            start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)))), open = "reports")
            waitFor("Export")
            tap("Export")
            // The last of the three: the transactions as a table.
            rule.onAllNodes(hasText("Save") and hasClickAction()).onLast().performClick()
            rule.waitForIdle()
            var request = 0
            activity { request = shadowOf(it).nextStartedActivityForResult.requestCode }
            val file = File(temporary.root, "saved.csv").apply { writeText("") }
            // Midnight passes while Android asks where to, and Hisab's window is made anew behind it.
            TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT-14"))
            app.repository.newDay()
            rule.waitUntil(20_000) { app.repository.book.value!!.today == Dates.today() }
            recreate()
            activity { it.activityResultRegistry.dispatchResult(request, Activity.RESULT_OK, Intent().setData(file.toUri())) }
            waitFor("Saved hisab-transactions")
            assertTrue(file.readText().contains("Lunch a"))
        } finally {
            TimeZone.setDefault(usual)
        }
    }

    @Test
    fun whatWasPutOffOnAPhoneWithAWrongDateIsAskedAgain() {
        val entries = (1..40).map { spent("e$it", 100_00, daysAgo(it.toLong())) }
        app.preferences.remember("overview.backupLater", Dates.addDays(today, 379))
        start(small.copy(transactions = entries))
        // Said, although it was put off while the phone's date was a year ahead.
        waitFor("Nothing is backed up yet")
    }
}
