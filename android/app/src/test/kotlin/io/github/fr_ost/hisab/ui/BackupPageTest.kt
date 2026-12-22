package io.github.fr_ost.hisab.ui

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.ui.backup.Standing
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver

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
        val here = ledger.live()
        val input = EntryInput(EntryType.EXPENSE, amount, today, accountId = here.accounts.first { it.name == "Cash" }.id, categoryId = here.categories.first { it.name == "Food" }.id, scope = ExpenseScope.PERSONAL, description = description)
        assertTrue(app.repository.edit { data -> listOf(Edits.addTransaction(data, input, app.repository.clock())) } is Outcome.Done)
        rule.waitForIdle()
    }

    /** Android has taken Hisab from the front to open its own page: a second tap meanwhile opens no other one behind it. */
    @Test
    fun aSecondTapOpensNoOtherPage() {
        fun MainActivity.now(event: Lifecycle.Event) = (lifecycle as LifecycleRegistry).handleLifecycleEvent(event)
        start(open = "backup")
        for (button in listOf("Choose a file", "Choose a folder", "Save a file", "Choose a backup file")) {
            reach(button)
            val tap = find(button).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            activity { tap() }
            activity { it.now(Lifecycle.Event.ON_PAUSE); tap() }
            choose(null)
            activity { assertNull(button, shadowOf(it).peekNextStartedActivityForResult()); it.now(Lifecycle.Event.ON_RESUME) }
        }
        press("Choose a file")
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, choose(null).action)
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
    fun aChosenFolderGetsAFileForTheDay() {
        val card = Folder.install(File(app.cacheDir, "card/Hisab").apply { mkdirs() })
        start(open = "backup")
        press("Choose a folder")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, choose(card.tree).action)
        soon("Backed up", exact = true)
        assertTrue(shows("Kept in the folder “Hisab” on a memory card."))
        assertTrue(shows("A file for each day, and the newest ten are kept."))
        assertEquals(listOf(Backups.fileName(today)), card.names())
        assertEquals(contents(ledger), contents(read(File(card.folder, Backups.fileName(today)).readText())))
        shoot("backup-folder")

        // Looking for one to restore begins where they are kept.
        press("Choose a backup file")
        @Suppress("DEPRECATION") val at = choose(null).getParcelableExtra<Uri>(DocumentsContract.EXTRA_INITIAL_URI)!!
        assertEquals("1A2B-3C4D:Hisab", DocumentsContract.getDocumentId(at))
    }

    /** How things stand, by itself: what the storage of this phone can't bring about can still be looked at. Gives what was tapped. */
    private fun standing(problem: String, held: Boolean = false): List<String> {
        start()
        val state = Backups.State(Backups.Place(file("other.json", website).toUri().toString(), "hisab-backup.json", isFolder = false), problem = problem, held = held)
        val tapped = mutableListOf<String>()
        val book = app.repository.book.value!!
        activity {
            it.setContent {
                HisabTheme(false) {
                    CompositionLocalProvider(LocalApp provides app, LocalBook provides book) {
                        Column(Modifier.background(Hisab.colors.canvas).padding(16.dp)) {
                            Standing(state, null, 0, checked = true, onSave = { tapped += "save" }, onChange = { tapped += "change" }, onPick = { tapped += "pick" }, onLook = { tapped += "look" })
                        }
                    }
                }
            }
        }
        return tapped
    }

    /** What Hisab must not write over by itself is left alone until the person decides. */
    @Test
    fun aBackupThatMustStayIsWrittenOverOnlyWhenAsked() {
        val tapped = standing("There is another backup in it already: 7 transactions, saved on 10 Jun 2026. Restore that one if you need it.", held = true)
        assertTrue(shows("The backup there is left alone"))
        assertTrue(shows("There is another backup in it already: 7 transactions, saved on 10 Jun 2026. Restore that one if you need it."))
        tap("Look at that backup")
        tap("Write over it")
        tap("Choose another place")
        assertEquals(listOf("look", "save", "change"), tapped)
        shoot("backup-held")
    }

    @Test
    fun aPlaceHisabMayNotUseAnyMoreIsChosenAgain() {
        val tapped = standing("Hisab may no longer write there. Choose the place again.")
        assertTrue(shows("The backup isn't up to date"))
        tap("Choose a place")
        tap("Try again")
        assertEquals(listOf("change", "save"), tapped)
        shoot("backup-lost")
    }

    /** The same with a file that holds the backup of another phone. */
    @Test
    fun theBackupOfAnotherPhoneIsNotWrittenOver() {
        start(open = "backup")
        press("Choose a file")
        val there = file("kept.json", website)
        choose(there.toUri())
        rule.waitUntil(10_000) { rule.waitForIdle(); app.backups.state.value.let { it.held || it.savedAt != null } }
        assertTrue(app.backups.state.value.held)
        soon("The backup there is left alone")
        assertEquals(website, there.readText())
        shoot("backup-held-there")
        press("Look at that backup")
        soon("Restore this backup?")
        press("Close")
        press("Write over it")
        assertTrue(shows("Write over the backup there?"))
        assertEquals(website, there.readText())
        press("Write over it")
        soon("Backed up", exact = true)
        assertEquals(contents(ledger), contents(read(there.readText())))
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
    fun oneFileIsSaved() {
        start(open = "backup")
        val name = Backups.fileName(today)
        press("Save a file")
        val saved = file("once.json", "")
        assertEquals(name, choose(saved.toUri()).getStringExtra(Intent.EXTRA_TITLE))
        // By the name the person gave it.
        soon("Saved once.json")
        assertEquals(contents(ledger), contents(read(saved.readText())))
        soon("Backed up by hand")
        assertTrue(shows("You made a backup file today"))
        assertFalse(shows("It is on this phone too"))
        shoot("backup-once")

        spend(20_00, "After that")
        soon("Not everything is backed up")
    }

    @Test
    fun oneFileIsShared() {
        start(open = "backup")
        press("Share")
        var sheet: Intent? = null
        rule.waitUntil(10_000) {
            rule.waitForIdle()
            sheet = generateSequence { shadowOf(app).nextStartedActivity }.firstOrNull { it.action == Intent.ACTION_CHOOSER }
            sheet != null
        }
        @Suppress("DEPRECATION") val send = sheet!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(contents(ledger), contents(read(File(app.cacheDir, "shared/${Backups.fileName(today)}").readText())))
        // Closed without choosing an app, nothing has left the phone.
        assertTrue(shows("Not backed up yet"))

        recreate()
        @Suppress("DEPRECATION") val chosen = sheet!!.getParcelableExtra<IntentSender>(Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER)!!
        chosen.sendIntent(app, 0, null, null, null)
        soon("Backed up by hand")
        recreate()
        soon("Backed up by hand")
    }

    /** The phone's storage once damaged the records: that is said until the person knows better, or a backup is restored. */
    @Test
    fun damageIsSaidUntilItIsSettled() {
        File(app.getDatabasePath("hisab.db").path.replace("hisab.db", "hisab-damaged.db")).writeText("What is left")
        start(open = "backup")
        soon("This phone's storage once damaged what Hisab had recorded")
        shoot("backup-damaged")
        press("Nothing is missing")
        rule.waitUntil(5_000) { !shows("once damaged") }
        recreate()
        soon("Not backed up yet")
        assertFalse(shows("once damaged"))

        // Should it happen again, it is said again.
        File(app.getDatabasePath("hisab.db").path.replace("hisab.db", "hisab-damaged.db")).run { setLastModified(lastModified() + 60_000) }
        recreate()
        soon("once damaged")
        look(website)
        soon("Restore this backup?")
        press("Replace everything")
        press("Replace everything")
        soon("Backup restored")
        press("Done")
        assertFalse(app.repository.wasDamaged())
        assertFalse(shows("once damaged"))
    }

    /** No room there: nothing that only looks like a backup stays behind, and a file from before is never deleted. */
    @Test
    fun aFileThatCantBeSavedLeavesNothingBehind() {
        val card = Folder.install(File(app.cacheDir, "full").apply { mkdirs() })
        card.full = true
        File(card.folder, "new.json").writeText("")
        File(card.folder, "old.json").writeText("An older backup")
        start(open = "backup")
        press("Save a file")
        choose(card.file("new.json"))
        soon("The backup couldn't be saved.")
        assertEquals(listOf("old.json"), card.names())
        assertTrue(shows("Not backed up yet"))

        val tried = card.refused
        press("Save a file")
        choose(card.file("old.json"))
        rule.waitUntil(10_000) { rule.waitForIdle(); card.refused > tried }
        // The button can be used again when all of it is over.
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Save a file") and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("An older backup", File(card.folder, "old.json").readText())
        assertTrue(shows("Not backed up yet"))
    }

    /** What is kept on the phone itself goes with it: that is said. */
    @Test
    fun aBackupOnThePhoneItselfIsNoSafePlace() {
        val documents = Folder.install(File(app.cacheDir, "documents").apply { mkdirs() }, root = "primary:Documents")
        start(open = "backup")
        press("Save a file")
        choose(documents.file("once.json"))
        soon("Backed up by hand")
        assertTrue(shows("It is on this phone too"))
        recreate()
        assertTrue(shows("It is on this phone too"))

        press("Choose a folder")
        choose(documents.tree)
        soon("Backed up", exact = true)
        assertTrue(shows("Kept in the folder “documents” on this phone."))
        assertTrue(shows("It is on this phone too"))
        shoot("backup-here")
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

        // Taken back once, however often it is tapped.
        twiceAtOnce("Undo restore")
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
        soon("1 transaction recorded since isn't in it.")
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
        val before = contents(ledger)

        SQLiteDatabase.openDatabase(app.getDatabasePath("hisab.db").path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.insertOrThrow("records", null, ContentValues().apply { put("kind", "transaction"); put("id", "broken"); put("updated_at", 1); put("body", "{\"amount\":") })
        }
        app.repository.open()
        rule.waitUntil(10_000) { app.repository.unreadable.value == 1 }
        spend(10_00, "Only here")
        soon("No backup is made at the moment")
        assertTrue(shows("1 record on this phone can't be read any more"))
        shoot("backup-unreadable")
        assertEquals(whole, kept.readText())

        // The way out is one tap away: the backup from before, looked at and restored.
        press("Look at that backup")
        soon("Restore this backup?")
        assertTrue(shows("1 transaction recorded here after this backup was made isn't in it."))
        press("Replace everything")
        press("Replace everything")
        soon("Backup restored")
        press("Done")
        soon("Backed up", exact = true)
        assertEquals(0, app.repository.unreadable.value)
        assertEquals(before, contents(ledger))
    }
}

/** A folder as Android's own storage app hands it out, on a memory card or on the phone itself: as much of one as Hisab uses. */
private class Folder(val folder: File, private val root: String) : ContentProvider() {
    val tree: Uri get() = DocumentsContract.buildTreeDocumentUri(AUTHORITY, root)
    fun file(name: String): Uri = DocumentsContract.buildDocumentUri(AUTHORITY, "$root/$name")
    fun names(): List<String> = folder.list().orEmpty().sorted()

    /** Without room, nothing can be written; how often that was tried. */
    var full = false
    var refused = 0

    private fun file(uri: Uri) = DocumentsContract.getDocumentId(uri).let { if (it == root) folder else File(folder, it.substringAfterLast('/')) }
    private fun id(file: File) = if (file == folder) root else "$root/${file.name}"

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        val columns = projection ?: arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val files = if (uri.lastPathSegment == "children") folder.listFiles().orEmpty().toList() else listOf(file(uri)).filter { it.exists() }
        return MatrixCursor(columns).apply { files.forEach { file -> addRow(columns.map { if (it == DocumentsContract.Document.COLUMN_DISPLAY_NAME) file.name else id(file) }) } }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (full && 'w' in mode) throw FileNotFoundException("No room left").also { refused++ }
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        @Suppress("DEPRECATION") val uri = extras!!.getParcelable<Uri>("uri")!!
        val name = extras.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val made = when (method) {
            "android:createDocument" -> File(folder, name!!).apply { createNewFile() }
            "android:renameDocument" -> File(folder, name!!).also { file(uri).renameTo(it) }
            "android:deleteDocument" -> file(uri).also { it.delete() }
            else -> throw UnsupportedOperationException(method)
        }
        return Bundle().apply { putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(tree, id(made))) }
    }

    companion object {
        private const val AUTHORITY = "com.android.externalstorage.documents"

        fun install(folder: File, root: String = "1A2B-3C4D:Hisab") = Folder(folder, root).also {
            it.attachInfo(ApplicationProvider.getApplicationContext(), ProviderInfo().apply { authority = AUTHORITY })
            ShadowContentResolver.registerProviderInternal(AUTHORITY, it)
        }
    }
}
