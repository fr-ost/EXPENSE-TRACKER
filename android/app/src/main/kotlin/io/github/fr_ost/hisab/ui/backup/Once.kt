package io.github.fr_ost.hisab.ui.backup

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.provider.DocumentsContract
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.github.fr_ost.hisab.BuildConfig
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.CreateFile
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A backup file made by hand: when (in milliseconds), and whether it went no further than this phone. */
internal class Made(val at: Long, val onPhone: Boolean = false) {
    override fun toString() = if (onPhone) "$at here" else "$at"

    companion object {
        fun from(text: String?): Made? = text?.split(' ')?.let { parts -> parts[0].toLongOrNull()?.let { Made(it, "here" in parts) } }
    }
}

/** One file, now: into a place, or handed to another app. `whole`: every record can be read. */
@Composable
internal fun Once(ask: (() -> Unit) -> Unit, whole: Boolean, onMade: (Made) -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val activity = LocalActivity.current
    val notices = LocalNotices.current
    var busy by remember { mutableStateOf(false) }
    val name = Backups.fileName(book.today)

    /** Make the file and use it; it is finished also when this page is left meanwhile. */
    fun make(use: suspend (made: File, at: Long) -> Unit) {
        if (busy) return
        busy = true
        app.scope.launch(Dispatchers.Main) {
            try {
                val (made, at) = withContext(Dispatchers.IO) {
                    // Taken before the file is made: what is recorded in this very moment counts as changed since.
                    val at = maxOf(System.currentTimeMillis(), app.repository.loaded().latestStamp())
                    Files.make(app, name) { it.writeText(app.repository.backupText(BuildConfig.VERSION_NAME)) } to at
                }
                use(made, at)
            } catch (_: ActivityNotFoundException) {
                notices.problem("No app on this phone can take this file.")
            } catch (e: Exception) {
                notices.problem("The backup couldn't be saved.", e.message)
            } finally {
                busy = false
            }
        }
    }

    val save = rememberLauncherForActivityResult(CreateFile) { uri ->
        if (uri != null) {
            make { made, at ->
                val (called, here) = withContext(Dispatchers.IO) {
                    // Android has just made it, empty, unless a file that was there already was picked.
                    val fresh = runCatching { app.contentResolver.openInputStream(uri)?.use { it.read() } }.getOrNull() == -1
                    try {
                        Files.save(app, uri, made.readBytes())
                    } catch (e: Exception) {
                        // Left behind, it would look like a backup.
                        if (fresh) runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
                        throw e
                    }
                    (nameOf(app, uri) ?: name) to whereabouts(app, uri, isFolder = false).onPhone
                }
                notices.show("Saved $called")
                onMade(Made(at, here))
            }
        }
    }

    // Of the file on the share sheet: it counts as a backup only when an app has been chosen there.
    var offered by rememberSaveable { mutableStateOf<Long?>(null) }
    val chosen = rememberChosen { offered?.let { onMade(Made(it)) } }

    HCard {
        CardTitle("Save or share a file once", "$name, with ${if (whole) "everything recorded up to now" else "everything that can still be read"}.")
        Buttons {
            HButton("Save a file", { ask { save.launch(name to Files.JSON) } }, kind = ButtonKind.SECONDARY, icon = Lucide.Download, compact = true, enabled = !busy)
            HButton("Share", {
                make { made, at ->
                    offered = at
                    app.lock.expectReturn()
                    val intent = Files.shareIntent(app, made, Files.JSON).putExtra(Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER, chosen)
                    activity?.startActivity(intent) ?: app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }, kind = ButtonKind.SECONDARY, icon = Lucide.Share2, compact = true, enabled = !busy)
        }
    }
}

private const val CHOSEN = "io.github.fr_ost.hisab.BACKUP_SHARED"

/** What Android's share sheet calls when an app is chosen on it; closed without choosing, it calls nothing. */
@Composable
private fun rememberChosen(onChosen: () -> Unit): IntentSender {
    val app = LocalApp.current
    val act by rememberUpdatedState(onChosen)
    DisposableEffect(app) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = act()
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(CHOSEN), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { app.unregisterReceiver(receiver) }
    }
    return remember(app) { PendingIntent.getBroadcast(app, 0, Intent(CHOSEN).setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE).intentSender }
}
