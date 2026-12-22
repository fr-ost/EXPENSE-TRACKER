package io.github.fr_ost.hisab.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Telephony
import androidx.core.content.ContextCompat
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.SmsFilter
import io.github.fr_ost.hisab.core.sms.Received
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Reading messages into the ledger: as they arrive, those missed while Hisab couldn't run, or the last 30 days. */
object SmsReading {
    /** The longest Hisab looks back into the inbox. */
    const val RECENT_DAYS = 30
    private const val DAY = 86_400_000L
    private const val MINUTE = 60_000L
    private const val MAX_RECENT = 1000

    /** How far a reading of the inbox is: messages dealt with, of how many; null when none is running. */
    data class Progress(val done: Int, val total: Int)

    private val running = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = running.asStateFlow()

    private val oneAtATime = Mutex()

    /** What came of a reading of the inbox. */
    data class Summary(val read: Int, val added: Int, val balances: Int, val existing: Int, val waiting: Int)

    fun allowed(context: Context): Boolean = listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    private val news = MutableStateFlow<Summary?>(null)

    /** What was read while Hisab was closed and has just been added, until the screens have said so (`told`). */
    val caughtUp: StateFlow<Summary?> = news.asStateFlow()

    fun told() {
        news.value = null
    }

    /** Read messages into the ledger, and say in a notification what was added or needs a look. */
    suspend fun read(app: HisabApplication, messages: List<IncomingSms>, notify: Boolean = true, progress: (Int) -> Unit = {}): List<Received> {
        val repository = app.repository
        repository.loaded()
        val outcomes = repository.receive(messages.map { it.copy(body = it.body.trim()) }, progress)
        if (notify) {
            val notifier = Notifier(app)
            notifier.added(outcomes)
            if (outcomes.any { it == Received.Review }) notifier.waiting(repository.waiting.value.size)
        }
        return outcomes
    }

    /**
     * Messages that came while Hisab couldn't run (the phone was off, or its
     * battery saver kept Hisab from starting): read from the inbox when the
     * app opens, while automatic reading is on.
     */
    suspend fun catchUp(app: HisabApplication) {
        val preferences = app.preferences
        if (!preferences.readsSms.value || !allowed(app) || app.repository.loaded().isEmpty()) return
        oneAtATime.withLock {
            val now = System.currentTimeMillis()
            val until = preferences.smsReadUntil
            // A little earlier than the last time: a message can take a moment to reach the inbox.
            val found = runCatching { inbox(app, maxOf(until - 10 * MINUTE, now - RECENT_DAYS * DAY)) }.getOrNull() ?: return
            // The person is looking at Hisab: its own screens say what came of it.
            val outcomes = read(app, found.map { it.message }, notify = false)
            val summary = summary(outcomes)
            if (summary.added + summary.balances > 0) news.value = summary
            val new = found.filterIndexed { index, _ -> outcomes[index] is Received.Added || outcomes[index] is Received.Balance }
            val late = late(new.map { it.arrived }, until, started = now - SystemClock.elapsedRealtime(), unlocked = preferences.unlockedAt, now)
            if (late > 0) preferences.lateSms.value += late
            preferences.smsReadUntil = now
        }
    }

    /**
     * How many messages Android should have handed to Hisab as they arrived,
     * and didn't: the phone was on, had been unlocked since it was `started`
     * (before that no app hears of messages), reading was on, and it wasn't
     * just now. Its battery saver then keeps Hisab from running. `unlocked`
     * is when Android last told Hisab that the phone is; a phone that holds
     * messages back often holds that back too.
     */
    internal fun late(arrived: List<Long>, readUntil: Long, started: Long, unlocked: Long, now: Long): Int {
        val from = maxOf(readUntil, if (unlocked >= started) unlocked else started + 10 * MINUTE)
        return arrived.count { it > from && it < now - 2 * MINUTE }
    }

    /** The last 30 days, because the person asked for them. */
    suspend fun readRecent(app: HisabApplication): Summary = oneAtATime.withLock {
        val now = System.currentTimeMillis()
        val messages = inbox(app, now - RECENT_DAYS * DAY)
        running.value = Progress(0, messages.size)
        try {
            val outcomes = read(app, messages.map { it.message }, notify = false) { running.value = Progress(it, messages.size) }
            app.preferences.smsReadUntil = now
            summary(outcomes)
        } finally {
            running.value = null
        }
    }

    private fun summary(outcomes: List<Received>) = Summary(
        read = outcomes.size,
        added = outcomes.count { it is Received.Added },
        balances = outcomes.count { it is Received.Balance },
        existing = outcomes.count { it is Received.Exists },
        waiting = outcomes.count { it == Received.Review },
    )

    /** A message in the phone's inbox, and when it got there: that can be long after it was sent (the phone was off). */
    private class InInbox(val message: IncomingSms, val arrived: Long)

    /** Bank and wallet messages about money since `since`, oldest first (needs READ_SMS). */
    private fun inbox(context: Context, since: Long): List<InInbox> {
        val columns = arrayOf(
            Telephony.TextBasedSmsColumns.ADDRESS,
            Telephony.TextBasedSmsColumns.BODY,
            Telephony.TextBasedSmsColumns.DATE,
            Telephony.TextBasedSmsColumns.DATE_SENT,
        )
        val found = mutableListOf<InInbox>()
        // The newest first, so a very full inbox still gives the latest ones.
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            columns,
            "${Telephony.TextBasedSmsColumns.DATE} >= ?",
            arrayOf(since.toString()),
            "${Telephony.TextBasedSmsColumns.DATE} DESC",
        )?.use { cursor ->
            while (cursor.moveToNext() && found.size < MAX_RECENT) {
                val sender: String? = cursor.getString(0)
                val body: String? = cursor.getString(1)
                if (sender != null && body != null && SmsFilter.reads(sender, body)) {
                    // When it was sent, as SmsReceiver has it (the phone may have been off); some phones leave that out.
                    val arrived = cursor.getLong(2)
                    val sent = cursor.getLong(3)
                    found += InInbox(IncomingSms(sender, body.trim(), if (sent in arrived - RECENT_DAYS * DAY..arrived) sent else arrived), arrived)
                }
            }
        }
        return found.asReversed()
    }
}
