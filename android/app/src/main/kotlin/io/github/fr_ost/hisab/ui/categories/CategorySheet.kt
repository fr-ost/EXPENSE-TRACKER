package io.github.fr_ost.hisab.ui.categories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.accounts.ColourInput
import io.github.fr_ost.hisab.ui.accounts.IconInput
import io.github.fr_ost.hisab.ui.accounts.IconUse
import io.github.fr_ost.hisab.ui.accounts.NameInput
import io.github.fr_ost.hisab.ui.accounts.ScopeInput
import io.github.fr_ost.hisab.ui.accounts.formSaver
import io.github.fr_ost.hisab.ui.accounts.refusals
import io.github.fr_ost.hisab.ui.accounts.rememberProblems
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.serialization.Serializable

/** What is typed and chosen on the category form. */
@Serializable
internal data class CategoryForm(
    val name: String = "",
    val icon: String = "circle-dashed",
    val color: String = "blue",
    val scope: ExpenseScope = ExpenseScope.PERSONAL,
    val archived: Boolean = false,
)

internal fun formOf(category: Category) = CategoryForm(category.name, category.icon, category.color, category.defaultScope ?: ExpenseScope.PERSONAL, category.isArchived)

/** The category the form describes, checked with the ledger's rules. */
internal fun CategoryForm.save(data: LedgerData, kind: CategoryKind, id: String, existing: Category?, createdAt: Long): Category =
    Edits.saveCategory(data, name, kind, scope.takeIf { kind == CategoryKind.EXPENSE }, icon, color, archived, existing?.id, createdAt).copy(id = id)

/** Add a category, or change one. */
@Composable
fun CategorySheet(sheet: Sheet, onClose: () -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val changes = LocalChanges.current
    val new = sheet as? Sheet.NewCategory
    val existing = remember(sheet) { (sheet as? Sheet.EditCategory)?.let { book.category(it.id) } }
    if (new == null && existing == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val kind = existing?.kind ?: new?.kind ?: CategoryKind.EXPENSE
    val spending = kind == CategoryKind.EXPENSE
    val start = remember(sheet) { existing?.let(::formOf) ?: CategoryForm() }
    var form by rememberSaveable(stateSaver = formSaver<CategoryForm>()) { mutableStateOf(start) }
    val id = rememberSaveable { existing?.id ?: Ids.new() }
    val createdAt = rememberSaveable { System.currentTimeMillis() }
    val problems = rememberProblems()
    var done by rememberSaveable { mutableStateOf(false) }
    // Turned while it was closing.
    LaunchedEffect(Unit) { if (done) onClose() }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val color = c.palette(form.color)
    val entries = remember(book, id) { book.live.transactions.count { it.categoryId == id } }

    fun save(close: () -> Unit, saidOtherwise: String? = null) {
        if (done) return
        if (existing != null && form == start) return close()
        val wrong = refusals(form, { trying, field -> trying.copy(name = Ids.new()).takeIf { field == "name" } }) { it.save(book.all, kind, id, existing, createdAt) }
        if (wrong.isNotEmpty()) return problems.show(wrong)
        val said = saidOtherwise ?: if (existing != null) "Category updated" else "${form.name.trim()} added"
        val refused = changes.make(said) { listOf(form.save(it, kind, id, existing, createdAt)) }
        if (refused != null) return problems.show(mapOf(refused.field.orEmpty() to refused.message))
        done = true
        new?.resultKey?.let { nav.results[it] = id }
        close()
    }

    HSheet(
        if (existing != null) "Edit category" else if (spending) "New expense category" else "New income category",
        onClose,
        unsaved = form != start && !done,
        footer = { close ->
            if (existing != null) HIconButton(Lucide.Trash2, "Delete category", { deleting = true }, tint = c.negativeText)
            HButton(if (existing != null) "Save changes" else "Add category", { save(close) }, Modifier.weight(1f))
            if (deleting && existing != null) {
                DeleteCategory(
                    existing,
                    onDeleted = { deleting = false; done = true; close() },
                    // What else was changed on the form is saved with it.
                    onArchived = { deleting = false; form = form.copy(archived = true); save(close, "${existing.name} archived") },
                    onDismiss = { deleting = false },
                )
            }
        },
    ) { close ->
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            NameInput(
                form.name,
                { form = form.copy(name = it.take(60)); problems.drop("name", "") },
                badge = { IconBadge(Lucide.ledger(form.icon), color, size = 48.dp) },
                placeholder = if (spending) "e.g. Groceries" else "e.g. Salary",
                error = problems["name"] ?: problems[""],
                modifier = problems.place("name"),
            )
            IconInput(form.icon, { form = form.copy(icon = it) }, if (spending) IconUse.SPENDING else IconUse.INCOME, form.name, color)
            ColourInput(form.color, { form = form.copy(color = it) })
            if (spending) {
                ScopeInput(form.scope, "Usually spent for", "Chosen already when you pick this category. You can change it for each transaction.") { form = form.copy(scope = it) }
            }
            if (existing != null) {
                Column(Modifier.framed().padding(horizontal = 14.dp, vertical = 4.dp)) {
                    ToggleRow("Archived", form.archived, { form = form.copy(archived = it) }, subtitle = "Hidden when you add transactions. History and reports keep it.")
                }
                if (entries > 0 && form == start) {
                    HButton(
                        "Show its ${Words.count(entries, "transaction")}",
                        { close(); nav.open(Screen.Activity(EntryFilter(categoryId = id))) },
                        kind = ButtonKind.SECONDARY,
                        icon = Lucide.ArrowLeftRight,
                    )
                }
            }
        }
    }
}

/** Asks before a category goes; one that is used can only be archived. */
@Composable
private fun DeleteCategory(category: Category, onDeleted: () -> Unit, onArchived: () -> Unit, onDismiss: () -> Unit) {
    val book = LocalBook.current
    val changes = LocalChanges.current
    val notices = LocalNotices.current
    val entries = book.live.transactions.count { it.categoryId == category.id }
    val rules = book.live.recurring.count { it.categoryId == category.id }
    val uses = listOfNotNull(
        entries.takeIf { it > 0 }?.let { Words.count(it, "transaction") },
        rules.takeIf { it > 0 }?.let { Words.count(it, "recurring transaction") },
    ).joinToString(" and ")
    when {
        uses.isEmpty() -> ConfirmDialog(
            "Delete ${category.name}?",
            "Nothing uses it.",
            "Delete",
            onConfirm = { if (changes.make("${category.name} deleted", tell = true) { Edits.deleteCategory(it, category.id) } == null) onDeleted() else onDismiss() },
            onDismiss = onDismiss,
        )
        !category.isArchived -> ConfirmDialog(
            "${category.name} can't be deleted",
            "It is used by $uses. Archive it instead: it is hidden when you add transactions, and history and reports keep it.${if (rules > 0) " Recurring transactions in it will be paused." else ""}",
            "Archive",
            danger = false,
            onConfirm = onArchived,
            onDismiss = onDismiss,
        )
        else -> LaunchedEffect(Unit) {
            notices.show("${category.name} can't be deleted", "It is used by $uses. It is archived, so it's hidden when you add transactions.", NoticeKind.INFO)
            onDismiss()
        }
    }
}
