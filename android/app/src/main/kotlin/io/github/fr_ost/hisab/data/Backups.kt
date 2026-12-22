package io.github.fr_ost.hisab.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.fr_ost.hisab.BuildConfig
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import java.io.File
import java.io.IOException
import java.security.MessageDigest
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
 * keeps the newest ten, a file for each day. Restoring first keeps a copy of
 * what was here, on this phone, so a restore can be taken back.
 */
class Backups(context: Context, private val repository: Repository) {
    private val context = context.applicationContext
    private val prefs = this.context.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writing = Mutex()
    @Volatile private var scheduledAt = 0L

    data class Place(val uri: String, val name: String, val isFolder: Boolean)

    data class State(
        val place: Place? = null,
        /** When the last backup was written (or found to be up to date), in milliseconds. */
        val savedAt: Long? = null,
        /** Why the last one couldn't be written. */
        val problem: String? = null,
        val saving: Boolean = false,
    )

    private val status = MutableStateFlow(read())
    val state: StateFlow<State> = status.asStateFlow()

    private fun read() = State(
        place = prefs.getString("uri", null)?.let { Place(it, prefs.getString("name", null) ?: "Backup", prefs.getBoolean("folder", false)) },
        savedAt = prefs.getLong("savedAt", 0).takeIf { it > 0 },
        problem = prefs.getString("problem", null),
    )

    /** Keep the backup here from now on, and write the first one. */
    fun choose(uri: Uri, isFolder: Boolean): Job = scope.launch {
        val before = status.value.place
        val problem = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.exceptionOrNull()
        prefs.edit {
            putString("uri", uri.toString())
            putString("name", nameOf(uri, isFolder))
            putBoolean("folder", isFolder)
            remove("savedAt")
            remove("digest")
            // Without a lasting permission the place is only good until Hisab closes.
            if (problem != null) putString("problem", "That place doesn't let Hisab come back to it. Choose another one.") else remove("problem")
        }
        if (before != null && before.uri != uri.toString()) release(before.uri)
        status.value = read()
        save()
    }

    /** Stop keeping a backup there. The files already written stay. */
    fun forget() {
        status.value.place?.let { release(it.uri) }
        prefs.edit { listOf("uri", "name", "folder", "savedAt", "problem", "digest").forEach(::remove) }
        status.value = read()
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB)
    }

    private fun release(uri: String) {
        runCatching { context.contentResolver.releasePersistableUriPermission(uri.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    /**
     * Something was recorded: write it to the backup soon. When the app goes
     * away `saveSoon` does it at once; this job covers an app that is closed
     * before that is done.
     */
    fun changed() {
        // Once a minute is enough: the job runs later than that.
        val now = SystemClock.elapsedRealtime()
        if (scheduledAt != 0L && now - scheduledAt < 60_000L) return
        scheduledAt = now
        val job = JobInfo.Builder(JOB, ComponentName(context, BackupJob::class.java))
            .setMinimumLatency(2 * 60_000L)
            .setOverrideDeadline(60 * 60_000L)
            .build()
        runCatching { context.getSystemService(JobScheduler::class.java)?.schedule(job) }
    }

    fun saveSoon(): Job = scope.launch { save() }

    /**
     * Write the backup now if anything changed since the last one (always
     * with `force`), and the day's copy on this phone; returns what went wrong.
     */
    suspend fun save(force: Boolean = false): String? = writing.withLock {
        val data = repository.loaded()
        // Never write a ledger that is missing records over a backup that has them.
        if (data.isEmpty() || repository.unreadable.value > 0) return null
        // The same ledger gives the same text apart from when it was written.
        val digest = digest(Backup.write(data, "", 0, ""))
        keepCopy(digest)
        val place = status.value.place ?: return null
        if (!force && status.value.problem == null && digest == prefs.getString("digest", null)) return null
        status.value = status.value.copy(saving = true)
        val problem = try {
            val text = repository.backupText(BuildConfig.VERSION_NAME)
            val uri = place.uri.toUri()
            if (place.isFolder) saveToFolder(uri, text) else write(uri, text)
            null
        } catch (_: SecurityException) {
            "Hisab may no longer write there. Choose the place again."
        } catch (e: Exception) {
            "The backup couldn't be written (${(e.message ?: e.javaClass.simpleName).take(120)}). Try again, or choose another place."
        }
        prefs.edit {
            if (problem == null) {
                putLong("savedAt", System.currentTimeMillis())
                putString("digest", digest)
                remove("problem")
            } else {
                putString("problem", problem)
            }
        }
        status.value = read()
        problem
    }

    private fun write(uri: Uri, text: String) = Files.save(context, uri, text.toByteArray(Charsets.UTF_8))

    /** One file for each day, today's rewritten; only the newest ten of Hisab's own stay. */
    private fun saveToFolder(tree: Uri, text: String) {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = fileName(Dates.today())
        val files = list(tree)
        val today = files.firstOrNull { it.second == name }?.first
            ?: DocumentsContract.createDocument(context.contentResolver, folder, "application/json", name)
            ?: throw IOException("The folder doesn't take new files.")
        write(today, text)
        files.filter { DATED.matches(it.second) && it.second != name }.sortedByDescending { it.second }.drop(KEEP - 1).forEach { (old, _) ->
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, old) }
        }
    }

    private fun list(tree: Uri): List<Pair<Uri, String>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val found = mutableListOf<Pair<Uri, String>>()
        context.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) found += DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)) to (cursor.getString(1) ?: "")
        }
        return found
    }

    private fun nameOf(uri: Uri, isFolder: Boolean): String = runCatching {
        val document = if (isFolder) DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) else uri
        context.contentResolver.query(document, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: if (isFolder) "Chosen folder" else "Chosen file"

    // ---- Copies on this phone ----------------------------------------------------

    /** One day's copy, kept by Hisab itself: its date, when it was written, and the file. */
    data class Copy(val date: String, val savedAt: Long, val file: File)

    private val folder get() = File(context.filesDir, "copies")
    private val kept = MutableStateFlow(findCopies())

    /**
     * Copies Hisab keeps by itself, a day each, the newest first: to go back
     * from a mistake, or if the phone's storage damages the records. They go
     * when the app is uninstalled, so they don't replace a backup elsewhere.
     */
    val copies: StateFlow<List<Copy>> = kept.asStateFlow()

    private fun findCopies(): List<Copy> = folder.listFiles().orEmpty()
        .mapNotNull { file -> COPY.matchEntire(file.name)?.let { Copy(it.groupValues[1], file.lastModified(), file) } }
        .sortedByDescending { it.date }

    private fun keepCopy(digest: String) {
        if (digest == prefs.getString("copyDigest", null)) return
        runCatching {
            writeCopy(File(folder.apply { mkdirs() }, "copy-${Dates.today()}.json.gz"))
            prefs.edit { putString("copyDigest", digest) }
            findCopies().drop(KEEP).forEach { it.file.delete() }
        }
        kept.value = findCopies()
    }

    /** Whole or not at all: written beside it first, then put in its place. */
    private fun writeCopy(file: File) {
        val part = File(file.parentFile, file.name + ".part")
        GZIPOutputStream(part.outputStream()).use { it.write(repository.backupText(BuildConfig.VERSION_NAME).toByteArray(Charsets.UTF_8)) }
        if (!part.renameTo(file)) throw IOException("There is no room on this phone to keep a copy of what is here now.")
    }

    private fun readCopy(file: File): Backup.Read = Backup.read(GZIPInputStream(file.inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8))

    fun read(copy: Copy): Backup.Read = readCopy(copy.file)

    // ---- Restoring -------------------------------------------------------------

    private val beforeRestore get() = File(context.filesDir, "before-restore.json.gz")
    private val undoable = MutableStateFlow(findBefore())

    /** When the last restore replaced what was here (milliseconds), while it can still be taken back. */
    val restoredAt: StateFlow<Long?> = undoable.asStateFlow()

    private fun findBefore() = beforeRestore.takeIf { it.length() > 0 }?.lastModified()

    /** Replace everything here with a backup, keeping what was here so it can come back. */
    suspend fun restore(backup: Backup.Read.Ok) = withContext(Dispatchers.IO) {
        val before = repository.loaded().live()
        if (before.accounts.isNotEmpty() || before.transactions.isNotEmpty()) {
            writeCopy(beforeRestore)
            undoable.value = findBefore()
        }
        repository.restore(backup)
    }

    /** Back to what was here before the last restore (and that, in turn, is kept). */
    suspend fun undoRestore(): Backup.Read = withContext(Dispatchers.IO) {
        readCopy(beforeRestore).also { if (it is Backup.Read.Ok) restore(it) }
    }

    /** No copies left on this phone. */
    fun deleteCopies() {
        beforeRestore.delete()
        undoable.value = null
        folder.deleteRecursively()
        kept.value = emptyList()
    }

    companion object {
        private const val JOB = 7
        private const val KEEP = 10
        private val DATED = Regex("""hisab-backup-\d{4}-\d{2}-\d{2}\.json""")
        private val COPY = Regex("""copy-(\d{4}-\d{2}-\d{2})\.json\.gz""")

        fun fileName(date: String) = "hisab-backup-$date.json"
        /** The one file that is rewritten after each change. */
        const val FILE_NAME = "hisab-backup.json"

        private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}

/** Writes the backup after a change when the app was closed before it could. */
class BackupJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            val problem = runCatching { (application as HisabApplication).backups.save() }.getOrNull()
            jobFinished(params, problem != null)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
