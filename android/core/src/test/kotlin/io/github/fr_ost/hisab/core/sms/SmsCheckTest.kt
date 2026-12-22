package io.github.fr_ost.hisab.core.sms

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Transaction
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TODAY = "2026-09-28"

/** Messages the phone receives are only added without a tap when nothing speaks against them. */
class SmsCheckTest {
    private var data = LedgerData(categories = Edits.starterCategories(1))
    private var moment = 10_000L
    private lateinit var cash: String
    private lateinit var bkash: String

    @BeforeTest
    fun accounts() {
        cash = account("Cash", AccountType.CASH, 100_000)
        bkash = account("bKash", AccountType.MOBILE_WALLET, 2_000_000)
    }

    private fun account(name: String, type: AccountType, opening: Long): String {
        val account = Account(Ids.new(), name, type, "BDT", opening, "2025-01-01", createdAt = moment++)
        save(listOf(account))
        return account.id
    }

    private fun save(records: List<Synced>) {
        data = data.withRecords(records)
    }

    private fun receive(sender: String, text: String, time: String = "18:00", trustedFor: String? = null): Received {
        val clock = Clock(TODAY, "$time:30")
        return SmsImport.receive(data, text, ReceivedAt(TODAY, time), clock, now = moment++, sender = SmsSender(sender, trustedFor)).also { save(it.records) }
    }

    private fun item(text: String, sender: String? = null) = SmsImport.build(text, data, TODAY, SmsImport.rememberedAccounts(data, TODAY), sender = sender?.let { SmsSender(it) })

    private fun balance(id: String) = Ledger(data).balance(id, TODAY)

    private fun entries() = data.live().transactions

    @Test
    fun knowsBanksAndWalletsByTheNamesTheyWriteUnder() {
        val names = mapOf(
            "bKash" to "bkash", "BKASH" to "bkash", "16247" to "bkash", "NAGAD" to "nagad", "16216" to "rocket", "DBBL" to "dbbl", "CityBank" to "city", "CITYBANK" to "city",
            "BRAC-BANK" to "brac", "BRACBANK" to "brac", "EBL." to "ebl", "SCBank" to "scb", "StanChart" to "scb", "ISLAMIBANK" to "ibbl", "IBBL" to "ibbl", "SonaliBank" to "sonali",
            "Pubali Bank" to "pubali", "upay" to "upay", "MTB" to "mtb", "UCBL" to "ucb", "BankAsia" to "bankasia", "VM-HSBC" to "hsbc",
        )
        for ((sender, id) in names) assertEquals(id, SmsCheck.providerOf(sender)?.id, sender)
        for (sender in listOf("GP", "Robi", "Daraz", "ABCSchool", "Pathao", "16100", "")) assertNull(SmsCheck.providerOf(sender), sender)
        // Rocket's alerts come under its bank's name.
        assertTrue(SmsCheck.isKnown(SmsSender("DBBL"), Providers.byId("rocket")))
        assertTrue(!SmsCheck.isKnown(SmsSender("bKash"), Providers.byId("nagad")))
        assertTrue(SmsCheck.isKnown(SmsSender("Citizens"), null).not())
        assertTrue(SmsCheck.isKnown(SmsSender("Citizens", "?"), null))
    }

    @Test
    fun offersPlansAndPaymentsCalledOffAreNoTransactions() {
        val nothing = listOf(
            "bKash" to "bKash: Send Money up to Tk 25,000 per month to 5 priyo numbers free of charge",
            "bKash" to "Your bKash payment of Tk 500.00 to Daraz has been cancelled",
            "bKash" to "Your bKash payment of Tk 500.00 to Daraz is pending.",
            "bKash" to "Your bKash payment of Tk 500.00 to Daraz has expired",
            "CityBank" to "Your City Bank loan EMI of BDT 10,000.00 is scheduled to be debited from A/C ***4567 tomorrow",
            "bKash" to "50 taka cashback on payment of Tk 500 at Shwapno with bKash",
            "ABCSchool" to "ABC School: Tk 3,500 received by bKash for student 1234, September.",
            "GP" to "Recharge of Tk 50.00 is successful. Your main account validity is extended",
            "Pathao" to "Your parcel is on the way. COD Tk 1,250",
            "Daraz" to "Your payment of Tk 1,250.00 by bKash is received. TrxID BIU1EF7G8H",
        )
        account("City Bank 4567", AccountType.BANK, 1_000_000)
        for ((sender, text) in nothing) assertEquals(Received.Ignored, receive(sender, text), text)
        assertTrue(entries().isEmpty())
        // Money given back is one, though something was cancelled.
        assertEquals(Received.Review, receive("bKash", "Your payment has been cancelled. Tk 500.00 refunded to your bKash account. Balance Tk 20,500.00. TrxID BIU1EF7G8H at 28/09/2026 12:00"))
    }

    @Test
    fun theDaysAnOfferRunsAreNotWhenSomethingHappened() {
        val offers = listOf(
            "Get 20% cashback up to Tk 100 on payment at SHWAPNO till 31 Dec! Terms apply.",
            "Tk 50 cashback on payment of Tk 500 at Agora until 31/12/2026. bKash",
            "Pay Tk 1,000 at Daraz from 1 Oct to 15 Oct and enjoy Tk 100 bonus. bKash",
            "Eid offer! Payment of Tk 2,000 at Aarong gets 10% cashback, 1-15 October.",
            "Tk 200 discount on payment of Tk 1,500 at Star Tech. Last date 30 Sep 2026",
        )
        for (text in offers) assertEquals(Received.Ignored, receive("bKash", text), text)
        assertTrue(entries().isEmpty())
        // A payment that happened, with an offer in the same message.
        val paid = "Payment of Tk 500.00 to Daraz on 28/09/2026 is successful from your bKash account. Enjoy 10% off till 31 Dec!"
        assertIs<Received.Added>(receive("bKash", paid))
        assertEquals(1, entries().size)
        // The day a bill is due says nothing about whether it was paid.
        val due = receive("bKash", "Tk 1,200.00 paid to Link3 for your bill due on 28/09/2026", "18:05")
        assertEquals(Received.Review, due)
    }

    @Test
    fun aBalanceAnAccountShouldHaveIsntOneItHas() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        val wanted = listOf(
            "Dear customer, please maintain minimum balance of BDT 5,000 in your City Bank A/C ***4567 to avoid charges.",
            "Your City Bank A/C ***4567 is below the minimum balance of BDT 5,000.",
            "City Bank: an average balance BDT 25,000 is required in A/C ***4567.",
            "City Bank: keep balance Tk 500 for auto pay in A/C ***4567",
        )
        for (text in wanted) {
            receive("CityBank", text)
            assertEquals(1_000_000, balance(bank), text)
        }
        assertTrue(data.live().checkpoints.isEmpty())
        // The charge for it, with what the account really holds beside it.
        val charged = receive("CityBank", "BDT 230.00 debited from A/C ***4567 on 28-SEP-26 for not maintaining minimum balance of BDT 5,000.00. Avl Bal BDT 9,770.00")
        assertIs<Received.Added>(charged)
        assertEquals(977_000, balance(bank))
    }

    @Test
    fun safetyFootersDontHideATransaction() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        val texts = listOf(
            "BDT 5,000.00 has been debited from your City Bank A/C ***4567 on 28-SEP-26 at Shwapno. Never share your OTP, PIN or password with anyone.",
            "BDT 100.00 debited from your City Bank A/C ***4567 on 28-SEP-26 at Agora. If unable to recognise this transaction call 16234",
            "BDT 50.00 debited from your City Bank A/C ***4567 on 28-SEP-26 at Unimart. For statement visit www.citybank.com.bd",
        )
        for (text in texts) assertIs<Received.Added>(receive("CityBank", text), text)
        assertEquals(1_000_000L - 500_000 - 10_000 - 5_000, balance(bank))
        // A loan paid out names the day it is due back: it waits instead of vanishing.
        assertEquals(Received.Review, receive("bKash", "Loan Tk 5,000.00 disbursed to your bKash account. Balance Tk 25,000.00. Due date 28/12/2026. TrxID BIU1EF7G8H at 28/09/2026 12:00"))
        // A code is a code.
        assertEquals(Received.Ignored, receive("CityBank", "Your OTP is 123456 for BDT 500.00 at Daraz. Never share your OTP with anyone."))
    }

    @Test
    fun aMessageAboutAnotherAccountWaits() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        val card = "BDT 1,200.00 spent on your City Bank American Express Card ****9988 at SHWAPNO on 28-SEP-26. Available limit BDT 45,000.00"
        assertEquals(Received.Review, receive("CityBank", card))
        assertEquals(Received.Review, receive("CityBank", "City Bank: BDT 900.00 debited from A/C ***8899 on 28-SEP-26. Balance BDT 100.00"))
        assertEquals(1_000_000, balance(bank))
        assertEquals(listOf("It is about a card ending 9988. Is that City Bank 4567?"), item(card).doubts)

        // The person files it there; the next one with those digits goes there by itself.
        assertEquals(SmsStatus.ADDED, SmsImport.add(data, item(card), Clock(TODAY, "18:10:00"), now = moment++).also { save(it.records) }.status)
        assertIs<Received.Added>(receive("CityBank", card.replace("1,200", "300").replace("SHWAPNO", "AGORA")))
    }

    @Test
    fun withTwoWalletsOfOneKindEachMessageWaits() {
        account("bKash (Robi)", AccountType.MOBILE_WALLET, 50_000)
        val text = "Payment Tk 350.00 to Daraz (01712345678) successful. Balance Tk 150.00. TrxID BIU1EF7G8H at 28/09/2026 12:00"
        assertEquals(Received.Review, receive("bKash", text))
        // Filed on one of them, the other's next message still isn't taken for it.
        val chosen = item(text).let { it.copy(draft = it.draft.copy(accountId = bkash)) }
        save(SmsImport.add(data, chosen, Clock(TODAY, "12:05:00"), now = moment++).records)
        assertEquals(Received.Review, receive("bKash", text.replace("350.00", "62.00").replace("150.00", "88.00").replace("BIU1EF7G8H", "BIU1EF7G9J")))
        assertEquals(15_000, balance(bkash))
    }

    /** The message doesn't name its bank, only its sender does; the entry made from it keeps the message alone. */
    @Test
    fun whichOfTwoAccountsAtOneBankIsAskedOnlyOnce() {
        val salary = account("Salary", AccountType.BANK, 1_000_000)
        val savings = account("City Bank savings", AccountType.BANK, 1_000_000)
        val mine = account("City Bank DPS", AccountType.BANK, 1_000_000)
        fun paid(amount: Int, digits: String) = "BDT $amount.00 has been debited from your A/C ***$digits on 28-SEP-26. Avl Bal BDT 9,000.00"
        for ((digits, own) in listOf("4567" to savings, "8899" to salary)) {
            assertEquals(Received.Review, receive("CityBank", paid(100, digits)))
            val item = item(paid(100, digits), "CityBank").let { it.copy(draft = it.draft.copy(accountId = own)) }
            save(SmsImport.add(data, item, Clock(TODAY, "18:00:00"), now = moment++).records)
            assertIs<Received.Added>(receive("CityBank", paid(200, digits)), "Now it is known whose A/C $digits is")
            assertEquals(2, entries().count { it.accountId == own })
            assertEquals(emptyList(), item(paid(300, digits), "CityBank").doubts)
        }
        // By turns: neither is taken for the other, whichever was the last.
        for ((amount, digits, own) in listOf(Triple(610, "4567", savings), Triple(620, "8899", salary), Triple(630, "4567", savings))) {
            assertIs<Received.Added>(receive("CityBank", paid(amount, digits)))
            assertEquals(own, entries().single { it.amount == amount * 100L }.accountId, "A/C $digits")
        }
        assertEquals(0, entries().count { it.accountId == mine })

        // Another bank's account can end in the same digits: its name says that it is another bank's.
        val eastern = account("EBL", AccountType.BANK, 1_000_000)
        val other = item(paid(400, "4567"), "EBL")
        assertEquals(eastern, other.draft.accountId)
        assertEquals(Received.Review, receive("DBBL", paid(500, "4567")), "No account at that bank")
    }

    /** What was bought at the same shop before may have been paid in cash: that says nothing about whose message this is. */
    @Test
    fun theLastEntryLikeItDoesntSayWhichAccountAMessageIsAbout() {
        fun paid(by: String) = "BDT 950.00 debited $by at SHWAPNO on 28-SEP-26. Avl Bal BDT 9,050.00"
        val shop = SmsImport.build(paid("from A/C ***4567"), data, TODAY, emptyMap(), sender = SmsSender("CityBank")).draft
        save(listOf(Transaction(Ids.new(), EntryType.EXPENSE, 40_000, "2026-09-20", accountId = cash, categoryId = shop.categoryId, scope = shop.scope, description = shop.description, createdAt = 1)))
        // No account at that bank yet.
        assertEquals(Received.Review, receive("CityBank", paid("from A/C ***4567")))
        assertEquals(listOf("It is about an account ending 4567. Is that Cash?"), item(paid("from A/C ***4567"), "CityBank").doubts)
        assertEquals(Received.Review, receive("CityBank", paid("from your account")))
        assertEquals(listOf("It doesn't say which account it is about. Is it Cash?"), item(paid("from your account"), "CityBank").doubts)
        assertEquals(100_000 - 40_000, balance(cash), "Nor has it the bank's balance now")
        // With one there is no question.
        account("City Bank", AccountType.BANK, 1_000_000)
        assertIs<Received.Added>(receive("CityBank", paid("from A/C ***4567")))
        assertEquals(905_000, balance(entries().first { it.amount == 95_000L }.accountId))
    }

    @Test
    fun anAccountKnownByItsNumberIsntTakenForAnotherAtTheSameBank() {
        val bank = account("City Bank", AccountType.BANK, 1_000_000)
        fun paid(amount: Int, digits: String) = "City Bank: BDT $amount.00 debited from A/C $digits on 28-SEP-26. Avl Bal BDT 9,000.00"
        assertIs<Received.Added>(receive("CityBank", paid(100, "***4567")))
        // The same number, written longer or shorter.
        assertIs<Received.Added>(receive("CityBank", paid(200, "**567")))
        assertIs<Received.Added>(receive("CityBank", paid(300, "***34567")))
        assertEquals(Received.Review, receive("CityBank", paid(400, "***8899")))
        val other = item(paid(400, "***8899"), "CityBank")
        assertEquals(listOf("It is about an account ending 8899. Is that City Bank?"), other.doubts)
        // Told that it is (a new number for the old account), it needn't ask again.
        save(SmsImport.add(data, other, Clock(TODAY, "18:00:00"), now = moment++).records)
        assertIs<Received.Added>(receive("CityBank", paid(500, "***8899")))
        assertEquals(5, entries().count { it.accountId == bank })
    }

    @Test
    fun aSenderHisabDoesntKnowWaitsUntilThePersonHasAddedOne() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        val text = "BDT 500.00 debited from your City Bank A/C ***4567 on 28-SEP-26. Avl Bal BDT 9,500.00"
        assertEquals(Received.Review, receive("16999", text))
        assertEquals(listOf("Hisab hasn't added a message from “16999” before."), item(text, "16999").doubts)
        assertEquals(1_000_000, balance(bank))
        assertIs<Received.Added>(receive("16999", text, trustedFor = "city"))
        assertEquals(950_000, balance(bank))
        // Trusted for one bank, not for whatever it writes about.
        assertEquals(Received.Review, receive("16999", "Payment Tk 350.00 to Daraz successful. Balance Tk 150.00. TrxID BIU1EF7G8H at 28/09/2026 12:00", trustedFor = "city"))
        // A balance is only taken from the bank or wallet itself.
        assertEquals(Received.Review, receive("16999", "Your bKash account balance is Tk 8,000.00."))
        assertIs<Received.Balance>(receive("bKash", "Your bKash account balance is Tk 8,000.00."))
    }

    @Test
    fun theSenderSaysWhichBankWhenTheMessageDoesnt() {
        val bank = account("City Bank", AccountType.BANK, 1_000_000)
        assertIs<Received.Added>(receive("CityBank", "BDT 500.00 debited from A/C ***4567 on 28-SEP-26. Avl Bal BDT 9,500.00"))
        assertEquals(950_000, balance(bank))
        // Money sent to the person's own bKash: the bank's message names only the other side.
        assertIs<Received.Added>(receive("CityBank", "BDT 1,000.00 debited from A/C ***4567 for transfer to bKash on 28-SEP-26 at 14:00. Avl Bal BDT 8,500.00"))
        val transfer = entries().single { it.type == EntryType.TRANSFER }
        assertEquals(bank to bkash, transfer.accountId to transfer.toAccountId)
    }

    @Test
    fun bothSidesOfAnOwnTransferBecomeOne() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        // The bank's message comes first and can only say that money came in.
        assertIs<Received.Added>(receive("CityBank", "BDT 5,000.00 credited to your City Bank A/C ***4567 on 28-SEP-26 at 14:30. Avl Bal BDT 15,000.00", "14:30"))
        assertEquals(EntryType.INCOME, entries().single().type)

        // bKash's says where from: the same amount is recorded, so it waits.
        val sent = "Bank transfer Tk 5,000.00 to City Bank A/C 4567 successful. Fee Tk 62.50. Balance Tk 14,937.50. TrxID BIU1EF7G8H at 28/09/2026 14:31"
        assertEquals(Received.Review, receive("bKash", sent, "14:32"))
        val waiting = item(sent, "bKash")
        assertEquals(EntryType.TRANSFER, waiting.draft.type)
        val clock = Clock(TODAY, "18:30:00")
        val asked = SmsImport.add(data, waiting, clock, now = moment++)
        assertEquals(SmsStatus.DUPLICATE, asked.status)
        val income = asked.similar!!.id
        assertTrue(SmsImport.joins(data, waiting, income))

        val linked = SmsImport.add(data, waiting, clock, sameAs = income, now = moment++).also { save(it.records) }
        assertEquals(SmsStatus.EXISTS to true, linked.status to linked.balanceSaved)
        val transfer = entries().single { it.type == EntryType.TRANSFER }
        assertEquals(Triple(income, bkash, bank), Triple(transfer.id, transfer.accountId, transfer.toAccountId))
        assertNull(transfer.categoryId)
        assertEquals("14:30", transfer.time)
        // What it cost is spending; nothing is income any more.
        assertEquals(listOf(6_250L), entries().filter { it.type == EntryType.EXPENSE }.map { it.amount })
        assertTrue(entries().none { it.type == EntryType.INCOME })
        assertEquals(1_500_000L to 1_493_750L, balance(bank) to balance(bkash))
    }

    @Test
    fun theOtherSidesMessageOfATransferChangesNothingButItsBalance() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        assertIs<Received.Added>(receive("CityBank", "BDT 2,000.00 debited from your City Bank A/C ***4567 to bKash on 28-SEP-26 at 14:30. Avl Bal BDT 8,000.00", "14:30"))
        assertEquals(EntryType.TRANSFER, entries().single().type)
        val arrived = receive("bKash", "Add Money Tk 2,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 22,000.00. TrxID BIU1EF7G8H at 28/09/2026 14:31", "14:31")
        assertIs<Received.Exists>(arrived)
        assertEquals(1, entries().size)
        assertEquals(800_000L to 2_200_000L, balance(bank) to balance(bkash))
        // The same amount again hours later is another transfer, or a mistake: the person says.
        assertEquals(Received.Review, receive("bKash", "Add Money Tk 2,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 24,000.00. TrxID BIU1EF7G9J at 28/09/2026 17:31", "17:31"))
    }

    /** Each time Hisab is opened it reads once more what came since the last time, also after an Undo on the notification. */
    @Test
    fun aDeletedTransferIsBroughtBackByNeitherOfItsMessages() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        val fromBank = "BDT 2,000.00 debited from your City Bank A/C ***4567 to bKash on 28-SEP-26 at 14:30. Avl Bal BDT 8,000.00"
        val fromWallet = "Add Money Tk 2,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 22,000.00. TrxID BIU1EF7G8H at 28/09/2026 14:31"
        val added = assertIs<Received.Added>(receive("CityBank", fromBank, "14:30"))
        assertIs<Received.Exists>(receive("bKash", fromWallet, "14:31"))
        assertEquals(added.ids, entries().map { it.id })
        assertEquals(800_000L to 2_200_000L, balance(bank) to balance(bkash))

        save(Edits.deleteTransaction(data, added.ids.single()))
        assertIs<Received.Exists>(receive("CityBank", fromBank, "14:30"))
        assertIs<Received.Exists>(receive("bKash", fromWallet, "14:31"))
        assertEquals(emptyList(), entries().map { it.description })

        // By hand it can still be added, like any message whose entry was deleted.
        val again = item(fromWallet, "bKash")
        assertEquals(SmsStatus.READY, again.status)
        assertEquals(SmsStatus.ADDED, SmsImport.add(data, again, Clock(TODAY, "18:30:00"), now = moment++).also { save(it.records) }.status)
        assertEquals(EntryType.TRANSFER, entries().single().type)
    }

    /** What a message reported goes with its entry, and a transfer can have two of them. */
    @Test
    fun aDeletedTransferTakesTheBalancesOfBothItsMessagesAlong() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        val added = assertIs<Received.Added>(receive("CityBank", "BDT 2,000.00 debited from your City Bank A/C ***4567 to bKash on 28-SEP-26 at 14:30. Avl Bal BDT 8,000.00", "14:30"))
        assertIs<Received.Exists>(receive("bKash", "Add Money Tk 2,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 22,000.00. TrxID BIU1EF7G8H at 28/09/2026 14:31", "14:31"))
        assertEquals(800_000L to 2_200_000L, balance(bank) to balance(bkash))
        val without = Ledger(data.withRecords(Edits.deleteTransaction(data, added.ids.single())))
        assertEquals(1_000_000L to 2_000_000L, without.balance(bank, TODAY) to without.balance(bkash, TODAY))

        // Another message of bKash's, of the same minute: the balance in it belongs to an entry of its own.
        assertIs<Received.Added>(receive("bKash", "You have received Tk 500.00 from 01712345678. Fee Tk 0.00. Balance Tk 22,500.00. TrxID BIR7ZX2T1B at 28/09/2026 14:30", "14:32"))
        save(Edits.deleteTransaction(data, added.ids.single()))
        assertEquals(1_000_000L to 2_250_000L, balance(bank) to balance(bkash))
    }

    @Test
    fun whatASecondMessageSaysItCostStaysWhenTheTransferIsDeleted() {
        val bank = account("City Bank 4567", AccountType.BANK, 1_000_000)
        val transfer = assertIs<Received.Added>(receive("CityBank", "BDT 5,000.00 credited to your City Bank A/C ***4567 on 28-SEP-26 at 14:30. Avl Bal BDT 15,000.00", "14:30")).ids.single()
        val sent = item("Bank transfer Tk 5,000.00 to City Bank A/C 4567 successful. Fee Tk 62.50. Balance Tk 14,937.50. TrxID BIU1EF7G8H at 28/09/2026 14:31", "bKash")
        save(SmsImport.add(data, sent, Clock(TODAY, "18:30:00"), sameAs = transfer, now = moment++).records)
        assertEquals(1_500_000L to 1_493_750L, balance(bank) to balance(bkash))
        save(Edits.deleteTransaction(data, transfer))
        assertEquals(listOf(6_250L), entries().map { it.amount })
        assertEquals(1_000_000L to 1_993_750L, balance(bank) to balance(bkash))
    }

    @Test
    fun hundredsOfEmptyLinesDontKeepItBusy() {
        val started = System.nanoTime()
        SmsParser.parse("Tk 100 debited from a/c" + "\n".repeat(1_900) + "x", TODAY)
        SmsParser.parse("Tk 100 debited from a/c" + "\u2028 ".repeat(900) + "x", TODAY)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2_000)
        // Two in a row still separate what they separated.
        assertNotNull(SmsParser.parse("Tk 100 debited\n\n\n\nBalance Tk 50", TODAY).balance)
    }
}
