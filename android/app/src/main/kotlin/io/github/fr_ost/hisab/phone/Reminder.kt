package io.github.fr_ost.hisab.phone

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Dates
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * The daily reminder, at the time the person chose. Said only on a day
 * nothing was recorded by hand yet; around that time rather than to the
 * minute, so the phone can sleep.
 */
object Reminder {
    fun schedule(context: Context) {
        val app = context.applicationContext as HisabApplication
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val time = app.preferences.reminder.value?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        if (time == null) {
            alarms.cancel(intent)
            return
        }
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone).atTime(time).atZone(zone).toInstant().toEpochMilli()
        val next = if (today > now + 30_000) today else LocalDate.now(zone).plusDays(1).atTime(time).atZone(zone).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
    }
}

/** The reminder's time has come, or the phone restarted (alarms don't survive that). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HisabApplication
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            app.preferences.unlockedAt = System.currentTimeMillis()
            Reminder.schedule(app)
            return
        }
        val pending = goAsync()
        app.scope.launch {
            try {
                val today = Dates.today()
                val live = app.repository.loaded().live()
                val recorded = live.transactions.any { it.smsKey == null && it.recurringId == null && Dates.local(it.createdAt).first == today }
                if (!recorded && live.accounts.isNotEmpty()) Notifier(app).reminder()
                Reminder.schedule(app)
            } finally {
                pending.finish()
            }
        }
    }
}
