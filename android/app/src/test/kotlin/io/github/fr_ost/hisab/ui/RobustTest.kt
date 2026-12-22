package io.github.fr_ost.hisab.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.core.net.toUri
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.phone.FakeSms
import io.github.fr_ost.hisab.ui.sms.SmsAccess
import io.github.fr_ost.hisab.ui.sms.SmsList
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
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
import org.robolectric.shadows.ShadowSystemClock

/** What happens to a phone in a pocket: buttons pressed twice, the phone turned while a sheet closes, midnight in the middle of something, everything erased or replaced under what is open. */
class RobustTest : LedgerFormsTest() {
    @get:Rule val temporary = TemporaryFolder()

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    private val DAY = 86_400_000L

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
    fun severalDeletedWithTwoTapsCanStillComeBack() {
        start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)), spent("b", 200_00, daysAgo(3)))), open = "activity")
        tap("Select")
        tap("Select all")
        tap("Delete")
        tapTwice("Delete")
        // Saved away from the screen's own thread, one after the other.
        rule.waitUntil(20_000) { saved.transactions.isEmpty() && !shows("Stop selecting") }
        Thread.sleep(300)
        rule.waitForIdle()
        assertTrue(shows("Undo"))
        tap("Undo")
        rule.waitUntil(20_000) { saved.transactions.size == 2 }
    }

    @Test
    fun undoneWithTwoTapsItIsSaidToBeUndone() {
        start(small, open = "accounts")
        tap("New account")
        type("Name", "Nagad")
        tap("Add account")
        rule.waitUntil(20_000) { shows("Undo") }
        assertEquals(3, saved.accounts.size)
        tapTwice("Undo")
        rule.waitForIdle()
        assertEquals(setOf("Cash", "bKash"), saved.accounts.map { it.name }.toSet())
        assertTrue(shows("Undone"))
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

    /** Two messages of bKash wait on Import SMS. */
    private fun twoMessagesWait(ledger: LedgerData) {
        val messages = listOf("Cash Out Tk 1,000.00 to 01712000000 successful. Fee Tk 18.50. Balance Tk 4,410.00. TrxID BLN7X2K9QA", "Payment Tk 410.00 to Daraz (01712345678) successful. Balance Tk 4,000.00. TrxID BIU1EF7G8H")
        for ((minutes, text) in messages.withIndex()) app.store.keep(WaitingSms(SmsImport.fingerprint(text), text, "bKash", System.currentTimeMillis() - (60 - minutes) * 60_000L))
        start(ledger, open = "sms")
        rule.waitUntil(20_000) { shows("2 to review") }
    }

    @Test
    fun aSenderLeftOutWithTwoTapsGivesItsMessagesBack() {
        twoMessagesWait(small)
        tap("Payment Tk 410", exact = false)
        rule.waitForIdle()
        reach("More for this message")
        tap("More for this message")
        tapTwice("Never read messages from “bKash”")
        rule.waitUntil(20_000) { app.repository.waiting.value.isEmpty() && shows("Undo") }
        Thread.sleep(300)
        tap("Undo")
        rule.waitUntil(20_000) { app.preferences.ignoredSenders.value.isEmpty() }
        Thread.sleep(300)
        assertEquals(2, app.repository.waiting.value.size)
    }

    @Test
    fun anAccountFromTheMessagesAddedWithTwoTapsCanBeTakenBack() {
        twoMessagesWait(small.copy(accounts = listOf(cash)))
        reach("Add bKash")
        tapTwice("Add bKash")
        rule.waitUntil(20_000) { saved.accounts.size == 2 }
        Thread.sleep(500)
        rule.waitForIdle()
        assertFalse(shows("Couldn't add bKash"))
        tap("Undo")
        rule.waitUntil(20_000) { saved.accounts.size == 1 }
    }

    // ---- What was said, after a turn -------------------------------------------------------

    @Test
    fun anUndoIsStillThereAfterTurningThePhone() {
        start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)))), open = "activity")
        tap("Lunch a", exact = false)
        tap("Delete transaction")
        tap("Delete")
        assertTrue(saved.transactions.isEmpty())
        recreate()
        tap("Undo")
        assertEquals(listOf("a"), saved.transactions.map { it.id })
        assertTrue(shows("Undone"))
    }

    @Test
    fun whatWasSaidLongAgoIsNotSaidAgain() {
        start(small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)))), open = "activity")
        tap("Lunch a", exact = false)
        tap("Delete transaction")
        tap("Delete")
        assertTrue(shows("Undo"))
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        recreate()
        assertFalse(shows("Undo"))
    }

    @Test
    fun whatTookAWhileIsSaidAfterTurningThePhone() {
        twoMessagesWait(small)
        val list = app.desk["sms"] as SmsList
        reach("Add 2 ready")
        rule.mainClock.autoAdvance = false
        find("Add 2 ready").performClick()
        activity { it.recreate() }
        rule.mainClock.autoAdvance = true
        rule.waitUntil(20_000) { list.adding.value == null && saved.transactions.size >= 2 }
        waitFor("2 transactions added")
        tap("Undo")
        rule.waitUntil(20_000) { saved.transactions.isEmpty() }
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

    // ---- Little room ---------------------------------------------------------------------

    /** A phone on its side is lower than a month in Material's calendar. */
    @Test
    fun everyDayCanBePickedOnAPhoneOnItsSide() {
        start(small, size = "w640dp-h360dp-land", open = "new")
        press("Date, ", exact = false)
        shoot("robust-calendar-sideways")
        val first = LocalDate.parse(today).withDayOfMonth(1)
        for (day in listOf(first, first.minusDays(1))) {
            if (day != first) find("Change to previous month").performScrollTo().performClick()
            rule.waitForIdle()
            find(day.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)), exact = false).performScrollTo().performClick()
            rule.waitForIdle()
            assertTrue("$day isn't picked", rule.onAllNodes(isSelected()).fetchSemanticsNodes().any { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { "${day.dayOfMonth}, ${day.year}" in it.text } })
        }
        tap("Choose")
        assertTrue(shows(first.minusDays(1).format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))))
    }

    /** With another app over it, for the message with the time in it, say. */
    @Test
    fun aTimeCanBeChosenInHalfOfTheScreen() {
        start(small, size = "w392dp-h400dp", open = "new")
        press("Time")
        shoot("robust-time-half")
        for ((label, typed) in listOf("for hour" to "11", "for minutes" to "59")) {
            rule.onNode(hasContentDescription(label) and hasSetTextAction()).performTextReplacement(typed)
            rule.waitForIdle()
        }
        tap("AM")
        shoot("robust-time-half-typed")
        tap("Choose")
        assertTrue(shows("11:59 am"))
    }

    // ---- Years ---------------------------------------------------------------------------

    /** A house is paid off over twenty years. */
    @Test
    fun aRecurringTransactionCanEndInTwentyYears() {
        more(small, "Recurring")
        press("New recurring transaction")
        press("Ends on a date")
        press("Last payment on or before", exact = false)
        val shown = LocalDate.parse(Dates.addMonths(today, 11))
        tap(shown.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)), exact = false)
        val year = hasText("${shown.year + 20}", substring = true)
        rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(year)
        rule.onAllNodes(year).onLast().performClick()
        rule.waitForIdle()
        find("15, ${shown.year + 20}", exact = false).performClick()
        rule.waitForIdle()
        shoot("robust-twenty-years")
        tap("Choose")
        assertTrue(shows(Words.medium("${shown.withDayOfMonth(15).plusYears(20)}")))
    }

    // ---- Taken back ----------------------------------------------------------------------

    /** Reading was on; then Android took the permission back (from an app not opened for months), and two payments came after that. The phone was on all the time. */
    private fun withoutPermission() {
        val now = System.currentTimeMillis()
        val inbox = FakeSms.inbox(app)
        for ((hours, words) in listOf(30L to "Tk 500.00 from 01700000001. Fee Tk 0.00. Balance Tk 5,500.00. TrxID ABCD123451", 20L to "Tk 700.00 from 01700000002. Fee Tk 0.00. Balance Tk 6,200.00. TrxID ABCD123452")) {
            val at = now - hours * 3_600_000L
            val (date, time) = Dates.local(at)
            inbox.messages += IncomingSms("bKash", "You have received $words at ${date.substring(8)}/${date.substring(5, 7)}/${date.take(4)} $time", at)
        }
        app.preferences.readsSms.value = true
        app.preferences.smsReadUntil = now - 3 * DAY
        ShadowSystemClock.advanceBy(Duration.ofDays(20))
        app.preferences.unlockedAt = now - 19 * DAY
        start(small)
        waitFor("Hisab can't read your SMS any more")
    }

    private fun androidAsks(allow: Boolean) = activity {
        val asked = shadowOf(it).lastRequestedPermission
        if (allow) shadowOf(app).grantPermissions(*asked.requestedPermissions)
        it.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size) { if (allow) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED })
    }

    private fun thePaymentsAreHere() {
        waitFor("Added 2 transactions from SMS")
        assertEquals(6_200_00L, holds("bkash"))
        assertEquals("No battery saver held them back", 0, app.preferences.lateSms.value)
    }

    @Test
    fun whatCameWithoutThePermissionIsAddedOnceItIsBack() {
        withoutPermission()
        tap("Allow it again")
        tap("Agree")
        androidAsks(allow = true)
        thePaymentsAreHere()
    }

    @Test
    fun whatCameWithoutThePermissionIsAddedOnceItIsBackInTheSettings() {
        withoutPermission()
        tap("Allow it again")
        tap("Agree")
        androidAsks(allow = false)
        waitFor("Allow SMS in Android's settings")
        away { shadowOf(app).grantPermissions(*SmsAccess.PERMISSIONS.toTypedArray()) }
        thePaymentsAreHere()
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
            waitFor("Nothing was changed.")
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
        waitFor("Look around with example data")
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

    /** They wait since the date was set a year ahead, and say no date of their own: they are offered for today, and the later one says what the account holds. */
    @Test
    fun whatCameWithTheDateAheadIsOfferedForToday() {
        val then = System.currentTimeMillis() + 400 * DAY
        val received = "You have received Tk 5,000.00 from 01711000000. Fee Tk 0.00. Balance Tk 20,410.00. TrxID BLN7X2K9QP"
        val payment = "Payment Tk 410.00 to Daraz (01712345678) successful. Balance Tk 20,000.00. TrxID BIU1EF7G8H"
        for ((minutes, text) in listOf(received, payment).withIndex()) app.store.keep(WaitingSms(SmsImport.fingerprint(text), text, "bKash", then + minutes * 60_000L))
        // Hisab was opened then too.
        app.preferences.smsReadUntil = then
        start(small, open = "sms")
        waitFor("Update bKash balance to ৳20,000.00")
        val list = app.desk["sms"] as SmsList
        runBlocking { list.add(list.state.value.messages.map { it.key }) }
        assertEquals(listOf(today, today), saved.transactions.filter { it.smsKey != null }.map { it.date })
        assertEquals(20_000_00L, holds("bkash"))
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
