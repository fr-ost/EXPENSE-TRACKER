package io.github.fr_ost.hisab.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.fr_ost.hisab.BuildConfig
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.phone.Alerts
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Backups that keep themselves up to date, without internet: the person
 * picks a file or a folder once with Android's own picker — on the phone, a
 * memory card, or in an app that offers its storage there, like Google Drive
 * — and Hisab writes the backup there after every change. In a folder it
 * keeps the newest ten, a file for each day. A good backup is never replaced
 * by a broken one, nor without asking by a ledger that has lost records or
 * is another one than the backup's. Restoring first keeps a copy of what was
 * here, on this phone, so a restore can be taken back.
 */
class Backups(context: Context, private val repository: Repository) {
    private val context = context.applicationContext
    private val prefs = this.context.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One backup is written at a time; that can take as long as the storage app likes. */
    private val writing = Mutex()
    /** What is remembered about the place and the job, for a moment only. */
    private val lock = Any()
    private var scheduled = false

    data class Place(val uri: String, val name: String, val isFolder: Boolean)

    data class State(
        val place: Place? = null,
        /** When the last backup was written (or found to be up to date), in milliseconds. */
        val savedAt: Long? = null,
        /** Why the last one couldn't be written. */
        val problem: String? = null,
        val saving: Boolean = false,
        /** Hisab doesn't write over the backup that is there by itself (`problem` says why): only `save(over = true)` does. */
        val held: Boolean = false,
    )

    private val status = MutableStateFlow(read())
    val state: StateFlow<State> = status.asStateFlow()

    private fun read() = State(
        place = prefs.getString("uri", null)?.let { Place(it, prefs.getString("name", null) ?: "Backup", prefs.getBoolean("folder", false)) },
        savedAt = prefs.getLong("savedAt", 0).takeIf { it > 0 },
        problem = prefs.getString("problem", null),
        held = prefs.getBoolean("held", false),
    )

    /** Keep the backup here from now on, and write the first one; `over` a backup that is there already (`atStake`) only when the person wants that. */
    fun choose(uri: Uri, isFolder: Boolean, over: Boolean = false): Job = scope.launch {
        val lasting = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.isSuccess
        val name = nameOf(uri, isFolder)
        val before = synchronized(lock) {
            val before = status.value.place
            prefs.edit {
                // The same one again, as Hisab asks for when it may no longer write there: what this phone wrote there is still its own.
                (if (before?.uri == uri.toString()) PLACE - WROTE else PLACE).forEach(::remove)
                putString("uri", uri.toString())
                putString("name", name)
                putBoolean("folder", isFolder)
                // Without a lasting permission the place is only good until Hisab closes.
                if (!lasting) putString("problem", "That place doesn't let Hisab come back to it. Choose another one.")
            }
            status.value = read()
            before
        }
        if (before != null && before.uri != uri.toString()) release(before.uri)
        save(over = over)
    }

    /** Stop keeping a backup there. The files already written stay. */
    fun forget() {
        synchronized(lock) {
            status.value.place?.let { release(it.uri) }
            prefs.edit { PLACE.forEach(::remove) }
            status.value = read()
            cancelJob()
        }
    }

    private fun release(uri: String) {
        runCatching { context.contentResolver.releasePersistableUriPermission(uri.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    /**
     * Something was recorded: write it to the backup soon. When the app goes
     * away `saveSoon` does it at once; this job covers an app that is closed,
     * or a phone that is switched off, before that is done.
     */
    fun changed() {
        synchronized(lock) {
            // The one that is waiting covers this change too.
            if (scheduled) return
            scheduled = true
            val job = JobInfo.Builder(JOB, ComponentName(context, BackupJob::class.java))
                .setMinimumLatency(2 * 60_000L)
                .setOverrideDeadline(60 * 60_000L)
                .setPersisted(true)
                .build()
            runCatching { context.getSystemService(JobScheduler::class.java)?.schedule(job) }
        }
    }

    private fun cancelJob() {
        scheduled = false
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB)
    }

    fun saveSoon(): Job = scope.launch { save() }

    /**
     * The job's turn. Says whether another try is worth waking the phone up
     * for: not when only the person can put it right, and not for ever.
     */
    internal suspend fun saveByJob(): Boolean {
        // What is recorded from now on needs another one.
        synchronized(lock) { scheduled = false }
        val problem = save()
        return problem != null && !status.value.held && problem !in listOf(NO_RECORDS, NOT_ALLOWED, NO_FILE, NO_FOLDER) && prefs.getInt("tries", 0) < MAX_TRIES
    }

    /**
     * Write the backup now if anything changed since the last one (with
     * `again` also if nothing has), and the day's copy on this phone; returns
     * what went wrong. A backup that must not be lost (`State.held`) is
     * written over only with `over`: the person's own yes.
     */
    suspend fun save(again: Boolean = false, over: Boolean = false): String? {
        if (!repository.ready()) return NO_RECORDS
        return writing.withLock {
            try {
                write(repository.loaded(), again || over, over)
            } catch (_: OutOfMemoryError) {
                // Nobody looks on here: Hisab would be stopped, and again after the next change.
                status.value.place?.let { fail(it, "This phone hasn't enough memory for it just now. Hisab tries again by itself.") }
            }
        }
    }

    private fun write(data: LedgerData, again: Boolean, over: Boolean): String? {
        // A name and the starter categories are nothing to keep yet, and never replace a file that holds more.
        if (!hasAnything(data)) return null
        val place = status.value.place
        val digest = digestOf(data)
        val missing = missing()
        if (missing == null) keepCopy(data, digest)
        if (place == null) return null
        return try {
            if (!again && status.value.problem == null && digest == prefs.getString("digest", null) && isStillThere(place)) {
                cancelIfSaved(data)
                return null
            }
            if (!over) {
                if (isFromBefore(missing)) return fail(place, lossSaid(), held = true)
                other(place, data)?.let { return fail(place, it, held = true) }
            }
            val content = ByteArrayOutputStream().also { repository.backup(it, BuildConfig.VERSION_NAME, data = data) }.toByteArray()
            synchronized(lock) {
                if (!isStill(place)) return null
                prefs.edit(commit = true) {
                    // Taken back once it is whole: should Hisab be stopped half way, it is written again.
                    remove("digest")
                    putString("written", (listOf(digest(content)) + written()).take(KNOWN).joinToString(" "))
                }
                status.value = status.value.copy(saving = true)
            }
            if (place.isFolder) saveToFolder(place.uri.toUri(), content) else Files.save(context, place.uri.toUri(), content)
            synchronized(lock) {
                // Another place was chosen meanwhile, or none: its own backup is not this one.
                if (!isStill(place)) return null
                prefs.edit(commit = true) {
                    putLong("savedAt", System.currentTimeMillis())
                    putString("digest", digest)
                    putBoolean("ours", true)
                    if (missing == null) remove("without") else putString("without", missing)
                    listOf("problem", "held", "tries").forEach(::remove)
                }
                status.value = read()
            }
            cancelIfSaved(data)
            null
        } catch (_: SecurityException) {
            fail(place, NOT_ALLOWED)
        } catch (_: NoFolder) {
            fail(place, NO_FOLDER)
        } catch (e: Exception) {
            val gone = !place.isFolder && runCatching { displayName(place.uri.toUri()) == null }.getOrDefault(false)
            fail(place, if (gone) NO_FILE else "The backup couldn't be written (${(e.message ?: e.javaClass.simpleName).take(120)}). Try again, or choose another place.")
        }
    }

    private fun hasAnything(data: LedgerData) = data.accounts.any { !it.deleted } || data.transactions.any { !it.deleted }

    private fun isStill(place: Place) = status.value.place?.uri == place.uri

    private fun fail(place: Place, problem: String, held: Boolean = false): String? = synchronized(lock) {
        if (!isStill(place)) return null
        prefs.edit {
            putString("problem", problem)
            putBoolean("held", held)
            putInt("tries", prefs.getInt("tries", 0) + 1)
        }
        status.value = read()
        problem
    }

    /** Nothing has changed since what was just saved: the job has nothing left to do. */
    private fun cancelIfSaved(data: LedgerData) = synchronized(lock) { if (repository.data.value === data) cancelJob() }

    // ---- What must not be written over -----------------------------------------------

    /** A mark for the records this phone has lost (damaged storage, records that can't be read), or null. */
    private fun loss(): String? {
        val damaged = repository.damagedAt()
        val unreadable = repository.unreadable.value
        return if (damaged == null && unreadable == 0) null else "$damaged/$unreadable"
    }

    private val settled = MutableStateFlow(prefs.getString("accepted", null))

    /** The loss the person has said is none (`nothingIsMissing`). */
    val accepted: StateFlow<String?> = settled.asStateFlow()

    /** The phone's storage damaged the records once, and nobody has said yet whether anything is missing. */
    fun asksAboutDamage(): Boolean = repository.damagedAt().let { it != null && accepted.value?.substringBefore('/') != "$it" }

    /** The person's word after a damage: from here on the copies and the backup follow what is here now. */
    fun nothingIsMissing(): Job = scope.launch {
        loss()?.let(::accept)
        save()
    }

    private fun accept(loss: String?) {
        prefs.edit { putString("accepted", loss) }
        settled.value = loss
    }

    /** Records the copies and the backup from before still have and this phone doesn't, as long as the person hasn't said that nothing is missing: a mark for them. */
    private fun missing(): String? {
        val loss = loss()
        // It is made good: what was said about it is no word on the next one.
        if (loss == null && accepted.value != null) accept(null)
        return loss?.takeIf { it != accepted.value }
    }

    /** Is the backup in the place one of those, not written again since? (In a place just chosen `other` looks for what isn't here.) */
    private fun isFromBefore(missing: String?): Boolean = missing != null && prefs.getBoolean("ours", false) && missing != prefs.getString("without", null)

    private fun lossSaid(): String = repository.unreadable.value.let { count ->
        if (count > 0) "${Words.count(count, "record")} on this phone can't be read, so the backup from before is left as it is. Restore it to have them back."
        else "This phone's storage damaged what was recorded, so the backup from before is left as it is. Restore it to have everything back."
    }

    /** Marks of what this phone wrote in the place, the last first: whatever else is there comes from another phone, or by hand. */
    private fun written(): List<String> = prefs.getString("written", null)?.split(' ').orEmpty()

    /**
     * What is in the place already, in words, when writing there would lose
     * it: in a new place the backup of the phone before this one, and later
     * that of another phone that keeps its own in the same file or folder.
     */
    private fun other(place: Place, data: LedgerData): String? {
        val ours = prefs.getBoolean("ours", false)
        // Written last by a Hisab that didn't note yet what it wrote.
        if (ours && written().isEmpty()) return null
        if (!place.isFolder) return inTheWay(place.uri.toUri(), data, ours)
        val files = list(place.uri.toUri())
        // Only today's is written over; but in a new folder nothing is begun beside a newer ledger.
        val newest = if (ours) null else files.maxOfOrNull { it.date }
        return files.filter { it.date == Dates.today() || it.date == newest }.firstNotNullOfOrNull { inTheWay(it.uri, data, ours) }
    }

    private fun inTheWay(file: Uri, data: LedgerData, ours: Boolean): String? {
        val content = runCatching { Files.bytes(context, file) }.getOrElse {
            // Perhaps only just now: it is elsewhere, and there is no internet. What is written there would still arrive.
            return if (!ours && sizeOf(file) > 0) "What is in the file there can't be read just now, so nothing is written over it. Try again later, or choose another place." else null
        }
        if (digest(content) in written()) return null
        return when (val there = Backup.read(content.toString(Charsets.UTF_8))) {
            is Backup.Read.Bad -> "There is a backup in it already that this Hisab can't use: it may be from a newer one. Update Hisab, or choose another place.".takeIf { there.isBackup }
            is Backup.Read.Ok -> {
                if (!holdsMore(there, data)) return null
                val made = runCatching { Dates.local(Instant.parse(there.exportedAt).toEpochMilli()).first }.getOrDefault(there.asOf)
                "There is another backup in it already: ${Words.count(there.data.transactions.size, "transaction")}, saved on ${Words.medium(made)}. Restore that one if you need it."
            }
        }
    }

    /**
     * The backup in this file, if it holds accounts or entries that aren't
     * here: the ledger of the last phone, say, or a later state of this one.
     * Perhaps it is the only one, so nothing is written over it unasked.
     */
    fun atStake(file: Uri, data: LedgerData): Backup.Read.Ok? =
        (runCatching { Backup.read(Files.read(context, file)) }.getOrNull() as? Backup.Read.Ok)?.takeIf { holdsMore(it, data) }

    private fun holdsMore(there: Backup.Read.Ok, data: LedgerData): Boolean {
        // The moment a record was made stays with it, through every change and in a backup.
        fun <T : Synced> lacks(here: List<T>, there: List<T>, made: (T) -> Long): Boolean {
            val mine = here.filterNot { it.deleted }.groupingBy(made).eachCount()
            return there.groupingBy(made).eachCount().any { (at, count) -> count > (mine[at] ?: 0) }
        }
        return lacks(data.accounts, there.data.accounts) { it.createdAt } || lacks(data.transactions, there.data.transactions) { it.createdAt }
    }

    /** Looked at twice a day at most, while nothing changes: a backup that was deleted or moved, or isn't what was written any more, is no backup. */
    private fun isStillThere(place: Place): Boolean {
        val savedAt = status.value.savedAt ?: return false
        val now = System.currentTimeMillis()
        if (now - savedAt in 0 until LOOK_AFTER) return true
        val uri = place.uri.toUri()
        val files = if (place.isFolder) list(uri).sortedByDescending { it.date }.map { it.uri } else listOfNotNull(uri.takeIf { displayName(it) != null })
        val last = written().firstOrNull()
        // What can't be read just now is taken to be what it was.
        val there = files.any { last == null || runCatching { digest(Files.bytes(context, it)) == last }.getOrDefault(true) }
        if (there) synchronized(lock) {
            if (isStill(place)) {
                prefs.edit { putLong("savedAt", now) }
                status.value = read()
            }
        }
        return there
    }

    // ---- Writing ---------------------------------------------------------------------

    /** The folder can't be found: deleted, or on a memory card that isn't in the phone. */
    private class NoFolder : IOException()

    /** One of Hisab's own files in the folder. `plain`: it has the name it should, and not one it was given on the way there. */
    private class Dated(val uri: Uri, val date: String, val plain: Boolean)

    /**
     * One file for each day. Today's is written beside the one that is there
     * and takes its place once it is whole, so there is a good one at any
     * moment. Only the newest ten of Hisab's own stay.
     */
    private fun saveToFolder(tree: Uri, content: ByteArray) {
        val resolver = context.contentResolver
        val today = Dates.today()
        val all = list(tree)
        val before = all.filter { it.date == today }
        // Two of today already: the storage app doesn't delete files, or Hisab was stopped in between. Then no third.
        val beside = if (before.size > 1) null else {
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            runCatching { DocumentsContract.createDocument(resolver, folder, Files.JSON, if (before.isEmpty()) fileName(today) else "hisab-backup-$today.new.json") }.getOrNull()
        }
        val file = beside ?: before.minByOrNull { it.plain }?.uri ?: throw IOException("The folder doesn't take new files.")
        try {
            Files.save(context, file, content)
        } catch (e: Exception) {
            if (file == beside && before.none { it.uri == file }) delete(file)
            throw e
        }
        val others = before.filter { it.uri != file }
        val alone = others.map { delete(it.uri) }.all { it }
        val isPlain = if (file == beside) before.isEmpty() else before.any { it.uri == file && it.plain }
        if (alone && !isPlain) runCatching { DocumentsContract.renameDocument(resolver, file, fileName(today)) }
        val stay = newest(all.map { it.date } + today, today)
        all.filter { it.date !in stay }.forEach { delete(it.uri) }
    }

    private fun delete(file: Uri): Boolean = runCatching { DocumentsContract.deleteDocument(context.contentResolver, file) }.getOrDefault(false)

    /** Hisab's own files in the folder. */
    private fun list(tree: Uri): List<Dated> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val found = mutableListOf<Dated>()
        (context.contentResolver.query(children, columns, null, null, null) ?: throw NoFolder()).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1).orEmpty()
                val date = DATED.matchEntire(name)?.groupValues?.get(1) ?: continue
                found += Dated(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)), date, plain = name == fileName(date))
            }
        }
        return found
    }

    /** What a document is called where it is kept; null when it isn't there. */
    private fun displayName(document: Uri): String? =
        context.contentResolver.query(document, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0).orEmpty() else null }

    /** How large a file is, where that is known. */
    private fun sizeOf(file: Uri): Long = runCatching {
        context.contentResolver.query(file, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    }.getOrNull() ?: 0

    private fun nameOf(uri: Uri, isFolder: Boolean): String = runCatching {
        displayName(if (isFolder) DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) else uri)?.takeIf { it.isNotBlank() }
    }.getOrNull() ?: if (isFolder) "Chosen folder" else "Chosen file"

    // ---- Copies on this phone ----------------------------------------------------

    /** One day's copy, kept by Hisab itself: its date, when it was written, and the file. */
    data class Copy(val date: String, val savedAt: Long, val file: File)

    private val folder get() = File(context.filesDir, "copies")
    private val kept = MutableStateFlow(findCopies())
    private val copying = Any()

    /**
     * Copies Hisab keeps by itself, a day each, the newest first: to go back
     * from a mistake, or if the phone's storage damages the records. They go
     * when the app is uninstalled, so they don't replace a backup elsewhere.
     */
    val copies: StateFlow<List<Copy>> = kept.asStateFlow()

    private fun findCopies(): List<Copy> = folder.listFiles().orEmpty()
        .mapNotNull { file -> COPY.matchEntire(file.name)?.let { Copy(it.groupValues[1], file.lastModified(), file) } }
        .sortedByDescending { it.date }

    private fun keepCopy(data: LedgerData, digest: String) {
        synchronized(copying) {
            // Nothing of a ledger that was erased meanwhile comes back.
            if (digest == prefs.getString("copyDigest", null) || repository.data.value?.isEmpty() != false) return
            val today = Dates.today()
            // Today's is from before a restore, and stays until the next day has its own.
            if (prefs.getString("restoredOn", null) == today && findCopies().any { it.date == today }) return
            runCatching {
                writeCopy(File(folder.apply { mkdirs() }, "copy-$today.json.gz"), data)
                prefs.edit { putString("copyDigest", digest) }
                val stay = newest(findCopies().map { it.date }, today)
                findCopies().filter { it.date !in stay }.forEach { it.file.delete() }
            }
            kept.value = findCopies()
        }
    }

    /** Whole or not at all: written beside it first, then put in its place. */
    private fun writeCopy(file: File, data: LedgerData) {
        val part = File(file.parentFile, file.name + ".part")
        try {
            FileOutputStream(part).use { out ->
                val zip = GZIPOutputStream(out)
                repository.backup(zip, BuildConfig.VERSION_NAME, data = data)
                zip.finish()
                out.fd.sync()
            }
            if (!part.renameTo(file)) throw IOException(NO_ROOM)
        } catch (e: IOException) {
            part.delete()
            throw IOException(NO_ROOM, e)
        }
    }

    private fun readCopy(file: File): Backup.Read = Backup.read(GZIPInputStream(file.inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8))

    fun read(copy: Copy): Backup.Read = readCopy(copy.file)

    // ---- Restoring -------------------------------------------------------------

    private val beforeRestore get() = File(context.filesDir, "before-restore.json.gz")
    private val undoable = MutableStateFlow(findBefore())
    private val restoring = Mutex()

    /** When the last restore replaced what was here (milliseconds), while it can still be taken back. */
    val restoredAt: StateFlow<Long?> = undoable.asStateFlow()

    private fun findBefore() = beforeRestore.takeIf { it.length() > 0 }?.lastModified()

    /**
     * Replace everything here with a backup, keeping what was here so it can
     * come back. When that fails nothing has changed, and the restore before
     * this one can still be taken back.
     */
    suspend fun restore(backup: Backup.Read.Ok) = withContext(Dispatchers.IO) {
        restoring.withLock {
            repository.loaded()
            val earlier = File(beforeRestore.path + ".earlier")
            val present = File(beforeRestore.path + ".present")
            var kept = false
            try {
                // What is here at the very moment it is replaced: an SMS may just have been added.
                repository.restore(backup) { now ->
                    if (hasAnything(now)) {
                        writeCopy(present, now)
                        // Also as today's copy: when this was the wrong file, the next restore replaces the one above.
                        if (missing() == null) keepCopy(now, digestOf(now))
                    }
                    if (hasAnything(now) || todaysHasMore(backup)) prefs.edit { putString("restoredOn", Dates.today()) }
                    beforeRestore.renameTo(earlier)
                    present.renameTo(beforeRestore)
                    kept = true
                    // The one in the place may have more than this one: it is looked at first, as in a place just chosen.
                    if (isFromBefore(missing())) prefs.edit(commit = true) { listOf("ours", "written").forEach(::remove) }
                    // Budgets that are used up in the backup are no news.
                    runCatching { Alerts.reset(context, Book(backup.data, Dates.today())) }
                }
            } catch (e: Exception) {
                if (kept) {
                    beforeRestore.delete()
                    earlier.renameTo(beforeRestore)
                }
                throw e
            }
            earlier.delete()
            undoable.value = findBefore()
        }
    }

    /** Does today's copy hold what this backup doesn't? After a damage it may be all that is left of today. */
    private fun todaysHasMore(backup: Backup.Read.Ok): Boolean {
        val copy = findCopies().firstOrNull { it.date == Dates.today() } ?: return false
        return (runCatching { read(copy) }.getOrNull() as? Backup.Read.Ok)?.let { holdsMore(it, backup.data) } == true
    }

    /** Back to what was here before the last restore (and that, in turn, is kept). */
    suspend fun undoRestore(): Backup.Read = withContext(Dispatchers.IO) {
        readCopy(beforeRestore).also { if (it is Backup.Read.Ok) restore(it) }
    }

    /** No copies left on this phone, and nothing remembered about what was missing from it. */
    fun deleteCopies() = synchronized(copying) {
        context.filesDir.listFiles { file -> file.name.startsWith(beforeRestore.name) }?.forEach { it.delete() }
        undoable.value = null
        folder.deleteRecursively()
        prefs.edit { listOf("copyDigest", "restoredOn", "accepted").forEach(::remove) }
        settled.value = null
        kept.value = emptyList()
    }

    private var known: Pair<LedgerData, String>? = null

    /** The same ledger gives the same text apart from when it was written. */
    private fun digestOf(data: LedgerData): String = known?.takeIf { it.first === data }?.second
        ?: MessageDigest.getInstance("SHA-256").also { Backup.write(data, "", 0, "", DigestOutputStream(Nowhere, it)) }.inHex().also { known = data to it }

    private object Nowhere : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    companion object {
        private const val JOB = 7
        /** The days whose copies stay on the phone, and whose files stay in a folder. The privacy policy names the number. */
        internal const val KEEP = 10
        private const val LOOK_AFTER = 12 * 3_600_000L
        /** How often the job comes back after a failure (it waits longer each time); after that Hisab tries when it is opened. */
        private const val MAX_TRIES = 5
        private const val NO_RECORDS = "This phone doesn't give Hisab its records."
        private const val NO_FILE = "The backup isn't there any more. Choose a place again."
        private const val NOT_ALLOWED = "Hisab may no longer write there. Choose the place again."
        private const val NO_FOLDER = "The folder can't be found. If it is on a memory card, put that back in the phone, or choose another place."
        private const val NO_ROOM = "There is no room on this phone to keep a copy of what is here now."
        /** So many of the last texts written are known again: a storage app may go on showing an earlier one. */
        private const val KNOWN = 5
        /** Everything remembered about the place, apart from the copies. */
        private val PLACE = listOf("uri", "name", "folder", "savedAt", "problem", "held", "digest", "written", "ours", "without", "tries")
        /** Of that, what tells this phone's own backup from another. */
        private val WROTE = setOf("written", "ours", "without")
        /** Hisab's own files, also as a storage app names a second one ("… (1).json", ".json (1)"). */
        private val DATED = Regex("""hisab-backup-(\d{4}-\d{2}-\d{2})(?:\.new)?(?: ?\(\d+\))?\.json(?: ?\(\d+\))?""")
        private val COPY = Regex("""copy-(\d{4}-\d{2}-\d{2})\.json\.gz""")

        fun fileName(date: String) = "hisab-backup-$date.json"
        /** The one file that is rewritten after each change. */
        const val FILE_NAME = "hisab-backup.json"

        /** The days whose files stay: the newest ten. A day still to come was written with the clock set wrong and doesn't push out a real one. */
        private fun newest(dates: List<String>, today: String): Set<String> =
            dates.distinct().sortedWith(compareBy<String> { it > today }.thenByDescending { it }).take(KEEP).toSet()

        private fun digest(content: ByteArray) = MessageDigest.getInstance("SHA-256").also { it.update(content) }.inHex()

        private fun MessageDigest.inHex() = digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}

/** Writes the backup after a change when the app was closed before it could. */
class BackupJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        val backups = (application as HisabApplication).backups
        scope.launch {
            jobFinished(params, runCatching { backups.saveByJob() }.getOrDefault(false))
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
