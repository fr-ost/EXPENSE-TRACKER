package io.github.fr_ost.hisab.core.sms

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random
import kotlin.random.asKotlinRandom
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Three weeks of somebody's money, and every message their bank and wallets
 * send about it, one after the other: what Hisab makes of them by itself is
 * what was spent and earned, and each account holds what it really holds.
 */
class SmsMonthTest {
    private class Sent(val sender: String, val text: String, val at: LocalDateTime, val arrives: LocalDateTime)

    /** The accounts as they really are, and the messages about them. Amounts are whole taka. */
    private class Month(private val chance: Random, private val late: Double) {
        val holds = linkedMapOf("Cash" to 10_000L, "bKash" to 20_000L, "Nagad" to 5_000L, "City Bank 4567" to 300_000L, "DBBL 8899" to 50_000L)
        val opening = holds.toMap()
        val messages = mutableListOf<Sent>()
        var spent = 0L
        var earned = 0L
        private var at = LocalDateTime.of(2026, 12, 1, 9, 0)
        private var number = 1000

        private fun trxId() = "CLM${number++}X${chance.nextInt(10, 99)}"
        private fun on(pattern: String, moment: LocalDateTime = at) = moment.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
        private fun written(taka: Long) = "%,d.00".format(Locale.ENGLISH, taka)

        private fun say(sender: String, account: String, change: Long, moment: LocalDateTime = at, text: (String) -> String) {
            holds[account] = holds.getValue(account) + change
            val arrives = if (chance.nextDouble() < late) moment.plusMinutes(chance.nextLong(30, 60 * 20)) else moment.plusSeconds(chance.nextLong(1, 50))
            messages += Sent(sender, text(written(holds.getValue(account))), moment, arrives)
        }

        private fun city(change: Long, text: String) = say("CITYBANK", "City Bank 4567", change) { "$text on ${on("dd-MMM-yy HH:mm")}. Avl Bal BDT $it" }
        private fun bkash(change: Long, text: String) = say("bKash", "bKash", change) { "$text Balance Tk $it. TrxID ${trxId()} at ${on("dd/MM/yyyy HH:mm")}" }
        private fun nagad(change: Long, text: String) = say("NAGAD", "Nagad", change) { "$text TxnID: 7${trxId()}. Balance: Tk $it. ${on("dd/MM/yyyy HH:mm")}" }

        fun next() {
            at = at.plusMinutes(chance.nextLong(1, 60 * 22))
            val amount = chance.nextLong(1, 40) * 50
            val a = written(amount)
            when (chance.nextInt(13)) {
                0 -> { spent += amount; city(-amount, "BDT $a has been debited from your A/C ***4567 at SHWAPNO") }
                1 -> { earned += amount * 10; city(amount * 10, "Salary of BDT ${written(amount * 10)} has been credited to your A/C ***4567") }
                2 -> { city(-amount, "BDT $a withdrawn from your A/C ***4567 at ATM DHANMONDI"); cash(amount) }
                3 -> {
                    city(-amount, "BDT $a transferred from your A/C ***4567 to A/C ***8899 of DBBL via NPSB")
                    say("DBBL", "DBBL 8899", amount, at.plusSeconds(20)) { "Your A/C ***8899 is Credited by Tk $a on ${on("dd-MM-yyyy hh:mm:ss a", at.plusSeconds(20))} by NPSB transfer from City Bank A/C ***4567. Balance Tk $it" }
                }
                4 -> {
                    city(-amount, "BDT $a has been debited from your A/C ***4567 for bKash")
                    bkash(amount, "You have received deposit from iBanking of Tk $a from City Bank Internet Banking. Fee Tk 0.00.")
                }
                5 -> { spent += amount; bkash(-amount, "Payment of Tk $a to DARAZ is successful.") }
                6 -> { spent += amount + 5; bkash(-amount - 5, "Send Money Tk $a to 01811112222 successful. Ref 1. Fee Tk 5.00.") }
                7 -> { spent += amount / 50; bkash(-amount - amount / 50, "Cash Out Tk $a to 01911112222 successful. Fee Tk ${written(amount / 50)}."); cash(amount) }
                8 -> { earned += amount; bkash(amount, "You have received Tk $a from 01711112222. Fee Tk 0.00.") }
                9 -> { spent += amount; nagad(-amount, "Payment to 'AARONG' is Successful. Amount: Tk $a.") }
                10 -> { earned += amount; nagad(amount, "Money Received. Amount: Tk $a. Sender: 01711112222. Ref: N/A.") }
                11 -> { say("DBBL", "DBBL 8899", -amount) { "Your A/C ***8899 debited (ATM) by Tk$a on ${on("dd-MM-yyyy hh:mm:ss a")}. C/B Tk$it. NexusPay https://bit.ly/nexuspay" }; cash(amount) }
                else -> { spent += amount; bkash(-amount, "Mobile Recharge of Tk $a to 01711112222 is successful. Fee Tk 0.00.") }
            }
        }

        private fun cash(amount: Long) {
            holds["Cash"] = holds.getValue("Cash") + amount
        }
    }

    private fun live(seed: Int, late: Double) {
        val month = Month(java.util.Random(seed.toLong()).asKotlinRandom(), late).apply { repeat(20) { next() } }
        val accounts = month.opening.entries.mapIndexed { index, (name, taka) ->
            val type = when (name) { "Cash" -> AccountType.CASH; "bKash", "Nagad" -> AccountType.MOBILE_WALLET; else -> AccountType.BANK }
            Account("account$index", name, type, "BDT", taka * 100, "2025-01-01", createdAt = index + 1L)
        }
        var data = LedgerData(accounts = accounts, categories = Edits.starterCategories(1))
        val left = mutableListOf<String>()
        var now = 1_000L
        for (message in month.messages.sortedBy { it.arrives }) {
            // The service centre's time is that of the sending, also when the phone was off.
            val sent = message.at.plusSeconds(8)
            val date = sent.toLocalDate().toString()
            val outcome = SmsImport.receive(data, message.text, ReceivedAt(date, sent.format(DateTimeFormatter.ofPattern("HH:mm"))), Clock(date, sent.format(DateTimeFormatter.ofPattern("HH:mm:ss"))), now = now++, sender = SmsSender(message.sender))
            data = data.withRecords(outcome.records)
            if (outcome == Received.Review || outcome == Received.Ignored) left += message.text
        }
        val ledger = Ledger(data)
        assertEquals(emptyList(), left, "Person $seed: messages left")
        assertEquals(month.holds, accounts.associate { it.name to ledger.balance(it.id, "2026-12-31") / 100 }, "Person $seed: what the accounts hold")
        fun total(type: EntryType) = data.live().transactions.filter { it.type == type }.sumOf { it.amount } / 100
        assertEquals(month.spent to month.earned, total(EntryType.EXPENSE) to total(EntryType.INCOME), "Person $seed: spent and earned")
    }

    @Test
    fun aMonthOfMessagesGivesTheBalancesTheySay() = (1..12).forEach { live(it, late = 0.0) }

    /** The phone was off, or without a signal: every third message comes hours later, after others. */
    @Test
    fun alsoWhenAThirdOfThemComesHoursLate() = (1..12).forEach { live(it, late = 0.33) }
}
