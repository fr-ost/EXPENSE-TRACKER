package io.github.fr_ost.hisab.ui

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.hardware.biometrics.BiometricManager
import android.net.Uri
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager
import org.robolectric.shadows.ShadowContentResolver

/** The backup that keeps itself up to date is the last thing a person has: nothing empties it, and a new place gets one of its own. */
class KeptBackupTest : ScreenTest() {
    /** Says the names and sizes of files, as an app does that keeps them. */
    private class Shelf(private val folder: File) : ContentProvider() {
        private fun file(uri: Uri) = File(folder, uri.lastPathSegment!!)
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor = MatrixCursor(projection).apply {
            addRow(columnNames.map { if (it == OpenableColumns.SIZE) file(uri).length() else file(uri).name })
        }
        override fun getType(uri: Uri) = Files.JSON
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    }

    private val today = Dates.today()
    private val file get() = File(app.cacheDir, "hisab-backup.json")
    private val File.uri: Uri get() = Uri.parse("content://shelf/$name").also {
        shadowOf(app.contentResolver).registerOutputStreamSupplier(it) { outputStream() }
        shadowOf(app.contentResolver).registerInputStreamSupplier(it) { inputStream() }
    }

    @Before
    fun anAppThatKeepsFiles() = ShadowContentResolver.registerProviderInternal("shelf", Shelf(app.cacheDir))

    private fun ledger(vararg accounts: String): LedgerData = accounts.foldIndexed(LedgerData().withRecords(Edits.starterCategories(1))) { index, data, name ->
        data.withRecords(Edits.addAccount(data, AccountInput(name, AccountType.CASH, "BDT", 1_000_00, today), Clock(today, "10:00:00"), holdsNow = false, id = "a$index", createdAt = index + 1L))
    }

    private fun keep(uri: Uri): Job = app.backups.choose(uri, isFolder = false)

    private fun accountsIn(file: File): Int = (Backup.read(file.readText()) as Backup.Read.Ok).summary.accounts

    /** A place that answers only when it is told to, like one that has to reach a server first. */
    private fun slowPlace(goOn: CountDownLatch, stream: () -> OutputStream): Uri = Uri.parse("content://slow/backup.json").also {
        shadowOf(app.contentResolver).registerOutputStreamSupplier(it) {
            goOn.await(20, TimeUnit.SECONDS)
            stream()
        }
    }

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    /** The file Hisab has just asked Android's picker for. */
    private fun pick(file: File) = activity {
        val asked = shadowOf(it).nextStartedActivityForResult
        shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(file.uri))
    }

    @Test
    fun aNewFileIsTakenWithoutAWord() {
        toTheLastStep()
        tap("Choose where to keep a backup")
        file.createNewFile()
        pick(file)
        waitFor("Kept in “hisab-backup.json”")
        rule.waitUntil(20_000) { app.backups.state.value.savedAt != null }
        assertEquals(1, accountsIn(file))
    }

    private fun toTheLastStep() {
        start(null)
        tap("Start")
        tap("Continue")
        waitFor("Where is your money?")
        tap("Add 1 account")
        waitFor("Keep it safe")
    }

    private fun toErase() {
        tap("More")
        reach("Settings")
        tap("Settings")
        reach("Erase everything…")
        tap("Erase everything…")
    }

    private fun typeTheWord() = rule.onNode(hasText("Type DELETE to go on") and hasSetTextAction()).performScrollTo().performTextInput("DELETE")

    private fun addAccount(name: String) = app.repository.edit { data ->
        Edits.addAccount(data, AccountInput(name, AccountType.CASH, "BDT", 0, today), app.repository.clock(), holdsNow = false, id = "new", createdAt = 9)
    }

    @Test
    fun theOldPhonesBackupIsNotWrittenOverUnasked() {
        val old = File(app.cacheDir, "old-phone.json").apply { writeText(Backup.write(ledger("Cash", "bKash", "City Bank"), today, System.currentTimeMillis(), "3.0.1")) }
        val before = old.readText()
        toTheLastStep()
        tap("Choose where to keep a backup")
        pick(old)
        waitFor("This file is a backup already")
        assertTrue(shows("holds 3 accounts"))
        shoot("welcome-5-safe-fuller")
        recreate()
        assertTrue("Turning the phone keeps it open", shows("This file is a backup already"))
        tap("Close")
        assertEquals(before, old.readText())
        assertNull(app.backups.state.value.place)

        tap("Choose where to keep a backup")
        pick(old)
        waitFor("This file is a backup already")
        tap("Restore it")
        waitFor("What you have added here so far is replaced.")
        tap("Restore")
        waitFor("Everything is back")
        waitFor("Kept in “old-phone.json”")
        shoot("welcome-restored-kept")
        assertEquals(3, app.repository.book.value!!.accounts.size)
        rule.waitUntil(20_000) { app.backups.state.value.savedAt != null }
        assertEquals("Hisab goes on with the same file", 3, accountsIn(old))
        // The same file once more: it holds what is here, so there is nothing to ask.
        tap("Choose another place")
        pick(old)
        rule.waitForIdle()
        assertFalse(shows("This file is a backup already"))
    }

    @Test
    fun writtenOverWhenThePersonSaysSo() {
        val old = File(app.cacheDir, "old-phone.json").apply { writeText(Backup.write(ledger("Cash", "bKash", "City Bank"), today, System.currentTimeMillis(), "3.0.1")) }
        toTheLastStep()
        tap("Choose where to keep a backup")
        pick(old)
        waitFor("This file is a backup already")
        tap("Write over it")
        waitFor("Kept in “old-phone.json”")
        rule.waitUntil(20_000) { app.backups.state.value.savedAt != null }
        assertEquals(1, accountsIn(old))
    }

    @Test
    fun beforeAPinTooNothingIsWrittenOverUnasked() {
        // Without a screen lock on the phone a backup is offered before a PIN is set.
        Shadow.extract<ShadowBiometricManager>(app.getSystemService(BiometricManager::class.java)).setAuthenticatorType(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)
        val old = File(app.cacheDir, "old-phone.json").apply { writeText(Backup.write(ledger("Cash", "bKash", "City Bank"), today, System.currentTimeMillis(), "3.0.1")) }
        val before = old.readText()
        start(ledger("Cash"))
        tap("More")
        reach("App lock")
        tap("App lock")
        tap("A PIN")
        tap("Choose where to keep a backup")
        pick(old)
        waitFor("This file is a backup already")
        assertFalse("There is a ledger here: restoring is done under Backup and restore", shows("Restore it"))
        shoot("lock-before-pin-fuller")
        tap("Choose another place")
        file.createNewFile()
        pick(file)
        waitFor("Your backup is kept in “hisab-backup.json”.")
        shoot("lock-before-pin-kept")
        rule.waitUntil(20_000) { app.backups.state.value.savedAt != null }
        assertEquals(1, accountsIn(file))
        assertEquals(before, old.readText())
    }

    @Test
    fun beforeEverythingIsErasedItIsBroughtUpToDate() {
        start(ledger("Cash", "bKash"))
        runBlocking { keep(file.uri).join() }
        addAccount("City Bank")
        toErase()
        waitFor("Your backup in “hisab-backup.json”, up to date.")
        assertEquals(3, accountsIn(file))
        shoot("settings-erase-kept")
        typeTheWord()
        tap("Erase everything")
        waitFor("Your money, on this phone.")
        assertEquals(3, accountsIn(file))
        // Hisab stops writing to it.
        rule.waitUntil(20_000) { app.backups.state.value == Backups.State() }
    }

    @Test
    fun aBackupThatIsBehindIsSaidBeforeEverythingIsErased() {
        var works = true
        val place = slowPlace(CountDownLatch(0)) { if (works) ByteArrayOutputStream() else throw IOException("Gone") }
        start(ledger("Cash", "bKash"))
        runBlocking { keep(place).join() }
        works = false
        addAccount("City Bank")
        toErase()
        waitFor("Your backup couldn't be brought up to date.")
        assertTrue(shows("as it was on ${Words.medium(today)}"))
        shoot("settings-erase-behind")
        tap("Save a backup file first")
        pick(file)
        waitFor("A backup file is saved.")
        assertFalse(shows("Your backup couldn't be brought up to date."))
        assertEquals(3, accountsIn(file))
    }

    @Test
    fun aPlaceNothingCouldBeWrittenToIsNoBackup() {
        start(ledger("Cash"))
        runBlocking { keep(slowPlace(CountDownLatch(0)) { throw IOException("Gone") }).join() }
        toErase()
        waitFor("nothing could be written there")
        assertTrue(shows("Backup files you have saved"))
        shoot("settings-erase-no-backup")
    }

    @Test
    fun closedWhileItWaitsForTheBackupNothingIsErased() {
        val goOn = CountDownLatch(1)
        start(ledger("Cash"))
        keep(slowPlace(goOn) { ByteArrayOutputStream() })
        rule.waitUntil(20_000) { app.backups.state.value.saving }
        toErase()
        typeTheWord()
        tap("Erase everything")
        waitFor("once it is up to date")
        shoot("settings-erase-waits")
        tap("Close")
        goOn.countDown()
        rule.waitUntil(20_000) { app.backups.state.value.savedAt != null }
        rule.waitForIdle()
        assertEquals(1, app.repository.data.value!!.accounts.size)
        assertTrue(shows("Erase everything…"))
    }

    @Test
    fun aBackupThatIsNeverFinishedKeepsEverythingUntilAFileIsSaved() {
        val goOn = CountDownLatch(1)
        start(ledger("Cash", "bKash"))
        keep(slowPlace(goOn) { ByteArrayOutputStream() })
        rule.waitUntil(20_000) { app.backups.state.value.saving }
        toErase()
        typeTheWord()
        tap("Erase everything")
        waitFor("once it is up to date")
        shadowOf(Looper.getMainLooper()).idleFor(21, TimeUnit.SECONDS)
        waitFor("nothing was erased")
        assertTrue("Nor is it called a backup yet", shows("once it is up to date"))
        shoot("settings-erase-unfinished")
        assertEquals(2, app.repository.data.value!!.accounts.size)
        tap("Save a backup file first")
        pick(file)
        waitFor("A backup file is saved.")
        tap("Erase everything")
        waitFor("Your money, on this phone.")
        assertEquals(2, accountsIn(file))
        goOn.countDown()
    }

    /** Pressed while it says "once it is up to date": when that fails, it is for the person to decide again. */
    @Test
    fun whenTheBackupFailsWhileItWaitsNothingIsErasedUnasked() {
        val goOn = CountDownLatch(1)
        start(ledger("Cash", "bKash"))
        keep(slowPlace(goOn) { throw IOException("Gone") })
        rule.waitUntil(20_000) { app.backups.state.value.saving }
        toErase()
        typeTheWord()
        tap("Erase everything")
        waitFor("once it is up to date")
        goOn.countDown()
        waitFor("nothing was erased")
        assertEquals(2, app.repository.data.value!!.accounts.size)
        assertTrue(shows("nothing could be written there"))
        shoot("settings-erase-failed")
        // Now it is known.
        tap("Erase everything")
        waitFor("Your money, on this phone.")
    }

    @Test
    fun erasedRightAsItIsWrittenItKeepsWhatWasThere() {
        start(ledger("Cash", "bKash"))
        runBlocking { keep(file.uri).join() }
        assertEquals(2, accountsIn(file))
        app.repository.edit { data -> listOf(Edits.updateSettings(data) { it.copy(displayName = "Rafi") }) }
        // Unconfined: at the very moment the writing begins, in between its lines.
        val erasing = CoroutineScope(Dispatchers.Unconfined).launch {
            app.backups.state.first { it.saving }
            app.repository.wipe()
        }
        runBlocking {
            app.backups.saveSoon().join()
            erasing.join()
        }
        assertTrue(app.repository.data.value!!.isEmpty())
        assertEquals("Never an empty ledger over the last backup", 2, accountsIn(file))
    }

    @Test
    fun whatComesOfAForgottenPlaceIsNoNews() {
        start(ledger("Cash"))
        val goOn = CountDownLatch(1)
        val writing = keep(slowPlace(goOn) { throw IOException("Gone") })
        rule.waitUntil(20_000) { app.backups.state.value.saving }
        runBlocking { app.startOver() }
        goOn.countDown()
        runBlocking { writing.join() }
        assertEquals("As if just installed", Backups.State(), app.backups.state.value)
    }

    @Test
    fun aNewPlaceGetsItsBackupThoughTheOldOneIsStillBusy() {
        start(ledger("Cash", "bKash"))
        val goOn = CountDownLatch(1)
        val old = keep(slowPlace(goOn) { ByteArrayOutputStream() })
        rule.waitUntil(20_000) { app.backups.state.value.saving }
        val new = keep(file.uri)
        rule.waitUntil(20_000) { app.backups.state.value.place?.uri == file.uri.toString() }
        goOn.countDown()
        runBlocking {
            old.join()
            new.join()
        }
        assertEquals(2, accountsIn(file))
    }
}
