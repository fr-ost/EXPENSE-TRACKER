package io.github.fr_ost.hisab.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.util.Log
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EditError
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.SyncClock
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.erased
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsCheck
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsItem
import io.github.fr_ost.hisab.core.sms.SmsResult
import io.github.fr_ost.hisab.core.sms.SmsSender
import io.github.fr_ost.hisab.core.sms.SmsStatus
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

/**
 * What takes a change back: the records it touched as they were before (new
 * ones as deleted) and as it left them, in the ledger that was here then.
 */
class Undo internal constructor(internal val before: List<Synced>, internal val after: List<Synced>, internal val ledger: Int) {
    companion object {
        /** Several changes, in the order they were made, as one: where two of them changed the same record, what it was before the first counts. */
        internal fun of(changes: List<Undo>) =
            Undo(changes.flatMap { it.before }.distinctBy { it.key }, changes.flatMap { it.after }.asReversed().distinctBy { it.key }, changes.minOf { it.ledger })
    }
}

/** Which record it is: ids are unique among those of a kind. */
private val Synced.key: Pair<Any, String> get() = this::class to id

/** The accounts and the category it is on. */
private val Synced.on: List<String>
    get() = when (this) {
        is Transaction -> listOfNotNull(accountId, toAccountId, categoryId)
        is Recurring -> listOfNotNull(accountId, toAccountId, categoryId)
        is Checkpoint -> listOf(accountId)
        else -> emptyList()
    }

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
class Repository(context: Context, val preferences: Preferences, private val store: Store = Store(context)) {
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

    /** How often everything here has been erased: a reading of messages begun before that stops. */
    private var wipes = 0

    /** Which ledger is here: a backup in its place, or a fresh start, is another one. */
    private var ledger = 0

    private val held = MutableStateFlow<Recurrings.Due?>(null)

    /** Recurring entries so long overdue that the person is asked before they are added (see `newDay`). */
    val overdue: StateFlow<Recurrings.Due?> = held.asStateFlow()

    /** Called after every change to the ledger (the backup, the widget and budget alerts follow it). */
    var onChange: () -> Unit = {}

    init {
        open()
    }

    /** Read everything from the phone's storage (again, after a problem). */
    fun open(): Job = scope.launch { if (read()) newDay() }

    /** A second reading finds what is in memory: every change goes into the phone's storage first. */
    @Synchronized
    private fun read(): Boolean {
        val before = state.value
        try {
            // Damaged records are set aside by the first attempt (Store); the second starts afresh.
            val loaded = runCatching { store.load() }.getOrElse { store.load() }
            if (loaded.begunAfresh && before != null) {
                rewrite(before)
                return false
            }
            val data = loaded.data
            clock.observe(data.latestStamp())
            inbox.value = whatWaits()
            skipped = store.skipped()
            missing.value = loaded.unreadable
            // Deleted by an earlier version, which kept what was written in them.
            val old = data.records().filter { it.deleted }.map { it to it.erased() }.filter { (record, erased) -> record != erased }.map { it.second }
            if (old.isNotEmpty()) runCatching { store.save(old) }
            trouble.value = null
            state.value = data.withRecords(old)
            return true
        } catch (e: RuntimeException) {
            Log.e("Hisab", "The records can't be read", e)
            trouble.value = e.message ?: e.javaClass.simpleName
            return false
        }
    }

    /** The phone's storage damaged the records at some point (what is left of them is set aside). */
    fun wasDamaged(): Boolean = damagedAt() != null

    /** A mark of that damage: another one gives another number. */
    fun damagedAt(): Long? = store.damagedAt()

    /** The ledger, once it has been read. */
    suspend fun loaded(): LedgerData = state.filterNotNull().first()

    /**
     * Wait until the ledger has been read. False when the phone won't give it
     * (`problem`): work without a screen gives up then, instead of waiting for good.
     */
    suspend fun ready(): Boolean {
        if (state.value == null && trouble.value != null) open().join()
        return combine(state, trouble) { data, problem -> if (data != null) true else if (problem != null) false else null }.filterNotNull().first()
    }

    /** The ledger with its totals as of now, for work without a screen: `book` may still be a change, or a day, behind. */
    fun bookNow(): Book {
        val now = Book(current, Dates.today(), preferences.hideAmounts.value)
        return book.value?.takeIf { it.all === now.all && it.today == now.today && it.hidden == now.hidden } ?: now.prepare()
    }

    /**
     * The day may have changed (the app came back, midnight passed, another
     * time zone): everything is worked out for today, and recurring entries
     * that have come due are added. When they are long overdue — the phone's
     * date may be set years ahead by mistake — the person is asked first.
     */
    @Synchronized
    fun newDay() {
        val today = Dates.today()
        val another = today != day.value
        day.value = today
        val data = state.value ?: return
        if (another) showWaiting()
        val due = try {
            Recurrings.due(data, today)
        } catch (e: RuntimeException) {
            // As in `addDue`.
            Log.e("Hisab", "What has come due couldn't be counted", e)
            null
        }
        held.value = due?.takeIf { it.since < Dates.addDays(today, -LONG_OVERDUE_DAYS) }
        if (due != null && held.value == null) addDue()
    }

    /** Add every recurring entry that has come due. */
    fun addDue(): Outcome = answered(
        try {
            edit { Recurrings.postAllDue(it, day.value) }
        } catch (e: RuntimeException) {
            // A rule that can't post must never keep the app from opening.
            Log.e("Hisab", "Recurring entries weren't posted", e)
            Outcome.Refused("They couldn't be added.")
        },
    )

    /** Leave the overdue ones out: each goes on from its next date. */
    fun skipDue(): Outcome = answered(edit { Recurrings.skipDue(it, day.value) })

    /** `overdue` asks no longer; when its answer was refused (a phone without room) it still does. */
    private fun answered(outcome: Outcome): Outcome = outcome.also { if (it is Outcome.Done) held.value = null }

    /** Once a minute while the app is open: midnight has passed, or the time zone changed. */
    fun followDay() {
        if (Dates.today() != day.value) scope.launch { newDay() }
    }

    /** The ledger as it is now, read first if it hasn't been: an empty one must never be taken for it. */
    private val current: LedgerData get() = state.value ?: run { read(); state.value } ?: throw SQLiteException("The records can't be read.")

    /** Save records as this phone's change; returns how to take it back. */
    @Synchronized
    fun commit(records: List<Synced>): Undo {
        if (records.isEmpty()) return nothing()
        val known = known(records)
        // All of it is so already, as after a second tap on the same button: there is nothing to save, and nothing to take back.
        if (records.all { record -> known[record.key]?.let { it == record.stamped(it.updatedAt, it.device) } == true }) return nothing()
        val before = records.map { known[it.key] ?: it.stamped(0, "", deleted = true) }

        // What is deleted is really gone: only its id stays, so a deletion is known.
        val after = records.map { record -> record.stamped(clock.next(), device).let { if (it.deleted) it.erased() else it } }
        save(after)
        return Undo(before, after, ledger)
    }

    private fun nothing() = Undo(emptyList(), emptyList(), ledger)

    /** These records as they are now. */
    private fun known(records: List<Synced>): Map<Pair<Any, String>, Synced> {
        val touched = records.mapTo(HashSet()) { it.key }
        return current.records().filter { it.key in touched }.associateBy { it.key }
    }

    /** Records that carry their stamps: into the phone's storage first, then for the screens to see. */
    private fun save(stamped: List<Synced>) {
        val changed = current.withRecords(stamped)
        try {
            store.save(stamped)
        } catch (_: SQLiteDatabaseCorruptException) {
            store.setAside()
        }
        if (store.begunAfresh) rewrite(changed)
        state.value = changed
        onChange()
    }

    /** The file was damaged while Hisab ran, and a new one begun: everything is still in memory, so nothing is lost. */
    private fun rewrite(data: LedgerData) {
        store.begin(data.records(), inbox.value, skipped)
        if (missing.value == 0) store.madeGood()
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

    /**
     * Take a change back: what it deleted returns, what it added goes. Only
     * that change: refused when a record was changed again after it (an SMS
     * may have come in between, and on Import SMS an Undo stays for hours)
     * and once another ledger is here, which its records are no part of; and
     * what was deleted after it stays deleted.
     */
    fun undo(change: Undo): Outcome = refusing {
        if (change.ledger != ledger) throw EditError("That can't be undone any more: what was recorded here has been replaced.")
        val now = known(change.before)
        val left = change.after.associateBy { it.key }
        fun same(a: Synced, b: Synced?) = b == null || a.stamped(0, "") == b.stamped(0, "")
        val back = change.before.filter { before ->
            val record = now[before.key]
            when {
                record == null || record.deleted && (before.deleted || left[before.key]?.deleted == false) -> false
                before.deleted || same(record, left[before.key]) -> true
                same(record, before) -> false
                else -> throw EditError("It was changed again after that, so it can't be undone.")
            }
        }
        // An account or category it added goes by the rules for deleting one: never with something recorded on it since.
        val (places, others) = back.partition { it.deleted && (it is Account || it is Category) }
        val data = current.withRecords(others)
        // Nor does something return to an account or category that was deleted meanwhile: it would be in no total.
        val gone = (data.accounts.filter { it.deleted } + data.categories.filter { it.deleted }).mapTo(HashSet()) { it.id }
        if (others.any { !it.deleted && it.on.any(gone::contains) }) throw EditError("Its account or category was deleted after that, so it can't be undone.")
        commit(others + places.flatMap { if (it is Account) Edits.deleteAccount(data, it.id) else Edits.deleteCategory(data, it.id) })
    }

    /** Now, for what is recorded by hand on these accounts: after what they are known to hold (`Clock.after`). */
    fun clock(vararg accounts: String?): Clock = Clock.now().after(state.value?.checkpoints.orEmpty().filter { it.accountId in accounts })

    /** A new ledger: preferences and the starter categories. */
    fun startFresh(name: String, currency: String): Outcome = refusing {
        val before = current.settings
        // The starter categories have the same ids on every phone and count as
        // the oldest change there is, so a phone that started later never undoes
        // what another phone did to them.
        val categories = Edits.starterCategories(System.currentTimeMillis()).map { it.stamped(1, "") }
        val settings = before.copy(displayName = name.trim().take(60), baseCurrency = currency, timezone = ZoneId.systemDefault().id)
        save(categories + settings.stamped(clock.next(), device))
        Undo(listOf(before), emptyList(), ledger)
    }

    /**
     * Replace everything with a backup's contents (Backup.read). Really
     * replaced, not marked as deleted: a recurring entry or an SMS from after
     * the backup can be added again. `keep` gets what is replaced first, and
     * nothing is recorded in between. Throws when the phone has no room.
     */
    suspend fun restore(backup: Backup.Read.Ok, keep: (LedgerData) -> Unit = {}) = withContext(Dispatchers.Default) {
        synchronized(this@Repository) {
            keep(current)
            val records = backup.data.records().map { it.stamped(clock.next(), device) }
            try {
                store.replaceAll(records)
            } catch (_: SQLiteDatabaseCorruptException) {
                store.setAside()
            }
            // As in `save`: a new file was begun, and the messages go into it too.
            if (store.begunAfresh) store.begin(records, inbox.value, skipped)
            ledger++
            missing.value = 0
            state.value = LedgerData().withRecords(records)
            store.deleteDamaged()
            onChange()
        }
        newDay()
    }

    fun backupText(appVersion: String, exportedAt: Long = System.currentTimeMillis(), data: LedgerData = current): String =
        ByteArrayOutputStream().also { backup(it, appVersion, exportedAt, data) }.toByteArray().toString(Charsets.UTF_8)

    /** The backup file, written as it is made. */
    fun backup(to: OutputStream, appVersion: String, exportedAt: Long = System.currentTimeMillis(), data: LedgerData = current) =
        Backup.write(data.copy(settings = data.settings.copy(timezone = ZoneId.systemDefault().id)), Dates.today(), exportedAt, appVersion, to)

    /** Everything recorded on this phone, gone for good. `then` is done before anyone sees that it is; not at all when the phone's storage refuses. */
    @Synchronized
    fun wipe(then: () -> Unit = {}) {
        store.wipe()
        wipes++
        ledger++
        store.deleteDamaged()
        then()
        skipped = emptySet()
        missing.value = 0
        held.value = null
        inbox.value = emptyList()
        trouble.value = null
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
     * Throws when a message could be neither added nor kept (the phone is
     * full): reading them all again later adds nothing twice.
     */
    fun receive(messages: List<IncomingSms>, progress: (Int) -> Unit = {}): List<Received> {
        val outcomes = arrayOfNulls<Received>(messages.size)
        val kept = mutableMapOf<String, Int>()
        var remembered: Map<String, String>? = null
        var accounts: List<Account>? = null
        var sorted = false
        val begun = synchronized(this) { wipes }
        // Later than the one before it, so entries of the same minute keep their order.
        var now = 0L
        try {
            for ((done, entry) in messages.withIndex().sortedBy { it.value.receivedAt }.withIndex()) {
                val (index, message) = entry
                val fingerprint = runCatching { SmsImport.fingerprint(message.body) }.getOrNull()
                // Which account earlier messages were about is read from hundreds of them: once, unless the accounts are others now (a backup
                // restored meanwhile), and before the lock is taken, or the person would wait for all of that at their next tap.
                state.value?.takeIf { it.accounts !== accounts && !it.isEmpty() }?.let { data ->
                    runCatching { SmsImport.rememberedAccounts(data, Dates.today()) }.onSuccess {
                        remembered = it
                        accounts = data.accounts
                    }
                }
                outcomes[index] = synchronized(this) {
                    if (fingerprint == null || fingerprint in skipped || preferences.ignores(message.sender) || wipes != begun) return@synchronized Received.Ignored
                    now = maxOf(now + 1, System.currentTimeMillis())
                    // Days ahead only where this phone's date is wrong and the network's isn't (SmsReading.moment).
                    val receivedAt = if (minOf(message.receivedAt, preferences.smsReadUntil) > now + DAY) message.receivedAt else minOf(message.receivedAt, now)
                    val (date, time) = Dates.local(receivedAt)
                    val outcome = try {
                        if (current.isEmpty()) {
                            Received.Review
                        } else {
                            val known = remembered?.takeIf { accounts === current.accounts } ?: SmsImport.rememberedAccounts(current, Dates.today())
                            accounts = current.accounts
                            SmsImport.receive(current, message.body, ReceivedAt(date, time), Clock.at(receivedAt), known, now, senderOf(message.sender)).also {
                                commit(it.records)
                                // What this one was recorded on counts for the ones after it.
                                val entries = it.records.filterIsInstance<Transaction>()
                                remembered = if (entries.isEmpty()) known else known + SmsImport.rememberedAccounts(LedgerData(accounts = current.accounts, transactions = entries), Dates.today())
                            }
                        }
                    } catch (e: Throwable) {
                        // One message that can't be read or saved must not lose the others, nor itself,
                        // whatever is wrong with it (or missing from this phone's Android).
                        Log.e("Hisab", "A message wasn't added", e)
                        Received.Review
                    }
                    try {
                        if (outcome == Received.Review) {
                            store.keep(WaitingSms(fingerprint, message.body, message.sender.take(40), receivedAt))
                            kept[fingerprint] = index
                            sorted = true
                        } else if (inbox.value.any { it.fingerprint == fingerprint } && !(outcome is Received.Exists && outcome.deleted)) {
                            // One that was added and taken back waits for the person again, and goes on waiting.
                            store.forget(listOf(fingerprint))
                            sorted = true
                        }
                    } catch (e: SQLiteException) {
                        if (outcome == Received.Review) throw IOException("This phone's storage may be full: not every message could be saved.", e)
                    }
                    if (outcome.records.any { it is Transaction && it.type == EntryType.TRANSFER }) {
                        for ((its, settled) in settle(outcome.records, receivedAt, remembered.orEmpty(), ++now)) {
                            kept.remove(its)?.let { outcomes[it] = settled }
                            sorted = true
                        }
                    }
                    outcome
                }
                progress(done + 1)
                // Android gives the lock to whoever is quickest, and that would be this again: what the person does meanwhile gets its turn.
                if (done < messages.lastIndex) Thread.sleep(1)
            }
        } finally {
            if (sorted || store.begunAfresh) showWaiting()
        }
        return outcomes.map { it ?: Received.Review }
    }

    /**
     * Money was moved between two of the person's accounts. The message of
     * the other side may have come before, and wait because it didn't say
     * enough: now Hisab knows. It is that transfer, and its balance counts.
     */
    private fun settle(transfer: List<Synced>, receivedAt: Long, known: Map<String, String>, now: Long): Map<String, Received> = try {
        val ids = transfer.mapTo(HashSet()) { it.id }
        store.waiting().filter { kotlin.math.abs(it.receivedAt - receivedAt) <= 3_600_000L }.mapNotNull { message ->
            val (date, time) = Dates.local(message.receivedAt)
            val outcome = SmsImport.receive(current, message.text, ReceivedAt(date, time), Clock.at(message.receivedAt), known, now, senderOf(message.sender))
            if (outcome !is Received.Exists || outcome.records.none { it.id in ids }) return@mapNotNull null
            commit(outcome.records)
            store.forget(listOf(message.fingerprint))
            message.fingerprint to outcome
        }.toMap()
    } catch (e: Exception) {
        Log.e("Hisab", "The other half of a transfer still waits", e)
        emptyMap()
    }

    private fun waitingFor(text: String): WaitingSms? {
        val fingerprint = runCatching { SmsImport.fingerprint(text) }.getOrNull()
        return inbox.value.firstOrNull { it.fingerprint == fingerprint }
    }

    /** When a message came, for one the phone received itself: its balance is what the account held then. */
    private fun clockOf(text: String, vararg accounts: String?): Clock = waitingFor(text)?.let { Clock.at(it.receivedAt) } ?: clock(*accounts)

    /** A sender with what the person has shown Hisab about it, for reading its messages. */
    fun senderOf(name: String): SmsSender = SmsSender(name, preferences.trustedFor(name))

    /**
     * Read nothing more from this sender. Its waiting messages go too, and
     * come back: `readSender` takes it all back. This one and the changes to
     * what waits below throw (SQLiteException) on a phone without room, and
     * then nothing has changed.
     */
    @Synchronized
    fun ignoreSender(name: String): List<WaitingSms> {
        val its = inbox.value.filter { SmsCheck.senderKey(it.sender) == SmsCheck.senderKey(name) }
        store.forget(its.map { it.fingerprint })
        preferences.ignoredSenders.value += name
        showWaiting()
        return its
    }

    @Synchronized
    fun readSender(name: String, messages: List<WaitingSms> = emptyList()) {
        store.bringBack(messages)
        preferences.ignoredSenders.value = preferences.ignoredSenders.value.filterTo(HashSet()) { SmsCheck.senderKey(it) != SmsCheck.senderKey(name) }
        showWaiting()
    }

    /** Add a message from Import SMS (see SmsImport.add); once it is dealt with it stops waiting. */
    @Synchronized
    fun addSms(item: SmsItem, allowDuplicate: Boolean = false, sameAs: String? = null): Pair<SmsResult, Undo> = try {
        val result = SmsImport.add(current, item, clockOf(item.text, item.draft.accountId, item.draft.toAccountId), allowDuplicate, sameAs)
        val undo = commit(result.records)
        // The person took it for what it says: the next one like it from there needs no look.
        if (result.status == SmsStatus.ADDED) item.sender?.let { preferences.trust(it.name, item.parsed.provider?.id ?: SmsCheck.NO_PROVIDER) }
        // One the person says is recorded already isn't offered again, even where its entry keeps another message's key.
        if (result.status == SmsStatus.ADDED || result.status == SmsStatus.EXISTS) added(item.text, skip = sameAs != null)
        result to undo
    } catch (e: SQLiteException) {
        Log.e("Hisab", "A message wasn't saved", e)
        SmsResult(SmsStatus.ERROR, error = NOT_SAVED) to nothing()
    }

    /** Record the balance a message reports (one added before, or one that only reports a balance). */
    @Synchronized
    fun saveSmsBalance(text: String, accountId: String, amount: Long, reportedAt: ReceivedAt?): Outcome = refusing {
        val read = clockOf(text, accountId)
        val clock = if (reportedAt != null && waitingFor(text) != null) SmsImport.heldAt(reportedAt, read) else read
        val (saved, records) = SmsImport.saveBalance(current, text, accountId, amount, reportedAt, clock)
        if (!saved) throw EditError("That message's transaction isn't in your ledger.")
        commit(records).also { added(text) }
    }

    /** What a message says is recorded, and it no longer waits. Should there be no room left to note that, it does, and adding it again adds nothing. */
    private fun added(text: String, skip: Boolean = false) {
        try {
            dealtWith(listOf(text), skip)
        } catch (e: SQLiteException) {
            Log.e("Hisab", "An added message still waits", e)
        }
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
        showWaiting()
    }

    /** Skipped by mistake: back on the list. */
    @Synchronized
    fun bringBack(messages: List<WaitingSms>) {
        store.bringBack(messages)
        skipped = skipped - messages.mapTo(HashSet()) { it.fingerprint }
        showWaiting()
    }

    /** The messages that wait, the newest first. None came later than now: the date was set too far ahead then (they keep their order). */
    private fun whatWaits(): List<WaitingSms> {
        val now = System.currentTimeMillis()
        return store.waiting().mapIndexed { place, message -> message.copy(receivedAt = minOf(message.receivedAt, now - place)) }
    }

    /** What waits, as it is stored now. */
    @Synchronized
    private fun showWaiting() {
        try {
            // It was a message that came upon the damage: the new file has nothing yet of what waits, or is recorded.
            if (store.begunAfresh) rewrite(current)
            inbox.value = whatWaits()
        } catch (e: SQLiteException) {
            Log.e("Hisab", "The waiting messages couldn't be read", e)
        }
    }

    companion object {
        /** Overdue by more than this, recurring entries are added only when the person says so. */
        private const val LONG_OVERDUE_DAYS = 100L
        private const val DAY = 86_400_000L
        private const val NOT_SAVED = "Couldn't save: this phone's storage may be full. Nothing was changed."
    }
}
