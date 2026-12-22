package io.github.fr_ost.hisab.phone

import android.content.Context
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.BudgetLine
import io.github.fr_ost.hisab.core.BudgetStatus
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import kotlin.math.floor

/** Says once in a month when a budget reaches 80%, and once when it is used up. */
object Alerts {
    fun check(app: HisabApplication, book: Book) {
        for (line in lines(book)) {
            val level = levelOf(line)
            // Back under (an entry deleted, a higher budget): it may be said again.
            val said = note(app, book, line, level)
            if (level > said && app.preferences.budgetAlerts.value) say(app, book, line, level)
        }
    }

    /** What has been reached so far counts as said (alerts turned on, a backup about to be restored). */
    fun reset(context: Context, book: Book? = (context.applicationContext as HisabApplication).repository.book.value) {
        val app = context.applicationContext as HisabApplication
        if (book != null) for (line in lines(book)) note(app, book, line, levelOf(line))
    }

    private fun lines(book: Book): List<BudgetLine> = if (book.live.budgets.isEmpty()) emptyList() else book.analytics.budgets(book.month, book.fx)

    private fun levelOf(line: BudgetLine): Int = when (line.status) {
        BudgetStatus.WARNING -> 80
        BudgetStatus.REACHED, BudgetStatus.OVER -> 100
        else -> 0
    }

    /** Remember the level this month's budget has reached; returns the one remembered before. */
    private fun note(app: HisabApplication, book: Book, line: BudgetLine, level: Int): Int {
        val key = "budgetAlert.${line.scope.name}"
        val before = app.preferences.recall(key)
        val said = before?.split(' ')?.takeIf { it.size == 2 && it[0] == book.month }?.get(1)?.toIntOrNull() ?: 0
        if (level != said) app.preferences.remember(key, "${book.month} $level")
        return said
    }

    private fun say(app: HisabApplication, book: Book, line: BudgetLine, level: Int) {
        val budget = line.budget ?: return
        val settings = book.settings
        fun money(value: Long) = Money.format(value, settings.baseCurrency, settings.numberFormat)
        val name = Words.scope(line.scope)
        val detail = "${money(line.spent)} of ${money(budget)} for ${Words.month(book.month)}"
        val title = if (level == 80) "$name budget is ${Money.percent(floor(line.percent), 0)} used" else if (line.spent > budget) "$name budget is over by ${money(line.spent - budget)}" else "$name budget is used up"
        Notifier(app).budget(10 + line.scope.ordinal, title, detail)
    }
}
