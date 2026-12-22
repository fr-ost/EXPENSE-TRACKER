package io.github.fr_ost.hisab.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.theme.HisabTheme

/** A ledger written by hand, small enough to work out every figure on paper. Amounts are in whole units. */
class SmallLedger(val today: String, name: String = "Nadia Rahman", private val opened: String = "2020-01-01") {
    val month: String = Dates.monthOf(today)
    private val settings = Settings(displayName = name, updatedAt = 1)
    private val categories = Edits.starterCategories(1)
    private val accounts = mutableListOf<Account>()
    private val transactions = mutableListOf<Transaction>()
    private val budgets = mutableListOf<Budget>()
    private val rates = mutableListOf<Rate>()

    fun category(name: String, kind: CategoryKind = CategoryKind.EXPENSE): String = categories.first { it.name == name && it.kind == kind }.id

    fun account(id: String, opening: Long, currency: String = "BDT", active: Boolean = true, name: String = id, type: AccountType = AccountType.CASH) = apply {
        accounts += Account(id, name, type, currency, opening * 100, opened, isActive = active, sortOrder = accounts.size, createdAt = 1)
    }

    private fun add(type: EntryType, amount: Long, date: String, account: String, category: String?, scope: ExpenseScope?, to: String?, toAmount: Long?, counts: Boolean, name: String) = apply {
        val n = transactions.size + 1
        transactions += Transaction(
            "t$n", type, amount * 100, date, time = "12:00", accountId = account, toAccountId = to, toAmount = toAmount?.times(100),
            categoryId = category, countAsExpense = counts, scope = scope, description = name, createdAt = n.toLong(),
        )
    }

    fun spend(amount: Long, date: String, category: String = "Food", scope: ExpenseScope = ExpenseScope.PERSONAL, account: String = "cash", name: String = "") =
        add(EntryType.EXPENSE, amount, date, account, category(category), scope, null, null, false, name)

    fun earn(amount: Long, date: String, account: String = "cash", name: String = "") =
        add(EntryType.INCOME, amount, date, account, category("Salary", CategoryKind.INCOME), null, null, null, false, name)

    fun move(amount: Long, date: String, from: String, to: String, toAmount: Long? = null, counts: ExpenseScope? = null) =
        add(EntryType.TRANSFER, amount, date, from, null, counts, to, toAmount, counts != null, "")

    fun budget(scope: ExpenseScope, amount: Long, from: String = month) = apply {
        val start = Dates.monthStart(from)
        budgets += Budget(Budget.idOf(scope, start), scope, start, amount * 100)
    }

    fun rate(currency: String, rate: String) = apply { rates += Rate(Rate.idOf("BDT", currency), "BDT", currency, rate) }

    fun data() = LedgerData(settings, accounts.toList(), categories, transactions.toList(), emptyList(), budgets.toList(), rates.toList())
}

/** One page by itself, with a navigator of the test's own: where a tap led can be read from it. */
fun ScreenTest.alone(page: @Composable () -> Unit): Navigator {
    val nav = Navigator()
    activity { window ->
        window.setContent {
            val book by app.repository.book.collectAsState()
            val notices = remember { Notices() }
            CompositionLocalProvider(
                LocalApp provides app, LocalNotices provides notices, LocalNav provides nav, LocalIsRoot provides true,
                LocalChanges provides remember { Changes(app, notices) },
            ) {
                book?.let { CompositionLocalProvider(LocalBook provides it) { HisabTheme(false, page) } }
            }
        }
    }
    return nav
}

/** The words on the screen that are cut: ended early, or wider or taller than what shows of them (so: a window as tall as the page). */
fun ScreenTest.cutWords(): List<String> = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
    val layouts = mutableListOf<TextLayoutResult>()
    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
    val seen = node.boundsInRoot
    val cut = layouts.any { text ->
        val last = text.lineCount - 1
        text.isLineEllipsized(last) || text.getLineEnd(last) < text.layoutInput.text.length || text.getLineBottom(last) > seen.height + 1 ||
            (0..last).any { text.getLineRight(it) - text.getLineLeft(it) > seen.width + 1 }
    }
    node.config[SemanticsProperties.Text].joinToString().takeIf { cut }
}
