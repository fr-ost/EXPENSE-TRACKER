package io.github.fr_ost.hisab.ui.entry

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Transaction

/** The field of this name to type in: "Amount" is the transaction's own, "Amount received" the one under the accounts. */
internal fun isField(name: String): SemanticsMatcher = hasSetTextAction() and SemanticsMatcher("is the field $name") { node ->
    val names = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    names.any { it == name || it.startsWith("$name,") || it.startsWith("$name in ") }
}

/** A small ledger whose ids say what they are, for the tests of the transactions and their sheet. */
internal fun entryLedger(vararg transactions: Transaction): LedgerData {
    val opened = Dates.addDays(Dates.today(), -400)
    return LedgerData(
        accounts = listOf(
            Account("cash", "Cash", AccountType.CASH, "BDT", 5_000_00, opened, sortOrder = 1, createdAt = 1),
            Account("bank", "City Bank", AccountType.BANK, "BDT", 80_000_00, opened, sortOrder = 2, createdAt = 2),
            Account("dollars", "Dollar account", AccountType.OTHER, "USD", 300_00, opened, sortOrder = 3, createdAt = 3),
        ),
        categories = listOf(
            Category("food", "Food", CategoryKind.EXPENSE, icon = "utensils", color = "orange", sortOrder = 1, createdAt = 1),
            Category("rent", "House rent", CategoryKind.EXPENSE, ExpenseScope.FAMILY, "house", "brown", sortOrder = 2, createdAt = 1),
            Category("salary", "Salary", CategoryKind.INCOME, icon = "briefcase", color = "green", sortOrder = 1, createdAt = 1),
        ),
        transactions = transactions.toList(),
    )
}

/** One recorded some days ago (or ahead, below zero), in whole paisa. */
internal fun recorded(
    id: String, type: EntryType = EntryType.EXPENSE, amount: Long, daysAgo: Long, account: String = "cash", category: String? = "food", scope: ExpenseScope? = ExpenseScope.PERSONAL, to: String? = null, toAmount: Long? = null,
    counted: Boolean = false, words: String = "", notes: String? = null, sms: String? = null, time: String? = null, rule: String? = null,
): Transaction {
    val plain = type != EntryType.EXPENSE && !counted
    return Transaction(
        id, type, amount, Dates.addDays(Dates.today(), -daysAgo), time, null, account, to, toAmount, if (type == EntryType.TRANSFER && !counted || type == EntryType.ADJUSTMENT) null else category,
        counted, if (plain) null else scope, words, notes, recurringId = rule, smsKey = sms, createdAt = System.currentTimeMillis() - daysAgo.coerceAtLeast(0) * 86_400_000L - 60_000L,
    )
}
