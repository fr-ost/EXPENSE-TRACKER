package io.github.fr_ost.hisab.phone

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.BalanceTotals
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import java.time.LocalDate
import java.time.ZoneId

/**
 * Hisab on the home screen: the total balance, what this month's spending
 * comes to, and a button for a new transaction. Anyone can see a home
 * screen, so with an app lock (or hidden amounts) it shows dots instead of
 * amounts. It follows every change, and midnight.
 */
class HomeWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        // Without an action it is Hisab's own alarm: a new day has begun.
        if (intent.action == null) refresh(this, context.applicationContext as HisabApplication) else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(this, context.applicationContext as HisabApplication)

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(midnight(context))
    }

    companion object {
        /** Work it out anew, for a receiver: another day, another time zone, a widget just placed. */
        fun refresh(receiver: BroadcastReceiver, app: HisabApplication) {
            if (idsOf(app).isEmpty()) return
            receiver.work(app) {
                if (!app.repository.ready()) return@work
                app.repository.newDay()
                update(app)
            }
        }

        /** Always as of now, and one at a time: a change that comes in between must not be painted over with what was before it. */
        @Synchronized
        fun update(app: HisabApplication) {
            val ids = idsOf(app)
            if (ids.isEmpty()) return
            val book = app.repository.bookNow()
            val hidden = book.hidden || app.lock.method != AppLock.Method.NONE
            val shown = if (hidden) Book(book.all, book.today, hidden = true) else book
            val views = RemoteViews(app.packageName, R.layout.widget)
            val empty = book.live.accounts.isEmpty()
            views.setViewVisibility(R.id.widget_label, if (empty) View.GONE else View.VISIBLE)
            views.setTextViewText(R.id.widget_total, if (empty) app.getString(R.string.app_name) else shown.money(BalanceTotals.of(book.summaries, book.fx).total))
            views.setContentDescription(R.id.widget_total, if (hidden && !empty) "Hidden" else null)
            val spent = book.analytics.periodSummary(Dates.monthStart(book.month), Dates.monthEnd(book.month), book.fx).expenses
            views.setTextViewText(
                R.id.widget_month,
                if (empty) "Add your first account" else "${shown.money(spent, sign = Money.Sign.NEVER)} spent in ${Words.month(book.month).substringBefore(' ')}",
            )
            views.setOnClickPendingIntent(R.id.widget, MainActivity.pending(app, "overview"))
            views.setOnClickPendingIntent(R.id.widget_add, MainActivity.pending(app, "new"))
            AppWidgetManager.getInstance(app).updateAppWidget(ids, views)
            // The day's change is shown when the phone is next used: it isn't woken for it.
            val zone = ZoneId.systemDefault()
            val tomorrow = LocalDate.parse(book.today).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            app.getSystemService(AlarmManager::class.java)?.setWindow(AlarmManager.RTC, tomorrow, 10 * 60_000L, midnight(app))
        }

        /** The widgets there are; a phone without a home screen has none. */
        private fun idsOf(context: Context): IntArray =
            AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, HomeWidget::class.java)) ?: IntArray(0)

        private fun midnight(context: Context): PendingIntent =
            PendingIntent.getBroadcast(context, 0, Intent(context, HomeWidget::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
