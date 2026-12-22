package io.github.fr_ost.hisab.ui

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.phone.Notifier
import io.github.fr_ost.hisab.ui.theme.ThemeChoice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

/** Settings: each choice is saved as it is made, and used. */
class SettingsTest : ScreenTest() {
    private val today = Dates.today()

    /** A small ledger of a person's own: taka, dollars and pounds. */
    private fun ledger(): LedgerData {
        val clock = Clock(today, "10:00:00")
        var data = LedgerData().withRecords(Edits.starterCategories(1))
        data = data.withRecords(listOf(Edits.updateSettings(data) { it.copy(displayName = "Rafi") }))
        fun account(id: String, name: String, currency: String, holds: Long) {
            data = data.withRecords(Edits.addAccount(data, AccountInput(name, AccountType.BANK, currency, holds, today), clock, holdsNow = false, id = id, createdAt = id.last().code.toLong()))
        }
        account("a1", "City Bank", "BDT", 1_00_000_00)
        account("a2", "Payoneer", "USD", 250_00)
        account("a3", "Wise", "GBP", 100_00)
        return data.withRecords(listOf(Edits.setRate(data, "USD", "122.5")))
    }

    private fun open(ledger: LedgerData = ledger(), size: String = "w392dp-h850dp", dark: Boolean = false, letters: Float = 1f) {
        start(ledger, size, dark, letters)
        tap("More")
        reach("Settings")
        tap("Settings")
    }

    private val book get() = app.repository.book.value!!
    private fun field(label: String) = rule.onAllNodes(hasText(label) and hasSetTextAction()).onLast()
    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    /** The file Hisab has just asked Android's picker for. */
    private fun pick(file: File) = activity {
        val asked = shadowOf(it).nextStartedActivityForResult
        shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
    }

    /** What the person says to Android's own question; `forGood`: Android doesn't ask again. */
    private fun androidAsks(allow: Boolean, forGood: Boolean = false) = activity {
        val asked = shadowOf(it).lastRequestedPermission
        // Android's own way back would do this; without it a second question is refused unasked.
        ReflectionHelpers.setField(Activity::class.java, it, "mHasCurrentPermissionsRequest", false)
        if (allow) shadowOf(app).grantPermissions(*asked.requestedPermissions) else shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(asked.requestedPermissions.first(), !forGood)
        it.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size) { if (allow) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED })
    }

    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms

    @Test
    fun theNameIsSavedWhenItIsDoneOrLeft() {
        open()
        shoot("settings-1")
        field("Your name").performTextReplacement("Nadia ")
        field("Your name").performImeAction()
        waitFor("Name saved")
        assertEquals("Nadia", book.settings.displayName)
        field("Your name").performTextReplacement("Karim")
        recreate()
        assertTrue("Turning the phone keeps what is typed", shows("Karim"))
        back()
        rule.waitUntil(20_000) { book.settings.displayName == "Karim" }
        tap("Settings")
        field("Your name").performTextClearance()
        tap("Overview")
        rule.waitUntil(20_000) { book.settings.displayName == "" }
    }

    @Test
    fun numbersAndUsualCurrenciesAreSavedAsChosen() {
        open()
        tap("100,000")
        waitFor("Thousands and millions: ৳1,250,000")
        assertEquals(NumberFormat.INTERNATIONAL, book.settings.numberFormat)
        reach("Income usually in")
        tap("Income usually in,", exact = false)
        shoot("settings-pick-income")
        tap("US dollar", exact = false)
        waitFor("Income usually in, USD US dollar")
        assertEquals("USD", book.settings.incomeCurrency)
        assertNull("Spending stays as it was", book.settings.expenseCurrency)
        tap("Income usually in,", exact = false)
        tap("Bangladeshi taka", exact = false)
        waitFor("Income usually in, BDT Bangladeshi taka")
        assertNull(book.settings.incomeCurrency)
        reach("Spending usually in")
        tap("Spending usually in,", exact = false)
        tap("British pound", exact = false)
        rule.waitUntil(20_000) { book.settings.expenseCurrency == "GBP" }
    }

    @Test
    fun anotherMainCurrencyAsksForItsRates() {
        open()
        tap("Main currency, BDT", exact = false)
        shoot("settings-pick-main")
        tap("US dollar", exact = false)
        assertEquals("Nothing has changed yet", "BDT", book.base)
        assertTrue("Worked out from 1 USD = 122.5", shows("0.008163"))
        shoot("settings-main-usd")
        field("1 GBP").performTextInput("0")
        tap("Use USD from now on")
        waitFor("Enter a rate above 0")
        shoot("settings-main-usd-refused")
        assertEquals("BDT", book.base)
        field("1 GBP").performTextReplacement("1.27")
        assertFalse(shows("Enter a rate above 0"))
        tap("Use USD from now on")
        waitFor("Main currency is now USD")
        rule.waitUntil(20_000) { book.base == "USD" }
        assertEquals("0.008163" to "1.27", book.fx.rates["BDT"] to book.fx.rates["GBP"])
        assertEquals("The accounts keep their own", listOf("BDT", "GBP", "USD"), book.accounts.map { it.currency }.sorted())
        tap("Undo")
        rule.waitUntil(20_000) { book.base == "BDT" }
        assertEquals("122.5", book.fx.rates["USD"])
        assertNull(book.fx.rates["GBP"])
    }

    @Test
    fun aRateIsReadTheWayTheRatesPageReadsIt() {
        open()
        tap("Main currency, BDT", exact = false)
        tap("US dollar", exact = false)
        field("1 GBP").performTextInput("1,225")
        assertTrue("A pasted comma groups the digits: 1,225 isn't 1.225", shows("1225"))
        field("1 GBP").performTextReplacement("2.")
        tap("Use USD from now on")
        rule.waitUntil(20_000) { book.base == "USD" }
        assertEquals("A point with nothing after it is no mistake", "2", book.fx.rates["GBP"])
    }

    @Test
    fun theRatesAreOneTapAway() {
        open()
        tap("Exchange rates")
        assertFalse(shows("Each choice is saved"))
        back()
        assertTrue(shows("Each choice is saved"))
    }

    @Test
    fun withoutARateItIsLeftOut() {
        open(ledger().let { it.withRecords(Edits.setBudget(it, ExpenseScope.PERSONAL, Dates.monthOf(today), 20_000_00)) })
        tap("Main currency, BDT", exact = false)
        tap("Euro", exact = false)
        assertTrue(shows("Without a rate, British pound stays out of the totals."))
        assertTrue(shows("Budgets keep their numbers: ৳20,000 becomes €20,000."))
        app.preferences.hideAmounts.value = true
        waitFor("Budgets keep their numbers, now in EUR.")
        tap("Use EUR from now on")
        rule.waitUntil(20_000) { book.base == "EUR" }
        assertEquals(mapOf("EUR" to "1"), book.fx.rates)
    }

    @Test
    fun theLookAndHiddenAmounts() {
        open()
        reach("Hide amounts")
        tap("Dark")
        assertEquals(ThemeChoice.DARK, app.preferences.theme.value)
        shoot("settings-2-dark")
        tap("As the phone")
        assertEquals(ThemeChoice.SYSTEM, app.preferences.theme.value)
        tap("Hide amounts")
        assertTrue(app.preferences.hideAmounts.value)
        rule.waitUntil(20_000) { book.hidden }
        tap("Hide amounts")
        assertFalse(app.preferences.hideAmounts.value)
    }

    @Test
    fun theReminderAsksAndroidFirst() {
        open()
        reach("Remind me to record the day")
        assertFalse("No budget and no reminder: nothing to say about notifications", shows("Allow notifications"))
        tap("Remind me to record the day")
        androidAsks(allow = false)
        assertNull(app.preferences.reminder.value)
        assertEquals(0, alarms.size)
        tap("Remind me to record the day")
        androidAsks(allow = true)
        assertEquals("21:00", app.preferences.reminder.value)
        assertTrue("Android wakes Hisab for it", alarms.isNotEmpty())
        reach("Budget alerts")
        shoot("settings-reminder-on")
        tap("At, ", exact = false)
        shoot("settings-reminder-time")
        tap("AM")
        tap("Choose")
        assertEquals("09:00", app.preferences.reminder.value)
        assertTrue(shows("9:00 am"))
        tap("Remind me to record the day")
        assertNull(app.preferences.reminder.value)
        assertEquals(0, alarms.size)
        tap("Remind me to record the day")
        assertEquals("The time chosen last", "09:00", app.preferences.reminder.value)
    }

    @Test
    fun whatAndroidBlockedIsTurnedOnOnceItAllowsIt() {
        open()
        reach("Remind me to record the day")
        tap("Remind me to record the day")
        androidAsks(allow = false, forGood = true)
        assertTrue(shows("Notifications are off"))
        shoot("settings-notifications-off")
        tap("Open settings")
        activity { assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(it).nextStartedActivity.action) }
        assertNull(app.preferences.reminder.value)
        away { shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS) }
        assertEquals("21:00", app.preferences.reminder.value)
        // Two alarms for the one moment: see Reminder.
        assertEquals(1, alarms.map { it.triggerAtMs }.distinct().size)
        assertFalse(shows("Notifications are off"))
    }

    @Test
    fun theWidgetAndTheButtonAreAddedByAndroid() {
        shadowOf(app.getSystemService(AppWidgetManager::class.java)).setRequestPinAppWidgetSupported(true)
        open()
        reach("Add the button")
        shoot("settings-home-screen")
        tap("Add the widget")
        tap("Add the button")
    }

    @Test
    fun withoutThatItSaysHowToAddThem() {
        open()
        reach("Quick settings")
        assertTrue(shows("hold an empty place on the home screen"))
        assertFalse(shows("Add the widget"))
    }

    @Test
    fun budgetAlertsSayWhenAndroidBlocksThem() {
        var data = ledger()
        data = data.withRecords(Edits.setBudget(data, ExpenseScope.PERSONAL, Dates.monthOf(today), 10_000_00))
        open(data)
        reach("Budget alerts")
        assertTrue(shows("Allow notifications"))
        shoot("settings-alerts-blocked")
        tap("Budget alerts")
        assertFalse(app.preferences.budgetAlerts.value)
        assertFalse("Nothing left that Android could keep back", shows("Allow notifications"))
        tap("Budget alerts")
        androidAsks(allow = true)
        assertTrue(app.preferences.budgetAlerts.value)
        assertFalse(shows("Allow notifications"))
    }

    @Test
    fun whatCannotBeErasedStaysAsItWas() {
        app.lock.setPin("2580")
        app.lock.unlockedByDevice()
        open()
        app.preferences.reminder.value = "21:00"
        app.desk["pasted"] = "What was being worked on"
        reach("Erase everything…")
        tap("Erase everything…")
        field("Type DELETE to go on").performTextInput("DELETE")
        // The phone's storage refuses: the file can't be deleted, nor written.
        val file = app.getDatabasePath(Store.NAME)
        app.store.close()
        val aside = File(file.path + ".aside").also { assertTrue(file.renameTo(it)) }
        assertTrue(File(file, "in the way").mkdirs())
        tap("Erase everything")
        waitFor("Nothing was changed.")
        assertTrue(file.deleteRecursively() && aside.renameTo(file))
        assertEquals(3, book.accounts.size)
        assertEquals(AppLock.Method.PIN, app.lock.method)
        assertEquals("21:00", app.preferences.reminder.value)
        assertTrue(app.desk.containsKey("pasted"))
        tap("Erase everything")
        waitFor("Your money, on this phone.")
    }

    @Test
    fun erasingTakesAWordAndLeavesNothing() {
        app.lock.setPin("2580")
        app.lock.unlockedByDevice()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifications = app.getSystemService(NotificationManager::class.java)
        open()
        app.repository.receive(listOf(IncomingSms("SOMEBANK", "Your A/C 1234 was debited BDT 500.00 maybe", System.currentTimeMillis())))
        Notifier(app).budget(7, "Personal budget at 80%", "৳2,000 left")
        assertEquals(1, notifications.activeNotifications.size)
        rule.waitForIdle()
        assertEquals(1, app.repository.waiting.value.size)
        reach("Erase everything…")
        tap("Erase everything…")
        shoot("settings-erase")
        assertTrue(shows("3 accounts and all categories, budgets and rates"))
        assertTrue(shows("1 message waiting"))
        val kept = File(app.cacheDir, "kept.json")
        tap("Save a backup file first")
        pick(kept)
        waitFor("A backup file is saved.")
        find("Erase everything").assertIsNotEnabled()
        field("Type DELETE to go on").performTextInput("DELET")
        find("Erase everything").assertIsNotEnabled()
        field("Type DELETE to go on").performTextReplacement("DELETE")
        shoot("settings-erase-ready")
        recreate()
        tap("Erase everything")
        waitFor("Your money, on this phone.")
        // The rest goes right after the ledger; the notifications that told of it are among the last.
        rule.waitUntil(20_000) { notifications.activeNotifications.isEmpty() }
        assertTrue(app.repository.data.value!!.isEmpty())
        assertEquals(0, app.repository.waiting.value.size)
        assertEquals(AppLock.Method.NONE, app.lock.method)
        assertTrue("What was saved first can come back", Backup.read(kept.readText()) is Backup.Read.Ok)

        tap("Start")
        tap("Continue")
        waitFor("Where is your money?")
        tap("Add 1 account")
        waitFor("Keep it safe")
        tap("Open Hisab")
        waitFor("Overview")
        assertFalse("It opens afresh, not on the page it was erased from", shows("Each choice is saved"))
        assertFalse(shows("Type DELETE to go on"))
    }
}
