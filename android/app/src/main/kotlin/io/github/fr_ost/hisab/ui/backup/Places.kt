package io.github.fr_ost.hisab.ui.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Where a backup is kept and when it was written, in words.

/** The place Android's picker gave, as a person would name it. */
class Whereabouts(
    /** "in Google Drive", "on a memory card", "on this phone (Documents)"; null when it can't be told. */
    val words: String?,
    /** On the phone itself: lost with it. */
    val onPhone: Boolean,
)

fun whereabouts(context: Context, uri: Uri, isFolder: Boolean): Whereabouts = when (uri.authority) {
    "com.google.android.apps.docs.storage" -> Whereabouts("in Google Drive", onPhone = false)
    "com.android.externalstorage.documents" -> {
        // "primary:Documents/Hisab/hisab-backup.json", or the memory card's number instead of "primary".
        val id = runCatching { if (isFolder) DocumentsContract.getTreeDocumentId(uri) else DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty()
        val folder = id.substringAfter(':', "").substringBeforeLast('/', "")
        val inside = if (folder.isEmpty()) "" else " ($folder)"
        if (id.startsWith("primary:") || id.startsWith("home:")) Whereabouts("on this phone$inside", onPhone = true) else Whereabouts("on a memory card$inside", onPhone = false)
    }
    "com.android.providers.downloads.documents" -> Whereabouts("on this phone (Downloads)", onPhone = true)
    "com.android.providers.media.documents" -> Whereabouts("on this phone", onPhone = true)
    // Another app that offers its storage: by the app's own name.
    else -> Whereabouts(
        uri.authority?.let { name -> runCatching { context.packageManager.run { resolveContentProvider(name, 0)?.applicationInfo?.loadLabel(this)?.toString() } }.getOrNull() }?.let { "in $it" },
        onPhone = false,
    )
}

/** What Hisab writes to, by its name: “hisab-backup.json”, the folder “Hisab”. */
val Backups.Place.called: String
    get() = when {
        // The place didn't tell its name (Backups says "Chosen file").
        name.startsWith("Chosen ") -> if (isFolder) "the folder you chose" else "the file you chose"
        else -> if (isFolder) "the folder “$name”" else "“$name”"
    }

/** So long is the name of a backup in a folder up to its day. */
private const val DAY_ENDS = "hisab-backup-2026-12-20".length

/** The backup a place holds: its one file, or the newest in its folder; null when there is none, or it can't be told. */
suspend fun backupIn(context: Context, place: Backups.Place): Uri? = withContext(Dispatchers.IO) {
    val uri = place.uri.toUri()
    if (!place.isFolder) return@withContext uri
    runCatching {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val found = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            while (it.moveToNext()) found += it.getString(0) to it.getString(1).orEmpty()
        }
        // Their names begin with the day: "hisab-backup-2026-12-20.json". Of two of one day, one may have been cut off while it was written.
        val files = found.filter { (_, name) -> name.startsWith("hisab-backup-") && ".json" in name }.sortedByDescending { (_, name) -> name }
        val last = files.filter { (_, name) -> name.take(DAY_ENDS) == files.first().second.take(DAY_ENDS) }.map { (id, _) -> DocumentsContract.buildDocumentUriUsingTree(uri, id) }
        last.singleOrNull() ?: last.firstOrNull { file -> runCatching { Backup.read(Files.read(context, file)) is Backup.Read.Ok }.getOrDefault(false) } ?: last.firstOrNull()
    }.getOrNull()
}

/** Android's picker for a file to read. It opens where the backups are kept, when there is such a place. */
class PickBackup(private val place: Backups.Place?) : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent {
        val at = place?.uri?.toUri()?.let { uri -> if (place.isFolder) runCatching { DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) }.getOrNull() else uri }
        return super.createIntent(context, input).apply { if (at != null) putExtra(DocumentsContract.EXTRA_INITIAL_URI, at) }
    }
}

/** "today, 2:05 pm", "yesterday, 9:10 am", "20 Dec, 2:05 pm". */
fun moment(millis: Long, today: String): String {
    val (date, time) = Dates.local(millis)
    val day = when {
        date == today -> "today"
        date == Dates.addDays(today, -1) -> "yesterday"
        date.take(4) == today.take(4) -> Words.short(date)
        else -> Words.medium(date)
    }
    return "$day, ${clock(time)}"
}

/** "2:05 pm", never with the "pm" alone on the next line. */
fun clock(time: String): String = Words.time(time).replace(' ', '\u00a0')

/** How long ago a day was: "today", "yesterday", "41 days ago". Null for a day that hasn't come. */
fun ago(date: String, today: String): String? = when (val days = Dates.daysBetween(today, date)) {
    0L -> "today"
    1L -> "yesterday"
    in 2L..Long.MAX_VALUE -> "$days days ago"
    else -> null
}
