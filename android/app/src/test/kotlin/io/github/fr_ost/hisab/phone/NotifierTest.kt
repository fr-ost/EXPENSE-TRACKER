package io.github.fr_ost.hisab.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.data.WaitingSms
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** What Hisab says while it isn't open: how much it gives away, where a tap leads, and Undo. */
class NotifierTest : PhoneTest() {
    private val today = Dates.today()
    private val language = Locale.getDefault()
    private val manager get() = app.getSystemService(NotificationManager::class.java)

    @Before
    fun allow() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @After
    fun languageAsItWas() = Locale.setDefault(language)

    private val shown: List<Notification> get() = manager.activeNotifications.map { it.notification }
    private val Notification.title: String? get() = extras.getCharSequence("android.title")?.toString()
    private val Notification.text: String? get() = extras.getCharSequence("android.text")?.toString()
    private val Notification.opens: String? get() = shadowOf(contentIntent).savedIntent.getStringExtra("open")
    private val titles get() = shown.filter { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.map { it.title }
    private val summaries get() = shown.count { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }

    private fun cashOut(id: Int = 1, amount: Int = 650) =
        "Cash Out Tk $amount.00 to 01912345678 successful. Fee Tk 9.25. Balance Tk 4,000.00. TrxID AC${id.toString().padStart(8, '0')} at ${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)} 00:01"

    private fun receive(vararg texts: String): List<Received> = app.repository.receive(texts.map { IncomingSms("bKash", it, System.currentTimeMillis()) }).also { Notifier(app).added(it) }

    private fun tapUndo(notification: Notification) {
        val intent = shadowOf(notification.actions.single().actionIntent).savedIntent
        assertEquals(UndoReceiver::class.java.name, intent.component!!.className)
        val done = deliver(UndoReceiver(), intent)
        until("Undo to finish") { done.isDone }
    }

    // ---- What they say ---------------------------------------------------------------------

    @Test
    fun anEntryIsSaidWithItsAmountAndOpensOnATap() {
        begin()
        val added = receive(cashOut()).single() as Received.Added
        val notification = shown.single { it.actions != null }
        assertEquals(added.title, notification.title)
        assertTrue(added.title, "৳650" in added.title)
        assertEquals("entry:${added.ids.first()}", notification.opens)
        assertEquals("Undo", notification.actions.single().title)
        assertEquals("What a locked phone shows", "A transaction was added from an SMS", notification.publicVersion.title)
        assertNull(notification.publicVersion.text)
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
    }

    @Test
    fun hiddenAmountsOrALockGiveNothingAway() {
        begin()
        app.preferences.hideAmounts.value = true
        receive(cashOut(1))
        app.preferences.hideAmounts.value = false
        app.lock.setPin("2468")
        receive(cashOut(2, amount = 700))
        assertEquals(List(2) { "A transaction was added from an SMS" }, titles)
        assertEquals(emptyList<String>(), shown.mapNotNull { it.text })
        assertFalse(shown.any { it.extras.toString().contains("650") || it.extras.toString().contains("700") })
        Notifier(app).budget(10, "Personal budget is 90% used", "৳900 of ৳1,000")
        assertTrue("$titles", "One of your budgets is nearly or fully used" in titles)
        assertFalse(shown.any { "900" in it.extras.toString() })

        // Unless the person wants them there.
        app.preferences.notifyDetails.value = true
        manager.cancelAll()
        receive(cashOut(3, amount = 800))
        assertTrue("$titles", "৳800" in titles.single()!!)
    }

    @Test
    fun manyAreOneAndBalancesAreCalledThat() {
        val entry = Received.Added("Spent ৳500", "at a shop", listOf(entry("a")), listOf("a"))
        val balance = Received.Balance("bKash has ৳900", "", listOf(entry("b")))
        val notifier = Notifier(app)
        notifier.added(List(5) { entry })
        assertEquals("5 transactions added from SMS", titles.single())
        assertEquals("activity", shown.first().opens)
        manager.cancelAll()
        notifier.added(List(3) { entry } + balance)
        assertEquals("3 transactions and 1 balance added from SMS", titles.single())
        manager.cancelAll()
        notifier.added(List(4) { balance })
        assertEquals("4 balances updated from SMS", titles.single())
        assertEquals("accounts", shown.first { it.title == "4 balances updated from SMS" }.opens)
        manager.cancelAll()
        // How many gives nothing away; the lines under it would.
        app.preferences.hideAmounts.value = true
        Notifier(app).added(List(5) { entry })
        assertEquals("5 transactions added from SMS", titles.single())
        assertFalse(shown.any { "৳" in it.extras.toString() })
        manager.cancelAll()
        Notifier(app).added(listOf(balance))
        assertEquals("A balance was updated from an SMS", titles.single())
    }

    @Test
    fun aPhoneSetToBanglaShowsTheSameDigits() {
        Locale.setDefault(Locale.forLanguageTag("bn-BD"))
        begin()
        receive(cashOut())
        val said = shown.flatMap { listOfNotNull(it.title, it.text, it.publicVersion?.title) }.joinToString()
        assertTrue(said, "৳650" in said)
        assertFalse(said, said.any { it in '০'..'৯' })
    }

    @Test
    fun withoutThePermissionNothingIsShown() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        begin()
        receive(cashOut())
        assertFalse(Notifier(app).allowed())
        assertEquals(emptyList<Notification>(), shown)
    }

    @Test
    fun theChannelsHavePlainNames() {
        Notifier(app)
        assertEquals(setOf("Added from SMS", "Needs a look", "Budgets", "Daily reminder"), manager.notificationChannels.map { it.name.toString() }.toSet())
        assertTrue(manager.notificationChannels.all { !it.description.isNullOrBlank() })
    }

    // ---- Undo ------------------------------------------------------------------------------

    @Test
    fun undoTakesBackTheEntryItsFeeAndItsBalance() {
        val before = begin()
        receive(cashOut())
        assertEquals(4_000_00L, app.repository.bookNow().summary("bkash")!!.balance)
        val notification = shown.single { it.actions != null }
        tapUndo(notification)
        assertEquals(before.live().transactions, app.repository.data.value!!.live().transactions)
        assertEquals(before.live().checkpoints, app.repository.data.value!!.live().checkpoints)
        assertEquals("With the last of them the one that stands for them all goes too", emptyList<Notification>(), shown)
        // The same message doesn't bring it back.
        app.repository.receive(listOf(IncomingSms("bKash", cashOut(), System.currentTimeMillis())))
        assertEquals(before.live().transactions, app.repository.data.value!!.live().transactions)
    }

    @Test
    fun undoWorksWithHisabClosedAndAfterTheEntryWasChanged() {
        begin()
        receive(cashOut(1), cashOut(2, amount = 700))
        val notification = shown.first { it.actions != null }
        val id = notification.opens!!.removePrefix("entry:")
        app.repository.edit { data -> listOf(data.transactions.first { it.id == id }.copy(description = "Changed since", amount = 123_00L)) }
        tapUndo(notification)
        assertFalse(app.repository.data.value!!.live().transactions.any { it.id == id })
        assertFalse("In the phone's storage too", Store(app).load().data.live().transactions.any { it.id == id })
        assertEquals("The other one is still told of", 1, titles.size)
        assertEquals(1, summaries)
        // Tapped twice, or gone from Hisab already: nothing more happens.
        tapUndo(notification)
        assertEquals(1, titles.size)
    }

    @Test
    fun anUndoThatCannotBeDoneCanBeTappedAgain() {
        begin()
        receive(cashOut())
        val notification = shown.single { it.actions != null }
        app.store.writableDatabase.execSQL("CREATE TRIGGER no_room BEFORE INSERT ON records BEGIN SELECT RAISE(ABORT, 'full'); END")
        tapUndo(notification)
        assertEquals(1, titles.size)
        app.store.writableDatabase.execSQL("DROP TRIGGER no_room")
        tapUndo(notification)
        assertEquals(0, titles.size)
    }

    // ---- When Hisab is opened ------------------------------------------------------------------

    @Test
    fun openingHisabPutsEverythingAwayButTheMessagesThatWait() {
        begin()
        receive(cashOut())
        val notifier = Notifier(app)
        notifier.waiting(2)
        notifier.reminder()
        notifier.budget(10, "Personal budget is 90% used", "")
        assertEquals(4, titles.size)
        notifier.seen()
        assertEquals(listOf("2 SMS need a look"), titles)
        assertEquals("sms", shown.single().opens)
    }

    @Test
    fun theCountFollowsWhatIsDealtWith() {
        begin()
        val texts = listOf("Pay Tk 500 at City Bank", "Pay Tk 600 at City Bank", "Pay Tk 700 at City Bank")
        texts.forEachIndexed { index, text -> app.store.keep(WaitingSms("f$index", text, "CityBank", index.toLong())) }
        runBlocking { app.repository.open().join() }
        Notifier(app).waiting(3)
        app.repository.ignoreSender("Somebody else")
        app.store.forget(listOf("f0", "f1"))
        app.repository.dealtWith(listOf("Something else"))
        until("the count to follow") { titles == listOf("1 SMS needs a look") }
        assertEquals("Without a sound", NotificationCompat.GROUP_KEY_SILENT, shown.single().group)
        app.repository.ignoreSender("CityBank")
        until("it to go") { titles.isEmpty() }
        // Put away by the person, it doesn't come back for a message fewer.
        app.repository.readSender("CityBank", texts.mapIndexed { index, text -> WaitingSms("f$index", text, "CityBank", 0) })
        assertEquals(3, app.repository.waiting.value.size)
        Thread.sleep(100)
        assertEquals(emptyList<String>(), titles)
    }

    // ---- Budgets ----------------------------------------------------------------------------------

    private fun withBudget(spent: Long, budget: Long = 1_000_00L): LedgerData {
        val month = Dates.monthStart(Dates.monthOf(today))
        return small().copy(transactions = listOf(entry("Shoes", spent)), budgets = listOf(Budget(Budget.idOf(ExpenseScope.PERSONAL, month), ExpenseScope.PERSONAL, month, budget)))
    }

    private fun spend(id: String, amount: Long) {
        app.repository.commit(listOf(entry(id, amount)))
        settle()
    }

    /** Until what follows a change (the widget, the budgets) has followed it. */
    private fun settle() {
        until("the book") { app.repository.book.value?.all === app.repository.data.value }
        Thread.sleep(150)
    }

    @Test
    fun aBudgetIsSaidAtEightyPercentAndWhenItIsUsedUpOnceEach() {
        begin(withBudget(500_00L))
        settle()
        assertEquals(emptyList<String>(), titles)
        spend("a", 496_00L)
        assertEquals("Not a hundred: it isn't used up", listOf("Personal budget is 99% used"), titles)
        assertEquals("budgets", shown.single().opens)
        manager.cancelAll()
        spend("b", 1_00L)
        assertEquals("Said already", emptyList<String>(), titles)
        spend("c", 53_00L)
        assertEquals("Personal budget is over by ৳50", titles.single())
        assertTrue(shown.single().text!!.startsWith("৳1,050 of ৳1,000 for "))
        manager.cancelAll()

        // Back under it, and over it again: that is news.
        app.repository.removeEntries(listOf("a", "b", "c"))
        settle()
        spend("d", 500_00L)
        assertEquals(listOf("Personal budget is used up"), titles)
    }

    @Test
    fun turningTheAlertsOnSaysNothingAboutWhatWasReachedBefore() {
        app.preferences.budgetAlerts.value = false
        begin(withBudget(900_00L))
        settle()
        assertEquals(emptyList<String>(), titles)
        app.preferences.budgetAlerts.value = true
        Alerts.reset(app)
        spend("a", 1_00L)
        assertEquals(emptyList<String>(), titles)
        spend("b", 200_00L)
        assertEquals(1, titles.size)
    }

    @Test
    fun aRestoredBackupIsNoNewsAboutBudgets() {
        begin()
        settle()
        val text = Backup.write(withBudget(2_000_00L), today, System.currentTimeMillis(), "test")
        runBlocking { app.backups.restore(Backup.read(text) as Backup.Read.Ok) }
        settle()
        assertEquals(emptyList<String>(), titles)
        assertNotNull(app.repository.data.value!!.live().budgets.single())
        assertTrue(app.repository.edit { listOf(entry("Tea")) } is Outcome.Done)
        settle()
        assertEquals(emptyList<String>(), titles)
    }

    @Test
    fun theWayInFromANotificationIsHisabsOwnWindow() {
        Notifier(app).reminder()
        val intent = shadowOf(shown.single().contentIntent).savedIntent
        assertEquals("io.github.fr_ost.hisab.MainActivity", intent.component!!.className)
        assertEquals("new", intent.getStringExtra("open"))
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
