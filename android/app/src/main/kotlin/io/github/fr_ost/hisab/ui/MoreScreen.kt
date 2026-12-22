package io.github.fr_ost.hisab.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.BuildConfig
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.backup.BY_HAND
import io.github.fr_ost.hisab.ui.backup.Made
import io.github.fr_ost.hisab.ui.backup.moment
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.NavRow
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.sms.SmsAccess
import io.github.fr_ost.hisab.ui.theme.Hisab

/** Everything that isn't on a tab of its own. */
@Composable
fun MoreScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val book = LocalBook.current
    val waiting by app.repository.waiting.collectAsStateWithLifecycle()
    val readsSms by app.preferences.readsSms.flow.collectAsStateWithLifecycle()
    // Turned on, but Android can have taken the permission back.
    val sms = rememberAccess(SmsAccess.PERMISSIONS) {}
    val lock by app.lock.methods.collectAsStateWithLifecycle()
    val backup by app.backups.state.collectAsStateWithLifecycle()
    // Saved or sent once, by hand: a copy too, though nothing keeps it up to date.
    val byHand = Made.from(app.preferences.recall(BY_HAND))

    Page("More", gap = 18.dp) {
        item {
            Group("Money") {
                NavRow(
                    "Import SMS", Lucide.MessageSquareText, { nav.open(Screen.Sms) },
                    subtitle = when {
                        !readsSms -> "Paste a bank, bKash or Nagad SMS, or let Hisab read them"
                        sms.allowed -> "Bank and wallet SMS are added as they arrive"
                        else -> "Automatic reading has stopped"
                    },
                    badge = waiting.size.takeIf { it > 0 }?.let { "$it waiting" },
                )
                NavRow("Budgets", Lucide.Gauge, { nav.open(Screen.Budgets()) }, subtitle = "A monthly limit for Personal and for Family")
                NavRow("Recurring", Lucide.Repeat, { nav.open(Screen.Recurring) }, subtitle = book.live.recurring.count { it.isActive && it.nextOccurrence != null }.takeIf { it > 0 }?.let { "$it active" } ?: "Rent, bills, salary — added when they fall due")
                NavRow("Reports", Lucide.ChartColumn, { nav.open(Screen.Reports()) }, subtitle = "A month or a year in detail; PDF, Excel, CSV")
            }
        }
        item {
            Group("Your ledger") {
                NavRow("Categories", Lucide.Tag, { nav.open(Screen.Categories) }, subtitle = Words.count(book.categories.count { !it.isArchived }, "category", "categories"))
                NavRow("Exchange rates", Lucide.Coins, { nav.open(Screen.Rates) }, subtitle = "What other currencies are worth in ${book.base}")
                NavRow(
                    "Backup and restore", Lucide.HardDrive, { nav.open(Screen.Backup) },
                    subtitle = backup.place?.let { "Kept in ${it.name}" } ?: byHand?.let { "Backed up by hand: ${moment(it.at, book.today)}" } ?: "Everything is only on this phone so far",
                    badge = "Problem".takeIf { backup.problem != null }, badgeTone = NoteTone.WARNING,
                )
            }
        }
        item {
            Group("Hisab") {
                NavRow("Settings", Lucide.Settings2, { nav.open(Screen.Settings) }, subtitle = "Name, currency, numbers, looks, reminders")
                NavRow("App lock", if (lock == AppLock.Method.NONE) Lucide.LockKeyholeOpen else Lucide.LockKeyhole, { nav.open(Screen.Lock) }, subtitle = when (lock) {
                    AppLock.Method.NONE -> "Off"
                    AppLock.Method.PIN -> "Your PIN"
                    AppLock.Method.DEVICE -> "This phone's own lock"
                })
                NavRow("Privacy", Lucide.ShieldCheck, { nav.open(Screen.Privacy) }, subtitle = "What Hisab reads, and where it stays")
                NavRow("Licences", Lucide.ScrollText, { nav.open(Screen.Licences) }, subtitle = "The open-source parts Hisab is made of")
            }
        }
        item {
            Text(
                "Hisab ${BuildConfig.VERSION_NAME}\nWorks without internet. Everything stays on this phone.",
                style = Hisab.type.small, color = Hisab.colors.textTertiary, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun Group(title: String, rows: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupTitle(title)
        ListCard { rows() }
    }
}
