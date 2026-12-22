package io.github.fr_ost.hisab.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsStatus
import io.github.fr_ost.hisab.phone.PhoneTest
import io.github.fr_ost.hisab.phone.SmsReading
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The ledger in the phone's storage: a damaged file, a record that can't be read, a phone without room. */
class StoreTest : PhoneTest() {
    private val database: File get() = app.getDatabasePath(Store.NAME)
    private val damaged get() = File(database.parentFile, "hisab-damaged.db")

    /** From now on nothing can be written (but deleted), as on a phone without any room. */
    private fun full(table: String = "records") = app.store.writableDatabase.execSQL("CREATE TRIGGER no_room_$table BEFORE INSERT ON $table BEGIN SELECT RAISE(ABORT, 'database or disk is full'); END")

    private fun roomAgain(table: String = "records") = app.store.writableDatabase.execSQL("DROP TRIGGER no_room_$table")

    private fun Outcome.problem(): String? = (this as? Outcome.Refused)?.message

    private fun add(id: String): Outcome = app.repository.edit { listOf(entry(id)) }

    private val there: Set<String> get() = app.repository.data.value!!.live().transactions.map { it.id }.toSet()

    // ---- Damage --------------------------------------------------------------------

    /** Overwrite the file's pages after the first, as failing storage does. */
    private fun damage(from: Long = 4096) {
        RandomAccessFile(database, "rw").use { file ->
            file.seek(from)
            file.write(ByteArray((file.length() - from).toInt()) { 0x5a })
        }
    }

    @Test
    fun aDamagedFileIsSetAsideAndHisabStartsAfresh() {
        begin()
        app.store.close()
        damage(from = 0)
        val again = Repository(app, app.preferences, Store(app))
        val data = runBlocking { again.loaded() }
        assertTrue(data.isEmpty())
        assertNull(again.problem.value)
        assertTrue(again.wasDamaged())
        assertTrue("What is left of it is kept", damaged.length() > 0)
        // It works, and says so until a backup has been restored.
        again.startFresh("Rafi", "BDT")
        assertFalse(Repository(app, app.preferences, Store(app)).let { runBlocking { it.loaded() } }.isEmpty())
        assertTrue(again.wasDamaged())
        val backup = Backup.read(Backup.write(small(), Dates.today(), 0, "test"))
        runBlocking { again.restore(backup as Backup.Read.Ok) }
        assertFalse(again.wasDamaged())
        assertFalse(damaged.exists())
    }

    /** The first page is sound, what comes after it isn't: Android 8 notices that as it opens the file, and doesn't say so plainly. */
    @Test
    @Config(sdk = [26, 36])
    fun aFileDamagedAfterItsFirstPageIsSetAsideToo() {
        begin()
        app.store.close()
        damage()
        val again = Repository(app, app.preferences, Store(app))
        assertTrue(runBlocking { again.ready() })
        assertNull(again.problem.value)
        assertTrue(again.data.value!!.isEmpty())
        assertTrue(again.wasDamaged())
        assertTrue("What is left of it is kept", damaged.length() > 0)
        again.startFresh("Rafi", "BDT")
        assertFalse(Repository(app, app.preferences, Store(app)).let { runBlocking { it.loaded() } }.isEmpty())
    }

    @Test
    @Config(sdk = [26, 36])
    fun damageWhileHisabRunsLosesNothing() {
        val before = begin(bigLedger(400))
        app.repository.dealtWith(listOf("An advert"), skip = true)
        app.store.close()
        damage()
        assertNull(add("Tea").problem())
        assertTrue("Tea" in there)
        // The new file holds everything, also what was only in memory.
        val written = Store(app)
        val loaded = written.load()
        assertEquals(before.transactions.map { it.id }.toSet() + "Tea", loaded.data.transactions.map { it.id }.toSet())
        assertEquals(before.accounts, loaded.data.accounts)
        assertEquals(1, written.skipped().size)
        assertEquals(0, loaded.unreadable)
        // So nothing was lost, and nothing has to be said.
        assertFalse(app.repository.wasDamaged())
    }

    /** Storage that fails does so again. This time everything is still in memory, but not what the first damage took. */
    @Test
    fun damageThatTookNothingDoesNotHideTheOneBefore() {
        begin()
        app.store.close()
        damage(from = 0)
        val store = Store(app)
        val again = Repository(app, app.preferences, store)
        runBlocking { again.loaded() }
        damaged.setLastModified(damaged.lastModified() - DAY)
        val mark = again.damagedAt()
        val left = damaged.readBytes()
        assertNotNull(mark)
        for (name in listOf("Rafi", "Karim")) {
            again.startFresh(name, "BDT")
            store.close()
            damage(from = 0)
        }
        again.startFresh("Rahim", "BDT")
        assertEquals("What the first one took is still missing", mark, again.damagedAt())
        assertTrue("What is left of it is kept", left.contentEquals(damaged.readBytes()))
        assertEquals("Rahim", Store(app).load().data.settings.displayName)
        // One that does take something is another one.
        store.close()
        damage(from = 0)
        val later = Repository(app, app.preferences, Store(app))
        assertTrue(runBlocking { later.loaded() }.isEmpty())
        assertTrue(later.damagedAt()!! > mark!!)
        runBlocking { later.restore(Backup.read(Backup.write(small(), Dates.today(), 0, "test")) as Backup.Read.Ok) }
        assertNull(later.damagedAt())
        assertEquals(emptyList<String>(), database.parentFile!!.list()!!.filter { "damaged" in it })
    }

    /** A message that has to wait is the first to come upon the damage. */
    @Test
    @Config(sdk = [26, 36])
    fun damageThatAMessageComesUponLosesNothing() {
        val before = begin(bigLedger(400))
        fun sms(amount: Int) = IncomingSms("NEWBANK", "Your A/C XX123 is debited by BDT $amount.00 at SHWAPNO.", System.currentTimeMillis())
        app.repository.receive(listOf(sms(500)))
        assertEquals(1, app.repository.waiting.value.size)
        app.store.close()
        damage()
        // Where it couldn't be kept, it is read again later.
        runCatching { app.repository.receive(listOf(sms(600))) }
        app.repository.receive(listOf(sms(600)))
        assertEquals(2, app.repository.waiting.value.size)
        val written = Store(app)
        assertEquals(2, written.waiting().size)
        assertEquals("Everything is still in memory, and Hisab may be stopped any moment", before, written.load().data)
        assertFalse(app.repository.wasDamaged())
    }

    /** Someone restores a backup because the phone's storage is failing. */
    @Test
    fun aBackupIsRestoredOverADamagedFile() {
        begin(bigLedger(400))
        app.repository.dealtWith(listOf("An advert"), skip = true)
        app.repository.receive(listOf(IncomingSms("NEWBANK", "Your A/C XX123 is debited by BDT 500.00 at SHWAPNO.", System.currentTimeMillis())))
        assertEquals(1, app.repository.waiting.value.size)
        app.store.close()
        damage()
        runBlocking { app.repository.restore(Backup.read(Backup.write(small(), Dates.today(), 0, "test")) as Backup.Read.Ok) }
        assertEquals(3, there.size)
        val written = Store(app)
        assertEquals(app.repository.data.value, written.load().data)
        // The messages aren't in a backup, and stay.
        assertEquals(1, written.waiting().size)
        assertEquals(1, written.skipped().size)
        assertFalse(app.repository.wasDamaged())
    }

    @Test
    fun readingAgainFindsTheSameAndLosesNothingToDamage() {
        val before = begin()
        runBlocking { app.repository.open().join() }
        assertEquals(before, app.repository.data.value)
        app.store.close()
        damage(from = 0)
        runBlocking { app.repository.open().join() }
        assertEquals(before, app.repository.data.value)
        assertEquals(before, Store(app).load().data)
        assertFalse(app.repository.wasDamaged())
    }

    @Test
    fun aRecordThatCannotBeReadIsKeptAndCounted() {
        val before = begin()
        val broken = "{\"id\":\"broken\",\"amount\":"
        app.store.writableDatabase.insertOrThrow("records", null, ContentValues().apply { put("kind", "transaction"); put("id", "broken"); put("updated_at", 5); put("body", broken) })
        // One of a kind this version doesn't know isn't Hisab's loss.
        app.store.writableDatabase.insertOrThrow("records", null, ContentValues().apply { put("kind", "goal"); put("id", "later"); put("updated_at", 5); put("body", "{}") })
        runBlocking { app.repository.open().join() }
        assertEquals(1, app.repository.unreadable.value)
        assertEquals(before, app.repository.data.value)
        add("Tea")
        assertEquals("It is still there, for a version that can read it", broken, body("broken"))
    }

    private fun body(id: String): String? = app.store.readableDatabase.rawQuery("SELECT body FROM records WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) it.getString(0) else null }

    // ---- A phone without room -----------------------------------------------------------

    @Test
    fun withoutRoomAChangeIsRefusedAndNothingIsChanged() {
        val before = begin()
        full()
        assertEquals("Couldn't save: this phone's storage may be full. Nothing was changed.", add("Tea").problem())
        assertEquals(before, app.repository.data.value)
        assertEquals(before, Store(app).load().data)
        roomAgain()
        assertNull(add("Tea").problem())
        assertEquals(before.transactions.map { it.id }.toSet() + "Tea", there)
    }

    @Test
    fun aDatabaseThatMayNotGrowSaysTheSame() {
        begin()
        app.store.writableDatabase.maximumSize = database.length()
        val large = entry("Tea").copy(notes = "x".repeat(400_000))
        assertEquals("Couldn't save: this phone's storage may be full. Nothing was changed.", app.repository.edit { listOf(large) }.problem())
        assertFalse("Tea" in there)
    }

    @Test
    fun aRestoreWithoutRoomChangesNothing() {
        val before = begin()
        val other = small().copy(transactions = listOf(entry("From the backup")))
        val backup = Backup.read(Backup.write(other, Dates.today(), 0, "test")) as Backup.Read.Ok
        full()
        val error = runCatching { runBlocking { app.repository.restore(backup) } }.exceptionOrNull()
        assertNotNull(error)
        assertEquals(before, app.repository.data.value)
        assertEquals(before, Store(app).load().data)
    }

    @Test
    fun aMessageThatCannotBeAddedWaitsForThePerson() {
        begin()
        full()
        val sms = IncomingSms("bKash", "You have received Tk 500.00 from 01700000000. Fee Tk 0.00. Balance Tk 5,100.00. TrxID ABC123XYZ9 at 01/06/2026 10:15", System.currentTimeMillis())
        assertEquals(listOf(Received.Review), app.repository.receive(listOf(sms)))
        assertEquals(listOf(sms.body), app.repository.waiting.value.map { it.text })
        // Without room for that either, whoever handed it in is told: it must be read again later.
        app.repository.dealtWith(listOf(sms.body))
        full("inbox")
        assertTrue(runCatching { app.repository.receive(listOf(sms)) }.exceptionOrNull() is IOException)
        roomAgain()
        roomAgain("inbox")
        assertTrue(app.repository.receive(listOf(sms)).single() is Received.Added)
    }

    @Test
    fun withoutRoomNothingIsSortedAndWhoeverAskedIsTold() {
        begin()
        val texts = listOf("Pay Tk 500 now", "Pay Tk 600 now")
        texts.forEachIndexed { index, text -> app.store.keep(WaitingSms(SmsImport.fingerprint(text), text, "CityBank", index.toLong())) }
        runBlocking { app.repository.open().join() }
        full("skipped")
        assertTrue(runCatching { app.repository.dealtWith(texts, skip = true) }.exceptionOrNull() is SQLiteException)
        assertEquals("They are still there, so they still show", 2, app.repository.waiting.value.size)
        full("inbox")
        val gone = app.repository.ignoreSender("CityBank")
        assertEquals(0, app.repository.waiting.value.size)
        assertTrue(runCatching { app.repository.readSender("CityBank", gone) }.exceptionOrNull() is SQLiteException)
        assertTrue("Taking it back didn't work, so its messages aren't read either", app.preferences.ignores("CityBank"))
        assertTrue(runCatching { app.repository.bringBack(gone) }.exceptionOrNull() is SQLiteException)
        assertEquals(0, app.repository.waiting.value.size)
        roomAgain("skipped")
        roomAgain("inbox")
        app.repository.readSender("CityBank", gone)
        assertEquals(2, app.repository.waiting.value.size)
        assertFalse(app.preferences.ignores("CityBank"))
    }

    @Test
    fun whatIsAddedStaysAddedWhenThereIsNoRoomToNoteIt() {
        val before = begin()
        val text = "You have received Tk 500.00 from 01700000000. Fee Tk 0.00. Balance Tk 5,100.00. TrxID ABC123XYZ9 at ${Dates.today().split('-').reversed().joinToString("/")} 00:01"
        app.store.keep(WaitingSms(SmsImport.fingerprint(text), text, "bKash", System.currentTimeMillis()))
        runBlocking { app.repository.open().join() }
        app.store.writableDatabase.execSQL("CREATE TRIGGER no_change BEFORE DELETE ON inbox BEGIN SELECT RAISE(ABORT, 'database or disk is full'); END")
        fun item() = SmsImport.build(text, app.repository.data.value!!, Dates.today(), emptyMap())
        val result = app.repository.addSms(item()).first
        assertEquals(result.error, SmsStatus.ADDED, result.status)
        assertEquals("It still waits", 1, app.repository.waiting.value.size)
        assertEquals("Another time adds nothing", SmsStatus.EXISTS, app.repository.addSms(item()).first.status)
        assertEquals(before.transactions.size + 1, there.size)
        app.store.writableDatabase.execSQL("DROP TRIGGER no_change")
        app.repository.addSms(item())
        assertEquals(0, app.repository.waiting.value.size)
    }

    @Test
    fun aPhoneThatDoesNotGiveTheRecordsSaysSoAndIsAskedAgain() {
        begin()
        app.store.close()
        // A folder where the file should be: it can be neither opened nor made.
        val aside = File(database.parentFile, "aside")
        database.renameTo(aside)
        database.mkdirs()
        File(database, "full").writeText("x")
        val again = Repository(app, app.preferences, Store(app))
        until("what is wrong") { again.problem.value != null }
        assertNull(again.data.value)
        assertFalse(runBlocking { again.ready() })
        assertTrue("An empty ledger must not be taken for it", again.edit { listOf(entry("Tea")) } is Outcome.Refused)

        database.deleteRecursively()
        aside.renameTo(database)
        assertTrue(runBlocking { again.ready() })
        assertNull(again.problem.value)
        assertEquals(3, again.data.value!!.transactions.size)
    }

    // ---- Messages that have just come -----------------------------------------------------

    @Test
    fun messagesThatCameAreKeptUntilTheyAreRead() {
        val messages = (1..130).map { IncomingSms("bKash", "Message $it", it.toLong()) }
        app.store.arrive(messages)
        app.store.close()
        val store = Store(app)
        val first = store.arrived()
        assertEquals("Read in portions, in the order they came", messages.take(100), first.map { it.message })
        store.read(first)
        store.arrive(listOf(IncomingSms("Nagad", "One more", 0)))
        assertEquals(messages.drop(100) + IncomingSms("Nagad", "One more", 0), store.arrived().map { it.message })
        store.wipe()
        assertEquals(0, store.arrived().size)
    }

    @Test
    fun theOldestWaitingMessagesGiveWay() {
        val store = app.store
        assertTrue("What the first look at the inbox finds has room", Store.MAX_WAITING > SmsReading.MAX_RECENT)
        store.bringBack((1..Store.MAX_WAITING + 4).map { WaitingSms("f$it", "Message $it", "bKash", it.toLong()) })
        store.keep(WaitingSms("newest", "Message ${Store.MAX_WAITING + 5}", "bKash", Store.MAX_WAITING + 5L))
        val waiting = store.waiting()
        assertEquals(Store.MAX_WAITING, waiting.size)
        assertEquals("Message ${Store.MAX_WAITING + 5}", waiting.first().text)
        assertEquals("Message 6", waiting.last().text)
    }

    @Test
    fun wipingLeavesNothingInTheFile() {
        begin(LedgerData(settings = small().settings, accounts = small().accounts, categories = Edits.starterCategories(0), transactions = listOf(entry("Very private"))))
        app.repository.wipe()
        assertTrue(app.repository.data.value!!.isEmpty())
        val left = database.parentFile!!.walk().filter { it.isFile }.filter { "Very private" in it.readText(Charsets.ISO_8859_1) }.toList()
        assertEquals(emptyList<File>(), left)
        // And it can begin again at once.
        assertNull(app.repository.startFresh("Mina", "BDT").problem())
        assertEquals("Mina", Store(app).load().data.settings.displayName)
        SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { assertEquals(4, it.version) }
    }
}
