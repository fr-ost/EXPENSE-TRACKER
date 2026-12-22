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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.Meter
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Prose
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title

/** Reading the phone's messages by itself: off, on, or stopped because Android took the permission back; and what came of it lately. With a list to look through (`slim`) only the switch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmsReadingCard(access: SmsAccess, notifications: Access, lastAdded: Transaction?, addedLately: Int, slim: Boolean, onHelp: () -> Unit, onSenders: () -> Unit) {
    val c = Hisab.colors
    val app = LocalApp.current
    val progress by SmsReading.progress.collectAsStateWithLifecycle()
    val ignored by app.preferences.ignoredSenders.flow.collectAsStateWithLifecycle()
    val late by app.preferences.lateSms.flow.collectAsStateWithLifecycle()
    var helping by rememberSaveable { mutableStateOf(false) }
    val switch = access.on || slim && !access.lost
    HCard(padding = PaddingValues(start = 18.dp, end = 18.dp, top = if (switch) 10.dp else 18.dp, bottom = if (slim) 2.dp else 8.dp)) {
        when {
            switch -> {
                ToggleRow(
                    "Automatic reading", access.on, { if (it) access.turnOn() else access.turnOff() },
                    subtitle = when {
                        !access.on -> "Off · add bank and wallet SMS as they arrive"
                        slim && lastAdded != null -> "On · last added: ${momentOf(lastAdded, LocalBook.current.today)}"
                        else -> "On · bank and wallet SMS are added as they arrive"
                    },
                    icon = Lucide.MessageSquareText,
                )
                if (!slim) {
                    Hairline(Modifier.padding(top = 6.dp))
                    LastAdded(lastAdded, addedLately)
                }
                if (!slim && access.on && late >= SmsReading.LATE) {
                    Note("This phone stops Hisab while it isn't open: $late messages were added only when you opened it.", NoteTone.WARNING, Lucide.TriangleAlert, Modifier.padding(vertical = 4.dp)) {
                        HButton("What to do", { helping = true }, kind = ButtonKind.SECONDARY, compact = true)
                    }
                }
                if (!slim && !notifications.allowed) {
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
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
            if (slim && access.on && !notifications.allowed) TextLink("Turn on notifications", { notifications.ask() })
        }
    }
    if (helping) BackgroundHelpSheet { helping = false }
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

/** "Yesterday, 7:05 pm". */
private fun momentOf(entry: Transaction, today: String) = listOfNotNull(Words.day(entry.date, today), entry.time?.let(Words::time)).joinToString(", ")

/** The last transaction that came from a message: a glance shows that reading works. It opens for a look. */
@Composable
private fun LastAdded(last: Transaction?, lately: Int) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    if (last == null) {
        Text("Nothing has been added from a message yet.", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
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
                Text("Last added: ${book.title(last)}", style = Hisab.type.body, color = c.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                val said = listOfNotNull(momentOf(last, book.today), "$lately in the last 7 days".takeIf { lately > 1 })
                Prose(said.joinToString(" · "), Hisab.type.small, color = c.textTertiary)
            }
        },
        amount = {
            val (amount, tone) = when (last.type) {
                EntryType.INCOME -> book.money(last.amount, currency, Money.Sign.ALWAYS) to c.positiveText
                EntryType.EXPENSE -> book.money(-last.amount, currency) to c.text
                else -> book.money(last.amount, currency) to c.textSecondary
            }
            FitText(amount, Hisab.type.amount, color = tone)
        },
    )
}
