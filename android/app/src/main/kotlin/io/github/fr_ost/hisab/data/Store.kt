package io.github.fr_ost.hisab.data

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.DefaultDatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import io.github.fr_ost.hisab.IncomingSms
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

/** A message that has just come, kept under `id` until it has been read. */
class ArrivedSms(val id: Long, val message: IncomingSms)

/**
 * Where everything recorded lives on the phone: one table of records, each
 * kept as JSON under its kind and id (a deleted one as an empty tombstone),
 * read once at start and kept in memory; each change is written here as it
 * happens. Beside it, the messages waiting on Import SMS, the fingerprints
 * of those the person skipped, so they don't come back, and for a moment
 * the messages that have just come. One thing happens in it at a time.
 */
class Store private constructor(context: Context, private val damage: Damage) : SQLiteOpenHelper(context, NAME, null, 4, damage) {
    constructor(context: Context) : this(context.applicationContext, Damage(context.applicationContext.getDatabasePath(NAME)))

    private val file: File get() = damage.file
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE records (kind TEXT NOT NULL, id TEXT NOT NULL, updated_at INTEGER NOT NULL, body TEXT NOT NULL, PRIMARY KEY (kind, id))",
        )
        createInbox(db)
        createSkipped(db)
        createArrived(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createInbox(db)
        if (oldVersion < 3) createSkipped(db)
        if (oldVersion < 4) createArrived(db)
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

    /** Messages that have just come: here only until they have been read, usually for less than a second. */
    private fun createArrived(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS arrived (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, sender TEXT NOT NULL, received_at INTEGER NOT NULL)")
    }

    override fun getWritableDatabase(): SQLiteDatabase = opened { super.getWritableDatabase() }

    override fun getReadableDatabase(): SQLiteDatabase = opened { super.getReadableDatabase() }

    /** Android 8 can notice damage as it opens the file and only say "Failed to change locale" (newer versions tell `Damage`): the file is set aside then too, or no change could be saved any more. */
    private inline fun opened(open: () -> SQLiteDatabase): SQLiteDatabase = try {
        open()
    } catch (e: SQLiteException) {
        if (damage.found || generateSequence<Throwable>(e) { it.cause }.none { it is SQLiteDatabaseCorruptException }) throw e
        setAside()
        open()
    }

    // ---- Messages --------------------------------------------------------------

    /** Keep messages that have just come until they are read (`read`), whatever happens to Hisab meanwhile. */
    @Synchronized
    fun arrive(messages: List<IncomingSms>) {
        writableDatabase.transaction {
            for (message in messages) {
                val values = ContentValues().apply {
                    put("text", message.body)
                    put("sender", message.sender)
                    put("received_at", message.receivedAt)
                }
                insertOrThrow("arrived", null, values)
            }
        }
    }

    /** Messages that came and haven't been read, in the order they came. */
    @Synchronized
    fun arrived(): List<ArrivedSms> {
        val found = mutableListOf<ArrivedSms>()
        readableDatabase.rawQuery("SELECT id, sender, text, received_at FROM arrived ORDER BY id LIMIT $AT_ONCE", null).use { cursor ->
            while (cursor.moveToNext()) found += ArrivedSms(cursor.getLong(0), IncomingSms(cursor.getString(1), cursor.getString(2), cursor.getLong(3)))
        }
        return found
    }

    @Synchronized
    fun read(messages: List<ArrivedSms>) {
        writableDatabase.transaction { for (message in messages) delete("arrived", "id = ?", arrayOf(message.id.toString())) }
    }

    @Synchronized
    fun waiting(): List<WaitingSms> {
        val found = mutableListOf<WaitingSms>()
        readableDatabase.rawQuery("SELECT fingerprint, text, sender, received_at FROM inbox ORDER BY received_at DESC", null).use { cursor ->
            while (cursor.moveToNext()) found += WaitingSms(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getLong(3))
        }
        return found
    }

    /** Keep a message for the person, once; beyond `MAX_WAITING` the oldest give way. */
    @Synchronized
    fun keep(message: WaitingSms) = writableDatabase.transaction { put(listOf(message)) }

    @JvmName("putWaiting")
    private fun SQLiteDatabase.put(messages: List<WaitingSms>) {
        for (message in messages) {
            val values = ContentValues().apply {
                put("fingerprint", message.fingerprint)
                put("text", message.text)
                put("sender", message.sender)
                put("received_at", message.receivedAt)
            }
            insertWithOnConflict("inbox", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
        execSQL("DELETE FROM inbox WHERE fingerprint NOT IN (SELECT fingerprint FROM inbox ORDER BY received_at DESC LIMIT $MAX_WAITING)")
    }

    private fun SQLiteDatabase.putSkipped(fingerprint: String) {
        insertWithOnConflict("skipped", null, ContentValues().apply { put("fingerprint", fingerprint) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** These messages no longer wait; `skip`: the person doesn't want them, so they aren't offered again. */
    @Synchronized
    fun forget(fingerprints: Collection<String>, skip: Boolean = false) {
        if (fingerprints.isEmpty()) return
        writableDatabase.transaction {
            for (fingerprint in fingerprints) {
                delete("inbox", "fingerprint = ?", arrayOf(fingerprint))
                if (skip) putSkipped(fingerprint)
            }
        }
    }

    /** Skipped by mistake: these wait again, all of them or none. */
    @Synchronized
    fun bringBack(messages: List<WaitingSms>) = writableDatabase.transaction {
        for (message in messages) delete("skipped", "fingerprint = ?", arrayOf(message.fingerprint))
        put(messages)
    }

    @Synchronized
    fun skipped(): Set<String> {
        val found = HashSet<String>()
        readableDatabase.rawQuery("SELECT fingerprint FROM skipped", null).use { cursor -> while (cursor.moveToNext()) found += cursor.getString(0) }
        return found
    }

    // ---- The ledger ------------------------------------------------------------

    /**
     * What was read, and how many records couldn't be (kept as they are, but
     * missing from the screens). `begunAfresh`: the file was damaged, and this
     * is what the new one holds.
     */
    class Loaded(val data: LedgerData, val unreadable: Int, val begunAfresh: Boolean)

    @Synchronized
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
        return Loaded(data, unreadable, damage.found).also { damage.found = false }
    }

    @Synchronized
    fun save(records: List<Synced>) {
        if (records.isEmpty()) return
        writableDatabase.transaction { put(records) }
    }

    /** These records and no others (a backup restored): all of them or none. */
    @Synchronized
    fun replaceAll(records: List<Synced>) {
        writableDatabase.transaction {
            delete("records", null, null)
            put(records)
        }
    }

    /**
     * The file turned out to be damaged while Hisab was running, and a new one
     * has been begun that lacks everything read so far: write it all (`begin`).
     */
    val begunAfresh: Boolean get() = damage.found

    /** Everything there is, into a new file. */
    @Synchronized
    fun begin(records: List<Synced>, waiting: List<WaitingSms>, skipped: Set<String>) {
        writableDatabase.transaction {
            put(records)
            put(waiting)
            skipped.forEach { putSkipped(it) }
        }
        damage.found = false
    }

    /** Put a damaged file aside, where Android didn't notice the damage itself. */
    @Synchronized
    fun setAside() {
        close()
        damage.setAside()
        SQLiteDatabase.deleteDatabase(file)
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

    /**
     * Everything: the ledger, the messages and what was skipped. The file
     * itself goes, so nothing can be read in what is left of it, and a phone
     * without any room can do it too.
     */
    @Synchronized
    fun wipe() {
        close()
        SQLiteDatabase.deleteDatabase(file)
        if (file.exists()) writableDatabase.transaction { for (table in listOf("records", "inbox", "skipped", "arrived")) delete(table, null, null) }
        damage.found = false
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
     * day's own copy can then be brought back (Backups.copies). What an
     * earlier damage left waits beside it: this one may turn out to have taken
     * nothing (`madeGood`), and that one did.
     */
    private class Damage(val file: File) : DatabaseErrorHandler {
        /** Damage was found since the ledger was last read or written whole. */
        @Volatile var found = false

        override fun onCorruption(db: SQLiteDatabase) {
            setAside()
            DefaultDatabaseErrorHandler().onCorruption(db)
        }

        fun setAside() {
            if (file.length() > 0) {
                if (!found) move(aside, earlier)
                move(file, aside)
            }
            found = true
        }

        fun madeGood() = move(earlier, aside)

        private val aside get() = file.resolveSibling(DAMAGED)
        private val earlier get() = file.resolveSibling(EARLIER)

        /** Where there is nothing to move, nothing is there afterwards. */
        private fun move(from: File, to: File) {
            for (part in PARTS) if (!File(from.path + part).renameTo(File(to.path + part))) File(to.path + part).delete()
        }
    }

    /** When the phone's storage damaged the records (what is left of them is set aside), or null. */
    fun damagedAt(): Long? = file.resolveSibling(DAMAGED).takeIf { it.exists() }?.lastModified()

    fun deleteDamaged() {
        for (name in listOf(DAMAGED, EARLIER)) for (part in PARTS) file.resolveSibling(name + part).delete()
    }

    /** Nothing was lost by the last damage, so it is as if it hadn't been. What an earlier one took is still missing. */
    fun madeGood() = damage.madeGood()

    companion object {
        const val NAME = "hisab.db"
        /** The damaged file set aside, if that ever happened (see Damage). */
        private const val DAMAGED = "hisab-damaged.db"
        private const val EARLIER = "hisab-damaged-before.db"
        /** A database, and what may lie beside it. */
        private val PARTS = listOf("", "-wal")
        /** More than the first look at the inbox brings (`SmsReading.MAX_RECENT`): before there are accounts, all of it waits. */
        const val MAX_WAITING = 2_000
        /** The most messages read in one go. */
        private const val AT_ONCE = 100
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
