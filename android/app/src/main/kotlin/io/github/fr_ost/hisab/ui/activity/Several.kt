package io.github.fr_ost.hisab.ui.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.categoryKind
import io.github.fr_ost.hisab.core.isSpending
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.Pick
import io.github.fr_ost.hisab.ui.kit.PickSheet
import io.github.fr_ost.hisab.ui.kit.Prose
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.launch

/** Keeps which transactions are ticked (null: none are being chosen). A choice of very many is dropped: a phone has little room for such things. */
internal val TickedSaver: Saver<Set<String>?, Any> = Saver(
    save = { ticked -> ticked?.takeIf { it.size <= 400 }?.let { ArrayList(it) } },
    restore = { saved -> (saved as? List<*>)?.filterIsInstance<String>()?.toSet() },
)

/**
 * What can be done with the transactions ticked in the list, under it: another
 * category, who the spending was for, or away with them. Each is one change,
 * with one Undo. `chosen` holds only transactions the list shows, so nothing
 * out of sight is ever changed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeveralBar(chosen: List<Transaction>, shown: Int, onAll: () -> Unit, onNone: () -> Unit, onDone: () -> Unit) {
    val c = Hisab.colors
    val app = LocalApp.current
    val book = LocalBook.current
    val changes = LocalChanges.current
    val notices = LocalNotices.current
    val ids = remember(chosen) { chosen.mapTo(HashSet()) { it.id } }
    val kinds = remember(chosen) { chosen.mapNotNullTo(LinkedHashSet()) { it.categoryKind } }
    val spending = remember(chosen) { chosen.count { it.isSpending } }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // What was picked in a sheet, done once it has slid away.
    var then by remember { mutableStateOf<(() -> Unit)?>(null) }

    /** `asIs`: said when none of them changes. */
    fun change(verb: String, detail: String?, asIs: String, what: (LedgerData) -> List<Synced>) {
        // A second tap would find nothing to change, and say so in place of the Undo.
        if (busy) return
        busy = true
        // Very many take a moment to save: not on the screen's own thread, and also when the page is left meanwhile.
        app.scope.launch {
            var changed = 0
            val outcome = app.repository.edit { data -> what(data).also { records -> changed = records.count { it is Transaction } } }
            if (outcome is Outcome.Done && changed == 0) {
                notices.show("Nothing changed", asIs, NoticeKind.INFO)
            } else {
                changes.say(outcome, "$verb ${book.countOf(changed)}", detail, tell = true)
            }
            if (outcome is Outcome.Done) onDone() else busy = false
        }
    }
    fun closed() {
        asking = null
        then?.invoke()
        then = null
    }

    Column(Modifier.fillMaxWidth().background(c.canvas), horizontalAlignment = Alignment.CenterHorizontally) {
        Hairline()
        Column(Modifier.widthIn(max = 640.dp).padding(start = 4.dp, end = 12.dp, bottom = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HIconButton(Lucide.X, "Stop selecting", onDone)
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(if (chosen.isEmpty()) "Tap the ones to change" else "${Money.grouped("${chosen.size}", book.settings.numberFormat)} selected", style = Hisab.type.bodyStrong, color = c.text)
                    sum(chosen)?.let { Prose(it, Hisab.type.smallAmount, color = c.textTertiary) }
                }
                // Not on the button: there it would take the room of its word.
                if (busy) {
                    CircularProgressIndicator(Modifier.padding(horizontal = 18.dp).size(16.dp), color = c.textTertiary, strokeWidth = 2.dp)
                } else if (chosen.size < shown) {
                    TextLink("Select all", onAll)
                } else {
                    TextLink("Select none", onNone)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp)) {
                // As wide as each other, unless the letters are too large for that.
                val measurer = rememberTextMeasurer()
                val widest = with(LocalDensity.current) { listOf("Category", "Spent for", "Delete").maxOf { measurer.measure(it, Hisab.type.label).size.width }.toDp() } + 26.dp
                val even = widest <= (maxWidth - 16.dp) / 3
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
                    val wide = if (even) Modifier.weight(1f) else Modifier
                    HButton("Category", { asking = "category" }, wide, ButtonKind.SECONDARY, enabled = kinds.isNotEmpty() && !busy, compact = true)
                    HButton("Spent for", { asking = "scope" }, wide, ButtonKind.SECONDARY, enabled = spending > 0 && !busy, compact = true)
                    HButton("Delete", { asking = "delete" }, wide, ButtonKind.DANGER, enabled = chosen.isNotEmpty() && !busy, compact = true)
                }
            }
        }
    }

    when (asking) {
        "category" -> PickSheet(
            "Category",
            book.categories.filter { it.kind in kinds && !it.isArchived }.map { category ->
                val subtitle = if (kinds.size == 1) null else if (category.kind == CategoryKind.INCOME) "For what came in" else "For spending"
                Pick(category.id, category.name, subtitle, leading = { CategoryBadge(category, size = 36.dp) })
            },
            selected = chosen.map { it.categoryId }.distinct().singleOrNull(),
            onPick = { id ->
                val category = book.category(id)
                val name = category?.name.orEmpty()
                val rest = others(chosen.count { it.categoryKind != category?.kind }, if (category?.kind == CategoryKind.INCOME) "income" else "spending")
                val scope = category?.defaultScope
                val along = with(scope, chosen.count { it.isSpending && it.categoryId != id && scope != null && it.scope != scope })
                then = { change("Changed", "Category: $name.$rest$along", "They are in $name already.$rest") { Edits.setCategory(it, ids, id) } }
            },
            onClose = ::closed,
            subtitle = book.countOf(chosen.size),
        )
        "scope" -> PickSheet(
            "Spent for",
            ExpenseScope.entries.map { scope -> Pick(scope, Words.scope(scope), leading = { ColorDot(scopeColor(scope), size = 9.dp) }) },
            selected = chosen.filter { it.isSpending }.map { it.scope }.distinct().singleOrNull(),
            onPick = { scope ->
                val name = Words.scope(scope)
                val rest = others(chosen.size - spending, "spending")
                then = { change("Changed", "Spent for: $name.$rest", "They are $name already.$rest") { Edits.setScope(it, ids, scope) } }
            },
            onClose = ::closed,
            subtitle = book.countOf(chosen.size),
        )
        "delete" -> {
            val balances = remember(book, ids) { Edits.deleteTransactions(book.all, ids).count { it is Checkpoint } }
            val repeats = chosen.any { t -> t.recurringId != null && book.live.recurring.any { it.id == t.recurringId && it.isActive } }
            ConfirmDialog(
                if (chosen.size == 1) "Delete this transaction?" else "Delete ${book.countOf(chosen.size)}?",
                listOfNotNull(
                    "Balances and reports will be recalculated without ${if (chosen.size == 1) "it" else "them"}.",
                    "The balances reported by their SMS go with them.".takeIf { balances > 0 },
                    "Recurring transactions some of them came from go on.".takeIf { repeats },
                ).joinToString(" "),
                "Delete",
                onConfirm = {
                    asking = null
                    change("Deleted", null, "They were deleted already.") { Edits.deleteTransactions(it, ids) }
                },
                onDismiss = { asking = null },
            )
        }
    }
}

/** What is said of the ones a change isn't meant for: a transfer has no category, income is for nobody. */
private fun others(n: Int, kind: String): String = when (n) {
    0 -> ""
    1 -> " The one that isn't $kind stays as it was."
    else -> " The $n that aren't $kind stay as they were."
}

/** A category brings who it is usually for, as in the form; here nobody sees that change, so it is said. */
private fun with(scope: ExpenseScope?, n: Int): String = when {
    scope == null || n == 0 -> ""
    else -> " $n ${if (n == 1) "is" else "are"} for ${Words.scope(scope)} now."
}

/** What the ticked transactions come to together, or null when that says nothing. */
@Composable
private fun sum(chosen: List<Transaction>): String? {
    val book = LocalBook.current
    val totals = remember(book, chosen) { book.entries.totals(chosen, book.fx) }
    if (chosen.size < 2 || totals.uncounted.isNotEmpty() || totals.income == 0L && totals.spending == 0L) return null
    return "Total ${book.money(totals.income - totals.spending, sign = Money.Sign.ALWAYS)}"
}
