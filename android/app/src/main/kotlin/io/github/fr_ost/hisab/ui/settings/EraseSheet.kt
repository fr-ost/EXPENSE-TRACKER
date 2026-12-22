package io.github.fr_ost.hisab.ui.settings

import android.content.ActivityNotFoundException
import android.database.sqlite.SQLiteException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.BuildConfig
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.CreateFile
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.onFirstLine
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.welcome.inWords
import io.github.fr_ost.hisab.ui.welcome.moment
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What has to be typed before everything is erased, as on the website. */
private const val WORD = "DELETE"

/** The end of everything recorded here: what goes and what stays, a backup first, and a word to type so it can't happen by a slip. */
@Composable
fun EraseSheet(onClose: () -> Unit) {
    val c = Hisab.colors
    val app = LocalApp.current
    val book = LocalBook.current
    val notices = LocalNotices.current
    val waiting by app.repository.waiting.collectAsStateWithLifecycle()
    val keeping by app.backups.state.collectAsStateWithLifecycle()
    val erasing by app.erasing.collectAsStateWithLifecycle()
    var typed by rememberSaveable { mutableStateOf("") }
    var saved by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // The backup that stays gets what was recorded since it was last written.
    var upToDate by remember { mutableStateOf(false) }
    // Said only when it takes its time: mostly it is done before the sheet has opened.
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val writing = app.backups.saveSoon()
        slow = withTimeoutOrNull(600) { writing.join() } == null
        writing.join()
        upToDate = app.repository.unreadable.value == 0
    }

    val picker = rememberLauncherForActivityResult(CreateFile) { uri ->
        if (uri != null) {
            saving = true
            app.scope.launch(Dispatchers.Main) {
                try {
                    withContext(Dispatchers.IO) { Files.saveNew(app, uri, ByteArrayOutputStream().also { app.repository.backup(it, BuildConfig.VERSION_NAME) }.toByteArray()) }
                    saved = true
                } catch (e: Exception) {
                    notices.problem("The backup couldn't be saved. Nothing has been erased.", e.message)
                } finally {
                    saving = false
                }
            }
        }
    }

    HSheet(
        "Erase everything",
        // Closed while the backup is still being written: then nothing is erased.
        onClose = { app.erasing.value?.cancel(); onClose() },
        footer = {
            HButton("Erase everything", {
                // What the sheet has said by now, the person knows.
                val known = keeping.problem != null
                if (app.erasing.value == null) app.erasing.value = app.scope.launch(Dispatchers.Main) {
                    try {
                        // The backup that stays has to be whole before the rest goes. With a file saved just now nothing depends on it.
                        if (!saved && withTimeoutOrNull(20_000) { app.backups.saveSoon().join() } == null) {
                            notices.problem("Your backup is still being written, so nothing was erased.", "Try again in a while, or save a backup file here first.")
                        } else if (!saved && !known && app.backups.state.value.problem != null) {
                            notices.problem("Your backup couldn't be written, so nothing was erased.", "Save a backup file here first, or erase everything all the same.")
                        } else {
                            app.startOver()
                        }
                    } catch (e: SQLiteException) {
                        notices.problem("Couldn't erase it: this phone's storage may be full. Nothing was changed.", e.message)
                    } finally {
                        app.erasing.value = null
                    }
                }
            }, Modifier.weight(1f), kind = ButtonKind.DANGER, icon = Lucide.Trash2, enabled = typed.trim() == WORD && !saving, busy = erasing != null)
        },
    ) {
        val backup = keeping
        val place = backup.place
        val behind = place != null && backup.problem != null
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("This goes for good", style = Hisab.type.bodyStrong, color = c.text)
                Line(Lucide.X, c.negativeText, inWords(listOfNotNull(
                    book.accounts.size.takeIf { it > 0 }?.let { Words.count(it, "account") },
                    book.live.transactions.size.takeIf { it > 0 }?.let { "${Money.grouped(it.toString(), book.settings.numberFormat)} ${if (it == 1) "transaction" else "transactions"}" },
                    "all categories, budgets and rates",
                )))
                if (waiting.isNotEmpty()) Line(Lucide.X, c.negativeText, "${Words.count(waiting.size, "message")} waiting under Import SMS")
                Line(Lucide.X, c.negativeText, "The copies Hisab keeps on this phone by itself")
                Line(Lucide.X, c.negativeText, "The app lock and everything chosen in Settings")
            }
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("This stays", style = Hisab.type.bodyStrong, color = c.text)
                Line(Lucide.Check, c.positiveText, when {
                    place == null || (behind && backup.savedAt == null) -> "Backup files you have saved"
                    behind && backup.savedAt != null -> "Your backup in “${place.name}”, as it was on ${moment(backup.savedAt)}. Hisab stops writing to it."
                    (slow || erasing != null) && backup.saving -> "Your backup in “${place.name}”, once it is up to date"
                    upToDate -> "Your backup in “${place.name}”, up to date. Hisab stops writing to it."
                    else -> "Your backup in “${place.name}”. Hisab stops writing to it."
                })
                Line(Lucide.Check, c.positiveText, "The messages in your phone's own SMS app")
            }
            if (place != null && behind && !saved) {
                Note(
                    when {
                        backup.savedAt != null -> "Your backup couldn't be brought up to date. What you have recorded since then isn't in it."
                        // It is another one, and Hisab leaves it alone.
                        backup.held -> "What is recorded here isn't in “${place.name}”. ${backup.problem}"
                        else -> "There is no backup in “${place.name}”: nothing could be written there."
                    },
                    NoteTone.WARNING,
                    Lucide.TriangleAlert,
                )
            }
            if (saved) {
                Line(Lucide.CircleCheck, c.positiveText, "A backup file is saved. With it all of this can come back.")
            } else {
                HButton("Save a backup file first", {
                    app.lock.expectReturn()
                    try {
                        picker.launch(Backups.fileName(book.today) to Files.JSON)
                    } catch (_: ActivityNotFoundException) {
                        notices.problem("This phone has no app for choosing where to save.")
                    }
                }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Lucide.HardDriveDownload, busy = saving)
            }
            TextInput(
                typed,
                { typed = it.take(20) },
                label = "Type $WORD to go on",
                placeholder = WORD,
                enabled = erasing == null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            )
        }
    }
}

@Composable
private fun Line(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.onFirstLine(Hisab.type.body, 16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = Hisab.type.body, color = Hisab.colors.textSecondary, modifier = Modifier.weight(1f))
    }
}
