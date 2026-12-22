package io.github.fr_ost.hisab.data

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.DefaultDatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Transaction
import java.io.File
import kotlinx.serialization.json.Json

/** A message waiting on Import SMS: its fingerprint (SmsImport.fingerprint), text, sender and when it came. */
data class WaitingSms(val fingerprint: String, val text: String, val sender: String, val receivedAt: Long)

/**
 * Where everything recorded lives on the phone: one table of records, each
 * kept as JSON under its kind and id (a deleted one as an empty tombstone),
 * read once at start and kept in memory; each change is written here as it
 * happens. Beside it, the messages waiting on Import SMS and the
 * fingerprints of those the person skipped, so they don't come back.
 */
class Store(context: Context) : SQLiteOpenHelper(context.applicationContext, NAME, null, 3, KeepDamaged(context.applicationContext)) {
    private val file: File = context.applicationContext.getDatabasePath(NAME)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE records (kind TEXT NOT NULL, id TEXT NOT NULL, updated_at INTEGER NOT NULL, body TEXT NOT NULL, PRIMARY KEY (kind, id))",
        )
        createInbox(db)
        createSkipped(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createInbox(db)
        if (oldVersion < 3) createSkipped(db)
    }

    /**
     * Bank and wallet messages the phone received that wait for the person
     * (see SmsImport.receive). Not ledger data: a backup leaves them out.
     */
    private fun createInbox(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS inbox (fingerprint TEXT PRIMARY KEY, text TEXT NOT NULL, sender TEXT NOT NULL, received_at INTEGER NOT NULL)",
        )
    }

    /** Messages the person skipped: only their fingerprints, never their text. */
    private fun createSkipped(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS skipped (fingerprint TEXT PRIMARY KEY)")
    }

    fun waiting(): List<WaitingSms> {
        val found = mutableListOf<WaitingSms>()
        readableDatabase.rawQuery("SELECT fingerprint, text, sender, received_at FROM inbox ORDER BY received_at DESC", null).use { cursor ->
            while (cursor.moveToNext()) found += WaitingSms(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getLong(3))
        }
        return found
    }

    /** Keep a message for the person, once; beyond `MAX_WAITING` the oldest give way. */
    fun keep(message: WaitingSms) {
        writableDatabase.transaction {
            val values = ContentValues().apply {
                put("fingerprint", message.fingerprint)
                put("text", message.text)
                put("sender", message.sender)
                put("received_at", message.receivedAt)
            }
            insertWithOnConflict("inbox", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            execSQL(
                "DELETE FROM inbox WHERE fingerprint NOT IN (SELECT fingerprint FROM inbox ORDER BY received_at DESC LIMIT $MAX_WAITING)",
            )
        }
    }

    /** These messages no longer wait; `skip`: the person doesn't want them, so they aren't offered again. */
    fun forget(fingerprints: Collection<String>, skip: Boolean = false) {
        if (fingerprints.isEmpty()) return
        writableDatabase.transaction {
            for (fingerprint in fingerprints) {
                delete("inbox", "fingerprint = ?", arrayOf(fingerprint))
                if (skip) insertWithOnConflict("skipped", null, ContentValues().apply { put("fingerprint", fingerprint) }, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
    }

    /** Skipped by mistake: it may come back. */
    fun unskip(fingerprints: Collection<String>) {
        writableDatabase.transaction { for (fingerprint in fingerprints) delete("skipped", "fingerprint = ?", arrayOf(fingerprint)) }
    }

    fun skipped(): Set<String> {
        val found = HashSet<String>()
        readableDatabase.rawQuery("SELECT fingerprint FROM skipped", null).use { cursor -> while (cursor.moveToNext()) found += cursor.getString(0) }
        return found
    }

    /** What was read, and how many records couldn't be (kept as they are, but missing from the screens). */
    class Loaded(val data: LedgerData, val unreadable: Int)

    fun load(): Loaded {
        val rows = mutableMapOf<String, MutableList<String>>()
        var unreadable = 0
        readableDatabase.rawQuery("SELECT kind, body FROM records", null).use { cursor ->
            while (cursor.moveToNext()) rows.getOrPut(cursor.getString(0)) { mutableListOf() } += cursor.getString(1)
        }
        fun <T> decode(kind: String, read: (String) -> T): List<T> = rows[kind].orEmpty().mapNotNull { body ->
            // A record this version can't read is left alone rather than lost.
            runCatching { read(body) }.getOrNull().also { if (it == null) unreadable++ }
        }
        val data = LedgerData(
            settings = decode(SETTINGS) { json.decodeFromString(Settings.serializer(), it) }.firstOrNull() ?: Settings(),
            accounts = decode(ACCOUNT) { json.decodeFromString(Account.serializer(), it) },
            categories = decode(CATEGORY) { json.decodeFromString(Category.serializer(), it) },
            transactions = decode(TRANSACTION) { json.decodeFromString(Transaction.serializer(), it) },
            checkpoints = decode(CHECKPOINT) { json.decodeFromString(Checkpoint.serializer(), it) },
            budgets = decode(BUDGET) { json.decodeFromString(Budget.serializer(), it) },
            rates = decode(RATE) { json.decodeFromString(Rate.serializer(), it) },
            recurring = decode(RECURRING) { json.decodeFromString(Recurring.serializer(), it) },
        )
        return Loaded(data, unreadable)
    }

    fun save(records: List<Synced>) {
        if (records.isEmpty()) return
        writableDatabase.transaction { put(records) }
    }

    /** These records and no others (a backup restored): all of them or none. */
    fun replaceAll(records: List<Synced>) {
        writableDatabase.transaction {
            delete("records", null, null)
            put(records)
        }
    }

    private fun SQLiteDatabase.put(records: List<Synced>) {
        for (record in records) {
            val (kind, body) = encode(record)
            val values = ContentValues().apply {
                put("kind", kind)
                put("id", record.id)
                put("updated_at", record.updatedAt)
                put("body", body)
            }
            insertWithOnConflict("records", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** Everything: the ledger, the waiting messages and what was skipped. */
    fun wipe() {
        writableDatabase.transaction {
            delete("records", null, null)
            delete("inbox", null, null)
            delete("skipped", null, null)
        }
        // Deleted rows would stay readable in the file until it is rewritten.
        writableDatabase.execSQL("VACUUM")
    }

    private fun encode(record: Synced): Pair<String, String> = when (record) {
        is Settings -> SETTINGS to json.encodeToString(Settings.serializer(), record)
        is Account -> ACCOUNT to json.encodeToString(Account.serializer(), record)
        is Category -> CATEGORY to json.encodeToString(Category.serializer(), record)
        is Transaction -> TRANSACTION to json.encodeToString(Transaction.serializer(), record)
        is Checkpoint -> CHECKPOINT to json.encodeToString(Checkpoint.serializer(), record)
        is Budget -> BUDGET to json.encodeToString(Budget.serializer(), record)
        is Rate -> RATE to json.encodeToString(Rate.serializer(), record)
        is Recurring -> RECURRING to json.encodeToString(Recurring.serializer(), record)
    }

    /**
     * Android deletes a database it finds damaged. Hisab sets it aside first
     * (hisab-damaged.db), so nothing is lost for good, and starts empty; the
     * day's own copy can then be brought back (Backups.copies).
     */
    private class KeepDamaged(private val context: Context) : DatabaseErrorHandler {
        override fun onCorruption(db: SQLiteDatabase) {
            val file = context.getDatabasePath(NAME)
            for (part in listOf("", "-wal")) {
                val damaged = File(file.path + part)
                if (damaged.length() > 0) damaged.renameTo(File(file.parentFile, DAMAGED + part))
            }
            DefaultDatabaseErrorHandler().onCorruption(db)
        }
    }

    /** The phone's storage damaged the records at some point: what is left of them is set aside. */
    fun wasDamaged(): Boolean = file.resolveSibling(DAMAGED).exists()

    fun deleteDamaged() {
        for (part in listOf("", "-wal")) file.resolveSibling(DAMAGED + part).delete()
    }

    companion object {
        const val NAME = "hisab.db"
        /** The damaged file set aside, if that ever happened (see KeepDamaged). */
        private const val DAMAGED = "hisab-damaged.db"
        const val MAX_WAITING = 500
        private const val SETTINGS = "settings"
        private const val ACCOUNT = "account"
        private const val CATEGORY = "category"
        private const val TRANSACTION = "transaction"
        private const val CHECKPOINT = "checkpoint"
        private const val BUDGET = "budget"
        private const val RATE = "rate"
        private const val RECURRING = "recurring"
    }
}
