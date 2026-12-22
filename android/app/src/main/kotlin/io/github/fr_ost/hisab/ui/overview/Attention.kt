package io.github.fr_ost.hisab.ui.overview

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.backup.BY_HAND
import io.github.fr_ost.hisab.ui.backup.Made
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.sms.BackgroundHelpSheet
import io.github.fr_ost.hisab.ui.sms.SmsAccess
import io.github.fr_ost.hisab.ui.sms.rememberSmsAccess
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.welcome.isExample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something the person should know or decide, which is said at the top of the overview. */
internal sealed interface Attention {
    data class Unreadable(val records: Int) : Attention
    data object Damaged : Attention
    data class Overdue(val due: Recurrings.Due) : Attention
    data object SmsLost : Attention
    data class Waiting(val messages: Int) : Attention

    /** Messages the phone kept from Hisab until it was opened (`SmsReading.late`). */
    data class Late(val messages: Int) : Attention
    data class BackupFailed(val problem: String) : Attention

    /** `since`: the day of the last one, or null when there never was one. */
    data class BackupOld(val since: String?) : Attention

    companion object {
        /** More than this many at once would bury the balance under them. */
        private const val AT_ONCE = 3

        /** The most important first: what may be lost, what waits for an answer, what is only good to do. */
        fun of(unreadable: Int, damaged: Boolean, overdue: Recurrings.Due?, smsLost: Boolean, waiting: Int, late: Int, backup: Attention?): List<Attention> = listOfNotNull(
            if (unreadable > 0) Unreadable(unreadable) else if (damaged) Damaged else null,
            overdue?.let(::Overdue),
            SmsLost.takeIf { smsLost },
            waiting.takeIf { it > 0 }?.let(::Waiting),
            late.takeIf { it >= SmsReading.LATE }?.let(::Late),
            backup,
        ).take(AT_ONCE)

        /**
         * What is wrong with the backup, if anything: it couldn't be written,
         * or what was recorded since is in none for a month (`byHand`: when a
         * file was last saved by hand). Someone who has only just begun isn't
         * asked for one yet.
         */
        fun ofBackup(state: Backups.State, byHand: Long?, today: String, changedAt: Long, transactions: Int): Attention? {
            state.problem?.let { return BackupFailed(it) }
            val saved = listOfNotNull(state.savedAt, byHand).maxOrNull() ?: return if (state.place == null && transactions >= ENOUGH) BackupOld(null) else null
            val day = Dates.local(saved).first
            return if (changedAt > saved && day <= Dates.addDays(today, -MONTH)) BackupOld(day) else null
        }

        private const val ENOUGH = 30
        private const val MONTH = 30L
    }
}

/** What the attention card shows now, and what its buttons do. */
internal class AttentionState(val items: List<Attention>, val sms: SmsAccess, val dismissDamage: () -> Unit, val smsHelp: () -> Unit, val smsLater: () -> Unit, val backupLater: () -> Unit)

/** Follows everything that may need the person's attention; `changedAt`: when a record was last added or changed. */
@Composable
internal fun rememberAttention(changedAt: Long): AttentionState {
    val app = LocalApp.current
    val book = LocalBook.current
    val unreadable by app.repository.unreadable.collectAsStateWithLifecycle()
    val overdue by app.repository.overdue.collectAsStateWithLifecycle()
    val waiting by app.repository.waiting.collectAsStateWithLifecycle()
    val backup by app.backups.state.collectAsStateWithLifecycle()
    val restoredAt by app.backups.restoredAt.collectAsStateWithLifecycle()
    val sms = rememberSmsAccess()
    val late by app.preferences.lateSms.flow.collectAsStateWithLifecycle()

    var damaged by remember { mutableStateOf(false) }
    // Looked up on the phone's disk; a restore puts it right.
    LaunchedEffect(unreadable, restoredAt) {
        damaged = withContext(Dispatchers.IO) { app.preferences.recall(DAMAGE_SEEN) == null && app.repository.wasDamaged() }
    }
    /** Something can be put off for two weeks: whether it is, and how. */
    @Composable
    fun putOff(key: String): Pair<Boolean, () -> Unit> {
        var until by remember { mutableStateOf(app.preferences.recall(key)) }
        return until.let { it != null && it > book.today } to { until = Dates.addDays(book.today, 14).also { app.preferences.remember(key, it) } }
    }
    val (smsPutOff, smsLater) = putOff(SMS_LATER)
    val (backupPutOff, backupLater) = putOff(BACKUP_LATER)

    // Not in the card: its row goes once the setting has been opened, and the steps are still needed on coming back.
    var helping by rememberSaveable { mutableStateOf(false) }
    if (helping) BackgroundHelpSheet { helping = false }

    return AttentionState(
        Attention.of(
            unreadable, damaged, overdue, sms.lost, waiting.size,
            late = if (sms.on && !smsPutOff) late else 0,
            // Nobody needs a copy of an invented person's money.
            backup = if (backupPutOff || book.isExample) null else Attention.ofBackup(backup, Made.from(app.preferences.recall(BY_HAND))?.at, book.today, changedAt, book.live.transactions.size),
        ),
        sms,
        dismissDamage = {
            app.preferences.remember(DAMAGE_SEEN, "1")
            damaged = false
        },
        smsHelp = { helping = true },
        smsLater = {
            smsLater()
            app.preferences.lateSms.value = 0
        },
        backupLater = backupLater,
    )
}

private const val DAMAGE_SEEN = "overview.damageSeen"
private const val SMS_LATER = "overview.smsLater"
private const val BACKUP_LATER = "overview.backupLater"

/** One card of short rows, each with what can be done about it. */
@Composable
internal fun AttentionCard(state: AttentionState, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    val restore = "Restore a copy" to { nav.open(Screen.Backup) }

    ListCard(modifier.animateContentSize()) {
        state.items.forEachIndexed { i, item ->
            if (i > 0) Hairline(inset = 18.dp)
            when (item) {
                is Attention.Unreadable -> AttentionRow(
                    Lucide.TriangleAlert, NoteTone.NEGATIVE, "${Words.count(item.records, "record")} can't be read",
                    if (item.records == 1) "It is kept, but missing from every total, and backups are paused. A copy from before may still have it."
                    else "They are kept, but missing from every total, and backups are paused. A copy from before may still have them.",
                    listOf(restore),
                )
                Attention.Damaged -> AttentionRow(
                    Lucide.TriangleAlert, NoteTone.NEGATIVE, "Some of your records may be missing", "This phone's storage damaged them. A copy from before can bring them back.",
                    listOf(restore, "Nothing is missing" to state.dismissDamage),
                )
                is Attention.Overdue -> OverdueRow(item.due)
                Attention.SmsLost -> AttentionRow(
                    Lucide.MessageSquareText, NoteTone.WARNING, "Hisab can't read your SMS any more", "Android took the permission back, so new payments aren't recorded.",
                    listOf("Allow it again" to state.sms::turnOn, "Turn reading off" to state.sms::turnOff),
                )
                is Attention.Waiting -> AttentionRow(
                    Lucide.Smartphone, NoteTone.INFO, if (item.messages == 1) "1 message from your phone needs a look" else "${item.messages} messages from your phone need a look",
                    onClick = { nav.open(Screen.Sms) },
                )
                is Attention.Late -> AttentionRow(
                    Lucide.MessageSquareText, NoteTone.WARNING, "Bank SMS are added late",
                    "This phone stops Hisab while it isn't open: ${item.messages} messages were added only when you opened it.",
                    listOf("What to do" to state.smsHelp, "Not now" to state.smsLater),
                )
                is Attention.BackupFailed -> AttentionRow(
                    Lucide.HardDrive, NoteTone.WARNING, "Your backup isn't up to date", item.problem,
                    listOf("Go to Backup" to { nav.open(Screen.Backup) }, "Not now" to state.backupLater),
                )
                is Attention.BackupOld -> AttentionRow(
                    Lucide.HardDrive, NoteTone.PLAIN,
                    item.since?.let { "Last backed up on ${Words.medium(it)}" } ?: "Nothing is backed up yet",
                    if (item.since != null) "What you recorded since is on this phone only." else "Keep a copy in case this phone is lost.",
                    listOf("Back up" to { nav.open(Screen.Backup) }, "Not now" to state.backupLater),
                )
            }
        }
    }
}

/** Recurring transactions that came due while Hisab wasn't opened for long: added or left out in one go. */
@Composable
private fun OverdueRow(due: Recurrings.Due) {
    val app = LocalApp.current
    val book = LocalBook.current
    val changes = LocalChanges.current
    var adding by remember { mutableStateOf(false) }
    val one = due.count == 1
    val what = Words.count(due.count, "recurring transaction")
    val day = if (due.since.take(4) == book.today.take(4)) Words.short(due.since) else Words.medium(due.since)
    AttentionRow(
        Lucide.Repeat, NoteTone.INFO, if (one) "$what came due on $day" else "$what came due since $day",
        "Hisab wasn't opened for a while, or the phone's date is wrong, so it asks first.",
        listOf(
            (if (one) "Add it" else "Add them") to {
                adding = true
                // Years of them take a moment to save: not on the screen's own thread.
                app.scope.launch {
                    val outcome = try {
                        app.repository.edit { Recurrings.postAllDue(it, book.today) }
                    } catch (_: RuntimeException) {
                        Outcome.Refused("They couldn't be added.")
                    }
                    // They are in: nothing is left to ask about.
                    if (outcome is Outcome.Done) app.repository.addDue()
                    changes.say(outcome, "Added $what", tell = true)
                    adding = false
                }
            },
            (if (one) "Not this one" else "Not these") to { changes.say(app.repository.skipDue(), "Left out $what", "The next ones are added on their dates.", tell = true) },
        ),
        busy = adding,
    )
}

/** A mark, what it is about, and the buttons for it — or, with `onClick`, the whole row as one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttentionRow(icon: ImageVector, tone: NoteTone, title: String, text: String? = null, actions: List<Pair<String, () -> Unit>> = emptyList(), busy: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = Hisab.colors
    val color = when (tone) {
        NoteTone.NEGATIVE -> c.negativeText
        NoteTone.WARNING -> c.warningText
        NoteTone.POSITIVE -> c.positiveText
        NoteTone.INFO -> c.accentText
        NoteTone.PLAIN -> c.textSecondary
    }
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = if (text == null) Alignment.CenterVertically else Alignment.Top,
    ) {
        IconBadge(icon, color, size = 34.dp)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.bodyStrong, color = c.text)
            if (text != null) Text(text, style = Hisab.type.small, color = c.textTertiary)
            if (actions.isNotEmpty()) {
                FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    actions.forEachIndexed { i, (label, act) -> HButton(label, act, kind = if (i == 0) ButtonKind.SOFT else ButtonKind.GHOST, compact = true, busy = busy && i == 0, enabled = !busy) }
                }
            }
        }
        if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            Icon(Lucide.ChevronRight, contentDescription = null, tint = c.textQuaternary, modifier = Modifier.size(18.dp))
        }
    }
}
