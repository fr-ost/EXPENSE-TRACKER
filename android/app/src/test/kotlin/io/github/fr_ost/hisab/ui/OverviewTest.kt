package io.github.fr_ost.hisab.ui

import android.Manifest
import android.content.Context
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.ui.overview.OverviewScreen
import io.github.fr_ost.hisab.ui.overview.Worked
import io.github.fr_ost.hisab.ui.overview.unbroken
import io.github.fr_ost.hisab.ui.reports.Before
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The overview, used as a person would. Whatever the date, the ledgers count from it. */
class OverviewTest : ScreenTest() {
    private val today = Dates.today()
    private val month = Dates.monthOf(today)
    private val before = Dates.shiftMonth(month, -1)
    private val tall = "w392dp-h4000dp"

    /** Dollars at 122.50, euros without a rate, an account no longer used, and a transfer that is spending too. */
    private fun mixed() = SmallLedger(today).account("cash", 1_000, name = "Cash").account("old", 500, active = false, name = "Old").account("dollars", 100, "USD", name = "Dollars").account("euros", 50, "EUR", name = "Euros")
        .rate("USD", "122.50")
        .earn(1_000, today).earn(10, today, "dollars")
        .spend(300, today, name = "Lunch").spend(200, today, "Housing", ExpenseScope.FAMILY).spend(2, today, account = "dollars").spend(7, today, account = "euros")
        .move(400, today, "cash", "old", counts = ExpenseScope.FAMILY)
        .earn(500, Dates.monthStart(before))

    private fun open(ledger: LedgerData, size: String = tall) {
        start(ledger, size)
        rule.waitUntil(10_000) { shows("Total balance") }
    }

    private fun assertShows(vararg texts: String) = texts.forEach { assertTrue("\"$it\" shows", shows(it)) }

    @Test
    fun everyFigureIsTheLedgers() {
        open(mixed().data())
        // Cash 1000+500+1000-300-200-400 = 1600 and old 500+400 = 900; dollars 100+10-2 = 108, at 122.50 13,230.
        assertShows("৳15,730", "Across 4 accounts (1 inactive)", "৳2,500 in BDT", "$108 in USD", "€43 in EUR (not counted)", "$1 = ৳122.5 · Change", "€43 isn't in this total")
        val then = Before.Span.of(ReportPeriod.Month(month), today)
        assertShows("৳2,225", "345%", "vs ${then.name}".unbroken(), "incl. $10", "৳1,145", "Nothing ${then.without}", "incl. ৳400 transfers", "incl. $2", "without €7: no rate", "৳1,080", "48.5%")
        assertShows("Personal · 48%", "৳545", "Family · 52%", "৳600", "Without a category", "35%")
        assertShows("Nothing was spent in ${Words.month(before)}", "Set budgets", "Lunch")
        assertFalse("an account that isn't used any more isn't listed", shows("Old", exact = true))
        shoot("overview-mixed")
    }

    @Test
    fun everyFigureOpensWhatItIsMadeOf() {
        open(mixed().budget(ExpenseScope.PERSONAL, 1_000).data())
        val nav = alone { OverviewScreen() }
        fun leads(text: String, to: Screen) {
            rule.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
            rule.waitForIdle()
            assertEquals(text, to, nav.place.screen)
            nav.back()
            rule.waitForIdle()
        }
        fun entries(kind: EntryKind = EntryKind.SPENDING) = EntryFilter(kind = kind).inMonth(month)
        leads("Income", Screen.Activity(entries(EntryKind.INCOME)))
        leads("Spending", Screen.Activity(entries()))
        leads("Saved", Screen.Activity(EntryFilter().inMonth(month)))
        leads("Savings rate", Screen.Reports(month))
        leads("Report for ${Words.month(month)}", Screen.Reports(month))
        leads("Family · 52%", Screen.Activity(entries().copy(scope = ExpenseScope.FAMILY)))
        leads("Housing", Screen.Activity(entries().copy(categoryId = SmallLedger(today).category("Housing"))))
        leads("Without a category", Screen.Reports(month))
        leads("Full breakdown", Screen.Reports(month))
        leads("All budgets", Screen.Budgets(month))
        leads("Personal", Screen.Budgets(month))
        leads("Euros", Screen.Account("euros"))

        tap("Total balance")
        assertEquals(Tab.ACCOUNTS, nav.tab)
        tap("View all")
        assertEquals(Tab.ACTIVITY, nav.tab)
        tap("Add EUR rate")
        assertEquals(Sheet.EditRate("EUR"), nav.sheets.last().sheet)
        tap("Change", exact = false)
        assertEquals(Sheet.EditRate("USD"), nav.sheets.last().sheet)
        tap("Lunch")
        assertTrue(nav.sheets.last().sheet is Sheet.EditEntry)
    }

    @Test
    fun theChosenMonthStays() {
        open(Demo.ledger(today, System.currentTimeMillis()), "w392dp-h850dp")
        tap("Previous month", exact = false)
        rule.waitUntil(10_000) { shows("Across 6 accounts, today") }
        tap("Activity")
        tap("Overview")
        rule.waitUntil(10_000) { shows("Across 6 accounts, today") }
        recreate()
        rule.waitUntil(10_000) { shows(Words.month(before)) }
        assertShows("Across 6 accounts, today")
        tap("This month")
        rule.waitUntil(10_000) { !shows("Across 6 accounts, today") }
        assertShows("Nothing later", "Across 6 accounts")
    }

    @Test
    fun aMonthTouchedInTheChartOpensItsReport() {
        open(Demo.ledger(today, System.currentTimeMillis()))
        val chart = rule.onNode(hasContentDescription("Income and spending by month", substring = true))
        chart.performTouchInput { down(center.copy(x = width * 0.5f)); up() }
        rule.waitForIdle()
        val touched = (0..11).map { Dates.shiftMonth(month, -it.toLong()) }.single { shows("Report for ${Words.month(it)}") }
        assertFalse("another month than this one", touched == month)
        assertShows(Words.month(touched), "Saved")
        shoot("overview-chart-touched")
    }

    @Test
    fun aMonthWithoutAnything() {
        open(SmallLedger(today).account("cash", 1_000).spend(50, Dates.monthStart(before)).data())
        assertShows("Nothing recorded this month yet", "Cash flow", "Spending pace")
        assertFalse(shows("Where it went"))
        tap("Previous month", exact = false)
        rule.waitUntil(10_000) { shows("Where it went") }
        tap("Previous month", exact = false)
        rule.waitUntil(10_000) { shows("Your first transaction is from ${Words.month(before)}") }
        assertFalse("no charts of zeros", shows("Cash flow") || shows("Spending pace") || shows("Where it went"))
    }

    @Test
    fun accountsButNothingRecorded() {
        open(SmallLedger(today).account("cash", 1_000).data())
        assertShows("৳1,000", "Across 1 account", "No transactions yet", "Set budgets", "All accounts")
        assertFalse(shows("Cash flow") || shows("Income") || shows("Recent transactions"))
        val nav = alone { OverviewScreen() }
        tap("Add transaction")
        assertEquals(Sheet.NewEntry(), nav.sheets.last().sheet)
    }

    @Test
    fun withoutAnAccountTheFirstSteps() {
        start(SmallLedger(today).data())
        assertShows("Good ", ", Nadia Rahman", "Welcome to Hisab", "1. Add your accounts", "2. Record transactions", "3. Set budgets")
        assertFalse(shows("Total balance"))
        val nav = alone { OverviewScreen() }
        tap("Add your first account")
        assertEquals(Sheet.NewAccount(), nav.sheets.last().sheet)
        tap("From a bank or bKash SMS")
        assertEquals(Screen.Sms, nav.place.screen)
        tap("From a backup")
        assertEquals(Screen.Backup, nav.place.screen)
    }

    @Test
    fun hiddenAmountsAreHiddenEverywhere() {
        app.preferences.hideAmounts.value = true
        open(mixed().budget(ExpenseScope.PERSONAL, 1_000).data())
        val amount = Regex("[৳$€][0-9]")
        val seen = rule.onAllNodes(hasText("", substring = true) or hasContentDescription("", substring = true)).fetchSemanticsNodes().flatMap { node ->
            node.config.filter { it.key.name in listOf("Text", "ContentDescription") }.map { it.value.toString() }
        }.filter { amount.containsMatchIn(it) && "$1 = " !in it }
        assertEquals(emptyList<String>(), seen)
        shoot("overview-hidden")
    }

    // ---- What needs attention ---------------------------------------------------

    private fun rent(daysAgo: Long) = Recurring(
        "rent", EntryType.EXPENSE, 12_000_00, "cash", categoryId = SmallLedger(today).category("Housing"), scope = ExpenseScope.FAMILY, description = "Rent",
        frequency = Frequency.MONTHLY, startDate = Dates.addDays(today, -daysAgo), nextOccurrence = Dates.addDays(today, -daysAgo), createdAt = 1,
    )

    private fun entries() = app.repository.data.value!!.live().transactions

    private fun openOverdue() {
        open(SmallLedger(today).account("cash", 90_000).data().copy(recurring = listOf(rent(200))))
        rule.waitUntil(10_000) { shows("recurring transactions came due since") }
    }

    @Test
    fun longOverdueOnesAreAddedOnlyWhenAsked() {
        openOverdue()
        val due = app.repository.overdue.value!!.count
        assertTrue("more than six months of rent", due in 6..7)
        assertEquals(0, entries().size)
        tap("Add them")
        rule.waitUntil(10_000) { entries().size == due }
        rule.waitUntil(10_000) { !shows("came due since") }
        assertShows("Added $due recurring transactions")
        tap("Undo")
        rule.waitUntil(10_000) { entries().isEmpty() }
    }

    @Test
    fun longOverdueOnesCanBeLeftOut() {
        openOverdue()
        tap("Not these")
        rule.waitUntil(10_000) { !shows("came due since") }
        assertEquals(0, entries().size)
        val next = app.repository.data.value!!.recurring.single().nextOccurrence!!
        assertTrue("it goes on from its next date", next > today)
        assertShows("Left out")
    }

    @Test
    fun waitingMessagesAreOneTapAway() {
        open(mixed().data())
        assertFalse(shows("from your phone"))
        app.repository.bringBack(listOf(WaitingSms("a", "One", "bKash", 1)))
        rule.waitForIdle()
        assertShows("1 message from your phone needs a look")
        app.repository.bringBack(listOf(WaitingSms("b", "Two", "bKash", 2)))
        val nav = alone { OverviewScreen() }
        tap("2 messages from your phone need a look")
        assertEquals(Screen.Sms, nav.place.screen)
    }

    @Test
    fun aLostPermissionIsSaid() {
        app.preferences.readsSms.value = true
        open(mixed().data())
        assertShows("Hisab can't read your SMS any more")
        tap("Turn reading off")
        assertFalse(app.preferences.readsSms.value)
        rule.waitUntil(10_000) { !shows("Hisab can't read your SMS any more") }
    }

    @Test
    fun messagesThePhoneHeldBackAreSaidWithWhatToDo() {
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        app.preferences.readsSms.value = true
        app.preferences.lateSms.value = 1
        open(mixed().data())
        assertFalse("one alone can be chance", shows("Bank SMS are added late"))
        app.preferences.lateSms.value = 3
        rule.waitUntil(10_000) { shows("Bank SMS are added late") }
        assertShows("3 messages were added only when you opened it")
        shoot("overview-late")
        tap("What to do")
        assertShows("Let Hisab run in the background", "On this phone")
        shoot("overview-late-help")
        tap("Open the setting")
        assertEquals("Hisab's page in Android's settings", Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity.action)
        assertEquals("seen to: said again only if it goes on", 0, app.preferences.lateSms.value)
        rule.waitUntil(10_000) { !shows("Bank SMS are added late") }
        assertShows("Let Hisab run in the background", "On this phone")
        tap("Close")
        rule.waitUntil(10_000) { !shows("Let Hisab run in the background") }
    }

    @Test
    fun whatIsLateCanBePutOff() {
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        app.preferences.readsSms.value = true
        app.preferences.lateSms.value = 3
        open(mixed().data())
        rule.waitUntil(10_000) { shows("Bank SMS are added late") }
        tap("Not now")
        rule.waitUntil(10_000) { !shows("Bank SMS are added late") }
        app.preferences.lateSms.value = 5
        rule.waitForIdle()
        assertFalse("not for two weeks", shows("Bank SMS are added late"))
        app.preferences.remember("overview.smsLater", today)
        recreate()
        rule.waitUntil(10_000) { shows("Bank SMS are added late") }
    }

    @Test
    fun recordsThatCannotBeReadAreNeverSilent() {
        rule.waitUntil(20_000) { app.repository.data.value != null }
        Store(app).use { store -> repeat(2) { store.writableDatabase.execSQL("INSERT INTO records VALUES ('transaction', 'broken$it', 1, '{broken')") } }
        app.repository.open()
        rule.waitUntil(20_000) { app.repository.unreadable.value == 2 }
        open(mixed().data())
        assertShows("2 records can't be read", "They are kept")
        val nav = alone { OverviewScreen() }
        tap("Restore a copy")
        assertEquals(Screen.Backup, nav.place.screen)
    }

    @Test
    fun damageIsSaidUntilItIsPutAwayForGood() {
        app.getDatabasePath("hisab-damaged.db").apply { parentFile!!.mkdirs() }.writeText("what is left")
        open(mixed().data(), "w392dp-h850dp")
        rule.waitUntil(10_000) { shows("Some of your records may be missing") }
        shoot("overview-damaged")
        tap("Nothing is missing")
        rule.waitUntil(10_000) { !shows("Some of your records may be missing") }
        // The day's copy was left as it was until then.
        rule.waitUntil("a copy is kept again", 10_000) { app.backups.copies.value.isNotEmpty() }
        recreate()
        rule.waitUntil(10_000) { shows("Total balance") }
        assertFalse(shows("Some of your records may be missing"))
        // Said once, it is known on the page for backups too.
        go("backup")
        rule.waitUntil(10_000) { shows("Not backed up yet") }
        assertFalse(shows("once damaged"))
    }

    @Test
    fun theBackupReminderWaitsTwoWeeksWhenPutOff() {
        val many = (1..30).fold(SmallLedger(today).account("cash", 1_000)) { all, _ -> all.spend(1, today) }.data()
        open(many, "w392dp-h850dp")
        assertShows("Nothing is backed up yet")
        tap("Not now")
        rule.waitUntil(10_000) { !shows("Nothing is backed up yet") }
        recreate()
        rule.waitUntil(10_000) { shows("Total balance") }
        assertFalse(shows("Nothing is backed up yet"))
        assertEquals(Dates.addDays(today, 14), app.preferences.recall("overview.backupLater"))
        // Two weeks later.
        app.preferences.remember("overview.backupLater", today)
        recreate()
        rule.waitUntil(10_000) { shows("Nothing is backed up yet") }
    }

    @Test
    fun aBackupThatFailedSaysWhy() {
        app.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE).edit().putString("problem", "Hisab may no longer write there. Choose the place again.").apply()
        open(mixed().data())
        assertShows("Your backup isn't up to date", "Hisab may no longer write there. Choose the place again.")
        val nav = alone { OverviewScreen() }
        tap("Go to Backup")
        assertEquals(Screen.Backup, nav.place.screen)
    }

    @Test
    fun nothingToSayNoCard() {
        open(mixed().data())
        assertNull(app.repository.overdue.value)
        listOf("came due", "can't be read", "may be missing", "from your phone", "backed up", "SMS").forEach { assertFalse(it, shows(it)) }
    }

    /** Whatever the phone's language, figures and dates keep the digits the whole app writes. */
    @Test
    fun aPhoneInBanglaShowsTheSameFigures() {
        val usual = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("bn-BD"))
        try {
            assertEquals("what formatting in the phone's language would write", "\u09EB", "%d".format(5))
            fun noOtherDigits(where: String) {
                val said = rule.onAllNodes(hasText("", substring = true) or hasContentDescription("", substring = true)).fetchSemanticsNodes().flatMap { node -> node.config.map { it.value.toString() } }
                assertTrue(where, said.size > 10)
                assertEquals(where, emptyList<String>(), said.filter { words -> words.any { it in '\u09E6'..'\u09EF' } })
            }
            open(mixed().budget(ExpenseScope.PERSONAL, 1_000).data(), "bn-rBD-$tall")
            assertShows("৳15,730", "48.5%", Words.long(today), "55% used · ৳455 left")
            noOtherDigits("the overview")
            go("budgets")
            rule.waitUntil(10_000) { shows("A monthly limit for Personal and for Family spending.") }
            assertShows("৳545 of ৳1,000", "55% used · ৳455 left")
            noOtherDigits("Budgets")
            tap("Edit")
            assertShows("Personal budget")
            noOtherDigits("the budget's sheet")
        } finally {
            Locale.setDefault(usual)
        }
    }

    /** The first page must not be what keeps Hisab from opening. */
    @Test
    fun figuresThatCannotBeWorkedOutStayOnTheirPage() {
        open(mixed().data(), "w392dp-h850dp")
        app.desk.clear()
        var broken = true
        alone { Worked("Overview", 1, fit = { it: String -> it.isNotEmpty() }, work = { if (broken) error("no such figure") else "All is well" }) { Text(it) } }
        rule.waitUntil(10_000) { shows("This page couldn't load") }
        assertShows("Your data is safe", "IllegalStateException", "OverviewTest", "Hisab ")
        assertFalse("an error's own words may hold what was typed", shows("no such figure"))
        shoot("overview-failed")
        broken = false
        tap("Try again")
        rule.waitUntil(10_000) { shows("All is well") }
        assertFalse(shows("This page couldn't load"))
    }

    /** Someone who can't see the charts hears their figures. */
    @Test
    fun theChartsSayTheirFigures() {
        open(mixed().data())
        assertShows(
            "Income and spending by month. ${Words.month(before)}: income ৳500, spending ৳0. ${Words.month(month)}: income ৳2,225, spending ৳1,145.",
            "In all of ${Words.month(before)}: ৳0.",
        )
    }
}
