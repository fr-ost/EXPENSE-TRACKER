package io.github.fr_ost.hisab.phone

import android.Manifest
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.TextView
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.FakeDocuments
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.data.Repository
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.data.bigLedger
import io.github.fr_ost.hisab.ui.theme.ThemeChoice
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.Shadows.shadowOf

/** "Erase everything": nothing recorded stays anywhere on the phone, and Hisab works right after it as if just installed. */
class StartOverTest : PhoneTest() {
    @get:Rule val temporary = TemporaryFolder()
    private val trace = "Zebra crossing"

    /** Every file of Hisab's that holds the trace, compressed or not. */
    private fun traces(): List<String> = app.dataDir.walkTopDown().filter { it.isFile }.filter { file ->
        val bytes = file.readBytes()
        val plain = runCatching { GZIPInputStream(bytes.inputStream()).use { it.readBytes() } }.getOrDefault(bytes)
        trace in plain.toString(Charsets.UTF_8) || trace in plain.toString(Charsets.UTF_16LE)
    }.map { it.path }.toList()

    private fun preferences(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE).all.keys

    @Test
    fun nothingStays() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val widget = widgets.createWidget(HomeWidget::class.java, R.layout.widget)
        begin(small().let { ledger -> ledger.copy(transactions = ledger.transactions.map { it.copy(description = trace, notes = trace) }) })
        app.repository.commit(listOf(entry("Tea").copy(description = trace)))
        app.store.arrive(listOf(IncomingSms("bKash", trace, 1)))
        app.store.keep(WaitingSms("a", trace, "bKash", 1))
        app.repository.dealtWith(listOf(trace), skip = true)

        val documents = FakeDocuments.install(temporary.newFolder("storage"))
        documents.put(Backups.FILE_NAME, "")
        runBlocking {
            app.backups.choose(documents.document(Backups.FILE_NAME), isFolder = false).join()
            app.backups.restore(Backup.read(app.repository.backupText("test")) as Backup.Read.Ok)
        }
        app.lock.setPin("2468")
        app.lock.unlock("1111")
        app.preferences.apply {
            theme.value = ThemeChoice.DARK
            hideAmounts.value = true
            readsSms.value = true
            smsReadUntil = 5
            addsCertainSms.value = false
            ignoredSenders.value = setOf(trace)
            trust(trace, "bkash")
            notifyDetails.value = true
            reminder.value = "21:00"
            remember("note", trace)
            rememberAccount(EntryType.EXPENSE, "cash")
        }
        Reminder.schedule(app)
        SmsJob.schedule(app)
        Notifier(app).apply {
            added(listOf(Received.Added(trace, trace, listOf(entry("a")), listOf("a"))))
            waiting(1)
        }
        Files.make(app, "report.csv") { it.writeText(trace) }
        File(app.filesDir, "last-problem.txt").writeText(trace)
        for (damaged in listOf("hisab-damaged.db", "hisab-damaged-before.db")) File(app.getDatabasePath(Store.NAME).parentFile, damaged).writeText(trace)
        runBlocking { app.backups.nothingIsMissing().join() }
        app.desk["pasted"] = trace
        app.opens.value = "sms"
        app.sharedText.value = trace
        assertTrue("There is something to erase: ${traces()}", traces().size >= 5)
        assertTrue(app.backups.copies.value.isNotEmpty() && app.backups.restoredAt.value != null)

        runBlocking { app.startOver() }

        assertEquals(emptyList<String>(), traces())
        assertTrue(app.repository.data.value!!.isEmpty())
        assertEquals(0, app.repository.waiting.value.size)
        assertEquals(0, app.store.arrived().size)
        assertFalse(app.repository.wasDamaged())
        assertEquals(Backups.State(), app.backups.state.value)
        assertEquals(emptyList<Backups.Copy>(), app.backups.copies.value)
        assertNull(app.backups.restoredAt.value)
        assertNull(app.backups.accepted.value)
        assertEquals("The backup itself is the person's own file", true, trace in documents.text(Backups.FILE_NAME))
        assertEquals(0, app.contentResolver.persistedUriPermissions.size)
        assertEquals(AppLock.Method.NONE, app.lock.method)
        assertFalse(app.lock.locked.value)
        assertEquals(ThemeChoice.SYSTEM, app.preferences.theme.value)
        assertNull(app.preferences.lastAccount(EntryType.EXPENSE))
        assertTrue(app.desk.isEmpty() && app.opens.value == null && app.sharedText.value == null)
        assertNull(CrashLog.last(app))
        assertEquals(0, app.getSystemService(NotificationManager::class.java).activeNotifications.size)
        assertEquals(0, alarms(ReminderReceiver::class.java).size)
        assertEquals(0, app.getSystemService(JobScheduler::class.java).allPendingJobs.size)
        until("the widget to follow") { widgets.getViewFor(widget).findViewById<TextView>(R.id.widget_month).text == "Add your first account" }
        // Nothing comes back a moment later either.
        Thread.sleep(300)
        assertEquals(emptyList<String>(), traces())
        assertEquals(0, app.getSystemService(JobScheduler::class.java).allPendingJobs.size)
        assertEquals("Only what a new installation has too", setOf("device"), preferences("hisab") - setOf("theme", "welcoming", "hideAmounts", "sms.auto", "sms.addCertain", "sms.late", "sms.ignored", "notifyDetails", "budgetAlerts"))
        assertEquals(emptySet<String>(), preferences("hisab.backup"))
        assertEquals(emptySet<String>(), preferences("hisab.lock"))
    }

    @Test
    fun hisabWorksRightAfterIt() {
        begin()
        app.lock.setPin("2468")
        runBlocking { app.startOver() }
        assertTrue(app.repository.startFresh("Mina", "BDT") is Outcome.Done)
        assertTrue(app.repository.edit { _ -> small().accounts + entry("Bread") } is Outcome.Done)
        until("the book") { app.repository.book.value?.accounts?.size == 2 }
        assertEquals("A new change is backed up again", 1, app.getSystemService(JobScheduler::class.java).allPendingJobs.count { it.id == 7 })
        val documents = FakeDocuments.install(temporary.newFolder("storage"))
        documents.put(Backups.FILE_NAME, "")
        runBlocking { app.backups.choose(documents.document(Backups.FILE_NAME), isFolder = false).join() }
        assertNull(app.backups.state.value.problem)
        assertEquals(listOf("Bread"), (Backup.read(documents.text(Backups.FILE_NAME)) as Backup.Read.Ok).data.transactions.map { it.description })
        app.lock.setPin("1357")
        assertTrue(AppLock(app).locked.value)

        val again = Repository(app, app.preferences, Store(app))
        assertEquals("Mina", runBlocking { again.loaded() }.settings.displayName)
        assertEquals(listOf("Bread"), again.data.value!!.live().transactions.map { it.id })
    }

    /** The ledger was read for a backup already, but its copy of the day not yet written. */
    @Test
    fun aCopyBegunBeforeItIsntWrittenAfterIt() {
        val ledger = bigLedger()
        begin(ledger)
        for (wait in listOf(0L, 10L, 20L, 40L, 60L, 80L, 120L)) {
            app.repository.commit(ledger.records() + entry("Tea $wait"))
            val saving = thread { runBlocking { app.backups.save() } }
            Thread.sleep(wait)
            runBlocking { app.startOver() }
            saving.join()
            assertEquals("After $wait ms", emptyList<Backups.Copy>(), app.backups.copies.value)
            assertFalse("After $wait ms", File(app.filesDir, "copies").exists())
        }
    }

    /** A backup, a copy of the day and messages are under way at that moment: none of them brings anything back. */
    @Test
    fun whatIsUnderWayMeanwhileBringsNothingBack() {
        val documents = FakeDocuments.install(temporary.newFolder("storage"))
        documents.put(Backups.FILE_NAME, "")
        // With so many entries each step of a backup takes long enough to be met in the middle.
        val ledger = bigLedger()
        begin(ledger)
        runBlocking { app.backups.choose(documents.document(Backups.FILE_NAME), isFolder = false).join() }
        for (wait in listOf(0L, 10L, 30L, 60L, 100L, 150L, 250L)) {
            app.preferences.readsSms.value = true
            app.repository.commit(ledger.records() + entry("Tea $wait"))
            val today = Dates.today()
            val texts = (1..20).map { "You have received Tk ${100 + it}.00 from 01700000000. Fee Tk 0.00. Balance Tk ${9000 + it}.00. TrxID AB${it.toString().padStart(8, '0')} at ${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)} 00:01" }
            app.store.arrive(texts.map { IncomingSms("bKash", it, System.currentTimeMillis()) })
            val saving = thread { runBlocking { app.backups.save() } }
            val reading = thread { runBlocking { runCatching { SmsReading.readArrived(app) } } }
            Thread.sleep(wait)
            runBlocking { app.startOver() }
            saving.join()
            reading.join()
            assertTrue("After $wait ms", app.repository.data.value!!.isEmpty())
            assertEquals(emptyList<Backups.Copy>(), app.backups.copies.value)
            assertFalse(File(app.filesDir, "copies").exists())
            assertEquals(0, app.repository.waiting.value.size)
            assertEquals(Backups.State(), app.backups.state.value)
            assertEquals(0, app.getSystemService(NotificationManager::class.java).activeNotifications.size)
        }
    }
}
