package io.github.fr_ost.hisab.ui.lock

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Pin
import io.github.fr_ost.hisab.ui.BrandMark
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.theme.Hisab

/** What stands before every page while Hisab is locked: the keys for its PIN, or the phone's own screen lock. */
@Composable
fun LockScreen() {
    val app = LocalApp.current
    val notices = LocalNotices.current
    val method by app.lock.methods.collectAsStateWithLifecycle()
    // What was just said in there isn't for whoever holds the phone now, and nor is its Undo.
    LaunchedEffect(notices.current) { notices.current?.let(notices::dismiss) }
    when (method) {
        AppLock.Method.PIN -> PinLock(app)
        AppLock.Method.DEVICE -> DeviceLock(app)
        AppLock.Method.NONE -> Unit
    }
}

@Composable
private fun PinLock(app: HisabApplication) {
    val entry = rememberPinEntry("unlock")
    val check = rememberPinCheck(entry, { pin -> app.lock.unlock(pin).also { if (it == Pin.Check.Correct) rememberScreenLock(app) } }, onRight = {})
    var forgotten by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        missesScreenLock(app)
        onPauseOrDispose { }
    }
    LockFrame(
        Modifier.pinKeyboard(entry, !check.waiting && !check.busy, check::submit),
        words = {
            PinMessage(check.problem ?: "Enter your PIN to open it.", wrong = check.problem != null, detail = check.countdown)
            PinDots(entry, Modifier.padding(top = 16.dp))
        },
        keys = { size -> PinPad(entry, "Unlock", check::submit, enabled = !check.waiting, busy = check.busy, key = size) },
        under = { TextLink("Forgot your PIN?", { forgotten = true }, Modifier.padding(top = 10.dp)) },
    )
    if (forgotten) ForgottenPin(onClose = { forgotten = false }, onOpened = { forgotten = false })
}

@Composable
private fun DeviceLock(app: HisabApplication) {
    val activity = LocalActivity.current as? FragmentActivity
    // Asked once by itself each time Hisab comes to the front; put away, it waits for the button.
    var asked by rememberSaveable { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    var available by remember { mutableStateOf(app.lock.deviceLockAvailable()) }

    fun ask() {
        if (activity == null) return
        asked = true
        asking = true
        problem = null
        app.lock.askDevice(activity, "Unlock Hisab") { ok, message ->
            asking = false
            if (ok) app.lock.unlockedByDevice() else problem = message
        }
    }

    LifecycleStartEffect(Unit) {
        onStopOrDispose {
            // Up to Android 10 the phone's PIN is asked on a page of its own, which covers Hisab too.
            val covered = asking && Build.VERSION.SDK_INT < 30
            if (activity?.isChangingConfigurations != true && !covered) asked = false
        }
    }
    LifecycleResumeEffect(Unit) {
        available = app.lock.deviceLockAvailable()
        if (available && !asked) ask()
        onPauseOrDispose { }
    }

    val openSettings = rememberScreenLockSettings()
    LockFrame(
        words = {
            Text(
                if (available) "Unlock it with this phone's screen lock." else "It opens with this phone's screen lock, but the phone no longer has one. Set one up in Android's settings, then come back.",
                style = Hisab.type.body,
                color = Hisab.colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            problem?.let {
                Gap(14)
                Note(it, NoteTone.NEGATIVE, Lucide.CircleAlert)
            }
        },
        keys = {
            if (available) {
                HButton("Unlock", ::ask, Modifier.fillMaxWidth(), icon = Lucide.FingerprintPattern)
            } else {
                HButton("Open Android's settings", openSettings, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Lucide.Settings2)
            }
        },
        under = {},
    )
}

/** The logo and the words over the keys; on a phone held sideways, beside them. It scrolls wherever it doesn't fit. */
@Composable
private fun LockFrame(modifier: Modifier = Modifier, words: @Composable ColumnScope.() -> Unit, keys: @Composable (Dp) -> Unit, under: @Composable () -> Unit) {
    val c = Hisab.colors
    BoxWithConstraints(modifier.fillMaxSize().background(c.canvas).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        val sideways = heldSideways()
        val head: @Composable ColumnScope.() -> Unit = {
            BrandMark(size = 52.dp)
            Gap(16)
            Text("Hisab is locked", style = Hisab.type.title, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Gap(4)
            words()
        }
        if (sideways) {
            val size = ((maxHeight - 24.dp) / 4.45f).coerceIn(48.dp, 66.dp)
            Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    head()
                    under()
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) { keys(size) }
            }
        } else {
            val size = ((maxHeight - 330.dp) / 4.45f).coerceIn(56.dp, 74.dp)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 360.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    head()
                    Gap(26)
                    keys(size)
                    under()
                }
            }
        }
    }
}
