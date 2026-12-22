package io.github.fr_ost.hisab.ui.welcome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Meter
import io.github.fr_ost.hisab.ui.kit.onFirstLine
import io.github.fr_ost.hisab.ui.sms.rememberSmsAccess
import io.github.fr_ost.hisab.ui.theme.Hisab

/** The message drawn as an example. It is read as shown (WelcomeTest makes sure). */
internal const val EXAMPLE_SMS = "Payment Tk 1,250.00 to Chaldal successful. Balance Tk 8,430.00. TrxID CLM4X9K2PT"

/**
 * Reading bank and wallet SMS: what it does and what it leaves alone, then
 * Hisab's own explanation and Android's question. Once it is on, the last 30
 * days are offered, to begin with a ledger that isn't empty.
 */
@Composable
internal fun SmsStep(welcome: Welcoming, onDone: () -> Unit) {
    val sms = rememberSmsAccess()
    val progress by SmsReading.progress.collectAsStateWithLifecycle()
    val read = welcome.draft.read
    val notices = LocalNotices.current
    // The page itself says that it is on now.
    LaunchedEffect(sms.on) { if (sms.on) notices.current?.let(notices::dismiss) }

    if (!sms.on) {
        StepPage(
            "Let Hisab record from your SMS",
            "Your bank and wallet text you about every payment. Hisab can read those messages here on the phone, and record them for you.",
            buttons = {
                HButton("Turn on automatic reading", sms::turnOn, Modifier.fillMaxWidth())
                HButton("Not now", onDone, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
            },
        ) {
            Example()
            Gap(22)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Fact(Lucide.Landmark, "Only messages from banks and wallets about money are used.")
                Fact(Lucide.ShieldCheck, "Codes and messages from people are ignored, and nothing is sent anywhere.")
            }
        }
    } else {
        StepPage(
            "Automatic reading is on",
            "Bank and wallet messages are now recorded as they arrive, also while Hisab is closed. Unclear ones wait for you.",
            buttons = {
                if (read == null) {
                    HButton("Read the last ${SmsReading.RECENT_DAYS} days", welcome::readRecent, Modifier.fillMaxWidth(), busy = welcome.busy)
                    HButton("Start from today", onDone, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST, enabled = !welcome.busy)
                } else {
                    HButton("Continue", onDone, Modifier.fillMaxWidth())
                }
            },
        ) {
            when {
                progress != null || (welcome.busy && read == null) -> Reading(progress)
                read != null -> WhatWasRead(read, welcome.found.map { it.suggestion.name })
                else -> HCard {
                    IconBadge(Lucide.History, Hisab.colors.palette("blue"))
                    Gap(12)
                    Text("Begin with the last ${SmsReading.RECENT_DAYS} days?", style = Hisab.type.section, color = Hisab.colors.text, modifier = Modifier.semantics { heading() })
                    Gap(4)
                    Text(
                        "Hisab looks through the bank and wallet messages already on this phone, finds the accounts they are about, and fills in what happened.",
                        style = Hisab.type.body, color = Hisab.colors.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = Hisab.colors.textTertiary, modifier = Modifier.onFirstLine(Hisab.type.body, 18.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = Hisab.type.body, color = Hisab.colors.textSecondary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Reading(progress: SmsReading.Progress?) {
    HCard {
        // Said aloud once: the count under it changes all the time.
        Text("Reading your messages", style = Hisab.type.section, color = Hisab.colors.text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Gap(12)
        HowFar(progress, if (progress == null) "Looking through the last ${SmsReading.RECENT_DAYS} days." else "${progress.done} of ${Words.count(progress.total, "message")}")
    }
}

/** How far a reading of messages is: a bar, and `text` under it. */
@Composable
internal fun HowFar(progress: SmsReading.Progress?, text: String) {
    Meter(progress?.takeIf { it.total > 0 }?.let { it.done.toFloat() / it.total } ?: 0f, Hisab.colors.accent)
    Gap(8)
    Text(text, style = Hisab.type.small, color = Hisab.colors.textTertiary)
}

@Composable
private fun WhatWasRead(messages: Int, accounts: List<String>) {
    val c = Hisab.colors
    HCard {
        IconBadge(if (messages > 0) Lucide.CircleCheck else Lucide.Inbox, c.palette(if (messages > 0) "green" else "slate"))
        Gap(12)
        Text(if (messages > 0) "Read ${Words.count(messages, "message")}" else "No bank or wallet messages", style = Hisab.type.section, color = c.text, modifier = Modifier.semantics { heading() })
        Gap(4)
        Text(
            when {
                messages == 0 -> "There were none in the last ${SmsReading.RECENT_DAYS} days. New ones are read as they arrive."
                accounts.isEmpty() -> "They are looked at again once your accounts are here."
                else -> "They are about ${inWords(accounts)}. In a moment you say which of these are yours."
            },
            style = Hisab.type.body, color = c.textSecondary,
        )
    }
}

/** A message becoming a transaction, drawn: first the one, then the other under it. */
@Composable
private fun Example() {
    val c = Hisab.colors
    val arrives = remember { Animatable(0f) }
    LaunchedEffect(Unit) { arrives.animateTo(1f, tween(420, delayMillis = 450)) }
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "An example. bKash texts: payment of 1,250 taka to Chaldal, balance 8,430 taka. Hisab records Chaldal, Food, minus 1,250 taka from bKash, and that bKash now holds 8,430 taka."
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(c.surfaceSunken), contentAlignment = Alignment.Center) {
                Icon(Lucide.MessageSquareText, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.widthIn(max = 330.dp).clip(RoundedCornerShape(5.dp, 18.dp, 18.dp, 18.dp)).background(c.surfaceMuted).padding(horizontal = 14.dp, vertical = 11.dp)) {
                Text("bKash", style = Hisab.type.label, color = c.textTertiary)
                Text(EXAMPLE_SMS, style = Hisab.type.body, color = c.text)
            }
        }
        Box(Modifier.padding(vertical = 10.dp).size(28.dp).clip(CircleShape).border(1.dp, c.border, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Lucide.ArrowDown, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(15.dp))
        }
        Column(
            Modifier
                .graphicsLayer {
                    alpha = arrives.value
                    translationY = (1 - arrives.value) * -14.dp.toPx()
                }
                .fillMaxWidth()
                .clip(Hisab.card)
                .background(c.surface)
                .border(1.dp, c.borderStrong, Hisab.card),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Lucide.Utensils, c.palette("orange"))
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text("Chaldal", style = Hisab.type.bodyStrong, color = c.text)
                    Text("Food · bKash", style = Hisab.type.small, color = c.textTertiary)
                }
                Text("−৳1,250", style = Hisab.type.amount, color = c.text, maxLines = 1, softWrap = false)
            }
            Hairline(inset = 16.dp)
            Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("bKash now holds", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.weight(1f))
                Text("৳8,430", style = Hisab.type.smallAmount, color = c.text, maxLines = 1, softWrap = false)
            }
        }
    }
}
