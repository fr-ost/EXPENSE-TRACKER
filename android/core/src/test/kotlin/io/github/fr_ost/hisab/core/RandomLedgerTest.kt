package io.github.fr_ost.hisab.core

import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsResult
import io.github.fr_ost.hisab.core.sms.SmsSender
import io.github.fr_ost.hisab.core.sms.SmsStatus
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * More than a year of somebody's random changes, made with the functions the
 * screens and the SMS reader use. After every few of them each figure Hisab
 * shows is worked out again here, slowly and plainly, from the records alone.
 */
class RandomLedgerTest {
    @Test
    fun everyFigureIsWhatThePlainSumsSay() {
        for (seed in 1..SEEDS) {
            val life = Life(seed)
            try {
                repeat(STEPS) { step ->
                    life.step()
                    if (step % 6 == 5) check(life)
                }
            } catch (e: Throwable) {
                throw AssertionError("Seed $seed, ${life.clock()}: ${e.message}\n${life.done.joinToString("\n")}", e)
            }
            assertTrue(life.done.isNotEmpty())
        }
    }

    // ---- A person with a phone --------------------------------------------------------------

    private class Life(seed: Int) {
        val random = Random(seed)
        var data = LedgerData(settings = Settings(displayName = "Rafi", updatedAt = 1), categories = Edits.starterCategories(1))
        private var today = "2025-12-20"
        private var second = 9 * 3600
        private var moment = 1_000_000L
        private var stamp = 1L
        private var names = 0

        /** The last changes, for a failure to tell. */
        val done = ArrayDeque<String>()

        /** Messages that were dealt with. The phone reads them again whenever Hisab is opened soon after, or reads the last 30 days. */
        private class Seen(val text: String, val at: ReceivedAt, val clock: Clock, val sender: SmsSender, val leftOut: Boolean)

        private val seen = mutableListOf<Seen>()

        private class Moved(val wallet: Boolean, val amount: Long, val date: String, val time: String)

        private var waitsForItsOtherSide: Moved? = null

        init {
            save(Edits.addAccount(data, AccountInput("Cash", AccountType.CASH, "BDT", 5_000_00, today), clock(), holdsNow = false, createdAt = now()))
            save(Edits.addAccount(data, AccountInput("bKash", AccountType.MOBILE_WALLET, "BDT", 2_537_00, today), clock(), holdsNow = true, createdAt = now()))
            save(Edits.addAccount(data, AccountInput("City Bank", AccountType.BANK, "BDT", 80_000_00, "2025-11-01"), clock(), holdsNow = true, createdAt = now()))
        }

        fun clock() = Clock(today, Dates.time(second / 3600, second / 60 % 60) + ":" + (second % 60).toString().padStart(2, '0'))

        private fun now() = moment++

        private val live get() = data.live()

        private fun chance(percent: Int) = random.nextInt(100) < percent

        private fun <T> pick(list: List<T>): T = list[random.nextInt(list.size)]

        private fun day(from: Int, to: Int) = Dates.addDays(today, random.nextLong(from.toLong(), to + 1L))

        private fun minute() = Dates.time(random.nextInt(24), random.nextInt(60))

        private fun amount(): Long = if (chance(3)) Money.MAX_MINOR - random.nextInt(100) else random.nextLong(1, pick(listOf(100L, 10_000L, 1_000_000L, 100_000_000L)))

        private fun save(records: List<Synced>) {
            assertEquals(records.size, records.map { it::class to it.id }.toSet().size, "One change gives each record once")
            // As Repository.commit does.
            data = data.withRecords(records.map { record -> record.stamped(++stamp, "phone").let { if (it.deleted) it.erased() else it } })
        }

        fun step() {
            val before = today
            if (chance(60) && second < 79_000) second += random.nextInt(1, 7_200) else {
                today = Dates.addDays(today, random.nextLong(1, 9))
                second = random.nextInt(86_400)
            }
            // As Repository.newDay does, before anything else happens that day.
            if (today != before) save(Recurrings.postAllDue(data, today, now()))
            val what = try {
                act()
            } catch (e: EditError) {
                "refused: ${e.message}"
            }
            done += "${clock()} $what"
            if (done.size > 14) done.removeFirst()
            if (chance(25)) readAgain()
        }

        /** Nothing is added twice, nothing deleted comes back, nothing the person changed is undone. */
        private fun readAgain() {
            for (m in seen) if (m.at.date >= Dates.addDays(today, -30)) {
                val before = live.records()
                val key = SmsImport.key(m.text, "b")
                // The balance of a message recorded on a card, say, is only set once its entry is on an account that can have it.
                val open = !m.leftOut && data.checkpoints.none { it.smsKey == key }
                save(SmsImport.receive(data, m.text, m.at, m.clock, now = now(), sender = m.sender).records)
                val added = live.records() - before.toSet()
                assertEquals(emptyList(), added.filterNot { open && it is Checkpoint && it.smsKey == key }, "Read again: ${m.text}")
                assertEquals(before.size + added.size, live.records().size, "Read again: ${m.text}")
            }
        }

        private fun act(): String = when (random.nextInt(100)) {
            in 0..3 -> addAccount()
            in 4..7 -> changeAccount()
            in 8..9 -> pick(live.accounts).let { save(Edits.deleteAccount(data, it.id)); "deleted ${it.name}" }
            in 10..12 -> category()
            in 13..39 -> Edits.addTransaction(data, input(), clock(), createdAt = now()).let { save(listOf(it)); "added $it" }
            in 40..52 -> changeEntry()
            in 53..56 -> some(3).let { ids -> save(Edits.deleteTransactions(data, ids)); "deleted $ids" }
            in 57..59 -> some(6).let { ids -> save(Edits.setCategory(data, ids, pick(live.categories).id)); "category of $ids" }
            in 60..61 -> some(6).let { ids -> save(Edits.setScope(data, ids, pick(ExpenseScope.entries))); "scope of $ids" }
            in 62..70 -> setBalance()
            in 71..72 -> live.checkpoints.randomOrNull(random)?.let { save(Edits.deleteCheckpoint(data, it.id)); "deleted $it" } ?: "nothing"
            in 73..79 -> recurring()
            in 80..90 -> message()
            in 91..93 -> pick(CURRENCIES).let { currency -> save(listOf(Edits.setRate(data, currency, if (chance(25)) null else "${random.nextInt(1, 200)}.${random.nextInt(1, 1_000_000).toString().padStart(6, '0')}"))); "rate of $currency" }
            in 94..95 -> save(listOf(Edits.updateSettings(data) { it.copy(baseCurrency = if (chance(70)) "BDT" else pick(CURRENCIES)) })).let { "main currency ${data.settings.baseCurrency}" }
            in 96..98 -> save(Edits.setBudget(data, pick(ExpenseScope.entries), Dates.shiftMonth(Dates.monthOf(today), random.nextLong(-3, 2)), if (chance(20)) 0 else amount())).let { "a budget" }
            else -> restore()
        }

        private fun some(atMost: Int): Set<String> = live.transactions.shuffled(random).take(random.nextInt(1, atMost + 1)).map { it.id }.toSet()

        private fun addAccount(): String {
            val input = AccountInput("Account ${++names}", pick(AccountType.entries), pick(CURRENCIES), if (chance(20)) -amount() else amount(), if (chance(50)) today else day(-300, 0))
            save(Edits.addAccount(data, input, clock(), holdsNow = chance(50), createdAt = now()))
            return "added $input"
        }

        private fun changeAccount(): String {
            val a = pick(live.accounts)
            val same = AccountInput(a.name, a.type, a.currency, a.openingBalance, a.openingDate, a.isActive)
            val input = when (random.nextInt(4)) {
                0 -> same.copy(openingBalance = amount())
                1 -> same.copy(openingDate = day(-200, 0))
                2 -> same.copy(isActive = !a.isActive)
                else -> same.copy(currency = pick(CURRENCIES), type = pick(AccountType.entries))
            }
            save(Edits.changeAccount(data, a.id, input, clock()))
            return "changed $a to $input"
        }

        private fun category(): String {
            val c = pick(live.categories)
            when (random.nextInt(3)) {
                0 -> save(listOf(Edits.saveCategory(data, "Category ${++names}", pick(CategoryKind.entries), pick(ExpenseScope.entries), "gift", "lime", createdAt = now())))
                1 -> save(listOf(Edits.saveCategory(data, c.name, c.kind, pick(ExpenseScope.entries), c.icon, c.color, !c.isArchived, c.id)))
                else -> save(Edits.deleteCategory(data, c.id))
            }
            return "a category"
        }

        private fun input(): EntryInput {
            val type = pick(listOf(EntryType.INCOME, EntryType.EXPENSE, EntryType.EXPENSE, EntryType.EXPENSE, EntryType.TRANSFER, EntryType.TRANSFER))
            val spends = chance(40)
            return EntryInput(
                type, amount(), if (chance(50)) today else day(-90, 25), if (chance(40)) minute() else null, pick(live.accounts).id,
                toAccountId = if (type == EntryType.TRANSFER) pick(live.accounts).id else null, toAmount = if (type == EntryType.TRANSFER) amount() else null,
                categoryId = live.categories.filter { it.kind == if (type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE }.randomOrNull(random)?.id,
                scope = pick(ExpenseScope.entries + null), countAsExpense = type == EntryType.TRANSFER && spends,
                description = pick(listOf("", "Lunch", "Rent", "Salary ")), affectsBalance = chance(90),
            )
        }

        /** Opened in the form, something in it changed, saved. */
        private fun changeEntry(): String {
            val t = live.transactions.filter { it.type != EntryType.ADJUSTMENT }.randomOrNull(random) ?: return "nothing"
            val form = EntryDraft.of(t)
            val changed = when (random.nextInt(8)) {
                0 -> form.copy(amount = Money.editable(amount()))
                1 -> form.copy(date = day(-60, 20))
                2 -> form.copy(time = if (chance(50)) minute() else null)
                3, 4 -> form.withAccount(pick(live.accounts).id).let { if (it.needsToAmount(live)) it.copy(toAmount = Money.editable(amount())) else it }
                5 -> form.copy(affectsBalance = !form.affectsBalance)
                6 -> form.copy(type = EntryType.TRANSFER, toAccountId = pick(live.accounts).id, countAsExpense = chance(50), toAmount = Money.editable(amount()), expenseCategoryId = pick(live.categories).id)
                else -> form.withCategory(pick(live.categories)).copy(type = pick(listOf(EntryType.INCOME, EntryType.EXPENSE)))
            }
            // What its message reported: the balance of the account it is about, or of the one put in its place; never of the other side of a transfer.
            fun reported() = live.checkpoints.firstOrNull { it.smsKey != null && it.smsKey == t.smsKey?.let { key -> key.dropLast(1) + "b" } }
            val said = reported()
            save(Edits.changeTransaction(data, t.id, changed.toInput(live), clock()))
            val now = live.transactions.first { it.id == t.id }
            val had = setOf(t.accountId, t.toAccountId)
            reported()?.let { c ->
                val its = c.accountId == now.accountId || c.accountId == now.toAccountId
                assertTrue(if (c.accountId == said?.accountId) its || now.accountId in had || now.toAccountId in had else its && c.accountId !in had, "$c of $t, now $now")
            }
            return "changed $t to $changed"
        }

        private fun setBalance(): String {
            val account = pick(live.accounts)
            val clock = clock()
            val date = if (chance(70)) today else day(-120, 0)
            val time = if (chance(30)) minute() else null
            val typed = if (chance(10)) -amount() else amount()
            val record = chance(35)
            val shown = Ledger(data).recordedAt(account.id, date, time, clock)
            val result = Edits.setBalance(
                data, account.id, typed, date, time, clock, record = record, now = now(),
                categoryId = live.categories.filter { !it.isArchived && it.kind == if (typed < shown.balance) CategoryKind.EXPENSE else CategoryKind.INCOME }.randomOrNull(random)?.id,
            )
            save(result.records)
            assertEquals(typed - shown.balance, result.difference)
            if (date == today && time == null && !laterToday(account.id)) {
                assertEquals(typed, Ledger(data).balance(account.id, today), "What is typed is what the account shows")
            }
            return "balance of ${account.name} $typed at $date $time, recorded: ${result.recorded}"
        }

        /** Something planned for a later time today comes on top of what the account holds now. */
        private fun laterToday(accountId: String): Boolean =
            live.transactions.any { it.affectsBalance && it.date == today && (it.time ?: "") > clock().time!! && (it.accountId == accountId || it.toAccountId == accountId) }

        private fun recurring(): String {
            val rule = live.recurring.randomOrNull(random)
            val entry = input()
            val input = RecurringInput(
                entry.type, entry.amount, entry.accountId, entry.toAccountId, entry.toAmount, entry.categoryId, entry.countAsExpense, entry.scope ?: ExpenseScope.FAMILY,
                entry.description, null, pick(Frequency.entries), if (chance(40)) "${today.take(4)}-01-31" else day(-60, 30), if (chance(20)) day(0, 200) else null,
            )
            val what = if (rule == null) 0 else random.nextInt(7)
            val records = when (what) {
                0, 1 -> Recurrings.create(data, input, today, backfill = chance(50), createdAt = now())
                2 -> Recurrings.update(data, rule!!.id, input, today)
                3, 4 -> Recurrings.setActive(data, rule!!.id, !rule.isActive, today)
                5 -> Recurrings.skipNext(data, rule!!.id, today)
                else -> Recurrings.delete(data, rule!!.id)
            }
            // Today's goes by the phone's clock, which is another day than the one of this life.
            save(records.map { if (it is Transaction && !it.deleted && data.transactions.none { t -> t.id == it.id } && it.date == today) it.copy(loggedTime = clock().time) else it })
            return "recurring $what $rule $input"
        }

        private fun message(): String {
            // Money moved between the person's own accounts: the other side writes too.
            val other = waitsForItsOtherSide?.takeIf { chance(80) }
            waitsForItsOtherSide = null
            val wallet = if (other != null) !other.wallet else chance(60)
            val name = if (wallet) "bKash" else "City Bank"
            val (date, time) = if (other != null) other.date to other.time else if (chance(75)) today to clock().time!!.take(5) else day(-6, 0) to minute()
            val (amount, balance) = (other?.amount ?: random.nextLong(1, 5_000_000)) to random.nextLong(0, 50_000_000)
            fun tk(minor: Long) = Money.format(minor, "BDT", alwaysDecimals = true, plain = true)
            val on = date.split("-").reversed().joinToString("/")
            val id = "TX" + (++names).toString().padStart(8, '0')
            val moved = other != null || chance(30)
            if (moved && other == null) waitsForItsOtherSide = Moved(wallet, amount, date, time)
            val text = when (if (moved) if (wallet) 5 else 6 else if (wallet) random.nextInt(3) else 3 + random.nextInt(2)) {
                0 -> "Payment Tk ${tk(amount)} to Daraz (01712345678) successful. Balance Tk ${tk(balance)}. TrxID $id at $on $time"
                1 -> "You have received Tk ${tk(amount)} from 01812345678. Fee Tk 0.00. Balance Tk ${tk(balance)}. TrxID $id at $on $time"
                2 -> "Cash Out Tk ${tk(amount)} to 01912345678 successful. Fee Tk 37.00. Balance Tk ${tk(balance)}. TrxID $id at $on $time"
                3 -> "BDT ${tk(amount)} has been debited from your City Bank A/C ***4567 on $on $time. Available balance BDT ${tk(balance)}"
                5 -> "Add Money Tk ${tk(amount)} from City Bank successful. Fee Tk 0.00. Balance Tk ${tk(balance)}. TrxID $id at $on $time"
                6 -> "BDT ${tk(amount)} debited from your City Bank A/C ***4567 to bKash on $on at $time. Avl Bal BDT ${tk(balance)}"
                else -> "BDT ${tk(amount)} has been credited to your City Bank A/C ***4567 on $on $time. Available balance BDT ${tk(balance)}"
            }
            val before = live.checkpoints
            val own = live.accounts.firstOrNull { it.name == name }
            val what = if (chance(50)) {
                val received = SmsImport.receive(data, text, ReceivedAt(date, time), clock(), now = now(), sender = SmsSender(name))
                save(received.records)
                if (received is Received.Added || received is Received.Exists) seen += Seen(text, ReceivedAt(date, time), clock(), SmsSender(name), leftOut = false)
                if (received is Received.Added) assertEquals(text, live.transactions.first { it.id == received.ids.first() }.notes)
                received::class.simpleName
            } else {
                // On Import SMS: the person fills in what is missing.
                val item = SmsImport.build(text, data, today, SmsImport.rememberedAccounts(data, today), ReceivedAt(date, time))
                val account = own ?: pick(live.accounts)
                val draft = if (item.draft.type == EntryType.TRANSFER) item.draft.copy(toAccountId = item.draft.toAccountId ?: live.accounts.firstOrNull { it.name == "Cash" }?.id) else item.draft
                val kind = if (draft.type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
                val ready = item.copy(includeFee = chance(80), includeBalance = chance(80), draft = draft.copy(accountId = draft.accountId ?: account.id, categoryId = draft.categoryId ?: live.categories.firstOrNull { it.kind == kind && !it.isArchived }?.id))
                var result = SmsImport.add(data, ready, clock(), now = now())
                if (result.status == SmsStatus.DUPLICATE) {
                    result = if (chance(50)) SmsImport.add(data, ready, clock(), allowDuplicate = true, now = now()) else SmsImport.add(data, ready, clock(), sameAs = result.similar!!.id, now = now())
                }
                save(result.records)
                agrees(result, text)
                if (result.status == SmsStatus.ADDED || result.status == SmsStatus.EXISTS) seen += Seen(text, ReceivedAt(date, time), clock(), SmsSender(name), leftOut = !ready.includeBalance)
                result.status.name
            }
            val saved = live.checkpoints.firstOrNull { it.smsKey == SmsImport.key(text, "b") }
            val newest = saved != null && before.none { it.accountId == saved.accountId && ((it.messageDate ?: it.date) > date || ((it.messageDate ?: it.date) == date && (it.messageTime ?: it.time ?: it.loggedTime ?: "24:00") >= time)) } &&
                live.accounts.first { it.id == saved.accountId }.openingDate <= date
            if (newest && !laterToday(saved.accountId)) assertEquals(balance, Ledger(data).balance(saved.accountId, today), "The account shows what its newest message says: $text")
            return "$what: $text"
        }

        private fun agrees(result: SmsResult, text: String) {
            if (result.status == SmsStatus.ADDED) assertTrue(result.ids.isNotEmpty() && live.transactions.count { it.smsKey == SmsImport.key(text, "0") } == 1)
        }

        /** A new phone: the backup file is all there is. */
        private fun restore(): String {
            val file = Backup.read(Backup.write(data, today, 1_800_000_000_000, "test"))
            val restored = (file as? Backup.Read.Ok ?: throw AssertionError("$file")).data
            assertEquals(emptyList(), file.differences)
            val (then, now) = Ledger(data) to Ledger(restored)
            assertEquals(live.accounts.associate { it.name to then.dailyBalances(it.id, Dates.addDays(today, -40), today) }, restored.accounts.associate { it.name to now.dailyBalances(it.id, Dates.addDays(today, -40), today) })
            data = LedgerData()
            seen.clear()
            save(restored.records())
            return "restored a backup"
        }
    }

    // ---- The plain sums ------------------------------------------------------------------------

    private class Plain(data: LedgerData) {
        val live = data.live()
        val accounts = live.accounts.associateBy { it.id }
        val base = live.settings.baseCurrency

        /** Something on one account: a movement, or what it is known to hold then. */
        private class Moment(val date: String, val at: String, val rank: Int, val createdAt: Long, val id: String, val amount: Long, val known: Long?)

        private val moments: Map<String, List<Moment>> = accounts.values.associate { account ->
            val own = mutableListOf(Moment(account.openingDate, "00:00", 0, account.createdAt, account.id, 0, account.openingBalance))
            for (c in live.checkpoints) if (c.accountId == account.id) own += Moment(c.date, c.time ?: c.loggedTime ?: "24:00", 2, c.createdAt, c.id, 0, c.balance)
            for (t in live.transactions) {
                if (!t.affectsBalance) continue
                val at = t.time ?: t.loggedTime ?: "24:00"
                if (t.accountId == account.id) own += Moment(t.date, at, 1, t.createdAt, t.id, if (t.type == EntryType.INCOME) t.amount else -t.amount, null)
                if (t.toAccountId == account.id) own += Moment(t.date, at, 1, t.createdAt, t.id, t.toAmount ?: t.amount, null)
            }
            account.id to own.sortedWith(compareBy({ it.date }, { it.at }, { it.rank }, { it.createdAt }, { it.id }))
        }

        /** From the last known balance on, or back from the first one that comes later. */
        fun holds(accountId: String, date: String, at: String = "24:00"): Long {
            val all = moments.getValue(accountId)
            val (past, rest) = all.partition { it.date < date || (it.date == date && it.at <= at) }
            val last = past.indexOfLast { it.known != null }
            if (last >= 0) return past[last].known!! + past.drop(last + 1).sumOf { it.amount }
            val next = rest.indexOfFirst { it.known != null }
            return rest[next].known!! - rest.take(next).sumOf { it.amount }
        }

        /** The account has something to say about a period that ends then. */
        fun exists(account: Account, by: String): Boolean = account.openingDate <= by || moments.getValue(account.id).any { it.known == null && it.date <= by }

        val rates: Map<String, BigDecimal> = buildMap {
            put(base, BigDecimal.ONE)
            for (currency in accounts.values.map { it.currency }.toSet() - base) {
                val own = live.rates.firstOrNull { it.base == base && it.currency == currency }?.let { BigDecimal(it.rate) }
                val got = live.transactions.mapNotNull { t ->
                    val (from, to) = accounts[t.accountId]!!.currency to accounts[t.toAccountId]?.currency
                    val (units, paid) = if (from == currency && to == base) t.amount to t.toAmount!! else if (from == base && to == currency) t.toAmount!! to t.amount else return@mapNotNull null
                    BigDecimal(paid).divide(BigDecimal(units), 6, RoundingMode.HALF_UP).takeIf { it.signum() > 0 && it < BigDecimal("1000000000") }?.let { t to it }
                }.maxWithOrNull(compareBy({ (t, _) -> t.date }, { (t, _) -> t.createdAt }))
                (own ?: got?.second)?.let { put(currency, it) }
            }
        }

        fun worth(amount: Long, currency: String): Long? = rates[currency]?.let { BigDecimal(amount).multiply(it).setScale(0, RoundingMode.HALF_UP).toLong() }

        fun worth(t: Transaction): Long? = worth(t.amount, accounts.getValue(t.accountId).currency)

        /** All of these accounts together: each currency's sum is changed once. */
        fun together(accounts: List<Account>, date: String): Long =
            accounts.groupBy { it.currency }.entries.sumOf { (currency, list) -> worth(list.sumOf { holds(it.id, date) }, currency) ?: 0 }

        fun spends(t: Transaction) = t.type == EntryType.EXPENSE || (t.type == EntryType.TRANSFER && t.countAsExpense)
    }

    private fun check(life: Life) {
        val data = life.data
        val today = life.clock().today
        val plain = Plain(data)
        val live = plain.live
        val ledger = Ledger(data)
        val analytics = Analytics(data)
        val entries = Entries(data)
        val fx = analytics.currencies().conversion
        assertEquals(plain.rates.mapValues { it.value.stripTrailingZeros() }, fx.rates.mapValues { BigDecimal(it.value).stripTrailingZeros() }, "rates")

        // Nothing points at what is gone, and nothing is in it that the ledger's rules forbid.
        val categories = live.categories.associateBy { it.id }
        for (t in live.transactions) {
            assertTrue(t.accountId in plain.accounts && (t.toAccountId == null || t.toAccountId in plain.accounts) && (t.categoryId == null || t.categoryId in categories), "$t")
            assertTrue(t.amount in 1..Money.MAX_MINOR && (t.toAmount == null || t.toAmount in 1..Money.MAX_MINOR), "$t")
            assertEquals(t.type == EntryType.TRANSFER && plain.accounts[t.accountId]!!.currency != plain.accounts[t.toAccountId]!!.currency, t.toAmount != null, "$t")
            assertEquals(plain.spends(t), t.scope != null, "$t")
            assertEquals(if (t.type == EntryType.INCOME) CategoryKind.INCOME else if (plain.spends(t)) CategoryKind.EXPENSE else null, categories[t.categoryId]?.kind, "$t")
            // Opened and saved without a change, it is as it was.
            assertEquals(t.copy(updatedAt = 0, device = ""), Edits.changeTransaction(data, t.id, EntryDraft.of(t).toInput(live), life.clock()).single(), "Saved as it is")
        }
        for (c in live.checkpoints) assertTrue(c.accountId in plain.accounts, "$c")
        for (r in live.recurring) assertTrue(r.accountId in plain.accounts && (r.toAccountId == null || r.toAccountId in plain.accounts) && (r.categoryId == null || r.categoryId in categories), "$r")

        // What each account holds, any day and any moment.
        val summaries = ledger.summaries(today).associateBy { it.account.id }
        val from = Dates.addDays(today, -45)
        for (account in live.accounts) {
            val name = account.name
            for (date in listOf(today, Dates.addDays(today, -1), Dates.addDays(today, 40), account.openingDate, "2025-10-05", Dates.addDays(today, -life.random.nextLong(300)))) {
                assertEquals(plain.holds(account.id, date), ledger.balance(account.id, date), "$name on $date")
                val at = life.random.nextInt(24).toString().padStart(2, '0') + ":30"
                assertEquals(plain.holds(account.id, date, at), ledger.balanceAt(account.id, date, at), "$name on $date at $at")
            }
            for ((date, balance) in ledger.dailyBalances(account.id, from, today)) assertEquals(plain.holds(account.id, date), balance, "$name on $date in the chart")
            // The account's page: what it opened with, what came in and went out, and what balance updates corrected.
            val summary = summaries.getValue(account.id)
            assertEquals(plain.holds(account.id, today), summary.balance, name)
            val moved = live.transactions.filter { it.affectsBalance && it.date in account.openingDate..today && account.id in listOf(it.accountId, it.toAccountId) }.map { it.movement(account.id) }
            assertEquals(moved.filter { it > 0 }.sum() to -moved.filter { it < 0 }.sum(), summary.inflow to summary.outflow, name)
            assertEquals(summary.balance, account.openingBalance + summary.inflow - summary.outflow + summary.corrections, name)
            assertEquals(plain.holds(account.id, "2099-01-01") - summary.balance, summary.scheduledNet, "$name later")
            // Of two for the same moment the last one holds.
            for ((at, updates) in ledger.balanceUpdates(account.id).map { it.checkpoint }.groupBy { it.date to (it.time ?: it.loggedTime ?: "24:00") }) {
                val last = updates.maxWith(compareBy({ it.createdAt }, { it.id }))
                assertEquals(last.balance, ledger.balanceAt(account.id, at.first, at.second), "$last holds")
            }
        }
        assertEquals(plain.together(live.accounts, today), BalanceTotals.of(summaries.values.toList(), fx).total, "everything you have")

        // Months and years: the figures, what they are made of, the lists behind them and the reports.
        val month = Dates.monthOf(today)
        val periods = listOf(0L, -1L, 1L, -life.random.nextLong(14)).map { ReportPeriod.Month(Dates.shiftMonth(month, it)) } + ReportPeriod.Year(today.take(4).toInt()) + ReportPeriod.Year(2025)
        for (period in periods) {
            val about = period.key
            val within = live.transactions.filter { it.date in period.from..period.to }
            fun sum(which: (Transaction) -> Boolean) = within.filter(which).sumOf { plain.worth(it) ?: 0 }
            val income = sum { it.type == EntryType.INCOME }
            val spending = sum(plain::spends)
            val report = Report.build(analytics, period, fx, today)
            assertEquals(listOf(income, spending, income - spending, sum { it.type == EntryType.TRANSFER && !it.countAsExpense }), report.summary.let { listOf(it.income, it.expenses, it.netSavings, it.transfers) }, about)
            assertEquals(spending, report.categories.sumOf { it.total }, "$about by category")
            assertEquals(income, report.incomeCategories.sumOf { it.total }, "$about income by category")
            assertEquals(spending, report.scopes.sumOf { it.total }, "$about by scope")
            for (scope in report.scopes) assertEquals(scope.total, report.scopeCategories.getValue(scope.scope).sumOf { it.total }, "$about ${scope.scope}")
            if (period is ReportPeriod.Month) assertEquals(spending, report.daily.sumOf { it.second }, "$about by day")
            if (period is ReportPeriod.Year) assertEquals(income to spending, report.months.sumOf { it.income } to report.months.sumOf { it.expenses }, "$about by month")
            assertEquals(within.size, report.count, "$about entries")

            // The list a figure leads to adds up to it.
            fun list(filter: EntryFilter) = filter.copy(from = period.from, to = period.to).let { entries.totals(entries.select(it, fx), fx) }
            assertEquals(Triple(income, spending, report.summary.transfers), list(EntryFilter()).let { Triple(it.income, it.spending, it.transfers) }, "$about listed")
            for (line in report.categories) assertEquals(line.total, list(EntryFilter(kind = EntryKind.SPENDING, categoryId = line.category.id)).spending, "$about ${line.category.name} listed")
            for (scope in report.scopes) assertEquals(scope.total, list(EntryFilter(kind = EntryKind.SPENDING, scope = scope.scope)).spending, "$about ${scope.scope} listed")

            // From everything there was to everything there is.
            val before = Dates.addDays(period.from, -1)
            for (a in report.accounts) {
                assertEquals(plain.holds(a.account.id, before) to plain.holds(a.account.id, period.to), a.opening to a.closing, "$about ${a.account.name}")
                assertEquals(a.closing, a.opening + a.inflow - a.outflow + a.corrections, "$about ${a.account.name}")
            }
            val statement = report.statement
            assertEquals(statement.closing, statement.opening + statement.changes.sumOf { it.amount }, "$about adds up")
            assertEquals(plain.together(live.accounts.filter { plain.exists(it, before) }, before), statement.opening, "$about begins")
            assertEquals(plain.together(live.accounts.filter { plain.exists(it, period.to) }, period.to), statement.closing, "$about ends")
            assertEquals(income to -spending, statement.amount(Statement.Kind.INCOME) to statement.amount(Statement.Kind.SPENDING), about)
        }

        // Budgets: the one last set by then, against all that was spent for each.
        for (which in listOf(month, Dates.shiftMonth(month, -1))) for (line in analytics.budgets(which, fx)) {
            val spent = live.transactions.filter { Dates.monthOf(it.date) == which && it.scope == line.scope }.sumOf { plain.worth(it) ?: 0 }
            val budget = live.budgets.filter { it.scope == line.scope && it.effectiveFrom <= "$which-01" }.maxByOrNull { it.effectiveFrom }?.amount?.takeIf { it > 0 }
            assertEquals(listOf(spent, budget, budget?.minus(spent)), listOf(line.spent, line.budget, line.remaining), "$which ${line.scope}")
        }

        // Each occurrence of a recurring one is there once, on or before today.
        val occurrences = live.transactions.filter { it.recurringId != null }
        assertEquals(occurrences.size, occurrences.map { it.recurringId to it.occurrenceDate }.toSet().size)
        for (rule in live.recurring) if (rule.isActive && rule.nextOccurrence != null) assertTrue(rule.nextOccurrence > today, "$rule is due")
    }

    private companion object {
        val SEEDS = System.getenv("HISAB_SEEDS")?.toInt() ?: 8
        const val STEPS = 240
        val CURRENCIES = listOf("BDT", "BDT", "USD", "EUR")
    }
}
