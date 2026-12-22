package io.github.fr_ost.hisab.ui.activity

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntrySort
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.AccountPicker
import io.github.fr_ost.hisab.ui.CategoryBadge
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.MonthPicker
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountInput
import io.github.fr_ost.hisab.ui.kit.Chip
import io.github.fr_ost.hisab.ui.kit.ColorDot
import io.github.fr_ost.hisab.ui.kit.DateInput
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Pick
import io.github.fr_ost.hisab.ui.kit.PickSheet
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.SelectInput
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.scopeColor
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the list can be narrowed to and sorted by. Nothing changes under the
 * sheet until its button is tapped, which says how many transactions there
 * will be.
 */
@Composable
internal fun FilterSheet(filter: EntryFilter, shown: Listing, onApply: (EntryFilter) -> Unit, onClose: () -> Unit) {
    val book = LocalBook.current
    var draft by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(filter) }
    var least by rememberSaveable { mutableStateOf(filter.min?.let(EntryDraft::typed).orEmpty()) }
    var most by rememberSaveable { mutableStateOf(filter.max?.let(EntryDraft::typed).orEmpty()) }
    // Whether dates are chosen one by one rather than as a month or a year.
    var range by rememberSaveable { mutableStateOf((filter.from != null || filter.to != null) && filter.month == null && filter.year == null) }
    val wanted = draft.withAmounts(least, most)

    var count by remember { mutableIntStateOf(shown.entries.size) }
    LaunchedEffect(book, wanted) { count = withContext(Dispatchers.Default) { book.entries.select(wanted, book.fx).size } }

    HSheet(
        "Filter transactions",
        onClose,
        subtitle = among(draft),
        actions = {
            if (wanted.count > 0 || wanted.sort != EntrySort.NEWEST || range) {
                TextLink("Clear all", {
                    draft = draft.cleared().copy(sort = EntrySort.NEWEST)
                    least = ""
                    most = ""
                    range = false
                }, Modifier.padding(end = 6.dp))
            }
        },
        footer = { close ->
            HButton(if (count == 0) "No transactions match" else "Show ${book.countOf(count)}", { onApply(wanted); close() }, Modifier.weight(1f), enabled = count > 0)
        },
    ) {
        val focus = LocalFocusManager.current

        /** A change by a tap: the keyboard, if an amount was being typed, has done its work. */
        fun choose(to: EntryFilter) {
            focus.clearFocus()
            draft = to
        }

        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            PeriodChoice(draft, range, { range = it }, ::choose)
            AccountChoice(draft, ::choose)
            CategoryChoice(draft, ::choose)
            if (draft.kind != EntryKind.INCOME && draft.kind != EntryKind.ADJUSTMENT || draft.scope != null) ScopeChoice(draft, ::choose)
            AmountChoice(least, most, { least = it }, { most = it })
            if (shown.hasCounted || shown.hasSms || draft.countedTransfers || draft.fromSms) {
                HCard {
                    if (shown.hasCounted || draft.countedTransfers) {
                        ToggleRow("Only transfers counted as expense", draft.countedTransfers, { on ->
                            // Counted transfers are transfers and spending, never income.
                            choose(draft.copy(countedTransfers = on, kind = if (on && draft.kind != EntryKind.SPENDING && draft.kind != EntryKind.TRANSFER) EntryKind.ALL else draft.kind))
                        }, subtitle = "Transfers you marked as spending")
                    }
                    if (shown.hasSms || draft.fromSms) ToggleRow("Only from SMS", draft.fromSms, { choose(draft.copy(fromSms = it)) }, subtitle = "Added from a bank or wallet message")
                }
            }
            Choice("Sort") {
                EntrySort.entries.forEach { sort -> Chip(sort.title, draft.sort == sort, { choose(draft.copy(sort = sort)) }) }
            }
        }
    }
}

/** What the tabs and the search narrow the list to already: "Expenses matching “lunch”". */
private fun among(filter: EntryFilter): String? = listOfNotNull(
    filter.kind.title.takeIf { filter.kind != EntryKind.ALL },
    filter.query.takeIf { it.isNotBlank() }?.let { "matching “$it”" },
).joinToString(" ").replaceFirstChar(Char::uppercase).ifEmpty { null }

/** The typed amounts taken in; the smaller is the least, whichever field it was typed in. */
private fun EntryFilter.withAmounts(least: String, most: String): EntryFilter {
    val low = Money.parseInput(least)?.takeIf { it > 0 }
    val high = Money.parseInput(most)?.takeIf { it > 0 }
    return if (low != null && high != null) copy(min = minOf(low, high), max = maxOf(low, high)) else copy(min = low, max = high)
}

@Composable
private fun Label(text: String) = Text(text, style = Hisab.type.label, color = Hisab.colors.text, modifier = Modifier.semantics { heading() })

/** A name over a wrapping row of chips, one of them chosen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(label: String, after: @Composable ColumnScope.() -> Unit = {}, chips: @Composable () -> Unit) {
    Column {
        Label(label)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = chipRows()) { chips() }
        after()
    }
}

/** Where a range starts and ends, side by side; with large letters one under the other. */
@Composable
private fun FromTo(from: @Composable (Modifier) -> Unit, to: @Composable (Modifier) -> Unit, modifier: Modifier = Modifier) {
    if (LocalDensity.current.fontScale > 1.2f) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            from(Modifier)
            to(Modifier)
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            from(Modifier.weight(1f))
            to(Modifier.weight(1f))
        }
    }
}

@Composable
private fun PeriodChoice(draft: EntryFilter, range: Boolean, onRange: (Boolean) -> Unit, onChange: (EntryFilter) -> Unit) {
    val book = LocalBook.current
    val thisMonth = book.month
    val lastMonth = Dates.shiftMonth(thisMonth, -1)
    val thisYear = book.today.take(4).toInt()
    val focus = LocalFocusManager.current
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val month = draft.month
    val year = draft.year

    fun choose(to: EntryFilter) {
        onRange(false)
        onChange(to)
    }

    fun pick(what: String) {
        focus.clearFocus()
        picking = what
    }

    Choice(
        "Period",
        after = {
            AnimatedVisibility(range) {
                // Neither can pass the other: the earlier is always where it starts.
                fun set(from: String?, to: String?) = onChange(if (from != null && to != null && from > to) draft.copy(from = to, to = from) else draft.copy(from = from, to = to))
                FromTo(
                    { DateInput(draft.from, { set(it, draft.to) }, book.today, it, label = "From", onClear = { set(null, draft.to) }) },
                    { DateInput(draft.to, { set(draft.from, it) }, book.today, it, label = "To", onClear = { set(draft.from, null) }) },
                    Modifier.padding(top = 8.dp),
                )
            }
        },
    ) {
        Chip("Any time", !range && draft.from == null && draft.to == null, { choose(draft.copy(from = null, to = null)) })
        Chip("This month", !range && month == thisMonth, { choose(draft.inMonth(thisMonth)) })
        Chip("Last month", !range && month == lastMonth, { choose(draft.inMonth(lastMonth)) })
        Chip("This year", !range && year == thisYear, { choose(draft.inYear(thisYear)) })
        val otherMonth = month?.takeIf { !range && it != thisMonth && it != lastMonth }
        Chip(otherMonth?.let(Words::month) ?: "Another month", otherMonth != null, { pick("month") }, icon = Lucide.Calendar)
        val otherYear = year?.takeIf { !range && it != thisYear }
        Chip(otherYear?.toString() ?: "Another year", otherYear != null, { pick("year") }, icon = Lucide.CalendarDays)
        Chip("From – to", range, { onRange(true) }, icon = Lucide.ArrowLeftRight)
    }
    when (picking) {
        "month" -> MonthPicker(month ?: thisMonth, onPick = { choose(draft.inMonth(it)); picking = null }, onDismiss = { picking = null }, latest = Dates.shiftMonth(thisMonth, 12))
        "year" -> {
            // From the first transaction there is to a year ahead.
            val first = book.entries.newest.lastOrNull()?.date?.take(4)?.toIntOrNull() ?: thisYear
            PickSheet("Year", (thisYear + 1 downTo minOf(first, thisYear)).map { Pick(it, "$it") }, year, { choose(draft.inYear(it)) }, { picking = null })
        }
    }
}

@Composable
private fun AccountChoice(draft: EntryFilter, onChange: (EntryFilter) -> Unit) {
    val book = LocalBook.current
    var picking by rememberSaveable { mutableStateOf(false) }
    val account = book.account(draft.accountId)
    SelectInput(
        account?.name, { picking = true }, label = "Account", placeholder = "Any account", leading = account?.let { { AccountBadge(it, size = 30.dp) } },
        onClear = { onChange(draft.copy(accountId = null)) },
    )
    if (picking) AccountPicker(draft.accountId, { onChange(draft.copy(accountId = it)) }, { picking = false }, inactive = true)
}

/** Every category that can be found under the tab that is open, archived ones too. */
@Composable
private fun CategoryChoice(draft: EntryFilter, onChange: (EntryFilter) -> Unit) {
    val book = LocalBook.current
    var picking by rememberSaveable { mutableStateOf(false) }
    val category = book.category(draft.categoryId)
    SelectInput(
        category?.name, { picking = true }, label = "Category", placeholder = "Any category", leading = category?.let { { CategoryBadge(it, size = 30.dp) } },
        onClear = { onChange(draft.copy(categoryId = null)) },
    )
    if (picking) {
        val offered = book.categories
            .filter { draft.kind == EntryKind.ALL || it.kind == (if (draft.kind == EntryKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE) || it.id == draft.categoryId }
            .sortedBy { it.kind == CategoryKind.INCOME }
        PickSheet(
            "Category",
            offered.map { Pick(it.id, it.name, subtitle = listOfNotNull("Income".takeIf { _ -> it.kind == CategoryKind.INCOME }, "Archived".takeIf { _ -> it.isArchived }).joinToString(" · ").ifEmpty { null }, leading = { CategoryBadge(it, size = 36.dp) }) },
            draft.categoryId,
            { onChange(draft.copy(categoryId = it)) },
            { picking = false },
        )
    }
}

@Composable
private fun ScopeChoice(draft: EntryFilter, onChange: (EntryFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Spent for")
        Segmented(
            listOf(null, ExpenseScope.PERSONAL, ExpenseScope.FAMILY), draft.scope, { it?.let(Words::scope) ?: "Any" }, { onChange(draft.copy(scope = it)) },
            mark = { if (it != null) ColorDot(scopeColor(it), size = 7.dp) },
        )
    }
}

@Composable
private fun AmountChoice(least: String, most: String, onLeast: (String) -> Unit, onMost: (String) -> Unit) {
    val book = LocalBook.current
    Column {
        FromTo(
            { AmountInput(least, onLeast, it, label = "Amount from", currency = book.base, imeAction = ImeAction.Next) },
            { AmountInput(most, onMost, it, label = "To", currency = book.base, imeAction = ImeAction.Done) },
        )
        if (book.accounts.any { it.currency != book.base }) {
            Text("Other currencies are compared in ${book.base}, at your rates.", style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.padding(top = 5.dp))
        }
    }
}
