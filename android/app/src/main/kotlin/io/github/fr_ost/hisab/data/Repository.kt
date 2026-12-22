package io.github.fr_ost.hisab.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.util.Log
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EditError
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.SyncClock
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.erased
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsCheck
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsItem
import io.github.fr_ost.hisab.core.sms.SmsResult
import io.github.fr_ost.hisab.core.sms.SmsSender
import io.github.fr_ost.hisab.core.sms.SmsStatus
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What takes a change back: the records it touched as they were before (new ones as deleted). */
class Undo internal constructor(internal val before: List<Synced>)

/** What came of an edit: done (and how to take it back), or why not and which field to point at. */
sealed interface Outcome {
    class Done(val undo: Undo) : Outcome
    data class Refused(val message: String, val field: String? = null) : Outcome
}

/**
 * The ledger for the screens: read once from the phone's storage, then kept
 * in memory and changed only through `edit`, which stamps each changed record
 * (when, and on which phone) and writes it before the screens see it.
 */
class Repository(context: Context, val preferences: Preferences) {
    private val store = Store(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val device get() = preferences.device

    private val clock = SyncClock()
    private val state = MutableStateFlow<LedgerData?>(null)

    /** The ledger, deleted records included; null until it has been read. */
    val data: StateFlow<LedgerData?> = state.asStateFlow()

    private val day = MutableStateFlow(Dates.today())

    /** The ledger with its balances and totals, as the screens read it; null until it is ready. */
    val book: StateFlow<Book?> = combine(state, day, preferences.hideAmounts.flow) { data, today, hidden -> data?.let { Book(it, today, hidden).prepare() } }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val inbox = MutableStateFlow<List<WaitingSms>>(emptyList())

    /** Bank and wallet messages waiting for the person on Import SMS, newest first. */
    val waiting: StateFlow<List<WaitingSms>> = inbox.asStateFlow()

    private var skipped: Set<String> = emptySet()

    private val missing = MutableStateFlow(0)

    /** Records on this phone that couldn't be read: they are kept, but the screens don't have them. */
    val unreadable: StateFlow<Int> = missing.asStateFlow()

    private val trouble = MutableStateFlow<String?>(null)

    /** Why the phone wouldn't give the records at all (its storage is full or failing), or null. */
    val problem: StateFlow<String?> = trouble.asStateFlow()

    private val held = MutableStateFlow<Recurrings.Due?>(null)

    /** Recurring entries so long overdue that the person is asked before they are added (see `newDay`). */
    val overdue: StateFlow<Recurrings.Due?> = held.asStateFlow()

    /** Called after every change to the ledger (the backup, the widget and budget alerts follow it). */
    var onChange: () -> Unit = {}

    init {
        open()
    }

    /** Read everything from the phone's storage (again, after a problem). */
    fun open() {
        scope.launch {
            try {
                // Damaged records are set aside by the first attempt (Store); the second starts afresh.
                val loaded = runCatching { store.load() }.getOrElse { store.load() }
                val data = loaded.data
                clock.observe(data.latestStamp())
                inbox.value = store.waiting()
                skipped = store.skipped()
                missing.value = loaded.unreadable
                // Deleted by an earlier version, which kept what was written in them.
                val old = data.records().filter { it.deleted }.map { it to it.erased() }.filter { (record, erased) -> record != erased }.map { it.second }
                if (old.isNotEmpty()) runCatching { store.save(old) }
                trouble.value = null
                state.value = data.withRecords(old)
            } catch (e: SQLiteException) {
                Log.e("Hisab", "The records can't be read", e)
                trouble.value = e.message ?: e.javaClass.simpleName
                return@launch
            }
            newDay()
        }
    }

    /** The phone's storage damaged the records at some point (what is left of them is set aside). */
    fun wasDamaged(): Boolean = store.wasDamaged()

    /** The ledger, once it has been read. */
    suspend fun loaded(): LedgerData = state.filterNotNull().first()

    /**
     * The day may have changed (the app came back, midnight passed, another
     * time zone): everything is worked out for today, and recurring entries
     * that have come due are added. When they are long overdue — the phone's
     * date may be set years ahead by mistake — the person is asked first.
     */
    @Synchronized
    fun newDay() {
        val today = Dates.today()
        day.value = today
        val data = state.value ?: return
        val due = Recurrings.due(data, today)
        held.value = due?.takeIf { it.since < Dates.addDays(today, -LONG_OVERDUE_DAYS) }
        if (due != null && held.value == null) addDue()
    }

    /** Add every recurring entry that has come due. */
    @Synchronized
    fun addDue() {
        held.value = null
        try {
            commit(Recurrings.postAllDue(state.value ?: return, day.value))
        } catch (e: RuntimeException) {
            // A rule that can't post, or a full phone, must never keep the app from opening.
            Log.e("Hisab", "Recurring entries weren't posted", e)
        }
    }

    /** Leave the overdue ones out: each goes on from its next date. */
    fun skipDue(): Outcome {
        held.value = null
        return edit { Recurrings.skipDue(it, day.value) }
    }

    /** Once a minute while the app is open: midnight has passed, or the time zone changed. */
    fun followDay() {
        if (Dates.today() != day.value) scope.launch { newDay() }
    }

    private val current: LedgerData get() = state.value ?: LedgerData()

    /** Save records as this phone's change; returns how to take it back. */
    @Synchronized
    fun commit(records: List<Synced>): Undo {
        if (records.isEmpty()) return Undo(emptyList())
        val known = HashMap<Pair<Any, String>, Synced>()
        val touched = records.mapTo(HashSet()) { it::class to it.id }
        current.records().forEach { if ((it::class to it.id) in touched) known[it::class to it.id] = it }
        val undo = Undo(records.map { known[it::class to it.id] ?: it.stamped(0, "", deleted = true) })

        // What is deleted is really gone: only its id stays, so a deletion is known.
        val stamped = records.map { record -> record.stamped(clock.next(), device).let { if (it.deleted) it.erased() else it } }
        val changed = current.withRecords(stamped)
        write(stamped, changed)
        state.value = changed
        onChange()
        return undo
    }

    private fun write(records: List<Synced>, all: LedgerData) {
        try {
            store.save(records)
        } catch (_: SQLiteDatabaseCorruptException) {
            // The damaged file is set aside (Store) and a new one begun: everything is still in memory, so write it all.
            store.save(all.records())
        }
    }

    /** Records that already carry their own stamps: saved as they are. */
    @Synchronized
    private fun absorb(records: List<Synced>) {
        records.forEach { clock.observe(it.updatedAt) }
        store.save(records)
        state.value = current.withRecords(records)
    }

    /** Make a change with the ledger's rules; a refusal, or a phone without room, changes nothing. */
    fun edit(change: (LedgerData) -> List<Synced>): Outcome = refusing { commit(change(current)) }

    @Synchronized
    private fun refusing(change: () -> Undo): Outcome = try {
        Outcome.Done(change())
    } catch (e: EditError) {
        Outcome.Refused(e.message ?: "That can't be saved.", e.field)
    } catch (e: SQLiteException) {
        Log.e("Hisab", "A change wasn't saved", e)
        Outcome.Refused(NOT_SAVED)
    }

    /** Take a change back: what it deleted returns, what it added goes. */
    fun undo(change: Undo): Outcome = refusing { commit(change.before) }

    fun clock(): Clock = Clock.now()

    /** A new ledger: preferences and the starter categories. */
    fun startFresh(name: String, currency: String): Outcome = refusing {
        // The starter categories have the same ids on every phone and count as
        // the oldest change there is, so a phone that started later never undoes
        // what another phone did to them.
        absorb(Edits.starterCategories(System.currentTimeMillis()).map { it.stamped(1, "") })
        commit(listOf(current.settings.copy(displayName = name.trim().take(60), baseCurrency = currency, timezone = ZoneId.systemDefault().id)))
    }

    /**
     * Replace everything with a backup's contents (Backup.read). Really
     * replaced, not marked as deleted: a recurring entry or an SMS from after
     * the backup can be added again. Throws when the phone has no room.
     */
    suspend fun restore(backup: Backup.Read.Ok) = withContext(Dispatchers.Default) {
        synchronized(this@Repository) {
            val records = backup.data.records().map { it.stamped(clock.next(), device) }
            store.replaceAll(records)
            missing.value = 0
            state.value = LedgerData().withRecords(records)
            store.deleteDamaged()
            onChange()
        }
        newDay()
    }

    fun backupText(appVersion: String, exportedAt: Long = System.currentTimeMillis()): String =
        Backup.write(current.let { it.copy(settings = it.settings.copy(timezone = ZoneId.systemDefault().id)) }, Dates.today(), exportedAt, appVersion)

    /** Everything recorded on this phone, gone for good. */
    @Synchronized
    fun wipe() {
        store.wipe()
        store.deleteDamaged()
        skipped = emptySet()
        missing.value = 0
        held.value = null
        inbox.value = emptyList()
        state.value = LedgerData()
        onChange()
    }

    // ---- SMS ---------------------------------------------------------------

    /**
     * Messages the phone received, oldest first (a later message's balance
     * and duplicate check build on the earlier ones): each is added when it
     * is complete and certain, dropped when it isn't a transaction or was
     * skipped or deleted before, and kept for the person otherwise. The lock
     * is taken for one message at a time, so the app stays usable meanwhile.
     * Each is read as of the moment it came, so messages read late give the
     * same balances as ones read at once. Results are in the order given.
     */
    fun receive(messages: List<IncomingSms>, progress: (Int) -> Unit = {}): List<Received> {
        val outcomes = arrayOfNulls<Received>(messages.size)
        var remembered: Map<String, String>? = null
        var kept = false
        // Later than the one before it, so entries of the same minute keep their order.
        var now = 0L
        for ((done, entry) in messages.withIndex().sortedBy { it.value.receivedAt }.withIndex()) {
            val (index, message) = entry
            val fingerprint = runCatching { SmsImport.fingerprint(message.body) }.getOrNull()
            outcomes[index] = synchronized(this) {
                if (fingerprint == null || fingerprint in skipped || preferences.ignores(message.sender)) return@synchronized Received.Ignored
                now = maxOf(now + 1, System.currentTimeMillis())
                val receivedAt = minOf(message.receivedAt, now)
                val (date, time) = Dates.local(receivedAt)
                val outcome = try {
                    if (current.isEmpty()) {
                        Received.Review
                    } else {
                        val known = remembered ?: SmsImport.rememberedAccounts(current, Dates.today()).also { remembered = it }
                        SmsImport.receive(current, message.body, ReceivedAt(date, time), Clock.at(receivedAt), known, now, senderOf(message.sender)).also { commit(it.records) }
                    }
                } catch (e: RuntimeException) {
                    // One message that can't be read or saved must not lose the others, nor itself.
                    Log.e("Hisab", "A message wasn't added", e)
                    Received.Review
                }
                runCatching {
                    if (outcome == Received.Review) {
                        store.keep(WaitingSms(fingerprint, message.body, message.sender.take(40), receivedAt))
                        kept = true
                    } else if (inbox.value.any { it.fingerprint == fingerprint }) {
                        store.forget(listOf(fingerprint))
                        kept = true
                    }
                }
                outcome
            }
            progress(done + 1)
        }
        if (kept) refreshWaiting()
        return outcomes.map { it ?: Received.Review }
    }

    private fun waitingFor(text: String): WaitingSms? {
        val fingerprint = runCatching { SmsImport.fingerprint(text) }.getOrNull()
        return inbox.value.firstOrNull { it.fingerprint == fingerprint }
    }

    /** When a message came, for one the phone received itself: its balance is what the account held then. */
    private fun clockOf(text: String): Clock = waitingFor(text)?.let { Clock.at(it.receivedAt) } ?: Clock.now()

    /** A sender with what the person has shown Hisab about it, for reading its messages. */
    fun senderOf(name: String): SmsSender = SmsSender(name, preferences.trustedFor(name))

    /** Read nothing more from this sender. Its waiting messages go too, and come back: `readSender` takes it all back. */
    @Synchronized
    fun ignoreSender(name: String): List<WaitingSms> {
        preferences.ignoredSenders.value += name
        val its = inbox.value.filter { SmsCheck.senderKey(it.sender) == SmsCheck.senderKey(name) }
        store.forget(its.map { it.fingerprint })
        refreshWaiting()
        return its
    }

    @Synchronized
    fun readSender(name: String, messages: List<WaitingSms> = emptyList()) {
        preferences.ignoredSenders.value = preferences.ignoredSenders.value.filterTo(HashSet()) { SmsCheck.senderKey(it) != SmsCheck.senderKey(name) }
        messages.forEach(store::keep)
        refreshWaiting()
    }

    /** Add a message from Import SMS (see SmsImport.add); once it is dealt with it stops waiting. */
    @Synchronized
    fun addSms(item: SmsItem, allowDuplicate: Boolean = false, sameAs: String? = null): Pair<SmsResult, Undo> = try {
        val result = SmsImport.add(current, item, clockOf(item.text), allowDuplicate, sameAs)
        val undo = commit(result.records)
        // The person took it for what it says: the next one like it from there needs no look.
        if (result.status == SmsStatus.ADDED) item.sender?.let { preferences.trust(it.name, item.parsed.provider?.id ?: SmsCheck.NO_PROVIDER) }
        // One the person says is recorded already isn't offered again, even where its entry keeps another message's key.
        if (result.status == SmsStatus.ADDED || result.status == SmsStatus.EXISTS) dealtWith(listOf(item.text), skip = sameAs != null)
        result to undo
    } catch (e: SQLiteException) {
        Log.e("Hisab", "A message wasn't saved", e)
        SmsResult(SmsStatus.ERROR, error = NOT_SAVED) to Undo(emptyList())
    }

    /** Record the balance a message reports (one added before, or one that only reports a balance). */
    @Synchronized
    fun saveSmsBalance(text: String, accountId: String, amount: Long, reportedAt: ReceivedAt?): Outcome = refusing {
        val (saved, records) = SmsImport.saveBalance(current, text, accountId, amount, reportedAt, clockOf(text))
        if (!saved) throw EditError("That message's transaction isn't in your ledger.")
        commit(records).also { dealtWith(listOf(text)) }
    }

    /** Delete the entries made from a message (a notification's Undo). */
    fun removeEntries(ids: List<String>): Outcome = edit { data ->
        val live = data.live().transactions.mapTo(HashSet()) { it.id }
        ids.filter { it in live }.flatMap { Edits.deleteTransaction(data, it) }.distinctBy { it::class to it.id }
    }

    /** These messages no longer wait; `skip`: the person doesn't want them, so Hisab doesn't bring them back by itself. */
    @Synchronized
    fun dealtWith(texts: List<String>, skip: Boolean = false) {
        val fingerprints = texts.map(SmsImport::fingerprint)
        store.forget(fingerprints, skip)
        if (skip) skipped = skipped + fingerprints
        refreshWaiting()
    }

    /** Skipped by mistake: back on the list. */
    @Synchronized
    fun bringBack(messages: List<WaitingSms>) {
        store.unskip(messages.map { it.fingerprint })
        skipped = skipped - messages.mapTo(HashSet()) { it.fingerprint }
        messages.forEach(store::keep)
        refreshWaiting()
    }

    private fun refreshWaiting() {
        inbox.value = store.waiting()
    }

    companion object {
        /** Overdue by more than this, recurring entries are added only when the person says so. */
        private const val LONG_OVERDUE_DAYS = 100L
        private const val NOT_SAVED = "Couldn't save: this phone's storage may be full. Nothing was changed."
    }
}
