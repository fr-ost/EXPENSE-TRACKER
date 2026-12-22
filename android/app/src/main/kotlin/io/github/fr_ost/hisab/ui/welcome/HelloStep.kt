package io.github.fr_ost.hisab.ui.welcome

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.BrandMark
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.lock.heldSideways
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What Hisab is, and three ways in: a new ledger, a backup, or an example to look around in. */
@Composable
internal fun HelloStep(welcome: Welcoming, onStart: () -> Unit) {
    val app = LocalApp.current
    val book = LocalBook.current
    val notices = LocalNotices.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) welcome.openBackup(uri) }
    // This isn't a first start: there were records, and the phone's storage damaged them.
    val damaged by produceState(false, book.all) { value = book.all.isEmpty() && withContext(Dispatchers.IO) { app.repository.wasDamaged() } }
    val points: @Composable (Modifier) -> Unit = { if (damaged) Damaged(welcome, it) else Points(it) }

    val buttons: @Composable ColumnScope.() -> Unit = {
        HButton("Start", onStart, Modifier.fillMaxWidth(), enabled = !welcome.busy)
        HButton("I have a backup", { pick(app, notices, picker::launch) }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Lucide.HardDriveUpload, enabled = !welcome.busy, busy = welcome.doing == Work.OPEN_BACKUP)
        // Not into a ledger that has been started already, nor where damaged records can still come back: leaving the example erases the copies too.
        if (book.all.isEmpty() && !damaged) HButton("Look around with example data", welcome::lookAround, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST, enabled = !welcome.busy, busy = welcome.doing == Work.EXAMPLE)
    }
    if (heldSideways()) {
        // Beside each other, so that the way on is in sight.
        StepBody(centred = true, buttons = {}) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Name(48.dp)
                    Gap(16)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = buttons)
                }
                points(Modifier.weight(1f))
            }
        }
    } else {
        StepBody(centred = true, buttons = buttons) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Name(68.dp)
                Gap(34)
                points(Modifier.widthIn(max = 400.dp))
            }
        }
    }

    welcome.backup?.let { read ->
        RestoreSheet(read, busy = welcome.busy, onRestore = welcome::restore, onAnother = { pick(app, notices, picker::launch) }) { welcome.offer(null) }
    }
}

/** The logo, the name and the one line. */
@Composable
private fun Name(mark: Dp) {
    val c = Hisab.colors
    BrandMark(size = mark)
    Gap(if (mark > 60.dp) 18 else 10)
    Text("Hisab", style = if (mark > 60.dp) Hisab.type.hero else Hisab.type.title, color = c.text, modifier = Modifier.semantics { heading() })
    Gap(6)
    Text("Your money, on this phone.\nNo account, no internet.", style = Hisab.type.section.copy(fontWeight = Hisab.type.body.fontWeight), color = c.textSecondary, textAlign = TextAlign.Center)
}

/** What happened to the records, and the newest copy Hisab kept of them by itself. */
@Composable
private fun Damaged(welcome: Welcoming, modifier: Modifier) {
    val copies by LocalApp.current.backups.copies.collectAsStateWithLifecycle()
    val copy = copies.firstOrNull()
    val kept = copy?.let { "It kept a copy by itself ${Words.within(it.date, Dates.today())} at ${Words.time(Dates.local(it.savedAt).second)}." }
    Note(
        "This phone's storage damaged what Hisab had recorded. ${kept ?: "With a backup file all of it can come back."}",
        NoteTone.WARNING, Lucide.TriangleAlert, modifier,
        action = if (copy == null) null else ({ HButton("Restore that copy", { welcome.openCopy(copy) }, kind = ButtonKind.SECONDARY, compact = true, enabled = !welcome.busy) }),
    )
}

@Composable
private fun Points(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (LocalContext.current.getsSms()) {
            Point(Lucide.MessageSquareText, "green", "Records itself", "Every taka your bank and bKash text you about, recorded as the message arrives.")
        } else {
            Point(Lucide.MessageSquareText, "green", "Quick to fill", "Record in a few taps, or paste an SMS from your bank or bKash.")
        }
        Point(Lucide.ChartColumn, "blue", "The whole picture", "Accounts, budgets and reports, with balances that are always right.")
        Point(Lucide.ShieldCheck, "violet", "Private", "Nothing leaves this phone. Hisab can't even go online.")
    }
}

private fun pick(app: HisabApplication, notices: Notices, launch: (Array<String>) -> Unit) {
    app.lock.expectReturn()
    try {
        // Any file: storage apps don't agree on what a backup's type is.
        launch(arrayOf("*/*"))
    } catch (_: ActivityNotFoundException) {
        notices.problem("This phone has no app for choosing a file.")
    }
}

@Composable
private fun Point(icon: ImageVector, color: String, title: String, text: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        IconBadge(icon, Hisab.colors.palette(color), size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.bodyStrong, color = Hisab.colors.text)
            Text(text, style = Hisab.type.small, color = Hisab.colors.textTertiary)
        }
    }
}
