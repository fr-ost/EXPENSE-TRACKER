package io.github.fr_ost.hisab.ui.welcome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.FigureLine
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.time.Instant

/** What a backup file holds, before it is restored; or why it can't be. */
@Composable
internal fun RestoreSheet(read: Backup.Read, busy: Boolean, onRestore: (Backup.Read.Ok) -> Unit, onAnother: () -> Unit, onClose: () -> Unit) {
    when (read) {
        is Backup.Read.Bad -> ConfirmDialog(
            title = "This file can't be restored",
            text = read.message,
            confirm = "Choose another file",
            cancel = "Close",
            danger = false,
            icon = Lucide.CircleAlert,
            onConfirm = { onClose(); onAnother() },
            onDismiss = onClose,
        )
        is Backup.Read.Ok -> HSheet(
            "Restore this backup?",
            onClose,
            subtitle = whenMade(read.exportedAt)?.let { "Made $it" },
            footer = { HButton("Restore", { onRestore(read) }, Modifier.weight(1f), busy = busy) },
        ) {
            val format = read.data.settings.numberFormat
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((what, count) in figures(read.summary)) FigureLine(what, Money.grouped(count.toString(), format))
            }
            if (read.differences.isNotEmpty()) {
                Gap(16)
                Note(differences(read, format), NoteTone.WARNING, Lucide.TriangleAlert)
            }
            Gap(16)
            // Someone who came back to hello from further on.
            val replaced = if (LocalBook.current.accounts.isEmpty()) "" else " What you have added here so far is replaced."
            Text("Hisab then shows all of it as it was in the backup, and goes on from there.$replaced", style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun figures(summary: Backup.Summary): List<Pair<String, Int>> = listOf(
    "Accounts" to summary.accounts,
    "Transactions" to summary.transactions,
    "Balance updates" to summary.balanceUpdates,
    "Categories" to summary.categories,
    "Budgets" to summary.budgets,
    "Recurring" to summary.recurring,
    "Exchange rates" to summary.exchangeRates,
).filter { it.second > 0 }

private fun differences(read: Backup.Read.Ok, format: NumberFormat): String = "These balances come out differently than they are written in the backup:\n" + read.differences.joinToString("\n") {
    "${it.account}: now ${Money.format(it.restored, it.currency, format)}, was ${Money.format(it.inBackup, it.currency, format)}"
}

/** When a backup was made, where the person is; null when it doesn't say. */
internal fun whenMade(exportedAt: String): String? = runCatching { moment(Instant.parse(exportedAt).toEpochMilli()) }.getOrNull()

/** "12 Nov 2026, 3:04 pm". */
internal fun moment(at: Long): String = Dates.local(at).let { (date, time) -> "${Words.medium(date)}, ${Words.time(time)}" }
