package io.github.fr_ost.hisab.core

import java.io.OutputStream
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream

/**
 * The backup file: everything one person has recorded, as JSON — the same
 * format as the website's (src/lib/backup.ts, "hisab-backup" version 1), so a
 * file moves between the website and the app in either direction.
 *
 * A file is read as untrusted input: every row is checked, every reference
 * must point inside the file, and nothing in it can refer to anything else.
 * Rows get ids that are the same on every phone for the same file, so two
 * phones restoring one file end up with the same records.
 */
object Backup {
    const val FORMAT = "hisab-backup"
    const val VERSION = 1

    private const val NEWER = "This backup is from a newer version of Hisab. Update the app first."

    /** The website's limit for how often a recurring transaction has come up. */
    private const val MAX_OCCURRENCES = 1_000_000

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    sealed interface Read {
        data class Ok(
            val data: LedgerData,
            val summary: Summary,
            val exportedAt: String,
            /** The day its balances are for. */
            val asOf: String,
            /** Accounts whose balance, worked out again here, isn't the one written in the file. */
            val differences: List<Difference>,
        ) : Read
        /** `isBackup`: it is one all the same, whole, but not for this Hisab (a newer one wrote it, say). */
        data class Bad(val message: String, val isBackup: Boolean = false) : Read
    }

    data class Difference(val account: String, val currency: String, val inBackup: Long, val restored: Long)

    data class Summary(
        val accounts: Int,
        val categories: Int,
        val transactions: Int,
        val balanceUpdates: Int,
        val budgets: Int,
        val exchangeRates: Int,
        val recurring: Int,
    )

    /** Read a backup file. The records it gives are unstamped: the caller stamps them as it saves them. */
    fun read(contents: String): Read {
        // An editor that saved the file again may have put a byte order mark in front.
        val text = contents.removePrefix("\uFEFF")
        val file = try {
            json.decodeFromString(File.serializer(), text)
        } catch (_: IllegalArgumentException) {
            // Also what a newer Hisab writes, if it writes its rows in another way.
            val head = runCatching { json.decodeFromString(Head.serializer(), text) }.getOrNull()?.takeIf { it.format == FORMAT }
            return Read.Bad(if (head != null && head.version > VERSION) NEWER else "This isn't a Hisab backup file, or it is damaged.", isBackup = head != null)
        }
        if (file.format != FORMAT) return Read.Bad("This isn't a Hisab backup file.")
        if (file.version > VERSION) return Read.Bad(NEWER, isBackup = true)
        return try {
            val data = convert(file)
            Read.Ok(data, summarize(file), file.exportedAt, file.asOf, differences(file, data))
        } catch (e: Invalid) {
            Read.Bad("The backup can't be used: ${e.message}. Nothing was changed.", isBackup = true)
        }
    }

    private fun differences(file: File, data: LedgerData): List<Difference> {
        if (!Dates.isValid(file.asOf)) return emptyList()
        val ledger = Ledger(data)
        return file.accounts.mapNotNull { a ->
            val inBackup = a.balance?.let(Money::parse) ?: return@mapNotNull null
            val restored = ledger.balance(a.id, file.asOf)
            if (restored == inBackup) null else Difference(a.name, a.currency, inBackup, restored)
        }
    }

    private class Invalid(message: String) : Exception(message)

    /** Check each row of a list; a problem says which row it is in ("transaction 12: …"). */
    private inline fun <T, R> List<T>.rows(what: String, check: (T) -> R): List<R> = mapIndexed { index, row ->
        try {
            check(row)
        } catch (e: Invalid) {
            fail("$what ${index + 1}: ${e.message}")
        }
    }

    private fun <T> unique(list: List<T>, what: String, problem: String, key: (T) -> String?) {
        val seen = HashSet<String>()
        list.forEachIndexed { index, item -> key(item)?.let { if (!seen.add(it)) fail("$what ${index + 1} $problem") } }
    }

    private fun fail(message: String): Nothing = throw Invalid(message)

    private fun money(value: String, what: String): Long = Money.parse(value) ?: fail("$what \"${value.take(40)}\" is not an amount")

    private fun positive(value: String, what: String): Long = money(value, what).also { if (it <= 0) fail("$what must be greater than zero") }

    private fun date(value: String, what: String): String =
        (if (DAY.matches(value)) value.inCalendar() else value).also { if (!Dates.isValid(it)) fail("$what \"$value\" is not a date") }

    private val DAY = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    /** Version 2 took years like 0987 for dates in messages: such a day is read and written as the nearest one of the years Hisab counts with. */
    private fun String.inCalendar(): String = coerceIn("1900-01-01", "2200-12-31")

    private fun time(value: String?, what: String): String? = value?.also { if (!Dates.isTime(it)) fail("$what \"$it\" is not a time") }

    private fun loggedTime(value: String?): String? = value?.takeIf { Dates.isTimeWithSeconds(it) }

    private fun instant(value: String, what: String): Long = try {
        Instant.parse(value).toEpochMilli()
    } catch (_: DateTimeParseException) {
        fail("$what \"${value.take(40)}\" is not a moment")
    } catch (_: ArithmeticException) {
        fail("$what \"${value.take(40)}\" is not a moment")
    }

    private inline fun <reified T : Enum<T>> enumOf(value: String, what: String): T =
        enumValues<T>().firstOrNull { it.name == value } ?: fail("$what \"$value\" is not known")

    private fun currency(value: String): String = value.also { if (!Regex("^[A-Z]{3}$").matches(it)) fail("\"$it\" is not a currency code") }

    private fun convert(file: File): LedgerData {
        val s = file.settings
        val settings = Settings(
            displayName = s.displayName.take(60),
            baseCurrency = currency(s.baseCurrency),
            numberFormat = enumOf(s.numberFormat, "Number format"),
            incomeCurrency = s.incomeCurrency?.let(::currency),
            expenseCurrency = s.expenseCurrency?.let(::currency),
            autoLockMinutes = s.autoLockMinutes.coerceIn(0, 60),
            timezone = s.timezone.take(64),
        )

        val accounts = file.accounts.rows("account") { a ->
            if (a.name.isBlank()) fail("it has no name")
            Account(
                id = a.id,
                name = a.name.trim().take(60),
                type = enumOf(a.type, "Account type"),
                currency = currency(a.currency),
                openingBalance = money(a.openingBalance, "Opening balance"),
                openingDate = date(a.openingDate, "Opening date"),
                isActive = a.isActive,
                icon = a.icon,
                color = a.color,
                sortOrder = a.sortOrder,
                createdAt = instant(a.createdAt, "Created"),
            )
        }
        val accountIds = accounts.map { it.id }.toSet()
        val currencyOf = accounts.associate { it.id to it.currency }
        unique(accounts, "account", "repeats an id used by an earlier account") { it.id }
        unique(accounts, "account", "repeats the name of an earlier account") { it.name.lowercase() }

        val categories = file.categories.rows("category") { c ->
            if (c.name.isBlank()) fail("it has no name")
            val kind = enumOf<CategoryKind>(c.kind, "Category kind")
            Category(
                id = c.id,
                name = c.name.trim().take(40),
                kind = kind,
                defaultScope = if (kind == CategoryKind.EXPENSE) c.defaultScope?.let { enumOf<ExpenseScope>(it, "Scope") } ?: ExpenseScope.PERSONAL else null,
                icon = c.icon,
                color = c.color,
                isArchived = c.isArchived,
                sortOrder = c.sortOrder,
                createdAt = instant(c.createdAt, "Created"),
            )
        }
        val categoryKinds = categories.associate { it.id to it.kind }
        unique(categories, "category", "repeats an id used by an earlier category") { it.id }
        unique(categories, "category", "repeats the name of an earlier category") { "${it.kind}:${it.name.lowercase()}" }

        fun account(id: String) {
            if (id !in accountIds) fail("it is on an account that isn't in the file")
        }

        fun checkEntry(type: EntryType, accountId: String, toAccountId: String?, toAmount: String?, countAsExpense: Boolean, categoryId: String?, scope: ExpenseScope?, rule: Boolean) {
            account(accountId)
            val transfer = type == EntryType.TRANSFER
            if (transfer) {
                if (toAccountId == null) fail("the transfer has no destination")
                account(toAccountId)
                if (toAccountId == accountId) fail("the transfer goes to the account it comes from")
                // The amount received is recorded exactly when the two accounts differ in
                // currency (a rule may carry one it doesn't need: dropped when it posts).
                val crosses = currencyOf[accountId] != currencyOf[toAccountId]
                if (crosses && toAmount == null) fail("it moves money between currencies without the amount received")
                if (!crosses && toAmount != null && !rule) fail("it has an amount received, though both accounts use the same currency")
            } else if (toAccountId != null || countAsExpense) {
                fail("only a transfer has a destination")
            }
            val spending = type == EntryType.EXPENSE || (transfer && countAsExpense)
            val needsCategory = type == EntryType.INCOME || spending
            if (needsCategory != (categoryId != null)) fail(if (needsCategory) "it has no category" else "it has a category it can't have")
            if (categoryId != null) {
                val kind = categoryKinds[categoryId] ?: fail("it has a category that isn't in the file")
                if (kind != (if (type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE)) fail("its category is of the other kind")
            }
            if (spending != (scope != null)) fail(if (spending) "it doesn't say whether it is Personal or Family" else "it is marked Personal or Family, which only spending can be")
        }

        unique(file.recurring, "recurring transaction", "repeats an id used by an earlier one") { it.id }
        val recurring = file.recurring.rows("recurring transaction") { r ->
            val type = enumOf<EntryType>(r.type, "Type")
            if (type == EntryType.ADJUSTMENT) fail("it can't be an adjustment")
            val scope = r.scope?.let { enumOf<ExpenseScope>(it, "Scope") }
            checkEntry(type, r.accountId, r.toAccountId, r.toAmount, r.countAsExpense, r.categoryId, scope, rule = true)
            val frequency = enumOf<Frequency>(r.frequency, "Frequency")
            val startDate = date(r.startDate, "Start date")
            val index = r.occurrenceIndex.coerceAtLeast(0)
            // Its dates are counted from the start: past the last one there is, nothing could go on from here.
            if (index > MAX_OCCURRENCES || !Dates.isValid(Recurrings.occurrenceDate(startDate, frequency, index))) fail("it has come up more often than there are dates")
            Recurring(
                id = r.id,
                type = type,
                amount = positive(r.amount, "Amount"),
                accountId = r.accountId,
                toAccountId = r.toAccountId,
                toAmount = r.toAmount?.let { positive(it, "Amount received") },
                categoryId = r.categoryId,
                countAsExpense = r.countAsExpense,
                scope = scope,
                description = r.description.take(140),
                notes = r.notes?.take(2000),
                frequency = frequency,
                startDate = startDate,
                endDate = r.endDate?.let { date(it, "End date") },
                occurrenceIndex = index,
                nextOccurrence = r.nextOccurrence?.let { date(it, "Next date") },
                isActive = r.isActive,
                createdAt = instant(r.createdAt, "Created"),
            )
        }
        val recurringIds = recurring.map { it.id }.toSet()

        val seen = HashMap<String, Int>()
        unique(file.transactions, "transaction", "comes from the same SMS as an earlier one") { t -> t.idempotencyKey?.takeIf { it.startsWith("sms:") } }
        unique(file.transactions, "transaction", "is an occurrence that was already posted") { t -> if (t.recurringId != null && t.occurrenceDate != null) "${t.recurringId}:${t.occurrenceDate}" else null }
        val transactions = file.transactions.rows("transaction") { t ->
            val type = enumOf<EntryType>(t.type, "Type")
            val scope = t.scope?.let { enumOf<ExpenseScope>(it, "Scope") }
            val amount = money(t.amount, "Amount")
            if (type == EntryType.ADJUSTMENT) {
                if (amount == 0L) fail("the adjustment is zero")
                account(t.accountId)
            } else {
                if (amount <= 0) fail("the amount must be greater than zero")
                checkEntry(type, t.accountId, t.toAccountId, t.toAmount, t.countAsExpense, t.categoryId, scope, rule = false)
            }
            val recurringId = t.recurringId?.also { if (it !in recurringIds) fail("it was posted by a recurring transaction that isn't in the file") }
            val key = t.idempotencyKey?.takeIf { it.startsWith("sms:") }
            val base = listOf("tx", t.createdAt, t.accountId, t.type, t.amount, t.date, t.idempotencyKey.orEmpty())
            val n = seen.merge(base.joinToString("|"), 1, Int::plus)!!
            Transaction(
                id = Ids.stable(*(base + n.toString()).toTypedArray()),
                type = type,
                amount = amount,
                date = date(t.date, "Date"),
                time = time(t.time, "Time"),
                loggedTime = if (t.time == null) loggedTime(t.loggedTime) else null,
                accountId = t.accountId,
                toAccountId = t.toAccountId,
                toAmount = t.toAmount?.let { positive(it, "Amount received") },
                categoryId = t.categoryId,
                countAsExpense = t.countAsExpense,
                scope = scope,
                description = t.description.take(140),
                notes = t.notes?.take(2000),
                recurringId = recurringId,
                occurrenceDate = t.occurrenceDate?.let { date(it, "Occurrence") },
                affectsBalance = type == EntryType.ADJUSTMENT || t.affectsBalance,
                smsKey = key,
                createdAt = instant(t.createdAt, "Created"),
            )
        }

        unique(file.balanceUpdates, "balance update", "comes from the same SMS as an earlier one") { it.smsKey }
        val checkpoints = file.balanceUpdates.rows("balance update") { c ->
            account(c.accountId)
            val source = enumOf<CheckpointSource>(c.source, "Source")
            if ((source == CheckpointSource.SMS) != (c.messageDate != null)) fail("it comes from an SMS but has no message date")
            val base = listOf("cp", c.createdAt, c.accountId, c.date, c.balance, c.smsKey.orEmpty())
            val n = seen.merge(base.joinToString("|"), 1, Int::plus)!!
            Checkpoint(
                id = Ids.stable(*(base + n.toString()).toTypedArray()),
                accountId = c.accountId,
                date = date(c.date, "Date"),
                time = time(c.time, "Time"),
                loggedTime = if (c.time == null) loggedTime(c.loggedTime) else null,
                balance = money(c.balance, "Balance"),
                source = source,
                note = c.note?.take(500),
                smsKey = c.smsKey,
                messageDate = c.messageDate?.let { date(it, "Message date") },
                messageTime = time(c.messageTime, "Message time"),
                createdAt = instant(c.createdAt, "Created"),
            )
        }

        unique(file.budgets, "budget", "repeats the month of an earlier budget") { "${it.scope}:${it.effectiveFrom}" }
        val budgets = file.budgets.rows("budget") { b ->
            val scope = enumOf<ExpenseScope>(b.scope, "Scope")
            val from = date(b.effectiveFrom, "Budget month")
            if (!from.endsWith("-01")) fail("it doesn't start on the first of a month")
            val amount = money(b.amount, "Budget")
            if (amount < 0) fail("it is negative")
            Budget(Budget.idOf(scope, from), scope, from, amount)
        }

        unique(file.exchangeRates, "exchange rate", "repeats an earlier one") { "${it.base}:${it.currency}" }
        val rates = file.exchangeRates.rows("exchange rate") { r ->
            if (!Money.isRate(r.rate)) fail("\"${r.rate}\" is not a rate")
            if (r.base == r.currency) fail("it is for the main currency")
            Rate(Rate.idOf(currency(r.base), currency(r.currency)), r.base, r.currency, Money.normalizeRate(r.rate))
        }

        return LedgerData(settings, accounts, categories, transactions, checkpoints, budgets, rates, recurring)
    }

    private fun summarize(file: File) = Summary(
        accounts = file.accounts.size,
        categories = file.categories.size,
        transactions = file.transactions.size,
        balanceUpdates = file.balanceUpdates.size,
        budgets = file.budgets.size,
        exchangeRates = file.exchangeRates.size,
        recurring = file.recurring.size,
    )

    fun summarize(data: LedgerData): Summary {
        val live = data.live()
        return Summary(live.accounts.size, live.categories.size, live.transactions.size, live.checkpoints.size, live.budgets.size, live.rates.size, live.recurring.size)
    }

    /**
     * Rows that no longer fit together — an entry on an account that is gone
     * counts nowhere, but a file with it in would be refused — are put right:
     * whatever Hisab writes, it can read back.
     */
    private fun sound(live: LedgerData): LedgerData {
        val accounts = live.accounts.mapTo(HashSet()) { it.id }
        val rules = live.recurring.filter { it.accountId in accounts && (it.toAccountId == null || it.toAccountId in accounts) }
        val ruleIds = rules.mapTo(HashSet()) { it.id }
        val entries = live.transactions.mapNotNull { t ->
            val from = t.accountId in accounts
            val to = t.toAccountId == null || t.toAccountId in accounts
            when {
                from && to -> t
                // Half of a transfer: what it did to the account that is still here.
                t.type != EntryType.TRANSFER || !t.affectsBalance || (!from && !to) -> null
                else -> Transaction(
                    t.id, EntryType.ADJUSTMENT, if (from) -t.amount else t.toAmount ?: t.amount, t.date, t.time, t.loggedTime,
                    accountId = if (from) t.accountId else t.toAccountId!!, description = t.description, notes = t.notes, createdAt = t.createdAt,
                )
            }
        }
        val known = live.categories.mapTo(HashSet()) { it.id }
        val lost = (entries.filter { it.categoryId != null && it.categoryId !in known }.map { it.categoryId!! to if (it.type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE } +
            rules.filter { it.categoryId != null && it.categoryId !in known }.map { it.categoryId!! to if (it.type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE }).toMap()
        // Not a name that is taken: by one recovered earlier, say.
        val taken = live.categories.mapTo(HashSet()) { it.name.trim().lowercase() }
        val names = generateSequence(1) { it + 1 }.map { "Recovered $it" }.filter { it.lowercase() !in taken }.iterator()
        val found = lost.entries.mapIndexed { index, (id, kind) ->
            Category(id, names.next(), kind, if (kind == CategoryKind.EXPENSE) ExpenseScope.PERSONAL else null, sortOrder = 1000 + index, createdAt = 0)
        }
        return live.copy(
            accounts = live.accounts.map { it.copy(openingDate = it.openingDate.inCalendar()) },
            categories = live.categories + found,
            recurring = rules,
            transactions = entries.map { t -> t.copy(date = t.date.inCalendar(), recurringId = t.recurringId?.takeIf { it in ruleIds }) },
            checkpoints = live.checkpoints.filter { it.accountId in accounts }.map { it.copy(date = it.date.inCalendar(), messageDate = it.messageDate?.inCalendar()) },
        )
    }

    /** Everything recorded, as a backup file (balances as of the end of `asOf`). */
    fun write(data: LedgerData, asOf: String, exportedAt: Long, appVersion: String): String =
        json.encodeToString(File.serializer(), file(data, asOf, exportedAt, appVersion))

    /** The same, written as it goes: years of messages as one text take more memory than a small phone has left. */
    @OptIn(ExperimentalSerializationApi::class)
    fun write(data: LedgerData, asOf: String, exportedAt: Long, appVersion: String, to: OutputStream) =
        json.encodeToStream(File.serializer(), file(data, asOf, exportedAt, appVersion), to)

    private fun file(data: LedgerData, asOf: String, exportedAt: Long, appVersion: String): File {
        val live = sound(data.live())
        val ledger = Ledger(live)
        val s = live.settings
        return File(
            format = FORMAT,
            version = VERSION,
            exportedAt = Instant.ofEpochMilli(exportedAt).toString(),
            asOf = asOf,
            app = FileApp("android $appVersion"),
            settings = FileSettings(s.displayName, s.baseCurrency, s.timezone, s.numberFormat.name, s.autoLockMinutes, s.incomeCurrency, s.expenseCurrency),
            accounts = live.accounts.map { a ->
                FileAccount(a.id, a.name, a.type.name, a.currency, Money.decimal(a.openingBalance), a.openingDate, a.isActive, a.icon, a.color, a.sortOrder,
                    Instant.ofEpochMilli(a.createdAt).toString(), Money.decimal(ledger.balance(a.id, asOf)))
            },
            categories = live.categories.map { c ->
                FileCategory(c.id, c.name, c.kind.name, c.defaultScope?.name, c.icon, c.color, c.isArchived, c.sortOrder, Instant.ofEpochMilli(c.createdAt).toString())
            },
            recurring = live.recurring.map { r ->
                FileRecurring(r.id, r.type.name, Money.decimal(r.amount), r.accountId, r.toAccountId, r.toAmount?.let(Money::decimal), r.categoryId, r.countAsExpense,
                    r.scope?.name, r.description, r.notes, r.frequency.name, r.startDate, r.endDate, r.occurrenceIndex, r.nextOccurrence, r.isActive,
                    Instant.ofEpochMilli(r.createdAt).toString())
            },
            transactions = live.transactions.sortedWith(compareBy({ it.date }, { it.createdAt })).map { t ->
                FileTransaction(t.type.name, Money.decimal(t.amount), t.date, t.time, t.loggedTime, t.accountId, t.toAccountId, t.toAmount?.let(Money::decimal),
                    t.categoryId, t.countAsExpense, t.scope?.name, t.description, t.notes, t.recurringId, t.occurrenceDate, t.affectsBalance, t.smsKey,
                    Instant.ofEpochMilli(t.createdAt).toString())
            },
            balanceUpdates = live.checkpoints.sortedWith(compareBy({ it.date }, { it.createdAt })).map { c ->
                FileBalanceUpdate(c.accountId, c.date, c.time, c.loggedTime, Money.decimal(c.balance), c.source.name, c.note, c.smsKey, c.messageDate, c.messageTime,
                    Instant.ofEpochMilli(c.createdAt).toString())
            },
            budgets = live.budgets.sortedWith(compareBy({ it.scope }, { it.effectiveFrom })).map { FileBudget(it.scope.name, it.effectiveFrom, Money.decimal(it.amount)) },
            exchangeRates = live.rates.map { FileRate(it.base, it.currency, it.rate) },
        )
    }

    /** What says which file it is: the only part every version writes the same way. */
    @Serializable
    private data class Head(val format: String, val version: Int)

    @Serializable
    private data class File(
        val format: String,
        val version: Int,
        val exportedAt: String,
        val asOf: String,
        val app: FileApp? = null,
        val settings: FileSettings,
        val accounts: List<FileAccount>,
        val categories: List<FileCategory>,
        val recurring: List<FileRecurring>,
        val transactions: List<FileTransaction>,
        val balanceUpdates: List<FileBalanceUpdate>,
        val budgets: List<FileBudget>,
        val exchangeRates: List<FileRate>,
    )

    @Serializable
    private data class FileApp(val version: String)

    @Serializable
    private data class FileSettings(
        val displayName: String,
        val baseCurrency: String,
        val timezone: String,
        val numberFormat: String,
        val autoLockMinutes: Int,
        val incomeCurrency: String? = null,
        val expenseCurrency: String? = null,
    )

    @Serializable
    private data class FileAccount(
        val id: String,
        val name: String,
        val type: String,
        val currency: String,
        val openingBalance: String,
        val openingDate: String,
        val isActive: Boolean,
        val icon: String? = null,
        val color: String? = null,
        val sortOrder: Int,
        val createdAt: String,
        val balance: String? = null,
    )

    @Serializable
    private data class FileCategory(
        val id: String,
        val name: String,
        val kind: String,
        val defaultScope: String? = null,
        val icon: String,
        val color: String,
        val isArchived: Boolean,
        val sortOrder: Int,
        val createdAt: String,
    )

    @Serializable
    private data class FileRecurring(
        val id: String,
        val type: String,
        val amount: String,
        val accountId: String,
        val toAccountId: String? = null,
        val toAmount: String? = null,
        val categoryId: String? = null,
        val countAsExpense: Boolean,
        val scope: String? = null,
        val description: String,
        val notes: String? = null,
        val frequency: String,
        val startDate: String,
        val endDate: String? = null,
        val occurrenceIndex: Int,
        val nextOccurrence: String? = null,
        val isActive: Boolean,
        val createdAt: String,
    )

    @Serializable
    private data class FileTransaction(
        val type: String,
        val amount: String,
        val date: String,
        val time: String? = null,
        val loggedTime: String? = null,
        val accountId: String,
        val toAccountId: String? = null,
        val toAmount: String? = null,
        val categoryId: String? = null,
        val countAsExpense: Boolean,
        val scope: String? = null,
        val description: String,
        val notes: String? = null,
        val recurringId: String? = null,
        val occurrenceDate: String? = null,
        val affectsBalance: Boolean,
        @SerialName("idempotencyKey") val idempotencyKey: String? = null,
        val createdAt: String,
    )

    @Serializable
    private data class FileBalanceUpdate(
        val accountId: String,
        val date: String,
        val time: String? = null,
        val loggedTime: String? = null,
        val balance: String,
        val source: String,
        val note: String? = null,
        val smsKey: String? = null,
        val messageDate: String? = null,
        val messageTime: String? = null,
        val createdAt: String,
    )

    @Serializable
    private data class FileBudget(val scope: String, val effectiveFrom: String, val amount: String)

    @Serializable
    private data class FileRate(val base: String, val currency: String, val rate: String)
}
