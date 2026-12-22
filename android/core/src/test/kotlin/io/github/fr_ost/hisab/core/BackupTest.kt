package io.github.fr_ost.hisab.core

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

class BackupTest {
    /** A small file shaped exactly like one the website writes (src/lib/backup.ts). */
    private val websiteFile = """
        {"format":"hisab-backup","version":1,"exportedAt":"2026-09-28T10:00:00.000Z","asOf":"2026-09-28","app":{"version":"abc123"},
         "settings":{"displayName":"Rafi","baseCurrency":"BDT","timezone":"Asia/Dhaka","numberFormat":"SOUTH_ASIAN","autoLockMinutes":15,"incomeCurrency":null,"expenseCurrency":"BDT"},
         "accounts":[
           {"id":"cash1","name":"Cash","type":"CASH","currency":"BDT","openingBalance":"1000.00","openingDate":"2026-01-01","isActive":true,"icon":"wallet","color":"green","sortOrder":0,"createdAt":"2026-01-01T00:00:00.000Z","balance":"2800.00"},
           {"id":"bk1","name":"bKash","type":"MOBILE_WALLET","currency":"BDT","openingBalance":"2537.00","openingDate":"2026-01-01","isActive":true,"icon":null,"color":null,"sortOrder":1,"createdAt":"2026-01-01T00:00:01.000Z","balance":"500.00"}
         ],
         "categories":[
           {"id":"food","name":"Food","kind":"EXPENSE","defaultScope":"PERSONAL","icon":"utensils","color":"orange","isArchived":false,"sortOrder":10,"createdAt":"2026-01-01T00:00:00.000Z"},
           {"id":"sal","name":"Salary","kind":"INCOME","defaultScope":null,"icon":"briefcase","color":"green","isArchived":false,"sortOrder":10,"createdAt":"2026-01-01T00:00:00.000Z"}
         ],
         "recurring":[],
         "transactions":[
           {"type":"TRANSFER","amount":"2000.00","date":"2026-09-28","time":"10:05","loggedTime":null,"accountId":"bk1","toAccountId":"cash1","toAmount":null,"categoryId":null,"countAsExpense":false,"scope":null,"description":"Cash out","notes":"Cash Out Tk 2,000.00 …","recurringId":null,"occurrenceDate":null,"affectsBalance":true,"idempotencyKey":"sms:0123456789abcdef0123456789abcdef01234567:0","createdAt":"2026-09-28T04:06:00.000Z"},
           {"type":"EXPENSE","amount":"37.00","date":"2026-09-28","time":"10:05","loggedTime":null,"accountId":"bk1","toAccountId":null,"toAmount":null,"categoryId":"food","countAsExpense":false,"scope":"PERSONAL","description":"Cash out fee","notes":null,"recurringId":null,"occurrenceDate":null,"affectsBalance":true,"idempotencyKey":"sms:0123456789abcdef0123456789abcdef01234567:1","createdAt":"2026-09-28T04:06:00.010Z"},
           {"type":"EXPENSE","amount":"200.00","date":"2026-09-20","time":null,"loggedTime":"18:30:00","accountId":"cash1","toAccountId":null,"toAmount":null,"categoryId":"food","countAsExpense":false,"scope":"FAMILY","description":"Dinner","notes":null,"recurringId":null,"occurrenceDate":null,"affectsBalance":true,"idempotencyKey":null,"createdAt":"2026-09-20T12:30:00.000Z"}
         ],
         "balanceUpdates":[
           {"accountId":"bk1","date":"2026-09-28","time":null,"loggedTime":"10:06:00","balance":"500.00","source":"SMS","note":null,"smsKey":"sms:0123456789abcdef0123456789abcdef01234567:b","messageDate":"2026-09-28","messageTime":"10:05","createdAt":"2026-09-28T04:06:00.020Z"}
         ],
         "budgets":[{"scope":"PERSONAL","effectiveFrom":"2026-09-01","amount":"30000.00"}],
         "exchangeRates":[{"base":"BDT","currency":"USD","rate":"122.5"}]}
    """.trimIndent()

    private fun ok(text: String): Backup.Read.Ok = when (val read = Backup.read(text)) {
        is Backup.Read.Ok -> read
        is Backup.Read.Bad -> fail(read.message)
    }

    @Test
    fun readsTheWebsitesBackupWithTheSameBalances() {
        val read = ok(websiteFile)
        assertEquals(Backup.Summary(2, 2, 3, 1, 1, 1, 0), read.summary)
        val data = read.data
        assertEquals("Rafi", data.settings.displayName)
        val ledger = Ledger(data)
        // The balances the file recorded for its day.
        assertEquals(tk("2800"), ledger.balance("cash1", "2026-09-28"))
        assertEquals(tk("500"), ledger.balance("bk1", "2026-09-28"))
        val fee = data.transactions.single { it.description == "Cash out fee" }
        assertEquals("sms:0123456789abcdef0123456789abcdef01234567:1", fee.smsKey)
        assertEquals("18:30:00", data.transactions.single { it.description == "Dinner" }.loggedTime)
        assertEquals(listOf(Budget("PERSONAL:2026-09-01", ExpenseScope.PERSONAL, "2026-09-01", tk("30000"))), data.budgets)
        assertEquals("BDT:USD", data.rates.single().id)
    }

    @Test
    fun comparesTheBalancesItWorksOutWithTheOnesInTheFile() {
        assertEquals(emptyList(), ok(websiteFile).differences)
        val changed = ok(websiteFile.replace("\"balance\":\"2800.00\"", "\"balance\":\"2700.00\""))
        assertEquals(listOf(Backup.Difference("Cash", "BDT", tk("2700"), tk("2800"))), changed.differences)
    }

    @Test
    fun aDeletedRecordKeepsNothingOfWhatWasWrittenInIt() {
        val data = ok(websiteFile).data
        for (record in data.records()) {
            val gone = record.stamped(5, "phone", deleted = true).erased()
            assertEquals(record.id, gone.id)
            for (word in listOf("Cash", "bKash", "Food", "Dinner", "2,000")) assertTrue(word !in gone.toString() || record is Settings, "$word is left in $gone")
        }
        val fee = data.transactions.single { it.description == "Cash out fee" }
        assertEquals(fee.smsKey, (fee.copy(deleted = true).erased() as Transaction).smsKey)
    }

    @Test
    fun theSameFileGivesTheSameIdsOnEveryPhone() {
        val first = ok(websiteFile).data
        val second = ok(websiteFile).data
        assertEquals(first.transactions.map { it.id }, second.transactions.map { it.id })
        assertEquals(first.checkpoints.map { it.id }, second.checkpoints.map { it.id })
        assertEquals(3, first.transactions.map { it.id }.toSet().size)
    }

    @Test
    fun writesAFileTheWebsiteAndThisAppReadBackToTheSameLedger() {
        val data = ok(websiteFile).data
        val written = Backup.write(data, "2026-09-28", 1_790_000_000_000, "1.0.40")
        assertTrue(written.contains("\"format\":\"hisab-backup\""))
        assertTrue(written.contains("\"idempotencyKey\":\"sms:"))
        val again = ok(written).data
        assertEquals(data.accounts, again.accounts)
        assertEquals(data.categories, again.categories)
        assertEquals(data.transactions.map { it.copy(id = "") }.toSet(), again.transactions.map { it.copy(id = "") }.toSet())
        assertEquals(data.checkpoints.map { it.copy(id = "") }.toSet(), again.checkpoints.map { it.copy(id = "") }.toSet())
        assertEquals(data.budgets, again.budgets)
        assertEquals(data.rates, again.rates)
        assertEquals(data.settings, again.settings)
        assertEquals(Ledger(data).balance("bk1", "2026-09-28"), Ledger(again).balance("bk1", "2026-09-28"))
    }

    /** A large ledger is written as it goes, never held as one text. */
    @Test
    fun whatIsWrittenAsItGoesIsTheSameFile() {
        val data = ok(websiteFile).data
        // Longer than any buffer, and nothing in it may be cut in two at its end.
        val hard = listOf("ক্ষ্ম্য ৳৫০০", "😀👨‍👩‍👧", "\"quoted\" \\ back", "a\nb\tc\r\u0000\u001f\u2028", "half \ud83d", "\ude00 half", "plain")
        val notes = (0..40).map { n -> "x".repeat(n) + (0..900).joinToString("") { hard[(it * 7 + n) % hard.size] } }
        val long = data.copy(transactions = data.transactions.mapIndexed { i, t -> t.copy(notes = notes[i % notes.size]) } + notes.mapIndexed { i, text -> data.transactions.first().copy(id = "n$i", notes = text, smsKey = null) })
        val text = Backup.write(long, "2026-09-28", 1_790_000_000_000, "test")
        val streamed = ByteArrayOutputStream().also { Backup.write(long, "2026-09-28", 1_790_000_000_000, "test", it) }.toByteArray()
        assertTrue(text.length > 200_000)
        assertContentEquals(text.toByteArray(Charsets.UTF_8), streamed)
    }

    @Test
    fun aFileHisabWritesCanAlwaysBeReadBack() {
        // Rows on an account and a category that are gone (left behind by a fault): never a file that is refused.
        val f = Fixture()
        val cash = f.account("Cash", 100_000)
        val gone = f.account("Gone", 50_000)
        f.expense(cash, 10_000, "2026-09-01")
        f.expense(gone, 20_000, "2026-09-02")
        f.transfer(cash, gone, 5_000, "2026-09-03")
        f.update(gone, 1_000, "2026-09-04")
        val broken = f.data.copy(
            accounts = f.data.accounts.filter { it.id != gone },
            categories = f.data.categories.filter { it.id != f.food },
            transactions = f.data.transactions.map { it.copy(recurringId = "no-such-rule") },
        )
        val read = ok(Backup.write(broken, "2026-09-28", 1_790_000_000_000, "test"))
        assertEquals(listOf(EntryType.EXPENSE to 10_000L, EntryType.ADJUSTMENT to -5_000L), read.data.transactions.map { it.type to it.amount })
        assertEquals("Recovered 1", read.data.categories.single { it.id == f.food }.name)
        assertEquals(Ledger(broken).balance(cash, "2026-09-28"), Ledger(read.data).balance(cash, "2026-09-28"))
        assertEquals(emptyList(), read.differences)
    }

    /** What is due is worked out at every start: a count that leads to no date would stop Hisab each time. */
    @Test
    fun aRuleThatCameRoundMoreOftenThanAnyDateAllowsIsRefused() {
        fun file(times: Int, frequency: String) = websiteFile.replace(
            "\"recurring\":[]",
            """"recurring":[{"id":"rent","type":"EXPENSE","amount":"100.00","accountId":"cash1","toAccountId":null,"toAmount":null,"categoryId":"food","countAsExpense":false,"scope":"PERSONAL","description":"Rent","notes":null,"frequency":"$frequency","startDate":"2026-01-05","endDate":null,"occurrenceIndex":$times,"nextOccurrence":"2026-08-05","isActive":true,"createdAt":"2026-01-01T00:00:00.000Z"}]""",
        )
        for (frequency in listOf("YEARLY", "MONTHLY", "WEEKLY")) {
            val read = Backup.read(file(2_000_000_000, frequency))
            if (read is Backup.Read.Ok) Recurrings.due(read.data, "2026-09-28")
            assertTrue((read as Backup.Read.Bad).message.contains("recurring transaction 1: "), read.message)
        }
        assertEquals(Recurrings.Due(2, "2026-08-05"), Recurrings.due(ok(file(7, "MONTHLY")).data, "2026-09-28"))
    }

    @Test
    fun whatIsLostTwiceIsRecoveredUnderTwoNames() {
        // A category was lost, and its entries came back from a backup as "Recovered 1"; now another one is.
        val f = Fixture()
        val cash = f.account("Cash", 100_000)
        f.category("recovered 1", CategoryKind.EXPENSE)
        f.expense(cash, 10_000, "2026-09-01")
        f.income(cash, 5_000, "2026-09-02")
        val broken = f.data.copy(categories = f.data.categories.filter { it.id != f.food && it.id != f.salary })
        val read = ok(Backup.write(broken, "2026-09-28", 1_790_000_000_000, "test"))
        assertEquals(listOf("recovered 1", "Recovered 2", "Recovered 3"), read.data.categories.map { it.name })
        assertEquals(2, read.data.transactions.size)
    }

    @Test
    fun aDifferenceTooLargeForAnEntryIsNotRecordedAsOne() {
        // Both balances can be; the entry between them couldn't, and no backup with it could be read again.
        val f = Fixture()
        val bank = f.account("Bank", -60_000_000_000_000L)
        val refused = runCatching { Edits.setBalance(f.data, bank, 60_000_000_000_000L, "2026-09-28", null, Clock("2026-09-28", "10:00:00"), record = true, categoryId = f.salary) }.exceptionOrNull()
        assertTrue(refused is EditError && refused.field == "balance", "$refused")
        val update = Edits.setBalance(f.data, bank, 60_000_000_000_000L, "2026-09-28", null, Clock("2026-09-28", "10:00:00"))
        assertEquals(60_000_000_000_000L, Ledger(ok(Backup.write(f.data.withRecords(update.records), "2026-09-28", 1_790_000_000_000, "test")).data).balance(bank, "2026-09-28"))
    }

    @Test
    fun aRefusedFileIsStillKnownAsABackupWhenItIsAWholeOne() {
        // Backups never writes over what is one, though this Hisab can't use it.
        fun known(text: String) = (Backup.read(text) as Backup.Read.Bad).isBackup
        assertTrue(known(websiteFile.replace("\"version\":1", "\"version\":2")))
        assertTrue(known("""{"format":"hisab-backup","version":3,"ledger":{"rows":[]}}"""))
        assertTrue(known("""{"format":"hisab-backup","version":1,"ledger":{"rows":[]}}"""))
        assertTrue(known(websiteFile.replace("\"amount\":\"200.00\"", "\"amount\":\"lots\"")))
        for (other in listOf("", "not json", """{"format":"something-else"}""", websiteFile.trimEnd().dropLast(1), websiteFile.take(500))) assertTrue(!known(other), other.take(60))
    }

    @Test
    fun aFileAnEditorHasPutAMarkInFrontOfIsRead() {
        // Notepad, for one, begins a file it saves with a byte order mark. The website reads such a file too.
        assertEquals(ok(websiteFile).data, ok("\uFEFF$websiteFile").data)
    }

    @Test
    fun aRuleThatLeavesTheCalendarIsRefused() {
        fun with(frequency: String, index: Long) = websiteFile.replace(
            "\"recurring\":[]",
            """"recurring":[{"id":"rent","type":"EXPENSE","amount":"100.00","accountId":"cash1","toAccountId":null,"toAmount":null,"categoryId":"food","countAsExpense":false,"scope":"FAMILY",
                "description":"Rent","notes":null,"frequency":"$frequency","startDate":"2026-01-01","endDate":null,"occurrenceIndex":$index,"nextOccurrence":"2026-09-01","isActive":true,"createdAt":"2026-01-01T00:00:00.000Z"}]""",
        )
        for ((frequency, index) in listOf("YEARLY" to 2_000_000_000L, "YEARLY" to 10_000L, "WEEKLY" to 1_000_000L)) {
            val read = Backup.read(with(frequency, index))
            assertTrue(read is Backup.Read.Bad && "recurring transaction 1" in read.message, "$frequency $index: $read")
        }
        val rule = ok(with("MONTHLY", 8)).data
        assertEquals(1, Recurrings.due(rule, "2026-09-28")?.count)
    }

    /** A report or a search that counts on from the year 9999 would never end, and version 2 took such years from messages ("A/C 10-11-0987"). */
    @Test
    fun aYearOutsideTheCalendarInUseIsTheNearestInIt() {
        fun with(date: String) = Backup.read(websiteFile.replace("\"date\":\"2026-09-20\"", "\"date\":\"$date\""))
        for ((date, day) in listOf("0000-01-01" to "1900-01-01", "0987-11-10" to "1900-01-01", "1900-01-01" to "1900-01-01", "2200-12-31" to "2200-12-31", "2201-01-01" to "2200-12-31", "9999-12-31" to "2200-12-31")) {
            assertEquals(day, assertIs<Backup.Read.Ok>(with(date)).data.transactions[2].date, date)
        }
        for (date in listOf("2026-02-31", "20260920", "99999-12-31", "২০২৬-০৯-২০", "yesterday", "")) assertIs<Backup.Read.Bad>(with(date), date)
    }

    /** The website refuses a file with such a day in it. */
    @Test
    fun aYearOutsideTheCalendarInUseIsNotWritten() {
        val f = Fixture()
        val cash = f.account("Cash", 100_000, openingDate = "0987-11-10")
        f.expense(cash, 10_000, "0987-11-10")
        f.expense(cash, 20_000, "9999-12-31")
        f.update(cash, 80_000, "0987-11-11")
        val text = Backup.write(f.data, "2026-09-28", 1_790_000_000_000, "test")
        assertTrue("0987-" !in text && "9999-" !in text, text)
        val read = ok(text)
        assertEquals(listOf("1900-01-01", "2200-12-31"), read.data.transactions.map { it.date })
        assertEquals(Ledger(f.data).balance(cash, "2026-09-28"), Ledger(read.data).balance(cash, "2026-09-28"))
        assertEquals(emptyList(), read.differences)
    }

    @Test
    fun refusesFilesThatArentRightAndSaysWhy() {
        fun bad(text: String): String = when (val read = Backup.read(text)) {
            is Backup.Read.Bad -> read.message
            is Backup.Read.Ok -> fail("accepted: $text")
        }
        assertTrue(bad("not json").contains("isn't a Hisab backup"))
        assertTrue(bad("""{"format":"something-else"}""").contains("isn't a Hisab backup"))
        assertTrue(bad(websiteFile.replace("\"createdAt\":\"2026-09-20T12:30:00.000Z\"", "\"createdAt\":\"+999999999-01-01T00:00:00Z\"")).contains("is not a moment"))
        assertTrue(bad(websiteFile.replace("\"version\":1", "\"version\":2")).contains("newer version"))
        assertTrue(bad("""{"format":"hisab-backup","version":3,"ledger":{"rows":[]}}""").contains("newer version"))
        assertTrue(bad("""{"format":"hisab-backup","version":1,"ledger":{"rows":[]}}""").contains("damaged"))
        assertTrue(bad(websiteFile.replace("\"amount\":\"37.00\"", "\"amount\":\"-37.00\"")).contains("greater than zero"))
        assertTrue(bad(websiteFile.replace("\"amount\":\"200.00\"", "\"amount\":\"lots\"")).contains("not an amount"))
        assertTrue(bad(websiteFile.replace("\"categoryId\":\"food\",\"countAsExpense\":false,\"scope\":\"FAMILY\"", "\"categoryId\":\"nowhere\",\"countAsExpense\":false,\"scope\":\"FAMILY\"")).contains("category that isn't in the file"))
        assertTrue(bad(websiteFile.replace("\"accountId\":\"cash1\",\"toAccountId\":null", "\"accountId\":\"someone-elses\",\"toAccountId\":null")).contains("account that isn't in the file"))
        assertTrue(bad(websiteFile.replace("\"toAccountId\":\"cash1\"", "\"toAccountId\":\"bk1\"")).contains("comes from"))
        assertTrue(bad(websiteFile.replace("\"date\":\"2026-09-20\"", "\"date\":\"2026-02-30\"")).contains("not a date"))
        assertTrue(bad(websiteFile.replace("\"categoryId\":\"food\",\"countAsExpense\":false,\"scope\":\"FAMILY\"", "\"categoryId\":\"sal\",\"countAsExpense\":false,\"scope\":\"FAMILY\"")).contains("other kind"))
        assertTrue(bad(websiteFile.replace(":1\",\"createdAt\":\"2026-09-28T04:06:00.010Z\"", ":0\",\"createdAt\":\"2026-09-28T04:06:00.010Z\"")).contains("same SMS"))
        assertIs<Backup.Read.Ok>(Backup.read(websiteFile.replace("\"icon\":\"wallet\"", "\"icon\":\"wallet\",\"somethingNew\":5")))
        // It says which row.
        assertTrue(bad(websiteFile.replace("\"amount\":\"200.00\"", "\"amount\":\"lots\"")).contains("transaction 3: Amount \"lots\""))
        assertTrue(bad(websiteFile.replace("\"name\":\"bKash\"", "\"name\":\" cash \"")).contains("account 2 repeats the name"))
        // Money between currencies needs what arrived, and only then.
        assertTrue(bad(websiteFile.replace("\"name\":\"Cash\",\"type\":\"CASH\",\"currency\":\"BDT\"", "\"name\":\"Cash\",\"type\":\"CASH\",\"currency\":\"USD\"")).contains("without the amount received"))
        assertTrue(bad(websiteFile.replace("\"toAccountId\":\"cash1\",\"toAmount\":null", "\"toAccountId\":\"cash1\",\"toAmount\":\"5.00\"")).contains("same currency"))
    }
}
