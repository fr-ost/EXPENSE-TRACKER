package io.github.fr_ost.hisab.phone

import android.content.Context
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.BudgetStatus
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book

/** Says once in a month when a budget reaches 80%, and once when it is used up. */
object Alerts {
    fun check(app: HisabApplication, book: Book) {
        val preferences = app.preferences
        if (book.live.budgets.isEmpty()) return
        for (line in book.analytics.budgets(book.month, book.fx)) {
            val level = when (line.status) {
                BudgetStatus.WARNING -> 80
                BudgetStatus.REACHED, BudgetStatus.OVER -> 100
                else -> 0
            }
            val key = "budgetAlert.${line.scope.name}"
            val given = preferences.recall(key)?.split(' ')?.takeIf { it.size == 2 && it[0] == book.month }?.get(1)?.toIntOrNull() ?: 0
            if (level <= given) {
                // Back under (an entry deleted, a higher budget): it may be said again.
                if (level < given) preferences.remember(key, "${book.month} $level")
                continue
            }
            preferences.remember(key, "${book.month} $level")
            if (!preferences.budgetAlerts.value) continue
            val settings = book.settings
            fun money(value: Long) = Money.format(value, settings.baseCurrency, settings.numberFormat)
            val name = Words.scope(line.scope)
            val budget = line.budget ?: continue
            val detail = "${money(line.spent)} of ${money(budget)} for ${Words.month(book.month)}"
            val title = if (level == 80) "$name budget is ${Money.percent(line.percent ?: 0.0, 0)} used" else if (line.spent > budget) "$name budget is over by ${money(line.spent - budget)}" else "$name budget is used up"
            Notifier(app).budget(10 + line.scope.ordinal, title, detail)
        }
    }

    /** What has been reached so far counts as said (alerts turned on, a backup restored). */
    fun reset(context: Context) {
        val app = context.applicationContext as HisabApplication
        for (scope in io.github.fr_ost.hisab.core.ExpenseScope.entries) app.preferences.remember("budgetAlert.${scope.name}", null)
    }
}
