package io.github.fr_ost.hisab.ui.sms

import android.Manifest
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.Access
import io.github.fr_ost.hisab.ui.Answer
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.about.PrivacySheet
import io.github.fr_ost.hisab.ui.fromPlay
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.openAppSettings
import io.github.fr_ost.hisab.ui.rememberAccess
import io.github.fr_ost.hisab.ui.theme.Hisab

/** Reading the phone's bank and wallet SMS: whether it is on, and turning it on, which always explains itself first. */
@Stable
class SmsAccess internal constructor(private val app: HisabApplication, private val access: Access, private val notices: Notices) {
    internal var reads by mutableStateOf(false)

    /** Android lets Hisab read SMS. */
    val allowed: Boolean get() = access.allowed

    /** Messages are being read as they arrive. */
    val on: Boolean get() = reads && allowed

    /** The person turned it on, but Android took the permission back. */
    val lost: Boolean get() = reads && !allowed

    /** What the person asked for, until they agreed and Android allowed it: "on" or "recent". */
    internal var wanted: String? by mutableStateOf(null)
    internal var explaining by mutableStateOf(false)
    internal var refused: Answer? by mutableStateOf(null)

    /** Read new messages as they arrive. */
    fun turnOn() = want("on")

    fun turnOff() {
        app.preferences.readsSms.value = false
        notices.show("Hisab no longer reads your SMS.", "You can still paste messages.", NoticeKind.INFO)
    }

    /** Read the last 30 days of bank and wallet messages, once. `SmsReading.progress` says how far it is. */
    fun readRecent() = want("recent")

    private fun want(what: String) {
        wanted = what
        // Agreed to before, and still allowed: nothing new to explain.
        if (allowed && app.preferences.recall(AGREED) != null) go() else explaining = true
    }

    internal fun agree() {
        explaining = false
        app.preferences.remember(AGREED, "1")
        if (allowed) go() else access.ask()
    }

    internal fun answered(answer: Answer) = if (answer == Answer.ALLOWED) go() else refused = answer

    /** Allowed: do what was asked for. */
    internal fun go() {
        val what = wanted ?: return
        wanted = null
        refused = null
        if (what == "on") {
            SmsReading.turnOn(app)
            notices.show("Bank and wallet SMS are now read as they arrive.")
        } else {
            SmsReading.askRecent(app)
        }
    }

    internal companion object {
        /** What came of the last 30 days. */
        fun say(outcome: Result<SmsReading.Summary>, notices: Notices) = outcome.fold({ notices.show(describe(it)) }) { notices.problem("The messages couldn't be read.", it.message) }

        private fun describe(summary: SmsReading.Summary): String = when {
            summary.read == 0 -> "No bank or wallet SMS in the last ${SmsReading.RECENT_DAYS} days."
            else -> listOfNotNull(
                // There can be more of them than are read in one go: then the oldest are left out.
                if (summary.read < SmsReading.MAX_RECENT) "Read ${Words.count(summary.read, "message", "messages")}" else "Read only the newest ${Words.count(summary.read, "message", "messages")}",
                "${summary.added} added".takeIf { summary.added > 0 },
                Words.count(summary.balances, "balance", "balances").plus(" updated").takeIf { summary.balances > 0 },
                "${summary.existing} already added".takeIf { summary.existing > 0 },
                "${summary.waiting} to check".takeIf { summary.waiting > 0 },
            ).joinToString(" · ")
        }

        /** Remembered once the person has read what Hisab reads and agreed. */
        const val AGREED = "sms.agreed"
        val PERMISSIONS = listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
    }
}

/**
 * For a screen that offers reading SMS. Google Play asks for exactly this
 * order: what is read, when, why and where it stays; the person's "Agree";
 * and only then Android's own question.
 */
@Composable
fun rememberSmsAccess(onAllowed: () -> Unit = {}): SmsAccess {
    val app = LocalApp.current
    val context = LocalContext.current
    val notices = LocalNotices.current
    val done by rememberUpdatedState(onAllowed)
    val reads by app.preferences.readsSms.flow.collectAsStateWithLifecycle()
    // Kept while Android's own question or its settings are in front, and when the phone is turned with one of the dialogs below open.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf<Answer?>(null) }
    lateinit var sms: SmsAccess
    val access = rememberAccess(
        SmsAccess.PERMISSIONS,
        // To say what was added.
        also = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
    ) {
        sms.wanted = sms.wanted ?: pending
        sms.answered(it)
        if (it == Answer.ALLOWED) done()
    }
    sms = remember(access) {
        SmsAccess(app, access, notices).also {
            it.wanted = pending
            it.explaining = explaining
            it.refused = refused
        }
    }
    sms.reads = reads
    LaunchedEffect(sms.wanted, sms.explaining, sms.refused) {
        pending = sms.wanted
        explaining = sms.explaining
        refused = sms.refused
    }
    // Allowed in Android's settings meanwhile.
    LaunchedEffect(access.allowed) {
        if (access.allowed && sms.refused != null) {
            sms.go()
            done()
        }
    }

    if (sms.explaining) SmsDisclosure(onAgree = sms::agree, onDecline = { sms.explaining = false; sms.wanted = null })
    when (sms.refused) {
        Answer.REFUSED -> ConfirmDialog(
            title = "Android didn't allow it",
            text = "Without it Hisab can't read your bank and wallet SMS. You can still paste a message, or record everything by hand.",
            confirm = "Ask again",
            cancel = "Not now",
            danger = false,
            icon = Lucide.MessageSquareText,
            onConfirm = { sms.refused = null; access.ask() },
            onDismiss = { sms.refused = null; sms.wanted = null },
        )
        Answer.BLOCKED -> ConfirmDialog(
            title = "Allow SMS in Android's settings",
            text = buildString {
                append("Android no longer asks, so it has to be turned on by hand:\n\n1. Tap “Open settings”.\n")
                // Copies that didn't come from Google Play start with this switched off (Android 13 and later).
                if (Build.VERSION.SDK_INT >= 33 && !context.fromPlay()) append("2. If the SMS permission is greyed out, tap ⋮ at the top and “Allow restricted settings”.\n3. ") else append("2. ")
                append("Tap Permissions, then SMS, then Allow.\n\nThen come back here.")
            },
            confirm = "Open settings",
            cancel = "Not now",
            danger = false,
            icon = Lucide.MessageSquareText,
            onConfirm = { openAppSettings(context) },
            onDismiss = { sms.refused = null; sms.wanted = null },
        )
        else -> Unit
    }
    return sms
}

/** What Hisab reads and why, in plain words, before anything is read. Tapping away is not a yes. */
@Composable
fun SmsDisclosure(onAgree: () -> Unit, onDecline: () -> Unit) {
    val c = Hisab.colors
    var policy by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("Read bank and wallet SMS?", style = Hisab.type.heading, color = c.text, modifier = Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Hisab collects SMS from your banks and mobile wallets to record your payments, income, fees and balances automatically, even when the app is closed or not in use.",
                    style = Hisab.type.body, color = c.text,
                )
                for (line in listOf(
                    "It checks the sender and text of each SMS on this phone. Only bank and wallet messages about money are used; messages from people and verification codes are ignored and not kept.",
                    "The text of a message it uses is saved with that entry. A message it can't add by itself waits in Hisab for you.",
                    "When you open Hisab, it also reads what arrived while it couldn't run or wasn't allowed to read. If you ask, it reads the last 30 days of your inbox.",
                    "Everything stays on this phone: nothing is sent to the developer or anyone else. You can turn this off at any time.",
                )) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", style = Hisab.type.body, color = c.textTertiary)
                        Text(line, style = Hisab.type.body, color = c.textSecondary, modifier = Modifier.weight(1f))
                    }
                }
                TextLink("Privacy policy", { policy = true }, Modifier.padding(top = 2.dp).offset(x = (-4).dp))
            }
        },
        confirmButton = { HButton("Agree", onAgree, compact = true) },
        dismissButton = { HButton("Not now", onDecline, kind = ButtonKind.GHOST, compact = true) },
        containerColor = c.surface,
        shape = Hisab.card,
    )
    if (policy) PrivacySheet { policy = false }
}
