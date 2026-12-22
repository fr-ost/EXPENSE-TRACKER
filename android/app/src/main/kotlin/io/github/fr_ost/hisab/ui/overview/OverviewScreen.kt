package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.MonthSwitcher
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.Tab
import io.github.fr_ost.hisab.ui.TotalBalance
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.welcome.ExampleCard
import io.github.fr_ost.hisab.ui.welcome.isExample

/**
 * The first page: what needs attention, everything the person holds, and one
 * month at a glance — what came in, where it went, and how that compares
 * (the website's dashboard).
 */
@Composable
fun OverviewScreen() {
    val book = LocalBook.current
    if (book.accounts.isEmpty()) {
        FirstSteps()
        return
    }
    // Null while it is this month, so it moves on with the calendar.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val month = chosen?.takeIf { it < book.month } ?: book.month
    Worked("Overview", book, month, fit = { it.month == month }, work = { OverviewFigures.of(book, month) }) { figures ->
        OneMonth(figures, month) { chosen = it.takeIf { m -> m != book.month } }
    }
}

/** `month`: the one that is chosen; its figures follow a moment later. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OneMonth(figures: OverviewFigures, month: String, onChoose: (String) -> Unit) {
    val book = LocalBook.current
    val nav = LocalNav.current
    val attention = rememberAttention(figures.changedAt)
    Page(
        "Overview",
        header = { Greeting() },
        lead = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                MonthSwitcher(month, onChoose)
                if (month != book.month) TextLink("This month", { onChoose(book.month) })
            }
        },
    ) {
        if (book.isExample) item("example") { ExampleCard() }
        if (attention.items.isNotEmpty()) item("attention") { AttentionCard(attention, Modifier.animateItem()) }
        item("total") { TotalBalance(Modifier.padding(vertical = 8.dp), month) { nav.select(Tab.ACCOUNTS) } }
        if (figures.first == null) {
            item("first") { FirstTransaction() }
        } else {
            item("month") { MonthCard(figures) }
            if (figures.series.any { it.income != 0L || it.expenses != 0L }) item("cashflow") { CashFlowCard(figures) }
            if (figures.count > 0) item("breakdown") { BreakdownCard(figures) }
            if (!figures.pace.isEmpty) item("pace") { PaceCard(figures) }
        }
        item("budgets") { BudgetsCard(figures) }
        if (figures.recent.isNotEmpty()) item("recent") { RecentCard(figures) }
        item("accounts") { AccountsCard() }
    }
}

/** Accounts, but nothing recorded in them yet. */
@Composable
private fun FirstTransaction() {
    val nav = LocalNav.current
    HCard {
        EmptyState(
            Lucide.Receipt, "No transactions yet", "Add what you spend, earn and move, including older ones. What came in and where it went shows here.",
            action = { HButton("Add transaction", { nav.open(Sheet.NewEntry()) }, icon = Lucide.Plus, compact = true) },
        )
    }
}
