package io.github.fr_ost.hisab.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What a PIN is asked for: `prove` the one in force, `choose` a new one, or
 * first the one and then the other. `onForgotten` is called when the one in
 * force was forgotten and has been replaced or removed another way. `name`
 * keeps two such sheets apart.
 */
@Composable
fun PinSheet(title: String, prove: Boolean, choose: Boolean, onDone: () -> Unit, onClose: () -> Unit, onForgotten: () -> Unit = {}, name: String = "sheet") {
    val app = LocalApp.current
    val entry = rememberPinEntry(name)
    // Without a screen lock on the phone nothing opens a forgotten PIN: that is said before one is chosen.
    var warned by rememberSaveable { mutableStateOf(!choose || prove || app.lock.deviceLockAvailable()) }
    var forgotten by rememberSaveable { mutableStateOf(false) }

    HSheet(title, onClose = { entry.forget(); onClose() }) { close ->
        fun finish() {
            onDone()
            close()
        }
        when {
            prove && !entry.proved -> Prove(app, entry, onForgotten = { forgotten = true }) { if (choose) entry.proved = true else finish() }
            !warned -> BeforePin(app) { warned = true }
            else -> Choose(app, entry, ::finish)
        }
    }
    if (forgotten) ForgottenPin(onClose = { forgotten = false }) { onForgotten(); onClose() }
}

@Composable
private fun Prove(app: HisabApplication, entry: PinEntry, onForgotten: () -> Unit, onRight: () -> Unit) {
    val check = rememberPinCheck(entry, app.lock::verify, onRight)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        PinForm(entry, check.problem ?: "Enter your PIN first.", wrong = check.problem != null, done = "Continue", onDone = check::submit, detail = check.countdown, enabled = !check.waiting, busy = check.busy)
        Gap(6)
        TextLink("Forgot your PIN?", onForgotten)
    }
}

/** What a PIN means on a phone without a screen lock, with a backup offered first. */
@Composable
private fun BeforePin(app: HisabApplication, onContinue: () -> Unit) {
    val c = Hisab.colors
    val backup by app.backups.state.collectAsStateWithLifecycle()
    val keep = rememberBackupPlace()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("If you forget the PIN, nothing on this phone can open Hisab again: there is no screen lock here that could show it's you.", style = Hisab.type.body, color = c.textSecondary)
        Text("Then only a backup file brings back what you have recorded. It is wise to have one before you go on.", style = Hisab.type.body, color = c.textSecondary)
        val place = backup.place
        if (place != null) {
            Note(backup.problem ?: "Your backup is kept in “${place.name}”.", if (backup.problem == null) NoteTone.POSITIVE else NoteTone.WARNING, icon = if (backup.problem == null) Lucide.CircleCheck else Lucide.TriangleAlert)
        } else {
            HButton("Choose where to keep a backup", keep, Modifier.fillMaxWidth(), icon = Lucide.HardDriveDownload)
        }
        HButton(if (place != null) "Choose a PIN" else "Go on without a backup", onContinue, Modifier.fillMaxWidth(), kind = if (place != null) ButtonKind.PRIMARY else ButtonKind.SECONDARY)
    }
}

/** A new PIN, typed twice. */
@Composable
private fun Choose(app: HisabApplication, entry: PinEntry, onSet: () -> Unit) {
    val scope = rememberCoroutineScope()
    var differed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val again = entry.first != null
    val wrong = differed && !again && entry.digits.isEmpty()

    fun next() {
        val first = entry.first
        when {
            first == null -> {
                differed = false
                entry.first = entry.digits
                entry.clear()
            }
            first != entry.digits -> {
                differed = true
                entry.refuse()
                entry.first = null
            }
            else -> {
                busy = true
                scope.launch {
                    withContext(Dispatchers.Default) {
                        app.lock.setPin(first)
                        rememberScreenLock(app)
                    }
                    onSet()
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        PinForm(
            entry,
            message = when {
                again -> "Type it once more."
                wrong -> "The two PINs don't match. Choose one again."
                else -> "Choose a PIN of 4 to 8 digits."
            },
            wrong = wrong,
            done = if (again) "Set this PIN" else "Continue",
            onDone = ::next,
            busy = busy,
        )
        Gap(6)
        // Always there, so the keys don't jump between the two steps.
        if (again) {
            TextLink("Start again", { entry.first = null; entry.clear() })
        } else {
            Text("It's only for Hisab on this phone.", style = Hisab.type.small, color = Hisab.colors.textTertiary, textAlign = TextAlign.Center)
        }
    }
}
