package io.github.fr_ost.hisab.core.sms

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.EntryType
import java.text.Normalizer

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

    /** Others that are called like a bank: BRAC University writes as "BRACU", Meghna Life Insurance as "MeghnaLife". */
    private val NAMESAKE = Regex("(?:brac|prime|premier|southeast|uttara)u|bracnet|.*(?:univ|university|life|insurance|group|hospital|foundation|school|college)")

    /** The bank or wallet a sender's name stands for, if Hisab knows it. */
    fun providerOf(sender: String): Provider? {
        val key = senderKey(sender)
        SHORT_CODES[key]?.let { return Providers.byId(it) }
        if (NAMESAKE.matches(key)) return null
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

    /** Phone companies (their own codes have three digits): the balance they talk about is airtime. */
    private val OPERATOR = Regex("(?:grameenphone|robi|airtel|banglalink|teletalk|skitto).*|(?:my)?(?:gp|bl)(?:info|offers?)?|\\d{3}")

    /**
     * Could it be about an account of the person's? A shop's receipt or a
     * phone company's isn't: the bank's own message tells of the same money.
     */
    fun concerns(parsed: ParsedSms, sender: SmsSender): Boolean =
        isKnown(sender, parsed.provider) || ((parsed.balance != null || parsed.accountDigits != null) && !OPERATOR.matches(senderKey(sender.name)))

    const val NO_PROVIDER = "?"

    // ---- Reading ---------------------------------------------------------------

    /** A pattern with Bangla in it, its letters taken apart the way `SmsParser.normalize` leaves them. */
    private fun bangla(pattern: String) = Regex(Normalizer.normalize(pattern, Normalizer.Form.NFKC))

    private const val CURRENCY = """(?:(?<![A-Za-z])(?:tk|bdt|taka|usd|inr|rs)(?![A-Za-z])\.?|৳|\$)"""
    private const val FIGURE = """\d[\d,]*(?:\.\d{1,2})?"""

    /** "***9876", "1234***789", "1101234567". */
    private const val ACCOUNT_NUMBER = """(?:[*x•]{2,}[\d*x•.-]*\d{3}|\d[\d*x•.-]{7,})"""

    /** "Minimum balance of BDT 5,000", "keep balance Tk 500": what an account should hold, not what it does. */
    private const val WANTED_BALANCE =
        """\b(?:min(?:imum)?|average|avg|required|sufficient|maintain(?:ing|ed)?|keep(?:ing)?|below|under)\b(?:[^.\n\d]|\.(?!\s)){0,30}\bbal(?:ance)?\b(?:[^.\n\d]|\.(?!\s)){0,20}$FIGURE"""

    /** "Loan balance BDT 4,50,000", "bonus balance", "previous balance": not what the account holds now. */
    private const val OTHER_BALANCE =
        """\b(?:loan|emi|outstanding|principal|due|previous|prev|opening|old|bonus|rewards?|points?|coupon|voucher|cash\s*-?\s*back|dps|fdr|scheme|statement|hold|blocked)\.?\s+(?:points?\s+)?bal(?:ance)?\b(?:[^.\n\d]|\.(?!\s)){0,20}$FIGURE"""

    /**
     * What the reader would stumble over, and what to read instead: balances
     * that aren't the account's, a tax that is in the fee already, the dots of
     * "Avl. Bal. BDT 500", and words it doesn't know: "deducted", "C/B" (what
     * the account holds now), "Dr." and "Cr.", "AC ***9876", a card's "payment
     * of BDT 500 received" and "charged to your card", a wallet's "deposit from
     * VISA Card" and "bKash to Bank", a bank's "at bKash Add Money", and the
     * Bangla names of what the wallets do.
     */
    private val WORDS = listOf(
        Regex("(?i)$WANTED_BALANCE") to " ",
        Regex("(?i)$OTHER_BALANCE") to " ",
        bangla("""(?:লোন|ঋণ|বোনাস|রিওয়ার্ড|পয়েন্ট|কুপন|আগের|পূর্বের|বকেয়া)(?:ের)?\s*ব্যালেন্স[^।\n\d]{0,20}$FIGURE""") to " ",
        Regex("""(?i)[(\[]?\s*\bincl(?:uding|usive|\.|)\s*(?:of\s+)?(?:\d+(?:\.\d+)?\s*%\s*)?vat\s*(?:of|:|@)?\s*$CURRENCY\s*$FIGURE\s*[)\]]?""") to " ",
        Regex("""(?i)(?<=\b(?:avl|avail|bal|cur|curr))\.(?=\s*(?:bal|[:=\d৳]|(?:tk|bdt)(?![a-z])))""") to "",
        Regex("""(?i)\bc\s?/\s?b\b\.?(?=\s*:?\s*$CURRENCY\s*\d)""") to "Balance",
        // "your AC ***9876", "Acc. No. 1101234567".
        Regex("""(?i)\bacc?\b\.?(?=\s?(?:no\.?|number)?\s?[:#-]?\s?$ACCOUNT_NUMBER)""") to "A/C",
        Regex("""(?i)\bdeducted\b|\b(?:cleared|hono(?:u)?red)\s+(?=(?:from|against)\s+(?:your\s+)?(?:a/c|acc))""") to "debited ",
        // "Balance of your A/C ***1234 as on 05-SEP-26 is Tk 5,000.00": the account's balance, and that is all it says.
        Regex(
            """(?i)\b((?:(?:available|avl\.?|avail\.?|current|closing|ledger)\s)?bal(?:ance)?)\s(?:of|in|for)\s""" +
                """((?:your\s|ur\s|the\s)?(?:a/c|acc(?:oun)?t)\.?\s?(?:no\.?|number)?\s?[:#-]?\s?$ACCOUNT_NUMBER)\s((?:as\s(?:of|on|at)\s[^\n]{3,24}?\s)?)(?=is\b|:)""",
        ) to "$2 $3$1 ",
        // "Purchase of BDT 1,250.00 from AARONG": from the shop, not from an account.
        Regex("""(?i)\b(purchase\sof\s[^\s\d]{1,4}\s?\d[\d,.]*\s)from\b(?!\s(?:your|ur|a/c|acc))""") to "$1at",
        // "from 01712345678.Ref rent": the number ends where the reference starts.
        Regex("""(?i)(?<=\d)\.(?=ref\b)""") to ". ",
        // Not the sign of a balance: "Bal BDT 5,000.00 CR".
        Regex("""(?i)(?<!\.\d\d)(?<!\.\d\d\s)\bdr\b\.?\s*(?:(?:by|with|for)\s+|:\s*)?(?=$CURRENCY\s*\d)""") to "debited by ",
        Regex("""(?i)(?<!\.\d\d)(?<!\.\d\d\s)\bcr\b\.?\s*(?:(?:by|with|for)\s+|:\s*)?(?=$CURRENCY\s*\d)""") to "credited by ",
        Regex("""(?i)(\binterest\b(?:[^.\n]|\.\d){0,60}?\bcharged)\b""") to "$1 and debited",
        Regex("""(?i)\bcharged\s+to\s+(?=(?:your|ur)\s+(?:\S+\s+){0,4}?card\b)""") to "charged on ",
        Regex("""(?i)\bcash\s+advance\b(?=\s+(?:of\s+)?$CURRENCY\s*\d)""") to "cash withdrawal",
        Regex("""(?i)\bpayment\s+of\s+(?=$CURRENCY\s*$FIGURE\s+(?:(?:has\s+been|is|was)\s+)?(?:received|credited)\b[^.\n]{0,60}\bcard\b)""") to "",
        Regex("""(?i)\bdeposit\b(?=(?:[^.\n]|\.\d){0,50}?\bfrom\s+(?:visa|master\s*card|amex|(?:debit\s+|credit\s+)?card)\b)""") to "Add Money",
        Regex("""(?i)\b(?:bkash|nagad|rocket|upay|wallet)\s+to\s+bank\b|\bbank\s+transfer\b(?=\s+(?:of\s+)?$CURRENCY\s*$FIGURE\s+to\b)""") to "Outgoing bank transfer",
        Regex("""(?i)\b(?:funds?|npsb|beftn|rtgs)\s+transfer\b(?=\s+(?:of\s+)?$CURRENCY\s*$FIGURE\s+to\s+(?!(?:your|ur|a/c|acc(?:oun)?t|card)\b))""") to "Outgoing transfer",
        Regex("""(?i)\bbank\s+transfer\b(?=\s+success\w*\.?\s[\s\S]{0,100}?\bto\s*:)""") to "Sent by bank transfer",
        // The wallet is who the bank paid: "at bKash Add Money", "for Add Money to bKash".
        Regex("""(?i)\b(at|for|to)\s+(bkash|nagad|rocket|upay)\b[\s-]*(?:(?:ltd|limited)\b\.?)?[\s-]*\badd[\s-]*money\b""") to "$1 $2",
        Regex("""(?i)\bfor\s+add[\s-]*money\s*(?:to\b|-|:)?\s*(?=(?:bkash|nagad|rocket|upay)\b)""") to "to ",
        Regex("""(?i)\bmoney\s+send\b""") to "Send Money",
        Regex("""(?i)\bauto\s*-?\s*pay\b(?=\s+of\s+$CURRENCY\s*\d)|\bdonation\b(?=\s+of\s+$CURRENCY\s*$FIGURE\s+to\b)""") to "Payment",
        Regex("""(?i)\binstal?lment\b(?=\s+(?:is\s+)?success)""") to "installment paid",
        bangla("""ক্যাশ[\s-]*আউট""") to " Cash Out ",
        bangla("""ক্যাশ[\s-]*ইন""") to " Cash In ",
        bangla("""ক্যাশ[\s-]*ব্যাক""") to " Cashback ",
        bangla("""সেন্ড[\s-]*মানি""") to " Send Money ",
        bangla("""(?:অ্যাড|এ্যাড|এড)[\s-]*মানি""") to " Add Money ",
        bangla("""(?:মোবাইল\s*)?রিচার্জ""") to " Mobile Recharge ",
        bangla("""পেমেন্ট""") to " Payment ",
        bangla("""(?:ফি|চার্জ)(?=\s*[:=-]?\s*(?:৳|টাকা)?\s*\d)""") to " Fee ",
    )

    /** The message as the phone reads it; what is kept and shown is always the original. */
    private fun plain(text: String): String = WORDS.fold(SmsParser.normalize(text)) { read, (found, word) -> read.replace(found, word) }

    // The dot of "Tk. 500", "XYZ Ltd. on" or "A/C No. 1234" ends no sentence.
    private val SENTENCE_END = Regex("""(?i)(?<=[.!?।])(?<!\b(?:tk|rs|no|nos|ltd|co|pvt|govt|dr|mr|mrs|md|st|approx|amt|ref|incl|avl|bal)\.)\s+|\n""")

    private fun sentences(plain: String): List<String> = plain.split(SENTENCE_END).filter { it.isNotBlank() }

    /** Sentences banks add to every alert, about safety and service: they say nothing about the transaction. */
    private val FOOTER = Regex(
        """(?i)\b(?:never|not|don['’]?t)\s+(?:to\s+)?(?:share|disclose|reveal|give|tell)\b""" +
            """|\b(?:never|no\s*(?:one|body)|(?:do|does|will|would)\s*(?:not|n['’]?t)|won['’]?t)\s+(?:\w+\s+){0,3}(?:asks?|calls?|requests?|wants?|seeks?)\b""" +
            """|\bkeep\b[^.!?\n]{0,40}\b(?:secret|confidential|safe|secure|private)\b|\b(?:beware|be\s+(?:careful|cautious|aware|alert)|stay\s+(?:safe|alert)|fraud(?:s|sters?|ulent)?|scam(?:s|mers?)?)\b""" +
            """|\b(?:unable\s+to|could\s*n[o'’]t|can\s*n[o'’]t|can['’]t|did\s*n[o'’]t|do\s*n[o'’]t|don['’]t|didn['’]t|not)\s+(?:be\s+)?(?:recogni[sz]ed?|made?|done|do|perform|initiated?|authori[sz]ed?|request)\b""" +
            """|\bif\s+(?:this\s+(?:was|is)\s+)?not\s+(?:you|by\s+you|done\s+by\s+you)\b""" +
            """|\bfor\s+(?:any\s+|more\s+|further\s+)?(?:quer(?:y|ies)|details?|statements?|assistance|help|info(?:rmation)?|support|complaints?)\b""" +
            """|\b(?:call|dial|contact)\s*(?:us\b|:?\s*\+?\d{3,}|\*\d)|\b(?:visit|click|download)\b""",
    )
    private val FOOTER_BANGLA = bangla("""কাউকে|কারো\s*সাথে|কারও\s*সাথে|শেয়ার\s*কর(?:বেন|ুন)?\s*না|গোপন|সতর্ক|প্রতার""")

    private fun isFooter(sentence: String) = (FOOTER.containsMatchIn(sentence) || FOOTER_BANGLA.containsMatchIn(sentence)) && !isDone(sentence)

    private const val MOVED = "(?:debited|credited|deducted|charged|collected|paid|withdrawn|transferred|processed)"

    /** It says that something has happened … */
    private val DONE = Regex(
        """(?i)\b(?:$MOVED|reali[sz]ed|recovered|adjusted|received|sent|spent|purchased|used|deposited|refunded|reversed|returned|disbursed|added|recharged|completed|cleared|remitted|encashed|earned|won|got|success(?:ful(?:ly)?)?)\b|\b[dc]r\b\.?\s*(?:(?:by|with|for)\s+|:\s*)?$CURRENCY""",
    )
    private val DONE_BANGLA = bangla("""সফল(?:ভাবে)?(?!\s*হয়\s*নি)|হয়েছে|পেয়েছেন|পাঠিয়েছেন|করেছেন|দিয়েছেন|নিয়েছেন|তুলেছেন|সম্পন্ন""")

    /** … and not only that it would: "if you paid", "will be credited", "get Tk 50 credited", "the last payment received". */
    private val NOT_YET = Regex("""(?i)\b(?:if|when|once|until|unless|will|shall|would|can|could|should|must|to\s+(?:be|get|have)|gets?|getting|earn|enjoy|win|ensure|make\s+sure|(?:last|previous)\s+(?:payment|transaction|bill)|not|never|yet)\b""")

    private fun isDone(sentence: String): Boolean =
        DONE_BANGLA.containsMatchIn(sentence) || DONE.find(sentence)?.let { !NOT_YET.containsMatchIn(sentence.substring(0, it.range.first)) } == true

    private val OFFER = Regex(
        """(?i)\b(?:up\s*to|free|per\s+(?:day|month|year|thousand)|offers?|discounts?|campaign|avail(?!\W*(?:bal|limit|lmt))|enjoy|promo|coupons?|vouchers?|win|lucky|bonus|hurry|register|subscribe|valid(?:ity)?|cash\s*-?\s*back\s+(?:on|at|for)""" +
            """|(?:get|earn|grab|save)\s+(?:\S+\s+){0,4}?(?:$CURRENCY\s*\d|cash\s*-?\s*back|back|off|points?)|gifts?|prizes?|rewards?|refer|redeem|eligible|pre\s*-?\s*approved|apply|flat|only\s+(?:tk|bdt)|at\s+only|now\s+at|(?:or|and)\s+(?:more|above)|min(?:imum)?\s+(?:purchase|spend(?:ing)?|transaction)""" +
            """|(?:easy|flexible)\s+(?:emis?|instal?lments?)|terms|t&c)\b|\d\s*%|\*\d{2,}[*\d]*#|https?://|www\.|bit\.ly""",
    )
    private val OFFER_BANGLA = bangla("""অফার|ছাড়|বোনাস|কুপন|উপহার|ফ্রি|শর্ত|জিত|পাচ্ছেন|পাবেন|করলেই|করুন|মাত্র|এখনই|আজই|পর্যন্ত|মধ্যে""")

    private fun offers(sentence: String) = OFFER.containsMatchIn(sentence) || OFFER_BANGLA.containsMatchIn(sentence)

    /** What comes next, or came before: a bill's date, the next instalment, last month's payment. */
    private val ANOTHER_TIME = Regex("""(?i)\b(?:next|upcoming|due|remaining|last\s+da(?:te|y)|(?:last|previous)\s+(?:payment|transaction|bill)|pay\s+by|please\s+pay|will\s+be|statement|reminder)\b""")

    /** "Withdraw cash free from any ATM", "Recharge from the app": what the person could do. */
    private val ASKS_TO = Regex("""(?i)^(?:(?:now|please|also|just|simply|so|and)\s+)?(?:withdraw|recharge|add\s+money|cash\s*-?\s*(?:out|in)|send\s+money|pay|transfer|buy|shop|get|use|try|open|install|activate|set|save|earn|refer|invite|spend|convert|collect|check|know|learn|see|grab|book|order|scan|start|stay|keep|take)\s+(?:\S+\s+){2,}""")

    /** A transaction number or a balance: that belongs to an alert, whatever else its sentence says. */
    private val STATED = Regex("""(?i)\b(?:trx|txn|tran(?:s(?:action)?)?)\s*id\b|(?:\bbal(?:ance)?\b|ব্যালেন্স)[^\n\d]{0,20}\d""")

    /** A sentence beside the transaction: an offer, or what is due next. It would lend the transaction its own amount, date or kind. */
    private fun isBeside(index: Int, sentence: String): Boolean =
        !isDone(sentence) && !STATED.containsMatchIn(sentence) && (offers(sentence) || ANOTHER_TIME.containsMatchIn(sentence) || (index > 0 && ASKS_TO.containsMatchIn(sentence)))

    /** What it tells of a transaction, without footers and what stands beside it. */
    private fun told(plain: String): String =
        sentences(plain).filterIndexed { index, sentence -> !isFooter(sentence) && !isBeside(index, sentence) }.joinToString("\n")

    // ---- Codes

    private const val CODE_NAME =
        """(?:(?<![A-Za-z])(?:otp|one[\s-]?time\s*(?:pass(?:word|code)?|pin|code)|(?:verification|security|activation|authori[sz]ation|auth(?:entication)?|confirmation|login)\s*(?:code|pin)|passcode|password|pin|tac|(?:your|use|enter|this|the)\s+(?:(?!approval|ref|tra|order|book|bill|cust|merch|branch|agent)[a-z]+\s+){0,2}code)(?![A-Za-z])|ওটিপি|পাসওয়ার্ড|পিন|কোড)"""

    /** A number standing alone, no amount, date, time or part of a longer one. */
    private const val CODE_NUMBER = """["'(\[]?(?<!\d[,.:/-]|[\d*#])(?:[A-Za-z]-)?(?:\d{4,8}|\d{3}[ -]\d{3})(?!\d|[,.:/-]\d|\*|\s*(?:tk|bdt|taka|টাকা|/-))["')\]]?"""

    /** "OTP 482913", "your code: 482913", "482913 is your OTP", "enter 482913 to confirm" … */
    private val CODE = bangla(
        """(?i)$CODE_NAME(?:\s*(?:no\.?|number|code))?\s*(?:is\b|are\b|[:=–-])?\s*$CODE_NUMBER|$CODE_NUMBER\s*(?:is|as|[:–-])\s*(?:(?!approved|paid)\S+\s+){0,4}?$CODE_NAME|$CODE_NUMBER\s+(?:\S+\s+){0,2}?(?:otp|verification\s+code|ওটিপি|ভেরিফিকেশন)""" +
            """|(?<![A-Za-z])(?:use|enter|type)\s+$CODE_NUMBER\s+(?:to|for|as|on|in)(?![A-Za-z])|$CODE_NUMBER\s*(?:is|[:–-])\s*(?:required|needed|use\s+(?:this|it))(?![A-Za-z])""",
    )

    /** … and "your one-time password for BDT 1,250.00 at DARAZ is 482913". */
    private val CODE_AFTER = bangla("""(?i)$CODE_NAME(?:[^.!?\n]|\.\d){0,80}?(?:\bis|[:=])\s*$CODE_NUMBER""")
    private val CODE_MENTIONED = bangla("""(?i)(?<![A-Za-z])(?:otp|one[\s-]?time\s*(?:pass(?:word|code)?|pin|code)|(?:verification|security|auth(?:entication)?)\s*code|passcode)(?![A-Za-z])|ওটিপি|ভেরিফিকেশন""")

    /**
     * Does a message hand over a code? Whatever else it says, it isn't read
     * then. "Never share your OTP or PIN" under a payment doesn't.
     */
    fun givesCode(text: String): Boolean = codeIn(sentences(plain(text)))

    private fun codeIn(sentences: List<String>): Boolean =
        sentences.any { CODE.containsMatchIn(it) || (!isDone(it) && CODE_AFTER.containsMatchIn(it)) } ||
            // One that mentions a code outside a warning, and no money that has moved.
            (sentences.any { CODE_MENTIONED.containsMatchIn(it) && !isFooter(it) } && sentences.none { isDone(it) && Regex("""(?i)$CURRENCY\s*\d|\d\s*$CURRENCY""").containsMatchIn(it) })

    // ---- What didn't happen, or isn't a transaction

    private val CALLED_OFF = Regex(
        """(?i)\b(?:has|have|had|is|was|are|were)\s+(?:been\s+)?(?:cancell?ed|expired|pending|on\s+hold|(?:being|under|in)\s+pro(?:cess(?:ed|ing)?|gress)|not\s+(?:been\s+)?processed)\b""" +
            // A cheque on its way: the message that it was paid comes days later.
            """|\b(?:sent|lodged|presented|submitted|received)\s+(?:for|in)\s+(?:clearing|collection)\b|\b(?:under|in|subject\s+to)\s+(?:clearing|reali[sz]ation)\b""" +
            """|\A(?![\s\S]*\b(?:debited|paid|hono(?:u)?red|cleared|passed)\b)[\s\S]*\b(?:presented|lodged|submitted)\s+for\s+(?:payment|encashment)\b""",
    )
    private val FAILED_BANGLA = bangla("""ব্যর্থ|বাতিল|অসফল|(?:সফল|সম্ভব|সম্পন্ন)\s*হয়\s*নি""")
    private val GIVEN_BACK = bangla("""(?i)\brefund|\brevers|\bcredited\b|\breturned\b|ফেরত""")
    private val PLANNED = Regex("""(?i)\b(?:scheduled|(?:to|will|shall|would)\s+(?:be\s+(?:auto\s*-?\s*)?$MOVED|mature|expire)|tomorrow)\b""")
    private val HAPPENED = Regex("""(?i)\b(?:has|have)\s+been\s+$MOVED\b""")

    /** Someone asks for money, a purchase becomes an instalment plan, a card's limit changes, dollars are endorsed: no money has moved. */
    private val NO_MOVEMENT = Regex(
        """(?i)\b(?:has|have)\s+requested\b|\bmoney\s+request\b|\brequest(?:ed|ing|s)?\s+(?:for\s+)?(?:money|payment)\b""" +
            """|\bconvert(?:ed)?\b(?:[^.\n]|\.\d){0,120}\bemis?\b|\bemi\s+(?:request|facility|conversion)\b|\blimit\b(?:[^.\n]|\.\d){0,60}\b(?:increased?|enhanced?|reduced|raised|revised|changed|updated|set)\b""" +
            """|\A(?![\s\S]*\b(?:debited|charged)\b)[\s\S]*\bendorse(?:d|ment)\b""",
    )

    private const val MONTH = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*"
    private const val DAY = """(?:\d{1,2}(?:st|nd|rd|th)?[\s\-,.']*$MONTH(?:[\s\-,.']*\d{2,4})?(?!\d)|$MONTH\s+\d{1,2}(?:st|nd|rd|th)?(?:[\s,]+\d{4})?(?!\d)|\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}(?!\d)|\d{4}-\d{1,2}-\d{1,2}(?!\d))"""

    /** "Till 31 Dec", "1 to 15 January", "due on 28/12/2026": how long something runs, not when it happened. */
    private val RUNS = Regex(
        """(?i)\b(?:till|until|up\s*to|before|by|from|effective|ends?(?:\s+on)?|expir(?:es?|y)(?:\s+on)?|last\s+da(?:te|y)(?:\s+(?:is|of\s+payment))?|due(?:\s+(?:date|on|by))?|valid\s+(?:on|to|for))\s*:?\s*$DAY""" +
            """|(?:$DAY|\b\d{1,2}(?:st|nd|rd|th)?)\s*(?:to|till|until|and|-|–)\s*$DAY|$DAY\s*(?:তারিখের\s*মধ্যে|পর্যন্ত|porjonto)""",
    )

    private fun statesDay(plain: String, today: String) = SmsParser.statesDate(plain.replace(RUNS, " "), today)

    /** Does it state anything only a real alert does: a transaction number, the day it happened, a balance or an account? */
    private fun hasEvidence(parsed: ParsedSms, plain: String, today: String) =
        parsed.reference != null || parsed.balance != null || parsed.accountDigits != null || statesDay(plain, today)

    private val FEE_BEFORE = Regex("""(?i)\b(?:fees?|(?:service\s+)?charges?|vat|commission)\s*(?:is|of|amount)?\s*[:=-]?\s*(?=$CURRENCY\s*\d)""")

    /**
     * A message read for the phone: the website's reader, told who sent it,
     * and not misled by what surrounds the transaction (a safety footer that
     * mentions a code, a minimum balance, an offer, a payment called off).
     */
    fun read(text: String, today: String, receivedAt: ReceivedAt? = null, sender: SmsSender? = null): ParsedSms {
        val from = sender?.let { providerOf(it.name) }
        fun parse(value: String) = SmsParser.parse(value, today, receivedAt, from)

        val whole = plain(text)
        val sentences = sentences(whole)
        if (codeIn(sentences)) return parse(whole).copy(text = text.trim(), ignored = IgnoreReason.OTP, confidence = Confidence.LOW)
        // None is given: a warning about codes, or a payment made with one, is no reason to leave it.
        fun read(kept: List<String>): ParsedSms {
            val said = kept.joinToString("\n").replace(CODE_MENTIONED, "PIN")
            val read = withSides(parse(said), said)
            if (read.direction != null) return read
            wayOf(read, said)?.let { way -> return withSides(parse(said.replace(TRANSFER) { "$way and ${it.value}" }), said) }
            return when {
                // "Transfer of Tk 2,000 to City Bank", says a wallet to the one who sends it. A bank may say it to the one who gets it.
                read.provider?.kind == AccountType.MOBILE_WALLET && TRANSFERRED_TO.containsMatchIn(said) -> withSides(parse(said.replace(TRANSFERRED_TO, "debited $0")), said)
                // "Transaction of BDT 1,250.00 at DARAZ on your card": what a card does is pay.
                read.isCard && statesDay(said, today) -> withSides(parse(said.replace(CARD_USED, "purchase")), said)
                else -> read
            }
        }
        fun saysNothing(read: ParsedSms) = read.amount == null && read.fee == null && (read.balance == null || read.reference != null)

        val beside = sentences.filterIndexed(::isBeside)
        var told = sentences.filterIndexed { index, sentence -> !isBeside(index, sentence) }
        // "Never disclose your PIN to anyone" would be who was paid.
        var parsed = read(told.filterNot(::isFooter))
        if (saysNothing(parsed)) {
            // Only what looked like a footer or an offer says how much ("Cash back Tk 20 for your recharge"), or there is nothing else.
            parsed = read(told)
            if (beside.isNotEmpty() && saysNothing(parsed)) {
                told = sentences
                parsed = read(told)
            }
        }
        val body = told.filterNot(::isFooter)
        val happened = body.any(::isDone)
        if (parsed.ignored == IgnoreReason.REMINDER && parsed.amount != null && (parsed.reference != null || (happened && hasEvidence(parsed, whole, today)))) {
            // "The minimum due BDT 500 has been auto debited from A/C ***4567": it did happen.
            parsed = parsed.copy(ignored = null, confidence = Confidence.MEDIUM)
        }
        if (parsed.ignored == IgnoreReason.NO_AMOUNT && parsed.fee != null && happened && hasEvidence(parsed, whole, today)) {
            // "Annual fee BDT 575 has been debited": the fee is the transaction.
            val again = parse(body.joinToString("\n").replace(FEE_BEFORE, " "))
            if (again.ignored == null) {
                val name = "${parsed.provider?.name ?: "Bank"} fee"
                parsed = if (again.direction == Direction.CREDIT) again else again.copy(amount = parsed.fee, fee = null, channel = Channel.DEBITED, description = name, categoryHints = SmsParser.FEE_CATEGORY_HINTS)
            }
        }
        if (parsed.direction == Direction.CREDIT && (parsed.channel == Channel.ATM || parsed.channel == Channel.CASH_OUT)) {
            // Money that came in was no withdrawal: cash paid in at a machine, or a withdrawal taken back.
            parsed = if (CASH_PAID_IN.containsMatchIn(whole)) parsed.copy(channel = Channel.DEPOSIT, description = "Cash deposit") else parsed.copy(channel = Channel.CASH_IN, description = "Withdrawal taken back")
        }
        if (parsed.ignored == null) {
            val all = sentences.filterNot(::isFooter).joinToString("\n")
            val stated = parsed.reference != null || parsed.balance != null
            val dated = statesDay(whole, today)
            val reason = when {
                (CALLED_OFF.containsMatchIn(all) || FAILED_BANGLA.containsMatchIn(all)) && !GIVEN_BACK.containsMatchIn(all) -> IgnoreReason.FAILED
                NO_MOVEMENT.containsMatchIn(all) && !stated -> IgnoreReason.REMINDER
                PLANNED.containsMatchIn(all) && !HAPPENED.containsMatchIn(all) && parsed.reference == null -> IgnoreReason.REMINDER
                !happened && parsed.reference == null && beside.any { ANOTHER_TIME.containsMatchIn(it) } -> IgnoreReason.REMINDER
                // An offer names an account or a day too: "15% off with your card ending 1234", "on 16 December".
                offers(all) && !stated && !(if (happened) parsed.accountDigits != null || dated else parsed.accountDigits != null && dated) -> IgnoreReason.PROMO
                // It came by itself, and nothing in it says that anything has happened.
                sender != null && !happened && !hasEvidence(parsed, whole, today) -> IgnoreReason.PROMO
                else -> null
            }
            if (reason != null) parsed = parsed.copy(ignored = reason, confidence = Confidence.LOW)
        }
        val kind = if (parsed.ignored == null) kindOf(parsed, told.joinToString("\n")) else null
        return parsed.copy(text = text.trim(), description = kind?.let { nameOf(it, parsed, whole) } ?: parsed.description)
    }

    private const val ACCOUNT = """(?:a/c|acc(?:oun)?t|card)\.?\s*(?:no\.?|number|#)?\s*(?:ending\s*(?:with|in)?\s*)?[:#-]?\s*[\dXx*•.\-]{0,20}?(\d{3,4})(?![\dXx*•]|[.\-][\dXx*•])"""

    private const val MASKED = """[\dXx*•-]*?[Xx*•]{2}[\dXx*•-]*?(\d{3,4})(?![\dXx*•]|[.\-][\dXx*•])"""

    /** "From A/C ***4567", "to BRAC Bank ***7788": an account, and that the money came from there or went there. */
    private val FROM_OR_TO = Regex("""(?i)\b(from|to|into)\s+((?:(?!(?:from|to|into|on|at|by|for|via|through)\b)[^\s\d,;:]+\s+){0,5}?)(?:$ACCOUNT|$MASKED)""")

    private fun digitsIn(side: MatchResult) = side.groupValues[3].ifEmpty { side.groupValues[4] }

    private val TRANSFER = Regex("""(?i)\btransfer(?:red)?\b""")
    private val FROM = Regex("""(?i)\bfrom\s+[A-Za-z]""")

    /**
     * "Transferred from A/C ***4567 to BRAC Bank A/C ***7788" doesn't say
     * whether it came in or went out: the bank that writes is the one of the
     * account it names no bank for, of two such the first.
     */
    private fun wayOf(read: ParsedSms, text: String): String? {
        if (!TRANSFER.containsMatchIn(text)) return null
        fun isTheirs(side: MatchResult?) = side != null && read.otherProvider?.pattern?.containsMatchIn(side.groupValues[2]) == true
        val (from, to) = FROM_OR_TO.findAll(text).toList().partition { it.groupValues[1].equals("from", ignoreCase = true) }.let { (from, to) -> from.firstOrNull() to to.firstOrNull() }
        return when {
            isTheirs(from) -> "credited"
            from != null || isTheirs(to) -> "debited"
            to != null && FROM.containsMatchIn(text) -> "credited"
            else -> null
        }
    }

    private val TRANSFERRED_TO = Regex("""(?i)\btransfer(?:red)?\b(?=[^\n]{0,60}?\bto\b(?!\s(?:your|ur)\b))""")
    private val CARD_USED = Regex("""(?i)\b(?:transaction|txn|trxn)\b(?!\s*(?:id|no|number|ref|alert|limit)\b)|\bauthori[sz]ed\b""")
    private val YOURS = Regex("""(?i)\byour\b""")

    /** "To: City Bank, ***7788", "CITY BANK PLC-2101XXXXX7788": the number right after a bank's name … */
    private val AFTER_NAME = Regex("""(?i)^(?:\s*\b(?:bank|bangladesh|plc|ltd|limited)\b\.?){0,4}\s*[,:-]?\s*(?:[\dXx*•-]*?[Xx*•][\dXx*•-]*?|\d{6,14}?)?(\d{3,4})(?![\dXx*•]|[.,/-]\d)""")

    /** … and "to RAHIM UDDIN, A/C ***7788 of Islami Bank". */
    private val BEFORE_NAME = Regex("""(?i)$ACCOUNT\s+of\s+(?:the\s+)?$""")

    private fun numberBeside(bank: Provider, text: String): String? = bank.pattern.findAll(text).firstNotNullOfOrNull { name ->
        (AFTER_NAME.find(text.substring(name.range.last + 1)) ?: BEFORE_NAME.find(text.substring(0, name.range.first)))?.groupValues?.get(1)
    }

    /** "Paid to DESCO A/C 12345678 by your City Bank Credit Card ending 1234". */
    private val YOUR_ACCOUNT = Regex("""(?i)\byour\s+(?:[^\s\d,;:]+\s+){0,4}?$ACCOUNT""")
    private val YOUR_BEFORE = Regex("""(?i)\b(from|of|with|to|into|in)\s+your\s+(?:own\s+)?$""")

    /**
     * Which bank and which of the accounts a message names are its own: money
     * goes out from there ("debited from your City Bank A/C ***4567", when only
     * the message says whose it is) and comes in to it.
     */
    private fun withSides(read: ParsedSms, text: String): ParsedSms {
        val named = read.otherProvider?.takeIf { read.provider == null }
        val role = named?.pattern?.find(text)?.let { YOUR_BEFORE.find(text.substring(0, it.range.first)) }?.groupValues?.get(1)?.lowercase()
        val isOwn = role != null && read.direction != null && (role == "to" || role == "in" || role == "into") == (read.direction == Direction.CREDIT)
        val parsed = if (isOwn) read.copy(provider = named, otherProvider = null) else read
        var own: String? = null
        var other: String? = null
        for (match in FROM_OR_TO.findAll(text)) {
            val (from, words) = match.groupValues.drop(1)
            val digits = digitsIn(match)
            val theirs = when {
                parsed.provider != null && parsed.otherProvider?.pattern?.containsMatchIn(words) == true -> true
                parsed.direction == null || YOURS.containsMatchIn(words) -> false
                else -> from.equals("from", ignoreCase = true) == (parsed.direction == Direction.CREDIT)
            }
            if (theirs) other = other ?: digits else own = own ?: digits
        }
        if (other == null && parsed.provider != null) other = parsed.otherProvider?.takeIf { it.kind != AccountType.MOBILE_WALLET }?.let { numberBeside(it, text) }
        val sided = when {
            other != null -> parsed.copy(
                accountDigits = own?.takeIf { it != other } ?: parsed.accountDigits.takeIf { it != other } ?: YOUR_ACCOUNT.find(text)?.groupValues?.get(1)?.takeIf { it != other },
                counterpartyDigits = other,
            )
            // "Deposit of BDT 500 to A/C ***4567", "debited from 1501***001".
            parsed.direction != null && own != null && parsed.accountDigits == null && (parsed.counterpartyDigits ?: own) == own -> parsed.copy(accountDigits = own, counterpartyDigits = null)
            else -> parsed
        }
        if (!sided.isCard) return sided
        val account = ACCOUNT_ITSELF.findAll(text).map { it.groupValues[1] }.firstOrNull { it == own || it != sided.counterpartyDigits } ?: return sided
        return sided.copy(isCard = false, accountDigits = account, counterpartyDigits = sided.counterpartyDigits.takeIf { it != account })
    }

    /** "Withdrawn from A/C ***4567 with Card ***1234" is about the account. A biller's own number isn't masked: "DESCO A/C 12345678". */
    private val ACCOUNT_ITSELF = Regex("""(?i)(?<!\bcard\s)\b(?:a/c|acc(?:oun)?t)\.?\s*(?:no\.?|number|#)?\s*(?:ending\s*(?:with|in)?\s*)?[:#-]?\s*(?:[\dXx*•.\-]{0,20}[Xx*•][\d.\-]{0,12}?)?(\d{3,4})(?![\dXx*•]|[.\-][\dXx*•])""")

    // ---- Neither spent nor earned ---------------------------------------------------

    /** Money put into savings or coming back from them, borrowed, paid to a card, or the person's own cash brought to the bank. */
    private enum class Kind { SAVINGS, LOAN, CARD_BILL, CASH }

    // A savings account is an account like any other.
    private val SAVINGS = bangla("""(?i)\b(?:dps|fdr|(?:fixed|term)\s+deposit|(?:deposit|savings?)\s+scheme|savings?\s+(?:instal?lment|plan)|(?:bkash|nagad|rocket|idlc|finance|islamic)\s+savings?(?!\s*(?:a/c|acc)))\b|সেভিংস(?!\s*(?:হিসাব|একাউন্ট|অ্যাকাউন্ট))|সঞ্চয়(?!ী)|ডিপিএস|এফডিআর""")
    private val LOAN = bangla("""(?i)\bloan\b|লোন|ঋণ""")

    /** "4***1234", "ending 1234", "A/C no. 1234": the last digits of a card or an account. */
    private const val NUMBER = """(?:(?:a/c|acc(?:oun)?t|no\.?|number|ending|with|in)\s*:?\s*){0,3}(?:\d{4}[ -]?(?:[xX*]{2,8}[ -]?){1,3}|[\dxX]*\*[\dxX*-]*|[xX]{2,})?(\d{4})(?![\d,]|\.\d)"""
    private val CARD_BILL = Regex(
        """(?i)\bcredit\s*card\s+(?:$NUMBER\s+)?(?:bill|payment|dues?)\b|\b(?:card|visa|amex)\s+(?:$NUMBER\s+)?bill\b""" +
            """|\b(?:bill|payment|paid)\s+(?:of|for|to|against)\s+(?:your\s+)?(?:\S+\s+){0,4}?credit\s*card\b""",
    )
    private val CARD_CREDITED = Regex("""(?i)\b(?:credited|received|deposited)\s+(?:to|in|for|against|on)\s+(?:your\s+)?(?:\S+\s+){0,4}?card\b|\bcard\b[^.\n]{0,40}\bcredited\b""")
    private val CASH_PAID_IN = Regex("""(?i)\bcash\s+deposit|\bdeposit(?:ed)?\b[^.\n]{0,20}\bcash\b|\bc[rd]m\b""")

    private fun kindOf(parsed: ParsedSms, told: String): Kind? {
        val credit = parsed.direction == Direction.CREDIT
        return when {
            parsed.direction == null || parsed.channel == Channel.INTEREST || parsed.channel == Channel.REFUND || parsed.channel == Channel.CASHBACK -> null
            SAVINGS.containsMatchIn(told) -> Kind.SAVINGS
            credit && LOAN.containsMatchIn(told) -> Kind.LOAN
            // The card's own message says that a payment came in.
            CARD_BILL.containsMatchIn(told) || (credit && parsed.isCard && (parsed.channel == Channel.PAYMENT || CARD_CREDITED.containsMatchIn(told))) -> Kind.CARD_BILL
            credit && CASH_PAID_IN.containsMatchIn(told) -> Kind.CASH
            else -> null
        }
    }

    /** Is a card paid with it? */
    fun paysCard(parsed: ParsedSms): Boolean = kindOf(parsed, told(plain(parsed.text))) == Kind.CARD_BILL

    private val NUMBERED = Regex("""(?i)\b(?:dps|fdr|deposit|scheme|savings?|loan|card|visa|amex)\s*:?\s*$NUMBER""")
    private val HIDDEN_NUMBER = Regex("""(?<![\dxX*])\d{4,6}[ -]?(?:[xX*]{2,8}[ -]?){1,3}(\d{4})(?!\d)""")

    /** What the next one like it is known by: with its number, where the message says one. */
    private fun nameOf(kind: Kind, parsed: ParsedSms, told: String): String {
        val bank = (parsed.otherProvider ?: parsed.provider)?.name ?: "Bank"
        val name = when (kind) {
            Kind.SAVINGS -> "$bank ${Regex("(?i)\\b(?:dps|fdr)\\b").find(told)?.value?.uppercase() ?: "savings"}"
            Kind.LOAN -> "$bank loan"
            Kind.CARD_BILL -> "Credit card bill"
            Kind.CASH -> return "Cash deposit"
        }
        // "Card bill payment to 4321 XXXX XXXX 5678": the number of the card that was paid can stand anywhere.
        val number = NUMBERED.find(told) ?: if (kind == Kind.CARD_BILL) HIDDEN_NUMBER.find(told) else null
        return listOfNotNull(name, number?.groupValues?.get(1)).joinToString(" ")
    }

    /**
     * Whether such money counts as spending or income, or moves between two
     * accounts of the person's, only they can say. Why the first one waits;
     * how they recorded it is repeated from then on (`learned`).
     */
    private fun undecided(kind: Kind, credit: Boolean, accounts: List<Account>): String? {
        fun has(type: AccountType) = accounts.any { it.isActive && !it.deleted && it.type == type }
        return when (kind) {
            Kind.SAVINGS -> if (credit) "Your savings coming back are no income. Make it a transfer if you keep an account for them." else "Money you put aside isn't spent. Make it a transfer if you keep an account for it."
            Kind.LOAN -> "Borrowed money is no income. Make it a transfer if you keep an account for the loan."
            Kind.CARD_BILL -> if (credit) "Paying a card is no income. Make it a transfer from the account that paid." else "Paying a card isn't spending again. Make it a transfer to the card.".takeIf { has(AccountType.CARD) }
            Kind.CASH -> "Bringing your own cash to the bank is no income. Make it a transfer from Cash if it was yours.".takeIf { has(AccountType.CASH) }
        }
    }

    /** Does the last entry with the same description point the same way, so that it is repeated? */
    private fun repeats(learned: LearnedEntry?, parsed: ParsedSms): Boolean =
        learned != null && learned.type != if (parsed.direction == Direction.CREDIT) EntryType.EXPENSE else EntryType.INCOME

    /**
     * "Transfer received", "City Bank debit": a message that names nobody was
     * a transfer between two of the person's accounts last time. That says
     * nothing about where this money came from or went.
     */
    fun guessedTransfer(parsed: ParsedSms, learned: LearnedEntry?, accounts: List<Account>): String? {
        val credit = parsed.direction == Direction.CREDIT
        if (learned?.type != EntryType.TRANSFER || parsed.counterparty != null || parsed.counterpartyDigits != null || parsed.otherProvider != null) return null
        val isTransfer = if (credit) parsed.channel == Channel.CASH_IN || parsed.channel == Channel.ADD_MONEY else parsed.channel == Channel.ATM || parsed.channel == Channel.CASH_OUT
        if (isTransfer) return null
        val names = when (kindOf(parsed, told(plain(parsed.text)))) {
            null -> false
            // A card says that it was paid, not from where; and of two cards, the number says which.
            Kind.CARD_BILL -> !credit && (parsed.description.last().isDigit() || accounts.count { it.isActive && !it.deleted && it.type == AccountType.CARD } < 2)
            else -> true
        }
        if (names) return null
        val last = accounts.firstOrNull { it.id == if (credit) learned.accountId else learned.toAccountId }?.name ?: return null
        return if (credit) "It doesn't say where the money came from. Last time it was $last." else "It doesn't say where the money went. Last time it was $last."
    }

    // ---- The other side ------------------------------------------------------------

    /** A wallet's number (Rocket's have a digit more), perhaps with its middle hidden: "01711***222". */
    private val WALLET_NUMBER = Regex("""(?<![\dxX*])(?:\+?88)?(01[3-9](?:\d{8,9}|\d{0,4}[xX*]{2,8}\d{3,4}))(?!\d)""")

    /** The account the money went to or came from: its last digits, or a wallet's number, where the message says them. */
    fun otherNumber(parsed: ParsedSms): String? {
        val there = parsed.otherProvider ?: return parsed.counterpartyDigits
        val told = told(plain(parsed.text))
        // "To your bKash": whose it is, is said.
        if (there.pattern.findAll(told).any { YOUR_BEFORE.containsMatchIn(told.substring(0, it.range.first)) }) return null
        val phone = if (there.kind == AccountType.MOBILE_WALLET) WALLET_NUMBER.find(told)?.groupValues?.get(1)?.takeLastWhile { it.isDigit() } else null
        return phone ?: parsed.counterpartyDigits
    }

    /** The person has an account at the bank or wallet on the other side too, and nothing says yet whether it was that one: its `number`, or its bank's name alone. */
    fun strange(number: String?, bank: Provider?, account: Account, credit: Boolean): String {
        if (number == null) return "It came from ${bank?.name ?: "elsewhere"}. If not from your own account there, make it income."
        val which = if (number.length > 4) number else "an account ending $number"
        return if (credit) "It came from $which. If that isn't your ${account.name}, make it income." else "It went to $which. If that isn't your ${account.name}, make it an expense."
    }

    // ---- Doubts ------------------------------------------------------------------

    private val UNSURE = Regex("""(?i)\b(?:pending|processing|scheduled|cancell?ed|expired|up\s*to|will\s+be|shall\s+be)\b""")

    /** "Mobile recharge request of Tk 100 successful. TrxID …" did happen. */
    private val REQUESTED = Regex("""(?i)\brequest(?:ed)?\b""")
    private val FAILED = Regex("""(?i)\b(?:failed|unsuccessful|declined|rejected|not\s+(?:been\s+)?(?:successful|completed|dispensed))\b""")
    private val TAKEN_BACK = Regex("""(?i)\brefund|\brevers""")

    /**
     * Why a message that reads as a complete transaction still isn't added
     * by itself, in the words its card shows. Empty: nothing speaks against it.
     * `matched`: its account was found by what the message says, not only
     * taken over from the last entry with the same description (which may have
     * been paid from anywhere, in cash even).
     */
    fun doubts(parsed: ParsedSms, own: Account?, matched: Boolean, accounts: List<Account>, remembered: Map<String, String>, sender: SmsSender?, today: String, learned: LearnedEntry? = null): List<String> = buildList {
        if (sender != null && !isKnown(sender, parsed.provider)) add("Hisab hasn't added a message from “${sender.name}” before.")
        val whole = plain(parsed.text)
        val body = told(whole)
        val certain = parsed.reference != null || parsed.balance != null
        when {
            GIVEN_BACK.containsMatchIn(body) -> if (FAILED.containsMatchIn(body) || parsed.channel == Channel.CASH_IN && TAKEN_BACK.containsMatchIn(body)) add("The payment failed and the money came back. Add it only if Hisab has it going out.")
            UNSURE.containsMatchIn(body) || (!certain && (REQUESTED.containsMatchIn(body) || (offers(whole) && !sentences(body).any(::isDone)))) -> add("Check that this has really happened.")
        }
        if (!hasEvidence(parsed, whole, today)) add("It states no transaction number, date or balance.")
        if (!repeats(learned, parsed)) kindOf(parsed, body)?.let { undecided(it, parsed.direction == Direction.CREDIT, accounts) }?.let(::add)
        if (own == null) return@buildList
        val digits = parsed.accountDigits
        if (digits != null) {
            // Filed there before, or the account carries the same digits: that settles it.
            val settled = SmsSuggest.digitsMatch(own, digits) || SmsSuggest.rememberKey(parsed)?.let { remembered[it] } == own.id
            val namesAnother = own.name.split(Regex("\\D+")).any { it.length >= 3 }
            // The messages recorded on it so far were about another number.
            val knownByAnother = remembered.any { (key, id) -> id == own.id && !key.startsWith(SmsImport.OTHER_SIDE) && key.substringAfter(':').let { it.isNotEmpty() && !it.endsWith(digits) && !digits.endsWith(it) } }
            // A bank's debit card is about the account, its credit card isn't.
            val couldBeEither = parsed.isCard && parsed.provider?.let { bank -> accounts.any { it.isActive && !it.deleted && it.type != AccountType.CARD && SmsSuggest.nameMatches(it, bank) } } == true
            if (!settled && (!matched || namesAnother || knownByAnother || couldBeEither || parsed.isCard != (own.type == AccountType.CARD))) add("It is about ${if (parsed.isCard) "a card" else "an account"} ending $digits. Is that ${own.name}?")
            return@buildList
        }
        val same = parsed.provider?.let { provider -> accounts.count { it.isActive && !it.deleted && SmsSuggest.nameMatches(it, provider) } } ?: 0
        if (same > 1) add("You have $same ${parsed.provider?.name} accounts. Is it ${own.name}?") else if (!matched) add("It doesn't say which account it is about. Is it ${own.name}?")
    }

    /** A plain statement of what the account holds ("Your balance is Tk 8,000"). */
    private val STATED_BALANCE = Regex("""(?i)\b(?:your|ur|current|available|avl|avail|a/c|account|acct|main|closing|ledger)\b[^\n]{0,60}\bbal(?:ance)?\b|\bbal(?:ance)?\b\s*(?:is\b|:|=|-|(?:tk|bdt)\b|৳)|ব্যালেন্স""")

    /** May a message that only reports a balance set it without a tap? */
    fun statesBalance(parsed: ParsedSms, sender: SmsSender?): Boolean =
        STATED_BALANCE.containsMatchIn(plain(parsed.text)) && (sender == null || isKnown(sender, parsed.provider))
}
