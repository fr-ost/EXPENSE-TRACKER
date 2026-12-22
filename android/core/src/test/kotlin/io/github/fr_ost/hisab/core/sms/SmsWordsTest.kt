package io.github.fr_ost.hisab.core.sms

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TODAY = "2026-09-28"

/** Messages in words the website's reader doesn't know, which `SmsCheck` puts in others for it. */
class SmsWordsTest {
    private fun read(sender: String, text: String): ParsedSms =
        SmsCheck.read(text, TODAY, ReceivedAt(TODAY, "18:00"), SmsSender(sender)).also { assertEquals(text, it.text, "what is kept is the message as it came") }

    private fun ledger(name: String, type: AccountType, opening: Long) = LedgerData(
        accounts = listOf(Account("own", name, type, "BDT", opening, "2025-01-01", createdAt = 1), Account("cash", "Cash", AccountType.CASH, "BDT", 100_000, "2025-01-01", createdAt = 2)),
        categories = Edits.starterCategories(1),
    )

    private fun LedgerData.receive(sender: String, text: String): Pair<Received, LedgerData> =
        SmsImport.receive(this, text, ReceivedAt(TODAY, "18:00"), Clock(TODAY, "18:00:30"), now = 1_000, sender = SmsSender(sender)).let { it to withRecords(it.records) }

    @Test
    fun theCurrentBalanceIsAlsoCalledCB() {
        val texts = mapOf(
            "Your A/C ***1234 Debited (ATM) by Tk 2,000.00 on 28-09-2026 10:15:20. C/B Tk. 12,345.67. NexusPay http://bit.ly/nexuspay" to "DBBL",
            "Dear Sir, Your A/C ***1234 is debited Tk.2,000.00 for ATM on 28/09/26 10:15 AM C/B Tk.12,345.67" to "IBBL",
            "Your Acc. No. ***1234 has been debited by TK 2,000.00 at ATM on 28/09/26. C / B: TK 12,345.67" to "IBBL",
        )
        for ((text, sender) in texts) {
            val said = read(sender, text)
            assertEquals(listOf(200_000L, 1_234_567L), listOf(said.amount, said.balance), text)
            assertEquals(listOf(Direction.DEBIT, "1234", Confidence.HIGH, null), listOf(said.direction, said.accountDigits, said.confidence, said.ignored), text)
            // And so the account holds what the bank says it does.
            val (received, after) = ledger("Bank 1234", AccountType.BANK, 5_000_000).receive(sender, text)
            assertIs<Received.Added>(received, text)
            assertEquals(1_234_567, Ledger(after).balance("own", TODAY), text)
        }
    }

    @Test
    fun anAccountIsAlsoCalledAC() {
        val said = read("AB Bank", "Tk.3,000.00 withdrawn from your AC ***9876 by ATM card on 28/09/2026 at 14:20. Balance: Tk.6,210.45")
        assertEquals(listOf("9876", 300_000L, 621_045L, Direction.DEBIT), listOf(said.accountDigits, said.amount, said.balance, said.direction))
        assertEquals("4567", read("PRIME BANK", "Acc No: 2125***4567 credited with BDT 1,150.00 on 28-SEP-2026. Balance BDT 18,850.00").accountDigits)
        // The cooler of a shop is no account.
        assertNull(read("CityBank", "BDT 45,000.00 debited by your City Bank card at Walton AC 1200 watt on 28-SEP-26. Avl Bal BDT 9,000.00").accountDigits)
    }

    @Test
    fun aBalanceOfAnAccountIsReadToo() {
        val texts = mapOf(
            "Balance of your A/C ***1234 as on 28-SEP-26 is Tk 8,000.50" to "DBBL",
            "Available balance in A/C 1234***1234 is BDT 8,000.50" to "CityBank",
            "Your A/C ***1234 C/B Tk 8,000.50 on 28-09-2026" to "DBBL",
            "Your current balance of A/C No. ***1234 as of 28/09/2026 05:30 PM is BDT 8,000.50." to "EBL",
        )
        for ((text, sender) in texts) {
            val said = read(sender, text)
            assertEquals(listOf(null, 800_050L, "1234"), listOf(said.amount, said.balance, said.accountDigits), text)
            val (received, after) = ledger("Bank 1234", AccountType.BANK, 5_000_000).receive(sender, text)
            assertIs<Received.Balance>(received, text)
            assertEquals(800_050, Ledger(after).balance("own", TODAY), text)
            assertTrue(after.transactions.isEmpty(), text)
        }
    }

    @Test
    fun aPurchaseIsFromAShop() {
        val said = read("EBL", "Dear Customer, Purchase of BDT 1,250.00 from AARONG, DHAKA, BD on 28-SEP-26 at 10:15:20 AM BST by your EBL VISA card 4***1234. Avail. limit BDT 98,750.00. Call 16230")
        assertEquals(listOf("Aarong", 125_000L, "1234", true, null, 9_875_000L), listOf(said.description, said.amount, said.accountDigits, said.isCard, said.balance, said.limit))
        // From an account it stays from an account.
        assertEquals("4567", read("CityBank", "Purchase of BDT 1,250.00 from your A/C ***4567 at SHWAPNO on 28-SEP-26. Avl Bal BDT 9,000.00").accountDigits)
    }

    @Test
    fun moneyAWalletMovedToABankWentOut() {
        val texts = listOf(
            "bKash to Bank transfer of Tk 2,000.00 to CITY BANK A/C 1234***789 successful. Fee Tk 20.00. Balance Tk 8,311.06. TrxID CI541XYZ21 at 28/09/2026 13:15",
            "Tk 2,000.00 transferred to City Bank A/C ***5678 successfully. Fee Tk 20.00. Balance Tk 8,311.06. TrxID CI541XYZ22 at 28/09/2026 14:15",
        )
        for (text in texts) {
            val said = read("bKash", text)
            assertEquals(listOf(Direction.DEBIT, 200_000L, 2_000L, 831_106L, Confidence.HIGH), listOf(said.direction, said.amount, said.fee, said.balance, said.confidence), text)
            assertEquals("bkash", said.provider?.id, text)
        }
        // A bank may say the same to the one who gets the money: nobody knows which, so it waits.
        assertNull(read("MTB", "BDT 10,000.00 has been transferred to A/C ***1122 of BRAC Bank through NPSB on 28-09-2026.").direction)
    }

    /** bKash's own words, with the link it adds and the space it leaves out. */
    @Test
    fun bKashAsItWrites() {
        val received = read("bKash", "You have received Tk 800.00 from 01712345678.Ref rent. Fee Tk 0.00. Balance Tk 1,800.00. TrxID CI541XYZ23 at 28/09/2026 11:00")
        assertEquals(listOf("Received from 01712345678", 80_000L, 180_000L, "CI541XYZ23", "11:00"), listOf(received.description, received.amount, received.balance, received.reference, received.time))
        val cashIn = read("bKash", "Cash In Tk 3,260.00 from 01712345678 successful. Fee Tk 0.00. Balance Tk 4,260.00. TrxID CI541XYZ24 at 28/09/2026 20:19. Download App: https://bKa.sh/8app")
        assertEquals(listOf(Direction.CREDIT, 326_000L, 426_000L, null, Confidence.HIGH), listOf(cashIn.direction, cashIn.amount, cashIn.balance, cashIn.ignored, cashIn.confidence))
        val bank = read("bKash", "You have received deposit from iBanking of Tk 1,000.00 from Eastern Bank Limited Internet Banking. Fee Tk 0.00. Balance Tk 2,000.00. TrxID CI541XYZ25 at 28/09/2026 16:43")
        assertEquals(listOf("Add money from Eastern Bank", 100_000L, 200_000L), listOf(bank.description, bank.amount, bank.balance))
    }

    /** Which account a bank's messages go to is remembered from what was read in them, so in the same words. */
    @Test
    fun theAccountIsRememberedFromTheseWordsToo() {
        val text = "Tk.3,000.00 withdrawn from your AC ***9876 by ATM card on 28/09/2026 at 14:20. AB Bank. Balance: Tk.6,210.45"
        val data = ledger("Everyday", AccountType.BANK, 5_000_000).copy(
            transactions = listOf(Transaction("t", EntryType.EXPENSE, 300_000, TODAY, accountId = "own", description = "ATM withdrawal", notes = text, smsKey = SmsImport.key(text, "0"), createdAt = 5)),
        )
        assertEquals("own", SmsImport.rememberedAccounts(data, TODAY)["abbank:9876"])
    }
}
