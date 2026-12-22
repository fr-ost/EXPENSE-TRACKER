package io.github.fr_ost.hisab.phone

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import kotlinx.coroutines.launch

/**
 * Hisab on the home screen: the total balance, what this month's spending
 * comes to, and a button for a new entry. Anyone can see a home screen, so
 * with an app lock (or hidden amounts) it shows dots instead of amounts.
 */
class HomeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as HisabApplication
        val pending = goAsync()
        app.scope.launch {
            try {
                app.repository.loaded()
                update(app, app.repository.book.value ?: Book(app.repository.loaded(), Dates.today()).prepare())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun update(app: HisabApplication, book: Book) {
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, HomeWidget::class.java))
            if (ids.isEmpty()) return
            val hidden = book.hidden || app.lock.method != AppLock.Method.NONE
            val shown = if (hidden) Book(book.all, book.today, hidden = true) else book
            val views = RemoteViews(app.packageName, R.layout.widget)
            val empty = book.live.accounts.isEmpty()
            val total = book.summaries.sumOf { book.fx.convert(it.balance, it.account.currency) ?: 0L }
            views.setTextViewText(R.id.widget_total, if (empty) app.getString(R.string.app_name) else shown.money(total))
            val spent = book.analytics.periodSummary(Dates.monthStart(book.month), Dates.monthEnd(book.month), book.fx).expenses
            views.setTextViewText(
                R.id.widget_month,
                if (empty) "Add your first account" else "${shown.money(spent, sign = Money.Sign.NEVER)} spent in ${Words.month(book.month).substringBefore(' ')}",
            )
            views.setOnClickPendingIntent(R.id.widget, MainActivity.pending(app, "overview"))
            views.setOnClickPendingIntent(R.id.widget_add, MainActivity.pending(app, "new"))
            manager.updateAppWidget(ids, views)
        }
    }
}
