package io.github.fr_ost.hisab.ui.categories

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.CATEGORY_ORDER
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.ScopeMark
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.accounts.Fold
import io.github.fr_ost.hisab.ui.accounts.MoveCard
import io.github.fr_ost.hisab.ui.accounts.moved
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.BarAction
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.linesFor
import io.github.fr_ost.hisab.ui.theme.Hisab

/** What money is spent on and where it comes from: every category, in the person's own order. */
@Composable
fun CategoriesScreen() {
    val book = LocalBook.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    var kind by rememberSaveable { mutableStateOf(CategoryKind.EXPENSE) }
    var ordering by rememberSaveable { mutableStateOf(false) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val used = remember(book) { book.live.transactions.groupingBy { it.categoryId }.eachCount() }
    val all = book.categories.filter { it.kind == kind }
    val shown = all.filterNot { it.isArchived }
    val archived = all.filter { it.isArchived }

    Page(
        "Categories",
        actions = { BarAction("New category", { nav.open(Sheet.NewCategory(kind)) }) },
    ) {
        item(key = "kind") {
            Segmented(listOf(CategoryKind.EXPENSE, CategoryKind.INCOME), kind, { if (it == CategoryKind.EXPENSE) "Expenses" else "Income" }, { kind = it; ordering = false })
        }
        if (shown.isEmpty()) {
            item(key = "none") {
                EmptyState(
                    Lucide.Tag,
                    if (kind == CategoryKind.EXPENSE) "No expense categories" else "No income categories",
                    if (kind == CategoryKind.EXPENSE) "They say what money was spent on: food, rent, transport." else "They say where money came from: a salary, a business, a gift.",
                    action = { HButton("New category", { nav.open(Sheet.NewCategory(kind)) }, icon = Lucide.Plus) },
                )
            }
        } else {
            item(key = "shown") {
                Column {
                    GroupTitle(
                        if (ordering) "Move them into your order" else Words.count(shown.size, "category", "categories"),
                        trailing = if (shown.size > 1) ({ TextLink(if (ordering) "Done" else "Reorder", { ordering = !ordering }) }) else null,
                    )
                    if (shown.size == 1) Spacer(Modifier.size(8.dp))
                    if (ordering && shown.size > 1) {
                        MoveCard(
                            shown, { it.id }, { it.name }, { CategoryBadge(it) },
                            onMove = { category, by -> changes.make(null, undo = false, tell = true) { movedCategory(it, category.id, by) } },
                        )
                    } else {
                        CategoriesCard(shown, used)
                    }
                }
            }
        }
        if (archived.isNotEmpty()) {
            item(key = "archived") {
                Column {
                    Fold("Archived (${archived.size})", showArchived) { showArchived = !showArchived }
                    AnimatedVisibility(showArchived) { CategoriesCard(archived, used) }
                }
            }
        }
    }
}

/** A category one place up (-1) or down (1) among those of its kind in use. */
internal fun movedCategory(data: LedgerData, id: String, by: Int): List<Synced> {
    val categories = data.live().categories
    val kind = categories.firstOrNull { it.id == id }?.kind
    return moved(categories.filter { it.kind == kind && !it.isArchived }.sortedWith(CATEGORY_ORDER), id, by, { it.id }, { it.sortOrder }, { category, place -> category.copy(sortOrder = place) })
}

@Composable
private fun CategoriesCard(categories: List<Category>, used: Map<String?, Int>) {
    val nav = LocalNav.current
    ListCard { categories.forEach { category -> key(category.id) { CategoryRow(category, used[category.id] ?: 0) { nav.open(Sheet.EditCategory(category.id)) } } } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryRow(category: Category, uses: Int, onClick: () -> Unit) {
    val c = Hisab.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(category, Modifier.alpha(if (category.isArchived) 0.55f else 1f))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(category.name, style = Hisab.type.bodyStrong, color = if (category.isArchived) c.textSecondary else c.text, maxLines = linesFor(4), overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                category.defaultScope?.let { ScopeMark(it) }
                Text(if (uses == 0) "Not used yet" else Words.count(uses, "transaction"), style = Hisab.type.small, color = c.textTertiary)
            }
        }
        Spacer(Modifier.width(12.dp))
        Icon(Lucide.ChevronRight, contentDescription = null, tint = c.textQuaternary, modifier = Modifier.size(18.dp))
    }
}
