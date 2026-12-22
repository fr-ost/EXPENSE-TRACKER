package io.github.fr_ost.hisab.ui.budgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.BudgetLine
import io.github.fr_ost.hisab.core.CategoryTotal
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.LeftOutNote
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.MonthSwitcher
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.kit.outset
import io.github.fr_ost.hisab.ui.overview.ENDS_IN_LINK
import io.github.fr_ost.hisab.ui.overview.EndLink
import io.github.fr_ost.hisab.ui.overview.Worked
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab

/** How far ahead a budget can be planned. */
private const val MONTHS_AHEAD = 12L

/**
 * Two budgets: what you spend on yourself and what you spend on your family.
 * Every expense counts towards the one it was marked for, whatever its
 * category or currency. Months to come can be looked at too, to plan them.
 */
@Composable
fun BudgetsScreen(month: String?) {
    val book = LocalBook.current
    val latest = Dates.shiftMonth(book.month, MONTHS_AHEAD)
    // Null while it is this month, so it moves on with the calendar.
    var chosen by rememberSaveable { mutableStateOf(month?.takeIf { it != book.month && Dates.isValid(Dates.monthStart(it)) }) }
    val shown = Dates.min(chosen ?: book.month, latest)
    Worked("Budgets", book, shown, fit = { it.month == shown }, work = { BudgetFigures.of(book, shown) }) { figures ->
        Page(
            "Budgets",
            "A monthly limit for Personal and for Family spending.",
            lead = { MonthSwitcher(shown, { chosen = it.takeIf { m -> m != book.month } }, latest = latest) },
        ) {
            figures.together?.let { both -> item("together") { TogetherCard(both, figures) } }
            figures.lines.forEach { line -> item(line.scope.name) { BudgetCard(line, figures) } }
            if (figures.uncounted.isNotEmpty()) item("uncounted") { LeftOutNote(figures.uncounted, where = "in these budgets", which = " spent in ${Words.month(figures.month)}") }
            item("rules") {
                Text(
                    "Whatever you mark as spent for Personal or Family counts towards that budget: any category, any account, other currencies at your rates, and transfers you count as expenses. A budget applies from the month you set it until you change it.",
                    style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/** The two limits as one: what the month may cost in all. */
@Composable
private fun TogetherCard(both: Standing, figures: BudgetFigures) {
    HCard {
        CardTitle("Both together")
        Spent(both.spent, both.budget)
        Gap(10)
        BudgetMeter(both)
        Gap(8)
        BudgetWords(both)
        Allowance(both, figures.daysLeft)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BudgetCard(line: BudgetLine, figures: BudgetFigures) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val name = Words.scope(line.scope)
    val month = figures.month
    val standing = line.standing
    val spending = EntryFilter(kind = EntryKind.SPENDING, scope = line.scope).inMonth(month)
    val edit = { nav.open(Sheet.EditBudget(line.scope, month)) }
    HCard(padding = if (line.categories.isEmpty()) PaddingValues(18.dp) else ENDS_IN_LINK) {
        // With large letters the button goes on a line of its own.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                ColorDot(scopeColor(line.scope), size = 10.dp)
                Spacer(Modifier.width(9.dp))
                Text(name, style = Hisab.type.section, color = c.text, modifier = Modifier.semantics { heading() })
            }
            if (standing != null) HButton("Edit", edit, kind = ButtonKind.SOFT, icon = Lucide.Pencil, compact = true) else HButton("Set a budget", edit, icon = Lucide.Plus, compact = true)
        }
        Spent(line.spent, line.budget)
        if (standing != null) {
            Gap(10)
            BudgetMeter(standing)
            Gap(8)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BudgetWords(standing, Modifier.alignByBaseline().padding(end = 12.dp))
                line.since?.let { Text(if (it == month) "Set this month" else "Since ${Words.monthShort(it)}", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.alignByBaseline()) }
            }
            Allowance(standing, figures.daysLeft)
        } else {
            Text("Spent in ${Words.month(month)} · no budget yet", style = Hisab.type.small, color = c.textTertiary)
            Text(
                "A budget is the most you want to spend on ${line.scope.whom} in a month.",
                style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 8.dp),
            )
        }
        Gap(14)
        Hairline()
        if (line.categories.isEmpty()) {
            val nothing = when {
                month == book.month -> "Nothing spent on ${line.scope.whom} yet this month."
                month < book.month -> "Nothing was spent on ${line.scope.whom} in ${Words.month(month)}."
                else -> "${Words.month(month)} is still to come."
            }
            Text(nothing, style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 14.dp))
            return@HCard
        }
        Gap(6)
        line.categories.take(5).forEach { part -> CategoryLine(part) { nav.open(Screen.Activity(spending.copy(categoryId = part.category.id))) } }
        EndLink("View ${name.lowercase()} spending") { nav.open(Screen.Activity(spending)) }
    }
}

/** "৳5,879 / ৳18,000": what was spent, large, and the limit beside it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Spent(spent: Long, budget: Long?) {
    val c = Hisab.colors
    val book = LocalBook.current
    FlowRow(Modifier.padding(top = 4.dp).spentOf(spent, budget), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        FitText(book.money(spent), Hisab.type.title, Modifier.alignByBaseline())
        if (budget != null) FitText("/ ${book.money(budget)}", Hisab.type.section, Modifier.alignByBaseline(), color = c.textTertiary)
    }
}

/** "৳1,212 a day for 10 days": what is left, spread over the days that are left. */
@Composable
private fun Allowance(standing: Standing, days: Int) {
    if (days < 2 || standing.left <= 0) return
    Text("${LocalBook.current.money(perDay(standing.left, days))} a day for $days days", style = Hisab.type.small, color = Hisab.colors.textTertiary)
}

@Composable
private fun CategoryLine(part: CategoryTotal, onClick: () -> Unit) {
    val c = Hisab.colors
    Row(
        Modifier.fillMaxWidth().outset(8.dp).clip(Hisab.control).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(part.category, size = 32.dp)
        Spacer(Modifier.width(12.dp))
        WordsAndAmount(
            Modifier.weight(1f),
            words = { Text(part.category.name, style = Hisab.type.body, color = c.text) },
            amount = { Text(LocalBook.current.money(part.total), style = Hisab.type.amount, color = c.textSecondary, maxLines = 1, softWrap = false) },
        )
    }
}
