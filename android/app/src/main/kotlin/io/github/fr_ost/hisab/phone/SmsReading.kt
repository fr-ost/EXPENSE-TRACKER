package io.github.fr_ost.hisab.phone

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.SmsFilter
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.sms.IgnoreReason
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsCheck
import io.github.fr_ost.hisab.core.sms.SmsSender
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Reading messages into the ledger: as they arrive, those missed while Hisab couldn't run, or the last 30 days. */
object SmsReading {
    /** The longest Hisab looks back into the inbox. */
    const val RECENT_DAYS = 30
    private const val DAY = 86_400_000L
    private const val MINUTE = 60_000L
    internal const val MAX_RECENT = 1_000
    private const val NOT_ALLOWED = "sms.notAllowed"

    /** So many messages that came late are worth a word: one alone can be chance (Hisab was just being updated). */
    const val LATE = 2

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

    private val recentRead = MutableStateFlow<Result<Summary>?>(null)

    /** What came of the last 30 days the person asked for, until it has been said (`toldRecent`): by then another page can be in front, or this one again after a rotation. */
    val recent: StateFlow<Result<Summary>?> = recentRead.asStateFlow()

    fun toldRecent() {
        recentRead.value = null
    }

    /** Read the last 30 days, whatever becomes of the page they were asked for on. */
    fun askRecent(app: HisabApplication) {
        app.scope.launch {
            val outcome = runCatching { readRecent(app) }
            // Nothing is said about a ledger that was erased meanwhile.
            if (app.repository.data.value?.isEmpty() != true) recentRead.value = outcome
        }
    }

    /** Read messages into the ledger, and say in a notification what was added or needs a look. Throws when the phone has no room for them. */
    suspend fun read(app: HisabApplication, messages: List<IncomingSms>, notify: Boolean = true, progress: (Int) -> Unit = {}): List<Received> {
        val repository = app.repository
        if (!repository.ready()) throw IOException("This phone doesn't give Hisab its records.")
        // Hisab may have been in memory since yesterday: the entries, the widget and the budgets are today's.
        repository.newDay()
        val outcomes = repository.receive(messages.map { it.copy(body = it.body.trim()) }, progress)
        // Nothing is said about a ledger that was erased meanwhile.
        if (notify && !repository.loaded().isEmpty()) {
            val notifier = Notifier(app)
            notifier.added(outcomes)
            if (outcomes.any { it == Received.Review }) notifier.waiting(repository.waiting.value.size)
        }
        return outcomes
    }

    /** When a message came: when it was sent, for a phone that was off then; when it arrived, if the sender's time can't be right. */
    fun moment(sent: Long, arrived: Long): Long = if (sent in arrived - RECENT_DAYS * DAY..arrived) sent else arrived

    /**
     * The same for a message that has just come, on a phone whose date may be
     * wrong. After an empty battery it can start long ago: where Hisab has
     * seen a later day on it than today, the network's time is the right one.
     * So it is where it goes on from when Hisab last looked, and today is
     * months after that: somebody has set the date ahead.
     */
    fun moment(app: HisabApplication, sent: Long, now: Long): Long {
        val seen = app.preferences.smsReadUntil
        return if (minOf(sent, seen) > now + DAY || (seen in 1..sent && sent <= now)) sent else moment(sent, now)
    }

    /**
     * Messages that have just come. They are stored before the ledger is
     * opened, so none is lost when Android stops Hisab meanwhile (a receiver
     * has a few seconds, and a slow phone needs some of them to read a large
     * ledger). What isn't read now, SmsJob reads a little later.
     */
    suspend fun arrived(app: HisabApplication, messages: List<IncomingSms>) {
        val worth = messages.filter { concerns(app, it) }
        if (worth.isEmpty()) return
        app.store.arrive(worth)
        SmsJob.schedule(app)
        readArrived(app)
    }

    /**
     * Whether a message can matter at all. Advertising, reminders and shops'
     * own receipts don't, whatever is in the ledger (SmsImport.receive drops
     * them too), and many come every day: Hisab isn't even opened for them.
     */
    internal fun concerns(app: HisabApplication, message: IncomingSms): Boolean {
        val preferences = app.preferences
        if (preferences.ignores(message.sender)) return false
        return runCatching {
            val sender = SmsSender(message.sender, preferences.trustedFor(message.sender))
            val (date, time) = Dates.local(message.receivedAt)
            val parsed = SmsCheck.read(message.body.trim(), Dates.today(), ReceivedAt(date, time), sender)
            if (parsed.ignored != null) parsed.ignored == IgnoreReason.NO_AMOUNT && parsed.balance != null
            else SmsCheck.concerns(parsed, sender)
        }.getOrDefault(true)
    }

    /** Read what has come and isn't read yet; reading one twice adds nothing twice. Returns what came of each. */
    suspend fun readArrived(app: HisabApplication, notify: Boolean = true): List<Received> = oneAtATime.withLock {
        val outcomes = mutableListOf<Received>()
        while (true) {
            val arrived = app.store.arrived()
            if (arrived.isEmpty()) break
            // Switched off since they came: they aren't read any more.
            if (app.preferences.readsSms.value) outcomes += read(app, arrived.map { it.message }, notify)
            app.store.read(arrived)
        }
        SmsJob.cancel(app)
        outcomes
    }

    /**
     * Messages that came while Hisab couldn't run (the phone was off, or its
     * battery saver kept Hisab from starting): read from the inbox when the
     * app opens, while automatic reading is on.
     */
    suspend fun catchUp(app: HisabApplication) {
        // The person is looking at Hisab: its own screens say what came of it.
        val outcomes = readArrived(app, notify = false) + readMissed(app)
        val summary = summary(outcomes)
        if (summary.added + summary.balances > 0 && !app.repository.loaded().isEmpty()) news.value = summary
    }

    /**
     * Read messages as they arrive from now on. What came earlier is read only
     * when the person asks for it; but where reading was on and Android had
     * taken the permission back, what came meanwhile is caught up on.
     */
    fun turnOn(app: HisabApplication) {
        if (app.preferences.readsSms.value) {
            app.scope.launch { runCatching { catchUp(app) }.onFailure { Log.e("Hisab", "What came meanwhile wasn't read", it) } }
        } else {
            app.preferences.smsReadUntil = System.currentTimeMillis()
            app.preferences.readsSms.value = true
        }
    }

    /** What is in the inbox since it was last read. */
    private suspend fun readMissed(app: HisabApplication): List<Received> = oneAtATime.withLock {
        val preferences = app.preferences
        // Asked only now: everything may have been erased while this waited.
        if (!preferences.readsSms.value || app.repository.loaded().isEmpty()) return emptyList()
        if (!allowed(app)) {
            // Android took the permission back: what comes now is missed for that, not because the phone stops Hisab.
            preferences.remember(NOT_ALLOWED, "1")
            return emptyList()
        }
        val now = System.currentTimeMillis()
        val until = preferences.smsReadUntil
        // Version 2 read messages as they came and didn't note until when: from here on, not from 30 days ago.
        val found = if (until == 0L) emptyList() else {
            // A little earlier than the last time: a message can take a moment to reach the inbox.
            // A time still to come was noted with the clock set wrong.
            val since = if (until > now) now - RECENT_DAYS * DAY else maxOf(until - 10 * MINUTE, now - RECENT_DAYS * DAY)
            runCatching { inbox(app, since) }.getOrNull() ?: return emptyList()
        }
        val outcomes = if (found.isEmpty()) emptyList() else read(app, found.map { it.message }, notify = false)
        // Erased meanwhile: nothing is remembered from before that.
        if (!app.repository.loaded().isEmpty()) {
            val new = found.filterIndexed { index, _ -> outcomes[index].isNew }
            val late = late(new.map { it.arrived }, until, started = now - SystemClock.elapsedRealtime(), unlocked = preferences.unlockedAt, now)
            if (late > 0 && preferences.recall(NOT_ALLOWED) == null) preferences.lateSms.value += late
            preferences.remember(NOT_ALLOWED, null)
            preferences.smsReadUntil = now
        }
        outcomes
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
            if (!app.repository.loaded().isEmpty()) app.preferences.smsReadUntil = now
            summary(outcomes)
        } finally {
            running.value = null
        }
    }

    /** Do what no reading of messages may come into: after the one under way, before the next. */
    suspend fun betweenReadings(act: () -> Unit) = oneAtATime.withLock { act() }

    private fun summary(outcomes: List<Received>) = Summary(
        read = outcomes.size,
        added = outcomes.count { it is Received.Added },
        balances = outcomes.count { it is Received.Balance && it.isNew },
        existing = outcomes.count { it is Received.Exists || (it is Received.Balance && !it.isNew) },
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
        val now = System.currentTimeMillis()
        var later = 0
        // The newest first, so a very full inbox still gives the latest ones.
        val answer = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            columns,
            "${Telephony.TextBasedSmsColumns.DATE} >= ?",
            arrayOf(since.toString()),
            "${Telephony.TextBasedSmsColumns.DATE} DESC",
        ) ?: throw IOException("This phone's inbox didn't answer. Try again in a moment.") // Not an empty one: what is in it would never be read.
        answer.use { cursor ->
            while (cursor.moveToNext() && found.size < MAX_RECENT) {
                val sender: String? = cursor.getString(0)
                val body: String? = cursor.getString(1)
                if (sender != null && body != null && SmsFilter.reads(sender, body)) {
                    // When it was sent, as SmsReceiver has it; some phones leave that out.
                    val arrived = cursor.getLong(2)
                    val sent = cursor.getLong(3)
                    if (arrived > now + DAY && (sent == 0L || sent > now + DAY)) later++
                    // Not later than now: it came while the date was set too far ahead.
                    found += InInbox(IncomingSms(sender, body.trim(), moment(sent, minOf(arrived, now))), arrived)
                }
            }
        }
        // Most of them later than now: a battery that was empty has set the clock far back. Everything
        // in the inbox would be new, and dated wrong; it is read once the date is right.
        if (later > found.size / 2) throw IOException("This phone's date is wrong. Set it right, then try again.")
        return found.asReversed()
    }
}

/** Reads the messages there wasn't time for when they came: Android stopped Hisab, or the phone was full. */
class SmsJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as HisabApplication
        app.scope.launch { jobFinished(params, runCatching { SmsReading.readArrived(app) }.isFailure) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB = 8

        internal fun schedule(context: Context) {
            val job = JobInfo.Builder(JOB, ComponentName(context, SmsJob::class.java)).setMinimumLatency(30_000L).setOverrideDeadline(5 * 60_000L).setPersisted(true).build()
            runCatching { context.getSystemService(JobScheduler::class.java)?.schedule(job) }
        }

        internal fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB)
        }
    }
}
