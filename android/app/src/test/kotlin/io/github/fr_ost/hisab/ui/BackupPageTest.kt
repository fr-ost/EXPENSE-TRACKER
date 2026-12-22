package io.github.fr_ost.hisab.ui

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.compose.ui.test.performScrollTo
import androidx.core.net.toUri
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.data.Backups
import java.io.File
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The backup page: how it says things stand, the files it keeps, saves and shares, and restoring one, with all that can be wrong with a file. */
class BackupPageTest : ScreenTest() {
    private val today = Dates.today()

    /** A file as Hisab's website writes it. */
    private val website: String get() = javaClass.getResource("/website-backup.json")!!.readText()

    private fun file(name: String, text: String): File = File(app.cacheDir, name).apply { writeText(text) }

    private val ledger: LedgerData get() = app.repository.data.value!!

    /** The same for two ledgers with the same contents, whenever and in whatever time zone they were saved. */
    private fun contents(data: LedgerData): String = Backup.write(data.copy(settings = data.settings.copy(timezone = "")), "", 0, "")
    private fun read(text: String): LedgerData = (Backup.read(text) as Backup.Read.Ok).data

    private fun soon(text: String, exact: Boolean = false) = rule.waitUntil("“$text” shows", 10_000) { shows(text, exact) }

    /** Tap it, wherever it is on the page or the sheet. */
    private fun press(text: String, exact: Boolean = true) {
        if (!shows(text, exact)) reach(text, exact)
        runCatching { find(text, exact).performScrollTo() }
        tap(text, exact)
    }

    /** What Android's own page for choosing files gives back; null when the person goes back without choosing. */
    private fun choose(uri: Uri?): Intent {
        var asked = Intent()
        activity {
            asked = shadowOf(it).nextStartedActivityForResult.intent
            shadowOf(it).receiveResult(asked, if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, uri?.let { chosen -> Intent().setData(chosen) })
        }
        return asked
    }

    private fun spend(amount: Long, description: String) {
        val book = app.repository.book.value!!
        val food = book.live.categories.first { it.name == "Food" }
        app.repository.edit { data -> listOf(Edits.addTransaction(data, EntryInput(EntryType.EXPENSE, amount, today, accountId = book.live.accounts.first { it.name == "Cash" }.id, categoryId = food.id, scope = ExpenseScope.PERSONAL, description = description), app.repository.clock())) }
        rule.waitForIdle()
    }

    // ---- Keeping one ---------------------------------------------------------------------

    @Test
    fun aChosenFileKeepsItselfUpToDate() {
        start(open = "backup")
        assertTrue(shows("Not backed up yet"))
        assertTrue(shows("Everything is only on this phone."))
        shoot("backup-none")

        press("Choose a file")
        val kept = file("kept.json", "")
        val asked = choose(kept.toUri())
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.action)
        assertEquals(Backups.FILE_NAME, asked.getStringExtra(Intent.EXTRA_TITLE))
        soon("Backed up", exact = true)
        soon("Last saved today")
        assertEquals(contents(ledger), contents(read(kept.readText())))
        shoot("backup-kept")

        // The next change is saved by itself.
        spend(123_45, "Written by itself")
        rule.waitUntil(10_000) { "Written by itself" in kept.readText() }

        press("Stop")
        assertTrue(shows("Stop keeping a backup?"))
        press("Stop")
        soon("Not backed up yet")
        assertTrue("Written by itself" in kept.readText())
    }

    @Test
    fun goingBackWithoutChoosingChangesNothing() {
        start(open = "backup")
        press("Choose a folder")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, choose(null).action)
        assertTrue(shows("Not backed up yet"))
        press("Choose a backup file")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, choose(null).action)
        assertFalse(shows("Reading the backup"))
    }

    @Test
    fun aPlaceThatIsGoneIsSaidAndTriedAgain() {
        start(open = "backup")
        val folder = File(app.cacheDir, "card").apply { mkdirs() }
        press("Choose a file")
        choose(File(folder, "kept.json").apply { writeText("") }.toUri())
        soon("Backed up", exact = true)

        folder.deleteRecursively()
        spend(50_00, "Not saved yet")
        soon("The backup isn't up to date")
        shoot("backup-problem")

        folder.mkdirs()
        press("Try again")
        soon("Backed up", exact = true)
        assertTrue("Not saved yet" in File(folder, "kept.json").readText())
    }

    @Test
    fun aPlaceThatForgetsHisabIsSaid() {
        start(open = "backup")
        val kept = file("kept.json", "").toUri()
        press("Choose a file")
        choose(kept)
        soon("Backed up", exact = true)
        app.contentResolver.releasePersistableUriPermission(kept, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        recreate()
        soon("This place forgets Hisab")
        shoot("backup-forgets")
        press("Choose another place")
        assertTrue(shows("Choose a place"))
        shoot("backup-places")
    }

    @Test
    fun oneFileIsSavedOrShared() {
        start(open = "backup")
        val name = Backups.fileName(today)
        press("Save a file")
        val saved = file("once.json", "")
        assertEquals(name, choose(saved.toUri()).getStringExtra(Intent.EXTRA_TITLE))
        soon("Saved $name")
        assertEquals(contents(ledger), contents(read(saved.readText())))
        soon("Backed up by hand")
        assertTrue(shows("You made a backup file today"))
        shoot("backup-once")

        press("Share")
        var shared: Intent? = null
        rule.waitUntil(10_000) {
            rule.waitForIdle()
            shared = generateSequence { shadowOf(app).nextStartedActivity }.firstOrNull { it.action == Intent.ACTION_CHOOSER }
            shared != null
        }
        @Suppress("DEPRECATION") val send = shared!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(contents(ledger), contents(read(File(app.cacheDir, "shared/$name").readText())))

        spend(20_00, "After that")
        soon("Not everything is backed up")
    }

    @Test
    fun aPhoneWithoutAPickerSaysSo() {
        shadowOf(app).checkActivities(true)
        start(open = "backup")
        press("Choose a backup file")
        soon("This phone has no app for choosing files.")
    }

    // ---- Bringing one back -------------------------------------------------------------------

    private fun look(text: String, name: String = "hisab-backup-2026-06-10.json") {
        press("Choose a backup file")
        choose(file(name, text).toUri())
    }

    @Test
    fun aWebsiteBackupIsLookedAtRestoredAndTakenBack() {
        start(open = "backup")
        val before = contents(ledger)
        look(website)
        soon("Restore this backup?")
        // What it is, before anything happens.
        assertTrue(shows("hisab-backup-2026-06-10.json"))
        assertTrue(shows("Made 10 June 2026"))
        assertTrue(shows("Transactions: 7 in the backup, ${ledger.live().transactions.size} here now"))
        assertTrue(shows("Accounts: 4 in the backup, 6 here now"))
        val later = ledger.live().transactions.count { it.createdAt > 1_781_100_300_000 }
        assertTrue(shows("$later transactions recorded here after this backup was made aren't in it."))
        assertTrue(shows("Dutch-Bangla Bank Savings Account 2"))
        assertTrue(shows("৳12,34,56,789.50"))
        assertTrue(shows("$100", exact = true))
        assertEquals(before, contents(ledger))
        shoot("restore-look")

        // Turning the phone doesn't lose it.
        recreate()
        soon("Restore this backup?")
        press("Replace everything")
        assertTrue(shows("Replace everything here?"))
        shoot("restore-asks")
        press("Replace everything")
        soon("Backup restored")
        assertEquals(contents(read(website)), contents(ledger))
        soon("Every account balance matches the backup.")
        // Its rent came due long ago: that is asked about, not added.
        soon("Recurring transactions have come due since.")
        shoot("restore-done")

        press("Undo restore")
        soon("Restore undone")
        assertEquals(before, contents(ledger))
        shoot("restore-undone")
        press("Done")
        // And forward again, from the page.
        soon("You took the last restore back")
        press("Restore it again")
        assertTrue(shows("Restore it again?"))
        press("Restore it again")
        soon("Restored again")
        assertEquals(contents(read(website)), contents(ledger))
    }

    @Test
    fun aRestoreIsTakenBackLater() {
        start(open = "backup")
        val before = contents(ledger)
        look(website)
        soon("Restore this backup?")
        press("Replace everything")
        press("Replace everything")
        soon("Backup restored")
        press("Done")
        soon("A backup was restored today")
        spend(75_00, "Since then")
        shoot("backup-restored")
        press("Undo restore")
        assertTrue(shows("1 transaction recorded since isn't in it."))
        press("Undo restore")
        soon("Restore undone")
        assertEquals(before, contents(ledger))
    }

    @Test
    fun aCopyOnThisPhoneIsRestoredTheSameWay() {
        start(open = "backup")
        val before = contents(ledger)
        reach("Copies on this phone")
        soon("As it was at")
        val copy = File(app.filesDir, "copies/copy-$today.json.gz")
        assertEquals(before, contents(read(GZIPInputStream(copy.inputStream()).use { it.readBytes() }.decodeToString())))
        shoot("backup-copies")
        press("As it was at", exact = false)
        soon("Restore this backup?")
        assertTrue(shows("A copy Hisab kept on this phone"))
        shoot("restore-copy")
    }

    @Test
    fun balancesThatDifferAreSaid() {
        start(open = "backup")
        look(website.replace("\"balance\": \"23069.75\"", "\"balance\": \"23000.00\""))
        soon("One balance differs from what is written in the backup.")
        assertTrue(shows("The backup says ৳23,000"))
        press("Check it against your bank or wallet.", exact = false)
        shoot("restore-differs")
        press("Replace everything")
        press("Replace everything")
        soon("Backup restored")
        assertTrue(shows("Cash: ৳23,069.75, was ৳23,000 in the backup"))
        assertFalse(shows("Every account balance matches"))
        shoot("restore-differed")
    }

    @Test
    fun whatIsNoBackupIsRefusedAndNothingChanges() {
        start(open = "backup")
        val before = contents(ledger)
        val wrong = listOf(
            website.take(website.length / 2) to "This isn't a Hisab backup file, or it is damaged.",
            "Date,Amount\n2026-06-01,500\n" to "This isn't a Hisab backup file, or it is damaged.",
            website.replace("\"hisab-backup\"", "\"another-app\"") to "This isn't a Hisab backup file.",
            website.replace("\"version\": 1,", "\"version\": 2,") to "This backup is from a newer version of Hisab. Update the app first.",
            website.replace("\"amount\": \"640.25\"", "\"amount\": \"-640.25\"") to "The backup can't be used: transaction 5: the amount must be greater than zero. Nothing was changed.",
            "" to "That file is empty.",
        )
        for ((text, reason) in wrong) {
            look(text)
            soon("This can't be restored")
            assertTrue("$reason\nis not said", shows(reason))
            assertFalse(shows("Replace everything"))
            if (text.isEmpty()) shoot("restore-bad")
            press("Close")
            rule.waitUntil(5_000) { !shows("This can't be restored") }
        }
        press("Choose a backup file")
        choose(File(app.cacheDir, "gone.json").toUri())
        soon("That file isn't there any more.")
        assertEquals(before, contents(ledger))
        // Straight on to another one.
        press("Choose another file")
        choose(file("right.json", website).toUri())
        soon("Restore this backup?")
    }

    // ---- When the records themselves are hurt ------------------------------------------------------

    @Test
    fun withRecordsMissingNoBackupIsWrittenOver() {
        start(open = "backup")
        press("Choose a file")
        val kept = file("kept.json", "")
        choose(kept.toUri())
        soon("Backed up", exact = true)
        val whole = kept.readText()

        SQLiteDatabase.openDatabase(app.getDatabasePath("hisab.db").path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.insertOrThrow("records", null, ContentValues().apply { put("kind", "transaction"); put("id", "broken"); put("updated_at", 1); put("body", "{\"amount\":") })
        }
        app.repository.open()
        soon("No backup is made at the moment")
        assertTrue(shows("1 record on this phone can't be read any more"))
        shoot("backup-unreadable")
        spend(10_00, "Only here")
        assertEquals(whole, kept.readText())
        assertNotEquals(contents(ledger), contents(read(whole)))
    }
}
