package io.github.fr_ost.hisab.ui.reports

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalIsRoot
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Navigator
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Where each figure, row and bar of a report leads. The window is tall enough to show all of it at once. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w392dp-h9000dp")
class ReportLinksTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val today = "2026-09-20"
    private val book = Book(crowdedLedger(today), today).prepare()
    private val nav = Navigator()

    private fun show(period: String) {
        rule.setContent {
            HisabTheme(dark = false) {
                CompositionLocalProvider(
                    LocalApp provides ApplicationProvider.getApplicationContext<Context>() as HisabApplication,
                    LocalBook provides book, LocalNav provides nav, LocalNotices provides Notices(), LocalIsRoot provides false,
                ) { ReportsScreen(period) }
            }
        }
        rule.waitUntil(20_000) { rule.onAllNodes(hasText("Statement")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun button(vararg texts: String): SemanticsMatcher = texts.fold(hasClickAction()) { all, text -> all and hasText(text, substring = true) }

    private fun opens(expected: Screen, vararg texts: String) {
        rule.onAllNodes(button(*texts)).onFirst().performClick()
        rule.waitForIdle()
        assertEquals(texts.joinToString(), expected, nav.place.screen)
        nav.back()
        rule.waitForIdle()
    }

    private fun entries(change: EntryFilter.() -> EntryFilter) = Screen.Activity(EntryFilter(from = "2026-08-01", to = "2026-08-31").change())

    @Test
    fun aMonthsFiguresOpenTheirTransactions() {
        show("2026-08")
        val view = ReportView.of(book, ReportPeriod.Month("2026-08"))
        // The figures at the top, and the same in the statement.
        opens(entries { copy(kind = EntryKind.INCOME) }, "Income", "incl. ")
        opens(entries { copy(kind = EntryKind.SPENDING) }, "Spending", "incl. ")
        opens(entries { this }, "Saved")
        opens(entries { copy(kind = EntryKind.INCOME) }, "Income", "Everything recorded as income")
        opens(entries { copy(kind = EntryKind.SPENDING) }, "Spending", "in transfers counted as expense")
        opens(entries { copy(countedTransfers = true) }, "Stayed in your accounts")
        opens(entries { copy(kind = EntryKind.TRANSFER) }, "Transfers between accounts")

        val day = view.highestDay!!
        opens(entries { copy(kind = EntryKind.SPENDING, from = day.date, to = day.date) }, "Highest day")
        val food = view.spending.first().category!!
        opens(entries { copy(kind = EntryKind.SPENDING, categoryId = food.id) }, "Largest category")
        rule.onNode(button("Largest expense")).performClick()
        rule.waitForIdle()
        assertEquals(Sheet.EditEntry(view.largest!!.entry.id), nav.sheets.last().sheet)
        nav.closeSheets()

        opens(entries { copy(kind = EntryKind.SPENDING, scope = ExpenseScope.PERSONAL) }, "Personal", "of spending")
        opens(entries { copy(kind = EntryKind.SPENDING, scope = ExpenseScope.FAMILY) }, "Family", "of spending")
        opens(entries { copy(kind = EntryKind.SPENDING, categoryId = view.spending[2].category!!.id) }, view.spending[2].category!!.name, "%")
        opens(entries { copy(kind = EntryKind.INCOME, categoryId = view.income[1].category!!.id) }, view.income[1].category!!.name, "%")
        opens(Screen.Account(book.accounts.first().id), book.accounts.first().name, "Opened at")

        rule.onNode(button("Add a rate")).performClick()
        rule.waitForIdle()
        assertEquals(Sheet.EditRate("EUR"), nav.sheets.last().sheet)
    }

    @Test
    fun aTouchedDayLeadsToItsTransactions() {
        show("2026-08")
        // The first day has nearly everything; its bar is at the left edge, after the amounts.
        rule.onNode(hasContentDescription("Spending on each day", substring = true)).performTouchInput { click(Offset(width * 0.15f, height * 0.5f)) }
        rule.waitForIdle()
        opens(entries { copy(kind = EntryKind.SPENDING, from = "2026-08-01", to = "2026-08-01") }, "See the transactions of ${Words.short("2026-08-01")}")
    }

    @Test
    fun aYearsMonthsOpenTheirReports() {
        show("2026")
        opens(Screen.Reports("2026-03"), "March 2026", "in ৳")
        val highest = ReportView.of(book, ReportPeriod.Year(2026)).report.highestMonth!!.month
        opens(Screen.Reports(highest), "Highest month")
        rule.onNode(hasContentDescription("What was saved each month", substring = true)).performTouchInput { click(Offset(width * 0.17f, height * 0.5f)) }
        rule.waitForIdle()
        opens(Screen.Reports("2026-01"), "Open the report of January 2026")
    }

    @Test
    fun nothingThatCanBeTappedIsNamelessOrTiny() {
        show("2026-08")
        rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { node ->
            val said = node.config.toString()
            assertTrue(said, "Text" in said || "ContentDescription" in said)
            assertTrue("$said ${node.touchBoundsInRoot}", node.touchBoundsInRoot.height >= 42 * rule.density.density)
        }
    }
}
