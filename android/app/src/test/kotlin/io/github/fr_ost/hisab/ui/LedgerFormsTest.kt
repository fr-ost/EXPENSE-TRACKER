package io.github.fr_ost.hisab.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.kit.LocalGrouping
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeHost
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.theme.HisabTheme

/** What the tests of accounts, categories and rates share: a small ledger made by hand, filling in forms, and what was saved. */
abstract class LedgerFormsTest : ScreenTest() {
    protected val today: String = Dates.today()
    private val opened = Dates.addDays(Dates.today(), -40)

    protected val cash = Account("cash", "Cash", AccountType.CASH, "BDT", 1_000_00, opened, sortOrder = 10, createdAt = 1)
    protected val bkash = Account("bkash", "bKash", AccountType.MOBILE_WALLET, "BDT", 5_000_00, opened, sortOrder = 20, createdAt = 2)
    protected val dollars = Account("usd", "Dollars", AccountType.BANK, "USD", 500_00, opened, sortOrder = 30, createdAt = 3)
    protected val categories: List<Category> = Edits.starterCategories(1)

    /** Two taka accounts and the starter categories. */
    protected val small = LedgerData(accounts = listOf(cash, bkash), categories = categories)

    protected fun daysAgo(days: Long): String = Dates.addDays(today, -days)
    protected fun category(name: String): Category = categories.first { it.name == name }

    protected fun spent(id: String, minor: Long, date: String, account: Account = cash, time: String? = null): Transaction =
        Transaction(id, EntryType.EXPENSE, minor, date, time, accountId = account.id, categoryId = category("Food").id, scope = ExpenseScope.PERSONAL, description = "Lunch $id", createdAt = 100)

    /** The ledger as it is saved, without what was deleted. */
    protected val saved: LedgerData get() = app.repository.data.value!!.live()

    /** What the screens show of it, once that has caught up. */
    protected val book: Book
        get() {
            rule.waitUntil(10_000) { app.repository.book.value?.all === app.repository.data.value }
            return app.repository.book.value!!
        }

    protected fun holds(account: String): Long = book.summary(account)!!.balance

    /** Start the app and open a page from its More tab. */
    protected fun more(ledger: LedgerData, page: String) {
        start(ledger)
        tap("More")
        reach(page)
        tap(page)
    }

    /** A field to type in, by its label. */
    protected fun field(label: String): SemanticsNodeInteraction = rule.onAllNodes(hasSetTextAction() and (hasText(label) or hasContentDescription(label))).onLast()

    protected fun type(label: String, text: String) {
        field(label).performTextReplacement(text)
        rule.waitForIdle()
    }

    /** Tap something, once it is scrolled into view where it is in something that scrolls. */
    protected fun press(text: String, exact: Boolean = true) {
        runCatching { find(text, exact).performScrollTo() }
        rule.waitForIdle()
        tap(text, exact)
    }

    /** Scroll the list on top (a sheet's) until this shows, and tap it. */
    protected fun pick(text: String) {
        rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(text))
        tap(text)
    }

    /** Let the message along the bottom go: it covers what is there. */
    protected fun quiet() {
        rule.mainClock.advanceTimeBy(15_000)
        rule.waitForIdle()
    }

    /** Where a test's own pages and sheets are opened from (`host`). */
    protected lateinit var nav: Navigator

    /** Show a page, with sheets over it, opened from code as other screens open them. */
    protected fun host(ledger: LedgerData, screen: Screen, vararg sheets: Sheet, size: String = "w392dp-h850dp", dark: Boolean = false, letters: Float = 1f) {
        start(ledger, size, dark, letters)
        nav = Navigator().also { it.open(screen); sheets.forEach(it::open) }
        activity {
            it.setContent {
                val shown by app.repository.book.collectAsState()
                val now = shown ?: return@setContent
                val notices = remember { Notices() }
                val changes = remember { Changes(app, notices) }
                HisabTheme {
                    CompositionLocalProvider(
                        LocalApp provides app, LocalNotices provides notices, LocalBook provides now, LocalNav provides nav, LocalChanges provides changes,
                        LocalGrouping provides now.settings.numberFormat,
                    ) {
                        Box(Modifier.fillMaxSize().background(Hisab.colors.canvas)) {
                            key(nav.place.id) { ScreenContent(nav.place.screen) }
                            NoticeHost(Modifier.align(Alignment.BottomCenter))
                        }
                        nav.sheets.forEach { open -> key(open.id) { SheetContent(open.sheet) { nav.close(open) } } }
                    }
                }
            }
        }
    }
}
