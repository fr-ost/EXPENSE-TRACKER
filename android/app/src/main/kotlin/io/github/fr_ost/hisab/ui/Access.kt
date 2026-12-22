package io.github.fr_ost.hisab.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.phone.Notifier
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog

/** Something Android has to allow, as it stands now: looked at again whenever Hisab comes back to the front. */
@Stable
class Access internal constructor(private val look: () -> Boolean) {
    var allowed by mutableStateOf(look())
        private set
    internal var start: () -> Unit = {}

    /** Have Android ask the person. */
    fun ask() = start()

    internal fun lookAgain() {
        allowed = look()
    }
}

/** What became of asking: allowed, refused this once, or refused by Android without a question (only its settings can change that). */
enum class Answer { ALLOWED, REFUSED, BLOCKED }

/**
 * Ask for `permissions`. `also` are asked for in the same go but not needed.
 * The answer is about `permissions` alone.
 */
@Composable
fun rememberAccess(permissions: List<String>, also: List<String> = emptyList(), onAnswer: (Answer) -> Unit): Access {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val answer by rememberUpdatedState(onAnswer)
    val access = remember(permissions) {
        Access { permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED } }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access.lookAgain()
        answer(
            when {
                access.allowed -> Answer.ALLOWED
                activity != null && permissions.any { activity.shouldShowRequestPermissionRationale(it) } -> Answer.REFUSED
                else -> Answer.BLOCKED
            },
        )
    }
    access.start = {
        (context.applicationContext as HisabApplication).lock.expectReturn()
        launcher.launch((permissions + also).toTypedArray())
    }
    LifecycleResumeEffect(access) {
        access.lookAgain()
        onPauseOrDispose { }
    }
    return access
}

/** Whether this installation came from Google Play. A copy from elsewhere may need "Allow restricted settings" before Android lets it read SMS. */
fun Context.fromPlay(): Boolean = runCatching {
    val installer = if (Build.VERSION.SDK_INT >= 30) packageManager.getInstallSourceInfo(packageName).installingPackageName else @Suppress("DEPRECATION") packageManager.getInstallerPackageName(packageName)
    installer == "com.android.vending"
}.getOrDefault(false)

/** Hisab's page in Android's settings (its permissions), or with `notifications` its notification settings. */
fun openAppSettings(context: Context, notifications: Boolean = false) {
    (context.applicationContext as HisabApplication).lock.expectReturn()
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    val wanted = if (notifications) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName) else details
    for (intent in listOf(wanted, details)) {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // This phone has no such page: the general one is the next best.
        }
    }
}

/**
 * Notifications (reminders, budgets, what was added from SMS): `ask()` has
 * Android ask, or explains where to turn them on when it won't ask any more.
 */
@Composable
fun rememberNotificationAccess(onAnswer: (Boolean) -> Unit = {}): Access {
    val context = LocalContext.current
    val answer by rememberUpdatedState(onAnswer)
    var blocked by rememberSaveable { mutableStateOf(false) }
    val notifications = remember { Access { Notifier(context.applicationContext).allowed() } }
    val permission = rememberAccess(remember { if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList() }) {
        notifications.lookAgain()
        if (!notifications.allowed && it == Answer.BLOCKED) blocked = true
        answer(notifications.allowed)
    }
    notifications.start = {
        when {
            notifications.allowed -> answer(true)
            !permission.allowed -> permission.ask()
            else -> blocked = true // allowed once, then turned off in Android's settings
        }
    }
    LifecycleResumeEffect(Unit) {
        val before = notifications.allowed
        notifications.lookAgain()
        if (notifications.allowed && !before) {
            blocked = false
            answer(true)
        }
        onPauseOrDispose { }
    }
    if (blocked) {
        ConfirmDialog(
            title = "Notifications are off",
            text = "Android keeps Hisab from showing notifications. Turn them on in its settings, then come back.",
            confirm = "Open settings",
            cancel = "Not now",
            danger = false,
            icon = Lucide.BellOff,
            onConfirm = { openAppSettings(context, notifications = true) },
            onDismiss = { blocked = false },
        )
    }
    return notifications
}
