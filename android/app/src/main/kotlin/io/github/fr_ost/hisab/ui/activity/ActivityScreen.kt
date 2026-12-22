package io.github.fr_ost.hisab.ui.activity

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Csv
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntrySort
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.entriesWorkbook
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.EntryRow
import io.github.fr_ost.hisab.ui.ExportFile
import io.github.fr_ost.hisab.ui.ExportSheet
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalIsRoot
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.DatePick
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.kit.alreadySaid
import io.github.fr_ost.hisab.ui.kit.outset
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long after the last letter the search runs. */
private const val SEARCH_PAUSE = 200L

/** A ledger up to this long is worked out as the page opens; a longer one a moment later. */
private const val AT_ONCE = 1_500

/** More transactions still to come than this are folded away. */
private const val UPCOMING_SHOWN = 3

/** What the list keys of the days' headings start with. */
private const val DAY = "day "

/** The names under which the last lists are kept while other pages are open: the tab's own, and one opened from a figure. */
private const val OWN = "activity"
private const val OPENED = "activity, opened"

/**
 * Every transaction in one list, newest first, by day: searched, narrowed and
 * added up. Opened from a figure somewhere else it starts with `filter`; the
 * tab itself keeps its own search, filters and place in the list.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityScreen(filter: EntryFilter) {
    val book = LocalBook.current
    val nav = LocalNav.current
    var asked by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(filter) }
    var typed by rememberSaveable { mutableStateOf(filter.query) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var jumpFrom by rememberSaveable { mutableStateOf<String?>(null) }
    var unfolded by rememberSaveable { mutableStateOf(false) }
    // Which are ticked while several are being chosen; null when they aren't.
    var ticked by rememberSaveable(stateSaver = TickedSaver) { mutableStateOf<Set<String>?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    // The keyboard leaves the search as soon as the list is scrolled, or a sheet opens over it.
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) focus.clearFocus() } }
    fun open(name: String) {
        focus.clearFocus()
        // What was typed a moment ago counts already, or the sheet would bring back the search before it.
        asked = asked.copy(query = typed.trim())
        sheet = name
    }

    /** A change by a tap: what was searched for is typed, and the list has the room again. */
    fun narrow(to: EntryFilter) {
        focus.clearFocus()
        asked = to
    }

    LaunchedEffect(typed) {
        if (typed.trim() != asked.query) {
            if (typed.isNotBlank()) delay(SEARCH_PAUSE)
            asked = asked.copy(query = typed.trim())
        }
    }

    val shown = rememberListing(book, asked)
    if (shown == null) {
        // The list is drawn once it is there: only then can it stand where it was left.
        Box(Modifier.fillMaxSize().background(Hisab.colors.canvas))
        return
    }
    val nothing = book.entries.newest.isEmpty()
    val chosen = remember(shown, ticked) { ticked?.let { ids -> shown.entries.filter { it.id in ids } } }
    BackHandler(enabled = chosen != null) { ticked = null }
    fun tick(id: String) {
        val before = ticked.orEmpty()
        ticked = if (id in before) before - id else before + id
    }

    Page(
        title = "Transactions",
        subtitle = if (nothing) "Every income, expense and transfer, in one ledger." else null,
        list = list,
        gap = 0.dp,
        actions = {
            if (!nothing) {
                if (shown.byDay) HIconButton(Lucide.CalendarDays, "Go to a date", { focus.clearFocus(); jumpFrom = list.topDay(shown) }, enabled = shown.days.isNotEmpty())
                HIconButton(Lucide.Download, "Export", { open("export") }, enabled = shown.entries.isNotEmpty())
            }
        },
        lead = if (nothing) null else ({
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SearchLine(typed, { typed = it }, asked.count) { open("filter") }
                Segmented(EntryKind.entries.filter { it != EntryKind.ADJUSTMENT || shown.hasAdjustments || asked.kind == it }, asked.kind, { it.title }, { narrow(asked.copy(kind = it)) })
                ActiveFilters(asked, ::narrow)
                if (shown.entries.isNotEmpty()) {
                    Totals(shown, onSelect = if (ticked != null) null else ({ focus.clearFocus(); ticked = emptySet() })) { narrow(it(asked)) }
                }
            }
        }),
        // The keyboard needs the room more.
        foot = if (chosen == null || WindowInsets.isImeVisible) null else ({
            SeveralBar(
                chosen, shown.entries.size,
                // All of them, also those that are folded away: then they are shown.
                onAll = { unfolded = true; ticked = shown.entries.mapTo(HashSet()) { it.id } },
                onNone = { ticked = emptySet() },
                onDone = { ticked = null },
            )
        }),
    ) {
        when {
            nothing -> item(key = "empty") {
                EmptyState(
                    Lucide.List,
                    "No transactions yet",
                    "Record what you spend, earn and move between accounts. Older entries from previous months and years are welcome too.",
                    action = { HButton("Add your first transaction", { nav.open(Sheet.NewEntry()) }, icon = Lucide.Plus) },
                )
            }
            shown.entries.isEmpty() -> item(key = "none") {
                EmptyState(
                    Lucide.SearchX,
                    "No matching transactions",
                    "Try a different search, or remove some filters.",
                    action = {
                        HButton("Clear filters", {
                            typed = ""
                            narrow(EntryFilter(sort = asked.sort))
                        }, kind = ButtonKind.SECONDARY)
                    },
                )
            }
            else -> transactions(shown, unfolded, { unfolded = !unfolded }, ticked, ::tick)
        }
    }

    when (sheet) {
        "filter" -> FilterSheet(asked, shown, onApply = { asked = it }, onClose = { sheet = null })
        "export" -> ExportShown(shown) { sheet = null }
    }
    jumpFrom?.let { from ->
        DatePick(from, onPick = { date ->
            jumpFrom = null
            scope.launch { list.scrollToItem(shown.positionOf(date, unfolded)) }
        }, onDismiss = { jumpFrom = null })
    }
}

/**
 * The list for a filter. While a new one is worked out the last stays: the
 * one of a moment ago, or the one that was here before another page was
 * opened. Null only before the first.
 */
@Composable
private fun rememberListing(book: Book, filter: EntryFilter): Listing? {
    val desk = LocalApp.current.desk
    val name = if (LocalIsRoot.current) OWN else OPENED
    var shown by remember {
        val long = book.entries.newest.size > AT_ONCE
        // Not one with amounts that have been hidden since, even for a moment.
        val kept = (desk[name] as? Listing)?.takeIf { it.filter == filter && (it.book === book || long && it.book.hidden == book.hidden) }
        mutableStateOf(kept ?: if (long) null else Listing(book, filter))
    }
    LaunchedEffect(book, filter) {
        if (shown?.book !== book || shown?.filter != filter) shown = withContext(Dispatchers.Default) { Listing(book, filter) }
    }
    SideEffect { shown?.let { desk[name] = it } }
    return shown
}

// ---- The list -------------------------------------------------------------------

/** The rows, by day. What `positionOf` counts must stay the same as what is put here. */
private fun LazyListScope.transactions(shown: Listing, unfolded: Boolean, onUnfold: () -> Unit, ticked: Set<String>?, onTick: (String) -> Unit) {
    val account = shown.filter.accountId
    fun rows(entries: List<Transaction>, dated: Boolean, upcoming: Boolean = true) = items(entries, key = { it.id }, contentType = { "transaction" }) { t ->
        EntryRow(
            t, Modifier.outset(ROOM).clip(Hisab.control), accountId = account, showDate = dated, padding = PaddingValues(horizontal = ROOM, vertical = 9.dp), upcoming = upcoming,
            onClick = if (ticked != null) ({ onTick(t.id) }) else null, onHold = { onTick(t.id) }, ticked = ticked?.contains(t.id),
        )
    }

    /** What is dated later than today, on top (or, oldest first, at the end), folded when there is a lot of it. */
    fun upcoming() {
        if (shown.upcoming.isEmpty()) return
        stickyHeader(key = "upcoming", contentType = "day") { DayHeading("Upcoming", shown.upcomingNet) }
        rows(if (unfolded) shown.upcoming else shown.upcoming.take(UPCOMING_SHOWN), dated = true, upcoming = false)
        if (shown.upcoming.size > UPCOMING_SHOWN) {
            item(key = "upcoming-more", contentType = "more") {
                HButton(
                    if (unfolded) "Show fewer" else "Show all ${shown.upcoming.size} upcoming",
                    onUnfold, kind = ButtonKind.GHOST, compact = true, icon = if (unfolded) Lucide.ChevronUp else Lucide.ChevronDown,
                )
            }
        }
    }

    if (!shown.byDay) {
        rows(shown.entries, dated = true)
    } else {
        if (shown.filter.sort == EntrySort.NEWEST) upcoming()
        shown.days.forEach { day ->
            stickyHeader(key = "$DAY${day.date}", contentType = "day") { DayHeading(dayName(day.date, shown.book.today), day.net) }
            rows(day.entries, dated = false)
        }
        if (shown.filter.sort == EntrySort.OLDEST) upcoming()
    }
    if (shown.entries.size > 8) {
        item(key = "end", contentType = "end") {
            Text(
                "That's all ${shown.book.countOf(shown.entries.size)}.",
                style = Hisab.type.small, color = Hisab.colors.textTertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
            )
        }
    }
}

/** The day at the top of the screen, for the calendar to open on; today as long as what is still to come is there. */
private fun LazyListState.topDay(shown: Listing): String {
    val top = layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { item -> (item.key as? String)?.let { if (it.startsWith(DAY)) it.removePrefix(DAY) else shown.book.entry(it)?.date } }
    return minOf(top ?: shown.book.today, shown.book.today)
}

/** Which item of the list a day starts at; for a day without transactions, the next one down the list that has some. */
private fun Listing.positionOf(date: String, unfolded: Boolean): Int {
    val newest = filter.sort == EntrySort.NEWEST
    val ahead = if (upcoming.isEmpty()) 0 else 1 + (if (unfolded) upcoming.size else minOf(upcoming.size, UPCOMING_SHOWN)) + (if (upcoming.size > UPCOMING_SHOWN) 1 else 0)
    if (newest && date > book.today && upcoming.isNotEmpty()) return 1
    var at = if (newest) 1 + ahead else 1
    for (day in days) {
        if (if (newest) day.date <= date else day.date >= date) break
        at += 1 + day.entries.size
    }
    return at
}

/** How far a row reaches past the column on both sides, so its press has room around the words. */
private val ROOM = 8.dp

/** The name of a day and what it comes to; it stays at the top while its rows scroll by. */
@Composable
private fun DayHeading(name: String, net: Long?) {
    val c = Hisab.colors
    val book = LocalBook.current
    WordsAndAmount(
        Modifier
            .outset(ROOM)
            .fillMaxWidth()
            .background(c.canvas)
            .semantics(mergeDescendants = true) { heading() }
            .padding(start = ROOM, end = ROOM, top = 16.dp, bottom = 6.dp),
        words = { Text(name, style = Hisab.type.label, color = c.textSecondary) },
        amount = {
            if (net != null) {
                val amount = book.money(net, sign = Money.Sign.ALWAYS)
                FitText(amount, Hisab.type.smallAmount, Modifier.semantics { contentDescription = "Total $amount" }, color = if (net > 0) c.positiveText else c.textTertiary)
            }
        },
    )
}

// ---- Above the list ---------------------------------------------------------------

@Composable
private fun SearchLine(typed: String, onTyped: (String) -> Unit, filters: Int, onFilter: () -> Unit) {
    val focus = LocalFocusManager.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextInput(
            typed, { onTyped(it.take(100)) }, Modifier.weight(1f).semantics { contentDescription = "Search transactions" },
            placeholder = "Find a word or amount", icon = Lucide.Search,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            suffix = if (typed.isEmpty()) null else ({ HIconButton(Lucide.X, "Clear the search", { onTyped("") }, size = 36.dp) }),
        )
        FilterButton(filters, onFilter)
    }
}

/** Opens the filters, and says how many are on. */
@Composable
private fun FilterButton(count: Int, onClick: () -> Unit) {
    val c = Hisab.colors
    Box {
        HIconButton(Lucide.SlidersHorizontal, if (count == 0) "Filters" else "Filters, $count on", onClick, framed = true, size = 48.dp)
        if (count > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp).defaultMinSize(minWidth = 19.dp, minHeight = 19.dp).clip(CircleShape).background(c.ink).border(1.5.dp, c.canvas, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("$count", style = Hisab.type.tab, color = c.onInk, modifier = Modifier.clearAndSetSemantics {}) }
        }
    }
}

/** What narrows the list, each a tap away from being gone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveFilters(filter: EntryFilter, onChange: (EntryFilter) -> Unit) {
    val c = Hisab.colors
    val pills = filter.pills(LocalBook.current)
    if (pills.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = chipRows(), itemVerticalAlignment = Alignment.CenterVertically) {
        pills.forEach { pill ->
            Row(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(c.surfaceMuted)
                    .clickable(role = Role.Button) { onChange(pill.without) }
                    .semantics { contentDescription = "Remove filter: ${pill.name}" }
                    .heightIn(min = 32.dp)
                    .padding(start = 12.dp, end = 9.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(pill.name, style = Hisab.type.label, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).alreadySaid())
                Spacer(Modifier.width(6.dp))
                Icon(Lucide.X, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(13.dp))
            }
        }
        if (filter.count > 0) TextLink("Clear all", { onChange(filter.cleared()) })
    }
}

/** One of the figures over the list; `only` narrows the list to what it is made of. */
private class Figure(val label: String, val value: String, val color: Color, val only: ((EntryFilter) -> EntryFilter)? = null)

@Composable
private fun figures(shown: Listing): List<Figure> {
    val c = Hisab.colors
    val book = shown.book
    val totals = shown.totals
    // Nothing to open where there is nothing.
    fun part(label: String, amount: Long, color: Color = c.text, only: (EntryFilter) -> EntryFilter) = Figure(label, book.money(amount), color, only.takeIf { amount != 0L })
    return when (shown.filter.kind) {
        EntryKind.ALL -> listOf(
            part("Income", totals.income, c.positiveText) { it.copy(kind = EntryKind.INCOME) },
            part("Spending", totals.spending) { it.copy(kind = EntryKind.SPENDING) },
            Figure("Net", book.money(totals.income - totals.spending, sign = Money.Sign.ALWAYS), c.signed(totals.income - totals.spending)),
        )
        EntryKind.SPENDING -> listOf(Figure("Spending", book.money(totals.spending), c.text)) + if (shown.filter.scope != null) emptyList() else listOf(
            part("Personal", totals.spending - shown.family) { it.copy(scope = ExpenseScope.PERSONAL) },
            part("Family", shown.family) { it.copy(scope = ExpenseScope.FAMILY) },
        )
        EntryKind.INCOME -> listOf(Figure("Income", book.money(totals.income), c.positiveText))
        EntryKind.TRANSFER -> listOf(Figure("Moved", book.money(totals.transfers + totals.spending), c.text)) + if (shown.filter.countedTransfers) emptyList() else listOf(
            part("Counted as expense", totals.spending) { it.copy(countedTransfers = true) },
        )
        EntryKind.ADJUSTMENT -> emptyList()
    }
}

/**
 * How many transactions are shown and what they come to. A figure that is
 * part of the whole opens that part: a tap on Income shows the income alone.
 * `onSelect` begins choosing several of them; null while that is going on.
 */
@Composable
private fun Totals(shown: Listing, onSelect: (() -> Unit)?, onNarrow: ((EntryFilter) -> EntryFilter) -> Unit) {
    val c = Hisab.colors
    val book = shown.book
    val nav = LocalNav.current
    val figures = figures(shown)
    Column(Modifier.fillMaxWidth().clip(Hisab.control).background(c.surfaceSubtle).border(1.dp, c.border, Hisab.control)) {
        Row(Modifier.fillMaxWidth().padding(start = INSET, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (shown.filter.narrows) "${book.countOf(shown.entries.size)} ${if (shown.entries.size == 1) "matches" else "match"}" else book.countOf(shown.entries.size),
                style = Hisab.type.label, color = c.textSecondary, modifier = Modifier.weight(1f).padding(vertical = 9.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (onSelect != null) TextLink("Select", onSelect)
        }
        if (figures.isNotEmpty()) {
            Hairline()
            Figures(figures, onNarrow)
        }
        if (shown.totals.uncounted.isNotEmpty()) {
            Hairline()
            Row(Modifier.fillMaxWidth().padding(start = INSET, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Without amounts in ${shown.totals.uncounted.joinToString(" and ")}: no rate is set.", style = Hisab.type.small, color = c.warningText, modifier = Modifier.weight(1f).padding(vertical = 9.dp))
                TextLink("Add a rate", { nav.open(Screen.Rates) })
            }
        }
    }
}

private val INSET = 14.dp

/** The figures side by side, all in the one size at which the longest fits; when that is too small to read, or a label's word doesn't fit, one under the other. */
@Composable
private fun Figures(figures: List<Figure>, onNarrow: ((EntryFilter) -> EntryFilter) -> Unit) {
    val c = Hisab.colors
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = Hisab.type.amount.copy(fontSize = Hisab.type.section.fontSize)

    @Composable
    fun Modifier.narrows(figure: Figure): Modifier = figure.only?.let { only -> clickable(onClickLabel = "Show only these", role = Role.Button) { onNarrow(only) } } ?: semantics(mergeDescendants = true) {}

    BoxWithConstraints {
        val room = constraints.maxWidth / figures.size - with(density) { (INSET * 2 + 1.dp).roundToPx() }
        val widest = figures.maxOf { measurer.measure(it.value, style, maxLines = 1, softWrap = false).size.width }
        val size = if (widest <= room) 1f else room.toFloat() / widest
        val word = figures.flatMap { it.label.split(' ') }.maxOf { measurer.measure(it, Hisab.type.small).size.width }
        if (size >= 0.72f && word <= room) {
            // Of the size in pixels: with the phone's larger letters, small text grows more than large text. And measured: letters stand on whole pixels, so it isn't quite as wide as it is large.
            val fitting = generateSequence(size) { it - 0.01f }.map { style.copy(fontSize = with(density) { (style.fontSize.toPx() * it).toSp() }) }
                .first { smaller -> figures.all { measurer.measure(it.value, smaller, maxLines = 1, softWrap = false).size.width <= room } }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                figures.forEachIndexed { index, figure ->
                    if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
                    Column(Modifier.weight(1f).fillMaxHeight().narrows(figure).padding(horizontal = INSET, vertical = 10.dp)) {
                        Text(figure.label, style = Hisab.type.small, color = c.textTertiary)
                        Text(figure.value, style = fitting, color = figure.color, maxLines = 1, softWrap = false)
                    }
                }
            }
        } else {
            Column {
                figures.forEachIndexed { index, figure ->
                    if (index > 0) Hairline()
                    WordsAndAmount(
                        Modifier.fillMaxWidth().narrows(figure).heightIn(min = 48.dp).padding(horizontal = INSET, vertical = 10.dp),
                        words = { Text(figure.label, style = Hisab.type.body, color = c.textSecondary) },
                        amount = { FitText(figure.value, Hisab.type.amount, color = figure.color) },
                    )
                }
            }
        }
    }
}

// ---- Taking it out -------------------------------------------------------------------

private fun order(sort: EntrySort): String = sort.title.lowercase().let { if (it.endsWith("first")) it else "$it first" }

/** What is shown as a file: every match, in the chosen order, or oldest first when none was chosen. */
@Composable
private fun ExportShown(shown: Listing, onClose: () -> Unit) {
    val book = shown.book
    val files = remember(shown) {
        val entries = if (shown.filter.sort == EntrySort.NEWEST) shown.entries.asReversed() else shown.entries
        val covers = shown.filter.month ?: shown.filter.year?.toString() ?: if (shown.filter.narrows) "selection" else "all"
        val name = "hisab-transactions-$covers-${book.today}"
        listOf(
            ExportFile("$name.csv", Files.CSV, "CSV", "For any spreadsheet or another app", Lucide.FileText) { it.writeText(Csv.entries(book.live, entries)) },
            ExportFile("$name.xlsx", Files.XLSX, "Excel", "With a fixed heading and filters", Lucide.FileSpreadsheet) { it.writeBytes(entriesWorkbook(book.live, entries, Instant.now().toString())) },
        )
    }
    ExportSheet(
        if (shown.filter.narrows) "Export matching transactions" else "Export transactions", files, onClose,
        subtitle = "${book.countOf(shown.entries.size)}, ${order(if (shown.filter.sort == EntrySort.NEWEST) EntrySort.OLDEST else shown.filter.sort)}" +
            if (book.hidden) ". Your amounts are hidden on the screen, but a file shows them." else "",
    )
}
