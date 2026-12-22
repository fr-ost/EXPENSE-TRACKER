package io.github.fr_ost.hisab.ui.sms

import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.sms.Confidence
import io.github.fr_ost.hisab.core.sms.Direction
import io.github.fr_ost.hisab.core.sms.LearnedEntry
import io.github.fr_ost.hisab.core.sms.ParsedSms
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SimilarTransaction
import io.github.fr_ost.hisab.core.sms.SmsCheck
import io.github.fr_ost.hisab.core.sms.SmsDraft
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsItem
import io.github.fr_ost.hisab.core.sms.SmsParser
import io.github.fr_ost.hisab.core.sms.SmsResult
import io.github.fr_ost.hisab.core.sms.SmsStatus
import io.github.fr_ost.hisab.core.sms.SmsSuggest
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.data.Preferences
import io.github.fr_ost.hisab.data.Repository
import io.github.fr_ost.hisab.data.Undo
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.phone.SmsReading.Progress
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

/** What the person changed on a message's card. It is laid over what Hisab reads, so it survives every change of the ledger. */
@Immutable
data class SmsChange(
    /** The entry as they left it; null: as Hisab read it. */
    val form: EntryDraft? = null,
    val includeFee: Boolean = true,
    /** The fee as they typed it. */
    val fee: String? = null,
    val includeBalance: Boolean = true,
    /** They picked the message's account themselves: it is no guess any more. */
    val pickedAccount: Boolean = false,
    /** They went through the entry's fields: whatever Hisab was unsure of is settled. */
    val checked: Boolean = false,
    /** Hisab takes it for something else, but they say it is a transaction. */
    val anyway: Boolean = false,
)

/** One message on the page, with everything its card shows. */
@Immutable
data class ListedSms(
    /** The message's fingerprint. */
    val key: String,
    /** As Hisab reads it, with the person's changes. */
    val item: SmsItem,
    /** Its entry as a form, ready to be changed. */
    val form: EntryDraft,
    val change: SmsChange = SmsChange(),
    /** As the phone received it; null for a pasted one. */
    val from: WaitingSms? = null,
    val pasted: Boolean = false,
    /** Being added or taken back just now. */
    val busy: Boolean = false,
    /** Dealt with here, and it can be taken back. */
    val canUndo: Boolean = false,
    /** Nothing its entry needs is missing: it can be added as it stands. */
    val complete: Boolean = false,
    /** What to check before adding it, in the words the card shows. */
    val remarks: List<String> = emptyList(),
    /** The account it needs doesn't exist yet: its own, or Cash for a withdrawal. */
    val missing: SmsImport.Missing? = null,
    /** The account to make for it, filled in from the message, and the currency it would be in. */
    val suggestion: SmsImport.AccountSuggestion? = null,
    val currency: String = "",
    /** An account of that name that was put away. */
    val sleeping: Account? = null,
    /** The accounts it could be about, when Hisab isn't certain which; the likeliest first. */
    val choices: List<Account> = emptyList(),
    /** The account whose balance it reports, and how much. */
    val reported: Pair<Account, Long>? = null,
    /** It was sent before the account's latest known balance: its own only fills in history. */
    val older: Boolean = false,
    /** The day it states the balance for, when that is before the one it came on ("balance as on 30 June"). */
    val heldOn: String? = null,
    /** The balance it reports against the one Hisab would show. */
    val check: SmsImport.BalanceCheck? = null,
    /** Linking it to the similar transaction makes one transfer of two halves. */
    val joins: Boolean = false,
) {
    val status: SmsStatus get() = item.status

    /** The account the message is about, and the other side of a transfer. */
    val ownId: String? get() = SmsImport.ownAccountId(item)
    val otherId: String? get() = when {
        item.draft.type != EntryType.TRANSFER -> null
        item.parsed.direction == Direction.CREDIT -> item.draft.accountId
        else -> item.draft.toAccountId
    }

    /** "Your balance is Tk 8,000": nothing to add, it sets the account's balance. */
    val balanceOnly: Boolean get() = status == SmsStatus.IGNORED && SmsImport.isBalanceOnly(item)

    /** Nothing is left to do: added, already added, or not a transaction. */
    val finished: Boolean get() = status == SmsStatus.ADDED || status == SmsStatus.EXISTS || (status == SmsStatus.IGNORED && (!balanceOnly || item.balanceSaved))

    /** Complete and certain, also where saving it failed the last time (a full phone): it can be added with the others. */
    val ready: Boolean get() = status == SmsStatus.READY || (status == SmsStatus.ERROR && item.issues.isEmpty() && item.doubts.isEmpty())
}

/** An account that messages on the list are about and Hisab doesn't have yet. */
@Immutable
data class FoundAccount(val suggestion: SmsImport.AccountSuggestion, val currency: String, val messages: Int, val latestBalance: Long?)

/** The list as the page shows it. */
@Immutable
data class SmsListState(
    val messages: List<ListedSms> = emptyList(),
    /** All of it has been worked out once (until then the page doesn't say it is empty). */
    val loaded: Boolean = false,
    /** Messages read so far, of how many, while there are some still to read. */
    val progress: Progress? = null,
    /** Accounts the messages are about that Hisab doesn't have yet. */
    val accounts: List<FoundAccount> = emptyList(),
    /** What came of the last reading, in one line. */
    val result: String? = null,
    /** Goes up with each reading; `focus` is the message to show then, null the first. */
    val turn: Int = 0,
    val focus: String? = null,
    /** Pasted text is being read. */
    val reading: Boolean = false,
    /** The last transaction that came from a message, and how many did in the last seven days. */
    val lastAdded: Transaction? = null,
    val addedLately: Int = 0,
) {
    val toReview: Int = messages.count { !it.finished }
    val ready: List<String> = messages.filter { it.ready && !it.busy }.map { it.key }
    val hasFinished: Boolean = messages.any { it.finished && !it.busy }
}

/** Something to say in one message at the bottom of the screen, and how to take it back. */
class Told(val text: String, val detail: String? = null, val kind: NoticeKind = NoticeKind.DONE, val undo: (suspend () -> Told?)? = null)

/**
 * What is on the Import SMS page, apart from how it looks: pasted messages
 * and those the phone keeps for the person, each read against the ledger,
 * with the person's changes laid over it; adding them, one or all at once;
 * and taking that back. It lives in `HisabApplication.desk`, so nothing is
 * lost when the page is left, turned or locked.
 *
 * `follow` keeps `state` up to date while the page shows. Everything that
 * changes something is a suspending function that works away from the
 * screen's thread and returns what to say about it.
 */
class SmsList(private val repository: Repository, private val preferences: Preferences, private val work: CoroutineContext = Dispatchers.Default) {
    /** A message, and where it came from: a paste (`turn` is which one, `place` where in it) or the phone (`turn` 0). */
    private data class Source(val key: String, val text: String, val from: WaitingSms? = null, val turn: Int = 0, val place: Int = 0)

    /** A message dealt with here: how it ended, and what takes it back. */
    private class Done(val source: Source, val change: SmsChange, val item: SmsItem, val undo: Undo, val order: Int) {
        val takenBack = AtomicBoolean(false)
    }

    /** Why a message couldn't be added; it stands until its card, the accounts or the categories change. */
    private data class Failure(val message: String, val field: String?, val version: Int)

    /** What the page remembers. */
    private data class Desk(
        val pasted: Map<String, Source> = emptyMap(),
        val changes: Map<String, SmsChange> = emptyMap(),
        val failures: Map<String, Failure> = emptyMap(),
        val done: Map<String, Done> = emptyMap(),
        /** The phone's messages being dealt with here, or dealt with: the repository no longer lists them. */
        val held: Map<String, WaitingSms> = emptyMap(),
        val busy: Set<String> = emptySet(),
        /** Being skipped: off the list from the tap on. */
        val leaving: Set<String> = emptySet(),
        /** Pasted to be added by themselves, but without an account: added once it exists. */
        val wanting: Set<String> = emptySet(),
        val result: String? = null,
        val turn: Int = 0,
        val focus: String? = null,
        val reading: Boolean = false,
    ) {
        fun without(keys: Set<String>) = copy(
            pasted = pasted - keys, changes = changes - keys, failures = failures - keys, done = done - keys, held = held - keys, busy = busy - keys, leaving = leaving - keys, wanting = wanting - keys,
        )

        /** Every change counts, also one back to what was before: `follow` may have shown what was in between. */
        override fun equals(other: Any?) = this === other

        override fun hashCode() = System.identityHashCode(this)
    }

    private val desk = MutableStateFlow(Desk())
    private val shown = MutableStateFlow(SmsListState())
    private val order = AtomicInteger()

    /** The list as it is now. */
    val state: StateFlow<SmsListState> = shown.asStateFlow()

    /** What is typed in the box and not read yet. */
    var typed by mutableStateOf("")

    private val bulk = MutableStateFlow<Progress?>(null)

    /** How far adding many messages in one go is; null when none are being added. */
    val adding: StateFlow<Progress?> = bulk.asStateFlow()

    // ---- What is on the list --------------------------------------------------

    /** Everything the list is worked out from, at one moment. */
    private class Seen(val book: Book, val waiting: List<WaitingSms>, val desk: Desk)

    /**
     * All of it as it is now. A message being dealt with goes from the
     * phone's to the desk, and back when that is undone: seen while the desk
     * stands still it is always in one of them, and the ledger is never older
     * than what the desk says of it. So no card vanishes or says something
     * else for a moment.
     */
    private fun look(book: () -> Book): Seen {
        while (true) {
            val before = desk.value
            val seen = Seen(book(), repository.waiting.value, before)
            if (desk.value === before) return seen
        }
    }

    /** The ledger with everything saved so far in it. It is worked out a moment after each change, and an account made just now decides what is certain. */
    private suspend fun bookNow(): Book =
        withTimeoutOrNull(10_000) { repository.book.first { it != null && it.all === repository.data.value } } ?: repository.book.filterNotNull().first()

    private fun Seen.isPast() = repository.book.value !== book || repository.waiting.value !== waiting || this@SmsList.desk.value !== desk

    /** Work the list out again whenever the ledger, the waiting messages or the person's changes do; runs until it is cancelled. */
    suspend fun follow(): Nothing = withContext(work) {
        try {
            combine(repository.book.filterNotNull(), repository.waiting, desk) { book, _, _ -> book }.conflate().collect { show(look { repository.book.value ?: it }) }
            awaitCancellation()
        } finally {
            rest()
        }
    }

    /**
     * One message after another, the list growing as it goes; what was there
     * before stays until it is worked out anew. When something newer comes
     * it stops at the next step and starts again, which is quick: a message
     * that was read and a card that didn't change are kept.
     */
    private suspend fun show(seen: Seen) {
        val desk = seen.desk
        val ground = groundOf(seen.book)
        val sources = sources(seen.waiting, desk)
        val before = shown.value.messages.associateBy { it.key }
        val cards = ArrayList<ListedSms>(sources.size)
        var shownAt = System.nanoTime()
        sources.forEachIndexed { index, source ->
            currentCoroutineContext().ensureActive()
            cards += shownCard(source, desk, ground)
            if (System.nanoTime() - shownAt > STEP && index < sources.lastIndex) {
                val rest = sources.subList(index + 1, sources.size).mapNotNull { before[it.key] }
                shown.update { stateOf(cards + rest, desk, ground).copy(loaded = it.loaded, accounts = it.accounts, progress = Progress(index + 1, sources.size)) }
                if (seen.isPast()) return
                shownAt = System.nanoTime()
            }
        }
        val checks = SmsImport.balanceChecks(cards.map { it.item }, ground.book.summaries, ground.today)
        val checked = if (checks.isEmpty()) cards else cards.map { card -> checks[card.item.text]?.let { card.copy(check = it) } ?: card }
        shown.value = stateOf(checked, desk, ground).copy(loaded = true, accounts = found(checked))
        val keys = sources.mapTo(HashSet()) { it.key }
        made.keys.retainAll(keys)
        if (readings.size > keys.size + SPARE) readings.keys.retainAll(keys)
    }

    /** The accounts these messages lack, those with the most messages first; each in the currency most of its messages are in. */
    private fun found(cards: List<ListedSms>): List<FoundAccount> =
        cards.filter { it.missing == SmsImport.Missing.OWN && !it.busy && it.sleeping == null }.groupBy { it.suggestion?.name }.values.mapNotNull { its ->
            val currency = its.groupingBy { it.currency }.eachCount().maxBy { it.value }.key
            SmsImport.accountsFound(its.map { it.item.copy(status = SmsStatus.REVIEW) }, currency).firstOrNull()?.let { FoundAccount(it.suggestion, currency, it.messages, it.latestBalance) }
        }.sortedWith(compareByDescending<FoundAccount> { it.messages }.thenBy { it.suggestion.name })

    private fun stateOf(cards: List<ListedSms>, desk: Desk, ground: Ground) = SmsListState(
        messages = cards, result = desk.result, turn = desk.turn, focus = desk.focus, reading = desk.reading, lastAdded = ground.lastAdded, addedLately = ground.addedLately,
    )

    /** In the order of the list: pasted ones first, the newest paste on top, then the phone's, the newest first. */
    private fun sources(waiting: List<WaitingSms>, desk: Desk): List<Source> {
        val phone = LinkedHashMap<String, WaitingSms>()
        (if (desk.held.isEmpty()) waiting else (waiting + desk.held.values).sortedByDescending { it.receivedAt }).forEach { phone.putIfAbsent(it.fingerprint, it) }
        // A pasted message that the phone received too was read with the sender and the time the phone knows.
        val pasted = desk.pasted.values.sortedWith(compareByDescending<Source> { it.turn }.thenBy { it.place }).map { it.copy(from = phone[it.key]) }
        val all = pasted + phone.values.filter { it.fingerprint !in desk.pasted }.map { Source(it.fingerprint, it.text, it) }
        return if (desk.leaving.isEmpty()) all else all.filter { it.key !in desk.leaving }
    }

    // ---- Reading -----------------------------------------------------------------

    /** What a reading rests on: while that is the same, so is the reading, and the message isn't read again. */
    private data class Rests(val version: Int, val usual: List<String?>, val learned: LearnedEntry?, val recorded: List<String?>, val trusted: String?, val receivedAt: Long?)

    private class Reading(val item: SmsItem, val rests: Rests)

    private val readings = ConcurrentHashMap<String, Reading>()

    /** The ledger as messages are read against it, put in order once after each change. */
    private inner class Ground(val book: Book, val remembered: Map<String, String>, val version: Int) {
        val today: String get() = book.today

        /** What the rules about an entry's fields need of the ledger. */
        val rules = LedgerData(settings = book.settings, accounts = book.live.accounts, categories = book.live.categories)
        private val lastByDescription = HashMap<String, Transaction>()
        private val fromSms = HashMap<String, Transaction>()
        private val balances: Map<String, Checkpoint> = book.live.checkpoints.filter { it.smsKey != null }.associateBy { it.smsKey.orEmpty() }
        private val byAmount = HashMap<Long, MutableList<Transaction>>()
        val lastAdded: Transaction?
        val addedLately: Int

        init {
            val lately = System.currentTimeMillis() - 7 * DAY
            var last: Transaction? = null
            var count = 0
            for (t in book.live.transactions) {
                if (t.type != EntryType.ADJUSTMENT) {
                    byAmount.getOrPut(t.amount) { ArrayList(2) } += t
                    t.toAmount?.let { if (it != t.amount) byAmount.getOrPut(it) { ArrayList(2) } += t }
                    if (t.description.isNotEmpty()) lastByDescription.merge(t.description.lowercase(), t) { a, b -> if (b.createdAt > a.createdAt) b else a }
                }
                val key = t.smsKey ?: continue
                fromSms[key] = t
                if (!key.endsWith(":0")) continue
                if (t.createdAt >= lately) count++
                if (t.createdAt > (last?.createdAt ?: 0L)) last = t
            }
            lastAdded = last
            addedLately = count
        }

        private val latest = lastByDescription.values.toList()

        /** As much of the ledger as reading this one message needs: with thousands of entries, all of it would take too long for each. */
        fun about(key: String): LedgerData = rules.copy(
            transactions = latest + listOfNotNull(fromSms["sms:$key:0"], fromSms["sms:$key:1"]),
            checkpoints = listOfNotNull(balances["sms:$key:b"]),
        )

        fun rests(source: Source, item: SmsItem): Rests {
            val parsed = item.parsed
            return Rests(
                version = version,
                usual = SmsImport.recalled(parsed, remembered),
                learned = lastByDescription[parsed.description.lowercase()]?.let { LearnedEntry(it.type, it.accountId, it.toAccountId, it.categoryId, it.scope, it.countAsExpense) },
                recorded = listOf(fromSms["sms:${source.key}:0"]?.id, fromSms["sms:${source.key}:1"]?.id, balances["sms:${source.key}:b"]?.id),
                trusted = source.from?.let { preferences.trustedFor(it.sender) },
                receivedAt = source.from?.receivedAt,
            )
        }

        /** A recorded movement of the same amount, the same way, on the same account at about the same time (`SmsImport.findSimilar`). */
        fun similarTo(item: SmsItem): SimilarTransaction? {
            val draft = item.draft
            val amount = draft.amount?.takeIf { it > 0 && Dates.isValid(draft.date) } ?: return null
            val candidates = (byAmount[amount].orEmpty() + draft.toAmount?.let { byAmount[it] }.orEmpty()).distinct()
            if (candidates.isEmpty()) return null
            val row = Transaction(
                id = "", type = draft.type, amount = amount, date = draft.date, time = draft.time, accountId = draft.accountId.orEmpty(),
                toAccountId = draft.toAccountId.takeIf { draft.type == EntryType.TRANSFER }, toAmount = draft.toAmount, createdAt = 0,
            )
            return SmsImport.findSimilar(rules.copy(transactions = candidates), row, item)
        }
    }

    private var ground: Ground? = null

    /** Goes up when the accounts, the categories or the day change: what every reading rests on. */
    private var version = 0
    private var basis: Triple<String, List<Account>, List<Category>>? = null

    /** The entries made from messages, and the account each bank's went to, as they were when last looked at. */
    private var recorded: Map<String, Transaction> = emptyMap()
    private var remembered: Map<String, String> = emptyMap()

    @Synchronized
    private fun groundOf(book: Book): Ground {
        ground?.let { if (it.book === book) return it }
        val now = Triple(book.today, book.live.accounts, book.live.categories)
        if (now != basis) version++
        basis = now
        return Ground(book, rememberedIn(book), version).also { ground = it }
    }

    /** The page is closed: the ledger as it was needn't be kept. */
    @Synchronized
    private fun rest() {
        ground = null
        made.clear()
    }

    /** SmsImport.rememberedAccounts reads hundreds of old messages: after an addition only the new ones are read. */
    private fun rememberedIn(book: Book): Map<String, String> {
        val now = book.live.transactions.filter { it.smsKey?.endsWith(":0") == true && !it.notes.isNullOrEmpty() }.associateBy { it.id }
        val before = recorded
        val kept = before.all { (id, old) -> now[id]?.let { it.type == old.type && it.accountId == old.accountId && it.toAccountId == old.toAccountId && it.notes == old.notes } == true }
        val added = now.values.filter { it.id !in before }
        val latest = before.values.maxOfOrNull { it.createdAt } ?: Long.MIN_VALUE
        remembered = when {
            kept && added.isEmpty() -> remembered
            kept && before.isNotEmpty() && added.all { it.createdAt >= latest } -> remembered + SmsImport.rememberedAccounts(LedgerData(accounts = book.live.accounts, transactions = added), book.today)
            else -> SmsImport.rememberedAccounts(book.live, book.today)
        }
        recorded = now
        return remembered
    }

    /** The message as Hisab reads it now: from before, while nothing it rests on has changed. */
    private fun reading(source: Source, ground: Ground): SmsItem {
        readings[source.key]?.let { if (it.rests == ground.rests(source, it.item)) return it.item }
        val from = source.from
        val receivedAt = from?.let { Dates.local(it.receivedAt) }?.let { (date, time) -> ReceivedAt(date, time) }
        val item = SmsImport.read(source.text, ground.about(source.key), ground.today, ground.remembered, receivedAt, from?.let { repository.senderOf(it.sender) })
        readings[source.key] = Reading(item, ground.rests(source, item))
        return item
    }

    // ---- The person's changes -------------------------------------------------------

    @Volatile private var recordedIds: Pair<LedgerData, Set<String>>? = null

    /** Is what was made from it still in the ledger (or in the `book` a card is made from)? Deleted on another page, the message is as it was before. */
    private fun stands(done: Done, book: Book? = null): Boolean {
        val id = done.item.addedIds.firstOrNull() ?: return true
        val data = repository.data.value ?: return true
        if (book?.entry(id) != null) return true
        val ids = recordedIds?.takeIf { it.first === data } ?: (data to data.transactions.filter { !it.deleted }.mapTo(HashSet()) { it.id }).also { recordedIds = it }
        return id in ids.second
    }

    /** What a card was made from: while that is the same, so is the card. */
    private class Made(val source: Source, val change: SmsChange, val failure: Failure?, val done: Done?, val busy: Boolean, val ground: Ground, val card: ListedSms)

    private val made = ConcurrentHashMap<String, Made>()

    /**
     * As the page shows it. While a message is being added or taken back its
     * card stays as it was: the ledger may have its entry already, and it
     * would look like one that was added long ago.
     */
    private fun shownCard(source: Source, desk: Desk, ground: Ground): ListedSms {
        val before = if (source.key in desk.busy) made[source.key]?.card else null
        return if (before == null) card(source, desk, ground) else if (before.busy) before else before.copy(busy = true)
    }

    private fun card(source: Source, desk: Desk, ground: Ground): ListedSms {
        val done = desk.done[source.key]?.takeIf { stands(it, ground.book) }
        val change = done?.change ?: desk.changes[source.key] ?: UNCHANGED
        val failure = desk.failures[source.key]?.takeIf { it.version == ground.version }
        val busy = source.key in desk.busy
        made[source.key]?.let { if (it.ground === ground && it.source == source && it.change == change && it.failure == failure && it.done === done && it.busy == busy) return it.card }
        val card = try {
            cardOf(source, change, failure, done, busy, ground)
        } catch (e: RuntimeException) {
            // One message that can't be worked out must not take the others with it.
            Log.e("Hisab", "A message couldn't be worked out", e)
            val read = reading(source, ground)
            ListedSms(source.key, read.copy(status = SmsStatus.REVIEW, issues = listOf("Hisab couldn't work this one out.")), read.draft.toForm(), from = source.from, pasted = source.turn > 0)
        }
        made[source.key] = Made(source, change, failure, done, busy, ground, card)
        return card
    }

    private fun cardOf(source: Source, change: SmsChange, failure: Failure?, done: Done?, busy: Boolean, ground: Ground): ListedSms {
        val laid = done?.let { Laid(it.item, it.item.draft.toForm()) } ?: laid(reading(source, ground), change, failure, ground)
        val item = laid.item
        val book = ground.book
        val balance = item.status == SmsStatus.IGNORED && SmsImport.isBalanceOnly(item) && !item.balanceSaved
        // A possible duplicate can lack an account too, and so can a balance.
        val open = if (item.status == SmsStatus.DUPLICATE || balance) item.copy(status = SmsStatus.REVIEW) else item
        val choices = if (done == null) choices(open, change, balance, book) else emptyList()
        val unknown = SmsImport.missingAccount(open)
        // With accounts it may be about none is missing, only which one it is.
        val missing = unknown.takeUnless { it == SmsImport.Missing.OWN && choices.isNotEmpty() }
        // Another account of a bank that Hisab knows, going by the digits in the message.
        val another = choices.isNotEmpty() && item.doubts.any { it.startsWith("It is about ") }
        // A card abroad is charged in another currency than its own.
        val currency = item.parsed.balanceCurrency ?: item.parsed.currency?.takeIf { !item.parsed.isCard } ?: book.base
        val suggestion = SmsImport.suggestAccount(if (another) open.copy(draft = open.draft.copy(accountId = null, toAccountId = null)) else open, currency)
        // A balance the person left out a moment ago isn't offered right after.
        val reported = SmsImport.reportedBalance(item, book.live.accounts, ground.today)?.takeUnless { done != null && !item.balanceSaved }
        return ListedSms(
            key = source.key,
            item = item,
            form = laid.form,
            change = change,
            from = source.from,
            pasted = source.turn > 0,
            busy = busy,
            canUndo = done != null && done.undo.before.isNotEmpty(),
            complete = laid.complete,
            remarks = (item.issues + item.doubts).filterNot { covered(it, missing) },
            missing = missing,
            suggestion = suggestion,
            currency = currency,
            sleeping = suggestion?.let { s -> book.accounts.firstOrNull { !it.isActive && it.name.equals(s.name, ignoreCase = true) } },
            choices = choices,
            reported = reported,
            older = reported != null && book.summary(reported.first.id)?.let { SmsImport.olderThanKnown(item, it, ground.today) } == true,
            heldOn = item.draft.date.takeIf { reported != null && SmsImport.isBalanceOnly(item) && source.from != null && it < Dates.local(source.from.receivedAt).first },
            joins = item.similar?.let { SmsImport.joins(book.live, item, it.id) } == true,
        )
    }

    /** Does the card say this already: a choice that is still open, or the offer to add the missing account? */
    private fun covered(remark: String, missing: SmsImport.Missing?): Boolean {
        if (remark == "Choose a category." || remark == "Choose the account." || remark == "Choose an account.") return true
        val cash = remark.startsWith("Add a Cash account ") || remark.startsWith("Choose where the cash ")
        return when (missing) {
            // First the message's own account, then the other side.
            SmsImport.Missing.OWN -> cash || remark.startsWith("Choose the account for ")
            SmsImport.Missing.CASH -> cash || remark == "Choose the account the money went to."
            null -> false
        }
    }

    private class Laid(val item: SmsItem, val form: EntryDraft, val complete: Boolean = false)

    /** The person's changes over what Hisab read, what still has to be checked, and whether it looks recorded already. */
    private fun laid(read: SmsItem, change: SmsChange, failure: Failure?, ground: Ground): Laid {
        val asked = change.form?.let { completed(it, read, ground) } ?: read.draft.toForm()
        val parsed = SmsImport.settled(read.parsed, asked.type, ground.book.account(asked.accountId), ground.book.account(asked.toAccountId))
        val form = fit(asked, parsed, ground.rules)
        if (read.status == SmsStatus.EXISTS) return Laid(recordedOn(read, ground.book).copy(error = failure?.message, errorField = failure?.field), form)
        val foreign = foreign(form, parsed, ground.rules)
        val item = read.copy(
            parsed = parsed,
            draft = SmsDraft.ofForm(form).let { if (form.needsToAmount(ground.rules)) it else it.copy(toAmount = null) },
            // What it cost is in the message's currency too.
            fee = read.fee?.takeIf { foreign == null }?.let { fee -> if (change.fee == null) fee else fee.copy(amount = Money.parseInput(change.fee)) },
            includeFee = change.includeFee,
            includeBalance = change.includeBalance,
        )
        if (read.status == SmsStatus.IGNORED && !change.anyway) {
            // For a balance it only matters whose it is; of anything else nothing is asked.
            val unsure = SmsImport.isBalanceOnly(read) && !change.pickedAccount
            return Laid(
                item.copy(
                    issues = read.issues.filter { unsure && it.startsWith("Check the account ") },
                    doubts = read.doubts.filter { unsure && (asksAccount(it) || it.startsWith("Hisab hasn't added ")) },
                    error = failure?.message,
                    errorField = failure?.field,
                ),
                form,
            )
        }

        val problems = form.problems(ground.rules, Clock(ground.today))
        val said = (if (change.checked) emptyList() else read.issues.filter { stillOpen(it, item, change, ground) }) + listOfNotNull(foreign.takeIf { form.amount.isBlank() })
        // What Hisab says about an account or the amount covers what the form says about it.
        val issues = (said + problems.filterKeys { said.isEmpty() || it !in SAID_BY_ISSUES }.values).distinct()
        val doubts = when {
            change.checked -> emptyList()
            else -> read.doubts.filterNot { change.pickedAccount && asksAccount(it) }
                .ifEmpty { if (issues.isEmpty() && read.parsed.confidence != Confidence.HIGH) listOf(UNSURE) else emptyList() }
        }
        val similar = ground.similarTo(item)
        return Laid(
            item.copy(
                issues = issues,
                doubts = doubts,
                similar = similar,
                error = failure?.message,
                errorField = failure?.field,
                status = when {
                    failure != null -> SmsStatus.ERROR
                    similar != null -> SmsStatus.DUPLICATE
                    issues.isEmpty() && doubts.isEmpty() -> SmsStatus.READY
                    else -> SmsStatus.REVIEW
                },
            ),
            form,
            complete = problems.isEmpty(),
        )
    }

    /**
     * A message added before is about the account it was recorded on, not the
     * one Hisab would take for it now. Linked to a transaction that was typed
     * in on another bank's account, it is still about its own.
     */
    private fun recordedOn(read: SmsItem, book: Book): SmsItem {
        val entry = read.addedIds.firstNotNullOfOrNull(book::entry) ?: return read
        fun arrives(type: EntryType) = type == EntryType.TRANSFER && read.parsed.direction == Direction.CREDIT
        val own = book.account(if (arrives(entry.type)) entry.toAccountId else entry.accountId) ?: return read
        val typed = entry.smsKey?.endsWith(":0") == true && entry.notes != read.draft.notes
        if (typed && read.parsed.provider?.let { SmsSuggest.nameMatches(own, it) } != true) return read
        return read.copy(draft = if (arrives(read.draft.type)) read.draft.copy(toAccountId = own.id) else read.draft.copy(accountId = own.id))
    }

    /** What became known since the person changed the card goes into what they left open: an account made for it, another category for one that is gone. */
    private fun completed(form: EntryDraft, read: SmsItem, ground: Ground): EntryDraft {
        val book = ground.book
        fun account(id: String?) = id?.takeIf { book.account(it)?.isActive == true }
        fun category(id: String?) = id?.takeIf { book.category(it)?.isArchived == false }
        val credit = read.parsed.direction == Direction.CREDIT
        val own = SmsImport.ownAccountId(read)
        val other = if (read.draft.type == EntryType.TRANSFER) (if (credit) read.draft.accountId else read.draft.toAccountId) else null
        val transfer = form.type == EntryType.TRANSFER
        var from = account(form.accountId)
        var to = account(form.toAccountId)
        if (from == null) from = (if (transfer && credit) other else own)?.takeIf { !transfer || it != to }
        if (transfer && to == null) to = (if (credit) own else other)?.takeIf { it != from }
        val income = read.draft.type == EntryType.INCOME
        return form.copy(
            accountId = from,
            toAccountId = to,
            expenseCategoryId = category(form.expenseCategoryId) ?: read.draft.categoryId.takeIf { !income },
            incomeCategoryId = category(form.incomeCategoryId) ?: read.draft.categoryId.takeIf { income },
        )
    }

    /** Does something Hisab said about its own reading still stand after the person's changes? */
    private fun stillOpen(issue: String, item: SmsItem, change: SmsChange, ground: Ground): Boolean {
        val own = ground.book.account(SmsImport.ownAccountId(item))
        return when {
            issue == "Choose the account." || issue.startsWith("Choose the account for ") -> own == null
            issue.startsWith("Check the account ") -> !change.pickedAccount
            // Said anew for the account as it is now (`foreign`).
            issue.startsWith("The message is in ") -> false
            issue.startsWith("Add a Cash account ") || issue.startsWith("Choose where ") || issue.startsWith("Choose the account the money ") ->
                item.draft.type == EntryType.TRANSFER && (item.draft.accountId == null || item.draft.toAccountId == null)
            else -> true
        }
    }

    /** "You have 2 bKash accounts. Is it …?" and "It is about a card ending 1234. Is that …?": settled by picking the account. */
    private fun asksAccount(doubt: String) = doubt.endsWith("?")

    /** Which accounts to offer on the card, when Hisab guessed or had several to choose from; the one it took comes first. */
    private fun choices(item: SmsItem, change: SmsChange, balance: Boolean, book: Book): List<Account> {
        if (item.status !in setOf(SmsStatus.READY, SmsStatus.REVIEW, SmsStatus.ERROR)) return emptyList()
        // A card's messages tell of limits, never of what it holds.
        val open = book.activeAccounts.filter { !balance || it.type != AccountType.CARD }
        val provider = item.parsed.provider
        val own = book.account(SmsImport.ownAccountId(item))
            ?: return when {
                provider != null -> open.filter { SmsSuggest.nameMatches(it, provider) }.takeIf { it.size > 1 }.orEmpty()
                item.parsed.accountDigits != null -> emptyList()
                else -> open
            }.take(MAX_CHOICES)
        if (change.pickedAccount || change.checked) return emptyList()
        if (item.doubts.none(::asksAccount) && item.issues.none { it.startsWith("Check the account ") }) return emptyList()
        val likely = open.filter { account ->
            account.id != own.id && (provider?.let { SmsSuggest.nameMatches(account, it) } ?: (account.type == own.type) || (item.parsed.isCard && account.type == AccountType.CARD))
        }
        return (listOf(own) + likely).take(MAX_CHOICES)
    }

    /** An entry whose account was changed: the amount in the message only counts on an account in its currency (see `fit`). */
    fun fitted(form: EntryDraft, message: ListedSms): EntryDraft = repository.book.value?.let { fit(form, message.item.parsed, it.live) } ?: form

    /**
     * An entry whose type was changed is still about the message's own account:
     * what came in came to it, anything else left it. One Hisab couldn't tell
     * stays to be chosen: a guess would be given the balance the message reports.
     */
    fun turned(before: EntryDraft, now: EntryDraft, message: ListedSms): EntryDraft {
        fun arrives(form: EntryDraft) = form.type == EntryType.TRANSFER && message.item.parsed.direction == Direction.CREDIT
        val own = if (arrives(before)) before.toAccountId else before.accountId
        val (there, opposite) = if (arrives(now)) now.toAccountId to now.accountId else now.accountId to now.toAccountId
        val other = if (opposite == own) there else opposite
        return if (arrives(now)) now.copy(accountId = other, toAccountId = own) else now.copy(accountId = own, toAccountId = other)
    }

    /** Why the amount has to be typed: the message is in another currency than its account. */
    fun foreignTo(form: EntryDraft, message: ListedSms): String? = repository.book.value?.let { foreign(form, message.item.parsed, it.live) }

    /** Change a card. What made adding it fail no longer counts. */
    fun change(key: String, edit: (SmsChange) -> SmsChange) = desk.update { it.copy(changes = it.changes + (key to edit(it.changes[key] ?: SmsChange())), failures = it.failures - key) }

    /** Which account the message is about, by the person's word. */
    fun pickAccount(message: ListedSms, accountId: String) = change(message.key) {
        val form = message.form
        val credit = form.type == EntryType.TRANSFER && message.item.parsed.direction == Direction.CREDIT
        it.copy(form = if (credit) form.withToAccount(accountId) else form.withAccount(accountId), pickedAccount = true)
    }

    /** The other side of a transfer. */
    fun pickOther(message: ListedSms, accountId: String) = change(message.key) {
        val form = message.form
        it.copy(form = if (message.item.parsed.direction == Direction.CREDIT) form.withAccount(accountId) else form.withToAccount(accountId))
    }

    fun pickCategory(message: ListedSms, categoryId: String) {
        val category = repository.book.value?.category(categoryId) ?: return
        change(message.key) { it.copy(form = message.form.withCategory(category)) }
    }

    fun pickScope(message: ListedSms, scope: ExpenseScope) = change(message.key) { it.copy(form = message.form.copy(scope = scope)) }

    // ---- Taking messages in ------------------------------------------------------------

    private val oneReading = Mutex()

    /**
     * Take in text: one message or several. With `auto` (pasted or shared),
     * those that are complete and certain are added at once, if the person
     * wants that; one that only lacks an account follows when it is made.
     */
    suspend fun read(text: String, auto: Boolean): Told? = oneReading.withLock {
        withContext(work) {
            repository.loaded()
            val all = messagesIn(text)
            val messages = all.take(MAX_MESSAGES).map { Source(SmsImport.fingerprint(it), it) }.distinctBy { it.key }
            if (messages.isEmpty()) return@withContext Told("Paste a message first.", kind = NoticeKind.INFO)
            val listed = desk.value.let { it.pasted.keys + it.done.keys + it.busy }
            val fresh = messages.filter { it.key !in listed }
            val turn = desk.value.turn + 1
            if (fresh.isEmpty()) {
                desk.update { it.copy(turn = turn, focus = messages.first().key) }
                return@withContext Told(if (messages.size == 1) "That message is already in the list below." else "Those messages are already in the list below.", kind = NoticeKind.INFO)
            }
            desk.update { it.copy(reading = true, result = null) }
            try {
                takeIn(fresh.mapIndexed { place, message -> message.copy(turn = turn, place = place) }, auto && preferences.addsCertainSms.value, known = messages.size - fresh.size, cut = text.length > MAX_TEXT || all.size > MAX_MESSAGES)
            } finally {
                desk.update { it.copy(reading = false) }
            }
        }
    }

    /**
     * The messages in a text, as far as it is read at once. Where a longer one
     * is cut off, the last message may be too, and what is left of it can still
     * read as a whole one ("Balance Tk 12,3"): it goes.
     */
    private fun messagesIn(text: String): List<String> {
        if (text.length <= MAX_TEXT) return SmsParser.splitMessages(text, MAX_MESSAGES + 1)
        // Without the line that was cut: messages of a line each are only told apart when every line is one.
        val all = SmsParser.splitMessages(text.take(MAX_TEXT).substringBeforeLast('\n'), MAX_MESSAGES + 1)
        return if (all.size in 2..MAX_MESSAGES) all.dropLast(1) else all
    }

    private suspend fun takeIn(messages: List<Source>, auto: Boolean, known: Int, cut: Boolean): Told? {
        val ground = groundOf(bookNow())
        val waiting = repository.waiting.value.associateBy { it.fingerprint }
        val keys = messages.mapTo(LinkedHashSet()) { it.key }
        var given = 0
        var shownAt = System.nanoTime()
        messages.forEachIndexed { index, message ->
            yield()
            reading(message.copy(from = waiting[message.key]), ground)
            if (index == messages.lastIndex || System.nanoTime() - shownAt > STEP) {
                val next = messages.subList(given, index + 1).associateBy { it.key }
                desk.update { it.copy(pasted = it.pasted + next, turn = messages.first().turn, focus = null) }
                given = index + 1
                shownAt = System.nanoTime()
            }
        }
        val before = cards(keys, ground)
        val tally = if (auto) settle(before.filter { it.status == SmsStatus.READY || isCertainBalance(it, ground) }.map { it.key }) else Tally()
        val after = cards(keys, ground)
        desk.update { d ->
            d.copy(
                result = resultLine(after, known, cut),
                wanting = if (auto) d.wanting + before.filter { it.missing != null }.map { it.key } else d.wanting,
            )
        }
        return tell(tally)
    }

    /** These messages as they stand, away from what the page shows. */
    private fun cards(keys: Set<String>, ground: Ground): List<ListedSms> {
        val seen = look { ground.book }
        return sources(seen.waiting, seen.desk).filter { it.key in keys }.map { card(it, seen.desk, ground) }
    }

    /** A balance a message only reports, or that wasn't recorded with its transaction, may be taken without a tap when it is plain whose it is. */
    private fun isCertainBalance(message: ListedSms, ground: Ground): Boolean {
        val item = message.item
        return SmsImport.needsBalanceSaved(item, ground.book.live.accounts, ground.today) && item.ownMatched && item.doubts.isEmpty() &&
            (!message.balanceOnly || SmsCheck.statesBalance(item.parsed, item.sender))
    }

    /** "Read 3 messages · 1 already added · 1 not a transaction". */
    private fun resultLine(messages: List<ListedSms>, known: Int, cut: Boolean): String {
        val balances = messages.count { it.balanceOnly && it.item.balanceSaved }
        val other = messages.count { it.status == SmsStatus.IGNORED && !it.balanceOnly }
        fun part(count: Int, words: String) = "$count $words".takeIf { count > 0 }
        return listOfNotNull(
            "Read ${Words.count(messages.size, "message")}",
            part(messages.count { it.status == SmsStatus.ADDED }, "added"),
            "${Words.count(balances, "balance")} updated".takeIf { balances > 0 },
            part(messages.count { it.status == SmsStatus.EXISTS }, "already added"),
            part(other, if (other == 1) "not a transaction" else "not transactions"),
            part(known, "already in the list"),
            "the rest didn't fit: paste it on its own".takeIf { cut },
        ).joinToString(" · ")
    }

    // ---- Adding ---------------------------------------------------------------------------

    /** What adding messages came to, for one message about all of it. */
    private class Tally {
        val done = mutableListOf<Done>()
        val added = mutableListOf<Done>()
        var linked: ListedSms? = null
        var balances = 0
        var existing = 0
        var flagged = 0
        var failed = 0
        val total get() = done.size + flagged + failed
    }

    /** Mark messages as being dealt with: a second tap finds none left. The phone's own stay on the list when the repository lets go of them. */
    private fun claim(keys: Collection<String>, leaving: Boolean = false): Set<String> {
        var claimed = emptySet<String>()
        val waiting = repository.waiting.value.associateBy { it.fingerprint }
        desk.update { d ->
            // One that a first tap has taken off the list already isn't there any more.
            claimed = keys.filterTo(LinkedHashSet()) { key -> key !in d.busy && (key in waiting || key in d.held || key in d.pasted) && d.done[key]?.let { stands(it) } != true }
            d.copy(
                busy = d.busy + claimed,
                leaving = if (leaving) d.leaving + claimed else d.leaving,
                done = d.done - claimed,
                held = d.held + claimed.mapNotNull { key -> waiting[key]?.let { key to it } },
            )
        }
        return claimed
    }

    /**
     * No longer being dealt with. The phone's own are the repository's to list
     * again, but for those that are done and those it let go of already: added
     * before, by an entry that was deleted on another page since.
     */
    private fun Desk.released(mine: Set<String>): Desk {
        val waiting = repository.waiting.value.mapTo(HashSet()) { it.fingerprint }
        return copy(busy = busy - mine, leaving = leaving - mine, held = held.filterKeys { it !in mine || it in done || it !in waiting })
    }

    /** Add these messages. `allowDuplicate`: although something like it is recorded; `sameAs`: it is that recorded transaction. Null when there is nothing to say: the card does. */
    suspend fun add(keys: Collection<String>, allowDuplicate: Boolean = false, sameAs: String? = null): Told? = withContext(work) { tell(settle(keys, allowDuplicate, sameAs)) }

    private suspend fun settle(keys: Collection<String>, allowDuplicate: Boolean = false, sameAs: String? = null): Tally {
        val tally = Tally()
        val mine = claim(keys)
        if (mine.isEmpty()) return tally
        try {
            val ground = groundOf(bookNow())
            val seen = look { ground.book }
            // The newest first, so its balance is the one from now on and the others stay history at their own moment;
            // of two from the same moment the later one last, as it was sent.
            val messages = sources(seen.waiting, seen.desk).filter { it.key in mine }.map { it to card(it, seen.desk, ground) }
                .sortedWith(compareByDescending<Pair<Source, ListedSms>> { (_, card) -> card.item.draft.let { "${it.date} ${it.time ?: "24:00"}" } }.thenBy { (source, _) -> source.from?.receivedAt ?: 0L }.thenBy { (source, _) -> source.place })
            messages.forEachIndexed { index, (source, card) ->
                if (messages.size > 1) bulk.value = Progress(index, messages.size)
                addOne(source, card, ground, allowDuplicate, sameAs, tally)
            }
        } finally {
            bulk.value = null
            desk.update { it.released(mine) }
        }
        return tally
    }

    private fun addOne(source: Source, card: ListedSms, ground: Ground, allowDuplicate: Boolean, sameAs: String?, tally: Tally) {
        fun finish(item: SmsItem, undo: Undo): Done {
            val done = Done(source, card.change, item.copy(similar = null, error = null, errorField = null), undo, order.incrementAndGet())
            desk.update { it.copy(done = it.done + (source.key to done), failures = it.failures - source.key, wanting = it.wanting - source.key, busy = it.busy - source.key) }
            tally.done += done
            return done
        }

        fun fail(message: String, field: String?) {
            desk.update { it.copy(failures = it.failures + (source.key to Failure(message, field, ground.version)), busy = it.busy - source.key) }
            tally.failed++
        }

        val item = card.item
        val reported = card.reported?.takeIf { SmsImport.needsBalanceSaved(item, ground.book.live.accounts, ground.today) }
        if (reported != null) {
            // It belongs to the message's transaction. A balance of its own, or whose transaction was deleted or is on another account now, has a moment itself.
            val row = item.addedIds.firstNotNullOfOrNull { id -> ground.book.entry(id)?.takeIf { it.smsKey == SmsImport.key(item.text, "0") } }
            val at = if (row == null || (row.accountId != reported.first.id && row.toAccountId != reported.first.id)) ReceivedAt(item.draft.date, item.draft.time) else null
            when (val outcome = repository.saveSmsBalance(item.text, reported.first.id, reported.second, at)) {
                is Outcome.Refused -> fail(outcome.message, outcome.field)
                is Outcome.Done -> {
                    finish(item.copy(balanceSaved = true), outcome.undo)
                    tally.balances++
                }
            }
            return
        }
        if (card.finished || card.balanceOnly) return
        val (result, undo) = try {
            repository.addSms(item, allowDuplicate, sameAs)
        } catch (e: RuntimeException) {
            Log.e("Hisab", "A message wasn't added", e)
            SmsResult(SmsStatus.ERROR, error = "Hisab couldn't add this one. Nothing was changed.") to Undo(emptyList(), emptyList(), 0)
        }
        when (result.status) {
            SmsStatus.ADDED, SmsStatus.EXISTS -> {
                val done = finish(item.copy(status = result.status, addedIds = result.ids, balanceSaved = result.balanceSaved), undo)
                if (result.balanceSaved) tally.balances++
                when {
                    result.status == SmsStatus.ADDED -> tally.added += done
                    sameAs != null -> tally.linked = card
                    else -> tally.existing++
                }
            }
            SmsStatus.DUPLICATE -> {
                desk.update { it.copy(failures = it.failures - source.key, busy = it.busy - source.key) }
                tally.flagged++
            }
            else -> fail(result.error ?: "Hisab couldn't add this one.", result.errorField)
        }
    }

    /** One message for everything adding did, with one Undo for all of it. */
    private fun tell(tally: Tally, also: String? = null): Told? {
        if (tally.total == 0) return null
        val balances = when (tally.balances) {
            0 -> null
            1 -> "Balance updated from the SMS."
            else -> "Balances updated from the SMS."
        }
        val flagged = tally.flagged.takeIf { it > 0 }?.let { "$it look${if (it == 1) "s" else ""} like ${if (it == 1) "a duplicate" else "duplicates"} — check below." }
        val failed = tally.failed.takeIf { it > 0 && tally.total > 1 }?.let { "$it couldn't be added: ${if (it == 1) "its card says" else "their cards say"} why." }
        fun detail(vararg parts: String?) = parts.filterNotNull().joinToString(" ").ifEmpty { null }
        val done = tally.done.toList()
        val undo: (suspend () -> Told?)? = if (done.any { it.undo.before.isNotEmpty() }) ({ takeBack(done) }) else null
        val linked = tally.linked
        return when {
            linked != null -> Told(if (linked.joins) "The two are one transfer now" else "Linked to the recorded transaction", detail(balances), undo = undo)
            tally.added.size == 1 -> Told("Transaction added", detail(inWords(tally.added[0].item), also, balances, flagged, failed), undo = undo)
            tally.added.isNotEmpty() -> Told("${tally.added.size} transactions added", detail(also, balances, flagged, failed), undo = undo)
            tally.balances == 1 -> Told("Balance updated from the SMS", detail(flagged, failed), undo = undo)
            tally.balances > 1 -> Told("${tally.balances} balances updated from the SMS", detail(flagged, failed), undo = undo)
            tally.existing > 0 -> Told("Already added", detail(flagged, failed), NoticeKind.INFO)
            tally.flagged > 0 -> Told("Already recorded?", "Something similar is already in your ledger — check below.", NoticeKind.INFO)
            // The card of a single one says why.
            else -> if (tally.total > 1) Told("${tally.failed} couldn't be added", "Their cards say why.", NoticeKind.PROBLEM) else null
        }
    }

    /** "৳350 · Daraz." */
    private fun inWords(item: SmsItem): String? {
        val book = repository.book.value ?: return null
        val amount = item.draft.amount?.let { book.money(it, book.account(item.draft.accountId)?.currency ?: book.base) }
        return listOfNotNull(amount, item.draft.description.ifBlank { null }).joinToString(" · ").ifEmpty { null }?.let { "$it." }
    }

    // ---- Taking back ------------------------------------------------------------------------

    /** Take back what adding this message did: it is on the list again, as it was. */
    suspend fun undo(key: String): Told? = withContext(work) { desk.value.done[key]?.let { takeBack(listOf(it)) } }

    private suspend fun takeBack(done: List<Done>): Told? = withContext(work) {
        val mine = done.filter { it.takenBack.compareAndSet(false, true) }.sortedBy { it.order }
        if (mine.isEmpty()) return@withContext null
        val keys = mine.mapTo(HashSet()) { it.source.key }
        desk.update { it.copy(busy = it.busy + keys) }
        try {
            when (val outcome = repository.undo(Undo.of(mine.map { it.undo }))) {
                is Outcome.Refused -> {
                    mine.forEach { it.takenBack.set(false) }
                    Told(outcome.message, kind = NoticeKind.PROBLEM)
                }
                is Outcome.Done -> {
                    // On a full phone they aren't kept for the next time, but they are on the list now.
                    kept { repository.bringBack(mine.mapNotNull { it.source.from }) }
                    // Read against the ledger as it was, their cards would say "Already added" for a moment.
                    bookNow()
                    desk.update { d ->
                        d.copy(
                            done = d.done - keys,
                            held = d.held - keys,
                            pasted = d.pasted + mine.filter { it.source.turn > 0 }.associate { it.source.key to it.source },
                            changes = d.changes + mine.associate { it.source.key to it.change },
                            result = null,
                        )
                    }
                    Told("Undone", if (mine.size == 1) "The message is back on the list." else "The messages are back on the list.", NoticeKind.INFO)
                }
            }
        } finally {
            desk.update { it.copy(busy = it.busy - keys) }
        }
    }

    // ---- Leaving messages out ------------------------------------------------------------------

    /** The person doesn't want these: they leave the list, and Hisab doesn't offer them again. */
    suspend fun skip(keys: Collection<String>): Told? = withContext(work) {
        val mine = claim(keys, leaving = true)
        if (mine.isEmpty()) return@withContext null
        val before = desk.value
        val phone = mine.mapNotNull { before.held[it] }
        if (!kept { repository.dealtWith(phone.map { it.text }, skip = true) }) {
            desk.update { it.released(mine) }
            return@withContext Told(NOT_KEPT, kind = NoticeKind.PROBLEM)
        }
        desk.update { it.without(mine) }
        Told(if (mine.size == 1) "Message skipped" else "${mine.size} messages skipped", undo = {
            withContext(work) {
                if (!kept { repository.bringBack(phone) }) return@withContext Told(NOT_KEPT, kind = NoticeKind.PROBLEM)
                desk.update { it.copy(pasted = it.pasted + before.pasted.filterKeys(mine::contains), changes = it.changes + before.changes.filterKeys(mine::contains), wanting = it.wanting + before.wanting.filter(mine::contains)) }
                Told("Undone", if (mine.size == 1) "The message is back on the list." else "The messages are back on the list.", NoticeKind.INFO)
            }
        })
    }

    /** Take what is dealt with off the list, all of it or one message: added, already added, and not a transaction. */
    suspend fun clearFinished(only: String? = null): Told? = withContext(work) {
        // The list may be a moment behind: what is being added or taken back right now is known at the desk.
        val busy = desk.value.busy
        val finished = state.value.messages.filter { it.finished && it.key !in busy && (only == null || it.key == only) }
        val waiting = repository.waiting.value.mapTo(HashSet()) { it.fingerprint }
        if (!kept { repository.dealtWith(finished.filter { it.key in waiting }.map { it.item.text }) }) return@withContext Told(NOT_KEPT, kind = NoticeKind.PROBLEM)
        desk.update { it.without(finished.mapTo(HashSet()) { card -> card.key }).copy(result = if (only == null) null else it.result) }
        null
    }

    /** Read nothing more from this sender; its waiting messages go too. */
    suspend fun ignoreSender(name: String): Told = withContext(work) {
        var its = emptyList<WaitingSms>()
        if (!kept { its = repository.ignoreSender(name) }) return@withContext Told(NOT_KEPT, kind = NoticeKind.PROBLEM)
        Told(
            "Hisab no longer reads messages from “$name”",
            if (its.size > 1) "${its.size} waiting messages are off the list." else null,
            undo = {
                withContext(work) {
                    if (kept { repository.readSender(name, its) }) Told("Messages from “$name” are read again", kind = NoticeKind.INFO) else Told(NOT_KEPT, kind = NoticeKind.PROBLEM)
                }
            },
        )
    }

    /** Read this sender's messages again, from now on. */
    suspend fun readSender(name: String): Told = withContext(work) {
        if (!kept { repository.readSender(name, emptyList()) }) return@withContext Told(NOT_KEPT, kind = NoticeKind.PROBLEM)
        Told("Messages from “$name” are read again", undo = { ignoreSender(name) })
    }

    /** A change to the messages the phone keeps; false: the phone wouldn't (it is full). */
    private fun kept(change: () -> Unit): Boolean = try {
        change()
        true
    } catch (e: SQLiteException) {
        Log.e("Hisab", "The waiting messages weren't changed", e)
        false
    }

    // ---- Accounts ----------------------------------------------------------------------------------

    /** Make the account that messages are about, as they suggest it (or use one of that name again that was put away). */
    suspend fun addAccount(suggestion: SmsImport.AccountSuggestion, currency: String): Told? = withContext(work) {
        val id = Ids.new()
        val sleeping = repository.data.value?.accounts?.firstOrNull { !it.deleted && !it.isActive && it.name.equals(suggestion.name, ignoreCase = true) }
        val outcome = repository.edit { data ->
            // A second tap finds it there already.
            if (data.accounts.any { !it.deleted && it.isActive && it.currency == currency && it.name.equals(suggestion.name, ignoreCase = true) }) return@edit emptyList()
            if (sleeping != null) return@edit listOf(sleeping.copy(isActive = true))
            val clock = repository.clock()
            val input = AccountInput(suggestion.name, suggestion.type, currency, suggestion.openingBalance, Dates.min(suggestion.openingDate, clock.today))
            Edits.addAccount(data, input, clock, holdsNow = false, id = id)
        }
        when (outcome) {
            is Outcome.Refused -> Told("Couldn't add ${suggestion.name}", outcome.message, NoticeKind.PROBLEM)
            is Outcome.Done -> {
                if (outcome.undo.before.isEmpty()) return@withContext null
                val tally = settleWanting(sleeping?.id ?: id)
                val made = if (sleeping != null) "${suggestion.name} is active again" else "${suggestion.name} added"
                val added = tally.added.size.takeIf { it > 0 }?.let { "${Words.count(it, "transaction")} added to it." }
                Told(made, added ?: "Your messages now find it.", undo = {
                    takeBack(tally.done)
                    // By the rules for deleting: never an account that something else was recorded on meanwhile.
                    when (val back = if (sleeping != null) repository.undo(outcome.undo) else repository.edit { Edits.deleteAccount(it, id) }) {
                        is Outcome.Refused -> Told(back.message, kind = NoticeKind.PROBLEM)
                        is Outcome.Done -> Told("Undone", kind = NoticeKind.INFO)
                    }
                })
            }
        }
    }

    /**
     * An account was made in the account sheet, for this message or for none.
     * If its name doesn't tell for certain that it is the message's (or with
     * `other`, the other side of its transfer), the person's having made it
     * there does.
     */
    suspend fun accountMade(accountId: String, key: String?, other: Boolean = false): Told? = withContext(work) {
        val ground = groundWith(accountId) ?: return@withContext null
        val message = key?.let { cards(setOf(it), ground).firstOrNull() }
        when {
            message == null -> Unit
            other -> if (message.otherId != accountId) pickOther(message, accountId)
            else -> if (message.ownId != accountId || !message.item.ownMatched) pickAccount(message, accountId)
        }
        tell(settleWanting(accountId))
    }

    /** A category was made for this message in the category sheet. */
    suspend fun categoryMade(categoryId: String, key: String): Told? = withContext(work) {
        val book = withTimeoutOrNull(10_000) { repository.book.first { it?.category(categoryId) != null } } ?: return@withContext null
        cards(setOf(key), groundOf(book)).firstOrNull()?.let { pickCategory(it, categoryId) }
        null
    }

    private suspend fun groundWith(accountId: String): Ground? =
        withTimeoutOrNull(10_000) { repository.book.first { it?.account(accountId)?.isActive == true } }?.let(::groundOf)

    /** Pasted messages that only waited for an account to be added by themselves. */
    private suspend fun settleWanting(accountId: String): Tally {
        val ground = groundWith(accountId)
        val wanting = desk.value.wanting
        if (ground == null || wanting.isEmpty()) return Tally()
        val found = cards(wanting, ground).filter { it.missing == null }
        desk.update { it.copy(wanting = it.wanting - found.map { card -> card.key }.toSet()) }
        return if (preferences.addsCertainSms.value) settle(found.filter { it.status == SmsStatus.READY }.map { it.key }) else Tally()
    }

    companion object {
        private fun own(form: EntryDraft, parsed: ParsedSms, live: LedgerData): Account? {
            val id = if (form.type == EntryType.TRANSFER && parsed.direction == Direction.CREDIT) form.toAccountId else form.accountId
            return live.accounts.firstOrNull { it.id == id }
        }

        private fun foreign(form: EntryDraft, parsed: ParsedSms, live: LedgerData): String? {
            val currency = parsed.currency ?: return null
            val own = own(form, parsed, live)?.takeIf { it.currency != currency } ?: return null
            return "The message is in $currency; ${own.name} uses ${own.currency}. Enter the amount in ${own.currency}."
        }

        /**
         * The message's amount is taken as it is on an account in its currency,
         * also when the person cleared the field; on any other it is left out,
         * to be typed: $50 is not ৳50.
         */
        private fun fit(form: EntryDraft, parsed: ParsedSms, live: LedgerData): EntryDraft {
            val amount = parsed.amount?.let(Money::editable) ?: return form
            if (foreign(form, parsed, live) != null) return if (Money.parseInput(form.amount) == parsed.amount) form.copy(amount = "") else form
            // Money that came in from an account in another currency: the message says what arrived, not what left.
            if (parsed.direction == Direction.CREDIT && form.needsToAmount(live)) {
                return form.copy(amount = if (Money.parseInput(form.amount) == parsed.amount) "" else form.amount, toAmount = form.toAmount.ifBlank { amount })
            }
            return if (form.amount.isBlank()) form.copy(amount = amount) else form
        }

        /** The longest text taken in at once, and the most messages in it. */
        const val MAX_TEXT = 100_000
        const val MAX_MESSAGES = 500

        /** The reason shown when nothing in particular is wrong but the reader wasn't certain. */
        const val UNSURE = "Hisab isn't sure it read this one right."

        /** The list shows what has been worked out this often (nanoseconds). */
        private const val STEP = 120_000_000L
        private const val DAY = 86_400_000L
        private const val MAX_CHOICES = 4

        /** Readings kept beyond those on the list. */
        private const val SPARE = 200

        private val UNCHANGED = SmsChange()
        private const val NOT_KEPT = "Couldn't save that: this phone's storage may be full."

        /** Fields whose problems Hisab's own remarks about its reading already name. */
        private val SAID_BY_ISSUES = setOf("accountId", "toAccountId", "amount")
    }
}
