package io.github.fr_ost.hisab.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.sms.Received
import kotlinx.coroutines.launch

/**
 * What Hisab tells the person while it isn't open: each transaction it added
 * from an SMS (with a way to take it back), how many messages wait for a
 * look, a budget that is nearly used up, and the evening's reminder. With a
 * lock on Hisab, or its amounts hidden, no amounts or names are in them
 * unless the person wants that.
 */
class Notifier(context: Context) {
    private val context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)
    private val system = this.context.getSystemService(NotificationManager::class.java)

    /** Say what happened, but not how much or with whom. */
    private val discreet: Boolean = (this.context as HisabApplication).let {
        it.preferences.hideAmounts.value || (it.lock.method != AppLock.Method.NONE && !it.preferences.notifyDetails.value)
    }

    init {
        fun channel(id: String, name: String, about: String) = NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT).apply { description = about }
        system.createNotificationChannels(
            listOf(
                channel(ADDED, "Added from SMS", "Each transaction Hisab adds from a bank or wallet SMS."),
                channel(ATTENTION, "Needs a look", "Messages Hisab couldn't add by itself."),
                channel(BUDGETS, "Budgets", "When a month's budget is nearly or fully used."),
                channel(REMINDER, "Daily reminder", "A reminder to record the day's spending, at the time you choose."),
            ),
        )
    }

    fun allowed(): Boolean = manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun added(outcomes: List<Received>) {
        val added = outcomes.filter { it is Received.Added || it is Received.Balance }
        if (added.isEmpty()) return
        if (added.size > 3) {
            val title = "${added.size} transactions added from SMS"
            val lines = NotificationCompat.InboxStyle().setBigContentTitle(title)
            added.take(6).forEach { lines.addLine(if (it is Received.Added) it.title else (it as Received.Balance).title) }
            val notification = base(ADDED, title, null, OPEN_ACTIVITY).setGroup(ADDED)
            post(idOf(added.last()), (if (discreet) notification else notification.setStyle(lines)).build())
        } else {
            for (outcome in added) {
                val id = idOf(outcome)
                val notification = when (outcome) {
                    is Received.Added -> base(ADDED, outcome.title, outcome.detail.ifEmpty { null }, outcome.ids.firstOrNull()?.let { "entry:$it" } ?: OPEN_ACTIVITY)
                        .addAction(0, "Undo", undo(id, outcome.ids))
                    is Received.Balance -> base(ADDED, outcome.title, outcome.detail.ifEmpty { null }, OPEN_ACCOUNTS)
                    else -> continue
                }
                post(id, notification.setGroup(ADDED).build())
            }
        }
        // Android shows this one in place of several, folded together.
        post(SUMMARY, base(ADDED, "Added from SMS", null, OPEN_ACTIVITY).setGroup(ADDED).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN).build())
    }

    /** The same message always has the same notification. */
    private fun idOf(outcome: Received): Int = FIRST_ADDED + (outcome.records.firstOrNull()?.id.hashCode() and 0x3fffffff)

    /** Hisab is open: what it added is in front of the person. */
    fun seen() = system.activeNotifications.filter { it.id == SUMMARY || it.id >= FIRST_ADDED }.forEach { manager.cancel(it.id) }

    /** Messages wait on Import SMS, and new ones have joined them. */
    fun waiting(count: Int) {
        if (count > 0) post(WAITING, waitingNotification(count).build())
    }

    /** Some were dealt with in Hisab: the notification, if it is still there, says so without a sound. */
    fun stillWaiting(count: Int) {
        if (system.activeNotifications.none { it.id == WAITING }) return
        if (count > 0) post(WAITING, waitingNotification(count).setSilent(true).build()) else manager.cancel(WAITING)
    }

    private fun waitingNotification(count: Int) =
        base(ATTENTION, if (count == 1) "1 SMS needs a look" else "$count SMS need a look", "Hisab couldn't add ${if (count == 1) "it" else "them"} by itself. Tap to review.", OPEN_SMS)

    fun budget(id: Int, title: String, detail: String) = post(id, base(BUDGETS, title, detail, OPEN_BUDGETS).build())

    fun reminder() = post(REMIND, base(REMINDER, "Record today's spending", "A minute now keeps your balances right.", OPEN_NEW).build())

    private fun undo(notification: Int, ids: List<String>): PendingIntent = PendingIntent.getBroadcast(
        context,
        notification,
        Intent(context, UndoReceiver::class.java).putExtra(UndoReceiver.NOTIFICATION, notification).putExtra(UndoReceiver.ENTRIES, ids.toTypedArray()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun base(channel: String, title: String, detail: String?, open: String): NotificationCompat.Builder {
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.emerald))
            .setContentIntent(MainActivity.pending(context, open))
            .setAutoCancel(true)
            .setCategory(if (channel == REMINDER) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
        // The reminder and the count of messages give nothing away.
        if (channel == REMINDER || channel == ATTENTION) return builder.setContentTitle(title).setContentText(detail)
        val hidden = if (channel == ADDED) "A transaction was added from an SMS" else "One of your budgets is nearly or fully used"
        if (discreet) return builder.setContentTitle(hidden)
        // What a locked phone shows instead, when its owner hides sensitive notifications there.
        val public = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification).setContentTitle(hidden).build()
        return builder.setContentTitle(title).setContentText(detail).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
    }

    /** Without permission to notify (Android 13 and later), nothing is shown. */
    @SuppressLint("MissingPermission")
    private fun post(id: Int, notification: Notification) {
        if (allowed()) manager.notify(id, notification)
    }

    companion object {
        const val OPEN_SMS = "sms"
        const val OPEN_ACTIVITY = "activity"
        const val OPEN_ACCOUNTS = "accounts"
        const val OPEN_BUDGETS = "budgets"
        const val OPEN_NEW = "new"
        private const val ADDED = "added"
        private const val ATTENTION = "attention"
        private const val BUDGETS = "budgets"
        private const val REMINDER = "reminder"
        private const val WAITING = 1
        private const val REMIND = 2
        private const val SUMMARY = 3
        private const val FIRST_ADDED = 100
    }
}

/** "Undo" on a notification: the entries made from that message go again. */
class UndoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HisabApplication
        val ids = intent.getStringArrayExtra(ENTRIES)?.toList().orEmpty()
        NotificationManagerCompat.from(context).cancel(intent.getIntExtra(NOTIFICATION, 0))
        val pending = goAsync()
        app.scope.launch {
            try {
                app.repository.loaded()
                app.repository.removeEntries(ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val NOTIFICATION = "notification"
        const val ENTRIES = "entries"
    }
}
