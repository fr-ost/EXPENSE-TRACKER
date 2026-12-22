package io.github.fr_ost.hisab.ui.sms

import android.Manifest
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.ui.ScreenTest
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Import SMS as a person uses it. */
class SmsScreenTest : ScreenTest() {
    private val today = Dates.today()
    private val yesterday = Dates.addDays(today, -1)

    private fun day(date: String) = date.split("-").reversed().joinToString("/")

    private val received = "You have received Tk 5,000.00 from 01711000000. Ref Rent. Fee Tk 0.00. Balance Tk 20,410.00. TrxID BLN7X2K9QP at ${day(yesterday)} 10:15"
    private val payment = "Payment of Tk 1,250.00 to SHWAPNO 01800000000 is successful. Balance Tk 19,160.00. TrxID BLN8Y3M1RS at ${day(yesterday)} 18:42"
    private val atm = "Your A/C ***4567 has been debited by BDT 3,000.00 on ${day(yesterday)} at ATM Gulshan. Available balance BDT 2,75,290.00"
    private val cashOut = "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 17,123.00. TrxID BIT9CD5E6F at ${day(yesterday)} 19:05"
    private val code = "Your OTP is 482913. Do not share it with anyone."
    private val offer = "Dear customer, enjoy 20% cashback at Star Kabab this Friday!"
    private val nagad = "Payment to 'Daraz' is successful. Amount: Tk 740.00 TxnID: 71XKW2AB Balance: Tk 1,260.50 ${day(yesterday)} 20:15 Nagad"
    private val balance = "Your bKash account balance is Tk 8,000.00."
    private val dollars = "Dear Customer, USD 50.00 spent on your Credit Card ending 9876 at NETFLIX.COM on ${day(yesterday)}. Dutch-Bangla Bank"

    private fun waiting(text: String, sender: String = "bKash", minutesAgo: Long = 60) = WaitingSms(SmsImport.fingerprint(text), text, sender, System.currentTimeMillis() - minutesAgo * 60_000)

    private fun openSms(ledger: LedgerData? = Demo.ledger(today, System.currentTimeMillis()), size: String = "w392dp-h850dp", dark: Boolean = false, letters: Float = 1f, messages: List<WaitingSms> = emptyList(), pasted: String? = null, auto: Boolean = false, reads: Boolean = false) {
        app.preferences.addsCertainSms.value = auto
        if (reads) {
            shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.POST_NOTIFICATIONS)
            app.preferences.readsSms.value = true
        }
        app.repository.bringBack(messages)
        start(ledger, size, dark, letters, open = "sms")
        rule.waitUntil(20_000) { shows("Import from SMS") }
        if (pasted != null) {
            app.sharedText.value = pasted
            rule.waitUntil(20_000) { shows(" to review") || shows("All done") }
            rule.waitUntil(20_000) { shows("messages · ") || shows("Read 1 message") || shows("already in the list") || shows("Read ${pasted.split("\n\n").size} messages") }
        }
        rule.waitForIdle()
    }

    private val everything get() = listOf(received, payment, atm, cashOut, nagad, balance, dollars, code, offer)

    @Test
    fun lookEmpty() {
        openSms()
        rule.waitUntil(20_000) { shows("Works with bKash") || shows("Paste") }
        shoot("empty")
    }

    @Test
    fun lookOn() {
        openSms(size = "w392dp-h1500dp", reads = true)
        rule.waitUntil(20_000) { shows("Works with bKash") }
        shoot("on-long")
    }

    @Test
    fun lookSample() {
        openSms(size = "w392dp-h3000dp", pasted = everything.joinToString("\n\n"))
        shoot("sample-long")
    }

    @Test
    fun lookSampleDark() {
        openSms(size = "w392dp-h3000dp", dark = true, pasted = everything.joinToString("\n\n"))
        shoot("sample-long-dark")
    }

    @Test
    fun lookSampleSmall() {
        openSms(size = "w360dp-h4400dp", letters = 1.3f, pasted = everything.joinToString("\n\n"))
        shoot("sample-long-small")
    }

    @Test
    fun lookWaiting() {
        val texts = listOf(received to "bKash", nagad to "NAGAD", dollars to "DBBL", payment to "MYSHOP")
        openSms(messages = texts.mapIndexed { at, (text, sender) -> waiting(text, sender, 60L * (at + 1)) }, reads = true)
        rule.waitUntil(20_000) { shows("to review") }
        shoot("waiting")
    }

    @Test
    fun lookWaitingLong() {
        val texts = listOf(received to "bKash", nagad to "NAGAD", dollars to "DBBL", payment to "MYSHOP")
        openSms(size = "w392dp-h3000dp", messages = texts.mapIndexed { at, (text, sender) -> waiting(text, sender, 60L * (at + 1)) }, reads = true)
        rule.waitUntil(20_000) { shows("to review") }
        shoot("waiting-long")
    }

    @Test
    fun lookNoAccounts() {
        openSms(ledger = LedgerData(settings = Settings()), size = "w392dp-h3000dp", pasted = everything.joinToString("\n\n"))
        shoot("no-accounts-long")
    }

    @Test
    fun lookNoAccountsEmpty() {
        openSms(ledger = LedgerData(settings = Settings()))
        shoot("no-accounts-empty")
    }
}
