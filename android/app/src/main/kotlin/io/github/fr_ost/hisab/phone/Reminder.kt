package io.github.fr_ost.hisab.phone

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Dates
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The daily reminder, at the time the person chose. Said only on a day
 * nothing was recorded by hand yet; around that time rather than to the
 * minute, so the phone can sleep.
 */
object Reminder {
    /** Set it for the next time it is due, or not at all when it is off. */
    fun schedule(context: Context) {
        val app = context.applicationContext as HisabApplication
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        fun alarm(kind: Int) = PendingIntent.getBroadcast(app, kind, Intent(app, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val time = timeOf(app)
        if (time == null) {
            alarms.cancel(alarm(SOON))
            alarms.cancel(alarm(ASLEEP))
            return
        }
        val next = next(time, ZoneId.systemDefault(), System.currentTimeMillis())
        // Within a quarter of an hour. A phone in deep sleep holds that one back; the second gets
        // through then, but alone it could be hours late. Whichever comes first sets both anew.
        alarms.setWindow(AlarmManager.RTC_WAKEUP, next, 15 * 60_000L, alarm(SOON))
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm(ASLEEP))
    }

    /** The next moment it is this time of the day there; where the clocks skip that hour, the hour after. */
    internal fun next(time: LocalTime, zone: ZoneId, now: Long): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(day: LocalDate) = day.atTime(time).atZone(zone).toInstant().toEpochMilli()
        return at(today).takeIf { it > now } ?: at(today.plusDays(1))
    }

    internal fun timeOf(app: HisabApplication): LocalTime? = app.preferences.reminder.value?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    private const val SOON = 0
    private const val ASLEEP = 1
}

/** The reminder's time has come; or the phone was started, or its clock or time zone changed, which move that time. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HisabApplication
        // First of all: whatever goes wrong now, it comes again tomorrow.
        Reminder.schedule(app)
        when (intent.action) {
            null -> work(app) { remind(app) }
            Intent.ACTION_BOOT_COMPLETED -> unlocked(app)
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> HomeWidget.refresh(this, app)
        }
    }

    /** From Android 15 on this is also said when Hisab is opened after the phone had stopped it; the phone was unlocked long before then. */
    private fun unlocked(app: HisabApplication) {
        val now = System.currentTimeMillis()
        if (app.preferences.unlockedAt !in now - SystemClock.elapsedRealtime()..now) app.preferences.unlockedAt = now
    }

    private suspend fun remind(app: HisabApplication) {
        val time = Reminder.timeOf(app) ?: return
        // It can come a little late: past midnight it is still about the day before.
        val today = Dates.today()
        val day = if (LocalTime.now() < time) Dates.addDays(today, -1) else today
        // Once a day at this time, though two alarms are set for it.
        if (app.preferences.recall(SAID) == "$day $time" || !app.repository.ready()) return
        app.preferences.remember(SAID, "$day $time")
        val live = app.repository.loaded().live()
        val recorded = live.transactions.any { it.smsKey == null && it.recurringId == null && Dates.local(it.createdAt).first == day }
        if (!recorded && live.accounts.isNotEmpty()) Notifier(app).reminder()
    }

    private companion object {
        const val SAID = "reminder.said"
    }
}
