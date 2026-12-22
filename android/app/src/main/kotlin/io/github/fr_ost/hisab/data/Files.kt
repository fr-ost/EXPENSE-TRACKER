package io.github.fr_ost.hisab.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Files Hisab makes for the person — a report, a list of entries, a backup:
 * kept in the app's cache for as long as another app may be reading them,
 * and handed over with a permission for that one file.
 */
object Files {
    const val CSV = "text/csv"
    const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val PDF = "application/pdf"
    const val JSON = "application/json"

    /** The ways to open a file for writing, the one that empties it first. */
    private val MODES = listOf("wt", "rwt", "w")
    private val LOOK_AGAIN = longArrayOf(0, 200, 500, 1000, 2000)

    private fun folder(context: Context) = File(context.cacheDir, "shared")

    fun make(context: Context, name: String, write: (File) -> Unit): File {
        val file = File(folder(context).apply { mkdirs() }, name)
        write(file)
        return file
    }

    /**
     * Write a file into a place the person chose, and read it back: a file
     * that isn't whole is said to have failed, never "Saved", and what was
     * there before is put back, so a full disk doesn't cost the last good
     * backup. A shorter file over a longer one must leave nothing of it
     * behind ("wt" empties it first; a few storage apps only know the older
     * modes).
     */
    fun save(context: Context, uri: Uri, bytes: ByteArray) {
        val resolver = context.contentResolver
        fun there(): ByteArray? = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        fun write(content: ByteArray, mode: String) = (resolver.openOutputStream(uri, mode) ?: throw IOException("The file can't be opened.")).use { it.write(content) }
        val before = there()

        /** Some storage apps go on showing the old file for a moment. Some places can only be written, not read back. */
        fun arrived(): Boolean {
            for (wait in LOOK_AGAIN) {
                Thread.sleep(wait)
                val now = there() ?: return true
                if (now.contentEquals(bytes)) return true
                if (before == null || !now.contentEquals(before)) return false
            }
            return false
        }

        var failure: Exception = IOException("The file can't be written.")
        for (mode in MODES) {
            try {
                write(bytes, mode)
                if (arrived()) return
                failure = IOException("The file wasn't written completely.")
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        if (before != null && before.isNotEmpty()) {
            for (mode in MODES) if (!there().contentEquals(before)) runCatching { write(before, mode) }
        }
        throw failure
    }

    /** The text of a file the person picked; a file too large to be a backup is refused. */
    fun read(context: Context, uri: Uri, most: Int = 64 * 1024 * 1024): String {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("The file can't be opened.")
        val bytes = input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                if (out.size() > most) throw IOException("The file is too large to be a Hisab backup.")
            }
            out.toByteArray()
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /** Android's share sheet: send it to an app, a person or a printer. */
    fun shareIntent(context: Context, file: File, type: String): Intent {
        val uri = uri(context, file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(type)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newUri(context.contentResolver, file.name, uri)
        return Intent.createChooser(send, null)
    }

    /** Open it in an app that shows this kind of file. */
    fun openIntent(context: Context, file: File, type: String): Intent =
        Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, file), type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Shared files from an earlier day (everything, with `all`): nobody is reading them any more. */
    fun clean(context: Context, all: Boolean = false) {
        val old = System.currentTimeMillis() - 24 * 3_600_000L
        folder(context).listFiles()?.forEach { if (all || it.lastModified() < old) it.delete() }
    }
}
