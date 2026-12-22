package io.github.fr_ost.hisab.ui

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.welcome.EXAMPLE_SMS
import io.github.fr_ost.hisab.ui.welcome.Welcoming
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver

/** The first start, on every way through it, left and come back to at every step. */
class WelcomeTest : ScreenTest() {
    /** The phone's inbox: sender, text, days ago. */
    private open class Inbox(private val messages: List<Triple<String, String, Int>>) : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor = MatrixCursor(projection).apply {
            val now = System.currentTimeMillis()
            messages.forEach { (sender, text, daysAgo) -> (now - daysAgo * 86_400_000L - 600_000L).let { addRow(listOf<Any>(sender, text, it, it)) } }
        }
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    }

    /** The newest first, as Android gives them. */
    private fun inbox(vararg messages: Triple<String, String, Int>) = ShadowContentResolver.registerProviderInternal("sms", Inbox(messages.toList()))

    private fun aMonthOfMessages() = inbox(
        Triple("bKash", EXAMPLE_SMS, 1),
        Triple("DUTCHBANGLA", "Dear Customer, your A/C 123.***.4567 has been debited by BDT 2,500.00. Avl Bal BDT 45,000.00. Thank you. DBBL", 2),
        Triple("+8801712345678", "Are you coming tomorrow? Bring Tk 500", 3),
        Triple("bKash", "Cash In Tk 5,000.00 from 01712345678 successful. Fee Tk 0.00. Balance Tk 9,680.00. TrxID CLK2GH9J0K", 4),
        Triple("bKash", "Your bKash verification code is 123456. Never share it with anyone.", 5),
    )

    @Before
    fun aPhoneWithASimCard() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true)
    }

    private fun allowSms() = shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.POST_NOTIFICATIONS)

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    private val book get() = app.repository.book.value!!

    /** Hisab closed and opened again, as after swiping it away: nothing is kept but what was written down. */
    private fun closeAndOpen() {
        activity { it.finish() }
        close()
        app.desk.clear()
        start(null)
    }

    private fun field(label: String) = rule.onAllNodes(hasText(label) and hasSetTextAction()).onLast()

    private fun ticked(name: String) = find(name).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On

    /** The file Hisab has just asked Android's picker for. */
    private fun pick(file: File) = activity {
        val asked = shadowOf(it).nextStartedActivityForResult
        shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
    }

    private fun toAccounts(size: String = "w392dp-h850dp") {
        start(null, size)
        tap("Start")
        tap("Not now")
        tap("Continue")
        waitFor("Where is your money?")
    }

    @Test
    fun fromHelloToTheOpenAppWithoutSms() {
        start(null)
        assertTrue(shows("Your money, on this phone."))
        shoot("welcome-1-hello")
        tap("Start")
        assertTrue(shows("Let Hisab record from your SMS"))
        shoot("welcome-2-sms")
        tap("Not now")
        assertTrue(shows("About you"))
        field("Your name").performTextInput("Rafi")
        shoot("welcome-3-you")
        tap("Continue")
        waitFor("Where is your money?")
        shoot("welcome-4-accounts")
        tap("bKash")
        shoot("welcome-4-accounts-ticked")
        rule.onAllNodes(hasText("What it holds now", substring = true) and hasSetTextAction()).onLast().performTextInput("1250.5")
        tap("Add 2 accounts")
        waitFor("Keep it safe")
        assertTrue(shows("2 accounts added."))
        shoot("welcome-5-safe")
        tap("Open Hisab")
        waitFor("Overview")
        assertEquals("Rafi", book.settings.displayName)
        assertEquals("BDT", book.base)
        assertEquals(listOf("Cash" to 0L, "bKash" to 1_250_50L), book.summaries.map { it.account.name to it.balance })
        assertFalse(app.preferences.welcoming.value)
        assertFalse(app.preferences.readsSms.value)
        assertNull("Nothing of the first start is left behind", app.preferences.recall("welcome"))
    }

    @Test
    fun theMessagesFillInTheAccounts() {
        aMonthOfMessages()
        allowSms()
        start(null)
        tap("Start")
        tap("Turn on automatic reading")
        assertTrue("Hisab explains itself first", shows("Read bank and wallet SMS?"))
        assertFalse(app.preferences.readsSms.value)
        tap("Agree")
        waitFor("Automatic reading is on")
        assertTrue(app.preferences.readsSms.value)
        shoot("welcome-2-sms-on")
        tap("Read the last 30 days")
        waitFor("Read 3 messages")
        assertTrue(shows("They are about bKash and Dutch"))
        shoot("welcome-2-sms-read")
        tap("Continue")
        tap("Continue")
        waitFor("Found in your messages")
        assertTrue(ticked("bKash"))
        shoot("welcome-4-accounts-found")
        tap("Add 3 accounts")
        waitFor("Keep it safe")
        waitFor("3 transactions recorded from your messages.")
        shoot("welcome-5-safe-made")
        tap("Open Hisab")
        waitFor("Overview")
        val holds = book.summaries.associate { it.account.name to it.balance }
        assertEquals(8_430_00L, holds["bKash"])
        assertEquals(45_000_00L, holds.entries.first { it.key.startsWith("Dutch") }.value)
        assertEquals(0L, holds["Cash"])
        assertEquals(emptyList<Any>(), app.repository.waiting.value)
        val chaldal = book.live.transactions.first { it.description == "Chaldal" }
        assertEquals("What the example promises", Triple(EntryType.EXPENSE, 1_250_00L, "Food"), Triple(chaldal.type, chaldal.amount, book.category(chaldal.categoryId)?.name))
    }

    @Test
    fun whatThePersonKnowsBetterThanTheMessagesCounts() {
        aMonthOfMessages()
        allowSms()
        start(null)
        tap("Start")
        tap("Turn on automatic reading")
        tap("Agree")
        waitFor("Automatic reading is on")
        tap("Read the last 30 days")
        waitFor("Read 3 messages")
        tap("Continue")
        tap("Continue")
        waitFor("Found in your messages")
        rule.onAllNodes(hasText("What it holds now", substring = true) and hasSetTextAction()).onFirst().performTextReplacement("8000")
        tap("Dutch-Bangla Bank 4567")
        tap("Add 2 accounts")
        waitFor("Keep it safe")
        assertTrue(shows("2 accounts added. 2 transactions recorded from your messages. 1 message waits for you under Import SMS."))
        assertEquals(mapOf("bKash" to 8_000_00L, "Cash" to 0L), book.summaries.associate { it.account.name to it.balance })
        assertEquals("A bank the person didn't tick isn't added", 1, app.repository.waiting.value.size)
    }

    @Test
    fun readingDoesNotHoldUpTheScreen() {
        val answers = CountDownLatch(1)
        ShadowContentResolver.registerProviderInternal("sms", object : Inbox(listOf(Triple("bKash", EXAMPLE_SMS, 1))) {
            override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
                answers.await(20, TimeUnit.SECONDS)
                return super.query(uri, projection, selection, selectionArgs, sortOrder)
            }
        })
        allowSms()
        start(null)
        tap("Start")
        tap("Turn on automatic reading")
        tap("Agree")
        waitFor("Automatic reading is on")
        tap("Read the last 30 days")
        assertTrue(shows("Looking through the last 30 days."))
        shoot("welcome-2-sms-reading")
        recreate()
        assertTrue("It goes on while the phone is turned", shows("Reading your messages"))
        find("Start from today").assertIsNotEnabled()
        back()
        assertTrue("And isn't left halfway", shows("Reading your messages"))
        answers.countDown()
        waitFor("Read 1 message")
    }

    @Test
    fun anInboxWithoutBanksSaysSo() {
        inbox(Triple("+8801712345678", "Are you coming tomorrow? Bring Tk 500", 3))
        allowSms()
        start(null)
        tap("Start")
        tap("Turn on automatic reading")
        tap("Agree")
        waitFor("Automatic reading is on")
        tap("Read the last 30 days")
        waitFor("No bank or wallet messages")
        shoot("welcome-2-sms-none")
        tap("Continue")
        tap("Continue")
        waitFor("What do you use?")
    }

    @Test
    fun nothingIsReadWithoutAYes() {
        aMonthOfMessages()
        start(null)
        tap("Start")
        tap("Turn on automatic reading")
        tap("Not now")
        assertTrue("Declining leads back to the choice", shows("Let Hisab record from your SMS"))
        assertFalse(app.preferences.readsSms.value)
        tap("Turn on automatic reading")
        tap("Agree")
        activity {
            val asked = shadowOf(it).lastRequestedPermission
            assertTrue(Manifest.permission.READ_SMS in asked.requestedPermissions)
            shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.READ_SMS, true)
            it.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size) { PackageManager.PERMISSION_DENIED })
        }
        assertTrue(shows("Android didn't allow it"))
        tap("Not now")
        assertFalse(app.preferences.readsSms.value)
        assertEquals(emptyList<Any>(), app.repository.waiting.value)
        tap("Not now")
        assertTrue("It goes on without", shows("About you"))
    }

    @Test
    fun everyStepIsStillThereAfterTurningAndClosing() {
        start(null)
        tap("Start")
        recreate()
        assertTrue(shows("Let Hisab record from your SMS"))
        closeAndOpen()
        assertTrue(shows("Let Hisab record from your SMS"))
        tap("Not now")
        field("Your name").performTextInput("Rafi")
        tap("100,000")
        recreate()
        assertTrue(shows("Rafi"))
        closeAndOpen()
        assertTrue(shows("Rafi"))
        tap("Continue")
        waitFor("Where is your money?")
        tap("Credit card")
        field("Name").performScrollTo().performTextInput("City Bank Card 9876")
        closeAndOpen()
        assertTrue(shows("City Bank Card 9876"))
        tap("Cash")
        recreate()
        assertFalse("Cash was unticked", ticked("Cash"))
        tap("Add 1 account")
        waitFor("Keep it safe")
        closeAndOpen()
        assertTrue("The last step still comes, although there is a ledger", shows("Keep it safe"))
        assertTrue(shows("1 account added."))
        tap("Open Hisab")
        waitFor("Overview")
        assertEquals("Rafi", book.settings.displayName)
        assertEquals(NumberFormat.INTERNATIONAL, book.settings.numberFormat)
        assertEquals(listOf("City Bank Card 9876"), book.accounts.map { it.name })
        closeAndOpen()
        assertTrue("Done is done", shows("Overview"))
    }

    @Test
    fun backLeadsThroughTheStepsAndNothingIsMadeTwice() {
        toAccounts()
        val categories = book.live.categories.size
        assertTrue(categories > 10)
        tap("Add 1 account")
        waitFor("Keep it safe")
        back()
        assertTrue(shows("Where is your money?"))
        assertTrue("What was added shows as added", shows("Added already"))
        shoot("welcome-4-accounts-again")
        back()
        assertTrue(shows("About you"))
        field("Your name").performTextInput("Rafi")
        // Tapped twice.
        find("Continue").performTouchInput { doubleClick() }
        waitFor("Where is your money?")
        rule.waitForIdle()
        assertTrue("The second tap isn't taken for the next step's button", shows("Where is your money?"))
        assertEquals(categories, book.live.categories.size)
        assertEquals("Rafi", book.settings.displayName)
        tap("Continue")
        waitFor("Keep it safe")
        assertEquals(listOf("Cash"), book.accounts.map { it.name })
        back(); back(); back()
        assertTrue(shows("Let Hisab record from your SMS"))
        back()
        assertTrue(shows("Your money, on this phone."))
        assertFalse("Not into a ledger that has been started", shows("Look around with example data"))
    }

    @Test
    fun aProblemWithAnAccountShowsAtItAndNothingIsAdded() {
        toAccounts("w360dp-h640dp")
        find("bKash").performScrollTo().performClick()
        find("Bank account").performScrollTo().performClick()
        field("Name").performScrollTo().performTextInput("bkash")
        tap("Add 3 accounts")
        waitFor("You already have an account")
        shoot("welcome-4-accounts-refused")
        fun problem() = rule.onAllNodes(hasText("You already have an account", substring = true)).onLast()
        problem().assertIsDisplayed()
        find("In your pocket and at home", exact = false).performScrollTo()
        problem().assertIsNotDisplayed()
        tap("Add 3 accounts")
        rule.waitUntil(20_000) { runCatching { problem().assertIsDisplayed() }.isSuccess }
        assertEquals("All of them or none", 0, book.accounts.size)
        assertTrue(shows("Where is your money?"))
        field("Name").performTextReplacement("City Bank 1234")
        assertFalse("The problem goes with the change", shows("You already have an account"))
        find("Another bank account").performScrollTo().performClick()
        waitFor("Bank account 2")
        tap("Add 3 accounts")
        waitFor("Keep it safe")
        assertEquals(setOf("Cash", "bKash", "City Bank 1234"), book.accounts.map { it.name }.toSet())
    }

    @Test
    fun aCardStartsWithWhatIsOwed() {
        toAccounts()
        tap("Cash")
        assertTrue(shows("Go on without accounts"))
        tap("Credit card")
        find("What you owe on it now").performScrollTo()
        shoot("welcome-4-card")
        rule.onAllNodes(hasText("What you owe on it now", substring = true) and hasSetTextAction()).onLast().performTextInput("4500")
        tap("Add 1 account")
        waitFor("Keep it safe")
        val card = book.summaries.single()
        assertEquals(AccountType.CARD to -4_500_00L, card.account.type to card.balance)
    }

    @Test
    fun aBackupBringsEverythingBack() {
        val clock = Clock(Dates.today(), "10:00:00")
        var data = LedgerData()
        data = data.withRecords(listOf(Edits.updateSettings(data) { it.copy(displayName = "Rafi", baseCurrency = "BDT") }))
        data = data.withRecords(Edits.addAccount(data, AccountInput("Dutch-Bangla Bank Savings Account 2", AccountType.BANK, "BDT", 12_34_56_789_50, clock.today, color = "blue"), clock, holdsNow = false, id = "a1", createdAt = 1))
        val file = File(app.cacheDir, "old-backup.json").apply { writeText(Backup.write(data, clock.today, System.currentTimeMillis(), "3.0.1")) }
        val wrong = File(app.cacheDir, "photo.json").apply { writeText("not a backup") }

        start(null)
        tap("I have a backup")
        pick(wrong)
        waitFor("This file can't be restored")
        shoot("welcome-restore-bad")
        tap("Choose another file")
        pick(file)
        waitFor("Restore this backup?")
        shoot("welcome-restore")
        recreate()
        assertTrue("Turning the phone keeps it open", shows("Restore this backup?"))
        assertEquals("Nothing yet", true, app.repository.data.value!!.isEmpty())
        tap("Restore")
        waitFor("Everything is back")
        assertTrue(shows("Restored 1 account"))
        shoot("welcome-restored")
        closeAndOpen()
        assertTrue(shows("Everything is back"))
        back()
        tap("Open Hisab")
        waitFor("Overview")
        assertEquals("Rafi", book.settings.displayName)
        assertEquals(12_34_56_789_50, book.summaries.single().balance)
    }

    @Test
    fun aFilmPickedByMistakeIsNoBackup() {
        val film = Uri.parse("content://films/wedding.mp4")
        shadowOf(app.contentResolver).registerInputStreamSupplier(film) {
            object : InputStream() {
                // More than this phone has room for in memory.
                override fun read(): Int = throw OutOfMemoryError()
            }
        }
        start(null)
        activity { Welcoming.of(app).openBackup(film) }
        waitFor("The file is too large to be a Hisab backup.")
        assertFalse(Welcoming.of(app).busy)
    }

    @Test
    fun closedJustAsTheBackupWasBackOnlyTheLastStepIsLeft() {
        rule.waitUntil(20_000) { app.repository.data.value != null }
        app.preferences.welcoming.value = true
        start()
        assertTrue(shows("Everything is back"))
        tap("Open Hisab")
        waitFor("Overview")
        assertFalse(app.preferences.welcoming.value)
    }

    @Test
    fun aBackupAfterAllReplacesWhatWasBegun() {
        val clock = Clock(Dates.today(), "10:00:00")
        val data = LedgerData().let { it.withRecords(Edits.addAccount(it, AccountInput("Nagad", AccountType.MOBILE_WALLET, "BDT", 500_00, clock.today, color = "orange"), clock, holdsNow = false, id = "n1", createdAt = 1)) }
        val file = File(app.cacheDir, "old-backup.json").apply { writeText(Backup.write(data, clock.today, System.currentTimeMillis(), "3.0.1")) }
        toAccounts()
        tap("Add 1 account")
        waitFor("Keep it safe")
        repeat(4) { back() }
        tap("I have a backup")
        pick(file)
        waitFor("What you have added here so far is replaced.")
        tap("Restore")
        waitFor("Everything is back")
        assertEquals(listOf("Nagad"), book.accounts.map { it.name })
    }

    @Test
    fun afterABackupTheMessagesFillInWhatHappenedSince() {
        val before = Dates.addDays(Dates.today(), -10)
        var data = LedgerData().withRecords(Edits.starterCategories(1))
        data = data.withRecords(Edits.addAccount(data, AccountInput("bKash", AccountType.MOBILE_WALLET, "BDT", 9_680_00, before, color = "rose"), Clock(before, "10:00:00"), holdsNow = false, id = "a1", createdAt = 1))
        val file = File(app.cacheDir, "old-backup.json").apply { writeText(Backup.write(data, before, System.currentTimeMillis(), "3.0.1")) }
        inbox(Triple("bKash", EXAMPLE_SMS, 1))
        allowSms()
        start(null)
        tap("I have a backup")
        pick(file)
        waitFor("Restore this backup?")
        tap("Restore")
        waitFor("Everything is back")
        tap("Turn on automatic reading")
        tap("Agree")
        waitFor("Automatic reading is on")
        tap("Read the last 30 days too")
        waitFor("Read 1 message · 1 added")
        shoot("welcome-restored-read")
        assertFalse("Once is enough", shows("Read the last 30 days too"))
        assertEquals(8_430_00L, book.summaries.single().balance)
        assertEquals(1_250_00L, book.live.transactions.single { it.type == EntryType.EXPENSE }.amount)
    }

    @Test
    fun erasedWhileMessagesAreReadNothingComesBack() {
        inbox(*(1..300).map { Triple("bKash", "Payment Tk $it.00 to Chaldal successful. Balance Tk 8,430.00. TrxID CLM4X9K$it", 1) }.toTypedArray())
        rule.waitUntil(20_000) { app.repository.data.value != null }
        app.repository.startFresh("", "BDT")
        runBlocking(Dispatchers.Default) {
            val reading = launch { SmsReading.readRecent(app) }
            SmsReading.progress.first { it != null && it.done > 0 }
            app.startOver()
            reading.join()
        }
        assertTrue(app.repository.data.value!!.isEmpty())
        assertEquals(0, app.repository.waiting.value.size)
    }

    @Test
    fun erasedWhileHisabCatchesUpNothingComesBack() {
        val asked = CountDownLatch(1)
        // Reading takes its time, so that the erasing falls right into it.
        ShadowContentResolver.registerProviderInternal("sms", object : Inbox(listOf(Triple("bKash", EXAMPLE_SMS, 1))) {
            override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
                asked.countDown()
                val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(1)
                while (System.nanoTime() < until && app.repository.data.value?.isEmpty() == false) Thread.sleep(10)
                return super.query(uri, projection, selection, selectionArgs, sortOrder)
            }
        })
        allowSms()
        rule.waitUntil(20_000) { app.repository.data.value != null }
        app.repository.startFresh("", "BDT")
        app.preferences.readsSms.value = true
        app.preferences.smsReadUntil = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2)
        runBlocking(Dispatchers.Default) {
            val reading = launch { SmsReading.catchUp(app) }
            assertTrue(asked.await(20, TimeUnit.SECONDS))
            app.startOver()
            reading.join()
        }
        assertTrue(app.repository.data.value!!.isEmpty())
        assertEquals(0, app.repository.waiting.value.size)
        assertFalse(app.preferences.readsSms.value)
    }

    @Test
    fun aBudgetReachedLongBeforeTheRestoreIsNoNews() {
        allowSms()
        val today = Dates.today()
        val clock = Clock(today, "10:00:00")
        var data = LedgerData().withRecords(Edits.starterCategories(1))
        data = data.withRecords(Edits.addAccount(data, AccountInput("Cash", AccountType.CASH, "BDT", 9_000_00, today, color = "green"), clock, holdsNow = false, id = "a1", createdAt = 1))
        data = data.withRecords(Edits.setBudget(data, ExpenseScope.PERSONAL, Dates.monthOf(today), 1_000_00))
        val food = data.categories.first { it.kind == CategoryKind.EXPENSE }.id
        fun spend(amount: Long, id: String): (LedgerData) -> List<Synced> = { listOf(Edits.addTransaction(it, EntryInput(EntryType.EXPENSE, amount, today, accountId = "a1", categoryId = food, scope = ExpenseScope.PERSONAL), clock, id)) }
        data = data.withRecords(spend(850_00, "t1")(data))
        val file = File(app.cacheDir, "old-backup.json").apply { writeText(Backup.write(data, today, System.currentTimeMillis(), "3.0.1")) }
        val notifications = app.getSystemService(NotificationManager::class.java)

        start(null)
        tap("I have a backup")
        pick(file)
        waitFor("Restore this backup?")
        tap("Restore")
        waitFor("Everything is back")
        rule.waitUntil(20_000) { app.preferences.recall("budgetAlert.PERSONAL").orEmpty().endsWith(" 80") }
        assertEquals(0, notifications.activeNotifications.size)
        app.repository.edit(spend(200_00, "t2"))
        rule.waitUntil(20_000) { notifications.activeNotifications.isNotEmpty() }
    }

    @Test
    fun aroundTheExampleAndOutOfIt() {
        allowSms()
        start(null)
        tap("Look around with example data")
        waitFor("Overview")
        assertEquals("An invented person's budgets aren't news", 0, app.getSystemService(NotificationManager::class.java).activeNotifications.size)
        assertTrue(book.accounts.size > 3)
        assertFalse(app.preferences.welcoming.value)
        waitFor("Total balance")
        assertTrue("The first page says that it isn't real", shows("This is example data"))
        assertFalse("Nobody needs a copy of it", shows("Nothing is backed up yet"))
        tap("More")
        reach("Settings")
        tap("Settings")
        assertTrue(shows("This is example data"))
        shoot("settings-example")
        tap("Remove the example data and start")
        assertTrue(shows("Remove the example data?"))
        tap("Remove and start")
        waitFor("Let Hisab record from your SMS")
        rule.waitUntil(20_000) { app.repository.data.value!!.isEmpty() }
        tap("Not now")
        tap("Continue")
        waitFor("Where is your money?")
        tap("Add 1 account")
        waitFor("Keep it safe")
        tap("Open Hisab")
        waitFor("Overview")
        assertFalse("On its first page, not where the example was left", shows("Each choice is saved"))
        assertEquals(listOf("Cash"), book.accounts.map { it.name })
    }

    @Test
    fun theSecondTapOnWhatLedHereBeginsNothing() {
        rule.waitUntil(20_000) { app.repository.data.value != null }
        rule.mainClock.autoAdvance = false
        start(null)
        repeat(100) { if (!shows("Look around with example data")) rule.mainClock.advanceTimeByFrame() }
        // Where the button was that erased everything.
        find("Look around with example data").performClick()
        assertFalse(Welcoming.of(app).busy)
        rule.mainClock.advanceTimeBy(400)
        find("Look around with example data").performClick()
        assertTrue("A moment later it counts", Welcoming.of(app).busy)
        rule.mainClock.autoAdvance = true
        waitFor("Overview")
    }

    @Test
    fun whatWasTappedBeforeIsNotOpenedAfterwards() {
        start(null, open = "reports")
        tap("Start")
        tap("Not now")
        tap("Continue")
        waitFor("Where is your money?")
        tap("Add 1 account")
        waitFor("Keep it safe")
        assertEquals("Still wanted", "reports", app.opens.value)
        tap("Open Hisab")
        waitFor("Overview")
        assertNull(app.opens.value)
        assertFalse(shows("Back"))
    }

    @Test
    fun damagedRecordsComeBackFromTheCopyHisabKept() {
        // What Android's storage and the days before have left behind.
        val example = Demo.ledger(Dates.today(), System.currentTimeMillis())
        app.getDatabasePath("hisab-damaged.db").apply { parentFile!!.mkdirs() }.writeText("not a database any more")
        val copy = File(app.filesDir, "copies").apply { mkdirs() }.resolve("copy-${Dates.addDays(Dates.today(), -1)}.json.gz")
        GZIPOutputStream(copy.outputStream()).use { it.write(app.repository.backupText("3.0", data = example).toByteArray()) }
        start(null)
        waitFor("This phone's storage damaged what Hisab had recorded. It kept a copy by itself yesterday at")
        shoot("welcome-1-damaged")
        assertFalse("Leaving the example would erase that copy with it", shows("Look around with example data"))
        tap("Restore that copy")
        waitFor("Restore this backup?")
        tap("Restore")
        waitFor("Everything is back")
        tap("Open Hisab")
        waitFor("Overview")
        assertEquals(example.transactions.size, book.live.transactions.size)
        assertFalse(app.repository.wasDamaged())
    }

    @Test
    fun aTabletHasNoSmsStep() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, false)
        start(null, size = "w900dp-h1280dp")
        shoot("welcome-1-hello-tablet")
        tap("Start")
        assertTrue(shows("About you"))
        shoot("welcome-3-you-tablet")
        back()
        assertTrue(shows("Your money, on this phone."))
    }

    @Test
    fun theLastStepSetsUpALock() {
        toAccounts()
        tap("Add 1 account")
        waitFor("Keep it safe")
        tap("Set a PIN")
        "2580".forEach { tap(it.toString()) }
        tap("Continue")
        "2580".forEach { tap(it.toString()) }
        tap("Set this PIN")
        waitFor("Hisab asks for your PIN")
        assertEquals(AppLock.Method.PIN, app.lock.method)
        shoot("welcome-5-safe-locked")
        app.lock.lockNow()
        rule.waitForIdle()
        assertTrue(shows("Hisab is locked"))
        "2580".forEach { tap(it.toString()) }
        tap("Unlock")
        waitFor("Keep it safe")
        tap("Open Hisab")
        waitFor("Overview")
        assertEquals(AppLock.Method.PIN, app.lock.method)
    }
}
