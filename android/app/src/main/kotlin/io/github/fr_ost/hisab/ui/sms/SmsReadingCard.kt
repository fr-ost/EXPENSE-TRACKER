package io.github.fr_ost.hisab.ui.sms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.Access
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.Meter
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title

/** Reading the phone's messages by itself: off, on, or stopped because Android took the permission back; and what came of it lately. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmsReadingCard(access: SmsAccess, notifications: Access, lastAdded: Transaction?, addedLately: Int, onHelp: () -> Unit, onSenders: () -> Unit) {
    val c = Hisab.colors
    val app = LocalApp.current
    val progress by SmsReading.progress.collectAsStateWithLifecycle()
    val ignored by app.preferences.ignoredSenders.flow.collectAsStateWithLifecycle()
    HCard(padding = PaddingValues(start = 18.dp, end = 18.dp, top = if (access.on) 10.dp else 18.dp, bottom = 8.dp)) {
        when {
            access.on -> {
                ToggleRow("Automatic reading", true, { access.turnOff() }, subtitle = "On · bank and wallet SMS are added as they arrive", icon = Lucide.MessageSquareText)
                Hairline(Modifier.padding(top = 6.dp))
                LastAdded(lastAdded, addedLately)
                if (!notifications.allowed) {
                    Note("Notifications are off, so Hisab can't tell you what it adds or what needs a look.", icon = Lucide.BellOff, modifier = Modifier.padding(vertical = 4.dp)) {
                        HButton("Turn on notifications", { notifications.ask() }, kind = ButtonKind.SECONDARY, compact = true)
                    }
                }
            }
            access.lost -> {
                CardTitle("Automatic reading has stopped")
                Gap(10)
                Note("Android took back the permission to read SMS, so nothing is added by itself any more.", NoteTone.WARNING, Lucide.TriangleAlert)
                Gap(8)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HButton("Allow it again", { access.turnOn() }, compact = true)
                    HButton("Turn it off", { access.turnOff() }, kind = ButtonKind.GHOST, compact = true)
                }
            }
            else -> {
                Row(verticalAlignment = Alignment.Top) {
                    IconBadge(Lucide.MessageSquareText, c.accent)
                    Spacer(Modifier.width(13.dp))
                    CardTitle("Read bank SMS automatically", "Each payment, cash out and salary is added as its message arrives, with the fee and the new balance. Everything stays on this phone.", Modifier.weight(1f))
                }
                Gap(12)
                HButton("Turn on automatic reading", { access.turnOn() }, Modifier.fillMaxWidth())
            }
        }
        val reading = progress
        if (reading != null) RecentProgress(reading)
        // A link has room around its words; they line up with the rest of the card.
        FlowRow(Modifier.offset(x = (-4).dp), horizontalArrangement = Arrangement.spacedBy(14.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (reading == null) TextLink("Read the last ${SmsReading.RECENT_DAYS} days", { access.readRecent() })
            TextLink("How it works", onHelp)
            if (ignored.isNotEmpty()) TextLink("${Words.count(ignored.size, "sender")} ignored", onSenders)
        }
    }
}

/** How far the reading of the last 30 days is. */
@Composable
private fun ColumnScope.RecentProgress(progress: SmsReading.Progress) {
    val words = if (progress.total == 0) "Looking for messages…" else "Reading ${progress.done} of ${progress.total}"
    Gap(10)
    Text(words, style = Hisab.type.small, color = Hisab.colors.textSecondary, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    Gap(6)
    Meter(if (progress.total == 0) 0f else progress.done.toFloat() / progress.total, Hisab.colors.accent)
    Gap(6)
}

/** The last transaction that came from a message: a glance shows that reading works. It opens for a look. */
@Composable
private fun LastAdded(last: Transaction?, lately: Int) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    if (last == null) {
        Text(
            "Nothing has been added from a message yet. For those already on this phone, tap “Read the last ${SmsReading.RECENT_DAYS} days”.",
            style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(vertical = 10.dp),
        )
        return
    }
    val currency = book.account(last.accountId)?.currency ?: book.base
    WordsAndAmount(
        Modifier
            .fillMaxWidth()
            .clip(Hisab.small)
            .clickable(role = Role.Button, onClickLabel = "Open the transaction") { nav.open(Sheet.EditEntry(last.id)) }
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        words = {
            Column {
                Text("Last added: ${book.title(last)}", style = Hisab.type.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val said = listOfNotNull(Words.day(last.date, book.today), last.time?.let(Words::time), "$lately in the last 7 days".takeIf { lately > 1 })
                Text(said.joinToString(" · "), style = Hisab.type.small, color = c.textTertiary)
            }
        },
        amount = {
            val (amount, tone) = when (last.type) {
                EntryType.INCOME -> book.money(last.amount, currency, Money.Sign.ALWAYS) to c.positiveText
                EntryType.EXPENSE -> book.money(-last.amount, currency) to c.text
                else -> book.money(last.amount, currency) to c.textSecondary
            }
            Text(amount, style = Hisab.type.amount, color = tone, maxLines = 1, softWrap = false)
        },
    )
}
