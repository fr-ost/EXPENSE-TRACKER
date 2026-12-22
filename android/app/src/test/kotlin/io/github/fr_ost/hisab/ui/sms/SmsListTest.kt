package io.github.fr_ost.hisab.ui.sms

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsStatus
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.data.WaitingSms
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The list behind Import SMS, driven without a screen: reading, the person's changes, adding, and taking it back. */
@RunWith(RobolectricTestRunner::class)
class SmsListTest {
    private val app get() = ApplicationProvider.getApplicationContext<Context>() as HisabApplication
    private val today = Dates.today()
    private val yesterday = Dates.addDays(today, -1)
    private val page = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val work = Work()
    private lateinit var list: SmsList

    /** Where the list works, so that a test knows when it has nothing left to do. */
    private class Work : CoroutineDispatcher() {
        private val running = AtomicInteger()
        val idle: Boolean get() = running.get() == 0

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            running.incrementAndGet()
            Dispatchers.Default.dispatch(context) { try { block.run() } finally { running.decrementAndGet() } }
        }
    }

    private fun day(date: String) = date.split("-").reversed().joinToString("/")

    /** bKash 2,537 − 2,000 − 37 = 500, as it says. */
    private val cashOut = "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00. TrxID BIT9CD5E6F at ${day(yesterday)} 10:05"
    private val payment = "Payment Tk 350.00 to Daraz (01712345678) successful. Balance Tk 150.00. TrxID BIU1EF7G8H at ${day(yesterday)} 12:00"
    private val received = "You have received Tk 500.00 from 01812345678. Ref Lunch. Fee Tk 0.00. Balance Tk 650.00. TrxID BIU2EF7G8H at ${day(yesterday)} 15:30"
    private val code = "Your bKash verification code is 493021. Do not share it with anyone."
    private val balance = "Your bKash account balance is Tk 8,000.00."

    private lateinit var cash: String
    private lateinit var bkash: String

    private fun account(name: String, type: AccountType, opening: Long = 0) =
        Account(Ids.new(), name, type, "BDT", opening, Dates.addDays(today, -400), createdAt = System.currentTimeMillis())

    @Before
    fun begin() = runBlocking {
        app.repository.loaded()
        val wallet = account("bKash", AccountType.MOBILE_WALLET, 253_700)
        val notes = account("Cash", AccountType.CASH, 100_000)
        cash = notes.id
        bkash = wallet.id
        app.repository.commit(LedgerData(accounts = listOf(wallet, notes), categories = Edits.starterCategories(1)).let { it.accounts + it.categories })
        list = SmsList(app.repository, app.preferences, work)
        page.launch { list.follow() }
        Unit
    }

    @After
    fun end() = page.cancel()

    private fun caughtUp() = work.idle && app.repository.book.value?.all === app.repository.data.value && list.state.value.loaded

    /** The list once everything that has happened so far shows on it. */
    private suspend fun settled(): SmsListState {
        while (true) {
            val state = list.state.value
            val still = caughtUp()
            delay(2)
            if (still && caughtUp() && list.state.value === state) return state
        }
    }

    private suspend fun shown(until: (SmsListState) -> Boolean = { true }): SmsListState = try {
        withTimeout(20_000) {
            var state = settled()
            while (!runCatching { until(state) }.getOrDefault(false)) state = settled()
            state
        }
    } catch (e: TimeoutCancellationException) {
        throw AssertionError("The list never got there: ${list.state.value.messages.map { "${it.status} ${it.item.text.take(30)} ${it.item.issues} ${it.item.doubts} ${it.item.error}" }}", e)
    }

    private val entries: List<Transaction> get() = app.repository.data.value!!.live().transactions
    private fun balanceOf(id: String) = app.repository.data.value!!.let { io.github.fr_ost.hisab.core.Ledger(it).balance(id, today) }
    private fun keyOf(text: String) = SmsImport.fingerprint(text)
    private fun waiting(text: String, sender: String = "bKash", minutesAgo: Long = 60) = WaitingSms(keyOf(text), text, sender, System.currentTimeMillis() - minutesAgo * 60_000)
    private fun category(name: String) = app.repository.data.value!!.categories.first { it.kind == CategoryKind.EXPENSE && it.name == name }.id

    private suspend fun tellsUndo(told: Told?): Told? = told!!.undo!!.invoke()

    // ---- Reading ---------------------------------------------------------------

    @Test
    fun readsSeveralMessagesAndAddsNoneByItself() = runBlocking<Unit> {
        val told = list.read(listOf(cashOut, payment, received, code, balance).joinToString("\n\n"), auto = false)
        assertNull(told)
        val state = shown { it.messages.size == 5 && it.result != null }
        // In the order they were pasted.
        assertEquals(listOf(cashOut, payment, received, code, balance), state.messages.map { it.item.text })
        assertEquals(listOf(SmsStatus.READY, SmsStatus.READY, SmsStatus.READY, SmsStatus.IGNORED, SmsStatus.IGNORED), state.messages.map { it.status })
        assertEquals("Read 5 messages · 1 not a transaction", state.result)
        // The balance still has to be saved; the code needs nothing.
        assertEquals(4, state.toReview)
        assertEquals(listOf(cashOut, payment, received).map(::keyOf), state.ready)
        // The newest message that reports a balance is held against Hisab's: 2,537 − 2,037 − 350 + 500.
        assertTrue(state.messages[2].check!!.matches)
        assertEquals(emptyList<Transaction>(), entries)
    }

    @Test
    fun aNewerReadingIsOnTopAndTheSameMessageIsListedOnce() = runBlocking<Unit> {
        list.read(cashOut, auto = false)
        list.read("$payment\n\n${cashOut.uppercase()}", auto = false)
        val state = shown { it.messages.size == 2 && it.turn == 2 && it.result != null }
        assertEquals(listOf(payment, cashOut), state.messages.map { it.item.text })
        assertEquals("Read 1 message · 1 already in the list", state.result)

        val told = list.read(" $cashOut ", auto = true)
        assertEquals("That message is already in the list below.", told!!.text)
        // It is shown, and still not added.
        assertEquals(keyOf(cashOut), shown { it.turn == 3 }.focus)
        assertEquals(emptyList<Transaction>(), entries)
        assertEquals("Paste a message first.", list.read("  \n ", auto = true)!!.text)
    }

    @Test
    fun aPastedMessageThatThePhoneAlsoReceivedIsOneCard() = runBlocking<Unit> {
        app.repository.bringBack(listOf(waiting(payment), waiting(cashOut, minutesAgo = 90)))
        shown { it.messages.size == 2 }
        list.read(cashOut, auto = false)
        val state = shown { it.messages.size == 2 && it.messages[0].pasted }
        assertEquals(listOf(cashOut, payment), state.messages.map { it.item.text })
        assertEquals("bKash", state.messages[0].from!!.sender)
        list.add(listOf(keyOf(cashOut)))
        assertEquals(listOf(payment), app.repository.waiting.value.map { it.text })
    }

    // ---- Adding by itself ---------------------------------------------------------

    @Test
    fun addsWhatIsCertainAndTakesAllOfItBackAtOnce() = runBlocking<Unit> {
        app.preferences.addsCertainSms.value = true
        val told = list.read(listOf(cashOut, payment, received, code).joinToString("\n\n"), auto = true)!!
        assertEquals("3 transactions added", told.text)
        assertEquals("Balances updated from the SMS.", told.detail)
        var state = shown { s -> s.messages.count { it.status == SmsStatus.ADDED } == 3 }
        assertEquals("Read 4 messages · 3 added · 1 not a transaction", state.result)
        assertEquals(0, state.toReview)
        // The fee is an entry of its own.
        assertEquals(4, entries.size)
        assertEquals(65_000, balanceOf(bkash))
        assertEquals(300_000, balanceOf(cash))
        // The three balances agree with the entries: none of them needed a correction.
        assertTrue(app.repository.book.first { it!!.entries.newest.size == 4 }!!.ledger.corrections.none { it.amount != 0L })

        assertEquals("Undone", tellsUndo(told)!!.text)
        assertEquals(emptyList<Transaction>(), entries)
        assertEquals(253_700, balanceOf(bkash))
        state = shown { it.ready.size == 3 }
        // Taken back once is enough, and what the person took back isn't added by itself again.
        assertNull(tellsUndo(told))
        assertEquals("Those messages are already in the list below.", list.read("$cashOut\n\n$payment", auto = true)!!.text)
        assertEquals(emptyList<Transaction>(), entries)
    }

    @Test
    fun withTheSwitchOffNothingIsAddedWithoutATap() = runBlocking<Unit> {
        app.preferences.addsCertainSms.value = false
        assertNull(list.read("$cashOut\n\n$balance", auto = true))
        assertEquals(2, shown { it.result != null }.toReview)
        assertEquals(253_700, balanceOf(bkash))
    }

    @Test
    fun messagesFromThePhoneAreNeverAddedWithoutATap() = runBlocking<Unit> {
        app.preferences.addsCertainSms.value = true
        app.repository.bringBack(listOf(waiting(payment, sender = "MYSHOP", minutesAgo = 5), waiting(cashOut, minutesAgo = 50)))
        val state = shown { it.messages.size == 2 }
        // The newest first, as they came.
        assertEquals(listOf(payment, cashOut), state.messages.map { it.item.text })
        assertEquals(SmsStatus.REVIEW, state.messages[0].status)
        assertEquals(listOf("Hisab hasn't added a message from “MYSHOP” before."), state.messages[0].item.doubts)
        assertEquals(SmsStatus.READY, state.messages[1].status)
        list.read(received, auto = true)
        shown { s -> s.messages.any { it.status == SmsStatus.ADDED } }
        assertEquals(1, entries.size)
        assertEquals(2, app.repository.waiting.value.size)
    }

    // ---- Adding, once -------------------------------------------------------------------

    @Test
    fun twoTapsAddOnce() = runBlocking<Unit> {
        list.read(cashOut, auto = false)
        val told = List(6) { async(Dispatchers.Default) { list.add(listOf(keyOf(cashOut))) } }.awaitAll().filterNotNull()
        assertEquals("Transaction added", told.single().text)
        assertEquals("৳2,000 · Cash out. Balance updated from the SMS.", told.single().detail)
        assertEquals(2, entries.size)
        // Nothing is left to add.
        shown { it.messages.single().status == SmsStatus.ADDED }
        assertNull(list.add(listOf(keyOf(cashOut))))
    }

    @Test
    fun theSameMessageAgainIsAlreadyAdded() = runBlocking<Unit> {
        list.read(cashOut, auto = false)
        list.add(listOf(keyOf(cashOut)))
        shown { it.hasFinished }
        list.clearFinished()
        shown { it.messages.isEmpty() }
        list.read("  ${cashOut.replace(" ", "   ")}", auto = true)
        val state = shown { it.messages.size == 1 && it.result != null }
        assertEquals(SmsStatus.EXISTS, state.messages.single().status)
        assertEquals("Read 1 message · 1 already added", state.result)
        assertFalse(state.messages.single().canUndo)
        assertEquals(2, entries.size)
    }

    @Test
    fun undoneAndAddedAgain() = runBlocking<Unit> {
        app.repository.bringBack(listOf(waiting(cashOut)))
        val key = keyOf(cashOut)
        shown { it.messages.size == 1 }
        // All the while its card is there, and says what is so.
        val odd = CopyOnWriteArrayList<List<SmsStatus>>()
        page.launch { list.state.collect { state -> state.messages.map { it.status }.let { if (it.size != 1 || it[0] == SmsStatus.EXISTS) odd += it } } }
        repeat(25) {
            assertEquals("Transaction added", list.add(listOf(key))!!.text)
            assertTrue(shown { it.messages.single().status == SmsStatus.ADDED }.messages.single().canUndo)
            assertEquals(2, entries.size)
            assertEquals(50_000, balanceOf(bkash))
            assertEquals(emptyList<WaitingSms>(), app.repository.waiting.value)
            assertEquals("Undone", list.undo(key)!!.text)
            shown { !it.messages.single().finished }
            assertEquals(emptyList<Transaction>(), entries)
            assertEquals(253_700, balanceOf(bkash))
            assertEquals(listOf(key), app.repository.waiting.value.map { it.fingerprint })
        }
        assertEquals(emptyList<List<SmsStatus>>(), odd.toList())
    }

    @Test
    fun manyAtOnceInOneGoWithOneUndo() = runBlocking<Unit> {
        val messages = (1..40).map { "Payment Tk ${100 + it}.00 to Shop $it (01712345678) successful. Balance Tk ${9_000 - it}.00. TrxID BIU1EF${1000 + it} at ${day(yesterday)} ${10 + it / 12}:${10 + it % 12}" }
        app.preferences.trust("bKash", "bkash")
        app.repository.bringBack(messages.mapIndexed { index, text -> waiting(text, minutesAgo = 500L - index) })
        val state = shown { it.ready.size == 40 }
        assertEquals(40, state.toReview)
        val told = list.add(state.ready)!!
        assertEquals("40 transactions added", told.text)
        assertEquals(40, entries.size)
        assertEquals(896_000, balanceOf(bkash))
        assertNull(list.adding.value)
        assertEquals(0, shown { s -> s.messages.all { it.status == SmsStatus.ADDED } }.toReview)
        assertEquals("The messages are back on the list.", tellsUndo(told)!!.detail)
        assertEquals(emptyList<Transaction>(), entries)
        assertEquals(40, shown { it.ready.size == 40 }.messages.size)
        assertEquals(40, app.repository.waiting.value.size)
    }

    @Test
    fun theOneUndoLeavesOutWhatWasTakenBackAlready() = runBlocking<Unit> {
        val told = list.run { read("$cashOut\n\n$payment", auto = false); add(listOf(keyOf(cashOut), keyOf(payment)))!! }
        assertEquals(3, entries.size)
        list.undo(keyOf(payment))
        assertEquals(2, entries.size)
        list.add(listOf(keyOf(payment)))
        assertEquals(3, entries.size)
        // The payment was added anew since: this Undo isn't about it.
        tellsUndo(told)
        assertEquals("Daraz", entries.single().description)
    }

    // ---- Accounts --------------------------------------------------------------------------

    private val nagad = "Money Received.\nAmount: Tk 500.00\nSender: 01712345678\nRef: N/A\nTxnID: 73KQ1ZPL\nBalance: Tk 2,500.00\n${day(yesterday)} 11:20"

    @Test
    fun anAccountMadeForTheMessagesFindsThem() = runBlocking<Unit> {
        app.preferences.addsCertainSms.value = true
        list.read(nagad, auto = true)
        var state = shown { it.accounts.isNotEmpty() && it.result != null }
        val card = state.messages.single()
        assertEquals(SmsStatus.REVIEW, card.status)
        assertEquals(SmsImport.Missing.OWN, card.missing)
        val found = state.accounts.single()
        assertEquals("Nagad", found.suggestion.name)
        assertEquals(1, found.messages)
        // Before the message it held 2,000.
        assertEquals(200_000, found.suggestion.openingBalance)

        val told = list.addAccount(found.suggestion, found.currency)!!
        assertEquals("Nagad added", told.text)
        assertEquals("1 transaction added to it.", told.detail)
        val made = app.repository.data.value!!.live().accounts.single { it.name == "Nagad" }
        assertEquals(AccountType.MOBILE_WALLET, made.type)
        assertEquals(250_000, balanceOf(made.id))
        state = shown { it.messages.single().status == SmsStatus.ADDED && it.accounts.isEmpty() }

        // Taken back: the entry and the account.
        assertEquals("Undone", tellsUndo(told)!!.text)
        assertEquals(emptyList<Transaction>(), entries)
        assertTrue(app.repository.data.value!!.live().accounts.none { it.name == "Nagad" })
        assertEquals(1, shown { it.messages.single().missing == SmsImport.Missing.OWN }.accounts.size)
    }

    @Test
    fun anAccountMadeInTheSheetIsTheMessagesUnderAnyName() = runBlocking<Unit> {
        app.preferences.addsCertainSms.value = true
        list.read(nagad, auto = true)
        shown { it.messages.size == 1 && it.result != null }
        val mine = account("My other wallet", AccountType.MOBILE_WALLET, 200_000)
        app.repository.commit(listOf(mine))
        assertEquals("Transaction added", list.accountMade(mine.id, keyOf(nagad))!!.text)
        assertEquals(mine.id, entries.single().accountId)
        assertEquals(250_000, balanceOf(mine.id))
    }

    @Test
    fun anAccountMadeMeanwhileDoesNotAddThePhonesMessages() = runBlocking<Unit> {
        app.preferences.addsCertainSms.value = true
        app.repository.bringBack(listOf(waiting(nagad, sender = "NAGAD")))
        val state = shown { it.accounts.isNotEmpty() }
        assertEquals("Your messages now find it.", list.addAccount(state.accounts.single().suggestion, "BDT")!!.detail)
        assertNull(shown { it.messages.single().missing == null }.messages.single().missing)
        assertEquals(emptyList<Transaction>(), entries)
    }

    @Test
    fun anAccountPutAwayIsUsedAgain() = runBlocking<Unit> {
        val old = account("Nagad", AccountType.MOBILE_WALLET, 200_000).copy(isActive = false)
        app.repository.commit(listOf(old))
        list.read(nagad, auto = false)
        val card = shown { it.messages.size == 1 }.messages.single()
        assertEquals(old.id, card.sleeping!!.id)
        val told = list.addAccount(card.suggestion!!, "BDT")!!
        assertEquals("Nagad is active again", told.text)
        assertEquals(old.id, shown { it.messages.single().missing == null }.messages.single().item.draft.accountId)
        tellsUndo(told)
        assertFalse(app.repository.data.value!!.accounts.single { it.id == old.id }.isActive)
    }

    @Test
    fun theOtherSideOfATransferCanBeAnAccountMadeForIt() = runBlocking<Unit> {
        val addMoney = "Add Money Tk 1,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 3,537.00. TrxID BIU9EF7G8H at ${day(yesterday)} 12:05"
        list.read(addMoney, auto = false)
        val card = shown { it.messages.size == 1 }.messages.single()
        assertNull(card.item.draft.accountId)
        assertEquals(bkash, card.ownId)
        assertEquals(listOf("Choose the account the money came from (City Bank)."), card.remarks)
        val bank = account("City Bank 4567", AccountType.BANK, 5_000_000)
        app.repository.commit(listOf(bank))
        list.accountMade(bank.id, card.key, other = true)
        val done = shown { it.ready.size == 1 }.messages.single()
        assertEquals(bank.id to bkash, done.item.draft.accountId to done.item.draft.toAccountId)
        assertEquals(bank.id, done.otherId)
    }

    @Test
    fun aCategoryMadeForAMessageIsItsCategory() = runBlocking<Unit> {
        list.read(payment, auto = false)
        shown { it.messages.size == 1 }
        val made = app.repository.data.value!!.categories.first { it.kind == CategoryKind.EXPENSE }.copy(id = Ids.new(), name = "Presents")
        app.repository.commit(listOf(made))
        list.categoryMade(made.id, keyOf(payment))
        assertEquals(made.id, shown { it.messages.single().item.draft.categoryId == made.id }.messages.single().form.categoryId)
    }

    @Test
    fun whichOfTwoAccountsIsAskedOnTheCard() = runBlocking<Unit> {
        val second = account("bKash 2", AccountType.MOBILE_WALLET, 100_000)
        app.repository.commit(listOf(second))
        list.read("$payment\n\n$balance", auto = true)
        val (paid, reported) = shown { s -> s.messages.size == 2 && s.messages.all { it.choices.size == 2 } }.messages
        assertEquals(SmsStatus.REVIEW, paid.status)
        assertEquals(setOf(bkash, second.id), paid.choices.map { it.id }.toSet())
        assertNull(paid.missing)
        assertTrue(reported.balanceOnly)
        list.pickAccount(paid, second.id)
        list.pickAccount(reported, bkash)
        val state = shown { s -> s.messages.all { it.choices.isEmpty() } }
        assertEquals(SmsStatus.READY, state.messages[0].status)
        assertEquals(second.id, state.messages[0].item.draft.accountId)
        assertEquals(bkash, state.messages[1].reported!!.first.id)
        assertEquals(emptyList<Transaction>(), entries)
    }

    @Test
    fun whichOfTwoAccountsIsStillAskedWhenSomethingElseWasChanged() = runBlocking<Unit> {
        val second = account("bKash 2", AccountType.MOBILE_WALLET, 100_000)
        app.repository.commit(listOf(second))
        list.read(payment, auto = false)
        val card = shown { it.messages.singleOrNull()?.choices?.size == 2 }.messages.single()
        // Only its description was changed in the sheet, which counts as having checked every field.
        list.change(card.key) { it.copy(form = card.form.copy(description = "Shoes"), checked = true, pickedAccount = true) }
        val state = shown { it.messages.single().item.draft.description == "Shoes" }
        assertEquals(setOf(bkash, second.id), state.messages.single().choices.map { it.id }.toSet())
        // Hisab has a bKash account: it doesn't offer to add one.
        assertNull(state.messages.single().missing)
        assertEquals(emptyList<FoundAccount>(), state.accounts)
        list.pickAccount(state.messages.single(), second.id)
        list.add(shown { it.ready.size == 1 }.ready)
        assertEquals(second.id to "Shoes", entries.single().let { it.accountId to it.description })
    }

    @Test
    fun anAccountMadeOrPutAwayJustNowCounts() = runBlocking<Unit> {
        val second = account("bKash 2", AccountType.MOBILE_WALLET, 100_000)
        fun paid(round: Int) = "Payment Tk ${300 + round}.00 to Daraz (01712345678) successful. TrxID BIU1EF70$round at ${day(yesterday)} 12:0$round"
        repeat(8) { round ->
            app.repository.commit(listOf(second.copy(isActive = round % 2 == 0)))
            list.read(paid(round), auto = true)
            // With two bKash accounts it is a question; with one it is certain.
            assertEquals((round + 1) / 2, entries.size)
        }
    }

    // ---- Recorded already ----------------------------------------------------------------------

    private fun spend(amount: Long, description: String, accountId: String = bkash): Transaction {
        val id = Ids.new()
        val input = EntryInput(
            type = EntryType.EXPENSE, amount = amount, accountId = accountId, toAccountId = null, categoryId = category("Other"), scope = ExpenseScope.PERSONAL,
            countAsExpense = false, date = yesterday, time = null, description = description, notes = "", affectsBalance = true,
        )
        assertTrue(app.repository.edit { data -> listOf(Edits.addTransaction(data, input, Clock.now(), id, System.currentTimeMillis())) } is Outcome.Done)
        return entries.single { it.id == id }
    }

    @Test
    fun aRecordedOneIsShownBesideItAndCanBeLinked() = runBlocking<Unit> {
        val typed = spend(35_000, "New shoes")
        list.read(payment, auto = true)
        val card = shown { it.messages.singleOrNull()?.status == SmsStatus.DUPLICATE }.messages.single()
        assertEquals(typed.id, card.item.similar!!.id)
        assertFalse(card.joins)
        assertEquals(1, entries.size)

        val told = list.add(listOf(card.key), sameAs = typed.id)!!
        assertEquals("Linked to the recorded transaction", told.text)
        assertEquals("Balance updated from the SMS.", told.detail)
        val linked = entries.single()
        assertEquals("New shoes", linked.description)
        assertEquals("12:00", linked.time)
        assertEquals(15_000, balanceOf(bkash))
        assertEquals(SmsStatus.EXISTS, shown { it.messages.single().finished }.messages.single().status)

        // Undone, the recorded one is as it was, not gone.
        list.undo(card.key)
        assertNull(entries.single().time)
        assertNull(entries.single().smsKey)
        assertEquals(218_700, balanceOf(bkash))
        assertEquals(SmsStatus.DUPLICATE, shown { !it.messages.single().finished }.messages.single().status)
    }

    /** The card of a linked message keeps its Undo for as long as it is listed; the entry may be changed meanwhile. */
    @Test
    fun whatWasChangedInTheEntrySinceItWasLinkedIsKept() = runBlocking<Unit> {
        val typed = spend(35_000, "New shoes")
        list.read(payment, auto = true)
        val card = shown { it.messages.singleOrNull()?.status == SmsStatus.DUPLICATE }.messages.single()
        list.add(listOf(card.key), sameAs = typed.id)
        shown { it.messages.single().finished }
        app.repository.edit { data -> listOf(data.transactions.first { it.id == typed.id }.copy(description = "Shoes for Rafi", scope = ExpenseScope.FAMILY)) }

        val told = list.undo(card.key)!!
        assertEquals("It was changed again after that, so it can't be undone." to NoticeKind.PROBLEM, told.text to told.kind)
        assertEquals("Shoes for Rafi" to ExpenseScope.FAMILY, entries.single().let { it.description to it.scope })
        assertTrue(shown { !it.messages.single().busy }.messages.single().finished)

        // Deleted, it doesn't come back with the Undo; the message does.
        app.repository.edit { data -> Edits.deleteTransaction(data, typed.id) }
        assertEquals("Undone", list.undo(card.key)!!.text)
        assertEquals(emptyList<Transaction>(), entries)
        assertEquals(SmsStatus.READY, shown { !it.messages.single().finished }.messages.single().status)
    }

    /** Where a list works. What the coroutine called `SLOW` wakes up there waits until `release`. */
    private class Late : CoroutineDispatcher() {
        private val waiting = ConcurrentLinkedQueue<Runnable>()
        private val slow = ThreadLocal.withInitial { false }
        val holds: Boolean get() = waiting.isNotEmpty()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (slow.get()!!) {
                waiting += block
                return
            }
            Dispatchers.Default.dispatch(context) {
                slow.set(context[CoroutineName] == SLOW)
                try { block.run() } finally { slow.set(false) }
            }
        }

        fun release() = generateSequence(waiting::poll).forEach { Dispatchers.Default.dispatch(this, it) }
    }

    /** An SMS comes in just while an Undo is refused, and the list is worked out in between: the card must not stay busy. */
    @Test
    fun aRefusedUndoDoesntLeaveTheCardBusy() = runBlocking<Unit> {
        val typed = spend(35_000, "New shoes")
        val late = Late()
        val again = SmsList(app.repository, app.preferences, late)
        page.launch { again.follow() }
        suspend fun card(until: (ListedSms) -> Boolean) = withTimeout(20_000) { again.state.first { state -> state.messages.singleOrNull()?.let(until) == true } }
        fun soon(what: () -> Boolean) {
            val end = System.currentTimeMillis() + 20_000
            while (!what()) if (System.currentTimeMillis() > end) throw AssertionError("It never came to that") else Thread.sleep(2)
        }
        again.read(payment, auto = true)
        card { it.status == SmsStatus.DUPLICATE }
        again.add(listOf(keyOf(payment)), sameAs = typed.id)
        card { it.finished && !it.busy }

        // While this holds the ledger the Undo has begun and can't go on.
        val told = synchronized(app.repository) {
            page.async(SLOW) { again.undo(keyOf(payment)) }.also {
                soon { late.holds }
                app.repository.edit { data -> listOf(data.transactions.first { it.id == typed.id }.copy(description = "Shoes for Rafi")) }
                soon { again.state.value.messages.single().busy }
            }
        }
        assertEquals(NoticeKind.PROBLEM, told.await()!!.kind)
        late.release()
        card { it.finished && !it.busy }
    }

    @Test
    fun linkedWithoutItsBalanceNothingMoreIsOffered() = runBlocking<Unit> {
        val typed = spend(35_000, "New shoes")
        list.read(payment, auto = false)
        shown { it.messages.singleOrNull()?.status == SmsStatus.DUPLICATE }
        list.change(keyOf(payment)) { it.copy(includeBalance = false) }
        shown { !it.messages.single().item.includeBalance }
        assertNull(list.add(listOf(keyOf(payment)), sameAs = typed.id)!!.detail)
        // The person left it out just now. A button to save it after all did nothing here.
        val card = shown { it.messages.single().finished }.messages.single()
        assertNull(card.reported)
        assertEquals(218_700, balanceOf(bkash))
        // Read another time, it can still be saved.
        list.clearFinished()
        list.read(payment, auto = false)
        assertEquals(bkash to 15_000L, shown { it.messages.singleOrNull()?.status == SmsStatus.EXISTS }.messages.single().reported!!.let { it.first.id to it.second })
        assertEquals("Balance updated from the SMS", list.add(listOf(keyOf(payment)))!!.text)
        assertEquals(15_000, balanceOf(bkash))
    }

    @Test
    fun aMessageAddedBeforeIsAboutTheAccountItWasRecordedOn() = runBlocking<Unit> {
        val second = account("bKash 2", AccountType.MOBILE_WALLET, 100_000)
        app.repository.commit(listOf(second))
        suspend fun addTo(text: String, accountId: String, balance: Boolean) {
            list.read(text, auto = false)
            list.pickAccount(shown { it.messages.singleOrNull()?.key == keyOf(text) }.messages.single(), accountId)
            list.change(keyOf(text)) { it.copy(includeBalance = balance) }
            list.add(shown { it.ready.size == 1 && it.messages.single().item.includeBalance == balance }.ready)
            shown { it.hasFinished }
            list.clearFinished()
            shown { it.messages.isEmpty() }
        }
        // The last bKash message was about the first account: Hisab would take this one for its own too.
        addTo(payment, second.id, balance = false)
        addTo(received, bkash, balance = true)
        list.read(payment, auto = false)
        val card = shown { it.messages.singleOrNull()?.status == SmsStatus.EXISTS }.messages.single()
        assertEquals(second.id to 15_000L, card.reported!!.let { it.first.id to it.second })
        assertEquals("Balance updated from the SMS", list.add(listOf(card.key))!!.text)
        assertEquals(15_000, balanceOf(second.id))
        assertEquals(65_000, balanceOf(bkash))
        list.clearFinished()
        list.read(payment, auto = false)
        val saved = shown { it.messages.singleOrNull()?.item?.balanceSaved == true }.messages.single()
        assertEquals(second.id, saved.reported!!.first.id)
    }

    @Test
    fun aMessageWhoseTransactionWasDeletedStillSetsItsBalance() = runBlocking<Unit> {
        list.read(cashOut, auto = false)
        list.add(listOf(keyOf(cashOut)))
        shown { it.hasFinished }
        // Deleted on another page, with its balance; the fee is a transaction of its own and stays.
        app.repository.edit { Edits.deleteTransaction(it, entries.single { entry -> entry.amount == 200_000L }.id) }
        assertEquals(250_000, balanceOf(bkash))
        val card = shown { it.messages.single().status == SmsStatus.EXISTS }.messages.single()
        assertEquals(bkash to 50_000L, card.reported!!.let { it.first.id to it.second })
        assertEquals("Balance updated from the SMS", list.add(listOf(card.key))!!.text)
        assertNull(shown { it.messages.single().item.balanceSaved }.messages.single().item.error)
        assertEquals(50_000, balanceOf(bkash))
    }

    @Test
    fun aSecondOneLikeItCanBeAddedAnyway() = runBlocking<Unit> {
        spend(35_000, "New shoes")
        list.read(payment, auto = false)
        shown { it.messages.singleOrNull()?.status == SmsStatus.DUPLICATE }
        // Not among those added in one go.
        assertEquals(emptyList<String>(), list.state.value.ready)
        assertEquals("Transaction added", list.add(listOf(keyOf(payment)), allowDuplicate = true)!!.text)
        assertEquals(2, entries.size)
    }

    @Test
    fun theTwoHalvesOfATransferBecomeOne() = runBlocking<Unit> {
        val bank = account("City Bank 4567", AccountType.BANK, 5_000_000)
        app.repository.commit(listOf(bank))
        // The bank's side was recorded as spending; the wallet's says where it went.
        spend(100_000, "Transfer", bank.id)
        val addMoney = "Add Money Tk 1,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 3,537.00. TrxID BIU9EF7G8H at ${day(yesterday)} 12:05"
        list.read(addMoney, auto = false)
        val card = shown { it.messages.singleOrNull()?.status == SmsStatus.DUPLICATE }.messages.single()
        assertEquals(EntryType.TRANSFER, card.item.draft.type)
        assertTrue(card.joins)
        assertEquals("The two are one transfer now", list.add(listOf(card.key), sameAs = card.item.similar!!.id)!!.text)
        val transfer = entries.single()
        assertEquals(EntryType.TRANSFER, transfer.type)
        assertEquals(bank.id to bkash, transfer.accountId to transfer.toAccountId)
        assertEquals(4_900_000, balanceOf(bank.id))
        assertEquals(353_700, balanceOf(bkash))
    }

    /** Two recharges of the same amount in one day: their numbers differ, so neither is taken for the other. */
    @Test
    fun aSecondPaymentOfTheSameAmountNeedsNoLook() = runBlocking<Unit> {
        fun recharge(id: String, balance: String, time: String) = "Mobile Recharge of Tk 50.00 to 01711112222 is successful. Fee Tk 0.00. Balance Tk $balance. TrxID $id at ${day(yesterday)} $time"
        val (first, second) = recharge("CLM1RA2CZ1", "2,487.00", "10:00") to recharge("CLM1RA2CZ2", "2,437.00", "18:00")
        list.read(first, auto = false)
        list.add(listOf(keyOf(first)))
        list.read(second, auto = false)
        assertEquals(listOf(SmsStatus.READY, SmsStatus.ADDED), shown { it.messages.size == 2 && it.messages[0].status != SmsStatus.REVIEW }.messages.map { it.status })
        list.add(listOf(keyOf(second)))
        assertEquals(243_700, balanceOf(bkash))
    }

    /** Whose number it is, is asked about once: the others on the list with it know it from then on. */
    @Test
    fun whoseNumberItIsCountsForTheOthersOnTheList() = runBlocking<Unit> {
        app.repository.commit(listOf(account("City Bank 4567", AccountType.BANK, 5_000_000)))
        app.preferences.trust("CITYBANK", "city")
        fun toBkash(amount: String, time: String, balance: String) = "BDT $amount has been debited from your A/C ***4567 for bKash 01799998888 on ${day(yesterday)} $time. Avl Bal BDT $balance"
        val texts = listOf(toBkash("3,000.00", "10:00", "47,000.00"), toBkash("2,000.00", "11:00", "45,000.00"))
        app.repository.bringBack(texts.mapIndexed { at, text -> waiting(text, "CITYBANK", minutesAgo = 90L - at) })
        val asked = "It went to 01799998888. If that isn't your bKash, make it an expense."
        val cards = shown { it.messages.size == 2 }.messages
        assertEquals(listOf(listOf(asked), listOf(asked)), cards.map { it.remarks })
        // Somebody else's. The next one there is spent as well, without a question.
        val first = cards.single { it.item.text == texts[0] }
        list.change(first.key) { it.copy(form = first.form.copy(type = EntryType.EXPENSE, expenseCategoryId = category("Other")), checked = true) }
        shown { it.ready == listOf(first.key) }
        list.add(listOf(first.key))
        val next = shown { s -> s.messages.single { it.item.text == texts[1] }.ready }.messages.single { it.item.text == texts[1] }
        assertEquals(EntryType.EXPENSE, next.item.draft.type)
        list.add(listOf(next.key))
        assertEquals(253_700, balanceOf(bkash))
    }

    /** A message that doesn't say in or out, corrected into cash that was paid in: the balance it reports is the wallet's. */
    @Test
    fun aCorrectedTransferSetsTheBalanceOfTheMessagesOwnAccount() = runBlocking<Unit> {
        val text = "Tk 700.00 Nagad wallet adjustment done. Balance Tk 5,700.00. TxnID 73ABCDEZ ${day(yesterday)} 14:30"
        val nagad = account("Nagad", AccountType.MOBILE_WALLET, 500_000)
        app.repository.commit(listOf(nagad))
        list.read(text, auto = false)
        val card = shown { it.messages.singleOrNull()?.form?.accountId == nagad.id }.messages.single()
        list.change(card.key) { it.copy(form = card.form.copy(type = EntryType.TRANSFER, accountId = cash, toAccountId = nagad.id), checked = true) }
        val done = shown { it.ready.size == 1 }.messages.single()
        assertEquals(nagad.id to 570_000L, done.reported!!.let { it.first.id to it.second })
        list.add(listOf(card.key))
        assertEquals(30_000L to 570_000L, balanceOf(cash) to balanceOf(nagad.id))
    }

    // ---- Only a balance -----------------------------------------------------------------------------

    /** "Your balance as on 30 June", sent weeks later: what followed that day still counts. */
    @Test
    fun aBalanceOfAnEarlierDayIsSetForThatDay() = runBlocking<Unit> {
        val then = Dates.addDays(today, -20)
        spend(50_000, "Shoes")
        app.repository.bringBack(listOf(waiting("Dear Customer, your bKash account balance is Tk 9,000.00 as on ${day(then)}.")))
        val card = shown { it.messages.singleOrNull()?.balanceOnly == true }.messages.single()
        assertEquals(then, card.heldOn)
        list.add(listOf(card.key))
        assertEquals(850_000, balanceOf(bkash))
    }

    @Test
    fun aMessageThatOnlyReportsABalanceSetsIt() = runBlocking<Unit> {
        list.read(balance, auto = false)
        val card = shown { it.messages.size == 1 }.messages.single()
        assertTrue(card.balanceOnly)
        assertFalse(card.finished)
        assertEquals(bkash to 800_000L, card.reported!!.let { it.first.id to it.second })
        val told = list.add(listOf(card.key))!!
        assertEquals("Balance updated from the SMS", told.text)
        assertEquals(800_000, balanceOf(bkash))
        assertTrue(shown { it.messages.single().finished }.messages.single().item.balanceSaved)
        tellsUndo(told)
        assertEquals(253_700, balanceOf(bkash))
        assertFalse(shown { !it.messages.single().finished }.messages.single().item.balanceSaved)
        // By itself when the person wants that.
        list.skip(listOf(card.key))
        shown { it.messages.isEmpty() }
        app.preferences.addsCertainSms.value = true
        assertEquals("Balance updated from the SMS", list.read(balance, auto = true)!!.text)
        assertEquals("Read 1 message · 1 balance updated", shown { it.result != null }.result)
        assertEquals(800_000, balanceOf(bkash))
    }

    @Test
    fun aBalanceOfNoKnownAccountWaitsForOne() = runBlocking<Unit> {
        list.read("Your account balance is Tk 8,000.00.", auto = true)
        val card = shown { it.messages.size == 1 && it.result != null }.messages.single()
        assertTrue(card.balanceOnly)
        list.pickAccount(card, cash)
        shown { it.messages.single().reported?.first?.id == cash }
        list.add(listOf(card.key))
        assertEquals(800_000, balanceOf(cash))
    }

    // ---- The person's changes ----------------------------------------------------------------------------

    @Test
    fun whatThePersonChangedIsKeptWhenTheLedgerChanges() = runBlocking<Unit> {
        list.read("$cashOut\n\n$payment", auto = false)
        var card = shown { it.messages.size == 2 }.messages[1]
        list.pickCategory(card, category("Shopping"))
        card = shown { it.messages[1].item.draft.categoryId == category("Shopping") }.messages[1]
        list.pickScope(card, ExpenseScope.FAMILY)
        list.change(keyOf(cashOut)) { it.copy(fee = "40", includeBalance = false) }
        spend(1_200, "Tea", cash)
        app.repository.commit(listOf(account("City Bank 4567", AccountType.BANK)))
        val state = shown { s -> s.messages[0].item.fee?.amount == 4_000L && s.messages[1].item.draft.scope == ExpenseScope.FAMILY }
        assertEquals(category("Shopping"), state.messages[1].item.draft.categoryId)
        assertFalse(state.messages[0].item.includeBalance)
        // A category deleted meanwhile gives way to what Hisab suggests: nothing points at something that is gone.
        val shopping = app.repository.data.value!!.categories.single { it.id == category("Shopping") }
        app.repository.commit(listOf(shopping.copy(isArchived = true)))
        shown { it.messages[1].item.draft.categoryId.let { id -> id != null && id != shopping.id } }
        list.add(list.state.value.ready)
        assertEquals(listOf(4_000L, 35_000L, 200_000L), entries.filter { it.smsKey != null }.map { it.amount }.sorted())
        assertEquals(ExpenseScope.FAMILY, entries.single { it.amount == 35_000L }.scope)
        // The fee is 40, and the balance of the cash out was left out; the payment's own counts.
        assertEquals(15_000, balanceOf(bkash))
    }

    @Test
    fun anAmountInAnotherCurrencyIsAskedFor() = runBlocking<Unit> {
        val card = account("City Bank Card 9876", AccountType.CARD)
        val dollars = account("Dollar account", AccountType.BANK, 100_000).copy(currency = "USD")
        app.repository.commit(listOf(card, dollars))
        list.read("Dear Customer, USD 50.00 spent on your Credit Card ending 9876 at NETFLIX.COM on ${day(yesterday)}. City Bank", auto = true)
        val message = shown { it.messages.singleOrNull()?.form?.accountId == card.id }.messages.single()
        val why = "The message is in USD; City Bank Card 9876 uses BDT. Enter the amount in BDT."
        assertEquals("", message.form.amount)
        assertEquals(listOf(why), message.remarks)
        assertEquals(why, list.foreignTo(message.form, message))
        assertFalse(message.complete)
        // On an account in dollars the message's amount counts, and away from it no longer.
        val there = list.fitted(message.form.withAccount(dollars.id), message)
        assertEquals("50", there.amount)
        assertNull(list.foreignTo(there, message))
        assertEquals("", list.fitted(there.withAccount(card.id), message).amount)
        // What the person typed stays.
        list.change(message.key) { it.copy(form = message.form.copy(amount = "6100"), checked = true) }
        list.add(shown { it.ready.size == 1 }.ready)
        assertEquals(610_000L to card.id, entries.single().let { it.amount to it.accountId })
    }

    @Test
    fun checkedInTheSheetNothingIsDoubtedAnyMore() = runBlocking<Unit> {
        // From a sender Hisab doesn't know yet.
        app.repository.bringBack(listOf(waiting(payment, sender = "MYSHOP")))
        val card = shown { it.messages.size == 1 }.messages.single()
        assertEquals(SmsStatus.REVIEW, card.status)
        list.change(card.key) { it.copy(form = card.form.copy(description = "Shoes"), checked = true) }
        assertEquals(1, shown { it.messages.single().status == SmsStatus.READY }.ready.size)
        list.add(listOf(card.key))
        assertEquals("Shoes", entries.single().description)
        // The next from there needs no look.
        app.repository.bringBack(listOf(waiting(received, sender = "MYSHOP")))
        shown { s -> s.messages.any { it.status == SmsStatus.READY } }
    }

    @Test
    fun somethingElseCanBeReviewedAnyway() = runBlocking<Unit> {
        val advert = "bKash offer! Get up to Tk 100 cashback on payment at Shwapno. Enjoy the campaign till Friday."
        list.read(advert, auto = true)
        val card = shown { it.messages.size == 1 && it.result != null }.messages.single()
        assertEquals(SmsStatus.IGNORED, card.status)
        assertTrue(card.finished)
        assertNull(list.add(listOf(card.key)))
        list.change(card.key) { it.copy(anyway = true) }
        assertEquals(SmsStatus.REVIEW, shown { !it.messages.single().finished }.messages.single().status)
    }

    // ---- When it goes wrong ---------------------------------------------------------------------------------

    @Test
    fun aRefusedSaveStaysOnItsCardAndCanBeTriedAgain() = runBlocking<Unit> {
        app.repository.bringBack(listOf(waiting(payment)))
        list.read(cashOut, auto = false)
        val keys = shown { it.ready.size == 2 }.ready
        // Something else holds the phone's storage: nothing can be written.
        val lock = SQLiteDatabase.openDatabase(app.getDatabasePath("hisab.db").path, null, SQLiteDatabase.OPEN_READWRITE)
        lock.beginTransaction()
        try {
            val told = list.add(keys)!!
            assertEquals("2 couldn't be added", told.text)
            assertNull(told.undo)
            // One of them can't be skipped either, and is back on the list.
            assertEquals("Couldn't save that: this phone's storage may be full.", list.skip(keys.takeLast(1))!!.text)
            assertEquals(keys, shown { it.messages.size == 2 && it.messages.none { message -> message.busy } }.messages.map { it.key })
        } finally {
            lock.endTransaction()
            lock.close()
        }
        val state = shown { s -> s.messages.all { it.status == SmsStatus.ERROR } }
        assertTrue(state.messages[0].item.error!!.startsWith("Couldn't save"))
        assertEquals(emptyList<Transaction>(), entries)
        // Nothing is wrong with the messages themselves: they are still among those to add in one go.
        assertEquals(keys, state.ready)
        assertEquals("2 transactions added", list.add(keys)!!.text)
        assertTrue(shown { s -> s.messages.all { it.status == SmsStatus.ADDED } }.messages.all { it.item.error == null })
    }

    @Test
    fun whatIsMissingIsNamedAndNothingIsAdded() = runBlocking<Unit> {
        list.read(payment, auto = false)
        val card = shown { it.messages.size == 1 }.messages.single()
        list.change(card.key) { it.copy(form = card.form.copy(amount = "0"), checked = true) }
        val open = shown { it.ready.isEmpty() }.messages.single()
        assertEquals(SmsStatus.REVIEW, open.status)
        assertFalse(open.complete)
        assertEquals(listOf("Enter an amount greater than zero."), open.remarks)
        list.add(listOf(card.key))
        assertEquals(SmsStatus.ERROR, shown { it.messages.single().item.error != null }.messages.single().status)
        assertEquals(emptyList<Transaction>(), entries)
        // Changing the card settles it.
        list.change(card.key) { it.copy(form = it.form!!.copy(amount = "360")) }
        assertEquals(36_000L, shown { it.ready.size == 1 }.messages.single().item.draft.amount)
    }

    // ---- Leaving messages out -----------------------------------------------------------------------------------

    @Test
    fun skippedMessagesGoAndComeBack() = runBlocking<Unit> {
        app.repository.bringBack(listOf(waiting(payment)))
        list.read("$cashOut\n\n$received", auto = false)
        shown { it.messages.size == 3 }
        // A card leaves at the tap: it never says that it is being added.
        val adding = CopyOnWriteArrayList<ListedSms>()
        page.launch { list.state.collect { state -> adding += state.messages.filter { it.busy } } }
        val one = list.skip(listOf(keyOf(payment)))!!
        assertEquals("Message skipped", one.text)
        assertEquals(2, shown { it.messages.size == 2 }.messages.size)
        assertEquals(emptyList<WaitingSms>(), app.repository.waiting.value)
        tellsUndo(one)
        assertEquals(1, app.repository.waiting.value.size)

        val all = list.skip(shown { it.messages.size == 3 }.messages.map { it.key })!!
        assertEquals("3 messages skipped", all.text)
        shown { it.messages.isEmpty() }
        tellsUndo(all)
        assertEquals(listOf(cashOut, received, payment), shown { it.messages.size == 3 }.messages.map { it.item.text })
        assertEquals(emptyList<ListedSms>(), adding.toList())
    }

    /** The second of two taps finds them gone already, before the screen shows it: the Undo of the first is the one that brings them back. */
    @Test
    fun skippedWithTwoTapsTheyComeBackToo() = runBlocking<Unit> {
        app.repository.bringBack(listOf(waiting(payment), waiting(received, minutesAgo = 5)))
        val keys = shown { it.messages.size == 2 }.messages.map { it.key }
        val told = list.skip(keys)!!
        assertNull(list.skip(keys)?.text)
        tellsUndo(told)
        assertEquals(2, app.repository.waiting.value.size)
    }

    @Test
    fun aSenderCanBeLeftOutAndTakenBack() = runBlocking<Unit> {
        app.repository.bringBack(listOf(waiting(payment, sender = "SHOP"), waiting(received, sender = "SHOP", minutesAgo = 5), waiting(cashOut)))
        shown { it.messages.size == 3 }
        val told = list.ignoreSender("SHOP")
        assertEquals("2 waiting messages are off the list.", told.detail)
        assertEquals(listOf(cashOut), shown { it.messages.size == 1 }.messages.map { it.item.text })
        assertTrue(app.preferences.ignores("SHOP"))
        tellsUndo(told)
        shown { it.messages.size == 3 }
        assertFalse(app.preferences.ignores("SHOP"))
        // From the list of those left out, any time later.
        list.ignoreSender("SHOP")
        val again = list.readSender("SHOP")
        assertEquals("Messages from “SHOP” are read again", again.text)
        assertFalse(app.preferences.ignores("SHOP"))
        tellsUndo(again)
        assertTrue(app.preferences.ignores("SHOP"))
    }

    @Test
    fun clearingLeavesWhatStillNeedsSomething() = runBlocking<Unit> {
        list.read(listOf(cashOut, payment, code, balance).joinToString("\n\n"), auto = false)
        shown { it.messages.size == 4 }
        val told = list.add(listOf(keyOf(cashOut)))!!
        shown { it.messages[0].finished }
        list.clearFinished()
        assertEquals(listOf(payment, balance), shown { it.messages.size == 2 }.messages.map { it.item.text })
        // The message's Undo still works, and puts it back where it was.
        tellsUndo(told)
        assertEquals(listOf(cashOut, payment, balance), shown { it.messages.size == 3 }.messages.map { it.item.text })
        assertEquals(emptyList<Transaction>(), entries)
        // Only what is dealt with can be taken off by itself.
        list.clearFinished(only = keyOf(payment))
        assertEquals(3, shown().messages.size)
        list.add(listOf(keyOf(payment)))
        shown { it.messages[1].finished }
        list.clearFinished(only = keyOf(payment))
        assertEquals(listOf(cashOut, balance), shown { it.messages.size == 2 }.messages.map { it.item.text })
    }

    @Test
    fun anEntryDeletedElsewhereIsAMessageToReviewAgain() = runBlocking<Unit> {
        list.read(payment, auto = false)
        list.add(listOf(keyOf(payment)))
        shown { it.messages.single().status == SmsStatus.ADDED }
        app.repository.removeEntries(entries.map { it.id })
        assertEquals(SmsStatus.READY, shown { !it.messages.single().finished }.messages.single().status)
        assertEquals("Transaction added", list.add(listOf(keyOf(payment)))!!.text)
        assertEquals(1, entries.size)
    }

    @Test
    fun aMessageOfThePhoneIsNotLostWhenAddingItAgainFails() = runBlocking<Unit> {
        app.repository.bringBack(listOf(waiting(payment)))
        val key = keyOf(payment)
        shown { it.messages.size == 1 }
        list.add(listOf(key))
        shown { it.messages.single().status == SmsStatus.ADDED }
        // Its entry is deleted on another page. The phone no longer keeps the message: only this list has it.
        app.repository.removeEntries(entries.map { it.id })
        val card = shown { !it.messages.single().finished }.messages.single()
        assertEquals(emptyList<WaitingSms>(), app.repository.waiting.value)

        list.change(key) { it.copy(form = card.form.copy(amount = "0"), checked = true) }
        shown { !it.messages.single().complete }
        list.add(listOf(key))
        assertEquals(listOf("Enter an amount greater than zero."), shown().messages.map { it.item.error })

        // Nor when it can't be left out: something else holds the phone's storage.
        val lock = SQLiteDatabase.openDatabase(app.getDatabasePath("hisab.db").path, null, SQLiteDatabase.OPEN_READWRITE)
        lock.beginTransaction()
        try {
            assertEquals("Couldn't save that: this phone's storage may be full.", list.skip(listOf(key))!!.text)
            assertEquals(listOf(payment), shown().messages.map { it.item.text })
        } finally {
            lock.endTransaction()
            lock.close()
        }
        list.change(key) { it.copy(form = card.form.copy(amount = "360")) }
        assertEquals("Transaction added", list.add(shown { it.ready.size == 1 }.ready)!!.text)
        assertEquals(36_000L, entries.single().amount)
    }

    // ---- Many -------------------------------------------------------------------------------------------------------

    /** A text longer than Hisab reads at once is cut off somewhere, and what is left of a message there can still read as a whole one: "Balance Tk 12,3". */
    @Test
    fun aTextThatIsTooLongDoesntEndWithHalfAMessage() = runBlocking<Unit> {
        fun message(id: Int, line: String) =
            listOf("Payment Tk 350.00 to Daraz (01712345678) successful at ${day(yesterday)} 12:00.", "TrxID BIU1EF${1000 + id}. Ref ${"lunch ".repeat(300)}.", "Balance Tk 12,345.00").joinToString(line)

        // A line for each message, and messages of several lines.
        for ((first, line, between) in listOf(Triple(1, " ", "\n"), Triple(101, "\n", "\n\n"))) {
            val messages = (first until first + 60).map { message(it, line) }
            val fit = (SmsList.MAX_TEXT + between.length) / (messages[0].length + between.length)
            assertTrue("$fit of 60", fit in 40..59)
            val earlier = list.state.value.messages.map { it.key }
            list.read(messages.joinToString(between), auto = false)
            val listed = shown { it.messages.size >= earlier.size + fit - 1 && it.result != null }.messages.map { it.key } - earlier.toSet()
            assertTrue("${listed.size} of the $fit that fit", listed.size in fit - 1..fit)
            assertEquals(messages.take(listed.size).map(::keyOf), listed)
        }
    }

    @Test
    fun aLongListAppearsAsItIsRead() = runBlocking<Unit> {
        page.cancel()
        val messages = (1..400).map { "Payment Tk ${100 + it}.00 to Shop $it (01712345678) successful. Balance Tk ${90_000 - it}.00. TrxID BIU1EF${1000 + it} at ${day(yesterday)} 10:${10 + it % 50}" }
        app.repository.bringBack(messages.mapIndexed { index, text -> waiting(text, minutesAgo = 1_000L - index) })
        val sizes = CopyOnWriteArrayList<Int>()
        val again = SmsList(app.repository, app.preferences)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            scope.launch { again.state.collect { state -> if (sizes.lastOrNull() != state.messages.size) sizes += state.messages.size } }
            scope.launch { again.follow() }
            withTimeout(60_000) { again.state.first { it.loaded && it.messages.size == 400 } }
            // The first are there before the last is read, and none goes away again.
            withTimeout(10_000) { while (sizes.last() != 400) delay(5) }
            assertEquals(sizes.sorted(), sizes.toList())
            // Once read, a change is worked out from what is known.
            again.change(keyOf(messages[0])) { it.copy(includeBalance = false) }
            withTimeout(10_000) { again.state.first { state -> state.messages.any { !it.item.includeBalance } } }
            assertEquals(400, again.state.value.toReview)
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        val SLOW = CoroutineName("slow")
    }
}
