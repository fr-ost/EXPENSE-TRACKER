package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.ScopeTotal
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.Meter
import io.github.fr_ost.hisab.ui.kit.StackedBar
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.kit.outset
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab

/**
 * Where the month's spending went: Personal and Family as parts of one bar,
 * then the largest categories, and the rest of them as "Others" so the
 * amounts add up. Each opens its transactions.
 */
@Composable
internal fun BreakdownCard(figures: OverviewFigures, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val spent = figures.now.expenses
    val spending = EntryFilter(kind = EntryKind.SPENDING).inMonth(figures.month)
    HCard(modifier, padding = if (spent == 0L) PaddingValues(18.dp) else ENDS_IN_LINK) {
        CardTitle("Where it went", "For whom, and on what")
        if (spent == 0L) {
            val withoutRate = figures.uncountedSpending
            EmptyState(
                Lucide.Receipt,
                if (figures.month == book.month) "No spending yet" else "No spending in ${Words.month(figures.month)}",
                when {
                    withoutRate.isNotEmpty() -> "What was spent is in ${withoutRate.joinToString(" and ") { it.first }}, which has no rate yet."
                    figures.month == book.month -> "Expenses you record this month will be broken down here."
                    else -> "Expenses you record for that month will be broken down here."
                },
            )
            return@HCard
        }
        val colors = figures.scopes.map { scopeColor(it.scope) }
        // The two amounts under it say the same in words.
        StackedBar(figures.scopes.mapIndexed { i, it -> colors[i] to it.total }, Modifier.padding(top = 16.dp, bottom = 8.dp).clearAndSetSemantics {}, height = 10.dp)
        val scopes: @Composable (Modifier) -> Unit = { size ->
            figures.scopes.forEachIndexed { i, it -> ScopePart(it, colors[i], share(it.total, spent), size) { nav.open(Screen.Activity(spending.copy(scope = it.scope))) } }
        }
        if (twoColumnsFit()) Row(Modifier.fillMaxWidth().outset(8.dp)) { scopes(Modifier.weight(1f)) } else Column(Modifier.fillMaxWidth().outset(8.dp)) { scopes(Modifier.fillMaxWidth()) }
        Gap(8)
        Hairline()
        Gap(6)
        figures.categories.forEach {
            Part(it.category.name, null, it.total, spent, c.palette(it.category.color), share(it.total, spent), badge = { CategoryBadge(it.category, size = 34.dp) }) {
                nav.open(Screen.Activity(spending.copy(categoryId = it.category.id)))
            }
        }
        figures.others?.let { others ->
            Part(
                if (others.categories > 0) "Others" else "Without a category",
                if (others.categories > 0) Words.count(others.categories, "category", "categories") else null,
                others.total, spent, c.textQuaternary, share(others.total, spent),
                badge = { IconBadge(Lucide.Ellipsis, c.textTertiary, size = 34.dp) },
            ) { nav.open(Screen.Reports(figures.month)) }
        }
        EndLink("Full breakdown") { nav.open(Screen.Reports(figures.month)) }
    }
}

/** Personal or Family, under the bar. */
@Composable
private fun ScopePart(part: ScopeTotal, color: Color, percent: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Hisab.colors
    Column(modifier.clip(Hisab.control).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(color)
            Spacer(Modifier.width(6.dp))
            Text("${Words.scope(part.scope)} · $percent", style = Hisab.type.small, color = c.textTertiary)
        }
        FitText(LocalBook.current.money(part.total), Hisab.type.amount, color = c.text)
    }
}

/** One part of the spending: its name and amount over a bar as long as its share. */
@Composable
private fun Part(name: String, note: String?, total: Long, whole: Long, color: Color, percent: String, badge: @Composable () -> Unit, onClick: () -> Unit) {
    val c = Hisab.colors
    Row(
        Modifier.fillMaxWidth().outset(8.dp).clip(Hisab.control).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        badge()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            WordsAndAmount(
                words = {
                    Text(
                        buildAnnotatedString {
                            append(name)
                            if (note != null) withStyle(SpanStyle(color = c.textTertiary, fontWeight = FontWeight.Normal)) { append(" (${note.unbroken()})") }
                        },
                        style = Hisab.type.bodyStrong, color = c.text,
                    )
                },
                amount = { Text(LocalBook.current.money(total), style = Hisab.type.amount, color = c.text, maxLines = 1, softWrap = false) },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Meter(total.toFloat() / whole, color, Modifier.weight(1f).clearAndSetSemantics {}, height = 4.dp)
                Text(percent, style = Hisab.type.small, color = c.textTertiary, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp).widthIn(min = with(LocalDensity.current) { 32.sp.toDp() }))
            }
        }
    }
}
