package io.github.fr_ost.hisab.ui.sms

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.openAppSettings
import io.github.fr_ost.hisab.ui.theme.Hisab

/** With nothing on the list: how a message becomes a transaction, in the website's three steps. */
@Composable
internal fun SmsStepsCard() {
    HCard {
        Steps()
        Gap(14)
        WorksWith()
    }
}

@Composable
private fun Steps() {
    val c = Hisab.colors
    val steps = listOf(
        "Paste" to "Copy a transaction SMS and paste it above, one message or many at once. Or share it to Hisab from your SMS app.",
        "Check" to "Hisab reads the amount, bank or wallet, type, date and time, and picks the account and category.",
        "Done" to "It's added to your ledger, and the balance in the SMS becomes the account's balance. Cash outs and ATM withdrawals become transfers to Cash; fees are recorded separately.",
    )
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        steps.forEachIndexed { index, (title, text) ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
                Box(Modifier.sizeIn(minWidth = 26.dp, minHeight = 26.dp).clip(CircleShape).background(c.surfaceMuted).padding(4.dp), contentAlignment = Alignment.Center) {
                    Text("${index + 1}", style = Hisab.type.smallStrong, color = c.textSecondary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = Hisab.type.bodyStrong, color = c.text)
                    Text(text, style = Hisab.type.small, color = c.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun WorksWith() = Text(
    "Works with bKash, Nagad, Rocket, Upay and SMS alerts from Bangladeshi banks and cards, in English or Bengali. The same message is never added twice.",
    style = Hisab.type.small, color = Hisab.colors.textTertiary,
)

/** How it works, how messages find their account, and what to do when the phone stops Hisab from reading them. */
@Composable
fun SmsHelpSheet(onClose: () -> Unit) {
    val context = LocalContext.current
    HSheet("How it works", onClose) {
        Steps()
        Gap(14)
        WorksWith()
        Topic("With automatic reading on", "Hisab does this by itself as each message arrives, and a notification says what was added. A message it isn't certain about waits on this page for you. Messages from people and verification codes are ignored.")
        Topic("So messages find their account", "Put its last digits in the account's name, like “City Bank 4567”. If you have one account at a bank, the bank's name is enough.")
        Topic(
            "If messages stop being added",
            "Many phones stop apps in the background to save power. Hisab then reads what it missed when you open it. To have it read at once, let it run in the background:",
        )
        Gap(8)
        backgroundSteps(Build.MANUFACTURER, Build.VERSION.SDK_INT).forEach { step ->
            Row(Modifier.padding(bottom = 6.dp)) {
                Text("•", style = Hisab.type.body, color = Hisab.colors.textTertiary, modifier = Modifier.width(16.dp))
                Text(step, style = Hisab.type.body, color = Hisab.colors.textSecondary, modifier = Modifier.weight(1f))
            }
        }
        Text("The names differ a little from phone to phone.", style = Hisab.type.small, color = Hisab.colors.textTertiary)
        HButton("Open Hisab in Android's settings", { openAppSettings(context) }, Modifier.padding(top = 8.dp), kind = ButtonKind.SECONDARY, icon = Lucide.ExternalLink)
    }
}

@Composable
private fun Topic(title: String, text: String) {
    Text(title, style = Hisab.type.section, color = Hisab.colors.text, modifier = Modifier.padding(top = 24.dp, bottom = 4.dp).semantics { heading() })
    Text(text, style = Hisab.type.body, color = Hisab.colors.textSecondary)
}

/** Where phones let an app start by itself and run in the background, by who made the phone. */
internal fun backgroundSteps(maker: String, android: Int): List<String> {
    val name = maker.lowercase()
    fun isOne(vararg makers: String) = makers.any { it in name }
    val its = when {
        isOne("xiaomi", "redmi", "poco") -> listOf("Settings, Apps, Manage apps, Hisab: turn on Autostart.", "On the same page: Battery saver, No restrictions.")
        isOne("oppo", "realme", "oneplus") -> listOf("Settings, Apps, Auto launch: turn on Hisab.", "Settings, Apps, App management, Hisab, Battery usage: allow background activity.")
        isOne("vivo", "iqoo") -> listOf("Settings, Apps, Permission management, Autostart: turn on Hisab.", "Settings, Battery, Background power consumption: don't restrict Hisab.")
        isOne("samsung") -> listOf("Settings, Battery, Background usage limits: take Hisab out of the sleeping apps.", "Settings, Apps, Hisab, Battery: Unrestricted.")
        isOne("huawei", "honor") -> listOf("Settings, Battery, App launch, Hisab: manage by hand, and allow auto-launch and run in background.")
        isOne("tecno", "infinix", "itel") -> listOf("Phone Master, Auto-start management: turn on Hisab.", "Settings, Apps, Hisab, Battery: Unrestricted.")
        else -> listOf("Settings, Apps, Hisab, Battery: Unrestricted.")
    }
    // Android takes permissions back from an app that isn't opened for some months.
    val unused = when {
        android >= 31 -> "Settings, Apps, Hisab: turn off “Pause app activity if unused”, or Android may take the SMS permission back."
        android == 30 -> "Settings, Apps, Hisab, Permissions: turn off “Remove permissions if app isn't used”."
        else -> null
    }
    return its + listOfNotNull(unused)
}

/** The senders the person never wants to hear from here, to be read again with one tap. */
@Composable
internal fun SmsSendersSheet(actions: SmsActions, onClose: () -> Unit) {
    val app = LocalApp.current
    val ignored by app.preferences.ignoredSenders.flow.collectAsStateWithLifecycle()
    HSheet("Senders you ignore", onClose, subtitle = if (ignored.isEmpty()) null else "Hisab doesn't read their messages.") {
        if (ignored.isEmpty()) {
            EmptyState(Lucide.BellOff, "None", "To leave a sender out, tap ⋮ on one of its messages.")
        }
        ignored.sorted().forEach { name ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = Hisab.type.bodyStrong, color = Hisab.colors.text, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                HButton("Read again", { actions.run { readSender(name) } }, Modifier.semantics { contentDescription = "Read messages from $name again" }, kind = ButtonKind.SECONDARY, compact = true)
            }
        }
    }
}
