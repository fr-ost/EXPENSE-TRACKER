package io.github.fr_ost.hisab.ui.budgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.BudgetLine
import io.github.fr_ost.hisab.core.BudgetStatus
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.Meter
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab

/** The part of a budget that is used: blue, amber from 80%, red once it is over, on a light step of the same colour. The words beside it say the same aloud. */
@Composable
internal fun BudgetMeter(standing: Standing, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val c = Hisab.colors
    val fill = when (standing.status) {
        BudgetStatus.OVER -> c.negative
        BudgetStatus.WARNING, BudgetStatus.REACHED -> c.warning
        else -> c.accent
    }
    Meter(standing.fraction, fill, modifier.clearAndSetSemantics {}, height, track = fill.copy(alpha = if (c.isDark) 0.22f else 0.14f))
}

/** "৳5,879 / ৳18,000" for the eye is "৳5,879 of ৳18,000" for the ear. */
@Composable
internal fun Modifier.spentOf(spent: Long, budget: Long?): Modifier {
    val book = LocalBook.current
    return if (budget == null) this else clearAndSetSemantics { contentDescription = "${book.money(spent)} of ${book.money(budget)}" }
}

/** The same in words: "33% used · ৳12,121 left", with a mark once it needs a look. */
@Composable
internal fun BudgetWords(standing: Standing, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val book = LocalBook.current
    val status = standing.status
    val tone = when (status) {
        BudgetStatus.OVER -> c.negativeText
        BudgetStatus.WARNING, BudgetStatus.REACHED -> c.warningText
        else -> c.textTertiary
    }
    val words = when (status) {
        BudgetStatus.OVER -> "Over by ${book.money(-standing.left)}"
        BudgetStatus.REACHED -> "Budget reached"
        else -> "${standing.used}% used · ${book.money(standing.left)} left"
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (status != BudgetStatus.OK) {
            Icon(if (status == BudgetStatus.OVER) Lucide.TriangleAlert else Lucide.CircleAlert, contentDescription = null, tint = tone, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(words, style = if (status == BudgetStatus.OK) Hisab.type.small else Hisab.type.smallStrong, color = tone)
    }
}

/** One budget in short, for the overview: what was spent of it, the meter and the words. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BudgetSummary(line: BudgetLine, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val book = LocalBook.current
    val name = Words.scope(line.scope)
    val standing = line.standing
    Column(modifier.fillMaxWidth().clip(Hisab.small).clickable(role = Role.Button, onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WordsAndAmount(
            words = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDot(scopeColor(line.scope))
                    Spacer(Modifier.width(8.dp))
                    Text(name, style = Hisab.type.bodyStrong, color = c.text)
                }
            },
            amount = {
                FlowRow(Modifier.spentOf(line.spent, line.budget), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(book.money(line.spent), style = Hisab.type.amount, color = c.text, maxLines = 1, softWrap = false)
                    line.budget?.let { Text("/ ${book.money(it)}", style = Hisab.type.amount, color = c.textTertiary, maxLines = 1, softWrap = false) }
                }
            },
        )
        if (standing == null) {
            Text("No budget set", style = Hisab.type.small, color = c.textTertiary)
        } else {
            BudgetMeter(standing, Modifier.padding(top = 1.dp), height = 5.dp)
            BudgetWords(standing)
        }
    }
}
