package io.github.fr_ost.hisab.ui.reports

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.ScreenTest
import java.util.Locale
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The report's page in the real app: its figures, its periods, and what stays when it is left. */
class ReportsScreenTest : ScreenTest() {
    private val today = Dates.today()
    private val month = Dates.monthOf(today)
    private val book: Book get() = app.repository.book.value!!

    private fun open() {
        go("reports")
        ready()
    }

    /** The figures at the top or the words for none; they are worked out away from the main thread. */
    private fun ready() {
        rule.waitUntil(20_000) { shows("Savings rate") || shows("Nothing recorded") }
        rule.waitForIdle()
    }

    /** Until the report on the page is this period's: the statement carries its name. */
    private fun ready(period: ReportPeriod) {
        val statement = hasText("Statement") and hasAnySibling(hasText(ReportView.of(book, period).report.label))
        rule.waitUntil(20_000) { runCatching { row("Statement") }.isSuccess && rule.onAllNodes(statement).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    /** Scroll to a row that says all of this. */
    private fun row(vararg texts: String) {
        val matcher: SemanticsMatcher = texts.drop(1).fold(hasText(texts.first())) { all, text -> all and hasText(text, substring = true) }
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(matcher)
        rule.waitForIdle()
        rule.onAllNodes(matcher).onFirst().assertIsDisplayed()
    }

    private fun periodIs(name: String) = rule.onAllNodes(hasText(name) and hasClickAction()).onFirst().assertExists()

    private fun toTop() {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Reports"))
        rule.waitForIdle()
    }

    private fun previous(times: Int = 1) = repeat(times) {
        find("Previous ", exact = false).performClick()
        rule.waitForIdle()
    }

    // ---- What it says ------------------------------------------------------------

    @Test
    fun everyFigureIsTheReports() {
        start()
        open()
        shoot("page-month")
        // On the first days of a month there is little in it; the one before is whole.
        figuresAreTheReports(ReportPeriod.Month(month))
        toTop()
        previous()
        val before = ReportPeriod.Month(Dates.shiftMonth(month, -1))
        ready(before)
        figuresAreTheReports(before, pictures = true)
    }

    private fun figuresAreTheReports(period: ReportPeriod, pictures: Boolean = false) {
        val view = ReportView.of(book, period)
        val report = view.report
        val s = report.summary
        if (report.isEmpty) return assertTrue(shows("Nothing recorded in ${report.label}"))
        row("Income", book.money(s.income))
        row("Spending", book.money(s.expenses))
        row("Saved", book.money(s.netSavings))
        row("Savings rate", s.savingsRate?.let(Money::percent) ?: "—")
        row("Opening balance", book.money(report.statement.opening))
        report.statement.changes.forEach { row(it.kind.title, book.money(it.amount, sign = Money.Sign.ALWAYS)) }
        row("Closing balance", book.money(report.statement.closing))
        if (pictures) shoot("page-month-statement")
        if (s.expenses > 0) view.scopes.forEach { row(Words.scope(it.scope), book.money(it.total), if (it.count == 0) "Nothing spent" else Words.count(it.count, "transaction")) }
        view.spending.forEach { row(it.category!!.name, book.money(it.total), Money.percent(it.share), Words.count(it.count, "transaction")) }
        if (pictures) shoot("page-month-categories")
        view.income.forEach { row(it.category!!.name, book.money(it.total), Money.percent(it.share)) }
        report.accounts.forEach { row(it.account.name, book.money(it.closing, it.account.currency), if (it.inflow == 0L && it.outflow == 0L) "nothing in or out" else "in ${book.money(it.inflow, it.account.currency)}") }
        if (pictures) shoot("page-month-accounts")
    }

    @Test
    fun aYearsMonthsAddUp() {
        start(dark = true)
        open()
        tap("Year")
        ready(ReportPeriod.Year(month.take(4).toInt()))
        val view = ReportView.of(book, ReportPeriod.Year(month.take(4).toInt()))
        assertEquals(view.report.summary.netSavings, view.report.months.sumOf { it.savings })
        row("Income and spending")
        shoot("page-year-charts")
        view.report.months.filter { it.income > 0 || it.expenses > 0 }.forEach { row(Words.month(it.month), book.money(it.savings, sign = Money.Sign.ALWAYS)) }
        shoot("page-year-months")
        view.report.highestMonth?.let { row("Highest month", book.money(it.expenses), Words.month(it.month)) }
    }

    @Test
    fun hiddenAmountsAreHiddenEverywhere() {
        app.preferences.hideAmounts.value = true
        start(crowdedLedger(today), size = "w392dp-h9000dp")
        open()
        val amount = Regex("""[৳$€]\d""")
        rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes().forEach { node ->
            // The rate itself is no amount of anyone's.
            val said = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }.filterNot { "exchange rates" in it } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            said.forEach { assertFalse(it, amount.containsMatchIn(it)) }
        }
        tap("Export")
        assertTrue(shows("Your amounts are hidden on the screen, but a file shows them."))
    }

    // ---- Which period --------------------------------------------------------------

    @Test
    fun aPhoneInBanglaShowsTheSameDigits() {
        start(size = "bn-rBD-w392dp-h9000dp")
        assertEquals("bn", Locale.getDefault().language)
        open()
        digitsAreTheAppsOwn()
        tap("Year")
        ready(ReportPeriod.Year(month.take(4).toInt()))
        digitsAreTheAppsOwn()
    }

    /** In nothing the page shows or says aloud has Android written a number its own way. */
    private fun digitsAreTheAppsOwn() {
        val words = rule.onAllNodes(SemanticsMatcher("anything") { true }).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        assertTrue("$words", words.any { book.money(ReportView.of(book, ReportPeriod.Month(month)).report.statement.closing) in it })
        assertEquals(emptyList<String>(), words.filter { word -> word.any { it in '০'..'৯' } })
    }

    @Test
    fun monthAndYearKeepTheirPlace() {
        start()
        open()
        periodIs(Words.month(month))
        rule.onNodeWithContentDescription("Nothing later").assertIsNotEnabled()
        val then = Dates.shiftMonth(month, -2)
        previous(times = 2)
        ready(ReportPeriod.Month(then))
        rule.onNodeWithContentDescription("Next month, ${Words.month(Dates.shiftMonth(month, -1))}").assertIsEnabled()

        tap("Year")
        periodIs(then.take(4))
        tap("Month")
        periodIs(Words.month(then))

        // Android takes the window away, another page is opened and left again: still the same month, at the same place.
        row("Account activity")
        recreate()
        rule.waitUntil(20_000) { shows("Account activity") }
        row("Highest day")
        rule.onAllNodes(hasText("Highest day")).onFirst().performClick()
        rule.waitUntil(5_000) { !shows("Highest day") }
        back()
        rule.waitUntil(20_000) { shows("Highest day") }
        row("Statement")
        assertTrue(shows(Words.month(then)))
    }

    @Test
    fun anyMonthOrYearCanBePicked() {
        start()
        open()
        rule.onAllNodes(hasText(Words.month(month)) and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
        tap("Previous year")
        tap("Apr")
        val april = "${month.take(4).toInt() - 1}-04"
        periodIs(Words.month(april))
        tap("Year")
        rule.onAllNodes(hasText(april.take(4)) and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
        assertEquals(april.take(4), rule.onAllNodes(isSelected()).fetchSemanticsNodes().last().config[SemanticsProperties.Text].joinToString { it.text })
        shoot("page-pick-year")
        tap("Earlier years")
        rule.onNodeWithContentDescription("Later years").assertIsEnabled()
        tap("Later years")
        tap(month.take(4))
        periodIs(month.take(4))
        // April of this year, unless that is still to come.
        tap("Month")
        periodIs(Words.month(Dates.min("${month.take(4)}-04", month)))
    }

    @Test
    fun anEmptyMonthLeadsToTheLatest() {
        val latest = Dates.shiftMonth(month, -5)
        val data = LedgerMaker(today).run {
            val cash = account("Cash", 10_000_00)
            add(EntryType.EXPENSE, 900_00, "$latest-12", cash, category("Food"), description = "Lunch")
            ledger()
        }
        start(data)
        open()
        assertTrue(shows("Nothing recorded in ${Words.month(month)}"))
        shoot("page-empty")
        tap("Go to ${Words.month(latest)}")
        ready(ReportPeriod.Month(latest))
        row("Largest expense", "Lunch")
    }

    @Test
    fun aNewLedgerSaysWhatReportsAreFor() {
        start(LedgerData(Settings(displayName = "Nadia", updatedAt = 1)))
        open()
        assertTrue(shows("Reports show what you earned, spent and kept, month by month."))
        assertFalse(shows("Go to"))
        assertTrue(shows("Add a transaction"))
    }

    // ---- It fits ---------------------------------------------------------------------

    private fun TextLayoutResult.isCut() =
        didOverflowHeight || (0 until lineCount).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 1 }

    /** Every text on the page, scrolled from top to bottom: none is cut. */
    private fun nothingIsCut() {
        val list = rule.onAllNodes(hasScrollToNodeAction()).onFirst()
        repeat(200) {
            rule.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                layouts.forEach { assertFalse("\"${it.layoutInput.text}\" is cut ${it.size} ${it.multiParagraph.height} ${it.didOverflowHeight} ${(0 until it.lineCount).map { l -> Triple(it.isLineEllipsized(l), it.getLineLeft(l), it.getLineRight(l)) }} ${it.layoutInput.constraints}", it.isCut()) }
            }
            val range = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            if (range.value() >= range.maxValue()) return
            list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 500f) }
            rule.waitForIdle()
        }
    }

    @Test
    fun largeAmountsAndLongNamesFitASmallPhone() {
        start(crowdedLedger(today), size = "w360dp-h640dp", letters = 1.3f)
        open()
        shoot("page-small")
        nothingIsCut()
        toTop()
        tap("Year")
        nothingIsCut()
        shoot("page-small-end")
    }

    @Test
    fun itCanBeUsedWithTheLargestLetters() {
        start(crowdedLedger(today), size = "w360dp-h640dp", letters = 2f, dark = true)
        open()
        shoot("page-large-letters")
        nothingIsCut()
    }

    // ---- Quick --------------------------------------------------------------------------

    @Test
    fun steppingThroughAYearOfALongLedger() {
        start(longLedger(today))
        open()
        row("Statement")
        val time = measureTimeMillis {
            repeat(12) { back ->
                toTop()
                previous()
                // The last report stays until the next is there: the page is never empty in between.
                assertTrue(shows("Savings rate"))
                ready(ReportPeriod.Month(Dates.shiftMonth(month, -1L - back)))
            }
        }
        println("Twelve months on the screen with 20,000 transactions: $time ms")
        assertTrue("$time ms", time < 40_000)
    }

    @Test
    fun theExportSheetSurvivesTheWindow() {
        start()
        open()
        previous()
        tap("Export")
        val name = "Export ${Words.month(Dates.shiftMonth(month, -1))}"
        assertTrue(shows(name))
        listOf("Report (PDF)", "Report with transactions (Excel)", "Transactions (CSV)").forEach { assertTrue(it, shows(it)) }
        shoot("page-export")
        recreate()
        rule.waitUntil(5_000) { shows(name) }
        rule.onAllNodes(hasText("Save") and hasClickAction()).onLast().assertIsEnabled()
    }
}
