package io.github.fr_ost.hisab.ui.welcome

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EditError
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.defaultColor
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.phone.Alerts
import io.github.fr_ost.hisab.phone.SmsReading
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The steps of the first start, in their order. */
@Serializable
internal enum class Step { HELLO, SMS, YOU, ACCOUNTS, SAFE }

/** What takes a moment, one at a time. */
internal enum class Work { EXAMPLE, OPEN_BACKUP, RESTORE, READ_SMS, SAVE }

/** What the person said about one of the accounts offered; null is what the step proposes itself. */
@Serializable
internal data class Said(val id: String, val ticked: Boolean? = null, val holds: String? = null, val name: String? = null)

/** Everything said and ticked so far. */
@Serializable
internal data class Draft(
    val step: Step = Step.HELLO,
    val name: String = "",
    val currency: String = "BDT",
    /** Null: what is usual for the currency. */
    val format: NumberFormat? = null,
    /** How many messages the last 30 days had, once they have been read. */
    val read: Int? = null,
    val accounts: Map<String, Said> = emptyMap(),
    /** How many bank accounts are offered. */
    val banks: Int = 1,
    /** What the accounts step came to, for the step after it. */
    val made: String? = null,
    /** All of it came out of a backup. */
    val restored: Boolean = false,
) {
    val grouping: NumberFormat get() = format ?: usualFormat(currency)
}

/** How large numbers are usually written where a currency is used: 1,00,000 in South Asia. */
internal fun usualFormat(currency: String) = if (currency in setOf("BDT", "INR", "PKR")) NumberFormat.SOUTH_ASIAN else NumberFormat.INTERNATIONAL

/** An account the accounts step offers: one of the usual ones, or one found in the messages. */
@Immutable
internal class Offer(
    val key: String,
    val name: String,
    val type: AccountType,
    val hint: String,
    val color: String,
    val currency: String,
    val found: SmsImport.FoundAccount? = null,
    /** Banks and cards are many: the person says which. */
    val named: Boolean = false,
)

/**
 * The first start, from hello to the open app. What was said and ticked is
 * written down at every change, so closing Hisab in the middle, the lock, or
 * Android making room comes back to the same step. Work that takes a moment
 * goes on through a rotation: there is one of these as long as Hisab runs.
 */
@Stable
internal class Welcoming(private val app: HisabApplication) {
    var draft by mutableStateOf(leftOff())
        private set

    /** What is being saved or read just now; its button shows it, and the others wait. */
    var doing by mutableStateOf<Work?>(null)
        private set
    val busy: Boolean get() = doing != null

    /** How far the waiting messages are, while they are read into the new accounts. */
    var recording by mutableStateOf<SmsReading.Progress?>(null)
        private set

    /** What went wrong, until it has been said. */
    var problem by mutableStateOf<String?>(null)

    /** What is wrong with an account, by its offer's key. */
    var refused by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** Goes up whenever accounts were refused: the first of them then comes into view. */
    var refusals by mutableIntStateOf(0)
        private set

    /** The accounts the waiting messages are about, and the currency they are in. */
    var found by mutableStateOf<List<SmsImport.FoundAccount>>(emptyList())
        private set
    private var foundCurrency = "BDT"

    /** The backup file that was picked, as it was read. */
    var backup by mutableStateOf<Backup.Read?>(null)
        private set

    /** That file, when it was picked for keeping the backup in: Hisab goes on with it once it is restored. */
    private var goOnWith: Uri? = null

    /** Show what is in a backup, to be restored or put away (null). */
    fun offer(read: Backup.Read?, goOnWith: Uri? = null) {
        backup = read
        this.goOnWith = goOnWith
    }

    /** Where it was left. */
    private fun leftOff(): Draft {
        val kept = app.preferences.recall(KEY)
        // Closed just as a backup had come back: only the last step is left.
        if (kept == null && app.repository.data.value?.isEmpty() == false) return Draft(step = Step.SAFE, restored = true)
        return kept?.let { runCatching { Json.decodeFromString<Draft>(it) }.getOrNull() } ?: Draft()
    }

    fun change(edit: (Draft) -> Draft) {
        draft = edit(draft)
        app.preferences.remember(KEY, Json.encodeToString(draft))
    }

    fun go(step: Step) = change { it.copy(step = step) }

    private fun work(what: Work, sorry: String, act: suspend () -> Unit) {
        if (busy) return
        doing = what
        problem = null
        app.scope.launch(Dispatchers.Main) {
            try {
                act()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Hisab", "The first start: $sorry", e)
                problem = sorry
            } finally {
                recording = null
                doing = null
            }
        }
    }

    // ---- Hello -------------------------------------------------------------------

    /** From here on the first start shows until it is finished, whatever is in the ledger. */
    fun begin(next: Step) {
        app.preferences.welcoming.value = true
        // Begun while the example was still there, it isn't something that came back from a backup.
        change { it.copy(step = next, restored = false) }
    }

    fun lookAround() = work(Work.EXAMPLE, "The example couldn't be made. This phone's storage may be full.") {
        withContext(Dispatchers.IO) {
            val example = Demo.ledger(Dates.today(), System.currentTimeMillis())
            // What an invented person has spent by now is no reason for a notification.
            Alerts.reset(app, Book(example, Dates.today()))
            // Before the example is there: closed just then, it isn't taken for a ledger that was begun.
            app.preferences.welcoming.value = false
            app.repository.commit(example.records())
        }
        done()
    }

    fun openBackup(uri: Uri) = work(Work.OPEN_BACKUP, "That file couldn't be read.") {
        offer(
            withContext(Dispatchers.IO) {
                try {
                    Backup.read(Files.read(app, uri))
                } catch (_: OutOfMemoryError) {
                    // A film, picked by mistake.
                    Backup.Read.Bad("The file is too large to be a Hisab backup.")
                }
            },
        )
    }

    fun openCopy(copy: Backups.Copy) = work(Work.OPEN_BACKUP, "That copy couldn't be read.") {
        backup = withContext(Dispatchers.IO) { app.backups.read(copy) }
    }

    fun restore(read: Backup.Read.Ok) = work(Work.RESTORE, "The backup couldn't be restored. This phone's storage may be full.") {
        // Before the ledger fills: the last step still comes.
        app.preferences.welcoming.value = true
        app.backups.restore(read)
        change { Draft(step = Step.SAFE, restored = true, made = "Restored ${contents(read.summary)}.") }
        goOnWith?.let { app.backups.choose(it, isFolder = false) }
        offer(null)
    }

    // ---- SMS -----------------------------------------------------------------------

    fun readRecent() = work(Work.READ_SMS, "The messages couldn't be read.") {
        val summary = withContext(Dispatchers.IO) { SmsReading.readRecent(app) }
        lookForAccounts(app.repository.waiting.value)
        change { it.copy(read = summary.read) }
    }

    // ---- You -----------------------------------------------------------------------

    fun saveYou() = work(Work.SAVE, "That couldn't be saved. This phone's storage may be full.") {
        val said = draft
        val outcome = withContext(Dispatchers.IO) { settle(said) }
        if (outcome is Outcome.Refused) problem = outcome.message else go(Step.ACCOUNTS)
    }

    /** The categories are made once only: this step can be left, come back to and tapped twice. */
    private suspend fun settle(said: Draft): Outcome {
        val repository = app.repository
        if (repository.loaded().isEmpty()) {
            val made = repository.startFresh(said.name, said.currency)
            if (made is Outcome.Refused) return made
        }
        return repository.edit { data ->
            listOf(Edits.updateSettings(data) { it.copy(displayName = said.name.trim(), baseCurrency = said.currency, numberFormat = said.grouping, timezone = ZoneId.systemDefault().id) })
        }
    }

    // ---- Accounts --------------------------------------------------------------------

    /** Which accounts the waiting messages are about. */
    suspend fun lookForAccounts(waiting: List<WaitingSms>) {
        val (accounts, currency) = withContext(Dispatchers.Default) {
            val data = app.repository.loaded()
            val today = Dates.today()
            val known = SmsImport.rememberedAccounts(data, today)
            val items = waiting.map {
                val (date, time) = Dates.local(it.receivedAt)
                SmsImport.read(it.text, data, today, known, ReceivedAt(date, time), app.repository.senderOf(it.sender))
            }
            // Their amounts are in taka whatever the main currency is.
            val currency = items.mapNotNull { it.parsed.currency ?: it.parsed.balanceCurrency }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "BDT"
            SmsImport.accountsFound(items, currency) to currency
        }
        foundCurrency = currency
        found = accounts
    }

    /** What the accounts step offers now: the messages' accounts first, then the usual ones Hisab doesn't have yet. */
    fun offers(book: Book): List<Offer> {
        val known = book.accounts.map { it.name.lowercase() }.toSet()
        val fromMessages = found.map {
            val account = it.suggestion
            Offer("found:${account.name}", account.name, account.type, Words.count(it.messages, "message"), colorOf(account.name, account.type), foundCurrency, it)
        }
        val taken = known + fromMessages.map { it.name.lowercase() }
        val usual = buildList {
            add(Offer("cash", "Cash", AccountType.CASH, "In your pocket and at home", "green", book.base))
            // Wallets hold taka only.
            if (book.base == "BDT") for ((name, color) in WALLETS) add(Offer(name.lowercase(), name, AccountType.MOBILE_WALLET, "Mobile wallet", color, book.base))
            repeat(draft.banks) { n -> add(Offer("bank:$n", if (n == 0) "Bank account" else "Bank account ${n + 1}", AccountType.BANK, "Savings or current account", "blue", book.base, named = true)) }
            add(Offer("card", "Credit card", AccountType.CARD, "Counts as what you owe", "indigo", book.base, named = true))
        }
        val existing = book.live.accounts.map { it.id }.toSet()
        return (fromMessages + usual.filter { it.name.lowercase() !in taken || it.named }).filter { draft.accounts[it.key]?.id !in existing }
    }

    private fun colorOf(name: String, type: AccountType) = WALLETS.firstOrNull { it.first == name }?.second ?: defaultColor(type)

    /** Everyone has cash, and the messages' accounts are certainly used: those are ticked from the start. */
    fun ticked(offer: Offer): Boolean = draft.accounts[offer.key]?.ticked ?: (offer.found != null || offer.key == "cash")

    /** What an account holds now, as typed or as its newest message says. */
    fun holds(offer: Offer): String = draft.accounts[offer.key]?.holds ?: offer.found?.latestBalance?.let(Money::editable).orEmpty()

    fun nameOf(offer: Offer): String = draft.accounts[offer.key]?.name.orEmpty()

    fun say(offer: Offer, edit: (Said) -> Said) {
        change { it.copy(accounts = it.accounts + (offer.key to edit(it.accounts[offer.key] ?: Said(Ids.new())))) }
        refused = refused - offer.key
    }

    fun anotherBank() = change { it.copy(banks = it.banks + 1) }

    /**
     * Make the ticked accounts, all or none of them, and read the waiting
     * messages again now that they have somewhere to go.
     */
    fun addAccounts(ticked: List<Offer>) = work(Work.SAVE, "The accounts couldn't be added. This phone's storage may be full.") {
        // Their ids are written down first: tapped twice, or closed halfway, nothing is made twice.
        change { draft -> draft.copy(accounts = draft.accounts + ticked.filter { it.key !in draft.accounts }.associate { it.key to Said(Ids.new()) }) }
        val problems = withContext(Dispatchers.Default) {
            buildMap { records(app.repository.loaded(), ticked) { offer, message -> put(offer.key, message) } }
        }
        refused = problems
        if (problems.isNotEmpty()) {
            refusals++
            return@work
        }
        val outcome = withContext(Dispatchers.IO) { app.repository.edit { data -> records(data, ticked) { _, message -> throw EditError(message, null) } } }
        if (outcome is Outcome.Refused) {
            problem = outcome.message
            return@work
        }
        // Not later than now: some may have come before the date was put right.
        val waiting = app.repository.waiting.value.map { IncomingSms(it.sender, it.text, minOf(it.receivedAt, System.currentTimeMillis())) }
        val outcomes = if (waiting.isEmpty()) emptyList() else withContext(Dispatchers.IO) { SmsReading.read(app, waiting, notify = false) { recording = SmsReading.Progress(it, waiting.size) } }
        change { it.copy(step = Step.SAFE, made = made(ticked.size, outcomes)) }
    }

    /** The records of the ticked accounts, in their order; `onRefused` hears about each that can't be made. */
    private fun records(data: LedgerData, ticked: List<Offer>, onRefused: (Offer, String) -> Unit): List<Synced> {
        val clock = app.repository.clock()
        val now = System.currentTimeMillis()
        val made = mutableListOf<Synced>()
        for ((order, offer) in ticked.withIndex()) {
            val id = draft.accounts[offer.key]?.id ?: continue
            val so = data.withRecords(made)
            if (so.accounts.any { it.id == id }) continue
            val typed = Money.parseInput(holds(offer))
            val holds = typed?.let { if (offer.type == AccountType.CARD) -kotlin.math.abs(it) else it }
            val suggestion = offer.found?.suggestion
            val input = AccountInput(
                name = nameOf(offer).trim().ifEmpty { offer.name },
                type = offer.type,
                currency = offer.currency,
                // An account from the messages starts with what it held before the oldest of them.
                openingBalance = suggestion?.openingBalance ?: holds ?: 0L,
                openingDate = suggestion?.openingDate ?: clock.today,
                color = offer.color,
            )
            try {
                val account = Edits.addAccount(so, input, clock, holdsNow = suggestion == null && holds != null, id = id, createdAt = now + order)
                made += account
                // Its own messages say what it holds, unless the person knows better.
                if (suggestion != null && holds != null && holds != offer.found.latestBalance) made += Edits.updateBalance(so.withRecords(account), id, holds, clock.today, null, clock, createdAt = now + order)
            } catch (e: EditError) {
                onRefused(offer, e.message ?: "That account can't be added.")
            }
        }
        return made
    }

    private fun made(accounts: Int, outcomes: List<Received>): String? {
        val added = outcomes.count { it is Received.Added }
        val left = outcomes.count { it == Received.Review }
        return listOfNotNull(
            "${Words.count(accounts, "account")} added.".takeIf { accounts > 0 },
            "${Words.count(added, "transaction")} recorded from your messages.".takeIf { added > 0 },
            "${Words.count(left, "message waits", "messages wait")} for you under Import SMS.".takeIf { left > 0 },
        ).joinToString(" ").ifEmpty { null }
    }

    // ---- The end ----------------------------------------------------------------------

    /** Open Hisab: after a moment, so the second of two taps doesn't land on what is under the button there. */
    fun finish() = work(Work.SAVE, "Hisab couldn't be opened.") {
        delay(250)
        done()
    }

    /** The first start is over: the app itself shows. */
    fun done() {
        // The widget or a notification, tapped before there was anything to open. What was shared with Hisab still counts.
        if (app.sharedText.value == null) app.opens.value = null
        app.preferences.welcoming.value = false
        app.preferences.remember(KEY, null)
        app.desk.remove(DESK)
    }

    companion object {
        private const val KEY = "welcome"
        const val DESK = "welcome"
        private val WALLETS = listOf("bKash" to "rose", "Nagad" to "orange", "Rocket" to "violet", "Upay" to "amber")

        fun of(app: HisabApplication): Welcoming = app.desk.getOrPut(DESK) { Welcoming(app) } as Welcoming
    }
}

/** "5 accounts, 1,204 transactions and 12 categories". */
internal fun contents(summary: Backup.Summary): String {
    val parts = listOf(
        summary.accounts to "account", summary.transactions to "transaction", summary.balanceUpdates to "balance update", summary.categories to "category",
        summary.budgets to "budget", summary.recurring to "recurring transaction", summary.exchangeRates to "exchange rate",
    ).filter { it.first > 0 }.map { (count, one) -> if (one == "category") Words.count(count, one, "categories") else Words.count(count, one) }
    return if (parts.isEmpty()) "nothing" else inWords(parts)
}

/** "a", "a and b", "a, b and c". */
internal fun inWords(parts: List<String>): String = if (parts.size < 2) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
