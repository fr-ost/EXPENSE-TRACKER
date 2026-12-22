package io.github.fr_ost.hisab.ui.welcome

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.lock.PinSheet
import io.github.fr_ost.hisab.ui.lock.rememberBackupPlace
import io.github.fr_ost.hisab.ui.sms.rememberSmsAccess
import io.github.fr_ost.hisab.ui.theme.Hisab

/** The last step: everything is only on this phone, so a backup and a lock are offered; then Hisab opens. */
@Composable
internal fun SafeStep(welcome: Welcoming) {
    val app = LocalApp.current
    val context = LocalContext.current
    val restored = welcome.draft.restored
    StepPage(
        if (restored) "Everything is back" else "Keep it safe",
        if (restored) "It is only on this phone again, and nobody else has a copy. What follows can wait; you find it again under More." else "Everything is only on this phone, and nobody else has a copy. Both of these can wait; you find them again under More.",
        buttons = { HButton("Open Hisab", welcome::finish, Modifier.fillMaxWidth(), busy = welcome.busy) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            welcome.draft.made?.let { Note(it, NoteTone.POSITIVE, Lucide.CircleCheck) }
            if (restored && context.getsSms()) SmsCard()
            BackupCard(app, welcome)
            LockCard(app)
        }
    }
}

@Composable
private fun SafeCard(icon: ImageVector, color: String, title: String, text: String, content: @Composable ColumnScope.() -> Unit) {
    val c = Hisab.colors
    HCard {
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(icon, c.palette(color))
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Hisab.type.section, color = c.text, modifier = Modifier.semantics { heading() })
                Text(text, style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 1.dp))
            }
        }
        Gap(14)
        content()
    }
}

/** What has been set up, in a line with a check mark. */
@Composable
private fun Done(text: String) {
    val c = Hisab.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Lucide.CircleCheck, contentDescription = null, tint = c.positive, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(9.dp))
        Text(text, style = Hisab.type.bodyStrong, color = c.text)
    }
}

@Composable
private fun SmsCard() {
    val sms = rememberSmsAccess()
    val progress by SmsReading.progress.collectAsStateWithLifecycle()
    var asked by rememberSaveable { mutableStateOf(false) }
    SafeCard(Lucide.MessageSquareText, "blue", "Record from your SMS", "Hisab can read what your bank and wallet text you, here on the phone, and record it for you.") {
        val reading = progress
        when {
            !sms.on -> HButton("Turn on automatic reading", sms::turnOn, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
            reading != null -> HowFar(reading, "Reading your messages, ${reading.done} of ${reading.total}")
            else -> {
                Done("Automatic reading is on")
                // What happened since the backup was made. What came of it is said in a message.
                if (!asked) TextLink("Read the last ${SmsReading.RECENT_DAYS} days too", { asked = true; sms.readRecent() }, Modifier.padding(top = 4.dp).offset(x = (-4).dp))
            }
        }
    }
}

@Composable
private fun BackupCard(app: HisabApplication, welcome: Welcoming) {
    val backup by app.backups.state.collectAsStateWithLifecycle()
    val keep = rememberBackupPlace("welcome", onRestore = welcome::offer)
    val place = backup.place
    SafeCard(Lucide.HardDriveDownload, "green", "A backup", "Choose a place once, and Hisab writes a backup file there after every change.") {
        if (place == null) {
            HButton("Choose where to keep a backup", keep.choose, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, busy = keep.looking)
        } else {
            val problem = backup.problem
            if (problem != null) Note(problem, NoteTone.WARNING, Lucide.TriangleAlert) else Done("Kept in “${place.name}”")
            TextLink("Choose another place", keep.choose, Modifier.padding(top = 4.dp).offset(x = (-4).dp))
        }
    }
    // The file already held a backup, and that is wanted back.
    welcome.backup?.let { RestoreSheet(it, busy = welcome.busy, onRestore = welcome::restore, onAnother = keep.choose) { welcome.offer(null) } }
}

@Composable
private fun LockCard(app: HisabApplication) {
    val lock = app.lock
    val notices = LocalNotices.current
    val activity = LocalActivity.current as? FragmentActivity
    val method by lock.methods.collectAsStateWithLifecycle()
    var available by remember { mutableStateOf(lock.deviceLockAvailable()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        available = lock.deviceLockAvailable()
        onPauseOrDispose { }
    }
    SafeCard(Lucide.LockKeyhole, "violet", "A lock", "So that nobody else opens Hisab, even with this phone in their hands.") {
        when (method) {
            AppLock.Method.PIN -> Done("Hisab asks for your PIN")
            AppLock.Method.DEVICE -> Done("Hisab asks for this phone's screen lock")
            AppLock.Method.NONE -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (available && activity != null) {
                    HButton(
                        "Use the phone's screen lock",
                        { lock.askDevice(activity, "Lock Hisab with this phone's screen lock") { ok, message -> if (ok) lock.useDeviceLock() else if (message != null) notices.problem(message) } },
                        Modifier.fillMaxWidth(),
                        kind = ButtonKind.SECONDARY,
                        icon = Lucide.FingerprintPattern,
                    )
                }
                HButton("Set a PIN", { choosing = true }, Modifier.fillMaxWidth(), kind = if (available) ButtonKind.GHOST else ButtonKind.SECONDARY, icon = Lucide.KeyRound)
            }
        }
    }
    if (choosing) PinSheet("Set a PIN", prove = false, choose = true, onDone = {}, onClose = { choosing = false })
}
