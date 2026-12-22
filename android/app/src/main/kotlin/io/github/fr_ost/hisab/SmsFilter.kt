package io.github.fr_ost.hisab

import io.github.fr_ost.hisab.core.sms.SmsCheck

/** A message the phone received: from whom, its text and when (milliseconds since 1970). */
data class IncomingSms(val sender: String, val body: String, val receivedAt: Long)

/**
 * Which messages Hisab reads at all: ones from a bank or a wallet (a name
 * like "bKash" or a short code like "16216", never a person's phone number)
 * that are about money, and never a verification code. Nothing else is read
 * any further or stored. What a message means is decided on the phone by
 * the same reader as a pasted one (core SmsParser, the website's
 * src/lib/sms/parse.ts); nothing is sent anywhere.
 */
object SmsFilter {
    /** The longest message Hisab reads. */
    const val MAX_TEXT = 2000
    const val MAX_SENDER = 40

    /** A phone number: a person, not a bank. Banks and wallets send from names and short codes. */
    private val PERSON = Regex("""^\+?\d{8,15}$""")
    private val SEPARATORS = Regex("""[\s\-().]""")

    private const val CURRENCY = """(?:৳|টাকা|(?<![A-Za-z])(?:tk|bdt|taka|usd|inr|rs|eur|gbp|aed|sar|myr|sgd|cad|aud)(?![A-Za-z]))"""
    private const val AMOUNT = """\d[\d,]*(?:\.\d{1,2})?"""
    private val MONEY = Regex("""(?i)$CURRENCY\.?\s*[:.]?\s*$AMOUNT|$AMOUNT\s*(?:/-)?\s*$CURRENCY""")
    private val BALANCE = Regex("""(?i)(?<![A-Za-z])(?:balance|bal|avl)(?![A-Za-z]).{0,24}?\d""")
    private val CODE = Regex(
        """(?i)(?<![A-Za-z])(?:(?:pin|password|your\s+code)\s*(?:is)?\s*[:=-]?\s*\d{3,8}(?!\d)|otp|one[\s-]?time\s*(?:pass(?:word|code)?|pin|code)|verification\s*code|security\s*code|passcode|auth(?:entication)?\s*code)(?![A-Za-z])|ওটিপি|ভেরিফিকেশন""",
    )

    fun isBusinessSender(sender: String): Boolean {
        val compact = sender.replace(SEPARATORS, "")
        return compact.isNotEmpty() && !PERSON.matches(compact)
    }

    /** Bengali digits as ASCII ones, as the reader takes them. */
    fun asciiDigits(text: String): String = buildString(text.length) {
        for (c in text) append(if (c in '০'..'৯') '0' + (c - '০') else c)
    }

    fun reads(sender: String, body: String): Boolean {
        val text = body.trim()
        if (text.isEmpty() || text.length > MAX_TEXT || !isBusinessSender(sender)) return false
        val plain = asciiDigits(text)
        // "Never share your OTP or PIN" under a payment isn't a code.
        if (CODE.containsMatchIn(SmsCheck.body(plain))) return false
        return MONEY.containsMatchIn(plain) || BALANCE.containsMatchIn(plain)
    }

    /**
     * A long SMS arrives in parts, one after another from the same sender:
     * put each message back together, in the order they came.
     */
    fun join(parts: List<IncomingSms>): List<IncomingSms> {
        val joined = LinkedHashMap<String, IncomingSms>()
        for (part in parts) {
            val earlier = joined[part.sender]
            joined[part.sender] = earlier?.copy(body = earlier.body + part.body) ?: part
        }
        return joined.values.toList()
    }
}
