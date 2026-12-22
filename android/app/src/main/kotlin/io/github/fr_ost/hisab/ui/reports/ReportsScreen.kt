package io.github.fr_ost.hisab.ui.reports

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.MonthPicker
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.PeriodSwitcher
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The first month and year that can be chosen, as in the other month pickers. */
private const val EARLIEST = "1990-01"
private val PERIOD = Regex("""\d{4}(-(0[1-9]|1[0-2]))?""")

/**
 * A month or a year in detail: what came in, went out and was left, what
 * moved the total, where the money went, and what each account did. Export
 * makes a PDF, an Excel file or a CSV of the same.
 */
@Composable
fun ReportsScreen(period: String?) {
    val book = LocalBook.current
    val opened = period?.takeIf(PERIOD::matches)
    var yearly by rememberSaveable { mutableStateOf(opened?.length == 4) }
    // The month the page is at, also while it shows that month's year. Null is this month, whichever that is by then.
    var at by rememberSaveable { mutableStateOf(opened?.let { if (it.length == 4) "$it-12" else it }) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    val month = at?.let { Dates.min(it, book.month) } ?: book.month
    val asked = if (yearly) ReportPeriod.Year(month.take(4).toInt()) else ReportPeriod.Month(month)
    fun goTo(to: String) { at = to.takeIf { it < book.month } }

    val made = rememberReport(asked)
    val view = made.view
    val list = rememberLazyListState()
    // The place on the page is kept for the report itself: an empty page has no place to hold on to.
    val waiting = remember { LazyListState() }
    // Only noticed when the next report takes a moment (a slow phone, a long ledger): figures of another month don't pass for this one's.
    val behind = view != null && view.report.period != asked
    val strength = animateFloatAsState(if (behind) 0.4f else 1f, tween(200, delayMillis = if (behind) 250 else 0), label = "report")
    CompositionLocalProvider(LocalStrength provides { strength.value }) {
        Page(
            "Reports",
            subtitle = if (yearly) "The year at a glance, month by month." else "A month in detail.",
            list = if (view == null) waiting else list,
            gap = 0.dp,
            actions = {
                HButton("Export", { exporting = true }, kind = ButtonKind.SECONDARY, icon = Lucide.Download, compact = true)
                Spacer(Modifier.width(8.dp))
            },
            lead = { PeriodControls(yearly, month, onYearly = { yearly = it }, onMonth = ::goTo) },
        ) {
            when {
                made.problem != null -> item(key = "problem") { ReportProblem(made.problem, made.retry) }
                view == null -> item(key = "waiting") { Waiting() }
                view.report.isEmpty -> item(key = "empty") { NothingRecorded(view, onMonth = { goTo(it) }) }
                else -> report(view)
            }
        }
    }
    if (exporting) ReportExport(asked) { exporting = false }
}

/** Month or year, and which one: two controls that go under each other when there is no room for both. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeriodControls(yearly: Boolean, month: String, onYearly: (Boolean) -> Unit, onMonth: (String) -> Unit) {
    val now = LocalBook.current.month
    var picking by rememberSaveable { mutableStateOf(false) }
    val year = month.take(4).toInt()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Segmented(listOf(false, true), yearly, { if (it) "Year" else "Month" }, onYearly, fill = false)
        // A year on or back keeps to the same month, so the month found again is the one that was left.
        fun step(by: Int): Pair<String, String>? {
            val to = Dates.shiftMonth(month, if (yearly) by * 12L else by.toLong())
            val name = if (yearly) to.take(4) else Words.month(to)
            val open = if (yearly) to.take(4) in EARLIEST.take(4)..now.take(4) else to in EARLIEST..now
            return if (open) to to "${if (by < 0) "Previous" else "Next"} ${if (yearly) "year" else "month"}, $name" else null
        }
        PeriodSwitcher(
            name = if (yearly) "$year" else Words.month(month),
            previous = step(-1),
            next = step(1),
            onChange = onMonth,
            onName = { picking = true },
            nameAction = if (yearly) "Choose a year" else "Choose a month",
        )
    }
    if (picking) {
        if (yearly) {
            YearPicker(year, latest = now.take(4).toInt(), earliest = EARLIEST.take(4).toInt(), onPick = { onMonth("$it-${month.takeLast(2)}"); picking = false }, onDismiss = { picking = false })
        } else {
            MonthPicker(month, onPick = { onMonth(it); picking = false }, onDismiss = { picking = false }, earliest = EARLIEST)
        }
    }
}

/** A period without a single entry: say so, and lead to the latest that has some. */
@Composable
private fun NothingRecorded(view: ReportView, onMonth: (String) -> Unit) {
    val nav = LocalNav.current
    val book = LocalBook.current
    val period = view.report.period
    val latest = view.latestMonth?.takeIf { it < period.from.take(7) || it > period.to.take(7) }
    EmptyState(
        Lucide.ChartColumn,
        "Nothing recorded in ${if (period is ReportPeriod.Month) view.report.label else period.key}",
        if (latest == null) "Reports show what you earned, spent and kept, month by month." else "Choose another period, or add transactions from this time. Older ones are welcome, and balances stay correct.",
        action = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (latest != null) HButton("Go to ${if (period is ReportPeriod.Month) Words.month(latest) else latest.take(4)}", { onMonth(latest) })
                HButton("Add a transaction", { nav.open(Sheet.NewEntry(date = Dates.min(period.to, book.today))) }, kind = if (latest == null) ButtonKind.PRIMARY else ButtonKind.SECONDARY, icon = Lucide.Plus)
            }
        },
    )
}

/** Nothing at first, as a report is there at once on most phones; words when it isn't. */
@Composable
private fun Waiting() {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(500)
        late = true
    }
    AnimatedVisibility(late, enter = fadeIn(tween(200))) {
        Text("Working out the report…", style = Hisab.type.body, color = Hisab.colors.textTertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp))
    }
}

/** The report couldn't be worked out: said, instead of closing the app. */
@Composable
private fun ReportProblem(message: String, onRetry: () -> Unit) {
    EmptyState(Lucide.TriangleAlert, "This report couldn't be made", "Your transactions are safe. ($message)", action = { HButton("Try again", onRetry, icon = Lucide.RefreshCw) })
}

/** What there is to show: the report asked for, or the last one until that is ready, or why there is none. */
private class Made(val view: ReportView?, val problem: String?, val retry: () -> Unit)

/** Reports worked out lately. Coming back to one, or turning the phone, shows it at once. */
private class ReportShelf {
    private val views = LinkedHashMap<String, ReportView>()

    operator fun get(period: ReportPeriod): ReportView? = views[period.key]

    fun put(view: ReportView) {
        views.remove(view.report.period.key)
        views[view.report.period.key] = view
        if (views.size > 30) views.remove(views.keys.first())
    }
}

/** Works the report out away from the main thread, again after every change; the last one stays until the next is ready. */
@Composable
private fun rememberReport(period: ReportPeriod): Made {
    val app = LocalApp.current
    val book: Book = LocalBook.current
    val shelf = remember { app.desk.getOrPut("reports") { ReportShelf() } as ReportShelf }
    var last by remember { mutableStateOf<ReportView?>(null) }
    var problem by remember(period) { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(book, period, tries) {
        if (shelf[period]?.isFor(book) != true) {
            try {
                shelf.put(withContext(Dispatchers.Default) { ReportView.of(book, period) })
                problem = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.message ?: e.javaClass.simpleName
                return@LaunchedEffect
            }
        }
        last = shelf[period]
    }
    // An older report of the same period stands in until the new one is ready, but never with its amounts in another currency.
    val view = (shelf[period] ?: last)?.takeIf { it.report.currency == book.base }
    return Made(view, problem) { tries++ }
}
