package io.github.fr_ost.hisab.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowContentResolver

/**
 * A storage app as Hisab meets it behind Android's file picker: one folder
 * of documents, with the faults real ones have (a permission taken back, a
 * folder deleted, a full disk, no truncating, no renaming, names changed,
 * content that shows only later).
 */
class FakeDocuments : DocumentsProvider() {
    lateinit var folder: File

    /** The person took the permission back, or the storage app did. */
    var refuses = false

    /** Writing fails after a part of it has arrived, this many times. */
    var failsHalfWay = 0

    /** Android stops Hisab after a part of it has arrived. */
    var killsHalfWay = false

    class Killed : Error("Android stopped Hisab here")

    /** What happens elsewhere at the moment a document is opened for writing. */
    var beforeWriting: () -> Unit = {}

    /** Opening for writing doesn't empty the file, whatever is asked. */
    var keepsTheRest = false

    /** The ways to open a document this app knows. */
    var modes = setOf("r", "w", "wt", "rw", "rwt")

    var renames = true
    var deletes = true

    /** Its files are elsewhere, and there is no internet: what is in one can't be read, while what is written waits to be sent. */
    var offline = false

    /** What was written shows only after this many readings (an app that uploads it first). */
    var showsAfter = 0
    private var hidden: ByteArray? = null
    private var toHide = 0

    var writes = 0
        private set

    override fun onCreate() = true

    fun document(name: String): Uri = DocumentsContract.buildDocumentUri(AUTHORITY, "$ROOT/$name")
    val tree: Uri get() = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT)

    fun names(): List<String> = folder.list().orEmpty().sorted()
    fun text(name: String): String = File(folder, name).readText()
    fun put(name: String, text: String) = File(folder, name).writeText(text)

    private fun file(id: String): File {
        if (refuses) throw SecurityException("Permission Denial: opening provider $AUTHORITY")
        return if (id == ROOT) folder else File(folder, id.removePrefix("$ROOT/"))
    }

    private fun existing(id: String): File = file(id).also { if (!it.exists()) throw FileNotFoundException("Missing file for $id") }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode !in modes) throw UnsupportedOperationException("Mode $mode isn't supported")
        val file = existing(documentId)
        if (mode == "r") {
            if (offline) throw FileNotFoundException("The file can't be fetched now")
            val late = hidden
            if (late != null && toHide-- > 0) return ParcelFileDescriptor.open(File.createTempFile("earlier", null).apply { writeBytes(late) }, ParcelFileDescriptor.MODE_READ_ONLY)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        writes++
        beforeWriting()
        if (killsHalfWay) {
            file.writeText(HALF)
            throw Killed()
        }
        if (showsAfter > 0) {
            hidden = file.readBytes()
            toHide = showsAfter
        }
        if (failsHalfWay > 0) {
            failsHalfWay--
            file.writeText(HALF)
            // Not open for writing: the next byte is refused, as on a full disk.
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if ('t' in mode && !keepsTheRest) file.writeText("")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE)
    }

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor = cursor(projection, listOf(documentId to existing(documentId)))

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<String>?, sortOrder: String?): Cursor =
        cursor(projection, existing(parentDocumentId).listFiles().orEmpty().map { "$ROOT/${it.name}" to it })

    private fun cursor(projection: Array<String>?, files: List<Pair<String, File>>): Cursor {
        val columns = projection ?: arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        return MatrixCursor(columns).apply {
            for ((id, file) in files) {
                addRow(columns.map { column ->
                    when (column) {
                        Document.COLUMN_DOCUMENT_ID -> id
                        Document.COLUMN_DISPLAY_NAME -> file.name
                        Document.COLUMN_SIZE -> file.length()
                        Document.COLUMN_LAST_MODIFIED -> file.lastModified()
                        else -> null
                    }
                })
            }
        }
    }

    /** As Android's own storage does: a name that is taken gets a number. */
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = existing(parentDocumentId)
        val name = generateSequence(0) { it + 1 }.map { if (it == 0) displayName else displayName.substringBeforeLast('.') + " ($it)." + displayName.substringAfterLast('.') }.first { !File(parent, it).exists() }
        File(parent, name).createNewFile()
        return "$ROOT/$name"
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        if (!renames) throw UnsupportedOperationException("Rename not supported")
        val file = existing(documentId)
        val to = File(folder, displayName)
        check(!to.exists()) { "$displayName is there already" }
        check(file.renameTo(to))
        return "$ROOT/$displayName"
    }

    override fun deleteDocument(documentId: String) {
        if (!deletes) throw UnsupportedOperationException("Delete not supported")
        existing(documentId).delete()
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) = documentId.startsWith("$parentDocumentId/")
    override fun queryRoots(projection: Array<String>?): Cursor = MatrixCursor(projection ?: emptyArray())

    companion object {
        const val AUTHORITY = "hisab.test.documents"
        private const val ROOT = "root"
        private const val HALF = """{"format":"hisab-backup","vers"""

        fun install(folder: File): FakeDocuments {
            val info = ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            }
            return Robolectric.buildContentProvider(FakeDocuments::class.java).create(info).get().also {
                it.folder = folder
                val door = Door(it)
                door.attachInfo(it.context, ProviderInfo().apply { authority = AUTHORITY })
                ShadowContentResolver.registerProviderInternal(AUTHORITY, door)
            }
        }
    }

    /** Robolectric asks a provider in the words of Android 7, which a documents provider refuses. */
    private class Door(private val documents: FakeDocuments) : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = documents.query(uri, projection, Bundle(), null)
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = documents.call(method, arg, extras)
        override fun openAssetFile(uri: Uri, mode: String) = documents.openAssetFile(uri, mode)
        override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?) = documents.openTypedAssetFile(uri, mimeTypeFilter, opts)
        override fun getType(uri: Uri): String? = documents.getType(uri)
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    }
}
