package io.github.fr_ost.hisab.core.sms

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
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

private const val TODAY = "2026-12-22"

/** What banks, cards and wallets send in a month, and what a careful person writes down of it. */
class SmsEverydayTest {
    private var data = LedgerData(categories = Edits.starterCategories(1))
    private var moment = 10_000L
    private lateinit var cash: String
    private lateinit var bkash: String
    private lateinit var nagad: String
    private lateinit var city: String
    private lateinit var brac: String
    private lateinit var card: String

    @BeforeTest
    fun accounts() {
        cash = account("Cash", AccountType.CASH, 1_000_000)
        bkash = account("bKash", AccountType.MOBILE_WALLET, 2_000_000)
        nagad = account("Nagad", AccountType.MOBILE_WALLET, 500_000)
        account("Rocket", AccountType.MOBILE_WALLET, 500_000)
        city = account("City Bank 4567", AccountType.BANK, 30_000_000)
        brac = account("BRAC Bank", AccountType.BANK, 5_000_000)
        account("DBBL 8899", AccountType.BANK, 5_000_000)
        card = account("City Card 1234", AccountType.CARD, 0)
    }

    private fun account(name: String, type: AccountType, opening: Long): String {
        val account = Account(Ids.new(), name, type, "BDT", opening, "2025-01-01", createdAt = moment++)
        save(listOf(account))
        return account.id
    }

    private fun save(records: List<Synced>) {
        data = data.withRecords(records)
    }

    private fun read(sender: String, text: String, time: String = "14:30", date: String = TODAY): Received =
        SmsImport.receive(data, text, ReceivedAt(date, time), Clock(date, "$time:30"), now = moment++, sender = SmsSender(sender))

    private fun receive(sender: String, text: String, time: String = "14:30", date: String = TODAY): Received = read(sender, text, time, date).also { save(it.records) }

    private fun item(sender: String, text: String) = SmsImport.build(text, data, TODAY, SmsImport.rememberedAccounts(data, TODAY), sender = SmsSender(sender))

    /** Add a message that waits, as the person files it on Import SMS. */
    private fun add(sender: String, text: String, change: SmsDraft.() -> SmsDraft = { this }) {
        val item = item(sender, text)
        val result = SmsImport.add(data, item.copy(draft = item.draft.change()), Clock(TODAY, "14:30:00"), allowDuplicate = true, now = moment++)
        assertEquals(SmsStatus.ADDED, result.status, result.error)
        save(result.records)
    }

    private fun balance(id: String, date: String = TODAY) = Ledger(data).balance(id, date)

    /** What becomes of a message, as its notification or its card on Import SMS says it. */
    private fun outcome(sender: String, text: String): String = when (val outcome = read(sender, text)) {
        is Received.Added -> "${outcome.title} | ${outcome.detail}"
        is Received.Balance -> "${outcome.title} | ${outcome.detail}"
        is Received.Exists -> "known"
        Received.Review -> "waits: " + item(sender, text).let { it.issues + it.doubts }.joinToString(" ")
        Received.Ignored -> "left"
    }

    private fun assertOutcomes(vararg messages: Triple<String, String, String>) {
        val wrong = messages.mapNotNull { (sender, text, expected) -> outcome(sender, text).takeIf { it != expected }?.let { "$text\n    expected: $expected\n    got:      $it" } }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n", "\n"))
    }

    private fun assertLeft(vararg messages: Pair<String, String>) = assertOutcomes(*messages.map { (sender, text) -> Triple(sender, text, "left") }.toTypedArray())

    // ---- Nothing happened --------------------------------------------------------

    @Test
    fun walletsAdvertsAreLeft() = assertLeft(
        "bKash" to "Get 20% cashback up to Tk 100 on payment at SHWAPNO till 31 Dec! Terms apply. https://bka.sh/shwapno",
        "bKash" to "Recharge Tk 50 or more from bKash App & get Tk 10 cashback! Offer valid till 31 Dec. Details: https://bka.sh/mr10",
        "bKash" to "Add Money Tk 1,000 from your VISA/Mastercard to bKash and get Tk 50 bonus. Till 31 December. bka.sh/addmoney",
        "bKash" to "Send Money to 5 Priyo numbers for FREE! Send up to Tk 25,000 every month. Set Priyo numbers now from bKash App.",
        "bKash" to "You are eligible for City Bank Loan of Tk 20,000 in bKash App! No paperwork. Take loan now: https://bka.sh/loan",
        "bKash" to "Start saving from only Tk 500 per month with bKash Savings! Get attractive interest. https://bka.sh/savings",
        "bKash" to "Pay electricity bill with bKash & get Tk 25 cashback on first bill payment. Pay now!",
        "bKash" to "Refer a friend to bKash and earn Tk 100! Your friend gets Tk 150 too. Refer now from the App.",
        "bKash" to "Cash Out at only Tk 14.90 per thousand from Priyo Agent number up to Tk 50,000 per month!",
        "bKash" to "Your Tk 50 cashback is waiting! Make a payment of Tk 500 at any Agora outlet today to receive it.",
        "bKash" to "Buy movie tickets of Tk 700 at Star Cineplex with bKash payment and get Tk 100 back instantly!",
        "bKash" to "Congratulations! You have received a coupon of Tk 100. Use it on payment of Tk 500 at Aarong before 31 Dec.",
        "bKash" to "Now you can Cash Out Tk 30,000 per day and Tk 2,00,000 per month from your bKash account.",
        "NAGAD" to "Nagad e Tk 1000 Add Money korle paben Tk 30 bonus! Offer 31 December porjonto.",
        "NAGAD" to "Win a BMW! Pay Tk 500 or more with Nagad at any merchant and be the lucky winner.",
        "16216" to "Rocket: Cash-in Tk 1,000 from any DBBL Fast Track and get Tk 20 airtime. Campaign: 15 Dec - 15 Jan.",
        "UCB" to "Upay Offer: Bill payment e Tk 50 cashback! Offer cholbe 25/12/2026 porjonto.",
        "bKash" to "বিকাশ পেমেন্টে স্বপ্ন-তে ২০% ক্যাশব্যাক, সর্বোচ্চ ১০০ টাকা! অফার ৩১ ডিসেম্বর পর্যন্ত। বিস্তারিত: https://bka.sh/shwapno",
        "bKash" to "৫০ টাকা মোবাইল রিচার্জে ১০ টাকা ক্যাশব্যাক! এখনই বিকাশ অ্যাপ থেকে রিচার্জ করুন।",
        "bKash" to "কার্ড থেকে বিকাশ-এ ১,০০০ টাকা অ্যাড মানি করলেই ৫০ টাকা বোনাস। অফারটি চলবে ৩১ ডিসেম্বর পর্যন্ত।",
        "bKash" to "প্রিয় গ্রাহক, আপনি পাচ্ছেন ২০,০০০ টাকা পর্যন্ত সিটি ব্যাংক লোন! এখনই বিকাশ অ্যাপ থেকে লোন নিন।",
        "bKash" to "মাসে মাত্র ৫০০ টাকা জমা করে শুরু করুন বিকাশ সেভিংস। দেখুন: https://bka.sh/savings",
        "bKash" to "বিদ্যুৎ বিল পরিশোধ করুন বিকাশ-এ আর জিতে নিন ১০০ টাকা কুপন! শর্ত প্রযোজ্য।",
        "bKash" to "৫টি প্রিয় নাম্বারে মাসে ২৫,০০০ টাকা পর্যন্ত সেন্ড মানি একদম ফ্রি!",
        "bKash" to "আজই ৩০০ টাকার পেমেন্ট করলে পাচ্ছেন ৩০ টাকা ইনস্ট্যান্ট ক্যাশব্যাক, সকল আউটলেটে।",
        "NAGAD" to "নগদ-এ ২০ টাকা রিচার্জে ২০ টাকা ক্যাশব্যাক! নতুন গ্রাহকদের জন্য। ডায়াল *167#",
        "NAGAD" to "ঈদ অফার! নগদে ১,০০০ টাকা পেমেন্ট করলেই ১০% ক্যাশব্যাক। ১ থেকে ১৫ জানুয়ারি।",
    )

    /** They know which card or account it is, and the day the offer runs or the purchase was made. */
    @Test
    fun banksAdvertsAndNoticesAreLeft() = assertLeft(
        "CITYBANK" to "Enjoy 0% EMI up to 36 months at Star Tech on purchase of BDT 10,000 or above with City Bank Amex Cards till 31 Dec 2026. T&C apply.",
        "CITYBANK" to "Buy 1 Get 1 dinner buffet at The Westin (BDT 6,500 net) with City Bank Amex Platinum. For reservation call 16234.",
        "CITYBANK" to "Dear Cardmember, spend BDT 25,000 by 31 December and get BDT 1,500 cashback in your card account.",
        "CITYBANK" to "Get 9.5% interest on City Bank FDR of BDT 1,00,000 or more for 6 months. Visit your nearest branch.",
        "BRACBANK" to "BRAC Bank Personal Loan up to BDT 20,00,000 at attractive interest rate. SMS LOAN to 16221.",
        "EBL" to "EBL Cardholders! Flat BDT 500 discount on purchase of BDT 3,000 at Daraz using code EBL500. 20-25 December.",
        "BRACBANK" to "Open a DPS of BDT 2,000/month on Astha App and be a lakhpati in 3 years! Download Astha now.",
        "CITYBANK" to "Celebrate Victory Day with City Bank! 16% savings on 16 December 2026 at 100+ outlets on minimum purchase of BDT 1,600.",
        "DBBL" to "Nexus Pay users: pay Tk 1,000 by QR at Bata, Apex, Lotto and get Tk 150 cashback. 1 December to 31 December 2026.",
        "CITYBANK" to "Pay your child's school fee of BDT 5,000 or more with City Bank card & get BDT 250 cashback credited to your card within 45 days.",
        "CITYBANK" to "You have 12,500 MR points worth BDT 2,500. Redeem before 31-DEC-26 at Aarong, Daraz or pay your annual fee.",
        "CITYBANK" to "Enjoy 15% discount on purchase of BDT 3,000 at Aarong with your City Bank Card ending 1234.",
        "CITYBANK" to "Spend BDT 25,000 with your Card ending 1234 by 31 December. Get BDT 1,500 cashback!",
        "CITYBANK" to "Dear Customer, a pre-approved loan of BDT 5,00,000 is ready for your A/C ***4567. Call 16234 to receive it today.",
        // Paid once, asked to pay it in parts: nothing is spent again.
        "CITYBANK" to "Your purchase of BDT 15,000.00 at STAR TECH on 20-DEC-26 with card ***1234 can be converted to 0% EMI. Call 16234.",
        "CITYBANK" to "Convert your BDT 15,000 purchase at STAR TECH on Card ***1234 into 12 easy EMIs. Reply YES to 16234.",
        "CITYBANK" to "Your purchase of BDT 15,000.00 at STAR TECH with card ***1234 has been converted to 12 months EMI on 22-DEC-26.",
        // A limit is no money, and a fee, a bill or an instalment to come isn't paid.
        "CITYBANK" to "Congratulations! Credit limit of your City Bank Card ***1234 has been increased to BDT 2,00,000 on 22-DEC-26.",
        "CITYBANK" to "Your credit limit has been enhanced by BDT 50,000. New limit BDT 2,00,000 for Card ***1234.",
        "CITYBANK" to "From 01 January 2027 the charge for SMS alert will be BDT 200 per year plus VAT.",
        "CITYBANK" to "Your new City Bank Debit Card ***1234 has been dispatched. Annual fee BDT 575 applies.",
        "CITYBANK" to "Your City Bank Amex Card ***1234 statement is ready. Total due BDT 12,345.67. Minimum due BDT 617.28. Payment due date 05-JAN-27.",
        "bKash" to "Your City Bank Loan installment of Tk 1,700.00 is due on 25/12/2026. Keep sufficient balance in your bKash account.",
        "bKash" to "Tomorrow Tk 500.00 will be deducted from your bKash account for savings installment. Please keep enough balance.",
        "bKash" to "আপনার ৳500.00 বিল পরিশোধ করুন ২৫/১২/২০২৬ তারিখের মধ্যে।",
        // Somebody asks for money.
        "bKash" to "01711112222 has requested Tk 500.00 from you. Ref: lunch. Open the bKash App to Send Money or decline the request.",
        "bKash" to "Money Request: Tk 1,200.00 from RAHIM (01711112222). To pay tap https://bka.sh/rm",
        "CITYBANK" to "Your passport endorsement of USD 500.00 on Card ***1234 has been completed on 22-DEC-26.",
    )

    @Test
    fun paymentsThatFailedAreLeftAlsoInBangla() = assertLeft(
        "bKash" to "Your payment of Tk 500.00 to DARAZ has failed due to insufficient balance. Please try again.",
        "CITYBANK" to "Transaction of BDT 1,250.00 at DARAZ on your City Bank Card ***1234 was declined on 22-DEC-26 due to insufficient limit.",
        "bKash" to "01811112222 নম্বরে ৳500.00 পাঠানো সফল হয়নি। ব্যালেন্স ৳20,000.00। TrxID CLM7AB2CD1 at 22/12/2026 14:30",
        "bKash" to "আপনার ৳500.00 বিল পরিশোধ ব্যর্থ হয়েছে। ব্যালেন্স ৳20,000.00। 22/12/2026 14:30",
        "CITYBANK" to "Your cheque no 1234567 of BDT 50,000.00 drawn on A/C ***4567 has been returned due to insufficient fund on 22-DEC-26.",
        // A cheque on its way: whether it is paid, another message says.
        "CITYBANK" to "Cheque no 7654321 of BDT 15,000.00 deposited to your A/C ***4567 on 22-DEC-26 is sent for clearing.",
        "CITYBANK" to "Dear Customer, cheque no 1234567 for BDT 50,000.00 has been presented for payment on 22-DEC-26 against A/C ***4567. Call 16234 if not issued by you.",
    )

    @Test
    fun aChequeThatWasPresentedAndPaidIsSpent() = assertOutcomes(
        Triple("CITYBANK", "Cheque no 1234567 for BDT 50,000.00 presented for payment on 22-DEC-26 has been paid from A/C ***4567. Avl Bal BDT 2,50,000.00", "Spent ৳50,000 · Payment | City Bank 4567 · balance ৳2,50,000"),
    )

    /** Phone companies talk about airtime, shops about what the bank tells of itself. */
    @Test
    fun whatIsNotAboutAnAccountIsLeft() = assertLeft(
        "GP" to "Your main balance is Tk 23.50. Validity 31/01/2027.",
        "Robi" to "Dear Customer, you have received Tk 50 emergency balance. Your current balance is Tk 51.20.",
        "Banglalink" to "Recharge of Tk 100 successful. Current balance Tk 120.50.",
        "Airtel" to "Tk 49 pack purchased. Your balance is Tk 12.10.",
        "121" to "Your account balance is Tk 5.12.",
        "GP" to "You have recharged Tk 100.00 successfully. Your main balance is Tk 112.35. Valid till 21/01/2027.",
        "DESCO" to "Your DESCO bill for Nov 2026 is Tk 2,345.00. Last date of payment 28/12/2026. A/C 12345678",
        "Daraz" to "Your order 123456789 of Tk 1,250 has been shipped. Pay cash on delivery.",
        "RAHIM" to "Send me Tk 500 or I will tell everyone lol",
        "FRIENDSHOP" to "Your payment of Tk 500 has been received. Thanks, Friend Shop.",
        // Called like a bank, and none.
        "BRACU" to "Your payment of Tk 15,000.00 for Fall 2026 has been received on 22-12-2026. BRAC University",
        "SonaliLife" to "Tk 5,000.00 received on 22-12-2026 for policy no 12345678. Thank you.",
        "MeghnaLife" to "Premium Tk 5,000.00 deposited on 22-12-2026. Policy 12345678.",
    )

    @Test
    fun aBankIsKnownWhateverStandsBehindItsName() {
        for ((sender, id) in listOf("BRACBANK" to "brac", "BRAC" to "brac", "BRACBankPLC" to "brac", "PrimeBank" to "prime", "Sonali Bank" to "sonali", "SonaliBankPLC" to "sonali", "UCBL" to "ucb", "MeghnaBank" to "meghna", "bKashOffer" to "bkash")) {
            assertEquals(id, SmsCheck.providerOf(sender)?.id, sender)
        }
        for (sender in listOf("BRACU", "BRAC University", "BRACNet", "PrimeU", "Southeast University", "SonaliLife", "Sonali Life", "MeghnaLife", "Meghna Group", "UttaraUniv", "PADMALIFE")) assertNull(SmsCheck.providerOf(sender), sender)
    }

    @Test
    fun aCodeIsACodeWithWhateverAmountBesideIt() {
        val codes = listOf(
            "482913 is your OTP for BDT 1,250.00 at DARAZ with City Bank Card ***1234. Valid for 3 minutes. Do not share with anyone.",
            "Your OTP is 482913, do not share it with anyone. Amount BDT 1,250.00 at DARAZ, card ending 1234.",
            "Do not share OTP 482913 with anyone. Purchase of BDT 1,250.00 at DARAZ with City Bank card ending 1234.",
            "Use code 482913 to complete your payment of BDT 1,250.00 at DARAZ with card ending 1234. Valid for 3 min.",
            "482913 is your authorization code for BDT 1,250.00 at DARAZ on card 1234.",
            "Your TAC is 482913 for fund transfer of BDT 5,000.00 from A/C ***4567.",
            "Your one-time password for BDT 1,250.00 at DARAZ on 22-DEC-26 is 482913.",
            "আপনার বিকাশ কোড 482913। DARAZ-এ ৳1,250.00 পেমেন্ট করতে কোডটি ব্যবহার করুন। কাউকে বলবেন না।",
        )
        for (text in codes) {
            assertTrue(SmsCheck.givesCode(text), text)
            assertEquals("left", outcome("CITYBANK", text), text)
        }
        // The number a shop's terminal prints is none, nor is a warning.
        val none = listOf(
            "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 22-DEC-26. Approval code 482913." to "Spent ৳1,250 · Daraz | City Card 1234",
            "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 22-DEC-26, verified by OTP." to "Spent ৳1,250 · Daraz | City Card 1234",
        )
        for ((text, expected) in none) {
            assertTrue(!SmsCheck.givesCode(text), text)
            assertEquals(expected, outcome("CITYBANK", text), text)
        }
    }

    // ---- It happened, whatever else the message says ---------------------------------

    @Test
    fun anOfferBesideARealAlertTakesNothingFromIt() = assertOutcomes(
        Triple("bKash", "Payment of Tk 500.00 to Daraz on 22-12-2026 is successful from your bKash account. Enjoy 10% off till 31 Dec!", "Spent ৳500 · Daraz | bKash"),
        Triple("bKash", "Payment of Tk 500.00 to DARAZ is successful. Balance Tk 19,500.00. TrxID CLM5AB2CD1 at 22/12/2026 14:30. Get 10% cashback at Aarong! Offer till 31 Dec. bka.sh/aarong", "Spent ৳500 · Daraz | bKash · balance ৳19,500"),
        // An offer has a kind of its own: it was no cash out, no recharge and no add money.
        Triple("bKash", "Payment of Tk 500.00 to DARAZ is successful. Balance Tk 19,500.00. TrxID CLM8AB2CD1 at 22/12/2026 14:30. Now Cash Out at Tk 14.90 per thousand from Priyo agent!", "Spent ৳500 · Daraz | bKash · balance ৳19,500"),
        Triple("bKash", "Payment of Tk 500.00 to DARAZ is successful. Balance Tk 19,500.00. TrxID CLM8AB2CD2 at 22/12/2026 14:30. Add Money from your bank & get Tk 50 bonus!", "Spent ৳500 · Daraz | bKash · balance ৳19,500"),
        Triple("bKash", "Send Money Tk 500.00 to 01811112222 successful. Fee Tk 5.00. Balance Tk 19,495.00. TrxID CLM8AB2CD3 at 22/12/2026 14:30. Recharge from bKash App and get cashback!", "Spent ৳500 · Sent to 01811112222 | bKash · fee ৳5 · balance ৳19,495"),
        Triple("CITYBANK", "A/C ***4567 debited BDT 500.00 on 22-DEC-26 at SHWAPNO. Avl Bal BDT 2,99,500.00. Withdraw cash free from any City Bank ATM.", "Spent ৳500 · Shwapno | City Bank 4567 · balance ৳2,99,500"),
        // … and a day of its own.
        Triple("CITYBANK", "BDT 500.00 debited from A/C ***4567 at SHWAPNO on 22-DEC-26. Avl Bal BDT 2,99,500.00. Offer valid till 31/12/2026.", "Spent ৳500 · Shwapno | City Bank 4567 · balance ৳2,99,500"),
        Triple("CITYBANK", "BDT 500.00 debited from A/C ***4567 at SHWAPNO on 22-DEC-26. Avl Bal BDT 2,99,500.00. 10% off at KFC till 23/12/2026.", "Spent ৳500 · Shwapno | City Bank 4567 · balance ৳2,99,500"),
        // With neither a balance nor a number: the card, the day and that it happened are enough.
        Triple("CITYBANK", "Your card ending 1234 was used for BDT 500.00 at SHWAPNO on 22-DEC-26. Enjoy 10% discount at Aarong with City Bank Amex.", "Spent ৳500 · Shwapno | City Card 1234"),
        Triple("CITYBANK", "Your City Bank card ending 1234 was used for BDT 500.00 at SHWAPNO on 22-DEC-26. Enjoy up to 25% off at 500+ outlets. T&C apply. www.citybank.com", "Spent ৳500 · Shwapno | City Card 1234"),
        Triple("NAGAD", "Payment to 'AARONG' is Successful.\nAmount: Tk 240.00\nTxnID: 73ABCDEJ\nBalance: Tk 4,760.00\n22/12/2026 14:30\nWin a bike! Offer details: nagad.com.bd/offer", "Spent ৳240 · Payment | Nagad · balance ৳4,760"),
        // Money back is what it says, though it reads like an offer.
        Triple("bKash", "Congratulations! You have received Tk 50.00 cashback for your payment at SHWAPNO. Balance Tk 20,050.00. TrxID CLM1AB2CDE at 22/12/2026 14:30", "Received ৳50 · Cashback | bKash · balance ৳20,050"),
    )

    @Test
    fun safetyFootersInAnyWordsHideNothing() {
        val received = "You have received Tk 500.00 from 01811112222. Fee Tk 0.00. Balance Tk 20,500.00. TrxID CLM3AB2CD1 at 22/12/2026 14:30."
        for (footer in listOf("bKash never asks for your PIN or OTP.", "আপনার পিন ও ওটিপি গোপন রাখুন।", "পিন/ওটিপি কাউকে বলবেন না।")) {
            assertEquals("Received ৳500 · Received from 01811112222 | bKash · balance ৳20,500", outcome("bKash", "$received $footer"), footer)
        }
        val debited = "BDT 5,000.00 debited from your A/C ***4567 on 22-DEC-26. Avl Bal BDT 2,95,000.00."
        val footers = listOf(
            "Keep your OTP and PIN secret.", "City Bank will never call you for OTP, PIN or password.", "Beware of fraudsters asking for OTP.", "Never disclose your PIN/OTP to anyone.",
            "If not done by you, call 16234.", "Register for e-statement to go green.",
        )
        for (footer in footers) {
            assertTrue(!SmsCheck.givesCode("$debited $footer"), footer)
            assertEquals("Spent ৳5,000 · City Bank debit | City Bank 4567 · balance ৳2,95,000", outcome("CITYBANK", "$debited $footer"), footer)
        }
    }

    /** "Next due 22 January" says nothing about the instalment that has just been paid. */
    @Test
    fun whatIsDueNextDoesntHideWhatWasPaid() = assertOutcomes(
        Triple("CITYBANK", "EMI of BDT 5,000.00 has been deducted from your A/C ***4567 on 22-DEC-26. Next due date 22-JAN-27.", "Spent ৳5,000 · City Bank debit | City Bank 4567"),
        Triple("CITYBANK", "Your loan installment BDT 10,000.00 is paid on 22-DEC-26 from A/C ***4567. Payment due date for next installment 22-JAN-27.", "Spent ৳10,000 · Payment | City Bank 4567"),
        Triple("CITYBANK", "Your City Bank card was used for BDT 500.00 at SHWAPNO on 2026-12-22 14:30.", "Spent ৳500 · Shwapno | City Bank 4567"),
        Triple("CITYBANK", "Your City Bank card was used for BDT 500.00 at SHWAPNO on 22-12-2026 14:30.", "Spent ৳500 · Shwapno | City Bank 4567"),
    )

    @Test
    fun aFeeAloneIsSpendingAndItsTaxIsCountedOnce() = assertOutcomes(
        Triple("CITYBANK", "Account maintenance charge BDT 230.00 has been debited from your A/C ***4567 on 22-DEC-26. Avl Bal BDT 2,99,770.00", "Spent ৳230 · City Bank fee | City Bank 4567 · balance ৳2,99,770"),
        Triple("CITYBANK", "Account maintenance charge BDT 230.00 has been debited from your A/C ***4567 on 22-DEC-26.", "Spent ৳230 · City Bank fee | City Bank 4567"),
        Triple("CITYBANK", "SMS alert charge BDT 200.00 and VAT BDT 30.00 deducted from A/C ***4567 on 22-DEC-26. Avl Bal BDT 2,99,770.00", "Spent ৳230 · City Bank fee | City Bank 4567 · balance ৳2,99,770"),
        Triple("CITYBANK", "Annual fee BDT 1,150.00 has been charged to your City Bank Card ***1234 on 22-DEC-26.", "Spent ৳1,150 · City Bank fee | City Card 1234"),
        Triple("CITYBANK", "BDT 5,000.00 transferred from your A/C ***4567 via NPSB on 22-DEC-26. Fee BDT 11.50 (incl. VAT BDT 1.50). Avl Bal BDT 2,94,988.50", "Spent ৳5,000 · Fund transfer | City Bank 4567 · fee ৳11.50 · balance ৳2,94,988.50"),
        Triple("CITYBANK", "BDT 5,000.00 transferred from your A/C ***4567 to A/C ***8899 of DBBL via NPSB on 22-DEC-26 14:30. Charge BDT 10.00, VAT BDT 1.50. Avl Bal BDT 2,94,988.50", "Moved ৳5,000 · Fund transfer | City Bank 4567 · fee ৳11.50 · balance ৳2,94,988.50"),
    )

    @Test
    fun readsWhatTheWalletsWriteInBangla() = assertOutcomes(
        Triple("bKash", "আপনি 01711112222 থেকে ৳500.00 পেয়েছেন। রেফারেন্স 1। ফি ৳0.00। ব্যালেন্স ৳20,500.00। TrxID CLM2AB2CD1 at 22/12/2026 14:30", "Received ৳500 · Money received | bKash · balance ৳20,500"),
        Triple("bKash", "01911112222 নম্বরে ৳2,000.00 ক্যাশ আউট সফল হয়েছে। ফি ৳37.00। ব্যালেন্স ৳17,963.00। TrxID CLM2AB2CD2 at 22/12/2026 14:30", "Moved ৳2,000 · Cash out | bKash · fee ৳37 · balance ৳17,963"),
        Triple("bKash", "সেন্ড মানি ৳1,000.00, 01811112222 নম্বরে সফল হয়েছে। ফি ৳5.00। ব্যালেন্স ৳18,995.00। TrxID CLM2AB2CD3 at 22/12/2026 14:30", "Spent ৳1,000 · Send money | bKash · fee ৳5 · balance ৳18,995"),
        Triple("bKash", "SHWAPNO-তে ৩৫০ টাকা পেমেন্ট সফল হয়েছে। ব্যালেন্স ১৯,৬৫০ টাকা। TrxID CLM2AB2CD4 at 22/12/2026 14:30", "Spent ৳350 · Payment | bKash · balance ৳19,650"),
        Triple("bKash", "ক্যাশ ইন ৳3,000.00 সফল হয়েছে। এজেন্ট 01911112222। ব্যালেন্স ৳23,000.00। TrxID CLM2AB2CD5 at 22/12/2026 14:30", "Moved ৳3,000 · Cash in | bKash · balance ৳23,000"),
        Triple("bKash", "01711112222 নম্বরে ৳49.00 মোবাইল রিচার্জ সফল হয়েছে। ব্যালেন্স ৳19,951.00। TrxID CLM2AB2CD6 at 22/12/2026 14:30", "Spent ৳49 · Mobile recharge | bKash · balance ৳19,951"),
        Triple("bKash", "আপনি 01811112222 নম্বরে ৳1,000.00 পাঠিয়েছেন। ফি ৳5.00। ব্যালেন্স ৳18,995.00। TrxID CLM7AB2CD2 at 22/12/2026 14:30", "Spent ৳1,000 · bKash transaction | bKash · fee ৳5 · balance ৳18,995"),
    )

    /** The same thing in three wordings; "Money Send" said neither in nor out. */
    @Test
    fun nagadsSendMoneyInEveryWording() = assertOutcomes(
        *listOf("Money Send Successful.", "Send Money Successful.", "Money Sent Successfully.").map {
            Triple("NAGAD", "$it\nAmount: Tk 500.00\nReceiver: 01811112222\nRef: N/A\nFee: Tk 5.00\nTxnID: 72ABCDEF\nBalance: Tk 4,495.00\n22/12/2026 14:30", "Spent ৳500 · Sent to 01811112222 | Nagad · fee ৳5 · balance ৳4,495")
        }.toTypedArray(),
    )

    /** "Dr.", "Txn", "cash advance": whoever knows banks reads which way the money went. */
    @Test
    fun whatBanksWriteShortSaysWhichWay() = assertOutcomes(
        Triple("CITYBANK", "A/C ***4567 Dr. BDT 15,000.00 on 22-12-26 (CHQ). Bal BDT 2,85,000.00", "Spent ৳15,000 · City Bank debit | City Bank 4567 · balance ৳2,85,000"),
        Triple("CITYBANK", "Your A/C ***4567 DR by BDT 15,000.00 on 22-DEC-26. Bal: BDT 2,85,000.00 CR", "Spent ৳15,000 · City Bank debit | City Bank 4567 · balance ৳2,85,000"),
        Triple("CITYBANK", "Cr. BDT 5,000.00 to A/C ***4567 on 22-12-26. Bal BDT 3,05,000.00 CR", "Received ৳5,000 · Money received | City Bank 4567 · balance ৳3,05,000"),
        Triple("CITYBANK", "Txn of BDT 2,500.00 on Card ***1234 at AGORA on 22-Dec-26 14:12.", "Spent ৳2,500 · Agora | City Card 1234"),
        Triple("CITYBANK", "Contactless transaction of BDT 450.00 at KFC with Card 4***1234 on 22-DEC-26 14:30.", "Spent ৳450 · KFC | City Card 1234"),
        Triple("CITYBANK", "BDT 1,250.00 has been authorised at DARAZ on your card ***1234 on 22-DEC-26 14:30. Available limit BDT 98,750.00", "Spent ৳1,250 · Daraz | City Card 1234"),
        Triple("CITYBANK", "BDT 500.00 has been charged to your Card ***1234 at DARAZ on 22-DEC-26 14:30.", "Spent ৳500 · Daraz | City Card 1234"),
        Triple("CITYBANK", "Interest BDT 230.00 has been charged to your City Bank Card ***1234 on 22-DEC-26.", "Spent ৳230 · Interest | City Card 1234"),
        Triple("CITYBANK", "Cash advance of BDT 10,000.00 from your Credit Card ***1234 at ATM GULSHAN on 22-DEC-26. Fee BDT 300.00.", "Moved ৳10,000 · ATM withdrawal | City Card 1234 · fee ৳300"),
        Triple("CITYBANK", "Fund Transfer of BDT 5,000.00 to RAHIM UDDIN, A/C ***7788 of Islami Bank through NPSB is successful on 22-DEC-26 14:30. Ref 123456789012.", "Spent ৳5,000 · Transfer to Rahim Uddin | City Bank 4567"),
        Triple("CITYBANK", "NPSB transfer of BDT 3,000.00 from ***4567 to ***9999 completed on 22-DEC-26 14:30. Charge BDT 10.00", "Spent ৳3,000 · Fund transfer | City Bank 4567 · fee ৳10"),
        Triple("bKash", "Your Auto Pay of Tk 199.00 to CHORKI is successful. Fee Tk 0.00. Balance Tk 19,801.00. TrxID CLMR3B2CD3 at 22/12/2026 14:30", "Spent ৳199 · Chorki | bKash · balance ৳19,801"),
        Triple("bKash", "Donation of Tk 500.00 to Bidyanondo Foundation is successful. Balance Tk 19,500.00. TrxID CLMR3B2CD5 at 22/12/2026 14:30", "Spent ৳500 · Bidyanondo Foundation | bKash · balance ৳19,500"),
        Triple("NAGAD", "Savings Installment Successful.\nAmount: Tk 500.00\nPartner: Mutual Trust Bank\nTxnID: 73R3CDEH\nBalance: Tk 4,500.00\n22/12/2026 14:30", "waits: Money you put aside isn't spent. Make it a transfer if you keep an account for it."),
        Triple("CITYBANK", "Agent Banking: Cash deposit of BDT 10,000.00 to A/C ***4567 at RAHIM STORE on 22-DEC-26 is successful. Bal BDT 3,10,000.00", "waits: Bringing your own cash to the bank is no income. Make it a transfer from Cash if it was yours."),
        // "CR" behind a balance is its sign.
        Triple("CITYBANK", "BDT 700.00 withdrawn from A/C ***4567 on 22-DEC-26. Bal BDT 2,99,300.00 CR", "Spent ৳700 · City Bank debit | City Bank 4567 · balance ৳2,99,300"),
    )

    /** The bank says "Add Money", as the wallet does: from here the money goes out, and to the person's own wallet. */
    @Test
    fun aWalletFilledFromTheBankIsATransferThere() = assertOutcomes(
        Triple("CITYBANK", "BDT 2,000.00 has been charged to your Card ***1234 at bKash Add Money on 22-DEC-26 14:30. Available limit BDT 96,750.00", "Moved ৳2,000 · bKash | City Card 1234"),
        Triple("CITYBANK", "BDT 2,000.00 spent on your City Bank Card ***1234 at BKASH ADD MONEY DHAKA on 22-DEC-26 14:30. Available limit BDT 96,750.00", "Moved ৳2,000 · Bkash Dhaka | City Card 1234"),
        Triple("CITYBANK", "BDT 3,000.00 debited from your A/C ***4567 at NAGAD ADD MONEY on 22-DEC-26 14:30. Avl Bal BDT 2,97,000.00", "Moved ৳3,000 · Nagad | City Bank 4567 · balance ৳2,97,000"),
        Triple("CITYBANK", "BDT 2,000.00 has been debited from your A/C ***4567 for Add Money to bKash on 22-DEC-26 14:30. Avl Bal BDT 2,98,000.00", "Moved ৳2,000 · bKash | City Bank 4567 · balance ৳2,98,000"),
        Triple("CITYBANK", "Your A/C ***4567 debited BDT 2,000.00 for bKash Add Money on 22-DEC-26 14:30. Avl Bal BDT 2,98,000.00", "Moved ৳2,000 · City Bank debit | City Bank 4567 · balance ৳2,98,000"),
        // The wallet's own word for it.
        Triple("bKash", "Add Money Tk 2,000.00 from Card ***1234 successful. Fee Tk 0.00. Balance Tk 22,000.00. TrxID CLMR3B2CE1 at 22/12/2026 14:30", "Moved ৳2,000 · Add money | bKash · balance ৳22,000"),
    )

    @Test
    fun aRequestThatWasDoneIsDone() = assertOutcomes(
        Triple("bKash", "Mobile Recharge Request of Tk 100.00 for 01711112222 successful. Fee Tk 0.00. Balance Tk 19,900.00. TrxID CLM1AB2CD9 at 22/12/2026 14:30", "Spent ৳100 · Mobile recharge | bKash · balance ৳19,900"),
        Triple("bKash", "Recharge request of Tk 50.00 for 01711112222 is successful. Fee Tk 0.00. Balance Tk 19,950.00. TrxID CLM1AB2CDA at 22/12/2026 14:30", "Spent ৳50 · Mobile recharge | bKash · balance ৳19,950"),
    )

    // ---- Whose balance ------------------------------------------------------------------

    @Test
    fun onlyTheAccountsOwnBalanceIsItsBalance() = assertOutcomes(
        Triple("CITYBANK", "BDT 10,000.00 debited from your A/C ***4567 for loan EMI on 22-DEC-26. Outstanding balance BDT 4,50,000.00", "Spent ৳10,000 · City Bank debit | City Bank 4567"),
        Triple("CITYBANK", "BDT 1,000.00 debited from your A/C ***4567 for a gift on 22-DEC-26. DPS balance BDT 60,000.00", "Spent ৳1,000 · City Bank debit | City Bank 4567"),
        Triple("bKash", "Payment of Tk 500.00 to DARAZ is successful. Bonus balance Tk 50.00. Balance Tk 19,500.00. TrxID CLM4AB2CD2 at 22/12/2026 14:30", "Spent ৳500 · Daraz | bKash · balance ৳19,500"),
        Triple("CITYBANK", "BDT 5,000.00 debited from your A/C ***4567 on 22-DEC-26. Previous balance BDT 3,00,000.00, current balance BDT 2,95,000.00", "Spent ৳5,000 · City Bank debit | City Bank 4567 · balance ৳2,95,000"),
        // "Avl. Bal." with its dots, before or after the amount: it was never what was spent.
        Triple("CITYBANK", "A/C ***4567 debited BDT 500.00 on 22-DEC-26. Avl. Bal. BDT 2,99,500.00", "Spent ৳500 · City Bank debit | City Bank 4567 · balance ৳2,99,500"),
        Triple("CITYBANK", "A/C ***4567 debited BDT 500.00 on 22-DEC-26. Bal. BDT 2,99,500.00", "Spent ৳500 · City Bank debit | City Bank 4567 · balance ৳2,99,500"),
        Triple("CITYBANK", "Avl. Bal. BDT 2,99,500.00. A/C ***4567 debited BDT 500.00 on 22-DEC-26.", "Spent ৳500 · City Bank debit | City Bank 4567 · balance ৳2,99,500"),
        // "C/B", what the account holds now, with nothing between the currency and the figure.
        Triple("DBBL", "Your A/C ***8899 debited (ATM) by Tk5,000.00 on 22-Dec-26 02:30:12 PM. C/B Tk45,000.00. NexusPay https://bit.ly/nexuspay", "Moved ৳5,000 · ATM withdrawal | DBBL 8899 · balance ৳45,000"),
    )

    /** The bank sends in December what the account held on 30 June: what was spent since still counts. */
    @Test
    fun aBalanceOfAnEarlierDayHoldsOnThatDay() {
        assertIs<Received.Added>(receive("CITYBANK", "A/C ***4567 debited BDT 500.00 on 22-DEC-26 at SHWAPNO.", "09:00"))
        val stated = receive("CITYBANK", "Dear Customer, your A/C ***4567 balance is BDT 1,00,000.00 as on 30-06-2026.", "10:00")
        assertEquals("Balance ৳1,00,000 on 30 Jun", assertIs<Received.Balance>(stated).title)
        assertEquals(10_000_000L, balance(city, "2026-06-30"))
        assertEquals(10_000_000L - 50_000, balance(city))
        // Today's is today's.
        assertEquals("Balance ৳98,000", assertIs<Received.Balance>(receive("CITYBANK", "Dear Customer, your A/C ***4567 balance is BDT 98,000.00 as on 22-12-2026.", "11:00")).title)
        assertEquals(9_800_000L, balance(city))
    }

    @Test
    fun aBalanceThatComesAgainIsNoNews() {
        val text = "Your bKash account balance is Tk 8,000.00."
        assertTrue(assertIs<Received.Balance>(receive("bKash", text)).isNew)
        val again = assertIs<Received.Balance>(receive("bKash", text, "14:35"))
        assertTrue(!again.isNew && again.records.isEmpty())
    }

    /** Sonali Bank's account 567 isn't City Bank's 4567. */
    @Test
    fun anotherBanksAccountWithTheSameLastDigitsIsAnotherAccount() {
        val text = "Dear Customer, Your A/C 1234******567 has been Credited BDT 25,000.00 on 22-12-2026. Current Balance BDT 45,000.00"
        assertEquals("waits: Choose the account for Sonali Bank.", outcome("SonaliBank", text))
        // The person says whose it is: from then on it is known.
        val pension = account("Pension", AccountType.BANK, 2_000_000)
        add("SonaliBank", text) { copy(accountId = pension) }
        assertIs<Received.Added>(receive("SonaliBank", text.replace("25,000", "500").replace("45,000", "45,500"), "15:00"))
        assertEquals(4_550_000L to 30_000_000L, balance(pension) to balance(city))
    }

    // ---- Neither spent nor earned -----------------------------------------------------

    @Test
    fun aPaymentThatFailedIsNoIncomeWhenItComesBack() {
        val back = "waits: The payment failed and the money came back. Add it only if Hisab has it going out."
        assertOutcomes(
            Triple("bKash", "Your Cash Out of Tk 1,000.00 was unsuccessful. The amount has been refunded to your account. Balance Tk 20,000.00. TrxID CLM6AB2CD1 at 22/12/2026 14:30", back),
            Triple("CITYBANK", "Your ATM withdrawal of BDT 5,000.00 on 22-DEC-26 was not successful and the amount is credited back to your A/C ***4567.", back),
            Triple("DBBL", "Your A/C ***8899 is Credited by Tk 5,000.00 on 22-12-2026 02:30:10 PM as reversal of ATM transaction. Balance Tk 55,000.00", back),
            Triple("bKash", "Payment of Tk 500.00 to DARAZ failed. Tk 500.00 refunded to your bKash account. Balance Tk 20,000.00. TrxID CLM6AB2CD2 at 22/12/2026 14:30", back),
            // Given back by the shop, after it was paid: that is one.
            Triple("CITYBANK", "BDT 1,250.00 has been refunded to your City Bank Card ***1234 by DARAZ on 22-DEC-26. Available limit BDT 1,00,000.00", "Received ৳1,250 · Refund | City Card 1234"),
        )
    }

    @Test
    fun savingsLoansCardBillsAndOwnCashWaitForThePersonsWord() {
        val aside = "waits: Money you put aside isn't spent. Make it a transfer if you keep an account for it."
        val back = "waits: Your savings coming back are no income. Make it a transfer if you keep an account for them."
        val borrowed = "waits: Borrowed money is no income. Make it a transfer if you keep an account for the loan."
        val bill = "waits: Paying a card isn't spending again. Make it a transfer to the card."
        val paid = "waits: Paying a card is no income. Make it a transfer from the account that paid."
        val ownCash = "waits: Bringing your own cash to the bank is no income. Make it a transfer from Cash if it was yours."
        assertOutcomes(
            Triple("bKash", "Tk 500.00 has been deducted from your bKash account for IDLC Finance Savings installment 3 of 24. Balance Tk 19,500.00. TrxID CLM1AB2CDG at 22/12/2026 14:30", aside),
            Triple("CITYBANK", "BDT 5,000.00 has been debited from A/C ***4567 on 22-DEC-26 for DPS A/C ***9911 installment. Avl Bal BDT 2,95,000.00", aside),
            Triple("CITYBANK", "BDT 1,00,000.00 debited from your A/C ***4567 on 22-DEC-26 for opening FDR A/C ***3344. Avl Bal BDT 2,00,000.00", aside),
            Triple("NAGAD", "Tk 2,000.00 is credited to your Nagad account from Nagad Savings on 22/12/2026 14:30. TxnID: 73ABCDZZ. Balance: Tk 7,000.00", back),
            Triple("bKash", "You have received City Bank Loan of Tk 5,000.00. Fee Tk 0.00. Balance Tk 25,000.00. TrxID CLM1AB2CDH at 22/12/2026 14:30", borrowed),
            Triple("CITYBANK", "Your loan of BDT 5,00,000.00 has been disbursed to your A/C ***4567 on 22-DEC-26. Avl Bal BDT 8,00,000.00", borrowed),
            Triple("bKash", "Credit Card Bill payment of Tk 10,000.00 is successful. Card: City Bank 3712***1234. Balance Tk 10,000.00. TrxID CLM9AB2CD1 at 22/12/2026 14:30", bill),
            Triple("CITYBANK", "BDT 10,000.00 has been debited from your A/C ***4567 on 22-12-2026 for Credit Card 4***1234 bill payment. Avl Bal BDT 35,000.00", bill),
            Triple("CITYBANK", "Thank you. Payment of BDT 10,000.00 has been received for your City Bank Card ***1234 on 22-DEC-26. Available limit BDT 1,00,000.00", paid),
            Triple("CITYBANK", "Payment of BDT 5,000.00 has been received against your City Bank Card ***1234 on 22-DEC-26. Remaining total due BDT 7,345.00.", paid),
            Triple("CITYBANK", "Dear Customer, your credit card 4***1234 has been credited with BDT 10,000.00 on 22-12-2026. Thank you.", paid),
            Triple("DBBL", "Your A/C ***8899 is Credited by Cash Deposit Tk. 25,000.00 on 22-12-2026 02:30:10 PM at Mirpur Branch. Balance Tk 75,000.00", ownCash),
            Triple("CITYBANK", "BDT 10,000.00 credited to your A/C ***4567 by cash deposit at ATM/CRM GULSHAN on 22-DEC-26. Avl Bal BDT 3,10,000.00", ownCash),
            // A loan paid back is spending, a savings account an account, and buying with a card no bill.
            Triple("bKash", "Your City Bank Loan instalment of Tk 1,700.00 is paid successfully from your bKash account. Balance Tk 18,300.00. TrxID CLM1AB2CDI at 22/12/2026 14:30", "Spent ৳1,700 · Payment | bKash · balance ৳18,300"),
            Triple("CITYBANK", "Your Islamic Savings A/C ***4567 has been credited with BDT 5,000.00 on 22-12-2026. Balance BDT 50,000.00", "Received ৳5,000 · Money received | City Bank 4567 · balance ৳50,000"),
            Triple("CITYBANK", "Purchase of BDT 1,250.00 at DARAZ on 22-12-2026 with City Bank credit card ***1234. Limit left BDT 50,000.00. Pay your credit card bill by 28-12-2026.", "Spent ৳1,250 · Daraz | City Card 1234"),
            // The bank says that a loan was paid to it, out of the person's own account: not that money came.
            Triple("CITYBANK", "Loan installment BDT 10,000.00 received from A/C ***4567 on 22-DEC-26. Your loan balance is BDT 4,50,000.00.", "waits: Couldn't tell whether money came in or went out."),
        )
    }

    /** Without a card or cash in Hisab nothing is counted twice: there is nothing to ask. */
    @Test
    fun whoKeepsNoCardIsntAskedAboutItsBill() {
        data = LedgerData(categories = Edits.starterCategories(1))
        account("bKash", AccountType.MOBILE_WALLET, 2_000_000)
        account("City Bank 4567", AccountType.BANK, 30_000_000)
        assertOutcomes(
            Triple("bKash", "Credit Card Bill payment of Tk 10,000.00 is successful. Balance Tk 10,000.00. TrxID CLM9AB2CD1 at 22/12/2026 14:30", "Spent ৳10,000 · Credit card bill | bKash · balance ৳10,000"),
            Triple("CITYBANK", "BDT 10,000.00 credited to your A/C ***4567 by cash deposit on 22-DEC-26. Avl Bal BDT 3,10,000.00", "Received ৳10,000 · Cash deposit | City Bank 4567 · balance ৳3,10,000"),
        )
    }

    /** How the first one was filed is repeated, for that scheme and that card alone. */
    @Test
    fun whatThePersonDecidedIsRepeated() {
        val dps = account("DPS", AccountType.OTHER, 0)
        fun instalment(day: Int, scheme: String) = "BDT 5,000.00 has been debited from A/C ***4567 on $day-DEC-26 for DPS A/C ***$scheme installment. Avl Bal BDT 2,${95 - day},000.00"
        assertEquals(Received.Review, receive("CITYBANK", instalment(18, "9911")))
        add("CITYBANK", instalment(18, "9911")) { copy(type = EntryType.TRANSFER, toAccountId = dps, categoryId = null) }
        assertEquals("Moved ৳5,000 · City Bank DPS 9911", assertIs<Received.Added>(receive("CITYBANK", instalment(22, "9911"))).title)
        assertEquals(1_000_000L, balance(dps))
        // Another scheme is another account, or none.
        assertEquals(Received.Review, receive("CITYBANK", instalment(22, "7788").replace("5,000.00", "2,000.00")))

        fun bill(amount: String, card: String) = "Card Bill Payment Tk $amount to 4321 XXXX XXXX $card successful. Fee Tk 30.00. Balance Tk 5,000.00. TrxID CC2234567${card.last()} at 22/12/2026 12:15"
        account("EBL Card 5678", AccountType.CARD, 0)
        add("bKash", bill("3,000.00", "1234")) { copy(type = EntryType.TRANSFER, toAccountId = card, categoryId = null) }
        assertEquals(300_000L, balance(card))
        assertEquals(Received.Review, receive("bKash", bill("4,000.00", "5678"), "15:00"), "The other card's bill")
        assertIs<Received.Added>(receive("bKash", bill("3,500.00", "1234"), "15:05"))
        assertEquals(650_000L, balance(card))
    }

    /** "City Bank debit" names nobody: that the last one went to the savings says nothing of this one. */
    @Test
    fun aMessageThatNamesNobodyIsntTakenForTheLastTransfer() {
        val savings = account("Savings", AccountType.OTHER, 0)
        fun debit(amount: String, day: Int) = "BDT $amount debited from your A/C ***4567 on $day-DEC-26. Avl Bal BDT 2,90,000.00"
        add("CITYBANK", debit("10,000.00", 20)) { copy(type = EntryType.TRANSFER, toAccountId = savings, categoryId = null) }
        assertEquals("waits: It doesn't say where the money went. Last time it was Savings.", outcome("CITYBANK", debit("700.00", 22)))
        val credit = "BDT 8,000.00 credited to your A/C ***4567 on 21-DEC-26. Avl Bal BDT 2,98,000.00"
        add("CITYBANK", credit) { copy(type = EntryType.TRANSFER, accountId = brac, toAccountId = city, categoryId = null) }
        assertEquals("waits: It doesn't say where the money came from. Last time it was BRAC Bank.", outcome("CITYBANK", credit.replace("8,000.00", "1,200.00").replace("21-DEC", "22-DEC")))
        // What always goes the same way still does.
        val atm = "BDT 5,000.00 has been debited from your account ***4567 on 22-DEC-26 14:30 at ATM GULSHAN 2. Available balance BDT 2,85,000.00."
        assertEquals("Moved ৳5,000 · ATM withdrawal | City Bank 4567 · balance ৳2,85,000", outcome("CITYBANK", atm))
    }

    // ---- Whose account is on the other side ------------------------------------------------

    /** The bank writes about bKash without a word about itself: bKash's own messages are still bKash's. */
    @Test
    fun aBanksMessageAboutAWalletDoesntTakeTheWalletsMessagesWithIt() {
        val toBkash = "BDT 3,000.00 has been debited from your A/C ***4567 for bKash on 22-DEC-26 12:00. Avl Bal BDT 2,97,000.00"
        val paid = "Payment of Tk 500.00 to DARAZ is successful. Balance Tk 22,500.00. TrxID CLM8AB2CD1 at 22/12/2026 13:00"
        assertEquals("Moved ৳3,000 · City Bank debit", assertIs<Received.Added>(receive("CITYBANK", toBkash, "12:00")).title)
        assertEquals("bKash · balance ৳22,500", assertIs<Received.Added>(receive("bKash", paid, "13:00")).detail)
        assertEquals(29_700_000L to 2_250_000L, balance(city) to balance(bkash))

        // Nor when the bank's account has a name that says nothing.
        data = LedgerData(categories = Edits.starterCategories(1))
        val salary = account("Salary", AccountType.BANK, 30_000_000)
        bkash = account("bKash", AccountType.MOBILE_WALLET, 2_300_000)
        add("CITYBANK", toBkash) { copy(type = EntryType.TRANSFER, accountId = salary, toAccountId = bkash, categoryId = null) }
        assertIs<Received.Added>(receive("bKash", paid, "14:35"))
        assertEquals(29_700_000L to 2_250_000L, balance(salary) to balance(bkash))
        // And the bank's next one is known to be about the same account.
        assertIs<Received.Added>(receive("CITYBANK", toBkash.replace("3,000", "1,000").replace("2,97", "2,96"), "14:40"))
        assertEquals(29_600_000L, balance(salary))
    }

    /** The person has an account at BRAC Bank too; the money went to somebody else's there. */
    @Test
    fun moneySentToSomebodyIsNotMovedToThePersonsOwnAccount() {
        fun toBrac(number: String, amount: String) = "BDT $amount transferred from your A/C ***4567 to A/C ***$number of BRAC Bank via NPSB on 22-DEC-26. Avl Bal BDT 2,90,000.00"
        // Nothing is known of the person's own yet: theirs, or somebody's?
        assertEquals("waits: It went to an account ending 7788. If that isn't your BRAC Bank, make it an expense.", outcome("CITYBANK", toBrac("7788", "7,000.00")))
        receive("BRACBANK", "BDT 5,000.00 is debited from your A/C 1501***001 on 22/12/26 09:00 AM as ATM cash withdrawal. Avl. balance BDT 45,000.00", "09:00")
        assertEquals("Spent ৳7,000 · Fund transfer | City Bank 4567 · balance ৳2,90,000", outcome("CITYBANK", toBrac("7788", "7,000.00")))
        assertEquals("Moved ৳6,000 · Fund transfer | City Bank 4567 · balance ৳2,90,000", outcome("CITYBANK", toBrac("3001", "6,000.00")))
        assertOutcomes(
            Triple("CITYBANK", "BDT 6,000.00 transferred from A/C ***4567 to BRAC Bank A/C ***7788 via NPSB on 22-DEC-26. Avl Bal BDT 2,90,000.00", "Spent ৳6,000 · Fund transfer | City Bank 4567 · balance ৳2,90,000"),
            Triple("bKash", "Bank transfer Tk 5,000.00 to City Bank A/C 9876 successful. Fee Tk 62.50. Balance Tk 14,937.50. TrxID BIU1EF7G8H at 22/12/2026 13:00", "Spent ৳5,000 · Transfer to City Bank A/C 9876 | bKash · fee ৳62.50 · balance ৳14,937.50"),
            Triple("bKash", "Bank transfer Tk 5,000.00 to City Bank A/C 4567 successful. Fee Tk 62.50. Balance Tk 14,937.50. TrxID BIU1EF7G8H at 22/12/2026 13:00", "Moved ৳5,000 · Transfer to City Bank A/C 4567 | bKash · fee ৳62.50 · balance ৳14,937.50"),
            // Nor does it come out of the person's own account when somebody sends some.
            Triple("DBBL", "Your A/C ***8899 is Credited by Tk 9,000.00 on 22-12-2026 02:00:10 PM by NPSB transfer from City Bank A/C ***5555. Balance Tk 59,000.00", "Received ৳9,000 · Transfer received | DBBL 8899 · balance ৳59,000"),
            Triple("DBBL", "Your A/C ***8899 is Credited by Tk 9,000.00 on 22-12-2026 02:00:10 PM by NPSB transfer from City Bank A/C ***4567. Balance Tk 59,000.00", "Moved ৳9,000 · Transfer received | DBBL 8899 · balance ৳59,000"),
            // A customer number is no account of anybody's.
            Triple("CITYBANK", "BDT 2,345.00 has been debited from your A/C ***4567 for bill payment to DESCO A/C 12348899 on 22-DEC-26. Avl Bal BDT 2,97,655.00", "Spent ৳2,345 · Desco A/C 12348899 bill | City Bank 4567 · balance ৳2,97,655"),
        )
    }

    /** The number stands beside the bank's name, without a word like "A/C". */
    @Test
    fun aNumberBesideABanksNameSaysWhoseAccountItIs() = assertOutcomes(
        Triple("NAGAD", "Bank Transfer Successful.\nTo: City Bank, ***9999\nAmount: Tk 3,000.00\nFee: Tk 30.00\nTxnID: 73R3CDEG\nBalance: Tk 1,970.00\n22/12/2026 14:30", "Spent ৳3,000 · Fund transfer | Nagad · fee ৳30 · balance ৳1,970"),
        Triple("NAGAD", "Bank Transfer Successful.\nTo: City Bank, ***4567\nAmount: Tk 3,000.00\nFee: Tk 30.00\nTxnID: 73R3CDEG\nBalance: Tk 1,970.00\n22/12/2026 14:30", "Moved ৳3,000 · Fund transfer | Nagad · fee ৳30 · balance ৳1,970"),
        Triple("BRACBANK", "BDT 3,000.00 has been transferred from your A/C 1501***001 to City Bank ***9999 on 22/12/26 02:30 PM. Avl. balance BDT 47,000.00", "Spent ৳3,000 · Fund transfer | BRAC Bank · balance ৳47,000"),
        Triple("BRACBANK", "BDT 3,000.00 has been transferred from your A/C 1501***001 to CITY BANK PLC-2101XXXXX9999 on 22/12/26 02:30 PM. Avl. balance BDT 47,000.00", "Spent ৳3,000 · Transfer to City Bank PLC-2101Xxxxx9999 | BRAC Bank · balance ৳47,000"),
        Triple("CITYBANK", "BDT 3,000.00 transferred from your A/C ***4567 to BRAC Bank 1501203456789 on 22-DEC-26. Avl Bal BDT 2,97,000.00", "waits: It went to an account ending 6789. If that isn't your BRAC Bank, make it an expense."),
        // A day is no number.
        Triple("CITYBANK", "BDT 3,000.00 transferred from your A/C ***4567 to your BRAC Bank 22-12-2026 14:30. Avl Bal BDT 2,97,000.00", "Moved ৳3,000 · Fund transfer | City Bank 4567 · balance ৳2,97,000"),
    )

    /** "City Bank 4567" is what the person calls it: money to and from that number is their own. */
    @Test
    fun anAccountCalledByItsNumberIsThePersonsOwn() = assertOutcomes(
        Triple("BRACBANK", "BDT 3,000.00 has been debited from your A/C 1501***001 to City Bank A/C ***4567 on 22/12/26 02:30 PM. Avl. balance BDT 47,000.00", "Moved ৳3,000 · BRAC Bank debit | BRAC Bank · balance ৳47,000"),
        Triple("BRACBANK", "BDT 3,000.00 has been credited to your A/C 1501***001 from City Bank A/C ***4567 on 22/12/26 02:30 PM. Avl. balance BDT 53,000.00", "Moved ৳3,000 · Money received | BRAC Bank · balance ৳53,000"),
        Triple("bKash", "You have received deposit of Tk 3,000.00 from City Bank ***4567. Fee Tk 0.00. Balance Tk 23,000.00. TrxID CLMR3B2CE5 at 22/12/2026 14:30", "Moved ৳3,000 · Deposit | bKash · balance ৳23,000"),
        Triple("BRACBANK", "BDT 3,000.00 has been debited from your A/C 1501***001 to A/C ***8899 on 22/12/26 02:30 PM. Avl. balance BDT 47,000.00", "Moved ৳3,000 · BRAC Bank debit | BRAC Bank · balance ৳47,000"),
        // Somebody else's there.
        Triple("BRACBANK", "BDT 3,000.00 has been debited from your A/C 1501***001 to City Bank A/C ***9999 on 22/12/26 02:30 PM. Avl. balance BDT 47,000.00", "Spent ৳3,000 · BRAC Bank debit | BRAC Bank · balance ৳47,000"),
    )

    /** Only which accounts it was between: the bank that writes is the one of the account it names no bank for. */
    @Test
    fun aTransferBetweenTwoAccountsSaysWhichWayByTheBanks() {
        receive("BRACBANK", "BDT 5,000.00 is debited from your A/C 1501***001 on 22/12/26 09:00 AM as ATM cash withdrawal. Avl. balance BDT 45,000.00", "09:00")
        assertOutcomes(
            Triple("CITYBANK", "Fund transfer of BDT 3,000.00 from A/C ***4567 to BRAC BANK A/C 1501***001 is successful on 22-DEC-26 14:30. Ref: 123456789014", "Moved ৳3,000 · Fund transfer | City Bank 4567"),
            Triple("CITYBANK", "Fund transfer of BDT 3,000.00 from BRAC BANK A/C 1501***001 to A/C ***4567 is successful on 22-DEC-26 14:30. Ref: 123456789015", "Moved ৳3,000 · Transfer received | City Bank 4567"),
            Triple("CITYBANK", "BDT 5,000.00 transferred from RAHIM UDDIN to A/C ***4567 on 22-DEC-26. Avl Bal BDT 3,05,000.00", "Received ৳5,000 · Transfer received | City Bank 4567 · balance ৳3,05,000"),
        )
    }

    /** Which bKash is the person's, Hisab learns from their first word about it. */
    @Test
    fun aWalletsNumberIsAskedAboutOnce() {
        fun toBkash(number: String, amount: String) = "BDT $amount has been debited from your A/C ***4567 for bKash $number on 22-DEC-26 14:00. Avl Bal BDT 2,90,000.00"
        assertEquals("waits: It went to 01711112222. If that isn't your bKash, make it an expense.", outcome("CITYBANK", toBkash("01711112222", "3,000.00")))
        // A friend's: the next one to that number is spending as well, one to another number a question.
        add("CITYBANK", toBkash("01711112222", "3,000.00")) { copy(type = EntryType.EXPENSE, toAccountId = null, categoryId = data.categories.first { it.name == "Other" }.id) }
        assertEquals("Spent ৳400 · City Bank debit | City Bank 4567 · balance ৳2,90,000", outcome("CITYBANK", toBkash("01711112222", "400.00")))
        assertEquals("waits: It went to 01822223333. If that isn't your bKash, make it an expense.", outcome("CITYBANK", toBkash("01822223333", "2,000.00")))
        // Theirs: from now on every other number is somebody's.
        add("CITYBANK", toBkash("01822223333", "2,000.00"))
        assertEquals("Moved ৳900 · City Bank debit | City Bank 4567 · balance ৳2,90,000", outcome("CITYBANK", toBkash("01822223333", "900.00")))
        assertEquals("Spent ৳800 · City Bank debit | City Bank 4567 · balance ৳2,90,000", outcome("CITYBANK", toBkash("01933334444", "800.00")))
        // "To your bKash" is no question.
        assertEquals("Moved ৳700 · Fund transfer | City Bank 4567 · balance ৳2,90,000", outcome("CITYBANK", "BDT 700.00 has been transferred from your A/C ***4567 to your bKash account 01822223333 on 22-DEC-26. Avl Bal BDT 2,90,000.00"))
    }

    /** The account it went to last time was put away since: the new one there takes its place. */
    @Test
    fun anAccountThatWasPutAwayIsntWaitedFor() {
        val text = "BDT 3,000.00 has been debited from your A/C ***4567 for bKash 01711112222 on 22-DEC-26 14:00. Avl Bal BDT 2,97,000.00"
        add("CITYBANK", text)
        data = data.copy(accounts = data.accounts.map { if (it.id == bkash) it.copy(isActive = false, name = "Old bKash") else it })
        val new = account("bKash", AccountType.MOBILE_WALLET, 0)
        val next = item("CITYBANK", text.replace("3,000", "2,000"))
        assertEquals(EntryType.TRANSFER to new, next.draft.type to next.draft.toAccountId)
    }

    /** "City Bank debit" and "Fund transfer" don't say who: what the last one was says nothing about this one. */
    @Test
    fun whoWasPaidLastSaysNothingAboutTheNextTransfer() {
        assertIs<Received.Added>(receive("CITYBANK", "BDT 500.00 debited from your A/C ***4567 on 22-DEC-26. Avl Bal BDT 2,99,500.00", "09:00"))
        assertEquals("Moved ৳3,000 · City Bank debit | City Bank 4567 · balance ৳2,96,500", outcome("CITYBANK", "BDT 3,000.00 has been debited from your A/C ***4567 for bKash on 22-DEC-26. Avl Bal BDT 2,96,500.00"))

        assertIs<Received.Added>(receive("CITYBANK", "RTGS: BDT 20,000.00 debited from A/C ***4567 on 22-DEC-26 in favour of XYZ Traders. Avl Bal BDT 2,79,500.00", "11:00"))
        val own = "BDT 5,000.00 transferred from your A/C ***4567 to A/C ***8899 of DBBL via NPSB on 22-DEC-26 12:00. Avl Bal BDT 2,74,500.00"
        assertEquals("Moved ৳5,000 · Fund transfer", assertIs<Received.Added>(receive("CITYBANK", own, "12:00")).title)
        // The other way round: not to the person's DBBL just because the last one went there.
        val others = "BDT 2,000.00 transferred from your A/C ***4567 to A/C ***1122 of Prime Bank via NPSB on 22-DEC-26 15:00. Avl Bal BDT 2,72,500.00"
        assertEquals("Spent ৳2,000 · Fund transfer | City Bank 4567 · balance ৳2,72,500", outcome("CITYBANK", others))
        // Prime Bank's 1122 is an account of theirs under another name: said once, it is known.
        val prime = account("House", AccountType.BANK, 0)
        add("CITYBANK", others) { copy(type = EntryType.TRANSFER, toAccountId = prime, categoryId = null) }
        assertIs<Received.Added>(receive("CITYBANK", others.replace("2,000.00", "2,500.00"), "15:30"))
        assertEquals(450_000L, balance(prime))
    }

    // ---- Twice the same, or two of a kind -------------------------------------------------

    /** Its own number, or the balance after it, says that it is another one. */
    @Test
    fun aSecondPaymentOfTheSameAmountIsNoDuplicate() {
        fun recharge(id: String, balance: String, time: String) = "Mobile Recharge of Tk 50.00 to 01711112222 is successful. Fee Tk 0.00. Balance Tk $balance. TrxID $id at 22/12/2026 $time"
        assertIs<Received.Added>(receive("bKash", recharge("CLM1RA2CZ1", "19,950.00", "10:00"), "10:00"))
        assertIs<Received.Added>(receive("bKash", recharge("CLM1RA2CZ2", "19,900.00", "18:00"), "18:00"))
        assertEquals(1_990_000L, balance(bkash))

        // Cash from the machine, and as much from an agent.
        assertIs<Received.Added>(receive("CITYBANK", "BDT 5,000.00 withdrawn from your A/C ***4567 at ATM DHANMONDI on 22-DEC-26 11:00. Avl Bal BDT 2,95,000.00", "11:00"))
        assertIs<Received.Added>(receive("bKash", "Cash Out Tk 5,000.00 to 01911112222 successful. Fee Tk 92.50. Balance Tk 14,807.50. TrxID CLM1RA2CZ3 at 22/12/2026 19:00", "19:00"))
        assertEquals(2_000_000L, balance(cash))
    }

    /** One purchase that the card's message and the account's both tell of, and one typed in by hand. */
    @Test
    fun onePaymentToldTwiceStillWaits() {
        assertIs<Received.Added>(receive("CITYBANK", "BDT 950.00 has been debited from your A/C ***4567 at SHWAPNO on 22-DEC-26. Avl Bal BDT 2,99,050.00", "13:00"))
        assertEquals(Received.Review, read("CITYBANK", "Your A/C ***4567 debited by BDT 950.00 on 22-DEC-26 13:00 for POS purchase. Avl Bal BDT 2,99,050.00", "13:01"))

        save(listOf(Transaction("typed", EntryType.EXPENSE, 120_000, TODAY, accountId = bkash, categoryId = data.categories.first { it.kind == CategoryKind.EXPENSE }.id, scope = ExpenseScope.PERSONAL, description = "Shoes", createdAt = moment++)))
        assertEquals(Received.Review, read("bKash", "Payment of Tk 1,200.00 to BATA is successful. Balance Tk 18,800.00. TrxID CLM1RA2CZ4 at 22/12/2026 15:00", "15:00"))
    }

    // ---- Both sides of a transfer -----------------------------------------------------------

    private val cityFromBkash = "BDT 500.00 credited to your A/C ***4567 from bKash on 22-DEC-26 14:01. Avl Bal BDT 3,00,500.00"
    private fun bkashToCity(balance: String = "19,495.00", id: String = "CLM1TA2CZ1", time: String = "14:00") = "Bank transfer Tk 500.00 to City Bank A/C 4567 successful. Fee Tk 5.00. Balance Tk $balance. TrxID $id at 22/12/2026 $time"

    private fun moves() = data.live().transactions.filter { it.type == EntryType.TRANSFER }

    /** The bank only says "from bKash". That can be anybody's, until bKash tells of it too. */
    @Test
    fun theBanksWordOfATransferBecomesOneWithTheWallets() {
        receive("bKash", "Your bKash account balance is Tk 20,000.00.", "09:00")
        receive("CITYBANK", "Your City Bank A/C ***4567 balance is BDT 3,00,000.00", "09:00")
        val start = data
        for (messages in listOf(listOf("CITYBANK" to cityFromBkash, "bKash" to bkashToCity()), listOf("bKash" to bkashToCity(), "CITYBANK" to cityFromBkash))) {
            data = start
            val outcomes = messages.mapIndexed { index, (sender, text) -> receive(sender, text, "14:0$index") }
            assertIs<Received.Added>(outcomes[0], messages[0].second)
            assertIs<Received.Exists>(outcomes[1], messages[1].second)
            assertEquals(listOf(Triple(bkash, city, 50_000L)), moves().map { Triple(it.accountId, it.toAccountId!!, it.amount) })
            assertEquals(1_949_500L to 30_050_000L, balance(bkash) to balance(city))
            assertEquals(listOf(500L), data.live().transactions.filter { it.type != EntryType.TRANSFER }.map { it.amount }, "Only what it cost was spent")
        }
    }

    /** As much from somebody else's bKash the same hour is income all the same. */
    @Test
    fun aSecondTransferIsntTakenForTheOtherSideOfTheFirst() {
        receive("bKash", bkashToCity(), "14:00")
        assertIs<Received.Exists>(receive("CITYBANK", cityFromBkash, "14:01"))
        val another = cityFromBkash.replace("14:01", "14:20").replace("3,00,500.00", "3,01,000.00")
        val outcome = receive("CITYBANK", another, "14:20")
        assertTrue(outcome is Received.Added || outcome == Received.Review, "$outcome")
        assertEquals(1, moves().size)
        // The person's own second transfer: both of its messages are about that one.
        data = data.copy(transactions = data.transactions.filterNot { it.smsKey == SmsImport.key(another, "0") }, checkpoints = data.checkpoints.filterNot { it.smsKey == SmsImport.key(another, "b") })
        assertIs<Received.Added>(receive("bKash", bkashToCity("18,990.00", "CLM1TA2CZ2", "14:19"), "14:19"))
        assertIs<Received.Exists>(receive("CITYBANK", another, "14:20"))
        assertEquals(1_899_000L to 30_100_000L, balance(bkash) to balance(city))
    }

    /** Tk 5 for sending money, and Tk 5 for the transfer an hour later, whose other side was told first. */
    @Test
    fun eachMessageBringsItsOwnFee() {
        receive("bKash", "Send Money Tk 1,000.00 to 01811112222 successful. Ref 1. Fee Tk 5.00. Balance Tk 18,995.00. TrxID CLM1TA2CZ3 at 22/12/2026 13:30", "13:30")
        assertIs<Received.Added>(receive("CITYBANK", cityFromBkash, "14:01"))
        assertIs<Received.Exists>(receive("bKash", bkashToCity("18,490.00"), "14:02"))
        assertEquals(listOf(500L, 500L), data.live().transactions.filter { it.smsKey!!.endsWith(":1") }.map { it.amount })
        assertEquals(1_849_000L, balance(bkash))
    }

    /** The bank names another bank, and nobody's number: it can be the person's own account there, or somebody else's. */
    @Test
    fun moneyFromABankWhereThePersonIsTooIsAskedAboutOnce() {
        fun text(amount: String, balance: String) = "BDT $amount is credited to your A/C 1501***3001 on 22/12/26 02:00 PM by NPSB transfer from City Bank. Avl. balance BDT $balance"
        assertEquals("waits: It came from City Bank. If not from your own account there, make it income.", outcome("BRACBANK", text("2,000.00", "52,000.00")))
        add("BRACBANK", text("2,000.00", "52,000.00")) { copy(type = EntryType.INCOME, accountId = brac, toAccountId = null, categoryId = data.categories.first { it.kind == CategoryKind.INCOME }.id) }
        assertTrue(outcome("BRACBANK", text("3,000.00", "55,000.00")).startsWith("Received ৳3,000"), outcome("BRACBANK", text("3,000.00", "55,000.00")))
    }

    // ---- An account and its cards ---------------------------------------------------------------

    /** "Withdrawn from A/C ***4567 with Card ***1234": the balance is the account's, and so is the message. */
    @Test
    fun aCardInAMessageAboutAnAccountIsNoCreditCard() {
        val texts = listOf(
            "BDT 5,000.00 withdrawn from your A/C ***4567 with Card ***1234 at CITY ATM on 22-DEC-26. Avl Bal BDT 95,000.00",
            "Your Debit Card ***1234 of A/C ***4567 was used for BDT 500.00 at SHWAPNO on 22-DEC-26. Avl Bal BDT 94,500.00",
            "BDT 1,600.00 debited from your A/C ***4567 for Credit Card 4***1234 bill payment on 22-Dec-26 11:45. Avl Bal BDT 3,05,650.00",
            "BDT 575.00 is debited from your A/C 1501***4567 on 22/12/26 as Debit Card annual fee. Avl. balance BDT 45,000.00",
        )
        for (text in texts) {
            val read = item("CITYBANK", text)
            assertEquals(false to "4567", read.parsed.isCard to read.parsed.accountDigits, text)
            val offered = SmsImport.suggestAccount(SmsImport.build(text, LedgerData(categories = data.categories), TODAY, emptyMap(), sender = SmsSender("CITYBANK")), "BDT")
            assertEquals(AccountType.BANK to "City Bank 4567", offered?.let { it.type to it.name }, text)
        }
        for (text in listOf(
            "Your City Bank Credit Card 4***1234 was used for BDT 500.00 at AARONG on 22-DEC-26. Available limit BDT 1,20,000.00",
            "BDT 500.00 has been charged to your credit card ending 1234 at DARAZ on 22-DEC-26.",
            "BDT 900.00 paid to DESCO A/C 12345678 by your City Bank Credit Card ending 1234 on 22-DEC-26.",
        )) assertEquals(true to "1234", item("CITYBANK", text).parsed.let { it.isCard to it.accountDigits }, text)
    }

    /** One bank, an account and a card there: which of the two the last message was about says nothing about the next. */
    @Test
    fun theCardsMessageDoesntTakeTheAccountsWithIt() {
        data = LedgerData(categories = data.categories)
        val account = account("City Bank", AccountType.BANK, 30_000_000)
        val card = account("City Bank Card", AccountType.CARD, 0)
        val purchase = "Your City Bank Credit Card 4***1234 was used for BDT 500.00 at AARONG on 22-DEC-26. Available limit BDT 1,20,000.00"
        fun debit(amount: String, balance: String) = "BDT $amount has been debited from your A/C ***4567 at SHWAPNO on 22-DEC-26. Avl Bal BDT $balance"
        assertIs<Received.Added>(receive("CITYBANK", debit("700.00", "2,99,300.00"), "10:00"))
        assertEquals("waits: It is about a card ending 1234. Is that City Bank Card?", outcome("CITYBANK", purchase))
        add("CITYBANK", purchase)
        assertIs<Received.Added>(receive("CITYBANK", debit("900.00", "2,98,400.00"), "16:00"))
        assertEquals(29_840_000L to -50_000L, balance(account) to balance(card))
        assertIs<Received.Added>(receive("CITYBANK", purchase.replace("500.00", "650.00"), "17:00"))
        assertEquals(-115_000L, balance(card))
    }

    /** "Payment of BDT 1,600.00 received": it came in, whatever "payment" says. */
    @Test
    fun aCardsThanksForItsBillSaysWhichWay() {
        for (text in listOf("Payment of BDT 1,600.00 received for your City Bank Credit Card 4***1234 on 22-DEC-26 11:45. Thank you.", "Payment of BDT 1,600.00 has been received against your City Bank card ending 1234 on 22-DEC-26.")) {
            val item = item("CITYBANK", text)
            assertEquals(Direction.CREDIT to Confidence.HIGH, item.parsed.direction to item.parsed.confidence, text)
            assertEquals(listOf("Paying a card is no income. Make it a transfer from the account that paid."), item.doubts, text)
        }
    }

    // ---- What a correction says -----------------------------------------------------------

    /** The message doesn't say which way the money went; the person does, by making it a transfer from Cash. */
    @Test
    fun aCorrectedTransferSaysWhoseMessageItIs() {
        val text = "Tk 5,000.00 cash in from agent 01911112222 done. Balance Tk 25,000.00. TrxID CLM1AB2CZ1 at 22/12/2026 14:30"
        val unclear = item("bKash", text).let { it.copy(parsed = it.parsed.copy(direction = null)) }
        val accounts = data.accounts.associateBy { it.id }
        val draft = unclear.draft.copy(type = EntryType.TRANSFER, accountId = cash, toAccountId = bkash, categoryId = null)
        fun settled(from: String, to: String) = SmsImport.settled(unclear.parsed, EntryType.TRANSFER, accounts[from], accounts[to]).direction
        assertEquals(Direction.CREDIT, settled(cash, bkash))
        assertEquals(Direction.DEBIT, settled(bkash, cash))
        assertEquals(Direction.CREDIT, settled(city, bkash))
        assertNull(SmsImport.settled(unclear.parsed, EntryType.INCOME, accounts[bkash], null).direction)

        val corrected = unclear.copy(draft = draft, parsed = SmsImport.settled(unclear.parsed, EntryType.TRANSFER, accounts[cash], accounts[bkash]))
        assertEquals(bkash, SmsImport.ownAccountId(corrected))
        save(SmsImport.add(data, corrected, Clock(TODAY, "14:30:00"), now = moment++).records)
        assertEquals(500_000L to 2_500_000L, balance(cash) to balance(bkash))
    }

    @Test
    fun aTransferWithoutADirectionIsRememberedForTheRightAccount() {
        // Its amount and its balance, and nothing that says in or out.
        val text = "Tk 700.00 Nagad wallet adjustment done. Balance Tk 5,700.00. TxnID 73ABCDEZ 22/12/2026 14:30"
        assertNull(item("NAGAD", text).parsed.direction)
        add("NAGAD", text) { copy(type = EntryType.TRANSFER, accountId = cash, toAccountId = nagad, categoryId = null) }
        assertEquals(nagad, SmsImport.rememberedAccounts(data, TODAY)["nagad:"], "Not Cash")
    }
}
