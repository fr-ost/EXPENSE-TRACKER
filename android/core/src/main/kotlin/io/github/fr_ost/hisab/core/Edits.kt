package io.github.fr_ost.hisab.core

/** Why an edit was refused, in words for the person; `field` says which field to point at. */
class EditError(message: String, val field: String? = null) : Exception(message)

/** What a person enters for a transaction (amounts in paisa). */
data class EntryInput(
    val type: EntryType,
    val amount: Long,
    val date: String,
    val time: String? = null,
    val accountId: String,
    val toAccountId: String? = null,
    val toAmount: Long? = null,
    val categoryId: String? = null,
    val scope: ExpenseScope? = null,
    val countAsExpense: Boolean = false,
    val description: String = "",
    val notes: String? = null,
    val affectsBalance: Boolean = true,
)

data class AccountInput(
    val name: String,
    val type: AccountType,
    val currency: String,
    val openingBalance: Long,
    val openingDate: String,
    val isActive: Boolean = true,
    val icon: String? = null,
    val color: String? = null,
)

/**
 * Every change a person can make, with the website's rules
 * (src/lib/server/services). Each returns the records to save — unstamped:
 * the store stamps them with its clock and device as it saves them.
 */
object Edits {
    private fun refuse(message: String, field: String? = null): Nothing = throw EditError(message, field)

    // ---- Transactions ------------------------------------------------------

    /**
     * Everything wrong with an entry, each with the field to point at; empty
     * when it can be saved. An inactive account or archived category is fine
     * only when the entry already used it (editing an old entry).
     */
    fun problems(data: LedgerData, input: EntryInput, clock: Clock, existing: Transaction? = null): List<EditError> {
        val live = data.live()
        val found = mutableListOf<EditError>()
        fun problem(message: String, field: String? = null) {
            found += EditError(message, field)
        }
        if (existing?.type == EntryType.ADJUSTMENT) {
            return listOf(EditError("A balance adjustment can't be changed. Delete it and update the account's balance instead."))
        }
        if (input.type == EntryType.ADJUSTMENT) return listOf(EditError("Record a balance update instead."))
        if (input.amount <= 0) problem("Enter an amount greater than zero.", "amount")
        if (input.amount > Money.MAX_MINOR) problem("That amount is too large.", "amount")
        if (!Dates.isValid(input.date)) {
            problem("Choose a valid date.", "date")
        } else if (input.date > Dates.addYears(clock.today, 1)) {
            problem("Dates more than a year ahead aren't allowed. Use a recurring transaction for future payments.", "date")
        }
        if (input.time != null && !Dates.isTime(input.time)) problem("Use a time like 14:30.", "time")
        if (input.description.length > 140) problem("Keep the description under 140 characters.", "description")
        if ((input.notes?.length ?: 0) > 2000) problem("Keep notes under 2000 characters.", "notes")

        fun usable(id: String, field: String, previous: String?): Account? {
            val account = live.accounts.firstOrNull { it.id == id }
            when {
                account == null -> problem("Choose an account.", field)
                !account.isActive && account.id != previous -> problem("${account.name} is inactive. Reactivate it to record new transactions.", field)
            }
            return account
        }
        fun checkCategory(kind: CategoryKind) {
            val category = live.categories.firstOrNull { it.id == input.categoryId }
            when {
                category == null -> problem("Choose a category.", "categoryId")
                category.kind != kind -> problem(if (kind == CategoryKind.EXPENSE) "Choose an expense category." else "Choose an income category.", "categoryId")
                category.isArchived && category.id != existing?.categoryId -> problem("${category.name} is archived. Restore it to use it.", "categoryId")
            }
        }

        val account = usable(input.accountId, "accountId", existing?.accountId)
        if (input.type == EntryType.TRANSFER) {
            when (input.toAccountId) {
                null -> problem("Choose the account the money went to.", "toAccountId")
                input.accountId -> problem("Choose a different destination account.", "toAccountId")
                else -> {
                    val destination = usable(input.toAccountId, "toAccountId", existing?.toAccountId)
                    if (account != null && destination != null && destination.currency != account.currency) {
                        when {
                            input.toAmount == null -> problem("${destination.name} uses ${destination.currency}. Enter the amount it received.", "toAmount")
                            input.toAmount <= 0 -> problem("Enter the amount received.", "toAmount")
                            input.toAmount > Money.MAX_MINOR -> problem("That amount is too large.", "toAmount")
                        }
                    }
                }
            }
        }
        when {
            input.type == EntryType.INCOME -> checkCategory(CategoryKind.INCOME)
            input.type == EntryType.EXPENSE || input.countAsExpense -> checkCategory(CategoryKind.EXPENSE)
        }
        return found
    }

    /** Check an entry (`problems`) and turn it into a transaction. */
    fun resolve(data: LedgerData, input: EntryInput, clock: Clock, id: String, createdAt: Long, existing: Transaction? = null): Transaction {
        problems(data, input, clock, existing).firstOrNull()?.let { throw it }
        val live = data.live()
        val account = live.accounts.first { it.id == input.accountId }
        val transfer = input.type == EntryType.TRANSFER
        val spending = input.type == EntryType.EXPENSE || (transfer && input.countAsExpense)
        val destination = if (transfer) live.accounts.first { it.id == input.toAccountId } else null
        val category = if (transfer && !input.countAsExpense) null else live.categories.first { it.id == input.categoryId }
        // An edit that leaves the date and time alone keeps the entry where it was.
        val unmoved = existing != null && existing.date == input.date && existing.time == input.time
        return Transaction(
            id = id,
            type = input.type,
            amount = input.amount,
            date = input.date,
            time = input.time,
            loggedTime = if (input.time != null) null else if (unmoved) existing.loggedTime else Ledger.loggedTimeFor(input.date, null, clock),
            accountId = account.id,
            toAccountId = destination?.id,
            // Recorded only when the two accounts use different currencies.
            toAmount = if (destination != null && destination.currency != account.currency) input.toAmount else null,
            categoryId = category?.id,
            countAsExpense = transfer && input.countAsExpense,
            scope = if (spending) input.scope ?: category?.defaultScope ?: ExpenseScope.PERSONAL else null,
            description = input.description.trim(),
            notes = input.notes?.trim()?.ifEmpty { null },
            affectsBalance = input.affectsBalance,
            recurringId = existing?.recurringId,
            occurrenceDate = existing?.occurrenceDate,
            smsKey = existing?.smsKey,
            createdAt = existing?.createdAt ?: createdAt,
        )
    }

    fun addTransaction(data: LedgerData, input: EntryInput, clock: Clock, id: String = Ids.new(), createdAt: Long = System.currentTimeMillis()): Transaction =
        resolve(data, input, clock, id, createdAt)

    fun updateTransaction(data: LedgerData, id: String, input: EntryInput, clock: Clock): Transaction {
        val existing = data.live().transactions.firstOrNull { it.id == id } ?: refuse("That transaction no longer exists.")
        return resolve(data, input, clock, id, existing.createdAt, existing)
    }

    /**
     * Change a transaction (`updateTransaction`), and the balance its message
     * reported with it: that is the balance of the account the message is
     * about. With another account in its place, it goes there too, at the
     * moment the message was sent; or goes for good where it can't be that
     * one's (a card, another currency). It stays where the entry merely
     * leaves the account out: a withdrawal that is cash spent now.
     */
    fun changeTransaction(data: LedgerData, id: String, input: EntryInput, clock: Clock): List<Synced> {
        val live = data.live()
        val changed = updateTransaction(live, id, input, clock)
        val key = changed.smsKey?.takeIf { it.endsWith(":0") }?.let { it.dropLast(1) + "b" }
        val reported = live.checkpoints.firstOrNull { it.smsKey != null && it.smsKey == key }
        if (reported == null || reported.accountId == changed.accountId || reported.accountId == changed.toAccountId) return listOf(changed)
        val before = live.transactions.first { it.id == id }
        val received = before.type == EntryType.INCOME || before.toAccountId == reported.accountId
        val to = live.accounts.first { it.id == if (received && changed.type == EntryType.TRANSFER) changed.toAccountId else changed.accountId }
        if (to.id == before.accountId || to.id == before.toAccountId) return listOf(changed)
        if (to.type == AccountType.CARD || to.currency != live.accounts.firstOrNull { it.id == reported.accountId }?.currency) return listOf(changed, reported.copy(deleted = true))
        val sent = reported.messageDate ?: reported.date
        return listOf(changed, reported.copy(accountId = to.id, date = sent, time = reported.messageTime, loggedTime = reported.loggedTime.takeIf { reported.messageTime == null && sent == reported.date }))
    }

    /**
     * Delete a transaction. One made from an SMS takes the balance that
     * message reported with it (its fee stays: it is a transaction of its own).
     */
    fun deleteTransaction(data: LedgerData, id: String): List<Synced> = deleteTransactions(data, setOf(id))

    // ---- Several transactions at once ---------------------------------------

    /** Delete several transactions, each as `deleteTransaction` does. */
    fun deleteTransactions(data: LedgerData, ids: Set<String>): List<Synced> {
        val live = data.live()
        val (gone, left) = live.transactions.partition { it.id in ids }
        fun balances(of: List<Transaction>) = of.mapNotNullTo(HashSet()) { t -> t.smsKey?.takeIf { it.endsWith(":0") }?.let { it.dropLast(1) + "b" } }
        val own = balances(gone)
        // A transfer can have a message from each side. The second has no entry of its own (`SmsImport.linkToRecorded`),
        // and what it reported is known by the entry's accounts and moment.
        val second = balances(data.transactions.filter { it.deleted })
        fun Checkpoint.isFor(t: Transaction) = t.smsKey?.endsWith(":0") == true && messageDate == t.date && messageTime == t.time && (accountId == t.accountId || accountId == t.toAccountId)
        return gone.map { it.copy(deleted = true) } +
            live.checkpoints.filter { c -> c.smsKey in own || (c.smsKey in second && gone.any(c::isFor) && left.none(c::isFor)) }.map { it.copy(deleted = true) }
    }

    /**
     * One category for several transactions: for those it is meant for (an
     * income category for income, an expense one for spending); the others stay
     * as they are. As in the form, an expense category also says who it is
     * usually for. Returns those that change.
     */
    fun setCategory(data: LedgerData, ids: Set<String>, categoryId: String): List<Transaction> {
        val live = data.live()
        val category = live.categories.firstOrNull { it.id == categoryId } ?: refuse("That category no longer exists.", "categoryId")
        if (category.isArchived) refuse("${category.name} is archived. Restore it to use it.", "categoryId")
        return live.transactions
            .filter { it.id in ids && it.categoryKind == category.kind && it.categoryId != categoryId }
            .map { it.copy(categoryId = categoryId, scope = if (it.isSpending) category.defaultScope ?: it.scope else null) }
    }

    /** Who the spending among several transactions was for. Returns those that change. */
    fun setScope(data: LedgerData, ids: Set<String>, scope: ExpenseScope): List<Transaction> =
        data.live().transactions.filter { it.id in ids && it.isSpending && it.scope != scope }.map { it.copy(scope = scope) }

    // ---- Accounts ----------------------------------------------------------

    fun saveAccount(
        data: LedgerData,
        input: AccountInput,
        id: String? = null,
        createdAt: Long = System.currentTimeMillis(),
        today: String = Dates.today(),
    ): Account {
        val live = data.live()
        val name = input.name.trim().replace(Regex("\\s+"), " ")
        if (name.isEmpty()) refuse("Give the account a name.", "name")
        if (name.length > 60) refuse("Keep the name under 60 characters.", "name")
        if (live.accounts.any { it.id != id && it.name.equals(name, ignoreCase = true) }) refuse("You already have an account called $name.", "name")
        if (!Regex("^[A-Z]{3}$").matches(input.currency)) refuse("Choose a currency.", "currency")
        if (!Dates.isValid(input.openingDate)) refuse("Choose a valid date.", "openingDate")
        if (input.openingDate > today) refuse("The opening date can't be in the future.", "openingDate")
        if (kotlin.math.abs(input.openingBalance) > Money.MAX_MINOR) refuse("That amount is too large.", "openingBalance")
        val existing = id?.let { key -> live.accounts.firstOrNull { it.id == key } ?: refuse("That account no longer exists.") }
        if (existing != null && existing.currency != input.currency && hasHistory(live, existing.id)) {
            // Amounts already recorded (entries, balance updates, rules) are in this currency.
            refuse("This account already has entries in ${existing.currency}, so its currency is fixed.", "currency")
        }
        return Account(
            id = id ?: Ids.new(),
            name = name,
            type = input.type,
            currency = input.currency,
            openingBalance = input.openingBalance,
            openingDate = input.openingDate,
            isActive = input.isActive,
            icon = input.icon,
            color = input.color,
            sortOrder = existing?.sortOrder ?: ((live.accounts.maxOfOrNull { it.sortOrder } ?: 0) + 10),
            createdAt = existing?.createdAt ?: createdAt,
        )
    }

    /**
     * A new account. With `holdsNow` its balance is what it holds at this
     * moment, not at the start of the day: kept as a balance update too, so
     * what happened earlier today is already in it, whenever it is recorded.
     */
    fun addAccount(data: LedgerData, input: AccountInput, clock: Clock, holdsNow: Boolean, id: String = Ids.new(), createdAt: Long = System.currentTimeMillis()): List<Synced> {
        val account = saveAccount(data, input, null, createdAt, clock.today).copy(id = id)
        if (!holdsNow || input.openingDate != clock.today) return listOf(account)
        return listOf(account, updateBalance(data.withRecords(listOf(account)), id, input.openingBalance, clock.today, null, clock, createdAt = createdAt))
    }

    /** The balance update made together with an account (`addAccount` with `holdsNow`), if it is still as it was made. */
    fun firstUpdate(data: LedgerData, account: Account): Checkpoint? = data.live().checkpoints.firstOrNull {
        it.accountId == account.id && it.smsKey == null && it.createdAt == account.createdAt && it.balance == account.openingBalance && it.date == account.openingDate
    }

    /**
     * Change an account. The balance update made with it (`addAccount`)
     * belongs to its opening balance: it follows a new amount, and goes when
     * the opening balance is for another day — it was never said on its own.
     */
    fun changeAccount(data: LedgerData, id: String, input: AccountInput, clock: Clock): List<Synced> {
        val before = data.live().accounts.firstOrNull { it.id == id }
        val account = saveAccount(data, input, id, today = clock.today)
        val first = before?.let { firstUpdate(data, it) }
        val follows = when {
            first == null -> null
            input.openingDate != before.openingDate -> first.copy(deleted = true)
            input.openingBalance != before.openingBalance -> first.copy(balance = input.openingBalance)
            else -> null
        }
        return listOfNotNull(account, follows)
    }

    /**
     * Something is recorded in the account's currency: an entry, a balance
     * update or a recurring one. The balance update made with the account
     * isn't yet: like the opening balance, it is still the form's own.
     */
    fun hasHistory(data: LedgerData, accountId: String): Boolean {
        val live = data.live()
        val first = live.accounts.firstOrNull { it.id == accountId }?.let { firstUpdate(live, it) }
        return live.transactions.any { it.accountId == accountId || it.toAccountId == accountId } ||
            live.checkpoints.any { it.accountId == accountId && it.id != first?.id } ||
            live.recurring.any { it.accountId == accountId || it.toAccountId == accountId }
    }

    /** Delete an account that was never used; one with history is deactivated instead. */
    fun deleteAccount(data: LedgerData, id: String): List<Synced> {
        val live = data.live()
        val account = live.accounts.firstOrNull { it.id == id } ?: return emptyList()
        val used = live.transactions.count { it.accountId == id || it.toAccountId == id }
        if (used > 0) refuse("This account has $used transaction${if (used == 1) "" else "s"}. Deactivate it instead to hide it while keeping its history.")
        if (live.recurring.any { it.accountId == id || it.toAccountId == id }) {
            refuse("Recurring transactions use this account. Remove them first, or deactivate the account instead.")
        }
        return listOf(account.copy(deleted = true)) + live.checkpoints.filter { it.accountId == id }.map { it.copy(deleted = true) }
    }

    // ---- Balance updates -----------------------------------------------------

    /**
     * "This account holds X" at a moment: the ledger is corrected to agree.
     * Not for the future, nor for a time later today.
     */
    fun updateBalance(
        data: LedgerData,
        accountId: String,
        balance: Long,
        date: String,
        time: String?,
        clock: Clock,
        note: String? = null,
        id: String = Ids.new(),
        createdAt: Long = System.currentTimeMillis(),
    ): Checkpoint {
        val live = data.live()
        live.accounts.firstOrNull { it.id == accountId } ?: refuse("That account no longer exists.")
        if (!Dates.isValid(date)) refuse("Choose a valid date.", "date")
        if (date > clock.today) refuse("A balance can't be for the future.", "date")
        if (time != null && !Dates.isTime(time)) refuse("Use a time like 14:30.", "time")
        if (time != null && date == clock.today && clock.time != null && time > clock.time.take(5)) refuse("That time is later than now.", "time")
        if (kotlin.math.abs(balance) > Money.MAX_MINOR) refuse("That amount is too large.", "balance")
        return Checkpoint(
            id = id,
            accountId = accountId,
            date = date,
            time = time,
            loggedTime = if (time == null) Ledger.loggedTimeFor(date, null, clock) else null,
            balance = balance,
            source = CheckpointSource.MANUAL,
            note = note?.trim()?.ifEmpty { null }?.take(500),
            createdAt = createdAt,
        )
    }

    /** What a balance update did: `records` to save, and how far the new balance is from what was recorded. */
    data class BalanceResult(
        val records: List<Synced>,
        /** New balance − recorded: more money than recorded is positive, less is negative. */
        val difference: Long,
        /** It came before every other known balance, so it only fills in history. */
        val startingPoint: Boolean,
        /** The unrecorded spending or income made for the difference, if asked for. */
        val recorded: Transaction?,
    )

    /**
     * Set an account's balance (`updateBalance`). With `record`, a difference
     * becomes an entry of its own at the same moment — "Unrecorded spending" or
     * "Unrecorded income" in `categoryId` — so no correction is needed.
     */
    fun setBalance(
        data: LedgerData,
        accountId: String,
        balance: Long,
        date: String,
        time: String?,
        clock: Clock,
        note: String? = null,
        record: Boolean = false,
        categoryId: String? = null,
        scope: ExpenseScope? = null,
        now: Long = System.currentTimeMillis(),
    ): BalanceResult {
        val live = data.live()
        val checkpoint = updateBalance(live, accountId, balance, date, time, clock, note, createdAt = now)
        val before = Ledger(live).recordedAt(accountId, date, time, clock)
        val difference = balance - before.balance
        if (!record || before.startingPoint || difference == 0L) return BalanceResult(listOf(checkpoint), difference, before.startingPoint, null)
        if (kotlin.math.abs(difference) > Money.MAX_MINOR) refuse("The difference is too large for one entry. Save it as a balance correction.", "balance")
        val type = if (difference < 0) EntryType.EXPENSE else EntryType.INCOME
        val kind = if (type == EntryType.EXPENSE) CategoryKind.EXPENSE else CategoryKind.INCOME
        val category = live.categories.firstOrNull { it.id == categoryId && it.kind == kind && !it.isArchived } ?: refuse("Choose a category.", "categoryId")
        val entry = Transaction(
            id = Ids.new(),
            type = type,
            amount = kotlin.math.abs(difference),
            date = date,
            time = time,
            loggedTime = checkpoint.loggedTime,
            accountId = accountId,
            categoryId = category.id,
            scope = if (type == EntryType.EXPENSE) scope ?: category.defaultScope ?: ExpenseScope.PERSONAL else null,
            description = if (type == EntryType.EXPENSE) "Unrecorded spending" else "Unrecorded income",
            notes = checkpoint.note,
            createdAt = now,
        )
        return BalanceResult(listOf(entry, checkpoint), difference, false, entry)
    }

    fun deleteCheckpoint(data: LedgerData, id: String): List<Synced> =
        data.live().checkpoints.filter { it.id == id }.map { it.copy(deleted = true) }

    // ---- Categories ----------------------------------------------------------

    fun saveCategory(
        data: LedgerData,
        name: String,
        kind: CategoryKind,
        defaultScope: ExpenseScope?,
        icon: String,
        color: String,
        isArchived: Boolean = false,
        id: String? = null,
        createdAt: Long = System.currentTimeMillis(),
    ): Category {
        val live = data.live()
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) refuse("Give the category a name.", "name")
        if (clean.length > 40) refuse("Keep the name under 40 characters.", "name")
        val existing = id?.let { key -> live.categories.firstOrNull { it.id == key } ?: refuse("That category no longer exists.") }
        if (existing != null && existing.kind != kind) refuse("A category can't change between income and spending.")
        if (live.categories.any { it.id != id && it.kind == kind && it.name.equals(clean, ignoreCase = true) }) refuse("You already have a category called $clean.", "name")
        return Category(
            id = id ?: Ids.new(),
            name = clean,
            kind = kind,
            defaultScope = if (kind == CategoryKind.EXPENSE) defaultScope ?: ExpenseScope.PERSONAL else null,
            icon = icon,
            color = color,
            isArchived = isArchived,
            sortOrder = existing?.sortOrder ?: ((live.categories.filter { it.kind == kind }.maxOfOrNull { it.sortOrder } ?: 0) + 10),
            createdAt = existing?.createdAt ?: createdAt,
        )
    }

    /** Delete a category nothing uses; a used one is archived instead. */
    fun deleteCategory(data: LedgerData, id: String): List<Synced> {
        val live = data.live()
        val category = live.categories.firstOrNull { it.id == id } ?: return emptyList()
        val used = live.transactions.count { it.categoryId == id } + live.recurring.count { it.categoryId == id }
        if (used > 0) refuse("${category.name} is used by $used entr${if (used == 1) "y" else "ies"}. Archive it instead.")
        return listOf(category.copy(deleted = true))
    }

    /** The categories a new ledger starts with (all editable). The same as the website's. */
    fun starterCategories(createdAt: Long): List<Category> {
        val expense = listOf(
            Triple("Family", ExpenseScope.FAMILY, "users" to "terracotta"),
            Triple("Personal", ExpenseScope.PERSONAL, "user" to "violet"),
            Triple("Food", ExpenseScope.PERSONAL, "utensils" to "orange"),
            Triple("Transport", ExpenseScope.PERSONAL, "bus" to "blue"),
            Triple("Housing", ExpenseScope.PERSONAL, "house" to "brown"),
            Triple("Bills", ExpenseScope.PERSONAL, "receipt" to "slate"),
            Triple("Education", ExpenseScope.PERSONAL, "graduation-cap" to "teal"),
            Triple("Medical", ExpenseScope.PERSONAL, "heart-pulse" to "rose"),
            Triple("Shopping", ExpenseScope.PERSONAL, "shopping-bag" to "plum"),
            Triple("Subscriptions", ExpenseScope.PERSONAL, "repeat" to "indigo"),
            Triple("Technology", ExpenseScope.PERSONAL, "laptop" to "cyan"),
            Triple("Entertainment", ExpenseScope.PERSONAL, "clapperboard" to "amber"),
            Triple("Gifts", ExpenseScope.PERSONAL, "gift" to "lime"),
            Triple("Other", ExpenseScope.PERSONAL, "circle-dashed" to "gray"),
        ).mapIndexed { index, (name, scope, look) ->
            // The same id on every phone, so two phones starting fresh don't double the list.
            Category(Ids.stable("category", "EXPENSE", name), name, CategoryKind.EXPENSE, scope, look.first, look.second, sortOrder = (index + 1) * 10, createdAt = createdAt)
        }
        val income = listOf(
            "Salary" to ("briefcase" to "green"),
            "Business" to ("store" to "teal"),
            "Freelance" to ("pen-tool" to "blue"),
            "Investment" to ("trending-up" to "indigo"),
            "Gifts" to ("gift" to "amber"),
            "Other" to ("circle-dashed" to "gray"),
        ).mapIndexed { index, (name, look) ->
            Category(Ids.stable("category", "INCOME", name), name, CategoryKind.INCOME, null, look.first, look.second, sortOrder = (index + 1) * 10, createdAt = createdAt)
        }
        return expense + income
    }

    // ---- Budgets, rates, settings ---------------------------------------------

    /**
     * The monthly budget for a scope from `month` ("YYYY-MM") on, until
     * another one is set. Zero stops it from that month on: kept as a row, so
     * an earlier budget doesn't come back, unless there is none to stop.
     */
    fun setBudget(data: LedgerData, scope: ExpenseScope, month: String, amount: Long): List<Budget> {
        val from = Dates.monthStart(month)
        if (!Dates.isValid(from)) refuse("Choose a month.")
        if (amount < 0) refuse("A budget can't be negative.", "amount")
        if (amount > Money.MAX_MINOR) refuse("That amount is too large.", "amount")
        val live = data.live()
        val id = Budget.idOf(scope, from)
        val earlier = live.budgets.filter { it.scope == scope && it.effectiveFrom < from }.maxByOrNull { it.effectiveFrom }
        if (amount == 0L && (earlier?.amount ?: 0L) == 0L) return live.budgets.filter { it.id == id }.map { it.copy(deleted = true) }
        return listOf(Budget(id, scope, from, amount))
    }

    /** The budget in force for a scope in `month`, if any. */
    fun budgetFor(data: LedgerData, scope: ExpenseScope, month: String): Budget? =
        data.live().budgets.filter { it.scope == scope && it.effectiveFrom <= Dates.monthStart(month) }.maxByOrNull { it.effectiveFrom }

    /** Your own rate for a currency (null: use the latest conversion again). */
    fun setRate(data: LedgerData, currency: String, rate: String?): Rate {
        val base = data.settings.baseCurrency
        if (currency == base) refuse("The main currency doesn't need a rate.", "currency")
        if (rate != null && !Money.isRate(rate)) refuse("Enter a rate above 0, like 122.45.", "rate")
        val id = Rate.idOf(base, currency)
        return Rate(id, base, currency, rate?.let(Money::normalizeRate) ?: "1", deleted = rate == null)
    }

    fun updateSettings(data: LedgerData, change: (Settings) -> Settings): Settings {
        val next = change(data.settings)
        if (!Regex("^[A-Z]{3}$").matches(next.baseCurrency)) refuse("Choose a currency.", "baseCurrency")
        if (next.displayName.length > 60) refuse("Keep your name under 60 characters.", "displayName")
        return next
    }
}
