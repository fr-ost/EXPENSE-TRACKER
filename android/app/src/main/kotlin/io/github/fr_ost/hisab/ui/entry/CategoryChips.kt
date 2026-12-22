package io.github.fr_ost.hisab.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.CategoryPicker
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.Chip
import io.github.fr_ost.hisab.ui.kit.announced
import io.github.fr_ost.hisab.ui.theme.Hisab

/** More categories than this fold to the ones used most. */
private const val FOLDS_ABOVE = 10
private const val FOLDED = 8

/** How far back it looks for the ones used most. */
private const val LATEST = 200

/**
 * The category of a transaction, as chips in the categories' own colours. A
 * long list folds to the ones used most, in the person's own order, with
 * "All categories" to look through the rest.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryChips(label: String, kind: CategoryKind, selected: String?, onPick: (Category) -> Unit, onNew: () -> Unit, error: String?, kept: String? = null) {
    val c = Hisab.colors
    val book = LocalBook.current
    var browsing by rememberSaveable { mutableStateOf(false) }
    // One archived since stays on its own transaction (`kept`), also while another is tried.
    val all = book.categories.filter { it.kind == kind && (!it.isArchived || it.id == selected || it.id == kept) }
    val usual = remember(book, kind) { book.usual(kind) }
    val shown = if (all.size > FOLDS_ABOVE) all.filter { it.id in usual || it.id == selected || it.id == kept } else all

    Column(Modifier.semantics { if (error != null) error(error) }) {
        Text(label, style = Hisab.type.label, color = c.text)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = chipRows()) {
            shown.forEach { Chip(it.name, it.id == selected, { onPick(it) }, icon = Lucide.ledger(it.icon), tint = c.palette(it.color)) }
            if (shown.size < all.size) DoingChip("All categories", Lucide.LayoutGrid) { browsing = true }
            DoingChip("New category", Lucide.Plus, onNew)
        }
        if (error != null) Text(error, style = Hisab.type.small, color = c.negativeText, modifier = Modifier.announced())
    }
    if (browsing) CategoryPicker(kind, selected, { id -> book.category(id)?.let(onPick) }, { browsing = false }, title = label, onNew = onNew, kept = kept)
}

/** The categories used most in the latest transactions; while there are few of those, the first ones of the list. */
private fun Book.usual(kind: CategoryKind): Set<String> {
    val offered = categories(kind)
    val uses = entries.newest.asSequence().mapNotNull { it.categoryId }.filter { category(it)?.kind == kind }.take(LATEST).groupingBy { it }.eachCount()
    return offered.sortedByDescending { uses[it.id] ?: 0 }.take(FOLDED).mapTo(HashSet()) { it.id }
}

/** Between rows of chips. The room around each for a finger keeps them apart, until large letters fill it. */
@Composable
internal fun chipRows(): Arrangement.Vertical = Arrangement.spacedBy(if (LocalDensity.current.fontScale > 1.4f) 8.dp else 0.dp)

/** Looks like a chip, but does something instead of being chosen. */
@Composable
internal fun DoingChip(text: String, icon: ImageVector?, onClick: () -> Unit) {
    val c = Hisab.colors
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(c.surfaceMuted)
            .border(1.dp, c.surfaceMuted, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, style = Hisab.type.label, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
