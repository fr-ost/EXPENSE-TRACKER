package io.github.fr_ost.hisab.core.sms

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountSummary
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EditError
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.KnownBalance
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import java.security.MessageDigest

enum class SmsStatus {
    /** Needs a look before adding (see `issues`). */
    REVIEW,
    /** Complete and confident. */
    READY,
    /** Not a transaction (a code, an advert, a failed payment…); can still be reviewed. */
    IGNORED,
    ADDED,
    /** Added earlier (the same message). */
    EXISTS,
    /** Something similar is already recorded; add anyway, link or skip. */
    DUPLICATE,
    ERROR,
}

/** A recorded movement that looks like the one a message describes. */
data class SimilarTransaction(val id: String, val description: String, val date: String, val amount: Long, val account: String)

/** One message on its way into the ledger (the website's SmsItem, src/components/sms/sms-model.ts). */
data class SmsItem(
    val text: String,
    val parsed: ParsedSms,
    val draft: SmsDraft,
    val fee: SmsDraft?,
    val includeFee: Boolean = true,
    /** Set the account's balance to the one the message reports (see `reportedBalance`). */
    val includeBalance: Boolean = true,
    /** The message's balance is recorded (now, or when it was added before). */
    val balanceSaved: Boolean = false,
    /** What is missing or has to be checked before it can be added. */
    val issues: List<String>,
    /** Why it isn't added without a tap although nothing is missing (see SmsCheck). */
    val doubts: List<String> = emptyList(),
    /** The message's own account was found from what it says (not guessed from its kind). */
    val ownMatched: Boolean,
    val status: SmsStatus,
    /** Transactions made from this message (main first, then the fee). */
    val addedIds: List<String> = emptyList(),
    val receivedAt: ReceivedAt? = null,
    /** Who sent it, for a message the phone received. */
    val sender: SmsSender? = null,
    val similar: SimilarTransaction? = null,
    val error: String? = null,
    val errorField: String? = null,
    /** Hisab failed to read it: only its text can be shown. */
    val unreadable: Boolean = false,
)

/** What adding one message did; `records` are what to save (unstamped). */
data class SmsResult(
    val status: SmsStatus,
    val ids: List<String> = emptyList(),
    val balanceSaved: Boolean = false,
    val similar: SimilarTransaction? = null,
    val error: String? = null,
    val errorField: String? = null,
    val records: List<Synced> = emptyList(),
)

/** What happened to a message the phone received by itself. */
sealed interface Received {
    val records: List<Synced>

    /** Something is recorded that wasn't before. A message that comes again and only reports a balance is `Balance` again, but no news. */
    val isNew: Boolean get() = (this is Added || this is Balance) && records.isNotEmpty()

    /** Its transaction is in the ledger; `title` and `detail` say which, for a notification. */
    data class Added(val title: String, val detail: String, override val records: List<Synced>, val ids: List<String> = emptyList()) : Received
    /** It only reported a balance, which is now the account's. */
    data class Balance(val title: String, val detail: String, override val records: List<Synced>) : Received
    /** Added earlier (perhaps now with the balance it reports). `deleted`: and what it added was deleted, or taken back, since. */
    data class Exists(override val records: List<Synced>, val deleted: Boolean = false) : Received
    /** Keep it for the person to look at on Import SMS. */
    data object Review : Received { override val records: List<Synced> get() = emptyList() }
    /** Not a transaction: not kept. */
    data object Ignored : Received { override val records: List<Synced> get() = emptyList() }
}

/**
 * The website's SMS import (src/lib/server/services/sms.ts and
 * sms-inbox.ts), on the phone. Each message has a fingerprint of its
 * normalised text — the website's own, so a backup moved between them still
 * knows which messages were added — and its transaction is stored under
 * "sms:<fingerprint>:0", its fee under ":1" and the balance it reports under
 * ":b", with ids made from the same key: the same message is never added
 * twice, here, on another phone or after a restore.
 */
object SmsImport {
    // JavaScript's own \s, written out: the website makes the same fingerprint
    // from it, and Android's regular expressions refuse the "(?U)" that would
    // ask a desktop Java for the same thing.
    private val SPACES = Regex("[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

    fun fingerprint(text: String): String {
        val normalized = SmsParser.normalize(text).lowercase().replace(SPACES, " ")
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }.take(40)
    }

    fun key(text: String, part: String) = "sms:${fingerprint(text)}:$part"

    // ---- Reading -------------------------------------------------------------

    /** Starts what is remembered about the account on the other side of a message: whose it is, by its bank or wallet and its number. */
    internal const val OTHER_SIDE = ">"

    /** Somebody else's: money that went there was spent, money from there earned. */
    private const val SOMEBODY = ""

    private fun otherSide(parsed: ParsedSms): String? {
        // Cash goes to an agent or comes out of a machine, whoever's these are.
        if (parsed.channel == Channel.ATM || parsed.channel == Channel.CASH_OUT || parsed.channel == Channel.CASH_IN) return null
        val number = SmsCheck.otherNumber(parsed)
        // "At SHWAPNO, by bKash": who was paid is the shop.
        val named = parsed.counterparty
        if (number == null && (parsed.otherProvider == null || (named != null && !parsed.otherProvider.pattern.containsMatchIn(named)))) return null
        return "$OTHER_SIDE${parsed.otherProvider?.id ?: "?"}:${number.orEmpty()}"
    }

    /**
     * The account each bank or wallet's earlier messages were recorded on, read
     * from the ledger: every SMS transaction keeps its message as its note.
     * With it, whose account was on the other side.
     */
    fun rememberedAccounts(data: LedgerData, today: String): Map<String, String> {
        val rows = data.live().transactions
            .filter { it.smsKey?.startsWith("sms:") == true && it.smsKey.endsWith(":0") && !it.notes.isNullOrEmpty() }
            .sortedByDescending { it.createdAt }
            .take(300)
            .reversed()
        val accounts = data.accounts.associateBy { it.id }
        val remembered = mutableMapOf<String, String>()
        for (row in rows) {
            // Read as it was when it was added: an offer below the transaction says nothing about which way it went.
            val alone = runCatching { SmsCheck.read(row.notes!!, today) }.getOrNull() ?: continue
            val own = when {
                row.type != EntryType.TRANSFER || alone.direction == Direction.DEBIT -> row.accountId
                alone.direction == Direction.CREDIT -> row.toAccountId
                else -> ownOf(alone, accounts[row.accountId], accounts[row.toAccountId])?.id
            } ?: continue
            val parsed = accounts[own]?.let { asSent(alone, it, today) } ?: alone
            otherSide(parsed)?.let { remembered[it] = if (row.type != EntryType.TRANSFER) SOMEBODY else if (own == row.accountId) row.toAccountId.orEmpty() else row.accountId }
            val key = SmsSuggest.rememberKey(parsed) ?: continue
            remembered[key] = own
            parsed.provider?.let { remembered["${it.id}:"] = own }
        }
        return remembered
    }

    /**
     * An entry keeps its message but not who sent it. "BDT 3,000 debited from
     * your A/C ***4567 for bKash" names the other side alone: read by itself it
     * is bKash's, and bKash's own messages would go to the bank's account from
     * then on. The account it was recorded on says whose it was.
     */
    private fun asSent(parsed: ParsedSms, own: Account, today: String): ParsedSms {
        val named = parsed.provider ?: parsed.otherProvider ?: return parsed
        if (SmsSuggest.nameMatches(own, named)) return if (parsed.provider == null) parsed.copy(provider = named, otherProvider = null) else parsed
        val bank = Providers.ALL.firstOrNull { SmsSuggest.nameMatches(own, it) }
        if (bank != null && !SmsCheck.related(bank, named)) return SmsCheck.read(parsed.text, today, sender = SmsSender(bank.name))
        // A wallet's own message has a number of its own and none of "your A/C".
        val isBanks = parsed.accountDigits != null || (parsed.reference == null && (own.type == AccountType.BANK || own.type == AccountType.CARD))
        return if (named.kind == AccountType.MOBILE_WALLET && isBanks) parsed.copy(provider = null, otherProvider = named) else parsed
    }

    /** What a reading takes from what is remembered: while that is the same, so is the reading. */
    fun recalled(parsed: ParsedSms, remembered: Map<String, String>): List<String?> = buildList {
        add(SmsSuggest.rememberKey(parsed)?.let(remembered::get))
        add(parsed.provider?.let { remembered["${it.id}:"] })
        val side = otherSide(parsed) ?: return@buildList
        add(remembered[side])
        // The numbers the person's own account there goes by.
        parsed.otherProvider?.let { there -> remembered.keys.filterTo(this) { it.startsWith("${there.id}:") || it.startsWith("$OTHER_SIDE${there.id}:") } }
    }

    /**
     * Which of a transfer's two accounts a message is about that doesn't say
     * which way the money went: the one with its bank's name or its digits,
     * else the one that isn't cash. Null when that doesn't tell.
     */
    private fun ownOf(parsed: ParsedSms, from: Account?, to: Account?): Account? {
        val two = listOfNotNull(from, to)
        fun fits(account: Account) = parsed.accountDigits?.let { SmsSuggest.digitsMatch(account, it) } == true || parsed.provider?.let { SmsSuggest.nameMatches(account, it) } == true
        return two.singleOrNull(::fits) ?: two.singleOrNull { it.type != AccountType.CASH }
    }

    /**
     * What Hisab read, with what the person's transfer says about it when the
     * message itself doesn't: which way the money went. Its balance, its fee
     * and the messages after it go to the right one of the two accounts then.
     */
    fun settled(parsed: ParsedSms, type: EntryType, from: Account?, to: Account?): ParsedSms =
        if (parsed.direction != null || type != EntryType.TRANSFER) parsed
        else parsed.copy(direction = if (to != null && ownOf(parsed, from, to)?.id == to.id) Direction.CREDIT else Direction.DEBIT)

    /**
     * An entry keeps its message but not who sent it. Where only the sender
     * says which bank it is, `rememberedAccounts` knows the account by its
     * digits alone: here it counts for this bank too, unless it is named
     * after another one, whose accounts can end in the same digits.
     */
    private fun withSender(parsed: ParsedSms, accounts: List<Account>, remembered: Map<String, String>): Map<String, String> {
        val provider = parsed.provider ?: return remembered
        val key = SmsSuggest.rememberKey(parsed) ?: return remembered
        val id = remembered["?:${parsed.accountDigits}"]
        if (id == null || key in remembered || Providers.detect(SmsParser.normalize(parsed.text)).first?.id == provider.id) return remembered
        val account = accounts.firstOrNull { it.id == id } ?: return remembered
        return if (Providers.ALL.any { it.id != provider.id && SmsSuggest.nameMatches(account, it) }) remembered else remembered + (key to id)
    }

    /**
     * A bank's last message was about the card there, this one has the number
     * of an account (or the other way round): it goes to the one that is of
     * its kind, not to the one the last message was about.
     */
    private fun ofItsKind(parsed: ParsedSms, accounts: List<Account>, known: Map<String, String>): Map<String, String> {
        val bank = parsed.provider ?: return known
        if (parsed.accountDigits == null || SmsSuggest.rememberKey(parsed) in known) return known
        val one = accounts.singleOrNull { it.isActive && SmsSuggest.nameMatches(it, bank) && (it.type == AccountType.CARD) == parsed.isCard } ?: return known
        return known + ("${bank.id}:" to one.id)
    }

    /**
     * How the same description was recorded last time, to repeat the person's
     * own choices. "City Bank debit" of a message that names nobody (`named`)
     * isn't the one before it that said "for bKash".
     */
    fun learned(data: LedgerData, description: String, named: Boolean = true): LearnedEntry? {
        if (description.isEmpty()) return null
        val same = data.live().transactions.filter { it.type != EntryType.ADJUSTMENT && it.description.equals(description, ignoreCase = true) }
        val last = same.maxByOrNull { it.createdAt } ?: return null
        fun saysWhere(row: Transaction) = row.type == EntryType.TRANSFER && row.smsKey?.endsWith(":0") == true && runCatching { otherSide(SmsCheck.read(row.notes.orEmpty(), row.date)) }.getOrNull() != null
        val match = if (named || !saysWhere(last)) last else same.sortedByDescending { it.createdAt }.take(5).firstOrNull { !saysWhere(it) } ?: return null
        return LearnedEntry(match.type, match.accountId, match.toAccountId, match.categoryId, match.scope, match.countAsExpense)
    }

    /** Transactions already made from this message (main first), and whether its balance is recorded. */
    fun existing(data: LedgerData, text: String): Pair<List<String>, Boolean> {
        val prefix = "sms:${fingerprint(text)}:"
        val live = data.live()
        val ids = live.transactions.filter { it.smsKey == "${prefix}0" || it.smsKey == "${prefix}1" }.sortedBy { it.smsKey }.map { it.id }
        val saved = live.checkpoints.any { it.smsKey == "${prefix}b" }
        return ids to saved
    }

    /** Read a message against the ledger: what it is, which accounts, and whether it was added before. */
    fun build(
        text: String,
        data: LedgerData,
        today: String,
        remembered: Map<String, String>,
        receivedAt: ReceivedAt? = null,
        sender: SmsSender? = null,
    ): SmsItem {
        val live = data.live()
        var parsed = SmsCheck.read(text, today, receivedAt, sender)
        val known = ofItsKind(parsed, live.accounts, if (sender == null) remembered else withSender(parsed, live.accounts, remembered))
        val side = otherSide(parsed)
        val number = side?.let { SmsCheck.otherNumber(parsed) }
        // Money from a wallet, and not whose. If it was the person's own, that wallet's message says so (`isOtherSide`): until then it is income.
        val wallet = parsed.otherProvider?.takeIf { number == null && it.kind == AccountType.MOBILE_WALLET && parsed.direction == Direction.CREDIT && parsed.channel != Channel.ADD_MONEY && "${it.id}:" in known }
        // An account that was put away since is nobody's any more.
        // "To A/C ***8899" can be the person's "DBBL 8899"; "to DESCO A/C 12348899" is what DESCO knows them by.
        val nameless = number?.takeIf { parsed.otherProvider == null && parsed.accountDigits != null && parsed.counterparty == null }
        val whose = (ownBy(parsed, number, known, live.accounts) ?: side?.let(known::get) ?: nameless?.let { called(it, live.accounts) })?.takeIf { id -> wallet == null && (id == SOMEBODY || live.accounts.any { it.id == id && it.isActive }) }
        val accounts = live.accounts.filterNot {
            isAnotherBanks(it, parsed, known) || (side != null && isSomebodys(it, parsed, number, whose, known)) || (wallet != null && SmsSuggest.nameMatches(it, wallet)) || isCardThere(it, parsed, live.accounts)
        }
        var learned = learned(live, parsed.description, named = side != null)
        if (side != null) learned = lesson(learned, parsed, number, whose, SmsSuggest.suggest(parsed, accounts, live.categories, today, known).draft.type)
        fun suggest() = SmsSuggest.suggest(parsed, accounts, live.categories, today, known, learned)
        var suggestion = suggest()
        val from = parsed.counterpartyDigits
        if (parsed.direction == Direction.CREDIT && parsed.accountDigits == null && from != null && accounts.any { it.id == suggestion.ownId(parsed) && SmsSuggest.digitsMatch(it, from) }) {
            // "Loan instalment received from A/C ***4567", says the bank of that very account: did it come in or go out?
            parsed = parsed.copy(direction = null)
            suggestion = suggest()
        }
        val (existing, balanceSaved) = existing(live, text)
        val draft = suggestion.draft
        val own = live.accounts.firstOrNull { it.id == suggestion.ownId(parsed) }
        val credit = parsed.direction == Direction.CREDIT
        val doubts = SmsCheck.doubts(parsed, own, suggestion.ownMatch != null, live.accounts, known, sender, today, learned) +
            if (live.transactions.any { isOtherSide(live, it, draft, parsed) }) {
                emptyList()
            } else {
                val there = live.accounts.firstOrNull { draft.type == EntryType.TRANSFER && it.id == if (credit) draft.accountId else draft.toAccountId }
                // Anybody can send money from a bank; the person's own goes where they send it.
                val open = side != null && whose == null && there != null && there.type != AccountType.CASH &&
                    if (number == null) credit && parsed.channel != Channel.ADD_MONEY else goesBy(there, number, known) != true
                listOfNotNull(SmsCheck.guessedTransfer(parsed, learned, live.accounts), if (open) SmsCheck.strange(number, parsed.otherProvider, there, credit) else null)
            }
        val status = when {
            existing.isNotEmpty() -> SmsStatus.EXISTS
            parsed.ignored != null -> SmsStatus.IGNORED
            suggestion.ready && doubts.isEmpty() -> SmsStatus.READY
            else -> SmsStatus.REVIEW
        }
        return SmsItem(
            text = text.trim(),
            parsed = parsed,
            draft = draft,
            fee = suggestion.fee,
            balanceSaved = balanceSaved,
            issues = suggestion.issues,
            doubts = doubts,
            ownMatched = suggestion.ownMatch == SmsSuggestion.Match.MATCHED,
            status = status,
            addedIds = existing,
            receivedAt = receivedAt,
            sender = sender,
        )
    }

    private fun SmsSuggestion.ownId(parsed: ParsedSms): String? =
        if (draft.type == EntryType.TRANSFER && parsed.direction == Direction.CREDIT) draft.toAccountId else draft.accountId

    /**
     * Two banks' accounts can end in the same digits: is this one named after
     * another bank than the message's, and never chosen for it?
     */
    private fun isAnotherBanks(account: Account, parsed: ParsedSms, known: Map<String, String>): Boolean {
        val provider = parsed.provider ?: return false
        val digits = parsed.accountDigits ?: return false
        if (!SmsSuggest.digitsMatch(account, digits) || SmsSuggest.nameMatches(account, provider) || known[SmsSuggest.rememberKey(parsed)] == account.id) return false
        return Providers.ALL.any { !SmsCheck.related(it, provider) && SmsSuggest.nameMatches(account, it) }
    }

    /** Is this one of the numbers an account is known by, in its name or from its bank's messages? Null: none is known yet. */
    private fun goesBy(account: Account, number: String, known: Map<String, String>): Boolean? {
        val numbers = account.name.split(Regex("\\D+")) + known.filterValues { it == account.id }.keys.map { it.substringAfter(':') }
        return numbers.filter { it.length >= 3 }.ifEmpty { null }?.any { it.endsWith(number) || number.endsWith(it) }
    }

    /** The one account with this number in its name: "City Bank 4567". */
    private fun called(number: String, accounts: List<Account>): String? = accounts.filter { it.isActive && goesBy(it, number, emptyMap()) == true }.singleOrNull()?.id

    /** The person's own account with this number at the bank on the other side: it is called so, or that bank's messages were about it. */
    private fun ownBy(parsed: ParsedSms, number: String?, known: Map<String, String>, accounts: List<Account>): String? {
        val there = parsed.otherProvider ?: return null
        if (number == null) return null
        called(number, accounts.filter { SmsSuggest.nameMatches(it, there) })?.let { return it }
        val start = "${there.id}:"
        return known.filterKeys { key -> key.startsWith(start) && key.substringAfter(':').let { it.length >= 3 && (it.endsWith(number) || number.endsWith(it)) } }.values.distinct().singleOrNull()
    }

    /** "Deposit from City Bank" came from the person's account there, not from their credit card, unless it says so. */
    private fun isCardThere(account: Account, parsed: ParsedSms, accounts: List<Account>): Boolean {
        val there = parsed.otherProvider?.takeIf { account.type == AccountType.CARD && SmsSuggest.nameMatches(account, it) } ?: return false
        if (parsed.provider?.let { SmsSuggest.nameMatches(account, it) } == true || parsed.counterpartyDigits?.let { SmsSuggest.digitsMatch(account, it) } == true) return false
        return accounts.count { it.isActive && it.type != AccountType.CARD && SmsSuggest.nameMatches(it, there) } == 1 && !SmsCheck.paysCard(parsed)
    }

    /** The person has an account at the bank or wallet the money went to or came from, but the message is about another one there. */
    private fun isSomebodys(account: Account, parsed: ParsedSms, number: String?, whose: String?, known: Map<String, String>): Boolean {
        val there = parsed.otherProvider ?: return false
        if (parsed.provider?.let { SmsSuggest.nameMatches(account, it) } == true) return false
        if (whose != null) return account.id != whose && (SmsSuggest.nameMatches(account, there) || number != null && SmsSuggest.digitsMatch(account, number))
        if (number == null) return false
        if (SmsSuggest.nameMatches(account, there)) return goesBy(account, number, known) == false
        return SmsSuggest.digitsMatch(account, number) && Providers.ALL.any { !SmsCheck.related(it, there) && SmsSuggest.nameMatches(account, it) }
    }

    /**
     * What to repeat of the last entry with the same description when the
     * message names whose account is on the other side. "Fund transfer" and
     * "City Bank debit" don't: that somebody was paid that way says nothing
     * about the next one, to the person's own bKash, nor the other way round.
     */
    private fun lesson(last: LearnedEntry?, parsed: ParsedSms, number: String?, whose: String?, suggested: EntryType): LearnedEntry? {
        val credit = parsed.direction == Direction.CREDIT
        return when {
            // "Sent to 01811112222": the description says it.
            last != null && number != null && number.takeLast(4) in parsed.description -> last
            whose == null -> last?.takeIf { it.type != EntryType.TRANSFER && suggested != EntryType.TRANSFER }
            whose == SOMEBODY -> last?.takeIf { it.type != EntryType.TRANSFER }
            last?.type == EntryType.TRANSFER && whose == (if (credit) last.accountId else last.toAccountId) -> last
            else -> LearnedEntry(EntryType.TRANSFER, if (credit) whose else "", if (credit) null else whose, null, null, false)
        }
    }

    /** `build`, but a message that can't be read never stops the others: it comes back as `unreadable`. */
    fun read(
        text: String,
        data: LedgerData,
        today: String,
        remembered: Map<String, String>,
        receivedAt: ReceivedAt? = null,
        sender: SmsSender? = null,
    ): SmsItem = try {
        build(text, data, today, remembered, receivedAt, sender)
    } catch (_: Exception) {
        val date = receivedAt?.date?.takeIf(Dates::isValid) ?: today
        SmsItem(
            text = text.trim(),
            parsed = ParsedSms(
                text = text, direction = null, channel = Channel.UNKNOWN, amount = null, currency = null, fee = null, balance = null, balanceCurrency = null, limit = null,
                provider = null, otherProvider = null, accountDigits = null, counterpartyDigits = null, isCard = false, date = null, time = null, counterparty = null,
                reference = null, description = "", categoryHints = emptyList(), ignored = null, confidence = Confidence.LOW,
            ),
            draft = SmsDraft(
                type = EntryType.EXPENSE, amount = null, accountId = null, toAccountId = null, categoryId = null, scope = ExpenseScope.PERSONAL, countAsExpense = false,
                date = date, time = receivedAt?.time?.takeIf(Dates::isTime), description = "", notes = text.trim().take(2000),
            ),
            fee = null,
            issues = listOf("Hisab couldn't read this one. Fill it in yourself, or skip it."),
            ownMatched = false,
            status = SmsStatus.REVIEW,
            receivedAt = receivedAt,
            sender = sender,
            unreadable = true,
        )
    }

    /** The account the message is about (money into it for a credit transfer, out of it otherwise). */
    fun ownAccountId(item: SmsItem): String? =
        if (item.draft.type == EntryType.TRANSFER && item.parsed.direction == Direction.CREDIT) item.draft.toAccountId else item.draft.accountId

    /**
     * The balance a message would set for its own account, or null when it
     * shouldn't: no balance in it, another currency, or a card (a card's
     * messages report limits and amounts due, not what the card holds).
     */
    fun reportedBalance(item: SmsItem, accounts: List<Account>, today: String): Pair<Account, Long>? {
        val balance = item.parsed.balance ?: return null
        val account = accounts.firstOrNull { it.id == ownAccountId(item) && !it.deleted } ?: return null
        if (account.type == AccountType.CARD || item.draft.date > today) return null
        if (item.parsed.balanceCurrency != null && item.parsed.balanceCurrency != account.currency) return null
        return account to balance
    }

    /** A message that only reports a balance ("Your balance is Tk 8,000"). */
    fun isBalanceOnly(item: SmsItem) = item.parsed.ignored == IgnoreReason.NO_AMOUNT && item.parsed.balance != null

    /** Added earlier, but the balance it reports isn't recorded yet (and can be). */
    fun needsBalanceSaved(item: SmsItem, accounts: List<Account>, today: String): Boolean {
        val waiting = item.status == SmsStatus.EXISTS || (item.status == SmsStatus.IGNORED && isBalanceOnly(item))
        return waiting && item.includeBalance && !item.balanceSaved && reportedBalance(item, accounts, today) != null
    }

    /** How the entry changes the balance of the message's own account (its fee included), or null while it is incomplete. */
    fun ownEffect(item: SmsItem): Pair<String, Long>? {
        val draft = item.draft
        val amount = draft.amount?.takeIf { it > 0 } ?: return null
        val account = ownAccountId(item) ?: return null
        val incoming = draft.type == EntryType.INCOME || (draft.type == EntryType.TRANSFER && item.parsed.direction == Direction.CREDIT)
        val received = if (draft.type == EntryType.TRANSFER && incoming) draft.toAmount ?: amount else amount
        val fee = item.fee?.amount?.takeIf { item.includeFee } ?: 0
        return account to (if (incoming) received else -amount) - fee
    }

    /** A message's balance against the one Hisab would show. */
    data class BalanceCheck(
        val account: Account,
        /** What Hisab shows once every message waiting for this account is added. */
        val expected: Long,
        val reported: Long,
        /** Some messages for this account are still waiting to be added. */
        val afterPending: Boolean,
    ) {
        val matches: Boolean get() = expected == reported
    }

    /**
     * For the newest message of each account that reports a balance: whether it
     * is what Hisab shows, counting everything still waiting here. Says that an
     * entry is missing before the message's balance replaces Hisab's. By message text.
     */
    fun balanceChecks(items: List<SmsItem>, accounts: List<AccountSummary>, today: String): Map<String, BalanceCheck> {
        class Tally(var latest: Pair<SmsItem, Long>? = null, var pending: Long = 0, var waiting: Boolean = false)

        fun stamp(item: SmsItem) = "${item.draft.date} ${item.draft.time ?: "00:00"}"
        val byId = accounts.associateBy { it.account.id }
        val plain = accounts.map { it.account }
        val tallies = LinkedHashMap<String, Tally>()
        for (item in items) {
            if (item.status == SmsStatus.IGNORED) continue
            val (accountId, change) = ownEffect(item) ?: continue
            val tally = tallies.getOrPut(accountId) { Tally() }
            // Something older than the account's latest known balance is already part of it.
            val counts = byId[accountId]?.let { !KnownBalance.reported(it.account, it.lastUpdate).includes(item.draft.date, item.draft.time, today) } ?: true
            if (item.status in WAITING && counts) {
                tally.pending += change
                tally.waiting = true
            }
            val reported = reportedBalance(item, plain, today) ?: continue
            if (reported.first.id == accountId && tally.latest.let { it == null || stamp(item) > stamp(it.first) }) tally.latest = item to reported.second
        }
        return buildMap {
            for ((accountId, tally) in tallies) {
                val (item, amount) = tally.latest ?: continue
                val summary = byId[accountId] ?: continue
                put(item.text, BalanceCheck(summary.account, summary.balance + tally.pending, amount, tally.waiting))
            }
        }
    }

    private val WAITING = setOf(SmsStatus.READY, SmsStatus.REVIEW, SmsStatus.DUPLICATE, SmsStatus.ERROR)

    /** Older than the latest balance Hisab knows for its account: its own balance only fills in history. */
    fun olderThanKnown(item: SmsItem, account: AccountSummary, today: String): Boolean =
        KnownBalance.reported(account.account, account.lastUpdate).includes(item.draft.date, item.draft.time, today)

    /** An account that messages waiting here are about and Hisab doesn't have yet. */
    data class FoundAccount(val suggestion: AccountSuggestion, val messages: Int, val latestBalance: Long?)

    /**
     * The accounts the waiting messages are about, most messages first. Each
     * starts with what it held before its oldest message, so everything after
     * that follows from the messages.
     */
    fun accountsFound(items: List<SmsItem>, baseCurrency: String): List<FoundAccount> {
        fun stamp(item: SmsItem) = "${item.draft.date} ${item.draft.time ?: "24:00"}"
        return items.filter { missingAccount(it) == Missing.OWN && (it.parsed.provider != null || it.parsed.accountDigits != null) }
            .groupBy { suggestAccount(it, baseCurrency)?.name.orEmpty() }
            .filterKeys { it.isNotBlank() }
            .map { (_, messages) ->
                val inOrder = messages.sortedBy(::stamp)
                val withBalance = inOrder.filter { it.parsed.balance != null && (it.parsed.balanceCurrency == null || it.parsed.balanceCurrency == baseCurrency) }
                val first = suggestAccount(withBalance.firstOrNull() ?: inOrder.first(), baseCurrency)!!
                FoundAccount(first, messages.size, withBalance.lastOrNull()?.parsed?.balance?.takeIf { first.type != AccountType.CARD })
            }
            .sortedWith(compareByDescending<FoundAccount> { it.messages }.thenBy { it.suggestion.name })
    }

    enum class Missing { OWN, CASH }

    /** Waiting to be added, but its own account (or a withdrawal's Cash account) doesn't exist yet. */
    fun missingAccount(item: SmsItem): Missing? {
        if (item.status !in setOf(SmsStatus.READY, SmsStatus.REVIEW, SmsStatus.ERROR)) return null
        if (ownAccountId(item).isNullOrEmpty()) return Missing.OWN
        val counterpart = if (item.parsed.direction == Direction.CREDIT) item.draft.accountId else item.draft.toAccountId
        val viaCash = item.parsed.channel in setOf(Channel.ATM, Channel.CASH_OUT, Channel.CASH_IN)
        return if (item.draft.type == EntryType.TRANSFER && counterpart.isNullOrEmpty() && viaCash) Missing.CASH else null
    }

    /** An account to make for a message that has nowhere to go. */
    data class AccountSuggestion(val name: String, val type: AccountType, val openingBalance: Long, val openingDate: String)

    fun suggestAccount(item: SmsItem, baseCurrency: String): AccountSuggestion? {
        val missing = missingAccount(item) ?: return null
        val parsed = item.parsed
        val draft = item.draft
        if (missing == Missing.CASH) return AccountSuggestion("Cash", AccountType.CASH, 0, draft.date)
        val digits = parsed.accountDigits?.let { " $it" } ?: ""
        val type = if (parsed.isCard) AccountType.CARD else parsed.provider?.kind ?: if (parsed.accountDigits != null) AccountType.BANK else AccountType.OTHER
        val name = when (type) {
            AccountType.CARD -> "${parsed.provider?.name ?: ""} Card$digits".trim()
            AccountType.BANK -> "${parsed.provider?.name ?: "Bank"}$digits"
            else -> parsed.provider?.name ?: ""
        }
        // What it held before this message's transaction, so the balance the message reports then holds.
        var opening = 0L
        val balance = parsed.balance
        if (type != AccountType.CARD && balance != null && (parsed.balanceCurrency == null || parsed.balanceCurrency == baseCurrency)) {
            val incoming = draft.type == EntryType.INCOME || (draft.type == EntryType.TRANSFER && parsed.direction == Direction.CREDIT)
            val amount = draft.amount
            val received = if (incoming && draft.type == EntryType.TRANSFER && draft.toAmount != null) draft.toAmount else amount
            var delta = if (amount == null) 0L else if (incoming) received ?: 0L else -amount
            if (!incoming && item.includeFee && item.fee?.amount != null) delta -= item.fee.amount
            opening = balance - delta
        }
        return AccountSuggestion(name.take(60), type, opening, draft.date)
    }

    // ---- Adding --------------------------------------------------------------

    /** So long before or after its date, a payment planned for a day may still be the one a message tells of. */
    private const val PLANNED_DAYS = 7

    /**
     * A recorded movement of the same amount, the same way, on the same
     * account within a day — e.g. the spending was typed in by hand already,
     * or a transfer was added from the other bank's message. Not the one
     * another message told of, when it can't be the same as this `item`'s.
     * With `planned`, a recurring entry (or one recorded ahead) that no
     * message has told of yet counts within a week: a bank takes an instalment
     * due on a Friday after the weekend, and pays a salary before it.
     */
    fun findSimilar(data: LedgerData, row: Transaction, item: SmsItem? = null, planned: Boolean = true): SimilarTransaction? {
        val live = data.live()
        val accounts = live.accounts.associateBy { it.id }
        val movements = buildList {
            add(row.accountId to if (row.type == EntryType.INCOME) row.amount else -row.amount)
            if (row.type == EntryType.TRANSFER && row.toAccountId != null) add(row.toAccountId to (row.toAmount ?: row.amount))
        }
        data class Leg(val t: Transaction, val accountId: String, val amount: Long)
        val legs = live.transactions.filter { it.type != EntryType.ADJUSTMENT && it.id != row.id && it.accountId in accounts }.flatMap { t ->
            val outgoing = t.type == EntryType.EXPENSE || t.type == EntryType.TRANSFER
            buildList {
                add(Leg(t, t.accountId, if (outgoing) -t.amount else t.amount))
                if (t.type == EntryType.TRANSFER && t.toAccountId != null && t.toAccountId in accounts) add(Leg(t, t.toAccountId, t.toAmount ?: t.amount))
            }
        }
        fun near(t: Transaction): Boolean {
            val ahead = planned && t.smsKey == null && (t.recurringId != null || t.loggedTime == Ledger.START_OF_DAY)
            return kotlin.math.abs(Dates.daysBetween(row.date, t.date)) <= if (ahead) PLANNED_DAYS else 1
        }
        for ((accountId, amount) in movements) {
            val match = legs
                .filter { it.accountId == accountId && it.amount == amount && near(it.t) }
                .sortedWith(compareBy<Leg> { kotlin.math.abs(Dates.daysBetween(row.date, it.t.date)) }.thenByDescending { it.t.createdAt })
                .firstOrNull { item == null || !isAnother(it.t, item) }
            if (match != null) {
                return SimilarTransaction(match.t.id, match.t.description, match.t.date, match.t.amount, accounts[match.t.accountId]?.name ?: "")
            }
        }
        return null
    }

    /**
     * Two messages about one account, the same way and amount, but with other
     * transaction numbers or another balance after it: the second recharge of
     * Tk 50 that day, not the first one again. A bank that tells of one
     * payment twice (the card's message and the account's) states the same
     * balance in both, or none. And what went from one account to Cash isn't
     * what went there from another.
     */
    private fun isAnother(recorded: Transaction, item: SmsItem): Boolean {
        val text = recorded.notes?.takeIf { recorded.smsKey == key(it, "0") } ?: return false
        val draft = item.draft
        if (recorded.type == EntryType.TRANSFER && draft.type == EntryType.TRANSFER && item.doubts.isEmpty() && draft.accountId != null && draft.toAccountId != null) {
            if (recorded.accountId != draft.accountId || recorded.toAccountId != draft.toAccountId) return true
        }
        val first = runCatching { SmsCheck.read(text, recorded.date) }.getOrNull() ?: return false
        val now = item.parsed
        if (first.direction == null || first.direction != now.direction) return false
        val account = if (recorded.type == EntryType.TRANSFER && first.direction == Direction.CREDIT) recorded.toAccountId else recorded.accountId
        if (account != ownAccountId(item)) return false
        // A bank's own numbers can differ for one payment: its approval code, then its transaction.
        val numbered = first.reference != null && now.reference != null && first.reference != now.reference && now.provider?.kind == AccountType.MOBILE_WALLET
        return numbered || (first.balance != null && now.balance != null && first.balance != now.balance)
    }

    /**
     * An SMS balance replaces the account's balance — nothing is added to it.
     * The newest message for an account (none sent later, and no balance
     * entered by hand for a later moment) sets the balance as of now:
     * everything already recorded is taken as included, so the account shows
     * exactly what the bank or wallet said. An older message is kept as
     * history at its own moment.
     */
    private fun smsCheckpoint(
        data: LedgerData,
        key: String,
        accountId: String,
        amount: Long,
        messageDate: String,
        messageTime: String?,
        loggedTime: String?,
        clock: Clock,
        now: Long,
    ): Checkpoint {
        val at = messageTime ?: Ledger.END_OF_DAY
        val live = data.live()
        // The opening balance is a known balance too: a message from before it is history.
        val beforeOpening = live.accounts.any { it.id == accountId && it.openingDate > messageDate }
        val newer = beforeOpening || live.checkpoints.any { c ->
            c.accountId == accountId && when (c.source) {
                CheckpointSource.SMS -> {
                    val date = c.messageDate ?: c.date
                    date > messageDate || (date == messageDate && (c.messageTime ?: Ledger.END_OF_DAY) > at)
                }
                CheckpointSource.MANUAL -> c.date > messageDate || (c.date == messageDate && (c.time ?: c.loggedTime ?: Ledger.END_OF_DAY) > at)
            }
        }
        val current = !newer && messageDate <= clock.today
        // It holds from now — or from its own time, if the message is stamped
        // later than now (clocks differ by a minute or two), so it still
        // follows its own transaction.
        val read = clock.after(live.checkpoints.filter { it.accountId == accountId })
        val ahead = messageTime != null && messageDate == read.today && read.time != null && messageTime > read.time.take(5)
        val base = Checkpoint(
            id = Ids.stable(key),
            accountId = accountId,
            date = messageDate,
            time = messageTime,
            loggedTime = if (messageTime != null) null else loggedTime,
            balance = amount,
            source = CheckpointSource.SMS,
            smsKey = key,
            messageDate = messageDate,
            messageTime = messageTime,
            createdAt = now,
        )
        return if (current && !ahead) base.copy(date = read.today, time = null, loggedTime = read.time) else base
    }

    /** The balance a message reports, for the account it belongs to, once per message. */
    private fun reportedCheckpoint(
        data: LedgerData,
        text: String,
        balance: Pair<String, Long>?,
        row: Transaction,
        clock: Clock,
        now: Long,
    ): Pair<Boolean, Checkpoint?> {
        if (balance == null || (balance.first != row.accountId && balance.first != row.toAccountId)) return false to null
        val key = key(text, "b")
        if (data.live().checkpoints.any { it.smsKey == key }) return true to null
        return true to smsCheckpoint(data, key, balance.first, balance.second, row.date, row.time, row.loggedTime, clock, now)
    }

    /** A balance the person left out is noted as a deleted one: read again, the message doesn't set it after all. */
    private fun leftOut(data: LedgerData, item: SmsItem, row: Transaction, now: Long): Checkpoint? {
        val key = key(item.text, "b")
        if (item.includeBalance || item.parsed.balance == null || data.live().checkpoints.any { it.smsKey == key }) return null
        return Checkpoint(Ids.stable(key), row.accountId, row.date, balance = item.parsed.balance, source = CheckpointSource.SMS, smsKey = key, createdAt = now, deleted = true)
    }

    /**
     * Add a message's transaction, its fee and the balance it reports, all or
     * nothing. `balance` is the account and amount to set (see
     * `reportedBalance`), `sameAs` a recorded transaction the person says this
     * message is, and `allowDuplicate` adds it even when something similar is
     * recorded.
     */
    fun add(
        data: LedgerData,
        item: SmsItem,
        clock: Clock,
        allowDuplicate: Boolean = false,
        sameAs: String? = null,
        now: Long = System.currentTimeMillis(),
    ): SmsResult {
        val live = data.live()
        val mainKey = key(item.text, "0")
        val feeKey = key(item.text, "1")
        val balance = if (item.includeBalance) reportedBalance(item, live.accounts, clock.today)?.let { it.first.id to it.second } else null

        val fromThisMessage = live.transactions.filter { it.smsKey == mainKey || it.smsKey == feeKey }.sortedBy { it.smsKey }
        if (fromThisMessage.isNotEmpty()) {
            // Added before — perhaps without its balance: record that now.
            val main = fromThisMessage.firstOrNull { it.smsKey == mainKey }
            val (saved, checkpoint) = main?.let { reportedCheckpoint(live, item.text, balance, it, clock, now) } ?: (false to null)
            return SmsResult(SmsStatus.EXISTS, fromThisMessage.map { it.id }, saved, records = listOfNotNull(checkpoint))
        }
        return try {
            if (sameAs != null) return linkToRecorded(live, item, sameAs, mainKey, feeKey, balance, clock, now)

            val row = Edits.resolve(live, item.draft.toInput(), clock, Ids.stable(mainKey), now).copy(smsKey = mainKey)
            if (!allowDuplicate) {
                // Not added (nor its balance recorded) until the person says
                // whether it's the same transaction or another one.
                findSimilar(live, row, item)?.let { return SmsResult(SmsStatus.DUPLICATE, similar = it) }
            }
            val created = mutableListOf<Synced>(row)
            val fee = item.fee?.takeIf { item.includeFee && it.amount != null }
            if (fee != null) {
                // The fee comes out of the message's own account, on the same date, whatever was edited above.
                val input = fee.copy(accountId = ownAccountId(item), date = item.draft.date, time = item.draft.time).toInput()
                if (input.type != EntryType.EXPENSE) throw EditError("A fee is spending.", "fee")
                val feeRow = try {
                    Edits.resolve(live.withRecords(created), input, clock, Ids.stable(feeKey), now).copy(smsKey = feeKey)
                } catch (error: EditError) {
                    throw EditError(error.message ?: "Check the fee.", "fee.${error.field ?: "amount"}")
                }
                created += feeRow
            }
            val (saved, checkpoint) = reportedCheckpoint(live.withRecords(created), item.text, balance, row, clock, now)
            SmsResult(SmsStatus.ADDED, created.map { it.id }, saved, records = created + listOfNotNull(checkpoint ?: leftOut(live, item, row, now)))
        } catch (error: EditError) {
            SmsResult(SmsStatus.ERROR, error = error.message, errorField = error.field)
        }
    }

    /**
     * Money moved between two of the person's own accounts, and both sides
     * sent a message: the first was recorded as spending or income, and this
     * one says where the money went. Linked, the two are one transfer.
     */
    fun joins(data: LedgerData, item: SmsItem, targetId: String): Boolean =
        data.live().transactions.firstOrNull { it.id == targetId }?.let { joins(item.draft, it) } ?: false

    private fun joins(draft: SmsDraft, target: Transaction): Boolean =
        draft.type == EntryType.TRANSFER && draft.accountId != null && draft.toAccountId != null && draft.accountId != draft.toAccountId &&
            ((target.type == EntryType.EXPENSE && target.accountId == draft.accountId) || (target.type == EntryType.INCOME && target.accountId == draft.toAccountId))

    /**
     * The person confirmed a flagged message is a transaction already
     * recorded (e.g. typed in by hand). The message becomes its record: the
     * transaction takes the message's date and time — the bank's clock beats
     * a guess — so the balance the message reports lands right after it, and
     * the same message read again finds it. One that came from the other
     * side's message keeps that one's moment, which its balance goes by.
     */
    private fun linkToRecorded(
        live: LedgerData,
        item: SmsItem,
        targetId: String,
        mainKey: String,
        feeKey: String,
        balance: Pair<String, Long>?,
        clock: Clock,
        now: Long,
    ): SmsResult {
        val found = live.transactions.firstOrNull { it.id == targetId && it.type != EntryType.ADJUSTMENT }
            ?: throw EditError("That transaction no longer exists.")
        val target = if (!joins(item.draft, found)) {
            found
        } else {
            Edits.resolve(live, item.draft.copy(date = found.date, time = found.time, notes = found.notes.orEmpty()).toInput(), clock, found.id, found.createdAt)
                .copy(loggedTime = found.loggedTime, smsKey = found.smsKey, recurringId = found.recurringId, occurrenceDate = found.occurrenceDate)
        }
        val byMessage = target.smsKey?.startsWith("sms:") == true
        val date = if (byMessage) target.date else item.draft.date
        val time = if (byMessage) target.time else item.draft.time ?: target.time
        val unmoved = target.date == date && target.time == time
        val linked = target.copy(
            date = date,
            time = time,
            loggedTime = if (time != null) null else if (unmoved) target.loggedTime else Ledger.loggedTimeFor(date, null, clock),
            // Keep a key another message already gave it (the other side of a transfer).
            smsKey = if (byMessage) target.smsKey else mainKey,
        )
        // What moving the money cost belongs to it, unless it is recorded already. The Tk 5 of another message is that one's.
        val byHand = live.copy(transactions = live.transactions.filterNot { it.smsKey?.endsWith(":1") == true })
        val fee = item.fee?.takeIf { item.includeFee && it.amount != null }
            ?.let { it.copy(accountId = ownAccountId(item), date = date, time = time).toInput() }
            ?.let { Edits.resolve(live, it, clock, Ids.stable(feeKey), now).copy(smsKey = feeKey) }
            ?.takeIf { findSimilar(byHand, it, planned = false) == null }
        val records = listOfNotNull<Synced>(linked, fee)
        // An entry has the key of one message. The second one is noted as an entry of its own that is deleted:
        // read again after the person has deleted or changed the real one, it doesn't add it anew.
        val second = if (byMessage) linked.copy(id = Ids.stable(mainKey), smsKey = mainKey, deleted = true) else null
        val (saved, checkpoint) = reportedCheckpoint(live.withRecords(records), item.text, balance, linked, clock, now)
        return SmsResult(SmsStatus.EXISTS, records.map { it.id }, saved, records = records + listOfNotNull(second, checkpoint ?: leftOut(live, item, linked, now)))
    }

    /**
     * Is a recorded entry the very one this message tells of, from the other
     * side? The bank's message made it; now the wallet says the same: the
     * same accounts, the same amount, within the hour. One of the two may
     * only know the other's bank ("credited to your A/C ***4567 from bKash"),
     * and be recorded as income until bKash says that it was the person's own.
     */
    private fun isOtherSide(live: LedgerData, target: Transaction, draft: SmsDraft, parsed: ParsedSms): Boolean {
        if (target.smsKey?.startsWith("sms:") != true || target.date != draft.date || parsed.direction == null) return false
        val same = target.type == EntryType.TRANSFER && draft.type == EntryType.TRANSFER && target.accountId == draft.accountId && target.toAccountId == draft.toAccountId && target.amount == draft.amount
        val completes = joins(draft, target) && target.amount == if (target.type == EntryType.INCOME) draft.toAmount ?: draft.amount else draft.amount
        val completed = target.type == EntryType.TRANSFER && draft.type == EntryType.INCOME && target.toAccountId == draft.accountId && (target.toAmount ?: target.amount) == draft.amount
        if (!same && !completes && !completed) return false
        fun minutes(time: String?) = time?.let { it.take(2).toInt() * 60 + it.substring(3, 5).toInt() }
        val apart = (minutes(target.time) ?: return false) - (minutes(draft.time) ?: return false)
        if (kotlin.math.abs(apart) > 60) return false

        val accounts = live.accounts.associateBy { it.id }
        val alone = runCatching { SmsCheck.read(target.notes.orEmpty(), target.date) }.getOrNull() ?: return false
        val first = accounts[if (target.type == EntryType.TRANSFER && alone.direction == Direction.CREDIT) target.toAccountId else target.accountId]?.let { asSent(alone, it, target.date) } ?: alone
        if (first.direction == null || first.direction == parsed.direction) return false
        fun names(bank: Provider?, by: Provider?, account: Account?) = bank != null && ((by != null && SmsCheck.related(bank, by)) || (account != null && SmsSuggest.nameMatches(account, bank)))
        if (completes && !names(first.otherProvider, parsed.provider, null)) return false
        if (completed && !names(parsed.otherProvider, first.provider, accounts[target.accountId])) return false
        return !isTold(live, target, if (draft.type == EntryType.TRANSFER && parsed.direction == Direction.CREDIT) draft.toAccountId else draft.accountId)
    }

    /** Has the other side told of a recorded transfer before? The balance its message reported is kept at the transfer's own moment, and made no entry. */
    private fun isTold(live: LedgerData, target: Transaction, accountId: String?): Boolean = live.checkpoints.any { known ->
        known.accountId == accountId && known.messageDate == target.date && known.messageTime == target.time && known.smsKey?.endsWith(":b") == true &&
            live.transactions.none { it.smsKey == known.smsKey.dropLast(1) + "0" }
    }

    /**
     * Record the balance a message reports without adding anything: a message
     * added earlier, or one that only reports a balance, dated `reportedAt`.
     * So does one whose transaction was deleted or is on another account now.
     * Returns whether it is saved, and what to save.
     */
    fun saveBalance(
        data: LedgerData,
        text: String,
        accountId: String,
        amount: Long,
        reportedAt: ReceivedAt?,
        clock: Clock,
        now: Long = System.currentTimeMillis(),
    ): Pair<Boolean, List<Synced>> {
        val live = data.live()
        val main = live.transactions.firstOrNull { it.smsKey == key(text, "0") && (it.accountId == accountId || it.toAccountId == accountId) }
        if (main != null) {
            val (saved, checkpoint) = reportedCheckpoint(live, text, accountId to amount, main, clock, now)
            return saved to listOfNotNull(checkpoint)
        }
        if (reportedAt == null) return false to emptyList()
        val key = key(text, "b")
        if (live.checkpoints.any { it.smsKey == key }) return true to emptyList()
        val account = live.accounts.firstOrNull { it.id == accountId } ?: throw EditError("That account no longer exists.")
        if (account.type == AccountType.CARD) throw EditError("A card's SMS reports a limit or amount due, not a balance.")
        if (reportedAt.date > clock.today) throw EditError("The message is dated in the future.")
        val loggedTime = Ledger.loggedTimeFor(reportedAt.date, reportedAt.time, clock)
        return true to listOf(smsCheckpoint(live, key, accountId, amount, reportedAt.date, reportedAt.time, loggedTime, clock, now))
    }

    // ---- Messages the phone receives by itself ---------------------------------

    /**
     * When the balance held that a message only reports: when it `came`, or on
     * the earlier day it names ("your balance as on 30-06-2026", sent weeks
     * later). What followed that day still counts then.
     */
    fun heldAt(reportedAt: ReceivedAt, came: Clock): Clock =
        if (reportedAt.date < came.today) Clock(reportedAt.date, reportedAt.time?.let { "$it:00" }) else came

    /**
     * A message the phone just received, read exactly as Import SMS reads a
     * pasted one: not a transaction → dropped; complete and certain → added
     * (with its fee and balance); anything else → kept for the person.
     * `clock` is the moment it came, also when it is read later: its balance
     * is what the account held then, and what followed still counts. A sender
     * Hisab doesn't know, writing about no account and no balance, is a shop
     * or an operator: the bank's own message tells of the same money.
     */
    fun receive(
        data: LedgerData,
        text: String,
        receivedAt: ReceivedAt,
        clock: Clock,
        remembered: Map<String, String> = rememberedAccounts(data, clock.today),
        now: Long = System.currentTimeMillis(),
        sender: SmsSender? = null,
    ): Received {
        val live = data.live()
        // Its entry was deleted: Hisab doesn't bring it back by itself (Import SMS still can).
        val mainKey = key(text, "0")
        if (data.transactions.any { it.deleted && it.smsKey == mainKey } && live.transactions.none { it.smsKey == mainKey }) return Received.Exists(emptyList(), deleted = true)
        val balanceKey = key(text, "b")
        val balanceDeleted = data.checkpoints.any { it.deleted && it.smsKey == balanceKey } && live.checkpoints.none { it.smsKey == balanceKey }
        // A phone's clock can run ahead; a message can't arrive after now.
        val now5 = clock.time?.take(5)
        val ahead = receivedAt.date > clock.today || (receivedAt.date == clock.today && now5 != null && (receivedAt.time ?: "") > now5)
        val item = build(text, live, clock.today, remembered, if (ahead) ReceivedAt(clock.today, now5) else receivedAt, sender)
        if (item.status != SmsStatus.EXISTS && sender != null && !SmsCheck.concerns(item.parsed, sender)) return Received.Ignored
        val settings = live.settings
        fun money(value: Long, currency: String?) =
            Money.format(value, currency ?: settings.baseCurrency, settings.numberFormat)

        if (isBalanceOnly(item)) {
            if (balanceDeleted) return Received.Exists(emptyList(), deleted = true)
            // "Your balance is Tk 8,000": nothing to add, but it is the account's balance — when the message says whose.
            val reported = if (item.ownMatched && item.doubts.isEmpty() && SmsCheck.statesBalance(item.parsed, sender)) reportedBalance(item, live.accounts, clock.today) else null
            if (reported == null) return Received.Review
            val reportedAt = ReceivedAt(item.draft.date, item.draft.time)
            val held = heldAt(reportedAt, clock)
            val (saved, records) = try {
                saveBalance(live, text, reported.first.id, reported.second, reportedAt, held, now)
            } catch (_: EditError) {
                false to emptyList()
            }
            if (!saved) return Received.Review
            val day = if (held.today < clock.today) " ${Words.within(held.today, clock.today)}" else ""
            return Received.Balance("Balance ${money(reported.second, reported.first.currency)}$day", reported.first.name, records)
        }
        if (item.parsed.ignored != null) return Received.Ignored

        if (item.status == SmsStatus.EXISTS) {
            val reported = if (!balanceDeleted && needsBalanceSaved(item, live.accounts, clock.today)) reportedBalance(item, live.accounts, clock.today) else null
            val records = reported?.let {
                runCatching { saveBalance(live, text, it.first.id, it.second, null, clock, now).second }.getOrDefault(emptyList())
            }.orEmpty()
            return Received.Exists(records)
        }
        if (item.status == SmsStatus.READY) {
            val result = add(live, item, clock, now = now)
            when (result.status) {
                SmsStatus.ADDED -> {
                    val own = live.accounts.firstOrNull { it.id == ownAccountId(item) }
                    val source = live.accounts.firstOrNull { it.id == item.draft.accountId } ?: own
                    val verb = when (item.draft.type) {
                        EntryType.INCOME -> "Received"
                        EntryType.TRANSFER -> "Moved"
                        else -> "Spent"
                    }
                    val title = listOf("$verb ${money(item.draft.amount ?: 0, source?.currency)}", item.draft.description).filter { it.isNotEmpty() }.joinToString(" · ")
                    val detail = listOfNotNull(
                        own?.name,
                        item.fee?.amount?.takeIf { item.includeFee }?.let { "fee ${money(it, own?.currency)}" },
                        item.parsed.balance?.takeIf { result.balanceSaved }?.let { "balance ${money(it, own?.currency)}" },
                    ).joinToString(" · ")
                    return Received.Added(title, detail, result.records, result.ids)
                }
                SmsStatus.EXISTS -> return Received.Exists(result.records)
                SmsStatus.DUPLICATE -> {
                    val same = live.transactions.firstOrNull { it.id == result.similar?.id && isOtherSide(live, it, item.draft, item.parsed) }?.id
                    if (same != null) return Received.Exists(add(live, item, clock, sameAs = same, now = now).records)
                }
                // The ledger's rules refuse it: the person decides.
                else -> {}
            }
        }
        return Received.Review
    }
}
