package io.github.fr_ost.hisab.ui.lock

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.Chip
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.theme.Hisab

/** When Hisab locks again after it was left, in minutes (AppLock.delay), in words. */
private val DELAYS = listOf(0 to "Right away", 1 to "After 1 minute", 5 to "After 5 minutes", 15 to "After 15 minutes", 60 to "After 1 hour", AppLock.NEVER to "Only when I lock it")

/** What a sheet with the PIN's keys is open for. */
private enum class PinTask(val title: String, val prove: Boolean, val choose: Boolean) {
    SET("Set a PIN", prove = false, choose = true),
    CHANGE("Change PIN", prove = true, choose = true),
    SWITCH("Use the phone's screen lock", prove = true, choose = false),
    OFF("Turn off the app lock", prove = true, choose = false),
}

/** The app lock: which one, when it locks, and what shows outside Hisab meanwhile. A lock is changed only by who can open it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LockSettingsScreen() {
    val app = LocalApp.current
    val lock = app.lock
    val notices = LocalNotices.current
    val activity = LocalActivity.current as? FragmentActivity
    val method by lock.methods.collectAsStateWithLifecycle()
    val delay by lock.delay.flow.collectAsStateWithLifecycle()
    val details by app.preferences.notifyDetails.flow.collectAsStateWithLifecycle()
    val hidden by app.preferences.hideAmounts.flow.collectAsStateWithLifecycle()
    var task by rememberSaveable { mutableStateOf<PinTask?>(null) }
    var available by remember { mutableStateOf(lock.deviceLockAvailable()) }
    val openSettings = rememberScreenLockSettings()
    // The phone's screen lock may be set up or removed while Hisab is out of sight.
    LifecycleResumeEffect(Unit) {
        available = lock.deviceLockAvailable()
        onPauseOrDispose { }
    }

    // A PIN in place of the phone's screen lock is for whoever has just shown they can open it, not for whoever comes back to Hisab later.
    LifecycleStartEffect(Unit) {
        onStopOrDispose { if (task == PinTask.SET && lock.method == AppLock.Method.DEVICE && available && activity?.isChangingConfigurations != true) task = null }
    }

    fun said() = notices.show(if (lock.method == AppLock.Method.NONE) "App lock is off" else "App lock is on")

    /** With the phone's screen lock in force that is what shows who asks; if the phone has none any more there is nothing left to ask. */
    fun byDevice(title: String, then: () -> Unit) {
        if (!lock.deviceLockAvailable()) return then()
        if (activity != null) lock.askDevice(activity, title) { ok, message -> if (ok) then() else if (message != null) notices.problem(message) }
    }

    fun choose(wanted: AppLock.Method) {
        if (wanted == method) return
        when (wanted) {
            AppLock.Method.NONE -> if (method == AppLock.Method.PIN) task = PinTask.OFF else byDevice("Turn off the app lock") { lock.turnOff(); said() }
            AppLock.Method.PIN -> if (method == AppLock.Method.NONE) task = PinTask.SET else byDevice("Show that it's you") { task = PinTask.SET }
            AppLock.Method.DEVICE -> when {
                !available -> openSettings()
                method == AppLock.Method.PIN -> task = PinTask.SWITCH
                // Asked once now: it is certain to work when Hisab is locked.
                else -> byDevice("Lock Hisab with this phone's screen lock") { lock.useDeviceLock(); said() }
            }
        }
    }

    Page("App lock", subtitle = "For when this phone is in other hands.") {
        item {
            ListCard(Modifier.selectableGroup()) {
                LockChoice(Lucide.LockKeyholeOpen, "Off", "Whoever holds this phone unlocked can open Hisab.", method == AppLock.Method.NONE) { choose(AppLock.Method.NONE) }
                Hairline(inset = 18.dp)
                LockChoice(Lucide.KeyRound, "A PIN", "4 to 8 digits that only Hisab asks for.", method == AppLock.Method.PIN) { choose(AppLock.Method.PIN) }
                Hairline(inset = 18.dp)
                LockChoice(
                    Lucide.FingerprintPattern,
                    "This phone's screen lock",
                    if (available) "Your fingerprint, your face, or the PIN, pattern or password that opens the phone." else "This phone has no screen lock. Set one up in Android's settings to use it here.",
                    method == AppLock.Method.DEVICE,
                ) { choose(AppLock.Method.DEVICE) }
            }
        }
        if (method == AppLock.Method.DEVICE && !available) {
            item {
                Note("This phone no longer has a screen lock, so nothing could open Hisab once it locks. Set one up again, choose a PIN, or turn the app lock off.", NoteTone.WARNING, Lucide.TriangleAlert) {
                    HButton("Open Android's settings", openSettings, kind = ButtonKind.SECONDARY, compact = true)
                }
            }
        }
        if (method != AppLock.Method.NONE) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HButton("Lock now", { lock.lockNow() }, kind = ButtonKind.SECONDARY, icon = Lucide.LockKeyhole)
                    if (method == AppLock.Method.PIN) HButton("Change PIN", { task = PinTask.CHANGE }, kind = ButtonKind.SECONDARY, icon = Lucide.KeyRound)
                }
            }
            item {
                HCard {
                    CardTitle("When to lock", "How long after you leave Hisab. If Android closes it in the meantime, it always opens locked.")
                    Gap(10)
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
                        DELAYS.forEach { (minutes, words) -> Chip(words, delay == minutes, { lock.delay.value = minutes }) }
                    }
                }
            }
            item {
                HCard {
                    CardTitle("Outside Hisab", "What others can see without opening it.")
                    Gap(6)
                    ToggleRow(
                        "Show amounts and names in notifications",
                        details && !hidden,
                        { app.preferences.notifyDetails.value = it },
                        subtitle = if (hidden) "Amounts are hidden everywhere just now, here too." else "Without it they only say that something was added.",
                        enabled = !hidden,
                    )
                    Gap(8)
                    Text(outside(), style = Hisab.type.small, color = Hisab.colors.textTertiary)
                }
            }
        }
        item { Text("The lock belongs to this phone. It isn't part of a backup.", style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.padding(horizontal = 2.dp)) }
    }

    task?.let { now ->
        PinSheet(
            now.title,
            prove = now.prove,
            choose = now.choose,
            onDone = {
                when (now) {
                    PinTask.SET -> said()
                    PinTask.CHANGE -> notices.show("PIN changed", kind = NoticeKind.DONE)
                    PinTask.SWITCH -> { lock.useDeviceLock(); said() }
                    PinTask.OFF -> { lock.turnOff(); said() }
                }
            },
            onClose = { task = null },
            onForgotten = ::said,
        )
    }
}

private fun outside() = "With a lock on, the list of recent apps shows no picture of Hisab, and its widget shows dots instead of amounts." +
    // Before Android 13 the one can't be had without the other.
    if (Build.VERSION.SDK_INT < 33) " Pictures of the screen can't be taken in Hisab either." else ""

@Composable
private fun LockChoice(icon: ImageVector, title: String, text: String, selected: Boolean, onClick: () -> Unit) {
    val c = Hisab.colors
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) c.text else c.textTertiary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.bodyStrong, color = c.text)
            Text(text, style = Hisab.type.small, color = c.textTertiary)
        }
        Spacer(Modifier.width(12.dp))
        RadioMark(selected)
    }
}

/** The round mark of a choice: which one of them it is. */
@Composable
internal fun RadioMark(selected: Boolean) {
    val c = Hisab.colors
    Box(
        Modifier.size(20.dp).clip(CircleShape).then(if (selected) Modifier.background(c.ink) else Modifier.border(1.5.dp, c.borderStrong, CircleShape)),
        contentAlignment = Alignment.Center,
    ) { if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(c.onInk)) }
}
