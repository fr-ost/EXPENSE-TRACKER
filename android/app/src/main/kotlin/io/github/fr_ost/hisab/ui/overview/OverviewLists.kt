package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.EntryRow
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Tab
import io.github.fr_ost.hisab.ui.budgets.BudgetSummary
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kind
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.theme.Hisab

// The lower half of the overview: budgets, the latest transactions, accounts.

/** How the month's budgets stand, or one line that offers to set them. */
@Composable
internal fun BudgetsCard(figures: OverviewFigures, modifier: Modifier = Modifier) {
    val book = LocalBook.current
    val nav = LocalNav.current
    val open = { nav.open(Screen.Budgets(figures.month)) }
    HCard(modifier) {
        if (book.live.budgets.none { it.amount > 0 }) {
            CardTitle("Budgets", "A monthly limit for what you spend on yourself and on your family, with a calm word at 80% and at 100%.")
            HButton("Set budgets", { nav.open(Screen.Budgets()) }, Modifier.padding(top = 8.dp), kind = ButtonKind.SECONDARY, icon = Lucide.Gauge, compact = true)
            return@HCard
        }
        val time = if (figures.month == book.month) "this month" else Words.month(figures.month)
        if (figures.budgets.none { it.budget != null }) {
            CardTitle("Budgets", "None applies in $time.", action = { TitleLink("All budgets", open) })
            return@HCard
        }
        CardTitle("Budgets", "Personal and Family, $time", action = { TitleLink("All budgets", open) })
        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            figures.budgets.forEach { BudgetSummary(it, open) }
        }
    }
}

/** The newest transactions up to today, whichever month is shown. */
@Composable
internal fun RecentCard(figures: OverviewFigures, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    ListCard(modifier) {
        CardTitle("Recent transactions", modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 4.dp), action = { TitleLink("View all") { nav.select(Tab.ACTIVITY) } })
        figures.recent.forEach { EntryRow(it, showDate = true) }
    }
}

/** Every account in use with what it holds, in its own currency. */
@Composable
internal fun AccountsCard(modifier: Modifier = Modifier) {
    val book = LocalBook.current
    val nav = LocalNav.current
    ListCard(modifier) {
        CardTitle("Accounts", modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 4.dp), action = { TitleLink("All accounts") { nav.select(Tab.ACCOUNTS) } })
        if (book.activeAccounts.isEmpty()) {
            EmptyState(Lucide.Wallet, "No account in use", "All your accounts are inactive. What they hold still counts in the total.")
        }
        book.activeAccounts.forEach { AccountLine(it) { nav.open(Screen.Account(it.id)) } }
    }
}

@Composable
private fun AccountLine(account: Account, onClick: () -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val balance = book.summary(account.id)?.balance ?: 0L
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountBadge(account)
        Spacer(Modifier.width(13.dp))
        WordsAndAmount(
            Modifier.weight(1f),
            words = {
                Column {
                    Text(account.name, style = Hisab.type.bodyStrong, color = c.text)
                    account.kind?.let { Text(it, style = Hisab.type.small, color = c.textTertiary) }
                }
            },
            amount = { FitText(book.money(balance, account.currency), Hisab.type.amount, color = c.balance(balance)) },
        )
    }
}
