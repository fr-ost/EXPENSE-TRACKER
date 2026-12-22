package io.github.fr_ost.hisab.core.sms

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType

/**
 * Who sent a message the phone received. `trustedFor` is the bank or wallet
 * (Provider id, "?" when the message names none) the person has added a
 * message from this sender for.
 */
data class SmsSender(val name: String, val trustedFor: String? = null)

/**
 * What the phone asks of a message before adding it without a tap, on top of
 * what the reader (the website's) says, because nobody is looking: that it
 * comes from the bank or wallet it talks about, states something only a real
 * alert does, is about money that has moved, and belongs to the account it
 * would go to. Anything else waits on Import SMS, where its card says why.
 */
object SmsCheck {
    // ---- Senders -------------------------------------------------------------

    /** The short codes messages come from without a name. */
    private val SHORT_CODES = mapOf("16247" to "bkash", "16167" to "nagad", "16216" to "rocket", "16268" to "upay")

    /** Banks and their own wallets send under each other's names (Rocket's alerts come from "DBBL"). */
    private val FAMILIES = listOf(setOf("dbbl", "rocket"), setOf("ibbl", "cellfin", "mcash"), setOf("ucb", "upay"), setOf("onebank", "okwallet"), setOf("trust", "tap"))

    private val NOT_LETTERS = Regex("[^a-z0-9ঀ-৿]+")

    /** The same sender, however it is written ("BRAC-BANK", "BRAC Bank"). */
    fun senderKey(sender: String): String = sender.lowercase().replace(NOT_LETTERS, "")

    /** The bank or wallet a sender's name stands for, if Hisab knows it. */
    fun providerOf(sender: String): Provider? {
        val key = senderKey(sender)
        SHORT_CODES[key]?.let { return Providers.byId(it) }
        val spaced = sender.lowercase().replace(NOT_LETTERS, " ").trim()
        return Providers.ALL.firstOrNull { it.pattern.containsMatchIn(spaced) }
            ?: Providers.ALL.firstOrNull { provider -> provider.aliases.any { alias -> senderKey(alias).let { it.length >= 3 && key.startsWith(it) } } }
    }

    fun related(one: Provider, other: Provider): Boolean = one.id == other.id || FAMILIES.any { one.id in it && other.id in it }

    /** The message comes from the bank or wallet it is about, or from a sender the person has already added it from. */
    fun isKnown(sender: SmsSender, provider: Provider?): Boolean {
        if (sender.trustedFor != null && (provider == null || sender.trustedFor == provider.id)) return true
        val from = providerOf(sender.name) ?: return false
        return provider == null || related(from, provider)
    }

    const val NO_PROVIDER = "?"

    // ---- Reading ---------------------------------------------------------------

    private val SENTENCE_END = Regex("""(?<=[.!?।])\s+|\n""")

    /** Sentences banks add to every alert, about safety and service: they say nothing about the transaction. */
    private val FOOTER = Regex(
        """(?i)\b(?:never|not|don['’]?t)\s+(?:to\s+)?(?:share|disclose|reveal|give|tell)\b""" +
            """|\b(?:unable\s+to|could\s*n[o'’]t|can\s*n[o'’]t|can['’]t|did\s*n[o'’]t|do\s*n[o'’]t|don['’]t|didn['’]t|not)\s+(?:be\s+)?(?:recogni[sz]ed?|made?|done|do|perform|initiated?|authori[sz]ed?|request)\b""" +
            """|\bif\s+(?:this\s+(?:was|is)\s+)?not\s+(?:you|by\s+you|done\s+by\s+you)\b""" +
            """|\bfor\s+(?:any\s+|more\s+|further\s+)?(?:quer(?:y|ies)|details?|statements?|assistance|help|info(?:rmation)?|support|complaints?)\b""" +
            """|\b(?:call|dial|contact)\s*(?:us\b|:?\s*\+?\d{3,}|\*\d)|\b(?:visit|click|download)\b""",
    )

    /** The message without its footers. */
    fun body(text: String): String = text.split(SENTENCE_END).filterNot { FOOTER.containsMatchIn(it) }.joinToString("\n")

    /** "Minimum balance of BDT 5,000", "keep balance Tk 500": what an account should hold, not what it does. */
    private val WANTED_BALANCE = Regex(
        """(?i)\b(?:min(?:imum)?|average|avg|required|sufficient|maintain(?:ing|ed)?|keep(?:ing)?|below|under)\b(?:[^.\n\d]|\.(?!\s)){0,30}\bbal(?:ance)?\b(?:[^.\n\d]|\.(?!\s)){0,20}\d[\d,]*(?:\.\d{1,2})?""",
    )

    private const val MOVED = "(?:debited|credited|deducted|charged|collected|paid|withdrawn|transferred|processed)"
    private val CALLED_OFF = Regex("""(?i)\b(?:has|have|had|is|was|are|were)\s+(?:been\s+)?(?:cancell?ed|expired|pending|on\s+hold|(?:being|under|in)\s+process(?:ed|ing)?|not\s+(?:been\s+)?processed)\b""")
    private val GIVEN_BACK = Regex("""(?i)\brefund|\brevers|\bcredited\b|\breturned\b""")
    private val PLANNED = Regex("""(?i)\b(?:scheduled|(?:to|will|shall|would)\s+be\s+(?:auto\s*-?\s*)?$MOVED|tomorrow)\b""")
    private val HAPPENED = Regex("""(?i)\b(?:has|have)\s+been\s+$MOVED\b""")
    private val OFFER = Regex(
        """(?i)\b(?:up\s*to|free\s+of\s+(?:charge|cost)|per\s+(?:day|month)|offer|discount|campaign|avail|enjoy|promo|coupon|voucher|win|lucky|bonus|hurry|register|subscribe|valid(?:ity)?|cash\s*-?\s*back\s+(?:on|at|for))\b|\d\s*%|\*\d{2,}|https?://|www\.|bit\.ly""",
    )

    private const val DAY = """(?:\d{1,2}(?:st|nd|rd|th)?[\s/.\-]+(?:\d{1,2}|[a-z]{3,9})(?:[\s/.,\-]+\d{2,4})?|[a-z]{3,9}\s+\d{1,2}(?:st|nd|rd|th)?(?:[\s,]+\d{4})?)"""

    /** "Till 31 Dec", "1 to 15 January", "due on 28/12/2026": how long something runs, not when it happened. */
    private val RUNS = Regex(
        """(?i)\b(?:till|until|up\s*to|before|by|ends?(?:\s+on)?|expir(?:es?|y)(?:\s+on)?|last\s+da(?:te|y)(?:\s+is)?|due(?:\s+(?:date|on|by))?|valid\s+(?:on|to|for))\s*:?\s*$DAY""" +
            """|(?:$DAY|\b\d{1,2})\s*(?:to|till|until|and|-|–)\s*$DAY""",
    )

    /** Does it state anything only a real alert does: a transaction number, the day it happened, a balance or an account? */
    private fun hasEvidence(parsed: ParsedSms, plain: String, today: String) =
        parsed.reference != null || parsed.balance != null || parsed.accountDigits != null || SmsParser.statesDate(plain.replace(RUNS, " "), today)

    /**
     * A message read for the phone: the website's reader, told who sent it,
     * and not misled by what surrounds the transaction (a safety footer that
     * mentions a code, a minimum balance, an offer, a payment called off).
     */
    fun read(text: String, today: String, receivedAt: ReceivedAt? = null, sender: SmsSender? = null): ParsedSms {
        val from = sender?.let { providerOf(it.name) }
        fun parse(value: String) = SmsParser.parse(value, today, receivedAt, from)

        var parsed = parse(text)
        val plain = SmsParser.normalize(text)
        if (parsed.ignored != null && parsed.ignored != IgnoreReason.NO_AMOUNT) {
            val again = parse(body(plain))
            if (again.ignored == null || (again.ignored == IgnoreReason.NO_AMOUNT && again.balance != null)) {
                parsed = again.copy(text = parsed.text)
            } else if (parsed.ignored == IgnoreReason.REMINDER && parsed.reference != null && parsed.amount != null) {
                // "Loan Tk 5,000 disbursed … Due date 28/12 … TrxID": it did happen.
                parsed = parsed.copy(ignored = null, confidence = Confidence.MEDIUM)
            }
        }
        if (parsed.balance != null && WANTED_BALANCE.containsMatchIn(plain)) {
            val held = parse(plain.replace(WANTED_BALANCE, " "))
            parsed = parsed.copy(balance = held.balance, balanceCurrency = held.balanceCurrency)
        }
        if (parsed.ignored == null) {
            val body = body(plain)
            val reason = when {
                CALLED_OFF.containsMatchIn(body) && !GIVEN_BACK.containsMatchIn(body) -> IgnoreReason.FAILED
                PLANNED.containsMatchIn(body) && !HAPPENED.containsMatchIn(body) && parsed.reference == null -> IgnoreReason.REMINDER
                OFFER.containsMatchIn(body) && !hasEvidence(parsed, plain, today) -> IgnoreReason.PROMO
                else -> null
            }
            if (reason != null) parsed = parsed.copy(ignored = reason, confidence = Confidence.LOW)
        }
        return parsed
    }

    // ---- Doubts ------------------------------------------------------------------

    private val UNSURE = Regex("""(?i)\b(?:pending|processing|requested|request\s+(?:of|for|from|money)|scheduled|cancell?ed|expired|up\s*to|will\s+be|shall\s+be)\b""")

    /**
     * Why a message that reads as a complete transaction still isn't added
     * by itself, in the words its card shows. Empty: nothing speaks against it.
     * `matched`: its account was found by what the message says, not only
     * taken over from the last entry with the same description (which may have
     * been paid from anywhere, in cash even).
     */
    fun doubts(parsed: ParsedSms, own: Account?, matched: Boolean, accounts: List<Account>, remembered: Map<String, String>, sender: SmsSender?, today: String): List<String> = buildList {
        if (sender != null && !isKnown(sender, parsed.provider)) add("Hisab hasn't added a message from “${sender.name}” before.")
        val body = body(SmsParser.normalize(parsed.text))
        if (UNSURE.containsMatchIn(body) && !GIVEN_BACK.containsMatchIn(body)) add("Check that this has really happened.")
        if (!hasEvidence(parsed, SmsParser.normalize(parsed.text), today)) add("It states no transaction number, date or balance.")
        if (own == null) return@buildList
        val digits = parsed.accountDigits
        if (digits != null) {
            // Filed there before, or the account carries the same digits: that settles it.
            val settled = SmsSuggest.digitsMatch(own, digits) || SmsSuggest.rememberKey(parsed)?.let { remembered[it] } == own.id
            val namesAnother = own.name.split(Regex("\\D+")).any { it.length >= 3 }
            // The messages recorded on it so far were about another number.
            val knownByAnother = remembered.any { (key, id) -> id == own.id && key.substringAfter(':').let { it.isNotEmpty() && !it.endsWith(digits) && !digits.endsWith(it) } }
            if (!settled && (!matched || namesAnother || knownByAnother || parsed.isCard != (own.type == AccountType.CARD))) add("It is about ${if (parsed.isCard) "a card" else "an account"} ending $digits. Is that ${own.name}?")
            return@buildList
        }
        val same = parsed.provider?.let { provider -> accounts.count { it.isActive && !it.deleted && SmsSuggest.nameMatches(it, provider) } } ?: 0
        if (same > 1) add("You have $same ${parsed.provider?.name} accounts. Is it ${own.name}?") else if (!matched) add("It doesn't say which account it is about. Is it ${own.name}?")
    }

    /** A plain statement of what the account holds ("Your balance is Tk 8,000"). */
    private val STATED_BALANCE = Regex("""(?i)\b(?:your|ur|current|available|avl|avail|a/c|account|acct|main|closing|ledger)\b[^\n]{0,60}\bbal(?:ance)?\b|\bbal(?:ance)?\b\s*(?:is\b|:|=|-|(?:tk|bdt)\b|৳)|ব্যালেন্স""")

    /** May a message that only reports a balance set it without a tap? */
    fun statesBalance(parsed: ParsedSms, sender: SmsSender?): Boolean =
        STATED_BALANCE.containsMatchIn(SmsParser.normalize(parsed.text)) && (sender == null || isKnown(sender, parsed.provider))
}
