package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.BalanceUpdate
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.theme.Hisab

/** How many balance updates the account's page itself lists. */
private const val FEW = 3

/** What was checked by hand or reported by an SMS, newest first, and what each one corrected. */
@Composable
internal fun UpdatesCard(account: Account, updates: List<BalanceUpdate>) {
    val nav = LocalNav.current
    var all by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    HCard(padding = PaddingValues(top = 18.dp, bottom = 8.dp)) {
        CardTitle(
            "Balance updates",
            "What you checked or an SMS reported. Each replaces the balance from its moment on.",
            Modifier.padding(start = 18.dp, end = 12.dp, bottom = 6.dp),
            action = { TextLink("Update", { nav.open(Sheet.UpdateBalance(account.id)) }, Modifier.offset(y = (-12).dp)) },
        )
        updates.take(FEW).forEach { update -> key(update.checkpoint.id) { UpdateRow(update, account.currency) { removing = update.checkpoint.id } } }
        if (updates.size > FEW) TextLink("View all ${updates.size}", { all = true }, Modifier.padding(start = 14.dp))
    }
    if (all) UpdatesSheet(account, updates, { removing = it }) { all = false }
    removing?.let { id -> RemoveUpdate(account, updates, id) { removing = null } }
}

@Composable
private fun UpdatesSheet(account: Account, updates: List<BalanceUpdate>, onRemove: (String) -> Unit, onClose: () -> Unit) {
    HSheet("Balance updates", onClose, subtitle = account.name, scrolls = false) {
        LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)) {
            itemsIndexed(updates, key = { _, update -> update.checkpoint.id }) { _, update -> UpdateRow(update, account.currency) { onRemove(update.checkpoint.id) } }
        }
    }
}

/** "Yesterday · 2:05 pm", "28 Nov · 9:10 pm": when the balance was seen. Where that is too long for one line, the time goes on the next. */
private fun BalanceUpdate.moment(today: String): String =
    listOfNotNull(Words.day(date, today).substringAfter(", "), time?.let(Words::time)).joinToString("\u00a0· ") { it.replace(' ', '\u00a0') }

@Composable
private fun UpdateRow(update: BalanceUpdate, currency: String, onRemove: () -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val sms = update.checkpoint.source == CheckpointSource.SMS
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 18.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(if (sms) Lucide.MessageSquareText else Lucide.Scale, c.palette(if (sms) "blue" else "slate"))
        Spacer(Modifier.width(13.dp))
        WordsAndAmount(
            Modifier.weight(1f),
            words = {
                Column {
                    Text(book.money(update.checkpoint.balance, currency), style = Hisab.type.amount, color = c.balance(update.checkpoint.balance), maxLines = 1, softWrap = false)
                    Text(update.moment(book.today), style = Hisab.type.small, color = c.textTertiary)
                    (update.checkpoint.note ?: "From an SMS".takeIf { sms })?.let { Text(it, style = Hisab.type.small, color = c.textTertiary, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                }
            },
            amount = {
                when {
                    update.startingPoint -> Text("Earliest balance", style = Hisab.type.small, color = c.textTertiary)
                    update.correction == 0L -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.Check, contentDescription = null, tint = c.positiveText, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Matched", style = Hisab.type.small, color = c.positiveText)
                    }
                    else -> {
                        Text(book.money(update.correction, currency, Money.Sign.ALWAYS), style = Hisab.type.smallAmount, color = c.signed(update.correction), maxLines = 1, softWrap = false)
                        Text("was ${book.money(update.previous, currency)}", style = Hisab.type.small, color = c.textTertiary, maxLines = 1, softWrap = false)
                    }
                }
            },
        )
        HIconButton(Lucide.Trash2, "Remove the balance update of ${Words.day(update.date, book.today)}", onRemove, tint = c.textQuaternary)
    }
}

/** What taking a balance update away does to the balance now. */
internal fun Book.afterRemoving(account: Account, updates: List<BalanceUpdate>, update: BalanceUpdate): String {
    val now = summary(account.id)?.balance ?: 0L
    val last = updates.firstOrNull()?.checkpoint?.id == update.checkpoint.id && account.openingDate <= update.checkpoint.date
    return when {
        update.correction == 0L && !update.startingPoint -> "It matched what was recorded, so the balance stays ${money(now, account.currency)}."
        !last || update.startingPoint -> "A later balance is known, so the account still holds ${money(now, account.currency)} now. Until then it follows the recorded transactions again."
        else -> "The balance follows the recorded transactions again: ${money(now - update.correction, account.currency)} now instead of ${money(now, account.currency)}."
    }
}

@Composable
private fun RemoveUpdate(account: Account, updates: List<BalanceUpdate>, id: String, onDone: () -> Unit) {
    val changes = LocalChanges.current
    val book = LocalBook.current
    val update = updates.firstOrNull { it.checkpoint.id == id } ?: return
    ConfirmDialog(
        "Remove this balance update?",
        "${book.money(update.checkpoint.balance, account.currency)}${if (update.checkpoint.source == CheckpointSource.SMS) ", from an SMS" else ","} ${Words.within(update.date, book.today)}${update.time?.let { " at ${Words.time(it)}" }.orEmpty()}. ${book.afterRemoving(account, updates, update)}",
        "Remove",
        onConfirm = {
            onDone()
            changes.make("Balance update removed", tell = true) { Edits.deleteCheckpoint(it, id) }
        },
        onDismiss = onDone,
    )
}
