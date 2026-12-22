package io.github.fr_ost.hisab.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.core.Pin
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.erased
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.phone.PhoneTest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.util.ReflectionHelpers

/**
 * Somebody who has Hisab 2.0.41 from the store and gets the new version:
 * every record, choice and the lock are still theirs. The old files are
 * made here exactly as that version made them.
 */
class UpgradeTest : PhoneTest() {
    private val today = Dates.today()
    private val now = System.currentTimeMillis()
    private val waiting = "Tk 950.00 was debited from your account at SHWAPNO on ${Dates.addDays(today, -1)}. Bal Tk 12,050.00"

    private val category = Edits.starterCategories(now - 50 * DAY).first()
    private val kept = LedgerData(
        settings = Settings(displayName = "Rafi", baseCurrency = "BDT", numberFormat = NumberFormat.INTERNATIONAL, incomeCurrency = "USD", autoLockMinutes = 15, updatedAt = 1_000, device = "0ldphone"),
        accounts = listOf(Account("cash", "Cash", AccountType.CASH, "BDT", 1_000_00L, Dates.addDays(today, -50), createdAt = now - 50 * DAY, updatedAt = 1_001, device = "0ldphone")),
        categories = listOf(category.copy(updatedAt = 1)),
        transactions = listOf(
            Transaction("lunch", EntryType.EXPENSE, 250_00L, Dates.addDays(today, -2), time = "13:05", accountId = "cash", categoryId = category.id, scope = ExpenseScope.PERSONAL, description = "Lunch", notes = "With Mina", createdAt = now - 2 * DAY, updatedAt = 1_002, device = "0ldphone"),
            Transaction("gone", EntryType.EXPENSE, 90_00L, Dates.addDays(today, -3), accountId = "cash", categoryId = category.id, scope = ExpenseScope.PERSONAL, description = "A secret", createdAt = now - 3 * DAY, updatedAt = 1_003, device = "0ldphone", deleted = true),
        ),
        checkpoints = listOf(Checkpoint("counted", "cash", Dates.addDays(today, -1), time = "20:00", balance = 700_00L, source = CheckpointSource.MANUAL, note = "Counted", createdAt = now - DAY, updatedAt = 1_004, device = "0ldphone")),
        budgets = listOf(Budget(Budget.idOf(ExpenseScope.PERSONAL, "2026-01-01"), ExpenseScope.PERSONAL, "2026-01-01", 9_000_00L, updatedAt = 1_005, device = "0ldphone")),
        rates = listOf(Rate(Rate.idOf("BDT", "USD"), "BDT", "USD", "122.45", updatedAt = 1_006, device = "0ldphone")),
        recurring = listOf(Recurring("rent", EntryType.EXPENSE, 8_000_00L, "cash", categoryId = category.id, scope = ExpenseScope.FAMILY, description = "Rent", frequency = Frequency.MONTHLY, startDate = Dates.addDays(today, 5), nextOccurrence = Dates.addDays(today, 5), createdAt = now - 9 * DAY, updatedAt = 1_007, device = "0ldphone")),
    )

    /** Version 2.0.41's own database (its Store.kt): two tables, version 2, a record's body as its Json wrote it. */
    private fun oldDatabase(data: LedgerData = kept) {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun row(record: Synced): Pair<String, String> = when (record) {
            is Settings -> "settings" to json.encodeToString(Settings.serializer(), record)
            is Account -> "account" to json.encodeToString(Account.serializer(), record)
            is Category -> "category" to json.encodeToString(Category.serializer(), record)
            is Transaction -> "transaction" to json.encodeToString(Transaction.serializer(), record)
            is Checkpoint -> "checkpoint" to json.encodeToString(Checkpoint.serializer(), record)
            is Budget -> "budget" to json.encodeToString(Budget.serializer(), record)
            is Rate -> "rate" to json.encodeToString(Rate.serializer(), record)
            is Recurring -> "recurring" to json.encodeToString(Recurring.serializer(), record)
        }
        val file = app.getDatabasePath("hisab.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE records (kind TEXT NOT NULL, id TEXT NOT NULL, updated_at INTEGER NOT NULL, body TEXT NOT NULL, PRIMARY KEY (kind, id))")
            db.execSQL("CREATE TABLE IF NOT EXISTS inbox (fingerprint TEXT PRIMARY KEY, text TEXT NOT NULL, sender TEXT NOT NULL, received_at INTEGER NOT NULL)")
            for (record in data.records()) row(record).let { (kind, body) -> db.execSQL("INSERT INTO records VALUES (?, ?, ?, ?)", arrayOf<Any>(kind, record.id, record.updatedAt, body)) }
            db.execSQL("INSERT INTO inbox VALUES (?, ?, ?, ?)", arrayOf<Any>(SmsImport.fingerprint(waiting), waiting, "CityBank", now - DAY))
            db.version = 2
        }
    }

    private fun oldChoices() {
        app.getSharedPreferences("hisab", Context.MODE_PRIVATE).edit().putString("device", "0ldphone").putBoolean("sms.auto", true).putString("account:EXPENSE", "cash").commit()
    }

    private fun oldLock(method: String) {
        app.getSharedPreferences("hisab.lock", Context.MODE_PRIVATE).edit().apply {
            putString("method", method)
            if (method == "PIN") putString("hash", Pin.hash("2468"))
            putInt("failures", 2)
            putLong("waitUntil", 0)
        }.commit()
        // On a phone it was there before Hisab started, which looks for it first of all.
        ReflectionHelpers.setField(app, "lock\$delegate", lazy { AppLock(app) })
    }

    @Test
    fun everyRecordAndChoiceIsKept() {
        oldDatabase()
        oldChoices()
        val data = runBlocking { app.repository.loaded() }
        // What was deleted stays deleted, and what was written in it is gone now.
        val gone = kept.transactions[1]
        assertEquals(kept.copy(transactions = listOf(kept.transactions[0], gone.erased() as Transaction)), data)
        assertFalse(data.toString().contains("A secret"))
        assertEquals(0, app.repository.unreadable.value)
        assertFalse(app.repository.wasDamaged())
        assertEquals(listOf(waiting), app.repository.waiting.value.map { it.text })

        assertEquals("0ldphone", app.preferences.device)
        assertTrue(app.preferences.readsSms.value)
        assertEquals("cash", app.preferences.lastAccount(EntryType.EXPENSE))
        assertNull(app.preferences.lastAccount(EntryType.INCOME))
        assertFalse("The first start would begin again", app.preferences.welcoming.value)

        // And it goes on from there: a new record, and everything is there again after a restart.
        app.repository.commit(listOf(entry("tea")))
        until("the balance with the new entry") { app.repository.book.value?.summary("cash")?.balance == 600_00L }
        assertEquals(app.repository.data.value, Store(app).load().data)
    }

    @Test
    fun whatWasDeletedIsErasedFromTheFileToo() {
        oldDatabase()
        runBlocking { app.repository.loaded() }
        assertFalse(Store(app).load().data.toString().contains("A secret"))
    }

    @Test
    fun theLockAndItsMinutesAreKept() {
        oldDatabase()
        oldLock("PIN")
        assertEquals(AppLock.Method.PIN, app.lock.method)
        assertTrue(app.lock.locked.value)
        assertEquals(Pin.Check.Incorrect(2), app.lock.unlock("1111"))
        runBlocking { app.repository.loaded() }
        until("the minutes of the old version") { app.lock.delay.value == 15 }
        assertEquals(15, app.repository.data.value!!.settings.autoLockMinutes)
        assertEquals(Pin.Check.Correct, app.lock.unlock("2468"))
        assertFalse(app.lock.locked.value)
        assertEquals("A restart keeps them", 15, AppLock(app).delay.value)
    }

    @Test
    fun lockingRightAwayStaysThatAndIsNotNeverInABackup() {
        oldDatabase(kept.copy(settings = kept.settings.copy(autoLockMinutes = 0)))
        oldLock("DEVICE")
        runBlocking { app.repository.loaded() }
        until("the minutes of the old version") { app.lock.delay.value == 0 }
        // In a backup 0 means "never", as on the website: the nearest it knows is a minute.
        until("the ledger's own minutes") { app.repository.data.value!!.settings.autoLockMinutes == 1 }
        assertEquals(1, (Backup.read(app.repository.backupText("test")) as Backup.Read.Ok).data.settings.autoLockMinutes)
        assertEquals(AppLock.Method.DEVICE, AppLock(app).method)
        assertEquals(0, AppLock(app).delay.value)
    }

    @Test
    fun aLedgerWithoutALockKeepsWhatItsMinutesMean() {
        // "Never", restored from the website's backup: that was never this phone's choice to change.
        oldDatabase(kept.copy(settings = kept.settings.copy(autoLockMinutes = 0)))
        runBlocking { app.repository.loaded() }
        until("the book") { app.repository.book.value != null }
        assertEquals(0, app.repository.data.value!!.settings.autoLockMinutes)
        assertEquals(1, app.lock.delay.value)
    }
}
