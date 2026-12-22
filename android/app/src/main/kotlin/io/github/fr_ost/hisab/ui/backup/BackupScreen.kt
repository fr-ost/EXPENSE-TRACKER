package io.github.fr_ost.hisab.ui.backup

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.BuildConfig
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.CreateFile
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HRow
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** When a backup file was last saved or shared by hand, in milliseconds (kept with the small things to remember). */
private const val BY_HAND = "backup.byHand"

/** Whether everything here is safe elsewhere, how to keep it so, and how to bring it back. */
@Composable
fun BackupScreen() {
    val app = LocalApp.current
    val book = LocalBook.current
    val context = app.applicationContext
    val notices = LocalNotices.current
    val state by app.backups.state.collectAsStateWithLifecycle()
    val copies by app.backups.copies.collectAsStateWithLifecycle()
    val restoredAt by app.backups.restoredAt.collectAsStateWithLifecycle()
    val unreadable by app.repository.unreadable.collectAsStateWithLifecycle()
    // A restore puts it right.
    val damaged by produceState(false, unreadable, restoredAt) { value = withContext(Dispatchers.IO) { app.repository.wasDamaged() } }

    var restoring by rememberSaveable { mutableStateOf<String?>(null) }
    var changing by rememberSaveable { mutableStateOf(false) }
    var stopping by rememberSaveable { mutableStateOf(false) }
    var over by rememberSaveable { mutableStateOf(false) }
    var byHand by remember { mutableStateOf(app.preferences.recall(BY_HAND)?.toLongOrNull()) }

    // What the page says about the backup is true now, not as of the last time the app went away.
    var checked by remember { mutableStateOf(false) }
    LaunchedEffect(book.all) {
        app.backups.saveSoon().join()
        checked = true
    }

    /** Android's own pages for choosing a place; a phone without them says so. */
    fun ask(launch: () -> Unit) {
        app.lock.expectReturn()
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            notices.problem("This phone has no app for choosing files.", "Share a backup file instead, to an app that keeps it.")
        }
    }

    fun keep(uri: Uri?, isFolder: Boolean) {
        if (uri == null) return
        app.scope.launch(Dispatchers.Main) {
            app.backups.choose(uri, isFolder).join()
            // What went wrong, or that there is nothing to save yet, stands at the top of the page.
            app.backups.state.value.let { if (it.problem == null && it.savedAt != null) notices.show("Backup saved", "Hisab keeps it up to date from now on.") }
        }
    }

    val file = rememberLauncherForActivityResult(CreateFile) { keep(it, isFolder = false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { keep(it, isFolder = true) }
    val pick = rememberLauncherForActivityResult(remember(state.place) { PickBackup(state.place) }) { if (it != null) restoring = sourceOf(it) }
    val chooseFile = { ask { file.launch(Backups.FILE_NAME to Files.JSON) } }
    val chooseFolder = { ask { folder.launch(null) } }
    val chooseBackup = { ask { pick.launch(arrayOf("*/*")) } }

    /** Look at the backup in the place it is kept in; when it isn't to be found there, the person looks for it. */
    val scope = rememberCoroutineScope()
    fun look() {
        val there = state.place ?: return
        scope.launch { backupIn(app, there).let { if (it != null) restoring = sourceOf(it) else chooseBackup() } }
    }

    fun write() {
        app.scope.launch(Dispatchers.Main) {
            val began = System.currentTimeMillis()
            val problem = withContext(Dispatchers.IO) { app.backups.save(force = true) }
            when {
                problem != null -> notices.problem("The backup couldn't be saved.", problem)
                (app.backups.state.value.savedAt ?: 0) >= began -> notices.show("Backup saved")
                unreadable > 0 -> notices.problem("Nothing was saved.", "Records are missing here, so the backup from before is left as it is.")
                else -> notices.problem("Nothing was saved.", "There is nothing recorded yet.")
            }
        }
    }

    /** What must not be written over by itself is written over only after a yes. */
    val saveNow = { if (state.held) over = true else write() }

    // A place just chosen, or none any more: how things stand now is said at the top.
    val list = rememberLazyListState()
    var shown by remember { mutableStateOf(state.place?.uri) }
    LaunchedEffect(state.place?.uri) {
        if (shown != state.place?.uri) list.animateScrollToItem(0)
        shown = state.place?.uri
    }

    Page("Backup and restore", list = list) {
        item(key = "state") { Standing(state, byHand, unreadable, checked, onSave = saveNow, onChange = { changing = true }, onPick = chooseBackup, onLook = ::look) }
        if (damaged && unreadable == 0 && !state.held) {
            item(key = "damaged") {
                Note("This phone's storage once damaged what Hisab had recorded, and it had to begin afresh. If something is missing, restore a backup or a copy from before that.", NoteTone.WARNING, Lucide.TriangleAlert)
            }
        }
        item(key = "keep") {
            val place = state.place
            if (place == null) {
                HCard(padding = PaddingValues(top = 16.dp, bottom = 6.dp)) {
                    CardTitle("Keep a backup up to date", "Choose a place once. After every change Hisab saves your backup there by itself.", Modifier.padding(horizontal = 18.dp))
                    Places(chooseFile, chooseFolder, Modifier.padding(top = 6.dp))
                }
            } else {
                HCard {
                    CardTitle("Keep a backup up to date", if (place.isFolder) "A file for each day, and the newest ten are kept." else "One file, saved again after every change.")
                    Buttons {
                        HButton("Save now", saveNow, kind = ButtonKind.SECONDARY, icon = Lucide.Save, compact = true, busy = state.saving)
                        HButton("Change place", { changing = true }, kind = ButtonKind.SECONDARY, icon = Lucide.FolderOpen, compact = true)
                        HButton("Stop", { stopping = true }, kind = ButtonKind.GHOST, compact = true)
                    }
                }
            }
        }
        item(key = "once") {
            Once(::ask, whole = unreadable == 0) { at ->
                byHand = at
                app.preferences.remember(BY_HAND, at.toString())
            }
        }
        item(key = "restore") {
            HCard {
                CardTitle("Restore", "Bring everything back from a backup file. You see what is in it before anything changes here.")
                restoredAt?.let { Column(Modifier.padding(top = 12.dp)) { LastRestore(it) } }
                Buttons { HButton("Choose a backup file", chooseBackup, kind = ButtonKind.SECONDARY, icon = Lucide.ArchiveRestore, compact = true) }
            }
        }
        item(key = "copies") { Copies(copies) { restoring = sourceOf(it) } }
        item(key = "contents") { InIt() }
    }

    restoring?.let { RestoreSheet(it, onClose = { restoring = null }, onAnother = chooseBackup) }
    if (changing) {
        HSheet("Choose a place", { changing = false }, subtitle = "The files already saved stay where they are.", scrolls = false) { close ->
            Places({ close(); chooseFile() }, { close(); chooseFolder() }, Modifier.padding(bottom = 12.dp))
        }
    }
    val place = state.place
    if (over && place != null) {
        ConfirmDialog(
            title = "Write over the backup there?",
            text = "What is here now is saved: ${Words.count(book.live.transactions.size, "transaction")} in ${Words.count(book.live.accounts.size, "account")}. " +
                if (place.isFolder) "The files that are in ${place.called} go one by one, as those of newer days take their place." else "What is in ${place.called} now is gone.",
            confirm = "Write over it",
            onConfirm = { over = false; write() },
            onDismiss = { over = false },
        )
    }
    if (stopping && place != null) {
        ConfirmDialog(
            title = "Stop keeping a backup?",
            text = if (place.isFolder) "The files in ${place.called} stay there, but no new ones are added." else "${place.called.replaceFirstChar(Char::uppercase)} stays where it is, but it isn't brought up to date any more.",
            confirm = "Stop",
            onConfirm = { stopping = false; app.backups.forget() },
            onDismiss = { stopping = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) {
    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

// ---- How things stand --------------------------------------------------------------

/**
 * The page's first words: is everything safe elsewhere, and if not, the
 * button that changes that. `checked`: the backup has just been brought up to
 * date, if it could be. `onLook` looks at the backup that is there already.
 */
@Composable
internal fun Standing(state: Backups.State, byHand: Long?, unreadable: Int, checked: Boolean, onSave: () -> Unit, onChange: () -> Unit, onPick: () -> Unit, onLook: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val place = state.place
    val savedAt = state.savedAt
    val at = remember(place) { place?.let { whereabouts(app, it.uri.toUri(), it.isFolder) } }
    // Some places forget Hisab when it closes: the next backup would fail unseen.
    val lasting by produceState(true, place) {
        value = place == null || withContext(Dispatchers.IO) { app.contentResolver.persistedUriPermissions.any { it.uri.toString() == place.uri && it.isWritePermission } }
    }
    val inPlace = listOfNotNull(place?.called, at?.words).joinToString(" ")
    val last = savedAt?.let { "Last saved ${moment(it, book.today)}." }
    // A backup without the records that are lost never takes the place of one that has them.
    val changedAt = remember(book.all) { book.all.latestStamp() }
    val incomplete = unreadable > 0 && (place == null || state.held || savedAt == null || (checked && !state.saving && changedAt > savedAt))

    when {
        incomplete && place == null -> Stands(
            Lucide.CircleAlert, NoteTone.NEGATIVE, "No backup is made at the moment",
            "${Words.count(unreadable, "record")} on this phone can't be read any more, so Hisab leaves its copies from before as they are. Restore a backup, or one of the copies below, to have everything back.",
        ) { HButton("Choose a backup file", onPick, compact = true) }
        incomplete || state.held -> Stands(
            Lucide.CircleAlert, if (incomplete) NoteTone.NEGATIVE else NoteTone.WARNING, if (incomplete) "No backup is made at the moment" else "The backup there is left alone",
            listOfNotNull(
                if (incomplete) "${Words.count(unreadable, "record")} on this phone can't be read any more, so Hisab leaves the backup from before as it is. Restore that one to have everything back."
                // The button for that has a name of its own here.
                else state.problem?.replace("; trying again writes over it", ""),
                last,
            ).joinToString(" "),
        ) {
            HButton("Look at that backup", onLook, compact = true)
            if (state.held) HButton("Write over it", onSave, kind = ButtonKind.SECONDARY, compact = true, busy = state.saving)
            HButton("Choose another place", onChange, kind = ButtonKind.SECONDARY, compact = true)
        }
        place == null -> ByHand(byHand)
        state.problem != null -> {
            // What the phone itself said ("open failed: ENOENT …") stands apart, in small letters.
            val raw = Regex("""\s*\((.+)\)(?=\.)""").find(state.problem)
            Stands(
                Lucide.CircleAlert, NoteTone.NEGATIVE, "The backup isn't up to date",
                listOfNotNull(if (raw == null) state.problem else state.problem.removeRange(raw.range), last).joinToString(" "),
                hint = raw?.groupValues?.get(1),
            ) {
                HButton("Try again", onSave, icon = Lucide.RefreshCw, compact = true, busy = state.saving)
                HButton("Choose another place", onChange, kind = ButtonKind.SECONDARY, compact = true)
            }
        }
        !lasting -> Stands(
            Lucide.TriangleAlert, NoteTone.WARNING, "This place forgets Hisab",
            listOfNotNull("It doesn't let Hisab write to $inPlace again by itself: the backup stops when Hisab closes.", last).joinToString(" "),
        ) { HButton("Choose another place", onChange, compact = true) }
        savedAt == null -> Stands(
            Lucide.Save, NoteTone.INFO, if (state.saving) "Saving the first backup…" else "Nothing to save yet",
            if (state.saving) "To $inPlace." else "Hisab saves to $inPlace as soon as something is recorded.",
        )
        else -> Stands(
            Lucide.ShieldCheck, NoteTone.POSITIVE, "Backed up",
            listOfNotNull(
                "Kept in $inPlace.",
                last,
                "Nothing has changed since.".takeIf { checked && !state.saving && Dates.local(savedAt).first != book.today },
            ).joinToString(" "),
            hint = "It is on this phone too: if the phone is lost, so is the backup. A memory card or Google Drive is safer.".takeIf { at?.onPhone == true },
        )
    }
}

/** No place is chosen: everything is only on this phone, unless a file was made by hand. */
@Composable
private fun ByHand(at: Long?) {
    val book = LocalBook.current
    val changed = remember(book.all, at) { at == null || book.all.latestStamp() > at }
    when {
        at == null -> Stands(
            Lucide.TriangleAlert, NoteTone.WARNING, "Not backed up yet",
            "Everything is only on this phone. If the phone is lost or Hisab is uninstalled, it is gone.",
        )
        changed -> Stands(
            Lucide.TriangleAlert, NoteTone.WARNING, "Not everything is backed up",
            "You made a backup file ${moment(at, book.today)}. What has changed since is only on this phone.",
        )
        else -> Stands(
            Lucide.ShieldCheck, NoteTone.POSITIVE, "Backed up by hand",
            "You made a backup file ${moment(at, book.today)}. Nothing has changed since, but what you record from now on is only on this phone.",
        )
    }
}

@Composable
private fun Stands(icon: ImageVector, tone: NoteTone, title: String, text: String, hint: String? = null, buttons: (@Composable () -> Unit)? = null) {
    val c = Hisab.colors
    HCard {
        Row {
            BigMark(icon, tone)
            Spacer(Modifier.width(15.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Hisab.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
                Text(text, style = Hisab.type.body, color = c.textSecondary, modifier = Modifier.padding(top = 2.dp))
                if (hint != null) Text(hint, style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 6.dp))
            }
        }
        if (buttons != null) Buttons(buttons)
    }
}

// ---- Making one ----------------------------------------------------------------------

/** The two kinds of place a backup can be kept in. */
@Composable
private fun Places(onFile: () -> Unit, onFolder: () -> Unit, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val chevron: @Composable () -> Unit = { Icon(Lucide.ChevronRight, contentDescription = null, tint = c.textQuaternary, modifier = Modifier.size(18.dp)) }
    Column(modifier) {
        HRow(
            "Choose a file", subtitle = "One file, saved again after every change. On this phone, a memory card, or in Google Drive when that is installed.", subtitleLines = 5,
            leading = { IconBadge(Lucide.FileText, c.palette("blue")) }, trailing = { chevron() }, onClick = onFile,
        )
        Hairline(inset = 18.dp)
        HRow(
            "Choose a folder", subtitle = "A file for each day, and the newest ten are kept. On this phone or a memory card.", subtitleLines = 5,
            leading = { IconBadge(Lucide.Folder, c.palette("amber")) }, trailing = { chevron() }, onClick = onFolder,
        )
    }
}

/** One file, now: into a place, or handed to another app. `whole`: every record can be read. */
@Composable
private fun Once(ask: (() -> Unit) -> Unit, whole: Boolean, onMade: (Long) -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val activity = LocalActivity.current
    val notices = LocalNotices.current
    var busy by remember { mutableStateOf(false) }
    val name = Backups.fileName(book.today)

    /** Make the file and use it; it is finished also when this page is left meanwhile. */
    fun make(use: suspend (File) -> Unit) {
        if (busy) return
        busy = true
        app.scope.launch(Dispatchers.Main) {
            try {
                val (at, file) = withContext(Dispatchers.IO) {
                    // Taken before the file is made: what is recorded in this very moment counts as changed since.
                    val at = maxOf(System.currentTimeMillis(), app.repository.loaded().latestStamp())
                    at to Files.make(app, name) { it.writeText(app.repository.backupText(BuildConfig.VERSION_NAME)) }
                }
                use(file)
                onMade(at)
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
            make { made ->
                withContext(Dispatchers.IO) {
                    try {
                        Files.save(app, uri, made.readBytes())
                    } catch (e: Exception) {
                        // An empty file by this name would look like a backup.
                        runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
                        throw e
                    }
                }
                notices.show("Saved $name")
            }
        }
    }

    HCard {
        CardTitle("Save or share a file once", "$name, with ${if (whole) "everything recorded up to now" else "everything that can still be read"}.")
        Buttons {
            HButton("Save a file", { ask { save.launch(name to Files.JSON) } }, kind = ButtonKind.SECONDARY, icon = Lucide.Download, compact = true, enabled = !busy)
            HButton("Share", {
                make { made ->
                    app.lock.expectReturn()
                    val intent = Files.shareIntent(app, made, Files.JSON)
                    activity?.startActivity(intent) ?: app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }, kind = ButtonKind.SECONDARY, icon = Lucide.Share2, compact = true, enabled = !busy)
        }
    }
}

// ---- What Hisab keeps itself ------------------------------------------------------------

/** The days Hisab has kept by itself: each can be looked at and restored. */
@Composable
private fun Copies(copies: List<Backups.Copy>, onOpen: (Backups.Copy) -> Unit) {
    val book = LocalBook.current
    HCard(padding = PaddingValues(top = 16.dp, bottom = if (copies.isEmpty()) 16.dp else 6.dp)) {
        CardTitle(
            "Copies on this phone",
            if (copies.isEmpty()) "Hisab keeps a copy by itself for each of the last 10 days on which something changed. The first one is made today."
            else "Hisab keeps one by itself for each of the last 10 days on which something changed, to go back from a mistake. They go when Hisab is uninstalled.",
            Modifier.padding(horizontal = 18.dp),
        )
        copies.forEachIndexed { index, copy ->
            if (index > 0) Hairline(inset = 18.dp)
            HRow(
                Words.day(copy.date, book.today),
                subtitle = "As it was at ${Words.time(Dates.local(copy.savedAt).second)}",
                trailing = { Icon(Lucide.ChevronRight, contentDescription = null, tint = Hisab.colors.textQuaternary, modifier = Modifier.size(18.dp)) },
                onClick = { onOpen(copy) },
            )
        }
    }
}

@Composable
private fun InIt() {
    val c = Hisab.colors
    HCard {
        CardTitle("What a backup has in it")
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Lucide.Check to "Everything recorded: accounts, transactions, categories, budgets, recurring transactions, balance updates, exchange rates and your settings.",
                Lucide.MessageSquareText to "Also the text of bank and wallet SMS, where it was kept as a transaction's note.",
                Lucide.Eye to "It isn't encrypted: whoever has the file can read it. Keep it where only you can get at it.",
                Lucide.LockKeyhole to "Never the PIN of Hisab's lock, and no SMS that still waits for a look.",
                Lucide.ArrowLeftRight to "Backups made on Hisab's website can be restored here, and the ones from here there.",
            ).forEach { (icon, text) ->
                Row {
                    Box(Modifier.padding(top = 2.dp)) { Icon(icon, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(16.dp)) }
                    Text(text, style = Hisab.type.small, color = c.textSecondary, modifier = Modifier.padding(start = 11.dp))
                }
            }
        }
    }
}
