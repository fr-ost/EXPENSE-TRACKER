package io.github.fr_ost.hisab.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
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
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.data.Outcome

/**
 * What Hisab tells the person while it isn't open: each transaction it added
 * from an SMS (with a way to take it back), how many messages wait for a
 * look, a budget that is nearly used up, and the evening's reminder. With a
 * lock on Hisab, or its amounts hidden, no amounts or names are in them
 * unless the person wants that; and with a lock nothing can be taken back
 * from here, since whoever holds the phone could.
 */
class Notifier(context: Context) {
    private val context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)
    private val system = this.context.getSystemService(NotificationManager::class.java)

    /** Only who can open Hisab may see and change what is in it. */
    private val locks: Boolean = (this.context as HisabApplication).lock.method != AppLock.Method.NONE

    /** Say what happened, but not how much or with whom. */
    private val discreet: Boolean = (this.context as HisabApplication).preferences.let { it.hideAmounts.value || (locks && !it.notifyDetails.value) }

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
        val added = outcomes.filter { it.isNew }
        if (added.isEmpty()) return
        // Android shows fifty of one app and drops what comes after them, a budget and the reminder too: the oldest go.
        system.activeNotifications.filter { it.id >= FIRST_ADDED }.sortedByDescending { it.postTime }.drop(KEPT).forEach { manager.cancel(it.id) }
        if (added.size > 3) {
            val balances = added.count { it is Received.Balance }
            val title = when (balances) {
                0 -> "${added.size} transactions added from SMS"
                added.size -> "$balances balances updated from SMS"
                else -> "${Words.count(added.size - balances, "transaction")} and ${Words.count(balances, "balance")} added from SMS"
            }
            val lines = NotificationCompat.InboxStyle().setBigContentTitle(title)
            added.take(6).forEach { lines.addLine(if (it is Received.Added) it.title else (it as Received.Balance).title) }
            val notification = base(ADDED, title, null, if (balances == added.size) OPEN_ACCOUNTS else OPEN_ACTIVITY, hidden = title)
            post(idOf(added.last()), (if (discreet) notification else notification.setStyle(lines)).setGroup(ADDED).build())
        } else {
            for (outcome in added) {
                val id = idOf(outcome)
                val notification = when (outcome) {
                    is Received.Added -> base(ADDED, outcome.title, outcome.detail.ifEmpty { null }, outcome.ids.firstOrNull()?.let { "entry:$it" } ?: OPEN_ACTIVITY, "A transaction was added from an SMS")
                        .apply { if (!locks) addAction(undo(id, outcome.ids)) }
                    is Received.Balance -> base(ADDED, outcome.title, outcome.detail.ifEmpty { null }, OPEN_ACCOUNTS, "A balance was updated from an SMS")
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

    /** What this one told of was taken back: it goes, and with the last of them the one that stands for them all. */
    fun undone(id: Int) {
        manager.cancel(id)
        // Android may still list the one that is just going.
        if (system.activeNotifications.none { it.id >= FIRST_ADDED && it.id != id }) manager.cancel(SUMMARY)
    }

    /** Hisab is open: what it added, the budgets and the reminder are in front of the person. Messages still wait. */
    fun seen() = system.activeNotifications.filter { it.id != WAITING }.forEach { manager.cancel(it.id) }

    /** Hisab has a lock now, or hides its amounts: what was said before that with amounts and names goes. */
    fun hush() {
        if (!discreet) return
        val gone = system.activeNotifications.filter { it.notification.publicVersion != null }.map { it.id }
        gone.forEach { manager.cancel(it) }
        if (gone.isNotEmpty() && system.activeNotifications.none { it.id >= FIRST_ADDED && it.id !in gone }) manager.cancel(SUMMARY)
    }

    /** Nothing Hisab has said stays. */
    fun clear() = manager.cancelAll()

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

    fun budget(id: Int, title: String, detail: String) = post(id, base(BUDGETS, title, detail, OPEN_BUDGETS, "One of your budgets is nearly or fully used").build())

    fun reminder() = post(REMIND, base(REMINDER, "Record today's spending", "A minute now keeps your balances right.", OPEN_NEW).build())

    private fun undo(notification: Int, ids: List<String>): NotificationCompat.Action {
        val intent = PendingIntent.getBroadcast(
            context,
            notification,
            Intent(context, UndoReceiver::class.java).putExtra(UndoReceiver.NOTIFICATION, notification).putExtra(UndoReceiver.ENTRIES, ids.toTypedArray()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Tapped on a locked phone, Android has it unlocked first (before Android 12 UndoReceiver looks).
        return NotificationCompat.Action.Builder(0, "Undo", intent).setAuthenticationRequired(true).build()
    }

    /** `hidden`: what it says where amounts and names must not show; null for one that gives nothing away. */
    private fun base(channel: String, title: String, detail: String?, open: String, hidden: String? = null): NotificationCompat.Builder {
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.emerald))
            .setContentIntent(MainActivity.pending(context, open))
            .setAutoCancel(true)
            .setCategory(if (channel == REMINDER) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
        if (hidden == null) return builder.setContentTitle(title).setContentText(detail)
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
        private const val KEPT = 20
    }
}

/** "Undo" on a notification: the entries made from that message go again, whatever they have become. Hisab needn't be open. */
class UndoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HisabApplication
        // Hisab has a lock since, or the phone's own lock screen shows the button to anyone: it is for whoever can open them.
        if (app.lock.method != AppLock.Method.NONE || (Build.VERSION.SDK_INT < 31 && app.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true)) return
        val ids = intent.getStringArrayExtra(ENTRIES)?.toList().orEmpty()
        val notification = intent.getIntExtra(NOTIFICATION, 0)
        // Where it can't be done (the phone is full), the notification stays, to be tapped again.
        work(app) { if (app.repository.ready() && app.repository.removeEntries(ids) is Outcome.Done) Notifier(app).undone(notification) }
    }

    companion object {
        const val NOTIFICATION = "notification"
        const val ENTRIES = "entries"
    }
}
