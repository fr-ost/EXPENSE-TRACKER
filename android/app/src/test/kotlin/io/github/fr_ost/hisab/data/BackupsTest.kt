package io.github.fr_ost.hisab.data

import android.app.job.JobScheduler
import android.content.Context
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.phone.PhoneTest
import io.github.fr_ost.hisab.ui.backup.backupIn
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Backups into a place the person chose, the copies on the phone, and restoring. */
class BackupsTest : PhoneTest() {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var documents: FakeDocuments
    private val backups get() = app.backups
    private val today = Dates.today()
    private val dated = Backups.fileName(today)

    @Before
    fun storageApp() {
        documents = FakeDocuments.install(temporary.newFolder("storage"))
    }

    private fun chooseFile(name: String = Backups.FILE_NAME) = runBlocking {
        if (name !in documents.names()) documents.put(name, "")
        backups.choose(documents.document(name), isFolder = false).join()
    }

    private fun chooseFolder() = runBlocking { backups.choose(documents.tree, isFolder = true).join() }

    private fun add(id: String) = app.repository.commit(listOf(entry(id)))

    private fun save(again: Boolean = false, over: Boolean = false): String? = runBlocking { backups.save(again, over) }

    private fun copy() = entries(copyText(backups.copies.value.single()))

    /** The phone's storage damages the records, some days ago or just now. */
    private fun damage(daysAgo: Int = 0) = app.getDatabasePath("hisab-damaged.db").run {
        writeText("what is left")
        setLastModified(System.currentTimeMillis() - daysAgo * DAY)
    }

    /** The transactions in a backup, after checking that it is one, whole and right. */
    private fun entries(text: String): Set<String> {
        val read = Backup.read(text)
        assertTrue("Not a whole backup ($read): ${text.take(80)}", read is Backup.Read.Ok)
        assertEquals(emptyList<Any>(), (read as Backup.Read.Ok).differences)
        return read.data.transactions.map { it.description }.toSet()
    }

    private val first = setOf("Lunch", "Rice", "")

    // ---- A file ------------------------------------------------------------------

    @Test
    fun aChosenFileHoldsTheLedgerAndFollowsIt() {
        begin()
        chooseFile()
        assertEquals(first, entries(documents.text(Backups.FILE_NAME)))
        val state = backups.state.value
        assertEquals(Backups.FILE_NAME, state.place?.name)
        assertNull(state.problem)
        assertFalse(state.saving)
        assertNotNull(state.savedAt)
        assertEquals(1, app.contentResolver.persistedUriPermissions.size)

        add("Tea")
        assertNull(save())
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))

        // Nothing has changed since: the file is left alone.
        val writes = documents.writes
        assertNull(save())
        assertEquals(writes, documents.writes)
        save(again = true)
        assertTrue(documents.writes > writes)
    }

    @Test
    fun nothingIsWrittenBeforeAnythingIsRecorded() {
        runBlocking { app.repository.loaded() }
        documents.put("old.json", "something else")
        chooseFile("old.json")
        assertEquals("something else", documents.text("old.json"))

        // A name and the starter categories are no ledger yet: they never replace what a file holds.
        assertTrue(app.repository.startFresh("Rafi", "BDT") is Outcome.Done)
        assertNull(save())
        assertEquals("something else", documents.text("old.json"))
    }

    @Test
    fun aLongerOldFileLeavesNothingBehind() {
        begin()
        documents.put(Backups.FILE_NAME, "x".repeat(200_000))
        chooseFile()
        assertEquals(first, entries(documents.text(Backups.FILE_NAME)))
        // Also for a storage app that knows only one of the ways to empty it.
        documents.modes = setOf("r", "rwt")
        documents.put(Backups.FILE_NAME, "x".repeat(200_000))
        add("Tea")
        assertNull(save())
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aPlaceThatNeverEmptiesAFileKeepsItsGoodBackup() {
        begin()
        chooseFile()
        repeat(30) { add("Tea $it") }
        assertNull(save())
        val long = documents.text(Backups.FILE_NAME)
        // Now the backup becomes shorter, and this storage app leaves the rest of the old one behind it.
        documents.keepsTheRest = true
        app.repository.removeEntries((0 until 30).map { "Tea $it" })
        val problem = save()
        assertNotNull(problem)
        assertEquals(problem, backups.state.value.problem)
        assertEquals(long, documents.text(Backups.FILE_NAME))
    }

    @Test
    fun aFullDiskNeverCostsTheGoodBackup() {
        begin()
        chooseFile()
        val good = documents.text(Backups.FILE_NAME)
        val savedAt = backups.state.value.savedAt
        add("Tea")
        documents.failsHalfWay = 3
        assertNotNull(save())
        assertEquals(good, documents.text(Backups.FILE_NAME))
        assertNotNull(backups.state.value.problem)
        assertEquals(savedAt, backups.state.value.savedAt)

        // There is room again.
        documents.failsHalfWay = 0
        assertNull(save())
        assertNull(backups.state.value.problem)
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun stoppedInTheMiddleOfWritingItIsWrittenAgain() {
        begin()
        chooseFile()
        val change = app.repository.commit(listOf(entry("Tea")))
        documents.killsHalfWay = true
        assertTrue(runCatching { save() }.exceptionOrNull() is FakeDocuments.Killed)
        // Hisab starts again, and the change is taken back: the ledger is the one of the last good backup.
        documents.killsHalfWay = false
        app.repository.undo(change)
        val restarted = Backups(app, app.repository)
        assertNull(runBlocking { restarted.save() })
        assertEquals(first, entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aStorageAppThatShowsTheNewFileALittleLater() {
        begin()
        chooseFile()
        add("Tea")
        documents.showsAfter = 2
        assertNull(save())
        assertNull(backups.state.value.problem)
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aPermissionTakenBackIsSaidOnceAndGivenAgain() {
        begin()
        chooseFile()
        documents.refuses = true
        add("Tea")
        assertEquals("Hisab may no longer write there. Choose the place again.", save())
        assertNotNull(backups.state.value.place)
        documents.refuses = false
        chooseFile()
        assertNull(backups.state.value.problem)
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aDeletedBackupIsWrittenAgain() {
        begin()
        chooseFile()
        File(documents.folder, Backups.FILE_NAME).delete()
        app.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE).edit().putLong("savedAt", System.currentTimeMillis() - 2 * DAY).commit()
        // The ledger hasn't changed, but what was written is gone: that is said, not "saved 2 days ago".
        assertEquals("The backup isn't there any more. Choose a place again.", runBlocking { Backups(app, app.repository).save() })
        // One that is still there counts as up to date.
        chooseFile()
        app.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE).edit().putLong("savedAt", System.currentTimeMillis() - 2 * DAY).commit()
        val later = Backups(app, app.repository)
        assertNull(runBlocking { later.save() })
        assertTrue(System.currentTimeMillis() - later.state.value.savedAt!! < DAY)
    }

    @Test
    fun recordsThatCannotBeReadNeverReachTheBackup() {
        begin()
        chooseFile()
        val good = documents.text(Backups.FILE_NAME)
        Store(app).writableDatabase.use { it.execSQL("UPDATE records SET body = '{broken' WHERE id = 'rice'") }
        val repository = Repository(app, app.preferences)
        runBlocking { repository.loaded() }
        assertEquals(1, repository.unreadable.value)
        val later = Backups(app, repository)
        repository.commit(listOf(entry("Tea")))
        val problem = runBlocking { later.save() }
        assertNotNull("Backups stopped, and nothing says so", problem)
        assertEquals(problem, later.state.value.problem)
        assertEquals(good, documents.text(Backups.FILE_NAME))
        // Also not over the copies on this phone.
        assertEquals(first, entries(copyText(later.copies.value.single())))
    }

    @Test
    fun aLedgerBegunAfterDamageDoesNotReplaceTheGoodBackup() {
        begin()
        chooseFile()
        val good = documents.text(Backups.FILE_NAME)
        val copy = copyText(backups.copies.value.single())
        // The phone's storage damaged the records: Hisab begins empty, and the person records something.
        damage()
        val repository = app.repository
        val everything = repository.data.value!!.live()
        repository.commit((everything.transactions + everything.accounts).map { it.stamped(0, "", deleted = true) })
        repository.commit(listOf(small().accounts.first(), entry("Tea")))
        val problem = save()
        assertNotNull(problem)
        assertEquals(problem, backups.state.value.problem)
        assertTrue(backups.state.value.held)
        assertEquals(good, documents.text(Backups.FILE_NAME))
        assertEquals(copy, copyText(backups.copies.value.single()))

        // Restored: backups go on.
        val read = Backup.read(good) as Backup.Read.Ok
        runBlocking { backups.restore(read) }
        assertNull(save())
        assertNull(backups.state.value.problem)
        assertEquals(first, entries(documents.text(Backups.FILE_NAME)))
    }

    /** The backup of a ledger from the phone before this one, in the storage app. */
    private fun anotherBackup(): String {
        val before = small(now = System.currentTimeMillis() - 400 * DAY)
        return Backup.write(before.copy(transactions = before.transactions + entry("Years ago")), today, System.currentTimeMillis() - DAY, "test")
    }

    @Test
    fun choosingTheFileOfAnotherLedgerDoesNotReplaceIt() {
        begin()
        val another = anotherBackup()
        documents.put(Backups.FILE_NAME, another)
        chooseFile()
        assertTrue(backups.state.value.held)
        assertEquals(
            "There is another backup in it already: 4 transactions, saved on ${Words.medium(Dates.addDays(today, -1))}. Restore that one if you need it.",
            backups.state.value.problem,
        )
        add("Tea")
        assertNotNull(save())
        assertEquals(another, documents.text(Backups.FILE_NAME))

        // "Try again" is the person's word for it.
        assertNull(save(over = true))
        assertFalse(backups.state.value.held)
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
        add("Coffee")
        assertNull(save())
        assertTrue("Coffee" in entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun theSameLedgersOwnBackupIsBroughtUpToDate() {
        val ledger = begin()
        documents.put(Backups.FILE_NAME, Backup.write(ledger, today, System.currentTimeMillis() - DAY, "saved by hand"))
        add("Tea")
        chooseFile()
        assertNull(backups.state.value.problem)
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aFullerBackupOfTheSameLedgerIsNotReplacedUnasked() {
        val ledger = begin()
        val fuller = Backup.write(ledger.copy(transactions = ledger.transactions + entry("Eid shopping")), today, System.currentTimeMillis(), "test")
        documents.put(Backups.FILE_NAME, fuller)
        chooseFile()
        assertTrue(backups.state.value.held)
        assertEquals(fuller, documents.text(Backups.FILE_NAME))

        // Nor later, when there is more here than in it: what is missing here still is.
        app.repository.commit(listOf(entry("Tea"), entry("Coffee"), entry("Bread")))
        assertNotNull(save())
        assertEquals(fuller, documents.text(Backups.FILE_NAME))

        // The person has seen what is in it, and wants the backup there all the same.
        runBlocking { backups.choose(documents.document(Backups.FILE_NAME), isFolder = false, over = true).join() }
        assertNull(backups.state.value.problem)
        assertFalse(backups.state.value.held)
        assertEquals(first + setOf("Tea", "Coffee", "Bread"), entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aBackupThatIsRestoredGoesOnInItsPlace() {
        begin()
        val another = anotherBackup()
        documents.put(Backups.FILE_NAME, another)
        chooseFile()
        assertTrue(backups.state.value.held)
        runBlocking { backups.restore(Backup.read(another) as Backup.Read.Ok) }
        assertNull(save())
        assertFalse(backups.state.value.held)
        add("Tea")
        assertNull(save())
        assertEquals(first + setOf("Years ago", "Tea"), entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun choosingTheFolderOfAnotherLedgerDoesNotReplaceItsBackups() {
        begin()
        val another = anotherBackup()
        documents.put(dated, another)
        chooseFolder()
        assertTrue(backups.state.value.held)
        assertEquals(listOf(dated), documents.names())
        assertEquals(another, documents.text(dated))
        assertNull(save(over = true))
        assertEquals(first, entries(documents.text(dated)))
    }

    @Test
    fun aBackupThisHisabCannotUseIsNotReplacedUnasked() {
        val ledger = begin()
        val good = Backup.write(ledger, today, System.currentTimeMillis(), "test")
        for (theirs in listOf(good.replace("\"version\":1", "\"version\":2"), good.replace("\"EXPENSE\"", "\"GIFT\""))) {
            assertTrue(Backup.read(theirs) is Backup.Read.Bad)
            documents.put(Backups.FILE_NAME, theirs)
            chooseFile()
            assertTrue("Written over", backups.state.value.held)
            assertEquals(theirs, documents.text(Backups.FILE_NAME))
        }
        // What isn't whole is nobody's backup any more.
        documents.put(Backups.FILE_NAME, good.take(good.length / 2))
        chooseFile()
        assertNull(backups.state.value.problem)
        assertEquals(first, entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aBackupThatCannotBeReadJustNowIsNotReplacedUnasked() {
        begin()
        val another = anotherBackup()
        documents.put(Backups.FILE_NAME, another)
        documents.offline = true
        chooseFile()
        assertTrue(backups.state.value.held)
        assertEquals(another, documents.text(Backups.FILE_NAME))
        // Once it can be read it is said what it is.
        documents.offline = false
        assertTrue(save()!!.startsWith("There is another backup in it already"))
        assertEquals(another, documents.text(Backups.FILE_NAME))

        // A new file is empty, and one of its own is written without a look when there can be none.
        documents.offline = true
        chooseFile("new.json")
        assertNull(backups.state.value.problem)
        add("Tea")
        assertNull(save())
        assertEquals(first + "Tea", entries(documents.text("new.json")))
    }

    /** The phone from before is still used, and the new one goes on in the file it was restored from. */
    @Test
    fun theBackupOfAnotherPhoneInTheSameFileIsNotReplacedUnasked() {
        val ledger = begin()
        chooseFile()
        val theirs = Backup.write(ledger.copy(transactions = ledger.transactions + entry("On the new phone").copy(createdAt = 1_780_000_000_000)), today, System.currentTimeMillis(), "test")
        documents.put(Backups.FILE_NAME, theirs)
        add("Tea")
        assertNotNull(save())
        assertTrue(backups.state.value.held)
        assertEquals(theirs, documents.text(Backups.FILE_NAME))
        assertNotNull("Nor by the next change", save().also { add("Coffee") })
        assertEquals(theirs, documents.text(Backups.FILE_NAME))

        // Asking for a new one is no yes to losing that one.
        assertNotNull(save(again = true))
        assertEquals(theirs, documents.text(Backups.FILE_NAME))

        // The person wants this one there: from then on it is this phone's again.
        assertNull(save(over = true))
        add("Bread")
        assertNull(save())
        assertEquals(first + setOf("Tea", "Coffee", "Bread"), entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun whatThisPhoneWroteIsNeverTakenForAnothers() {
        begin()
        chooseFile()
        add("Tea")
        assertNull(save())
        val earlier = documents.text(Backups.FILE_NAME)
        app.repository.removeEntries(listOf("Tea"))
        assertNull(save())
        // A storage app may go back to a file as it was before, with what has been deleted here since.
        documents.put(Backups.FILE_NAME, earlier)
        add("Coffee")
        assertNull(save())
        assertEquals(first + "Coffee", entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun aBackupThatIsNotWhatWasWrittenAnyMoreIsWrittenAgain() {
        fun twoDaysLater(): String? {
            app.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE).edit().putLong("savedAt", System.currentTimeMillis() - 2 * DAY).commit()
            return runBlocking { Backups(app, app.repository).save() }
        }
        begin()
        chooseFile()
        // The memory card has lost what was in it, and nothing has changed here.
        documents.put(Backups.FILE_NAME, "")
        assertNull(twoDaysLater())
        assertEquals(first, entries(documents.text(Backups.FILE_NAME)))

        documents.put(Backups.fileName(Dates.addDays(today, -1)), documents.text(Backups.FILE_NAME))
        chooseFolder()
        assertEquals(first, entries(documents.text(dated)))
        // The newest is gone; the one of the day before is no reason to say that everything is saved.
        File(documents.folder, dated).delete()
        assertNull(twoDaysLater())
        assertEquals(first, entries(documents.text(dated)))
    }

    // ---- A folder ----------------------------------------------------------------

    /** "Look at that backup": of a day with two files the one that can be used. */
    @Test
    fun theBackupInAFolderIsTheWholeOneOfItsLastDay() {
        fun shown() = runBlocking { backupIn(app, Backups.Place(documents.tree.toString(), "Hisab", isFolder = true)) }?.let { Files.read(app, it) }
        val another = anotherBackup()
        documents.put(Backups.fileName(Dates.addDays(today, -1)), "{}")
        documents.put("holiday.json", "{}")
        documents.put(dated, another)
        assertEquals(another, shown())
        // Stopped while a newer one was written beside it.
        documents.put("hisab-backup-$today.new.json", another.take(500))
        assertEquals(another, shown())
        // None of them: the last one, which then says what is wrong with it.
        documents.put(dated, another.take(400))
        assertEquals(another.take(500), shown())
    }

    @Test
    fun theBackupOfAnotherPhoneInTheSameFolderIsNotReplacedUnasked() {
        val ledger = begin()
        chooseFolder()
        val theirs = Backup.write(ledger.copy(transactions = ledger.transactions + entry("On the new phone").copy(createdAt = 1_780_000_000_000)), today, System.currentTimeMillis(), "test")
        documents.put(dated, theirs)
        add("Tea")
        assertNotNull(save())
        assertTrue(backups.state.value.held)
        assertEquals(listOf(dated), documents.names())
        assertEquals(theirs, documents.text(dated))
        // Its files of other days are in nobody's way.
        File(documents.folder, dated).renameTo(File(documents.folder, Backups.fileName(Dates.addDays(today, -1))))
        assertNull(save())
        assertEquals(first + "Tea", entries(documents.text(dated)))
        assertEquals(2, documents.names().size)
    }

    @Test
    fun whatHidesTheGoodBackupInAFolderDoesNotCostIt() {
        begin()
        val another = anotherBackup()
        // The phone from before was stopped while it wrote; or its clock was set years ahead once.
        for (beside in listOf("hisab-backup-$today.new.json" to another.take(500), Backups.fileName(Dates.addDays(today, 3000)) to "{}")) {
            documents.names().forEach { File(documents.folder, it).delete() }
            documents.put(beside.first, beside.second)
            documents.put(dated, another)
            chooseFolder()
            assertTrue("Beside ${beside.first}", backups.state.value.held)
            assertEquals(another, documents.text(dated))
        }
    }

    @Test
    fun aFolderHoldsAFileForEachDayTheNewestTen() {
        begin()
        val days = (1..14).map { Backups.fileName(Dates.addDays(today, -it.toLong())) }
        days.forEach { documents.put(it, "{}") }
        documents.put("holiday.jpg", "not Hisab's")
        documents.put("hisab-backup.json", "made by hand")
        chooseFolder()
        assertEquals((days.take(9) + dated + "holiday.jpg" + "hisab-backup.json").sorted(), documents.names())
        assertEquals(first, entries(documents.text(dated)))

        // Today's is rewritten, not joined by others.
        repeat(3) {
            add("Tea $it")
            assertNull(save())
        }
        assertEquals(10, documents.names().count { it.startsWith("hisab-backup-") })
        assertTrue("Tea 2" in entries(documents.text(documents.names().last { it.startsWith("hisab-backup-$today") })))
    }

    @Test
    fun aFullDiskLeavesTheFolderAsItWas() {
        begin()
        chooseFolder()
        val good = documents.text(dated)
        add("Tea")
        documents.failsHalfWay = 3
        assertNotNull(save())
        assertEquals(listOf(dated), documents.names())
        assertEquals(good, documents.text(dated))
        documents.failsHalfWay = 0
        assertNull(save())
        assertEquals(first + "Tea", entries(documents.text(documents.names().single())))
    }

    @Test
    fun aFolderKilledInTheMiddleStillHasTheWholeFile() {
        begin()
        chooseFolder()
        add("Tea")
        documents.killsHalfWay = true
        assertTrue(runCatching { save() }.exceptionOrNull() is FakeDocuments.Killed)
        assertTrue("No whole backup of today is left", documents.names().any { Backup.read(documents.text(it)) is Backup.Read.Ok })
        documents.killsHalfWay = false
        assertNull(save())
        // What the stopped writing left is cleaned up.
        assertEquals(first + "Tea", entries(documents.text(documents.names().single())))
    }

    @Test
    fun aFolderInAnAppThatCanNeitherRenameNorDelete() {
        begin()
        documents.renames = false
        chooseFolder()
        repeat(3) {
            add("Tea $it")
            assertNull(save())
            assertTrue(documents.names().toString(), documents.names().any { name -> "Tea $it" in entries(documents.text(name)) })
        }
        assertEquals(1, documents.names().size)
        documents.deletes = false
        add("Coffee")
        assertNull(save())
        assertTrue(documents.names().any { name -> "Coffee" in entries(documents.text(name)) })
    }

    /** Years of messages on a small phone: nobody looks on, and Hisab would be stopped again at every change. */
    @Test
    fun aPhoneWithoutEnoughMemoryForItSaysSo() {
        begin()
        chooseFile()
        assertNull(save())
        add("Tea")
        documents.beforeWriting = { throw OutOfMemoryError() }
        assertTrue("memory" in save().orEmpty())
        assertFalse(backups.state.value.saving)
        documents.beforeWriting = {}
        assertNull(save())
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
    }

    // ---- After the phone's storage damaged the records ---------------------------------

    @Test
    fun theDamagedLedgerIsBackedUpOnceThePersonSaysSo() {
        begin()
        chooseFile()
        damage()
        add("Tea")
        assertNotNull(save())
        // Asking for a new one is no yes to losing that one.
        assertNotNull(save(again = true))
        assertEquals(first, entries(documents.text(Backups.FILE_NAME)))
        assertTrue(backups.state.value.held)

        assertNull(save(over = true))
        assertFalse(backups.state.value.held)
        // From then on by itself again, but the copy here from before the damage is still there.
        add("Coffee")
        assertNull(save())
        assertEquals(first + "Tea" + "Coffee", entries(documents.text(Backups.FILE_NAME)))
        assertEquals(first, copy())
        assertTrue(backups.asksAboutDamage())
    }

    @Test
    fun nothingIsMissingSettlesItForTheCopiesAndTheBackup() {
        begin()
        chooseFile()
        damage(daysAgo = 3)
        add("Tea")
        assertNotNull(save())
        assertTrue(backups.asksAboutDamage())
        runBlocking { backups.nothingIsMissing().join() }
        assertFalse(backups.asksAboutDamage())
        assertNull(backups.state.value.problem)
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
        assertEquals(first + "Tea", copy())

        // Also after Hisab was closed; until it happens again.
        add("Coffee")
        val later = Backups(app, app.repository)
        assertFalse(later.asksAboutDamage())
        assertNull(runBlocking { later.save() })
        assertEquals(first + "Tea" + "Coffee", entries(documents.text(Backups.FILE_NAME)))
        damage()
        assertTrue(later.asksAboutDamage())
        app.repository.commit(listOf(entry("Bread")))
        assertNotNull(runBlocking { later.save() })
        assertEquals(first + "Tea" + "Coffee", entries(documents.text(Backups.FILE_NAME)))
        assertEquals(first + "Tea" + "Coffee", entries(copyText(later.copies.value.single())))
    }

    @Test
    fun whatThePersonSaidIsWholeIsKeptWhateverBecomesOfThePlace() {
        begin()
        chooseFile()
        damage()
        add("Tea")
        assertNotNull(save())
        // "Nothing is missing", said while the storage app is in trouble.
        documents.failsHalfWay = 100
        runBlocking { backups.nothingIsMissing().join() }
        assertNotNull(backups.state.value.problem)
        add("Coffee")
        assertNotNull(save())
        assertEquals(first + "Tea" + "Coffee", copy())
        documents.failsHalfWay = 0
        // "Stop": there are only the copies on this phone now.
        backups.forget()
        add("Bread")
        assertNull(save())
        assertEquals(first + setOf("Tea", "Coffee", "Bread"), copy())

        // It was about that damage only.
        damage(daysAgo = 3)
        add("Water")
        assertNull(save())
        assertFalse("Water" in copy())
    }

    @Test
    fun withoutAPlaceTheCopyFromBeforeTheDamageStays() {
        begin()
        assertNull(save())
        damage()
        add("Tea")
        assertNull(save(again = true))
        assertEquals(first, copy())
        runBlocking { backups.nothingIsMissing().join() }
        add("Coffee")
        assertNull(save())
        assertEquals(first + "Tea" + "Coffee", copy())
    }

    @Test
    fun aPlaceChosenAfterTheDamageFollowsWhatIsHereNow() {
        begin()
        assertNull(save())
        damage()
        add("Tea")
        chooseFile()
        assertNull(backups.state.value.problem)
        add("Coffee")
        assertNull(save())
        assertNull(save(again = true))
        assertEquals(first + "Tea" + "Coffee", entries(documents.text(Backups.FILE_NAME)))
        // Nobody has said that nothing is missing, so the copy from before it stays until then.
        assertEquals(first, copy())
        assertTrue(backups.asksAboutDamage())
        runBlocking { backups.nothingIsMissing().join() }
        assertEquals(first + "Tea" + "Coffee", copy())

        // What was lost here is not lost there.
        documents.put("old.json", anotherBackup())
        chooseFile("old.json")
        assertTrue(backups.state.value.held)
    }

    /** That is a word about this phone, and none about what is in the place. */
    @Test
    fun nothingIsMissingWritesOverNoOtherBackup() {
        begin()
        chooseFile()
        damage()
        val another = anotherBackup()
        documents.put(Backups.FILE_NAME, another)
        add("Tea")
        runBlocking { backups.nothingIsMissing().join() }
        assertTrue(backups.state.value.held)
        assertEquals(another, documents.text(Backups.FILE_NAME))
    }

    @Test
    fun aFolderThatIsGoneIsSaid() {
        begin()
        chooseFolder()
        documents.folder.deleteRecursively()
        add("Tea")
        assertEquals("The folder can't be found. If it is on a memory card, put that back in the phone, or choose another place.", save())
        assertFalse(documents.folder.exists())
    }

    // ---- The job for an app that was closed ------------------------------------------

    private val job get() = app.getSystemService(JobScheduler::class.java).getPendingJob(7)

    @Test
    fun theJobWaitsOnlyWhileSomethingIsUnsaved() {
        begin()
        chooseFile()
        assertNull(job)
        add("Tea")
        val waiting = job!!
        assertTrue("A phone switched off in between still writes it", waiting.isPersisted)
        // More changes don't push it back.
        add("Coffee")
        assertSame(waiting, job)
        save()
        assertNull("Nothing is left to do, but the phone would be woken", job)

        add("Water")
        assertNotNull(job)
        assertFalse(runBlocking { backups.saveByJob() })
        assertTrue("Water" in entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun theJobTriesAgainOnlyWhereThatHelps() {
        begin()
        chooseFile()
        add("Tea")
        documents.failsHalfWay = 1000
        val again = (1..6).map { runBlocking { backups.saveByJob() } }
        assertEquals(listOf(true, true, true, true, false, false), again)
        documents.failsHalfWay = 0
        assertFalse(runBlocking { backups.saveByJob() })
        documents.refuses = true
        add("Coffee")
        assertFalse("Only the person can give the permission back", runBlocking { backups.saveByJob() })
    }

    // ---- Several things at once ----------------------------------------------------

    @Test
    fun aBackupWhileEntriesArrive() {
        begin()
        chooseFile()
        val writer = Thread { repeat(60) { add("Tea $it") } }
        writer.start()
        while (writer.isAlive) {
            assertNull(save())
            entries(documents.text(Backups.FILE_NAME))
        }
        writer.join()
        assertNull(save())
        assertEquals(first + (0 until 60).map { "Tea $it" }, entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun forgettingWhileABackupIsBeingWritten() {
        begin()
        chooseFile()
        add("Tea")
        documents.beforeWriting = { backups.forget() }
        save()
        documents.beforeWriting = {}
        assertEquals(Backups.State(), backups.state.value)
        assertEquals(Backups.State(), Backups(app, app.repository).state.value)
        assertTrue(app.contentResolver.persistedUriPermissions.isEmpty())
        assertNull(app.getSystemService(JobScheduler::class.java).getPendingJob(7))
        // The file stays: it is the person's.
        assertEquals(first + "Tea", entries(documents.text(Backups.FILE_NAME)))
    }

    @Test
    fun anotherPlaceChosenWhileTheOldOneIsBeingWritten() {
        begin()
        chooseFile()
        add("Tea")
        documents.put("other.json", "")
        var chosen: kotlinx.coroutines.Job? = null
        documents.beforeWriting = {
            if (chosen == null) {
                chosen = backups.choose(documents.document("other.json"), isFolder = false)
                until("the new place") { backups.state.value.place?.name == "other.json" }
            }
        }
        save()
        runBlocking { chosen!!.join() }
        assertEquals("other.json", backups.state.value.place?.name)
        assertNull(backups.state.value.problem)
        assertEquals("The new place never got a backup", first + "Tea", entries(documents.text("other.json")))
    }

    // ---- Copies on this phone ------------------------------------------------------

    private fun copyText(copy: Backups.Copy) = GZIPInputStream(copy.file.inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8)

    private fun putCopy(date: String, text: String = "{}") {
        val folder = File(app.filesDir, "copies").apply { mkdirs() }
        GZIPOutputStream(File(folder, "copy-$date.json.gz").outputStream()).use { it.write(text.toByteArray()) }
    }

    @Test
    fun aCopyOfEachDayIsKeptTheNewestTen() {
        (1..12).forEach { putCopy(Dates.addDays(today, -it.toLong())) }
        begin()
        save()
        val copies = backups.copies.value
        assertEquals((0..9).map { Dates.addDays(today, -it.toLong()) }, copies.map { it.date })
        assertEquals(first, entries(copyText(copies.first())))
        add("Tea")
        save()
        assertEquals(first + "Tea", entries(copyText(backups.copies.value.first())))
        assertEquals(10, backups.copies.value.size)
    }

    @Test
    fun copiesFromADayWithAWrongClockDontPushOutTodays() {
        (1..12).forEach { putCopy(Dates.addDays(today, 3000L + it)) }
        begin()
        save()
        assertTrue(backups.copies.value.toString(), backups.copies.value.any { it.date == today })
        assertEquals(10, File(app.filesDir, "copies").list()!!.size)
    }

    // ---- Restoring -----------------------------------------------------------------

    private fun shape(data: LedgerData) = data.live().let { live -> live.accounts.map { it.name to it.openingBalance }.toSet() to live.transactions.map { Triple(it.description, it.amount, it.date) }.toSet() }

    @Test
    fun aRestoreCanBeTakenBackAndDoneAgain() {
        val here = shape(begin())
        val other = small().let { it.copy(accounts = it.accounts.take(1), transactions = listOf(entry("Dinner", 900_00L))) }
        val text = Backup.write(other, today, System.currentTimeMillis(), "test")
        assertNull(backups.restoredAt.value)
        runBlocking { backups.restore(Backup.read(text) as Backup.Read.Ok) }
        assertEquals(shape(other), shape(app.repository.data.value!!))
        assertNotNull(backups.restoredAt.value)

        assertTrue(runBlocking { backups.undoRestore() } is Backup.Read.Ok)
        assertEquals(here, shape(app.repository.data.value!!))
        // And back once more: the restored ledger was kept in its turn.
        runBlocking { backups.undoRestore() }
        assertEquals(shape(other), shape(app.repository.data.value!!))
        // The same after Hisab was closed.
        val later = Repository(app, app.preferences)
        assertEquals(shape(other), shape(runBlocking { later.loaded() }))
        assertNotNull(Backups(app, later).restoredAt.value)
    }

    @Test
    fun aRestoreThatFailsChangesNothingAndCanStillBeUndoneOneStepBack() {
        val here = shape(begin())
        val other = small().let { it.copy(transactions = listOf(entry("Dinner", 900_00L))) }
        runBlocking { backups.restore(Backup.read(Backup.write(other, today, System.currentTimeMillis(), "test")) as Backup.Read.Ok) }
        // The phone's storage is full: undoing the restore fails half way.
        Store(app).writableDatabase.use { it.execSQL("CREATE TRIGGER full BEFORE INSERT ON records BEGIN SELECT RAISE(ABORT, 'full'); END") }
        assertTrue(runCatching { runBlocking { backups.undoRestore() } }.isFailure)
        assertEquals(shape(other), shape(app.repository.data.value!!))
        Store(app).writableDatabase.use { it.execSQL("DROP TRIGGER full") }
        runBlocking { backups.undoRestore() }
        assertEquals("What was here before the restore is lost", here, shape(app.repository.data.value!!))
    }

    private fun backupOf(vararg entries: String) =
        Backup.write(small().let { it.copy(transactions = entries.map { id -> entry(id) }) }, today, System.currentTimeMillis(), "test")

    private fun restore(text: String) = runBlocking { backups.restore(Backup.read(text) as Backup.Read.Ok) }

    /** An SMS arrives while the backup is put in place: it is in one of the two ledgers. */
    @Test
    fun whatIsRecordedDuringARestoreIsNotLost() {
        begin()
        val other = backupOf("Dinner")
        val restoring = synchronized(app.repository) {
            thread { restore(other) }.also {
                // As far as it gets while something is being recorded.
                for (wait in 1..20) if (backups.restoredAt.value == null && !File(app.filesDir, "before-restore.json.gz").exists()) Thread.sleep(50)
                add("Tea")
            }
        }
        restoring.join()
        assertEquals(setOf("Dinner"), app.repository.data.value!!.live().transactions.map { it.description }.toSet())
        runBlocking { backups.undoRestore() }
        assertEquals(first + "Tea", app.repository.data.value!!.live().transactions.map { it.description }.toSet())
    }

    @Test
    fun theWrongFileAndThenAnotherStillLeaveTodaysCopy() {
        begin()
        add("Tea")
        save()
        add("Coffee")
        for (file in listOf("Dinner", "Supper")) {
            restore(backupOf(file))
            assertNull(save())
        }
        assertEquals("What was here before the first of them is nowhere", first + setOf("Tea", "Coffee"), entries(copyText(backups.copies.value.single())))
        // The next day's copy is of what is here then.
        app.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE).edit().putString("restoredOn", Dates.addDays(today, -1)).commit()
        add("Bread")
        assertNull(save())
        assertEquals(setOf("Supper", "Bread"), entries(copyText(backups.copies.value.single())))
    }

    @Test
    fun anOlderBackupRestoredAfterDamageDoesNotReplaceAFullerOne() {
        begin()
        val older = app.repository.backupText("test")
        chooseFile()
        add("Tea")
        assertNull(save())
        val full = documents.text(Backups.FILE_NAME)
        damage()
        app.repository.removeEntries(listOf("Tea", "lunch"))
        assertNotNull(save())
        // The person restores the file they find first.
        restore(older)
        assertNotNull(save())
        assertTrue(backups.state.value.held)
        assertEquals(full, documents.text(Backups.FILE_NAME))
        assertEquals("Today's copy is from before the damage", first + "Tea", entries(copyText(backups.copies.value.single())))
        restore(full)
        assertNull(save())
        assertFalse(backups.state.value.held)
    }

    /** Storage that fails does so again, and then everything recorded since is still in memory. */
    @Test
    fun anotherDamageThatTookNothingLeavesWhatIsFromBeforeTheFirst() {
        begin()
        chooseFile()
        val full = documents.text(Backups.FILE_NAME)
        damage()
        app.repository.removeEntries(listOf("lunch"))
        assertNotNull(save())
        app.store.close()
        app.getDatabasePath(Store.NAME).writeBytes(ByteArray(8192) { 0x5a })
        add("Tea")
        assertTrue("What the first one took is still missing", app.repository.wasDamaged())
        assertNotNull(save())
        assertEquals(full, documents.text(Backups.FILE_NAME))
        assertEquals("Today's copy is from before the damage", first, copy())
    }

    /** Nothing is left, and the person restores the file they find first. */
    @Test
    fun anOlderBackupRestoredIntoNothingLeavesTodaysCopy() {
        begin()
        val older = app.repository.backupText("test")
        add("Tea")
        assertNull(save())
        fun nothingLeft() {
            app.repository.wipe()
            damage()
        }
        // Today's copy itself: then the copies go on with it.
        nothingLeft()
        restore(copyText(backups.copies.value.single()))
        add("Bread")
        assertNull(save())
        assertEquals(first + "Tea" + "Bread", copy())
        nothingLeft()
        restore(older)
        assertNull(save())
        assertEquals("The only one with what was recorded since", first + "Tea" + "Bread", copy())
    }

    /** As Hisab asks for when it may no longer write there. */
    @Test
    fun aPlaceChosenAgainStillHasThisPhonesOwnBackup() {
        begin()
        for (choose in listOf(::chooseFolder, { chooseFile() })) {
            choose()
            val entry = "Tea ${documents.writes}"
            add(entry)
            assertNull(save())
            documents.refuses = true
            app.repository.removeEntries(listOf(entry))
            assertEquals("Hisab may no longer write there. Choose the place again.", save())
            documents.refuses = false
            choose()
            assertNull("It is no other backup: " + backups.state.value.problem, backups.state.value.problem)
            assertTrue(documents.names().any { entries(documents.text(it)) == first })
        }
        // Another phone's in the same place is one, also when it is chosen again.
        documents.put(Backups.FILE_NAME, backupOf("Dinner"))
        chooseFile()
        assertTrue(backups.state.value.held)
        // And so is this phone's own, once records are lost here.
        assertNull(save(over = true))
        val full = documents.text(Backups.FILE_NAME)
        damage()
        app.repository.removeEntries(listOf("lunch"))
        chooseFile()
        assertTrue(backups.state.value.held)
        assertEquals(full, documents.text(Backups.FILE_NAME))
    }

    @Test
    fun noRoomForACopyIsSaidInPlainWordsAndChangesNothing() {
        val here = begin()
        // A folder where the copy's file should be: nothing can be written there.
        File(app.filesDir, "before-restore.json.gz.present.part").mkdirs()
        val other = Backup.read(Backup.write(small().copy(transactions = emptyList()), today, System.currentTimeMillis(), "test")) as Backup.Read.Ok
        val error = runCatching { runBlocking { backups.restore(other) } }.exceptionOrNull()
        assertEquals("There is no room on this phone to keep a copy of what is here now.", error?.message)
        assertEquals(here, app.repository.data.value)
    }
}
