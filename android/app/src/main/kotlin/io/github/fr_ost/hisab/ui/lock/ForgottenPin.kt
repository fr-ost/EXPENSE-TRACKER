package io.github.fr_ost.hisab.ui.lock

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.openAppSettings
import io.github.fr_ost.hisab.ui.theme.Hisab

private const val SCREEN_LOCK = "lock.screenLock"

/**
 * The phone's screen lock can stand in for a forgotten PIN only if it was
 * there when the PIN was last right: a phone without one lets whoever holds
 * it set one up. So this is noted whenever the PIN is set or entered.
 */
internal fun rememberScreenLock(app: HisabApplication) = app.preferences.remember(SCREEN_LOCK, if (app.lock.deviceLockAvailable()) "yes" else "no")

/**
 * Seen without a screen lock while Hisab has a PIN: one that comes later
 * proves nothing. Looked at whenever Hisab runs, also unseen for a message,
 * since the phone can be without one for a while before Hisab is opened.
 */
internal fun missesScreenLock(app: HisabApplication, lock: AppLock = app.lock) {
    if (lock.method == AppLock.Method.PIN && !lock.deviceLockAvailable()) app.preferences.remember(SCREEN_LOCK, "no")
}

/** What helps with a forgotten PIN, truthfully. `onOpened`: the owner has shown who they are, and the PIN is replaced or gone. */
@Composable
fun ForgottenPin(onClose: () -> Unit, onOpened: () -> Unit) {
    val app = LocalApp.current
    val activity = LocalActivity.current as? FragmentActivity
    val entry = rememberPinEntry("forgotten")
    var choosing by rememberSaveable { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    var available by remember { mutableStateOf(app.lock.deviceLockAvailable()) }
    LifecycleResumeEffect(Unit) {
        available = app.lock.deviceLockAvailable()
        onPauseOrDispose { }
    }

    fun opened() {
        entry.forget()
        onOpened()
    }

    HSheet("Forgot your PIN?", onClose = { entry.forget(); onClose() }) { close ->
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when {
                entry.proved -> {
                    Words("That was you. What now?")
                    HButton("Choose a new PIN", { choosing = true }, Modifier.fillMaxWidth(), icon = Lucide.KeyRound)
                    HButton("Use this phone's screen lock from now on", { app.lock.useDeviceLock(); app.lock.unlockedByDevice(); close(); opened() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Lucide.FingerprintPattern)
                    HButton("Turn the app lock off", { app.lock.turnOff(); close(); opened() }, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
                }
                available && app.preferences.recall(SCREEN_LOCK) != "no" -> {
                    Words("Nobody can look it up: Hisab doesn't keep the PIN itself. But this phone's screen lock can show that it's you. Then you can choose a new PIN, or do without one.")
                    problem?.let { Note(it, NoteTone.NEGATIVE, Lucide.CircleAlert) }
                    HButton(
                        "Use the phone's screen lock",
                        {
                            problem = null
                            if (activity != null) app.lock.askDevice(activity, "Show that it's you") { ok, message -> if (ok) entry.proved = true else problem = message }
                        },
                        Modifier.fillMaxWidth(),
                        icon = Lucide.FingerprintPattern,
                    )
                }
                else -> {
                    Words("Hisab doesn't keep the PIN itself, so nobody can look it up. " + if (available) "This phone's screen lock was set up after Hisab was last opened, so it can't show that it's you." else "This phone has no screen lock that could show it's you.")
                    Words("You can go on trying; there is a wait after every five wrong ones. If it doesn't come back to you, only starting afresh helps: delete Hisab's data in Android's settings (under Storage), open Hisab and restore a backup file.")
                    Note("What isn't in a backup file is lost then.", NoteTone.WARNING, Lucide.TriangleAlert)
                    HButton("Open Android's settings", { activity?.let { openAppSettings(it) } }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Lucide.Settings2)
                }
            }
        }
    }
    // Leaving Hisab takes the proof back: whoever comes next has to show it's them before they choose one.
    if (choosing && entry.proved) PinSheet("Choose a new PIN", prove = false, choose = true, onDone = { app.lock.unlockedByDevice(); opened() }, onClose = { choosing = false }, name = "new")
}

@Composable
private fun Words(text: String) = Text(text, style = Hisab.type.body, color = Hisab.colors.textSecondary)

/** Android's page for the phone's own screen lock. */
internal fun openScreenLockSettings(context: Context) {
    (context.applicationContext as HisabApplication).lock.expectReturn()
    for (action in listOf(Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS)) {
        try {
            context.startActivity(Intent(action))
            return
        } catch (_: ActivityNotFoundException) {
            // Without that page, Android's settings themselves.
        }
    }
}

/** Android's settings, from a button. */
@Composable
internal fun rememberScreenLockSettings(): () -> Unit {
    val activity = LocalActivity.current
    val context = LocalContext.current
    return { openScreenLockSettings(activity ?: context) }
}
