package io.github.fr_ost.hisab.ui.settings

import android.content.ActivityNotFoundException
import android.database.sqlite.SQLiteException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.welcome.inWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val backup by app.backups.state.collectAsStateWithLifecycle()
    var typed by rememberSaveable { mutableStateOf("") }
    var saved by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(CreateFile) { uri ->
        if (uri != null) {
            saving = true
            app.scope.launch(Dispatchers.Main) {
                try {
                    withContext(Dispatchers.IO) { Files.save(app, uri, app.repository.backupText(BuildConfig.VERSION_NAME).toByteArray(Charsets.UTF_8)) }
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
        onClose,
        footer = {
            HButton("Erase everything", {
                erasing = true
                app.scope.launch(Dispatchers.Main) {
                    try {
                        withContext(Dispatchers.IO) { app.startOver() }
                    } catch (e: SQLiteException) {
                        erasing = false
                        notices.problem("Not everything could be erased. This phone's storage may be full.", e.message)
                    }
                }
            }, Modifier.weight(1f), kind = ButtonKind.DANGER, icon = Lucide.Trash2, enabled = typed.trim() == WORD && !saving, busy = erasing)
        },
    ) {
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
                Line(Lucide.Check, c.positiveText, backup.place?.let { "Your backup in “${it.name}”. Hisab stops writing to it." } ?: "Backup files you have saved")
                Line(Lucide.Check, c.positiveText, "The messages in your phone's own SMS app")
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
                enabled = !erasing,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            )
        }
    }
}

@Composable
private fun Line(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = Hisab.type.body, color = Hisab.colors.textSecondary, modifier = Modifier.weight(1f))
    }
}
