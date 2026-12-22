package io.github.fr_ost.hisab.ui.backup

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.AccountSummary
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.kit.Prose
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.kit.alreadySaid
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.io.FileNotFoundException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The desk's name for the backup being looked at. */
private const val DESK = "restore"

/** Remembered with the moment of the last restore when that was a restore taken back (NOW while it is being done). */
private const val TAKEN_BACK = "restore.takenBack"
private const val NOW = "now"

/** A file the person picked, or (`copy:2026-12-20`) one of the copies Hisab keeps itself. */
fun sourceOf(uri: Uri): String = uri.toString()

fun sourceOf(copy: Backups.Copy): String = "copy:${copy.date}"

/** What a backup holds, worked out once, away from the main thread. */
class Contents(val backup: Backup.Read.Ok) {
    val madeAt: Long? = runCatching { Instant.parse(backup.exportedAt).toEpochMilli() }.getOrNull()

    /** The day it was made; its balances are for this day. */
    val day: String? = backup.asOf.takeIf(Dates::isValid) ?: madeAt?.let { Dates.local(it).first }
    val newest: String? = backup.data.transactions.maxOfOrNull { it.date }
    val balances: List<AccountSummary> = day?.let { Ledger(backup.data).summaries(it) }.orEmpty()
}

/** How far a restore has come. */
sealed interface Step {
    data object Reading : Step
    class Bad(val reason: String) : Step
    class Look(val contents: Contents) : Step
    data object Working : Step

    /**
     * `added`: recurring transactions that came due since the backup; `held`:
     * too many of them, the person is asked first; `undoable`: something was
     * here before that can come back.
     */
    class Done(val contents: Contents, val added: Int, val held: Boolean, val undoable: Boolean) : Step
    class Failed(val contents: Contents) : Step

    /** With how much is here again. */
    class TakenBack(val transactions: Int, val accounts: Int) : Step
}

/**
 * A backup being looked at and put in place. It lives on the app's desk, not
 * in a screen: turning the phone, or the lock coming in between, loses
 * nothing, and a restore that has begun is finished.
 */
@Stable
class Restoring(private val app: HisabApplication, val source: String) {
    var name by mutableStateOf<String?>(null)
        private set
    var step: Step by mutableStateOf(Step.Reading)
        private set

    /** Its sheet is on the screen. Without it, how the restore ended is said as a message. */
    var watched = false

    init {
        app.scope.launch(Dispatchers.Main) {
            step = withContext(Dispatchers.IO) { read() }
        }
    }

    private suspend fun read(): Step = try {
        val read = if (source.startsWith("copy:")) {
            val date = source.removePrefix("copy:")
            val copy = app.backups.copies.value.firstOrNull { it.date == date }
            withContext(Dispatchers.Main) { name = "A copy Hisab kept on this phone" }
            if (copy == null) Backup.Read.Bad("That copy isn't on this phone any more.") else app.backups.read(copy)
        } else {
            val uri = source.toUri()
            nameOf(app, uri).let { withContext(Dispatchers.Main) { name = it } }
            val text = Files.read(app, uri)
            if (text.isBlank()) Backup.Read.Bad("That file is empty.") else Backup.read(text)
        }
        when (read) {
            is Backup.Read.Ok -> Step.Look(Contents(read))
            is Backup.Read.Bad -> Step.Bad(read.message)
        }
    } catch (_: SecurityException) {
        Step.Bad("Hisab isn't allowed to read that file any more. Choose it again.")
    } catch (_: FileNotFoundException) {
        Step.Bad("That file isn't there any more.")
    } catch (_: OutOfMemoryError) {
        Step.Bad("The file is too large to be a Hisab backup.")
    } catch (e: Exception) {
        Step.Bad("The file couldn't be read: ${e.message ?: e.javaClass.simpleName}")
    }

    /** Put it in place of everything here. */
    fun restore(notices: Notices) {
        val contents = (step as? Step.Look)?.contents ?: (step as? Step.Failed)?.contents ?: return
        step = Step.Working
        app.scope.launch(Dispatchers.Main) {
            val now = try {
                withContext(Dispatchers.IO) {
                    val before = app.repository.loaded().live()
                    app.backups.restore(contents.backup)
                    Step.Done(
                        contents,
                        added = app.repository.loaded().live().transactions.size - contents.backup.data.transactions.size,
                        held = app.repository.overdue.value != null,
                        undoable = before.accounts.isNotEmpty() || before.transactions.isNotEmpty(),
                    )
                }
            } catch (_: Exception) {
                Step.Failed(contents)
            }
            step = now
            if (!watched) {
                // Tapped twice, it would be put in place again.
                var undone = false
                if (now is Step.Done) notices.show("Backup restored", action = "Undo restore".takeIf { now.undoable }) { if (!undone) { undone = true; takeBack(app, notices) } } else notices.problem("The backup couldn't be restored.", "Nothing has changed.")
            }
        }
    }

    /** Back to what was here before. */
    fun undo(notices: Notices) {
        val before = step as? Step.Done ?: return
        step = Step.Working
        takeBack(app, notices) { done ->
            val here = app.repository.data.value
            step = if (done && here != null) Step.TakenBack(here.transactions.count { !it.deleted }, here.accounts.count { !it.deleted }) else before
        }
    }
}

/**
 * Back to what was here before the last restore; what is here now is kept in
 * turn, so it can be brought back the same way. Goes on without a screen.
 */
fun takeBack(app: HisabApplication, notices: Notices, done: (Boolean) -> Unit = { if (it) notices.show("Restore undone", "What was here before is back.") }) {
    app.scope.launch(Dispatchers.Main) {
        val ok = try {
            withContext(Dispatchers.IO) {
                val again = wasTakenBack(app)
                val noted = app.preferences.recall(TAKEN_BACK)
                // Before it is done: the page sees the new moment with the right words.
                app.preferences.remember(TAKEN_BACK, if (again) null else NOW)
                var back = false
                try {
                    back = app.backups.undoRestore() is Backup.Read.Ok
                } finally {
                    app.preferences.remember(TAKEN_BACK, if (!back) noted else if (again) null else app.backups.restoredAt.value.toString())
                }
                back
            }
        } catch (_: Exception) {
            false
        }
        if (!ok) notices.problem("That couldn't be undone.", "What was here before can't be read. Nothing has changed.")
        done(ok)
    }
}

/** The last restore was one taken back: what is kept now is what that restore had put here. */
fun wasTakenBack(app: HisabApplication): Boolean = app.backups.restoredAt.value?.let { app.preferences.recall(TAKEN_BACK) in listOf(it.toString(), NOW) } == true

/** What a file is called in the app that keeps it. */
fun nameOf(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

/**
 * A backup, looked at before anything happens: from when it is, what is in
 * it, the balances it gives, and what is here now and would be replaced.
 * Then the restore itself, and the way back. `onAnother` picks another file.
 */
@Composable
fun RestoreSheet(source: String, onClose: () -> Unit, onAnother: (() -> Unit)? = null) {
    val app = LocalApp.current
    val book = LocalBook.current
    val notices = LocalNotices.current
    val restoring = remember(source) { (app.desk[DESK] as? Restoring)?.takeIf { it.source == source } ?: Restoring(app, source).also { app.desk[DESK] = it } }
    DisposableEffect(restoring) {
        restoring.watched = true
        onDispose { restoring.watched = false }
    }
    var asking by rememberSaveable { mutableStateOf(false) }
    val step = restoring.step
    val emptyHere = book.live.accounts.isEmpty() && book.live.transactions.isEmpty()

    HSheet(
        title = when (step) {
            is Step.Reading -> "Reading the backup"
            is Step.Bad -> "This can't be restored"
            is Step.Look -> "Restore this backup?"
            is Step.Working, is Step.Done, is Step.Failed, is Step.TakenBack -> "Restore"
        },
        onClose = { if (app.desk[DESK] === restoring && step !is Step.Working) app.desk.remove(DESK); onClose() },
        subtitle = restoring.name.takeIf { step is Step.Look || step is Step.Bad },
        footer = footer(step, emptyHere, onAnother, onAsk = { asking = true }, onRestore = { restoring.restore(notices) }, onUndo = { restoring.undo(notices) }),
    ) {
        when (step) {
            is Step.Reading -> Busy("Reading what is in it…")
            is Step.Working -> Busy("Putting it in place…")
            is Step.Bad -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Note(step.reason, NoteTone.NEGATIVE, Lucide.CircleAlert)
                Text(
                    "Nothing here has changed. A backup is a file with a name like hisab-backup-2026-12-20.json. Lists saved for a spreadsheet and PDF reports can't be restored.",
                    style = Hisab.type.small, color = Hisab.colors.textTertiary,
                )
            }
            is Step.Look -> Look(step.contents, emptyHere)
            is Step.Done -> Done(step)
            is Step.Failed -> Outcome(Lucide.CircleAlert, NoteTone.NEGATIVE, "The backup couldn't be restored", "There may be too little room left on this phone. Nothing has changed: everything is as it was.")
            is Step.TakenBack -> Outcome(
                Lucide.CircleCheck, NoteTone.POSITIVE, "Restore undone",
                "What was here before is back: ${Words.count(step.transactions, "transaction")} in ${Words.count(step.accounts, "account")}.",
            )
        }
        if (asking && step is Step.Look) {
            ConfirmDialog(
                title = "Replace everything here?",
                text = "The ${Words.count(book.live.transactions.size, "transaction")} and ${Words.count(book.live.accounts.size, "account")} here now are replaced by the ${Words.count(step.contents.backup.summary.transactions, "transaction")} and ${Words.count(step.contents.backup.summary.accounts, "account")} in the backup." +
                    (missing(step.contents, book).takeIf { it > 0 }?.let { " ${Words.count(it, "transaction")} recorded since ${if (it == 1) "isn't" else "aren't"} in it." }.orEmpty()) + " You can undo it afterwards.",
                confirm = "Replace everything",
                onConfirm = { asking = false; restoring.restore(notices) },
                onDismiss = { asking = false },
            )
        }
    }
}

/** The buttons that belong to a step, or no footer at all. */
private fun footer(step: Step, emptyHere: Boolean, onAnother: (() -> Unit)?, onAsk: () -> Unit, onRestore: () -> Unit, onUndo: () -> Unit): (@Composable RowScope.(close: () -> Unit) -> Unit)? = when (step) {
    is Step.Reading, is Step.Working -> null
    is Step.Bad -> { close ->
        if (onAnother != null) HButton("Choose another file", { close(); onAnother() }, Modifier.weight(1f)) else HButton("Close", close, Modifier.weight(1f), kind = ButtonKind.SECONDARY)
    }
    is Step.Look -> { _ ->
        if (emptyHere) HButton("Restore this backup", onRestore, Modifier.weight(1f)) else HButton("Replace everything", onAsk, Modifier.weight(1f), kind = ButtonKind.DANGER, icon = Lucide.ArchiveRestore)
    }
    is Step.Done -> { close ->
        if (step.undoable) HButton("Undo restore", onUndo, kind = ButtonKind.SECONDARY)
        HButton("Done", close, Modifier.weight(1f))
    }
    is Step.Failed -> { _ -> HButton("Try again", onRestore, Modifier.weight(1f)) }
    is Step.TakenBack -> { close -> HButton("Done", close, Modifier.weight(1f)) }
}

@Composable
private fun Busy(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), color = Hisab.colors.accent, strokeWidth = 2.dp)
        Text(text, style = Hisab.type.body, color = Hisab.colors.textSecondary, modifier = Modifier.padding(start = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** How it ended: a large mark and a sentence or two. */
@Composable
private fun Outcome(icon: ImageVector, tone: NoteTone, title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BigMark(icon, tone, Modifier.padding(bottom = 8.dp))
        Text(title, style = Hisab.type.heading, color = Hisab.colors.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        Text(text, style = Hisab.type.body, color = Hisab.colors.textSecondary, textAlign = TextAlign.Center)
    }
}

/** The state of things at one glance: an icon on a round wash of its colour. */
@Composable
fun BigMark(icon: ImageVector, tone: NoteTone, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val (soft, strong) = when (tone) {
        NoteTone.POSITIVE -> c.positiveSoft to c.positiveText
        NoteTone.WARNING -> c.warningSoft to c.warningText
        NoteTone.NEGATIVE -> c.negativeSoft to c.negativeText
        NoteTone.INFO -> c.accentSoft to c.accentText
        NoteTone.PLAIN -> c.surfaceMuted to c.textSecondary
    }
    Box(modifier.size(56.dp).clip(CircleShape).background(soft), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = strong, modifier = Modifier.size(26.dp))
    }
}

// ---- Before ------------------------------------------------------------------------

@Composable
private fun Look(contents: Contents, emptyHere: Boolean) {
    val c = Hisab.colors
    val book = LocalBook.current
    val made = contents.madeAt?.let { Dates.local(it) }
    val day = made?.first ?: contents.day
    val since = missing(contents, book)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (day != null) {
            Column {
                Text("Made ${Words.long(day).substringAfter(", ")}${made?.second?.let { ", ${clock(it)}" }.orEmpty()}", style = Hisab.type.bodyStrong, color = c.text)
                ago(day, book.today)?.let { Text(it.replaceFirstChar(Char::uppercase), style = Hisab.type.small, color = c.textTertiary) }
            }
        }
        if (since > 0) Note("${Words.count(since, "transaction")} recorded here after this backup was made ${if (since == 1) "isn't" else "aren't"} in it.", NoteTone.WARNING, Lucide.TriangleAlert)
        Compare(contents, emptyHere)
        if (contents.balances.isNotEmpty()) Balances(contents)
        Text(
            if (emptyHere) "Everything in it is put on this phone."
            else "Restoring replaces everything here: transactions, accounts, categories, budgets and settings. It happens all at once: if the backup can't be restored, nothing changes. What is here now is kept on this phone, so you can undo it.",
            style = Hisab.type.small, color = c.textTertiary,
        )
    }
}

/** Recorded here since the backup was made: what restoring it takes away. */
@Composable
private fun missing(contents: Contents, book: Book): Int = remember(contents, book) { contents.madeAt?.let { at -> book.live.transactions.count { it.createdAt > at } } ?: 0 }

/** What the backup has beside what is here now. */
@Composable
private fun Compare(contents: Contents, emptyHere: Boolean) {
    val c = Hisab.colors
    val book = LocalBook.current
    val there = contents.backup.summary
    val here = remember(book) { Backup.summarize(book.live) }
    fun day(date: String?): String = date?.let { if (it.take(4) == book.today.take(4)) Words.short(it) else Words.medium(it) } ?: "–"
    val rows = buildList {
        add(Triple("Transactions", there.transactions.toString(), here.transactions.toString()))
        add(Triple("Newest one from", day(contents.newest), day(book.entries.newest.firstOrNull()?.date)))
        add(Triple("Accounts", there.accounts.toString(), here.accounts.toString()))
        add(Triple("Categories", there.categories.toString(), here.categories.toString()))
        add(Triple("Budgets", there.budgets.toString(), here.budgets.toString()))
        if (there.recurring + here.recurring > 0) add(Triple("Recurring", there.recurring.toString(), here.recurring.toString()))
        if (there.balanceUpdates + here.balanceUpdates > 0) add(Triple("Balance updates", there.balanceUpdates.toString(), here.balanceUpdates.toString()))
        if (there.exchangeRates + here.exchangeRates > 0) add(Triple("Exchange rates", there.exchangeRates.toString(), here.exchangeRates.toString()))
    }
    // With large letters what a line is about stands above its figures.
    val stacked = LocalDensity.current.fontScale > 1.4f
    Column(Modifier.framed().padding(horizontal = 16.dp, vertical = 6.dp)) {
        @Composable
        fun Line(label: String, first: String, second: String, head: Boolean = false) {
            val about: @Composable (Modifier) -> Unit = { Text(label, style = Hisab.type.body, color = c.textSecondary, modifier = it.alreadySaid()) }
            val side = if (stacked) TextAlign.Start else TextAlign.End
            val said = if (head) Modifier else Modifier.alreadySaid()
            Column(
                Modifier.fillMaxWidth().heightIn(min = 38.dp).padding(vertical = 5.dp)
                    .semantics(mergeDescendants = true) { if (!head) contentDescription = "$label: $first in the backup" + if (emptyHere) "" else ", $second here now" },
                verticalArrangement = Arrangement.Center,
            ) {
                if (stacked && !head) about(Modifier)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!stacked) about(Modifier.weight(1f))
                    Text(first, style = if (head) Hisab.type.smallStrong else Hisab.type.amount, color = c.text, textAlign = side, modifier = Modifier.weight(0.72f).then(said))
                    if (!emptyHere) Text(second, style = if (head) Hisab.type.small else Hisab.type.amount, color = c.textTertiary, textAlign = side, modifier = Modifier.weight(0.72f).then(said))
                }
            }
        }
        Line("", "In the backup", "Here now", head = true)
        rows.forEach { (label, first, second) ->
            Hairline()
            Line(label, first, second)
        }
    }
}

/** How many accounts show before the rest is unfolded. */
private const val SHOWN = 6

/** The balances it gives; one that isn't what the file itself says is marked, and never folded away. */
@Composable
private fun Balances(contents: Contents) {
    val c = Hisab.colors
    val book = LocalBook.current
    var all by rememberSaveable { mutableStateOf(false) }
    val balances = contents.balances
    val differences = remember(contents) { contents.backup.differences.associateBy { it.account } }
    val folds = balances.size > SHOWN + 1
    Column(Modifier.framed().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("The balances it gives", style = Hisab.type.label, color = c.textSecondary, modifier = Modifier.padding(bottom = 4.dp).semantics { heading() })
        balances.filterIndexed { index, row -> all || !folds || index < SHOWN || row.account.name in differences }.forEach { row ->
            val currency = row.account.currency
            val difference = differences[row.account.name]
            WordsAndAmount(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                words = {
                    Column {
                        Text(row.account.name, style = Hisab.type.body, color = if (row.account.isActive) c.text else c.textTertiary)
                        if (difference != null) Prose("The backup says ${book.money(difference.inBackup, currency)}", Hisab.type.small, color = c.warningText)
                    }
                },
                amount = { FitText(book.money(row.balance, currency), Hisab.type.amount, color = c.balance(row.balance)) },
            )
        }
        if (folds) TextLink(if (all) "Show fewer" else "Show all ${balances.size}", { all = !all }, Modifier.offset(x = (-4).dp))
        if (differences.isNotEmpty()) {
            Note("${if (differences.size == 1) "One balance differs" else "${differences.size} balances differ"} from what is written in the backup. Check ${if (differences.size == 1) "it" else "them"} against your bank or wallet.", NoteTone.WARNING, Lucide.TriangleAlert, Modifier.padding(top = 6.dp))
        }
    }
}

/** Afterwards: the balances that came out differently from what the file itself says. */
@Composable
private fun Differences(backup: Backup.Read.Ok) {
    val c = Hisab.colors
    val book = LocalBook.current
    Column(Modifier.fillMaxWidth().framed().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.TriangleAlert, contentDescription = null, tint = c.warningText, modifier = Modifier.size(16.dp))
            Text("These balances differ from the ones written in the backup", style = Hisab.type.smallStrong, color = c.warningText, modifier = Modifier.padding(start = 8.dp))
        }
        backup.differences.forEach {
            Prose("${it.account}: ${book.money(it.restored, it.currency)}, was ${book.money(it.inBackup, it.currency)} in the backup", Hisab.type.small)
        }
        Text("Check them against your bank or wallet.", style = Hisab.type.small, color = c.textTertiary)
    }
}

// ---- After -------------------------------------------------------------------------

@Composable
private fun Done(step: Step.Done) {
    val summary = step.contents.backup.summary
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Outcome(
            Lucide.CircleCheck, NoteTone.POSITIVE, "Backup restored",
            "${Words.count(summary.transactions, "transaction")} in ${Words.count(summary.accounts, "account")}" + (step.contents.day?.let { ", as they were on ${Words.long(it).substringAfter(", ")}." } ?: "."),
        )
        if (step.contents.backup.differences.isEmpty()) {
            Note("Every account balance matches the backup.", NoteTone.POSITIVE, Lucide.Check)
        } else {
            Differences(step.contents.backup)
        }
        if (step.added > 0) Note("${Words.count(step.added, "recurring transaction")} that came due since ${if (step.added == 1) "was" else "were"} added as well.", NoteTone.INFO, Lucide.Repeat)
        if (step.held) Note("Recurring transactions have come due since. Open Recurring to add them or leave them out.", NoteTone.INFO, Lucide.Repeat)
    }
}

/** What the last restore replaced is still here: the way back to it, on the page. */
@Composable
fun LastRestore(at: Long) {
    val app = LocalApp.current
    val book = LocalBook.current
    val notices = LocalNotices.current
    val takenBack = remember(at) { wasTakenBack(app) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val since = remember(book, at) { book.live.transactions.count { it.createdAt > at } }
    Note(
        if (takenBack) "You took the last restore back ${moment(at, book.today)}. What it had put here is still kept on this phone." else "A backup was restored ${moment(at, book.today)}. What was here before is still kept on this phone.",
        NoteTone.INFO, Lucide.History,
        action = { HButton(if (takenBack) "Restore it again" else "Undo restore", { asking = true }, kind = ButtonKind.SECONDARY, icon = Lucide.Undo2, compact = true, busy = busy) },
    )
    if (asking) {
        ConfirmDialog(
            title = if (takenBack) "Restore it again?" else "Go back to what was here before?",
            text = (if (takenBack) "Everything here is replaced by what the restore had put here." else "Everything here is replaced by what was here before the restore.") +
                (if (since > 0) " ${Words.count(since, "transaction")} recorded since ${if (since == 1) "isn't" else "aren't"} in it." else "") +
                " What is here now is kept in turn, so you can change your mind.",
            confirm = if (takenBack) "Restore it again" else "Undo restore",
            onConfirm = {
                asking = false
                // Done twice, it would be put in place again.
                if (!busy) {
                    busy = true
                    takeBack(app, notices) { ok ->
                        busy = false
                        if (ok) notices.show(if (takenBack) "Restored again" else "Restore undone", if (takenBack) null else "What was here before is back.", NoticeKind.DONE)
                    }
                }
            },
            onDismiss = { asking = false },
        )
    }
}
