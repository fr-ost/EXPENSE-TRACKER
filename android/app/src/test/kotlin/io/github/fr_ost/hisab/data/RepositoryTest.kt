package io.github.fr_ost.hisab.data

import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.Ledger
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsStatus
import io.github.fr_ost.hisab.phone.PhoneTest
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ledger as the rest of Hisab changes it: by several at once, taken back, over midnight, and from messages. */
class RepositoryTest : PhoneTest() {
    private val today = Dates.today()
    private val repository get() = app.repository
    private val live: LedgerData get() = repository.data.value!!.live()

    private fun Outcome.undo(): Undo = (this as Outcome.Done).undo

    /** What the phone's storage holds, read by a Hisab that has just been started. */
    private fun stored(): LedgerData = Store(app).use { it.load().data }

    // ---- Changing it ------------------------------------------------------------------

    @Test
    fun everyChangeIsInThePhonesStorageAndCanBeTakenBack() {
        val before = begin()
        val added = repository.edit { listOf(entry("Tea")) }.undo()
        assertTrue(stored().live().transactions.any { it.id == "Tea" })
        val changed = repository.edit { data -> listOf(data.transactions.first { it.id == "lunch" }.copy(amount = 1_00L)) }.undo()
        val deleted = repository.edit { data -> Edits.deleteTransaction(data, "rice") }.undo()
        assertEquals(setOf("lunch", "move", "Tea"), live.transactions.map { it.id }.toSet())
        assertEquals("Only its id is left of what was deleted", "", stored().transactions.first { it.id == "rice" }.description)

        for (undo in listOf(deleted, changed, added)) assertTrue(repository.undo(undo) is Outcome.Done)
        fun LedgerData.words() = live().transactions.map { listOf(it.id, it.amount, it.description, it.date, it.categoryId) }.toSet()
        assertEquals(before.words(), live.words())
        assertEquals(before.words(), stored().words())
    }

    /** On Import SMS an Undo stays for hours: it must never take back what the person did after it. */
    @Test
    fun whatWasChangedAgainSinceIsNotTakenBack() {
        begin()
        fun lunch() = live.transactions.first { it.id == "lunch" }
        val timed = repository.edit { listOf(lunch().copy(time = "12:00")) }.undo()
        val described = repository.edit { listOf(lunch().copy(description = "Lunch with Karim")) }.undo()
        val refused = repository.undo(timed)
        assertEquals(Outcome.Refused("It was changed again after that, so it can't be undone."), refused)
        assertEquals("Lunch with Karim" to "12:00", lunch().let { it.description to it.time })
        // The later change taken back, it is as this one left it.
        assertTrue(repository.undo(described) is Outcome.Done)
        assertTrue(repository.undo(timed) is Outcome.Done)
        assertEquals("Lunch" to null, lunch().let { it.description to it.time })
    }

    @Test
    fun whatWasDeletedSinceStaysDeleted() {
        begin()
        val timed = repository.edit { data -> data.live().transactions.filter { it.id != "move" }.map { it.copy(time = "12:00") } }.undo()
        repository.edit { data -> Edits.deleteTransaction(data, "lunch") }
        assertTrue(repository.undo(timed) is Outcome.Done)
        assertEquals(mapOf("rice" to null, "move" to null), live.transactions.associate { it.id to it.time })
    }

    /** A message may have been added on an account made a moment ago: without the account it would count nowhere. */
    @Test
    fun whatIsInUseByNowIsNotTakenBack() {
        begin()
        val nagad = AccountInput("Nagad", AccountType.MOBILE_WALLET, "BDT", 500_00L, today)
        val account = repository.edit { data -> Edits.addAccount(data, nagad, repository.clock(), holdsNow = true, id = "nagad") }.undo()
        val category = repository.edit { data -> listOf(data.categories.first { it.kind == CategoryKind.EXPENSE }.copy(id = "snacks", name = "Snacks")) }.undo()
        val used = repository.edit { listOf(entry("Tea", account = "nagad").copy(categoryId = "snacks")) }.undo()
        for ((change, why) in listOf(account to "This account has 1 transaction.", category to "Snacks is used by 1 entry.")) {
            val back = repository.undo(change)
            assertTrue("$back", back is Outcome.Refused && back.message.startsWith(why))
        }
        assertEquals(400_00L, Ledger(live).balance("nagad", today))
        // Once nothing uses them, they go like anything else.
        for (change in listOf(used, category, account)) assertTrue(repository.undo(change) is Outcome.Done)
        assertTrue(live.accounts.none { it.id == "nagad" } && live.categories.none { it.id == "snacks" } && live.checkpoints.isEmpty())
    }

    /** Linked to a message, an expense can become a transfer; its category, not used any more, can then be deleted. */
    @Test
    fun nothingComesBackToACategoryOrAccountThatIsGone() {
        begin()
        repository.edit { data -> listOf(data.categories.first { it.kind == CategoryKind.EXPENSE }.copy(id = "gifts", name = "Presents"), entry("Ring").copy(categoryId = "gifts")) }
        val linked = repository.edit { data -> listOf(data.transactions.first { it.id == "Ring" }.copy(type = EntryType.TRANSFER, toAccountId = "bkash", categoryId = null, scope = null)) }.undo()
        val gone = repository.edit { data -> Edits.deleteCategory(data, "gifts") }.undo()
        assertEquals(Outcome.Refused("Its account or category was deleted after that, so it can't be undone."), repository.undo(linked))
        assertEquals(EntryType.TRANSFER to null, live.transactions.first { it.id == "Ring" }.let { it.type to it.categoryId })
        // With the category back, so can the entry be.
        for (undo in listOf(gone, linked)) assertTrue(repository.undo(undo) is Outcome.Done)
        assertEquals(EntryType.EXPENSE to "gifts", live.transactions.first { it.id == "Ring" }.let { it.type to it.categoryId })
        // A category that was never here (its record was damaged) is no reason to lose the entry.
        repository.edit { listOf(entry("Book").copy(categoryId = "damaged")) }
        val deleted = repository.edit { data -> Edits.deleteTransaction(data, "Book") }.undo()
        assertTrue(repository.undo(deleted) is Outcome.Done)
        assertEquals("damaged", live.transactions.first { it.id == "Book" }.categoryId)
    }

    /** Twenty past two in the afternoon, whatever the time is here; `putTo` moves the clock by so many minutes from there. */
    private fun atTwentyPastTwo(act: (putTo: (Int) -> Unit) -> Unit) {
        val home = TimeZone.getDefault()
        val east = (System.currentTimeMillis() / 60_000 % 1_440).toInt().let { now -> (14 * 60 + 20 - now + 1_440 + 720) % 1_440 - 720 }
        fun put(minutes: Int) = TimeZone.setDefault(TimeZone.getTimeZone("GMT%s%02d:%02d".format(if (east + minutes < 0) "-" else "+", abs(east + minutes) / 60, abs(east + minutes) % 60)))
        try {
            put(0)
            act(::put)
        } finally {
            TimeZone.setDefault(home)
        }
    }

    /** Money is changed at the border to India, where the clock goes back half an hour, and some of it is spent there. */
    @Test
    fun whatIsSpentAfterTheClockWentBackLeavesTheAccount() = atTwentyPastTwo { putTo ->
        begin()
        fun spend(id: String, account: String = "rupees") = repository.edit { data ->
            val input = EntryInput(EntryType.EXPENSE, 200_00L, Dates.today(), accountId = account, categoryId = data.categories.first { it.kind == CategoryKind.EXPENSE }.id)
            listOf(Edits.addTransaction(data, input, repository.clock(account), id))
        }.undo()
        repository.edit { data -> Edits.addAccount(data, AccountInput("Rupees", AccountType.CASH, "INR", 7_000_00L, Dates.today()), repository.clock(), holdsNow = true, id = "rupees") }.undo()
        putTo(-30)
        spend("lunch there")
        assertEquals(6_800_00L, Ledger(live).balance("rupees", Dates.today()))
        // Counted again there: that holds from now on.
        repository.edit { data -> Edits.setBalance(data, "rupees", 6_500_00L, Dates.today(), null, repository.clock("rupees")).records }.undo()
        assertEquals(6_500_00L, Ledger(live).balance("rupees", Dates.today()))
        spend("tea there")
        assertEquals(6_300_00L, Ledger(live).balance("rupees", Dates.today()))
        // Nothing was said of this one yet: what is spent keeps its own time, which is before the message that comes next.
        spend("rice there", "bkash")
        repository.receive(listOf(IncomingSms("bKash", money(1, balance = 3_000).replace(" at .*".toRegex(), ""), System.currentTimeMillis() + 60_000L)))
        assertEquals(3_000_00L, Ledger(live).balance("bkash", Dates.today()))
    }

    /** This morning's message is pasted in the afternoon, while the one from noon still waits for a look. */
    @Test
    fun aMessageThatWaitedStillSaysWhatTheAccountHolds() = atTwentyPastTwo {
        begin()
        val now = System.currentTimeMillis()
        fun text(id: Int, balance: Int, time: String) = money(id, balance = balance).replace("00:01", time).replace(" at .* ".toRegex(), " at ${Dates.today().let { "${it.substring(8)}/${it.substring(5, 7)}/${it.take(4)}" }} ")
        fun add(text: String, at: Long? = null) {
            val receivedAt = at?.let { Dates.local(it) }?.let { (date, time) -> ReceivedAt(date, time) }
            assertEquals(SmsStatus.ADDED, repository.addSms(SmsImport.read(text, live, Dates.today(), emptyMap(), receivedAt), allowDuplicate = true).first.status)
        }
        val noon = text(2, 9_700, "12:00")
        assertEquals(listOf(Received.Review), repository.receive(listOf(IncomingSms("Unknown", noon, now - 140 * 60_000L))))
        add(text(1, 9_000, "09:00"))
        assertEquals(9_000_00L, Ledger(live).balance("bkash", Dates.today()))
        add(noon, now - 140 * 60_000L)
        assertEquals("The newest message", 9_700_00L, Ledger(live).balance("bkash", Dates.today()))
    }

    @Test
    fun twoAtOnceLoseNothing() {
        begin()
        (1..4).map { who -> thread { repeat(50) { repository.edit { _ -> listOf(entry("$who-$it")) } } } }.forEach { it.join() }
        assertEquals(200 + 3, live.transactions.size)
        assertEquals(live.transactions.map { it.id }.toSet(), stored().live().transactions.map { it.id }.toSet())
        val stamps = repository.data.value!!.transactions.map { it.updatedAt }
        assertEquals("Each has a stamp of its own", stamps.size, stamps.toSet().size)
    }

    @Test
    fun aRefusalChangesNothingAndSaysWhere() {
        val before = begin()
        val refused = repository.edit { data -> Edits.deleteAccount(data, "cash") }
        assertTrue("$refused", refused is Outcome.Refused && refused.message.isNotBlank())
        assertSame(repository.data.value, repository.data.value.also { assertEquals(before.live(), it!!.live()) })
    }

    @Test
    fun theBookOfNowIsTheOneTheScreensHaveWhileItIsRight() {
        begin()
        until("the book") { repository.book.value?.all === repository.data.value }
        assertSame(repository.book.value, repository.bookNow())
        app.preferences.hideAmounts.value = true
        assertTrue(repository.bookNow().hidden)
        val shown = repository.bookNow()
        repository.commit(listOf(entry("Tea")))
        assertNotSame(shown, repository.bookNow())
        assertNotNull(repository.bookNow().entry("Tea"))
    }

    @Test
    fun withoutAnythingRecordedTheBookIsEmptyAndHisabCanBegin() {
        runBlocking { repository.loaded() }
        assertTrue(repository.bookNow().all.isEmpty())
        val begun = repository.startFresh("  Rafi  ", "BDT")
        assertEquals("Rafi", live.settings.displayName)
        assertEquals(TimeZone.getDefault().id, live.settings.timezone)
        assertEquals(Edits.starterCategories(0).size, live.categories.size)
        assertTrue(repository.undo(begun.undo()) is Outcome.Done)
    }

    // ---- What comes due ---------------------------------------------------------------------

    /** Every week from this day on. */
    private fun rent(from: String) = Recurring(
        "rent", EntryType.EXPENSE, 100_00L, accountId = "cash", categoryId = small().categories.first { it.kind == CategoryKind.EXPENSE }.id, scope = ExpenseScope.FAMILY,
        description = "Rent", frequency = Frequency.WEEKLY, startDate = from, nextOccurrence = from, createdAt = 1,
    )

    @Test
    fun whatComesDueIsAddedOnceAlsoByTwoAtOnce() {
        begin(small().copy(recurring = listOf(rent(Dates.addDays(today, -21)))))
        (1..4).map { thread { repository.newDay() } }.forEach { it.join() }
        val rents = live.transactions.filter { it.recurringId == "rent" }
        assertEquals((0..3).map { Dates.addDays(today, -7L * it) }.toSet(), rents.map { it.date }.toSet())
        assertEquals(4, rents.size)
        assertEquals(Dates.addDays(today, 7), live.recurring.single().nextOccurrence)
        assertNull(repository.overdue.value)
        // Started again: nothing more.
        val again = Repository(app, app.preferences, Store(app))
        runBlocking { again.loaded() }
        again.newDay()
        assertEquals(4, again.data.value!!.live().transactions.count { it.recurringId == "rent" })
    }

    /** One that came with a backup file somebody changed, say: Hisab would close at every start. */
    @Test
    fun aRuleWithoutDatesDoesNotKeepHisabFromOpening() {
        begin(small().copy(recurring = listOf(rent(Dates.addDays(today, -7)).copy(frequency = Frequency.YEARLY, occurrenceIndex = 2_000_000_000))))
        repository.newDay()
        assertNull(repository.overdue.value)
        assertEquals(3, live.transactions.size)
    }

    /** The rent was paid twice since the backup was made: going back to it must not lose them, nor add one twice. */
    @Test
    fun aRestoredBackupGetsWhatCameDueSinceIt() {
        val before = small().copy(recurring = listOf(rent(Dates.addDays(today, -14)).copy(nextOccurrence = Dates.addDays(today, -7))), transactions = small().transactions + entry("rent-1", today = Dates.addDays(today, -14)).copy(recurringId = "rent", occurrenceDate = Dates.addDays(today, -14)))
        begin(before)
        val file = Backup.read(repository.backupText("test")) as Backup.Read.Ok
        repository.newDay()
        val dates = listOf(-14L, -7L, 0L).map { Dates.addDays(today, it) }
        assertEquals(dates, live.transactions.filter { it.recurringId != null }.map { it.date }.sorted())
        repeat(2) {
            runBlocking { repository.restore(file) }
            assertEquals(dates, live.transactions.filter { it.recurringId != null }.map { it.date }.sorted())
            assertEquals(Dates.addDays(today, 7), live.recurring.single().nextOccurrence)
        }
    }

    /** A phone whose date was set years ahead by mistake must not fill the ledger. */
    @Test
    fun whatIsLongOverdueWaitsForThePerson() {
        begin(small().copy(recurring = listOf(rent(Dates.addDays(today, -210)))))
        repository.newDay()
        assertNotNull(repository.overdue.value)
        assertEquals(0, live.transactions.count { it.recurringId == "rent" })
        val skipped = repository.skipDue()
        assertNull(repository.overdue.value)
        assertEquals(0, live.transactions.count { it.recurringId == "rent" })
        assertTrue(live.recurring.single().nextOccurrence!! > today)

        assertTrue(repository.undo(skipped.undo()) is Outcome.Done)
        repository.newDay()
        assertNotNull(repository.overdue.value)
        repository.addDue()
        assertEquals(31, live.transactions.count { it.recurringId == "rent" })
        assertNull(repository.overdue.value)
    }

    @Test
    fun midnightAndAnotherTimeZoneMoveTheDay() {
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT+12"))
        val there = Dates.today()
        begin(small(today = there).copy(recurring = listOf(rent(Dates.addDays(there, 1)))))
        assertEquals(there, repository.book.value!!.today)
        // 26 hours further on: at least a day later, whatever the time is now.
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT-14"))
        val here = Dates.today()
        assertTrue(here > there)
        repository.followDay()
        until("the new day") { repository.book.value?.today == here }
        until("what came due with it") { live.transactions.any { it.recurringId == "rent" } }
        assertEquals("As of the new day too", here, repository.bookNow().today)
    }

    // ---- Messages ---------------------------------------------------------------------------------

    private fun money(id: Int, amount: Int = 500, balance: Int = 9_000) =
        "You have received Tk $amount.00 from 01700000000. Fee Tk 0.00. Balance Tk $balance.00. TrxID AB${id.toString().padStart(8, '0')} at ${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)} 00:01"

    private fun sms(text: String, ago: Long = 0) = IncomingSms("bKash", text, System.currentTimeMillis() - ago)

    @Test
    fun messagesAreTakenInTheOrderTheyCameAndAnsweredInTheOrderGiven() {
        begin()
        val progress = mutableListOf<Int>()
        val outcomes = repository.receive(listOf(sms(money(3, 300, 9_300), 1_000), sms(money(1, 100, 9_000), 3_000), sms("Eid Mubarak from bKash!", 500), sms(money(2, 200, 9_100), 2_000))) { progress += it }
        assertEquals(listOf(1, 2, 3, 4), progress)
        assertEquals(listOf("৳300", "৳100", null, "৳200"), outcomes.map { (it as? Received.Added)?.title?.let { title -> Regex("৳\\d+").find(title)!!.value } })
        assertEquals(Received.Ignored, outcomes[2])
        assertEquals("The balance of the last one that came holds", 9_300_00L, repository.bookNow().summary("bkash")!!.balance)
    }

    private fun paid(amount: Int) =
        "BDT $amount.00 has been debited from your City Bank A/C ***4567 on ${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)}. Available balance BDT 25,000.00"

    /** Two accounts at one bank: the message recorded before says which of them is the one ending 4567. */
    private fun twoAtTheBank(its: String): LedgerData = small().let { ledger ->
        val bank = ledger.accounts.last().copy(id = "salary", name = "City Bank salary", type = AccountType.BANK)
        ledger.copy(
            accounts = ledger.accounts + bank + bank.copy(id = "savings", name = "City Bank savings"),
            transactions = listOf(entry("Before", account = its).copy(smsKey = "sms:before:0", notes = paid(50))),
        )
    }

    /** Two messages came while the phone's date was set a year ahead, and wait for a look: the date is right again when they are added. */
    @Test
    fun aMessageThatCameWithTheDateAYearAheadHoldsToday() {
        begin()
        val then = System.currentTimeMillis() + 400 * DAY
        app.store.keep(WaitingSms(SmsImport.fingerprint(money(1)), money(1), "bKash", then))
        app.store.keep(WaitingSms(SmsImport.fingerprint(money(2, balance = 9_500).substringBefore(" at ")), money(2, balance = 9_500).substringBefore(" at "), "bKash", then + 60_000L))
        runBlocking { repository.open().join() }
        assertEquals(2, repository.waiting.value.size)
        val (first, second) = repository.waiting.value.reversed()
        assertEquals(SmsStatus.ADDED, repository.addSms(SmsImport.read(first.text, live, today, emptyMap())).first.status)
        assertEquals(9_000_00L, repository.bookNow().summary("bkash")!!.balance)
        repository.receive(listOf(IncomingSms(second.sender, second.text, second.receivedAt)))
        assertEquals(9_500_00L, repository.bookNow().summary("bkash")!!.balance)
        assertEquals(List(2) { today }, live.transactions.filter { it.smsKey != null }.map { it.date })
    }

    @Test
    fun aLedgerRestoredWhileMessagesAreReadIsTheOneTheyGoInto() {
        begin(twoAtTheBank("salary"))
        val backup = Backup.read(Backup.write(twoAtTheBank("savings"), today, System.currentTimeMillis(), "test")) as Backup.Read.Ok
        fun added() = live.transactions.filter { it.smsKey != null && it.description != "Before" }.map { entry -> live.accounts.first { it.id == entry.accountId }.name }
        var before = emptyList<String>()
        repository.receive((1..20).map { IncomingSms("CityBank", paid(100 + it), System.currentTimeMillis() - 1_000L * (20 - it)) }) { done ->
            if (done == 10) {
                before = added()
                runBlocking { repository.restore(backup) }
            }
        }
        assertEquals(List(10) { "City Bank salary" }, before)
        assertEquals("The ten that came after it", List(10) { "City Bank savings" }, added())
        assertEquals(0, repository.waiting.value.size)
    }

    /** Reading the last 30 days for the first time: two numbers at one bank, and one account for it in Hisab. */
    @Test
    fun messagesReadTogetherLearnFromOneAnother() {
        begin(small().let { it.copy(accounts = it.accounts + it.accounts.last().copy(id = "bank", name = "City Bank", type = AccountType.BANK)) })
        val texts = listOf(paid(101), paid(102).replace("4567", "8899"), paid(103), paid(104).replace("4567", "8899"))
        val outcomes = repository.receive(texts.mapIndexed { index, text -> IncomingSms("CityBank", text, System.currentTimeMillis() - 1_000L * (9 - index)) })
        assertEquals(listOf(true, false, true, false), outcomes.map { it is Received.Added })
        assertEquals("The other number waits for the person", texts.slice(listOf(3, 1)), repository.waiting.value.map { it.text })
        assertEquals(listOf(101_00L, 103_00L), live.transactions.filter { it.accountId == "bank" }.map { it.amount })
    }

    /** The bank only names a number, so its message waits; the wallet's own says that it was the person's. */
    @Test
    fun aWaitingHalfOfATransferIsSettledByTheOtherOne() {
        val bank = small().accounts.last().copy(id = "bank", name = "City Bank 4567", type = AccountType.BANK, openingBalance = 100_000_00L)
        begin(small().let { it.copy(accounts = it.accounts + bank) })
        val day = "${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)}"
        val fromTheBank = "BDT 3,000.00 has been debited from your A/C ***4567 for bKash 01711112222 on $day 00:01. Avl Bal BDT 97,000.00"
        val fromTheWallet = "You have received deposit from iBanking of Tk 3,000.00 from City Bank Internet Banking. Fee Tk 0.00. Balance Tk 7,100.00. TrxID CLM1AB2CD3 at $day 00:01"
        val another = "BDT 3,000.00 has been debited from your A/C ***4567 for bKash 01799998888 on $day 00:01. Avl Bal BDT 94,000.00"
        fun bank(text: String, ago: Long) = IncomingSms("CITYBANK", text, System.currentTimeMillis() - ago)
        val halves = listOf(bank(fromTheBank, 2_000), sms(fromTheWallet, 1_000))

        // One after the other, as they come.
        assertEquals(listOf(Received.Review), repository.receive(halves.take(1)))
        assertEquals(1, repository.waiting.value.size)
        assertTrue(repository.receive(halves.drop(1)).single() is Received.Added)
        assertEquals(emptyList<WaitingSms>(), repository.waiting.value)
        val move = live.transactions.single { it.smsKey != null }
        assertEquals(listOf(EntryType.TRANSFER, "bank", "bkash", 3_000_00L), listOf(move.type, move.accountId, move.toAccountId, move.amount))
        assertEquals(97_000_00L to 7_100_00L, repository.bookNow().let { it.summary("bank")!!.balance to it.summary("bkash")!!.balance })
        assertEquals("Also after a restart", emptyList<WaitingSms>(), Store(app).use { it.waiting() })
        // The same amount to somebody else's bKash is still asked about.
        assertEquals(listOf(Received.Review), repository.receive(listOf(bank(another, 0))))
        assertEquals(listOf(another), repository.waiting.value.map { it.text })
    }

    /** Read together from the inbox: what is told of them is what became of them. */
    @Test
    fun halvesReadTogetherAreOneTransferAndNothingWaits() {
        val bank = small().accounts.last().copy(id = "bank", name = "City Bank 4567", type = AccountType.BANK, openingBalance = 100_000_00L)
        begin(small().let { it.copy(accounts = it.accounts + bank) })
        val day = "${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)}"
        val outcomes = repository.receive(listOf(
            IncomingSms("CITYBANK", "BDT 3,000.00 has been debited from your A/C ***4567 for bKash 01711112222 on $day 00:01. Avl Bal BDT 97,000.00", System.currentTimeMillis() - 2_000),
            sms("You have received deposit from iBanking of Tk 3,000.00 from City Bank Internet Banking. Fee Tk 0.00. Balance Tk 7,100.00. TrxID CLM1AB2CD3 at $day 00:01", 1_000),
        ))
        assertTrue("$outcomes", outcomes[0] is Received.Exists && outcomes[1] is Received.Added)
        assertEquals(0, repository.waiting.value.size)
    }

    /** What the person took back to look at again isn't taken off the list for looking like something recorded. */
    @Test
    fun whatWasTakenBackStaysOnTheListWhateverComes() {
        begin()
        val text = money(1, 600, 5_200)
        val added = repository.receive(listOf(sms(text, 3_000))).single() as Received.Added
        repository.removeEntries(added.ids)
        repository.bringBack(listOf(WaitingSms(SmsImport.fingerprint(text), text, "bKash", System.currentTimeMillis() - 3_000)))
        val day = "${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)}"
        assertTrue(repository.receive(listOf(sms("Cash Out Tk 600.00 to 01912345678 successful. Fee Tk 11.10. Balance Tk 4,588.90. TrxID AC00000077 at $day 00:01"))).single() is Received.Added)
        assertEquals(listOf(text), repository.waiting.value.map { it.text })
    }

    @Test
    fun afterEverythingIsErasedNothingMoreIsAddedOrKept() {
        begin()
        val outcomes = repository.receive((1..20).map { sms(money(it, 100 + it), 1_000L * (20 - it)) }) { done -> if (done == 5) repository.wipe() }
        assertEquals(5, outcomes.count { it is Received.Added })
        assertEquals(15, outcomes.count { it == Received.Ignored })
        assertTrue(repository.data.value!!.isEmpty())
        assertTrue(stored().isEmpty())
        assertEquals(0, repository.waiting.value.size)
    }

    @Test
    fun beforeAnythingIsSetUpMessagesWait() {
        runBlocking { repository.loaded() }
        assertEquals(listOf(Received.Review), repository.receive(listOf(sms(money(1)))))
        assertEquals(1, repository.waiting.value.size)
        assertTrue(repository.data.value!!.isEmpty())
    }

    @Test
    fun aSkippedMessageStaysAwayUntilItIsBroughtBack() {
        begin()
        val text = "Paid Tk 500 at City Bank"
        repository.receive(listOf(sms(text)))
        val waiting = repository.waiting.value
        assertEquals(1, waiting.size)
        repository.dealtWith(listOf(text), skip = true)
        assertEquals(listOf(Received.Ignored), repository.receive(listOf(sms(text))))
        assertEquals(0, repository.waiting.value.size)
        assertTrue("Also after a restart", SmsImport.fingerprint(text) in Store(app).use { it.skipped() })
        repository.bringBack(waiting)
        assertEquals(waiting, repository.waiting.value)
        assertEquals(listOf(Received.Review), repository.receive(listOf(sms(text))))
    }

    /** Money moved from the bank to bKash, and both wrote of it. Undone on the notification, it stays undone when Hisab is opened and reads them again. */
    @Test
    fun aTransferUndoneIsBroughtBackByNeitherOfItsMessages() {
        begin(small().let { it.copy(accounts = it.accounts + it.accounts.last().copy(id = "bank", name = "City Bank 4567", type = AccountType.BANK)) })
        val at = "${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)} 00:01"
        val messages = listOf(
            IncomingSms("CityBank", "BDT 2,000.00 debited from your City Bank A/C ***4567 to bKash on $at. Avl Bal BDT 8,000.00", System.currentTimeMillis() - 2_000),
            sms("Add Money Tk 2,000.00 from City Bank successful. Fee Tk 0.00. Balance Tk 7,000.00. TrxID BIU1EF7G8H at $at", 1_000),
        )
        val (bank, wallet) = repository.receive(messages)
        assertTrue("$bank, $wallet", bank is Received.Added && wallet is Received.Exists)
        assertEquals(4, live.transactions.size)
        assertTrue(repository.removeEntries((bank as Received.Added).ids) is Outcome.Done)
        repository.receive(messages)
        assertEquals(setOf("lunch", "rice", "move"), live.transactions.map { it.id }.toSet())
        assertEquals(0, repository.waiting.value.size)
    }

    /** Added on Import SMS and undone, a message is on the list again; opening Hisab reads the last minutes once more, and it stays there. */
    @Test
    fun aMessageTakenBackStaysOnTheListWhenItIsReadAgain() {
        begin()
        val shop = sms("Paid Tk 700 at City Bank")
        repository.receive(listOf(shop))
        val waiting = repository.waiting.value
        assertEquals(listOf(shop.body), waiting.map { it.text })
        val read = SmsImport.build(shop.body, live, today, emptyMap())
        val category = live.categories.first { it.kind == CategoryKind.EXPENSE }.id
        val item = read.copy(draft = read.draft.copy(type = EntryType.EXPENSE, amount = 700_00L, accountId = "bkash", toAccountId = null, categoryId = category, description = "City Bank"))
        val (added, undo) = repository.addSms(item)
        assertEquals(SmsStatus.ADDED, added.status)
        assertEquals(0, repository.waiting.value.size)
        assertTrue(repository.undo(undo) is Outcome.Done)
        repository.bringBack(waiting)

        repository.receive(listOf(shop))
        assertEquals("The person took it back, so it is theirs to decide", waiting, repository.waiting.value)
        assertEquals(setOf("lunch", "rice", "move"), live.transactions.map { it.id }.toSet())

        // A message that only says a balance, the same way.
        val balance = sms("Your current balance is Tk 1,500.00.")
        val said = WaitingSms(SmsImport.fingerprint(balance.body), balance.body, "bKash", balance.receivedAt)
        repository.bringBack(listOf(said))
        val saved = repository.saveSmsBalance(balance.body, "bkash", 1_500_00L, ReceivedAt(today, null)).undo()
        assertEquals(waiting, repository.waiting.value)
        assertTrue(repository.undo(saved) is Outcome.Done)
        repository.bringBack(listOf(said))
        repository.receive(listOf(balance))
        assertEquals(setOf(shop.body, balance.body), repository.waiting.value.map { it.text }.toSet())
    }

    @Test
    fun anIgnoredSenderTakesItsMessagesWithItAndBringsThemBack() {
        begin()
        repository.receive(listOf(IncomingSms("CITY-BANK", "Paid Tk 500 at City Bank", System.currentTimeMillis()), sms("Tk 700 paid to a bKash agent")))
        assertEquals(2, repository.waiting.value.size)
        val gone = repository.ignoreSender("CITY-BANK")
        assertEquals(listOf("CITY-BANK"), gone.map { it.sender })
        assertEquals(listOf("bKash"), repository.waiting.value.map { it.sender })
        assertTrue(app.preferences.ignores("City Bank"))
        repository.readSender("CITY-BANK", gone)
        assertFalse(app.preferences.ignores("City Bank"))
        assertEquals(2, repository.waiting.value.size)
    }
}
