package io.github.fr_ost.hisab.ui.lock

import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.CreateFile
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.welcome.contents
import io.github.fr_ost.hisab.ui.welcome.whenMade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What a button needs to have the person choose where the backup is kept: `looking` while the file they picked is looked into. */
internal class BackupPlace(val looking: Boolean, val choose: () -> Unit)

/**
 * The file the person picked, before Hisab writes to it. Someone with a new
 * phone may well pick the old one's backup: one that holds what isn't here
 * (`Backups.atStake`) isn't written over unasked. There is one of these as
 * long as Hisab runs, so a rotation loses nothing.
 */
@Stable
private class Picked(private val app: HisabApplication) {
    var looking by mutableStateOf(false)
        private set

    /** The file and the backup that is in it, until the person has said what becomes of it. */
    var other by mutableStateOf<Pair<Uri, Backup.Read.Ok>?>(null)

    private var last: Job? = null

    fun lookInto(uri: Uri) {
        // Another file after all: the last one picked counts.
        last?.cancel()
        looking = true
        last = app.scope.launch(Dispatchers.Main) {
            // On its own, so that an app that never hands the file over can be left waiting.
            val looked = app.scope.async(Dispatchers.IO) { runCatching { if (isNew(uri)) null else app.backups.atStake(uri, app.repository.loaded()) }.getOrNull() }
            val found = withTimeoutOrNull(30_000) { looked.await() }
            if (found == null) keep(uri) else other = uri to found
            looking = false
        }
    }

    fun keep(uri: Uri, over: Boolean = false) {
        other = null
        app.backups.choose(uri, isFolder = false, over = over)
    }

    private fun isNew(uri: Uri): Boolean = app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
        ?.use { it.moveToFirst() && !it.isNull(0) && it.getLong(0) == 0L } == true
}

/**
 * Has the person choose a file with Android's picker; from then on Hisab
 * writes the backup there after every change (Backups). `name` keeps two
 * places it is asked from apart; with `onRestore` a backup that is in the file
 * already can be restored first.
 */
@Composable
internal fun rememberBackupPlace(name: String, onRestore: ((Backup.Read.Ok, Uri) -> Unit)? = null): BackupPlace {
    val app = LocalApp.current
    val notices = LocalNotices.current
    val picked = remember { app.desk.getOrPut("place.$name") { Picked(app) } as Picked }
    val picker = rememberLauncherForActivityResult(CreateFile) { uri -> if (uri != null) picked.lookInto(uri) }
    val choose = {
        app.lock.expectReturn()
        try {
            picker.launch(Backups.FILE_NAME to Files.JSON)
        } catch (_: ActivityNotFoundException) {
            notices.problem("This phone has no app for choosing where to save.")
        }
    }
    val another = { picked.other = null; choose() }
    picked.other?.let { (uri, read) ->
        val made = whenMade(read.exportedAt)?.let { " was made on $it and" }.orEmpty()
        ConfirmDialog(
            title = "This file is a backup already",
            text = "It$made holds ${contents(read.summary)}, not the same as Hisab has here. Keeping your backup in this file would write over it.",
            confirm = if (onRestore != null) "Restore it" else "Choose another place",
            cancel = "Close",
            danger = false,
            icon = Lucide.TriangleAlert,
            onConfirm = { if (onRestore != null) { picked.other = null; onRestore(read, uri) } else another() },
            onDismiss = { picked.other = null },
        ) {
            val links = Modifier.offset(x = (-4).dp)
            if (onRestore != null) TextLink("Choose another place", another, links)
            TextLink("Write over it", { picked.keep(uri, over = true) }, links)
        }
    }
    return BackupPlace(picked.looking, choose)
}
