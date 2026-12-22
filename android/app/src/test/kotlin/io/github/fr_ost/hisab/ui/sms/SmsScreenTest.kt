package io.github.fr_ost.hisab.ui.sms

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.phone.FakeSms
import io.github.fr_ost.hisab.phone.PhoneMaker
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Navigator
import io.github.fr_ost.hisab.ui.ScreenTest
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeHost
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

/** Import SMS as a person uses it: pasting, checking, adding and taking back, with and without accounts, and on every size of phone. */
class SmsScreenTest : ScreenTest() {
    private val today = Dates.today()
    private val yesterday = Dates.addDays(today, -1)
    private val demo get() = Demo.ledger(today, System.currentTimeMillis())

    /** A new ledger: the starter categories, and no account. */
    private val fresh get() = LedgerData(settings = Settings(), categories = Edits.starterCategories(1))

    private fun day(date: String) = date.split("-").reversed().joinToString("/")

    private val received = "You have received Tk 5,000.00 from 01711000000. Ref Rent. Fee Tk 0.00. Balance Tk 20,410.00. TrxID BLN7X2K9QP at ${day(yesterday)} 10:15"
    private val payment = "Payment Tk 1,250.00 to SHWAPNO (01800000000) successful. Balance Tk 19,160.00. TrxID BLN8Y3M1RS at ${day(yesterday)} 18:42"
    private val atm = "Your A/C ***4567 has been debited by BDT 3,000.00 on ${day(yesterday)} at ATM Gulshan. Available balance BDT 2,75,290.00"
    private val cashOut = "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 17,123.00. TrxID BIT9CD5E6F at ${day(yesterday)} 19:05"
    private val nagad = "Payment to 'Daraz' is successful.\nAmount: Tk 740.00\nTxnID: 71XKW2AB\nBalance: Tk 1,260.50\n${day(yesterday)} 20:15\nNagad"
    private val balance = "Your bKash account balance is Tk 8,000.00."
    private val dollars = "Dear Customer, USD 50.00 spent on your Credit Card ending 9876 at NETFLIX.COM on ${day(yesterday)}. Dutch-Bangla Bank"
    private val code = "Your OTP is 482913. Do not share it with anyone."
    private val offer = "Dear customer, enjoy 20% cashback at Star Kabab this Friday!"
    private val bangla = "আপনি ০১৭১১০০০০০০ নম্বর থেকে ৳৫০০.০০ টাকা পেয়েছেন। ফি ৳০.০০। ব্যালেন্স ৳১৫,৯১০.০০। TrxID BKA1B2C3D4"
    private val everything get() = together(received, payment, atm, cashOut, nagad, balance, dollars, code, offer)

    private fun together(vararg messages: String) = messages.joinToString("\n\n")
    private fun waiting(text: String, sender: String = "bKash", minutesAgo: Long = 60) = WaitingSms(SmsImport.fingerprint(text), text, sender, System.currentTimeMillis() - minutesAgo * 60_000)

    private val entries: List<Transaction> get() = app.repository.data.value!!.live().transactions.filter { it.smsKey != null }
    private fun until(text: String) = rule.waitUntil("“$text” shows", 20_000) { shows(text) }
    private fun gone(text: String) = rule.waitUntil("“$text” is gone", 20_000) { !shows(text) }

    /** Open the page; `phone`: messages the phone kept, `shared`: text handed over by another app, `auto`: what is certain is added. */
    private fun open(
        ledger: LedgerData = demo, size: String = "w392dp-h850dp", dark: Boolean = false, letters: Float = 1f,
        phone: List<WaitingSms> = emptyList(), shared: String? = null, auto: Boolean = false, reads: Boolean = false,
    ) {
        app.preferences.addsCertainSms.value = auto
        app.preferences.readsSms.value = reads
        if (reads) shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.POST_NOTIFICATIONS)
        app.repository.bringBack(phone)
        app.sharedText.value = shared
        start(ledger, size, dark, letters, open = "sms")
        until("Import from SMS")
        if (shared != null) rule.waitUntil(20_000) { list.state.value.let { it.loaded && it.result != null } }
        if (phone.isNotEmpty()) rule.waitUntil(20_000) { list.state.value.let { it.loaded && it.messages.size >= phone.size } }
        rule.waitForIdle()
    }

    private val list get() = app.desk["sms"] as SmsList

    /** The button, not the step of that name under "How it works". */
    private fun press(text: String) {
        rule.onNode(hasText(text) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun copy(text: String) = app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SMS", text))

    // ---- Pasting ---------------------------------------------------------------------------

    @Test
    fun aCopiedMessageIsReadWithOneTapAddedAndTakenBack() {
        open()
        shoot("empty")
        assertTrue(shows("Read bank SMS automatically"))
        copy(cashOut)
        press("Paste")
        until("1 to review")
        rule.waitForIdle()
        shoot("one")
        assertTrue(shows("From, bKash") && shows("To, Cash") && shows("Transfer, not spending"))
        assertTrue(shows("Also record the ৳37 fee as an expense") && shows("Update bKash balance to ৳17,123.00"))
        assertEquals(emptyList<Transaction>(), entries)

        tap("Add")
        until("Transaction added")
        rule.waitForIdle()
        shoot("one-added")
        assertEquals(listOf(37_00L, 2_000_00L), entries.map { it.amount }.sorted())
        assertTrue(shows("All done") && shows("bKash balance from the SMS saved: ৳17,123.00") && shows("Fee ৳37"))

        reach("Take off the list")
        tap("Undo")
        until("The message is back on the list.")
        assertEquals(emptyList<Transaction>(), entries)
        assertTrue(shows("1 to review"))
    }

    @Test
    fun pastingIntoTheEmptyBoxReadsAtOnceAndTypingWaits() {
        open()
        press("Paste")
        until("The clipboard is empty.")
        val box = rule.onNode(hasSetTextAction())
        box.performTextInput("Payment Tk 350.00 ")
        rule.waitForIdle()
        shoot("typed")
        assertTrue(list.state.value.messages.isEmpty())
        box.performTextInput("to Daraz (01712345678) successful.")
        tap("Read")
        until("1 to review")
        assertTrue(shows("Daraz") && shows("−৳350"))
        // Into the empty box: at once, and the box is empty again for the next.
        rule.onNode(hasSetTextAction()).performTextInput(payment)
        rule.waitUntil(20_000) { list.state.value.messages.size == 2 }
        rule.waitForIdle()
        assertEquals("", list.typed)
        // The same once more is shown, not listed twice.
        rule.waitUntil(20_000) { !list.state.value.reading }
        reach("Paste or type an SMS…")
        rule.onNode(hasSetTextAction()).performTextInput(payment)
        until("That message is already in the list below.")
        assertEquals(2, list.state.value.messages.size)
    }

    @Test
    fun whatAnotherAppSharesIsAddedWhenItIsCertain() {
        open(shared = together(payment, nagad, code), auto = true)
        until("Transaction added")
        shoot("shared")
        assertEquals(1_250_00L, entries.single().amount)
        assertTrue(shows("Read 3 messages · 1 added · 1 not a transaction") && shows("1 to review"))
        // One Undo for what was added by itself.
        tap("Undo")
        until("The message is back on the list.")
        assertEquals(emptyList<Transaction>(), entries)
        // Shared while the page is open.
        app.sharedText.value = received
        until("Transaction added")
        assertEquals(5_000_00L, entries.single().amount)
    }

    // ---- Checking and correcting ------------------------------------------------------------

    @Test
    fun whatIsMissingIsAskedAtItsField() {
        open(shared = dollars)
        assertTrue(shows("The message is in USD; Credit card 9876 uses BDT. Enter the amount in BDT."))
        reach("Skip", exact = true)
        tap("Add")
        until("Edit before adding")
        shoot("fix")
        assertTrue(shows("Enter an amount."))
        rule.onNode(hasContentDescription("Amount, ", substring = true) and hasSetTextAction()).performTextReplacement("6100")
        rule.waitForIdle()
        assertFalse(shows("Enter an amount."))
        tap("Add")
        until("Transaction added")
        gone("Edit before adding")
        assertEquals(6_100_00L, entries.single().amount)
    }

    @Test
    fun whatIsChangedInTheSheetStaysOnTheCardEvenWhenThePhoneIsTurned() {
        open(shared = cashOut)
        reach("Skip", exact = true)
        tap("Edit")
        until("Edit before adding")
        shoot("edit")
        rule.onNode(hasText("Description", substring = true) and hasSetTextAction()).performTextReplacement("Eid shopping cash")
        rule.waitForIdle()
        recreate()
        until("Edit before adding")
        assertTrue(shows("Eid shopping cash"))
        tap("Close")
        gone("Edit before adding")
        // Another page and back.
        go("activity")
        go("sms")
        rule.waitUntil(20_000) { list.state.value.messages.isNotEmpty() }
        reach("Skip", exact = true)
        assertTrue(shows("Eid shopping cash"))
        tap("Add")
        until("Transaction added")
        assertTrue(entries.any { it.description == "Eid shopping cash" })
    }

    @Test
    fun whatIsLikelyIsAPillAndATapChangesIt() {
        open(shared = payment)
        reach("Skip", exact = true)
        tap("Category, ", exact = false)
        until("Search")
        shoot("pick-category")
        tap("Medical")
        until("Category, Medical")
        tap("For, Personal")
        until("For, Family")
        tap("Account, bKash")
        until("Which account is it about?")
        shoot("pick-account")
        tap("Cash")
        until("Account, Cash")
        tap("Add")
        until("Transaction added")
        val data = app.repository.data.value!!
        val entry = entries.single()
        assertEquals(listOf("Cash", "Medical", ExpenseScope.FAMILY), listOf(data.accounts.first { it.id == entry.accountId }.name, data.categories.first { it.id == entry.categoryId }.name, entry.scope))
    }

    /** What only the person can say is asked on the card, in words that say what to do about it. */
    @Test
    fun whatOnlyThePersonCanSayIsAskedOnItsCard() {
        val accounts = listOf("bKash" to AccountType.MOBILE_WALLET, "City Bank" to AccountType.BANK, "City Bank Card" to AccountType.CARD, "BRAC Bank" to AccountType.BANK, "Cash" to AccountType.CASH)
        val ledger = accounts.fold(fresh) { all, (name, type) -> all.withRecords(Edits.addAccount(all, AccountInput(name, type, "BDT", 50_000_00, Dates.addDays(today, -40)), Clock(today), holdsNow = false)) }
        val asked = mapOf(
            "BDT 3,000.00 has been debited from your A/C ***4567 for bKash 01799998888 on ${day(yesterday)} 10:00. Avl Bal BDT 47,000.00" to "It went to 01799998888. If that isn't your bKash, make it an expense.",
            "BDT 5,000.00 has been debited from A/C ***4567 on ${day(yesterday)} for DPS A/C ***9911 installment. Avl Bal BDT 42,000.00" to "Money you put aside isn't spent. Make it a transfer if you keep an account for it.",
            "BDT 4,000.00 has been debited from your A/C ***4567 on ${day(yesterday)} for Credit Card 4***1234 bill payment. Avl Bal BDT 38,000.00" to "Paying a card isn't spending again. Make it a transfer to the card.",
            "Your City Bank Credit Card 4***1234 was used for BDT 500.00 at AARONG on ${day(yesterday)}. Available limit BDT 1,20,000.00" to "It is about a card ending 1234. Is that City Bank Card?",
            "BDT 2,000.00 is credited to your A/C ***4567 on ${day(yesterday)} 02:00 PM by NPSB transfer from BRAC Bank. Avl. balance BDT 40,000.00" to "It came from BRAC Bank. If not from your own account there, make it income.",
            "BDT 10,000.00 credited to your A/C ***4567 by cash deposit on ${day(yesterday)}. Avl Bal BDT 50,000.00" to "Bringing your own cash to the bank is no income. Make it a transfer from Cash if it was yours.",
            "Dear Customer, your A/C ***4567 balance is BDT 61,000.00 as on ${day(Dates.addDays(today, -20))}." to "What is recorded after that day still counts.",
        )
        open(ledger, size = "w392dp-h4200dp", phone = asked.keys.mapIndexed { at, text -> waiting(text, "CITYBANK", minutesAgo = 90L - at) }, reads = true)
        rule.waitUntil(20_000) { asked.values.all { shows(it) } }
        shoot("asked-long")
    }

    @Test
    fun theMessagesOwnAccountStaysItsOwnWhenItIsSomethingElse() {
        val cashIn = "Cash In Tk 5,000.00 from 01711000000 successful. Fee Tk 0.00. Balance Tk 25,410.00. TrxID BLN7X2K9QP at ${day(yesterday)} 10:15"
        open(size = "w392dp-h1600dp", shared = cashIn)
        assertTrue(shows("From, Cash") && shows("To, bKash") && shows("Update bKash balance to ৳25,410.00"))
        tap("Edit")
        until("Edit before adding")
        // It wasn't the person's own cash: somebody paid it in. It came to bKash all the same.
        tap("Income")
        assertTrue(shows("Received in, bKash"))
        assertTrue("its balance too", shows("Update bKash balance to ৳25,410.00"))
        tap("Transfer")
        assertTrue("and back", shows("From, Cash") && shows("To, bKash"))
        tap("Income")
        tap("Gifts")
        tap("Add")
        until("Transaction added")
        val data = app.repository.data.value!!.live()
        val bkash = data.accounts.first { it.name == "bKash" }.id
        assertEquals(listOf(EntryType.INCOME, bkash), entries.single().let { listOf(it.type, it.accountId) })
        assertEquals(bkash, data.checkpoints.single { it.smsKey != null }.accountId)
    }

    @Test
    fun moneyThatCameInFromAnotherOwnAccountGoesToTheMessagesOwn() {
        open(size = "w392dp-h1600dp", shared = received)
        assertTrue(shows("Account, bKash") && shows("+৳5,000"))
        tap("Edit")
        until("Edit before adding")
        tap("Transfer")
        assertTrue(shows("To, bKash") && !shows("From, bKash"))
        assertTrue(shows("Update bKash balance to ৳20,410.00"))
    }

    @Test
    fun anAccountHisabCouldNotTellIsNotGuessedWhenTheTypeChanges() {
        open(size = "w392dp-h1600dp", shared = "Your A/C ***8888 has been debited by BDT 3,000.00 on ${day(yesterday)}. Available balance BDT 2,75,290.00")
        assertTrue(shows("No account ending 8888 yet."))
        tap("Edit")
        until("Edit before adding")
        tap("Income")
        tap("Expense")
        assertTrue(shows("Paid from, Choose an account"))
        assertFalse(shows("balance to ৳2,75,290.00"))
    }

    @Test
    fun onePutOnTheListAlreadyRecordedIsLinkedToIt() {
        val data = demo
        val groceries = EntryInput(
            EntryType.EXPENSE, 1_250_00, yesterday, accountId = data.accounts.first { it.name == "bKash" }.id,
            categoryId = data.categories.first { it.name == "Food" }.id, scope = ExpenseScope.PERSONAL, description = "Weekly groceries",
        )
        open(data.withRecords(listOf(Edits.addTransaction(data, groceries, Clock(today)))), size = "w392dp-h1200dp", shared = payment, auto = true)
        until("Possible duplicate")
        shoot("duplicate")
        assertTrue(shows("This looks recorded already:") && shows("Weekly groceries"))
        tap("Same, link it")
        until("Linked to the recorded transaction")
        assertEquals("Weekly groceries", entries.single().description)
        until("Weekly groceries · bKash · Food · Personal")
        shoot("duplicate-linked")
    }

    @Test
    fun theOtherHalfOfATransferIsJoinedToIt() {
        val data = demo
        val bank = data.accounts.first { it.name == "Salary account 4567" }.copy(name = "City Bank 4567")
        val sent = EntryInput(
            EntryType.EXPENSE, 1_000_00, yesterday, accountId = bank.id,
            categoryId = data.categories.first { it.name == "Other" && it.kind == CategoryKind.EXPENSE }.id, scope = ExpenseScope.PERSONAL, description = "NPSB transfer",
        )
        val addMoney = "Add Money Tk 1,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 16,410.00. TrxID BIU9EF7G8H at ${day(yesterday)} 12:05"
        open(data.withRecords(listOf(bank, Edits.addTransaction(data, sent, Clock(today)))), size = "w392dp-h1200dp", shared = addMoney)
        until("linking makes one transfer out of the two halves")
        shoot("halves")
        tap("Same, link it")
        until("The two are one transfer now")
        assertEquals(EntryType.TRANSFER, entries.single().type)
    }

    @Test
    fun aBalanceIsSavedToItsAccount() {
        open(shared = balance)
        reach("Save balance")
        assertTrue(shows("Set bKash balance to ৳8,000.00") && shows("what Hisab shows now."))
        tap("Save balance")
        until("Balance updated from the SMS")
        until("bKash balance set to ৳8,000.00")
        val bkash = app.repository.data.value!!.accounts.first { it.name == "bKash" }
        rule.waitUntil(20_000) { app.repository.book.value!!.summary(bkash.id)!!.balance == 8_000_00L }
    }

    @Test
    fun aRefusedSavingShowsOnTheCardAndTheCardStays() {
        open(size = "w392dp-h1200dp", shared = cashOut)
        val lock = SQLiteDatabase.openDatabase(app.getDatabasePath("hisab.db").path, null, SQLiteDatabase.OPEN_READWRITE)
        lock.beginTransaction()
        try {
            tap("Add")
            until("Couldn't add")
            shoot("refused")
            assertTrue(shows("Couldn't save: this phone's storage may be full. Nothing was changed."))
        } finally {
            lock.endTransaction()
            lock.close()
        }
        tap("Add")
        until("Transaction added")
        assertEquals(2, entries.size)
    }

    // ---- Accounts ----------------------------------------------------------------------------

    @Test
    fun withoutAnAccountTheMessagesSayWhich() {
        open(fresh)
        shoot("no-account")
        assertTrue(shows("Add an account first") && shows("Add an account"))
        app.sharedText.value = together(received, payment, cashOut, nagad, atm)
        until("5 to review")
        rule.waitForIdle()
        shoot("accounts")
        assertTrue(shows("Bank 4567"))
        tap("Add bKash")
        until("bKash added")
        until("Accounts found in your messages")
        shoot("accounts-added")
        // Two of the three are complete now; the cash out still lacks Cash.
        tap("Add 2 ready")
        until("2 transactions added")
        reach("No Cash account yet for this withdrawal.")
    }

    /** The page with a navigator of the test's own: what it opens can be looked at, and answered as the sheets do. */
    private fun alone(): Navigator {
        val nav = Navigator()
        val notices = Notices()
        activity {
            it.setContent {
                val book by app.repository.book.collectAsState()
                HisabTheme(dark = false) {
                    CompositionLocalProvider(LocalApp provides app, LocalNotices provides notices, LocalNav provides nav, LocalBook provides book!!) {
                        Box {
                            SmsScreen()
                            NoticeHost(Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        return nav
    }

    @Test
    fun anAccountMadeForAMessageIsUsedAndTheMessagesOnItAreAdded() {
        open(fresh, size = "w392dp-h2600dp", shared = together(payment, cashOut, atm), auto = true)
        until("3 to review")
        val nav = alone()
        until("3 to review")
        // From the message: its name, kind and currency, and what it held just before.
        tap("Add Bank 4567 as an account")
        val bank = nav.sheets.single().sheet as Sheet.NewAccount
        assertEquals(Sheet.NewAccount("Bank 4567", AccountType.BANK, "BDT", 2_78_290_00, yesterday, bank.resultKey), bank)
        nav.closeSheets()
        // For any other account the form is empty.
        tap("Add another account")
        assertEquals(Sheet.NewAccount("", null, null, null, null, OWN_MADE), nav.sheets.single().sheet)
        nav.closeSheets()
        // Looked over first, and changed: under a name of the person's own it is the message's account all the same.
        tap("Add Bank 4567 as an account")
        val key = (nav.sheets.single().sheet as Sheet.NewAccount).resultKey!!
        val id = Ids.new()
        app.repository.edit { Edits.addAccount(it, AccountInput("Salary", AccountType.BANK, "BDT", 2_78_290_00, Dates.addDays(yesterday, -1)), Clock(today), holdsNow = false, id = id) }
        activity { nav.results[key] = id; nav.closeSheets() }
        until("From, Salary")
        assertEquals(emptyMap<String, String>(), nav.results.toMap())
        // It lacks Cash still; with that, it was certain and is added by itself, as pasted messages are.
        tap("Add Cash as an account")
        val cash = nav.sheets.single().sheet as Sheet.NewAccount
        assertEquals("Cash" to AccountType.CASH, cash.name to cash.type)
        val money = Ids.new()
        app.repository.edit { Edits.addAccount(it, AccountInput("Wallet", AccountType.CASH, "BDT", 0, Dates.addDays(yesterday, -1)), Clock(today), holdsNow = false, id = money) }
        activity { nav.results[cash.resultKey!!] = money; nav.closeSheets() }
        until("Transaction added")
        assertEquals(id to money, entries.single().let { it.accountId to it.toAccountId })
        tap("Open")
        assertEquals(Sheet.EditEntry(entries.single().id), nav.sheets.single().sheet)
    }

    @Test
    fun aCategoryMadeForAMessageIsUsed() {
        open(size = "w392dp-h2600dp", shared = payment)
        val nav = alone()
        until("1 to review")
        reach("Skip", exact = true)
        tap("Category, Food")
        until("New category")
        tap("New category")
        val asked = nav.sheets.single().sheet as Sheet.NewCategory
        assertEquals(CategoryKind.EXPENSE, asked.kind)
        val id = Ids.new()
        app.repository.commit(listOf(app.repository.data.value!!.categories.first { it.name == "Food" }.copy(id = id, name = "Superstore")))
        activity { nav.results[asked.resultKey!!] = id; nav.closeSheets() }
        until("Category, Superstore")
        tap("Add")
        until("Transaction added")
        assertEquals(id, entries.single().categoryId)
    }

    // ---- Messages of the phone -----------------------------------------------------------------

    @Test
    fun aSenderIsLeftOutForGoodAndTakenBack() {
        open(size = "w392dp-h1200dp", phone = listOf(waiting(payment, sender = "MYSHOP")), reads = true)
        assertTrue(shows("Hisab couldn't add these on its own.") && shows("Hisab hasn't added a message from “MYSHOP” before."))
        shoot("waiting")
        tap("Payment Tk", exact = false)
        until("From MYSHOP")
        tap("More for this message")
        shoot("waiting-menu")
        tap("Never read messages from “MYSHOP”")
        until("Hisab no longer reads messages from “MYSHOP”")
        until("1 sender ignored")
        tap("1 sender ignored")
        until("Senders you ignore")
        shoot("senders")
        tap("Read messages from MYSHOP again")
        until("Messages from “MYSHOP” are read again")
        assertEquals(emptySet<String>(), app.preferences.ignoredSenders.value)
        assertTrue(shows("To leave a sender out, tap ⋮ on one of its messages."))
    }

    @Test
    fun skippingAllAsksFirst() {
        open(phone = listOf(waiting(payment), waiting(received), waiting(cashOut)))
        reach("3 to review")
        tap("More for this list")
        shoot("list-menu")
        tap("Skip all")
        assertTrue(shows("Skip all 3 messages?"))
        shoot("skip-all")
        tap("Cancel")
        assertEquals(3, list.state.value.messages.size)
        tap("More for this list")
        tap("Skip all")
        tap("Skip all")
        until("3 messages skipped")
        assertEquals(emptyList<WaitingSms>(), app.repository.waiting.value)
        tap("Undo")
        until("The messages are back on the list.")
        assertEquals(3, app.repository.waiting.value.size)
    }

    @Test
    fun twoHundredWaitingAreAddedWithOneTap() {
        val texts = (1..200).map { "Payment Tk ${100 + it}.00 to Shop $it (01712345678) successful. Balance Tk ${90_000 - it}.00. TrxID BIU1EF${1000 + it} at ${day(yesterday)} 10:${10 + it % 50}" }
        open(phone = texts.mapIndexed { at, text -> waiting(text, minutesAgo = at + 1L) }, reads = true)
        until("200 to review")
        shoot("many")
        tap("Add 200 ready")
        rule.waitUntil(120_000) { shows("200 transactions added") }
        until("All done")
        shoot("many-added")
        assertEquals(200, entries.size)
        tap("Undo")
        until("The messages are back on the list.")
        assertEquals(emptyList<Transaction>(), entries)
        assertEquals(200, app.repository.waiting.value.size)
    }

    // ---- Reading by itself ------------------------------------------------------------------------

    @Test
    fun readingByItselfSaysWhetherItIsOnAndWhatCameOfIt() {
        open(shared = payment, auto = true, reads = true)
        until("Transaction added")
        assertTrue(shows("On · last added: Yesterday, 6:42 pm"))
        reach("Clear finished")
        tap("Clear finished")
        until("Last added: Shwapno")
        shoot("on")
        assertTrue(shows("On · bank and wallet SMS are added as they arrive") && shows("Read the last 30 days"))
        tap("Automatic reading")
        until("Turn on automatic reading")
        assertFalse(app.preferences.readsSms.value)
    }

    @Test
    fun aPermissionTakenBackIsSaidAndMendedFromHere() {
        app.preferences.readsSms.value = true
        app.preferences.addsCertainSms.value = false
        start(open = "sms")
        until("Automatic reading has stopped")
        shoot("lost")
        assertTrue(shows("Allow it again"))
        tap("Turn it off")
        until("Turn on automatic reading")
        assertFalse(app.preferences.readsSms.value)
    }

    /** What the person says to Android's own question. */
    private fun androidAllows() = activity {
        val asked = shadowOf(it).lastRequestedPermission
        ReflectionHelpers.setField(Activity::class.java, it, "mHasCurrentPermissionsRequest", false)
        shadowOf(app).grantPermissions(*asked.requestedPermissions)
        it.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size) { PackageManager.PERMISSION_GRANTED })
    }

    @Test
    fun allowedAgainWhatCameMeanwhileIsReadToo() {
        app.preferences.readsSms.value = true
        app.preferences.smsReadUntil = System.currentTimeMillis() - 26 * 3_600_000L
        FakeSms.inbox(app).messages += IncomingSms("bKash", payment, System.currentTimeMillis() - 3_600_000L)
        start(open = "sms")
        until("Automatic reading has stopped")
        assertEquals(emptyList<Transaction>(), entries)
        tap("Allow it again")
        tap("Agree")
        androidAllows()
        until("Added 1 transaction from SMS")
        assertEquals(1_250_00L, entries.single().amount)
        assertTrue(shows("bank and wallet SMS are added as they arrive"))
    }

    /** The phone is turned while the last 30 days are read: what came of it is said all the same. */
    @Test
    fun turnedWhileReadingTheResultIsStillSaid() {
        FakeSms.inbox(app).messages += IncomingSms("bKash", payment, System.currentTimeMillis() - 3_600_000L)
        app.preferences.remember(SmsAccess.AGREED, "1")
        open(reads = true)
        val turned = CountDownLatch(1)
        val busy = CountDownLatch(1)
        val other = thread { runBlocking { SmsReading.betweenReadings { busy.countDown(); turned.await() } } }
        busy.await()
        tap("Read the last 30 days")
        recreate()
        turned.countDown()
        other.join()
        until("Read 1 message · 1 added")
        assertEquals(1_250_00L, entries.single().amount)
        // Said once.
        rule.waitUntil(20_000) { SmsReading.recent.value == null }
    }

    @Test
    fun allowedAgainWhatCameMeanwhileIsRead() {
        app.preferences.readsSms.value = true
        app.preferences.smsReadUntil = System.currentTimeMillis() - 3 * 86_400_000L
        FakeSms.inbox(app).messages += IncomingSms("bKash", payment, System.currentTimeMillis() - 86_400_000L)
        start(demo, open = "sms")
        until("Automatic reading has stopped")
        tap("Allow it again")
        tap("Agree")
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        activity {
            val asked = shadowOf(it).lastRequestedPermission
            it.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size) { PackageManager.PERMISSION_GRANTED })
        }
        until("Automatic reading")
        rule.waitUntil("what came meanwhile is added", 20_000) { entries.size == 1 }
        assertEquals("Shwapno", entries.single().description)
    }

    @Test
    fun helpSaysWhatToDoOnThisPhone() {
        open(size = "w392dp-h1300dp")
        tap("How it works")
        until("If messages are added late")
        shoot("help")
        assertTrue(shows("Put its last digits in the account's name"))
        // What each maker's phones ask for: PhoneMakerTest.
        PhoneMaker.other.steps.forEach { assertTrue(it, shows(it)) }
    }

    // ---- For everyone --------------------------------------------------------------------------------

    @Test
    fun hiddenAmountsAreNowhereOnThePage() {
        app.preferences.hideAmounts.value = true
        open(size = "w392dp-h3000dp", shared = together(received, cashOut, atm, nagad, balance))
        shoot("hidden-long")
        val said = rule.onAllNodes(SemanticsMatcher("anything") { true }).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        listOf("5,000", "20,410", "2,000", "17,123", "3,000", "2,75,290", "740", "1,260", "8,000").forEach { amount -> assertEquals(emptyList<String>(), said.filter { amount in it }) }
    }

    @Test
    fun everythingToTapIsLargeEnoughAndHasAName() {
        open(size = "w360dp-h4400dp", letters = 1.3f, shared = everything)
        shoot("everything-small-long")
        rule.onAllNodes(SemanticsMatcher("can be tapped") { SemanticsActions.OnClick in it.config }).fetchSemanticsNodes().forEach { node ->
            val name = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText)?.text)
            assertTrue("Nothing says what this is: ${node.config}", name.any { it.isNotBlank() })
            with(node.layoutInfo.density) {
                assertTrue("$name is ${node.touchBoundsInRoot.height.toDp()} high", node.touchBoundsInRoot.height >= 47.5.dp.toPx())
                assertTrue("$name is ${node.touchBoundsInRoot.width.toDp()} wide", node.touchBoundsInRoot.width >= 47.5.dp.toPx())
            }
        }
    }

    // ---- How it looks -----------------------------------------------------------------------------------

    @Test
    fun everyKindOfMessage() {
        open(size = "w392dp-h3600dp", shared = everything)
        assertTrue(shows("7 to review") && shows("9 messages") && shows("Read 9 messages · 2 not transactions"))
        shoot("everything-long")
        tap("Add 4 ready")
        until("4 transactions added")
        rule.waitForIdle()
        shoot("everything-added-long")
        assertTrue(shows("3 to review"))
        // Something else can be looked at all the same.
        tap("Review anyway")
        rule.waitUntil(20_000) { shows("4 to review") }
    }

    @Test
    fun everyKindOfMessageInTheDark() {
        open(size = "w392dp-h3600dp", dark = true, shared = everything)
        shoot("everything-dark-long")
    }

    @Test
    fun longNamesAndLargeAmounts() {
        val names = listOf("Dutch-Bangla Bank Savings Account 2" to AccountType.BANK, "Dutch-Bangla Bank Nexus Debit Card 9876" to AccountType.CARD, "Cash in the drawer at home" to AccountType.CASH)
        val ledger = names.fold(fresh) { all, (name, type) -> all.withRecords(Edits.addAccount(all, AccountInput(name, type, "BDT", 12_34_56_789_50, Dates.addDays(today, -40)), Clock(today), holdsNow = false)) }
        val mall = "Dear Customer, your DBBL A/C has been debited by BDT 12,34,567.50 on ${day(yesterday)} at Bashundhara City Shopping Complex. Balance BDT 12,22,22,222.00. Dutch-Bangla Bank"
        open(ledger, size = "w360dp-h2600dp", letters = 1.3f, shared = together(mall, "Your A/C ***4567 has been debited by BDT 3,000.00 on ${day(yesterday)} at ATM Gulshan. Dutch-Bangla Bank", bangla))
        assertTrue(shows("−৳12,34,567.50"))
        shoot("names-long")
    }

    @Test
    fun theSheetWithLargeLettersAndSideways() {
        open(size = "w360dp-h640dp", letters = 1.3f, dark = true, shared = cashOut)
        reach("Skip", exact = true)
        tap("Edit")
        until("Edit before adding")
        shoot("edit-small")
    }

    @Test
    fun sideways() {
        open(size = "w640dp-h360dp", phone = listOf(waiting(cashOut)))
        shoot("sideways")
        reach("Skip", exact = true)
        tap("Edit")
        until("Edit before adding")
        shoot("edit-sideways")
    }

    @Test
    fun onATablet() {
        open(size = "w900dp-h1200dp", shared = everything)
        shoot("tablet")
    }
}
