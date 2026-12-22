package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HRow
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.theme.Hisab

private val STEPS = listOf(
    Triple(Lucide.Wallet, "Add your accounts", "Cash, bank, bKash, Nagad, cards: each with the balance it held on a date you choose."),
    Triple(Lucide.ListPlus, "Record transactions", "Income, expenses and transfers. Back-fill older months and years whenever you like."),
    Triple(Lucide.Gauge, "Set budgets", "A monthly limit for Personal and for Family spending, with calm warnings at 80% and 100%."),
)

/** The overview before there is any account: what Hisab is, the three steps to get going, and other ways to begin. */
@Composable
internal fun FirstSteps() {
    val c = Hisab.colors
    val nav = LocalNav.current
    val book = LocalBook.current
    // Records that can't be read may be why there is no account.
    val attention = rememberAttention(remember(book) { book.all.latestStamp() })
    Page("Overview", header = { Greeting() }) {
        if (attention.items.isNotEmpty()) item("attention") { AttentionCard(attention) }
        item("welcome") {
            Text(
                "Welcome to Hisab, your private ledger. Balances are always calculated from your transactions, so they stay right, even when you add ones from months ago.",
                style = Hisab.type.body, color = c.textSecondary,
            )
        }
        item("steps") {
            HCard {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    STEPS.forEachIndexed { i, (icon, title, text) ->
                        Row {
                            IconBadge(icon, c.textSecondary, size = 38.dp)
                            Spacer(Modifier.width(13.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${i + 1}. $title", style = Hisab.type.bodyStrong, color = c.text)
                                Text(text, style = Hisab.type.small, color = c.textTertiary)
                            }
                        }
                    }
                }
            }
        }
        item("add") { HButton("Add your first account", { nav.open(Sheet.NewAccount()) }, Modifier.fillMaxWidth(), icon = Lucide.Plus) }
        item("others") {
            Column {
                GroupTitle("Other ways to begin", Modifier.padding(top = 10.dp, bottom = 8.dp))
                ListCard {
                    OtherWay("From a bank or bKash SMS", "Hisab reads it and fills in the account", Lucide.MessageSquareText) { nav.open(Screen.Sms) }
                    OtherWay("From a backup", "Bring back what you had in Hisab before", Lucide.RotateCcw) { nav.open(Screen.Backup) }
                }
            }
        }
    }
}

@Composable
private fun OtherWay(title: String, text: String, icon: ImageVector, onClick: () -> Unit) {
    val c = Hisab.colors
    HRow(
        title,
        subtitle = text,
        subtitleLines = 3,
        leading = { IconBadge(icon, c.textSecondary, size = 38.dp) },
        trailing = { Icon(Lucide.ChevronRight, contentDescription = null, tint = c.textQuaternary, modifier = Modifier.size(18.dp)) },
        onClick = onClick,
    )
}
