package io.github.fr_ost.hisab.core

import kotlinx.serialization.Serializable

/**
 * The entry form as it is being filled in, and what it does by itself: the
 * website's rules (src/components/transactions/transaction-draft.ts and
 * transaction-form.tsx). Amounts are text, as typed. It can be written out
 * and read back, so a half-filled form survives the phone being turned or
 * Android taking the app's memory back.
 */
@Serializable
data class EntryDraft(
    val type: EntryType = EntryType.EXPENSE,
    val amount: String = "",
    val accountId: String? = null,
    /** Picked by hand (or an entry being changed): switching the type keeps it. */
    val accountChosen: Boolean = false,
    val toAccountId: String? = null,
    val toAmount: String = "",
    /** Kept apart, so switching the type back brings the choice back. */
    val expenseCategoryId: String? = null,
    val incomeCategoryId: String? = null,
    val scope: ExpenseScope = ExpenseScope.PERSONAL,
    val countAsExpense: Boolean = false,
    val date: String,
    val time: String? = null,
    val description: String = "",
    val notes: String = "",
    val affectsBalance: Boolean = true,
    /** The fields chosen by hand, by the names their problems have: an earlier entry that fills in the rest leaves them alone. */
    val picked: Set<String> = emptySet(),
) {
    /** It counts as spending: a category and Personal or Family are asked for. */
    val spending: Boolean get() = type == EntryType.EXPENSE || (type == EntryType.TRANSFER && countAsExpense)

    val categoryKind: CategoryKind get() = if (type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE

    /** The category that counts for the type as it is now. */
    val categoryId: String? get() = when {
        type == EntryType.INCOME -> incomeCategoryId
        spending -> expenseCategoryId
        else -> null
    }

    /** The type changed: its usual account, and for a transfer a destination. */
    fun withType(type: EntryType, start: StartAccounts): EntryDraft {
        val from = if (accountChosen || type == EntryType.TRANSFER) accountId ?: start.idFor(type) else start.idFor(type) ?: accountId
        val to = if (type == EntryType.TRANSFER && (toAccountId == null || toAccountId == from)) start.otherThan(from) else toAccountId
        return copy(type = type, accountId = from, toAccountId = to)
    }

    /** Money comes from this account; choosing the one it goes to swaps the two. */
    fun withAccount(id: String): EntryDraft = copy(
        accountId = id,
        accountChosen = true,
        toAccountId = if (type == EntryType.TRANSFER && id == toAccountId) accountId else toAccountId,
        picked = picked + "accountId",
    )

    /** Money goes to this account; choosing the one it comes from swaps the two, and only that says where it comes from. */
    fun withToAccount(id: String): EntryDraft = copy(
        toAccountId = id,
        accountId = if (id == accountId) toAccountId else accountId,
        accountChosen = accountChosen || id == accountId,
        picked = picked + "toAccountId",
    )

    fun swapped(): EntryDraft = copy(accountId = toAccountId, toAccountId = accountId, accountChosen = true, picked = picked + "accountId" + "toAccountId")

    /** Its category; a spending category also says who it is usually for. */
    fun withCategory(category: Category): EntryDraft =
        if (category.kind == CategoryKind.INCOME) copy(incomeCategoryId = category.id, picked = picked + "categoryId")
        else copy(expenseCategoryId = category.id, scope = category.defaultScope ?: scope, picked = picked + "categoryId")

    fun withScope(scope: ExpenseScope): EntryDraft = copy(scope = scope, picked = picked + "scope")

    /**
     * Recorded before: the same kind, category, accounts and who it was for,
     * as far as they weren't chosen by hand. What was put away since isn't
     * chosen again, and a transfer never gets one account for both sides.
     */
    fun like(earlier: Transaction, live: LedgerData): EntryDraft {
        fun active(id: String?) = live.accounts.any { it.id == id && it.isActive }
        fun usable(id: String?) = live.categories.any { it.id == id && !it.isArchived }
        val income = earlier.type == EntryType.INCOME
        val transfer = earlier.type == EntryType.TRANSFER
        val to = if (!transfer || "toAccountId" in picked) toAccountId else earlier.toAccountId.takeIf(::active)
        // The account picked by hand may be the one that transfer went to: then it comes from the other one.
        val itsOwn = earlier.accountId.takeIf { active(it) && ("accountId" !in picked || (transfer && accountId == to)) }
        val from = listOfNotNull(itsOwn, accountId).firstOrNull { !transfer || it != to }
        val chosen = (if (income) incomeCategoryId else expenseCategoryId).takeIf { "categoryId" in picked }
        val category = chosen ?: earlier.categoryId?.takeIf(::usable)
        return copy(
            type = earlier.type,
            accountId = from,
            accountChosen = accountChosen || from == earlier.accountId,
            toAccountId = to ?: toAccountId.takeIf { it != from },
            expenseCategoryId = if (income) expenseCategoryId else category ?: expenseCategoryId,
            incomeCategoryId = if (income) category ?: incomeCategoryId else incomeCategoryId,
            // Another category than then brought its own.
            scope = earlier.scope.takeIf { "scope" !in picked && (chosen == null || chosen == earlier.categoryId) } ?: scope,
            countAsExpense = earlier.countAsExpense,
            description = earlier.description,
        )
    }

    /** The two accounts use different currencies: the amount received is asked for. */
    fun needsToAmount(live: LedgerData): Boolean {
        if (type != EntryType.TRANSFER) return false
        val from = live.accounts.firstOrNull { it.id == accountId }?.currency
        val to = live.accounts.firstOrNull { it.id == toAccountId }?.currency
        return from != null && to != null && from != to
    }

    fun toInput(live: LedgerData): EntryInput = EntryInput(
        type = type,
        amount = Money.parseInput(amount) ?: 0,
        date = date,
        time = time,
        accountId = accountId.orEmpty(),
        toAccountId = if (type == EntryType.TRANSFER) toAccountId else null,
        toAmount = if (needsToAmount(live)) Money.parseInput(toAmount) else null,
        categoryId = categoryId,
        scope = if (spending) scope else null,
        countAsExpense = type == EntryType.TRANSFER && countAsExpense,
        description = description,
        notes = notes.ifBlank { null },
        affectsBalance = affectsBalance,
    )

    /** What is wrong with it, by field ("" for the form as a whole): all of it at once. */
    fun problems(data: LedgerData, clock: Clock, existing: Transaction? = null): Map<String, String> {
        val found = LinkedHashMap<String, String>()
        for (error in Edits.problems(data, toInput(data.live()), clock, existing)) {
            val field = error.field.orEmpty()
            if (field !in found) found[field] = error.message.orEmpty()
        }
        if (amount.isBlank() && "amount" in found) found["amount"] = "Enter an amount."
        return found
    }

    companion object {
        /** An empty form of a type, on the account it usually starts on. */
        fun start(start: StartAccounts, today: String, type: EntryType = EntryType.EXPENSE, accountId: String? = null): EntryDraft {
            val from = accountId ?: start.idFor(type)
            return EntryDraft(
                type = type,
                accountId = from,
                accountChosen = accountId != null,
                toAccountId = if (type == EntryType.TRANSFER) start.otherThan(from) else null,
                date = today,
                picked = if (accountId != null) setOf("accountId") else emptySet(),
            )
        }

        /** An entry opened to change it. */
        fun of(t: Transaction): EntryDraft = EntryDraft(
            type = if (t.type == EntryType.ADJUSTMENT) EntryType.EXPENSE else t.type,
            amount = Money.editable(t.amount),
            accountId = t.accountId,
            accountChosen = true,
            toAccountId = t.toAccountId,
            toAmount = t.toAmount?.let(Money::editable) ?: "",
            expenseCategoryId = if (t.type == EntryType.INCOME) null else t.categoryId,
            incomeCategoryId = if (t.type == EntryType.INCOME) t.categoryId else null,
            scope = t.scope ?: ExpenseScope.PERSONAL,
            countAsExpense = t.countAsExpense,
            date = t.date,
            time = t.time,
            description = t.description,
            notes = t.notes.orEmpty(),
            affectsBalance = t.affectsBalance,
            picked = setOf("accountId", "toAccountId", "categoryId", "scope"),
        )

        /** "Add again": the same entry, today. An SMS's text belongs to the first one only. */
        fun again(t: Transaction, today: String): EntryDraft = of(t).copy(date = today, time = null, notes = if (t.smsKey != null) "" else t.notes.orEmpty(), affectsBalance = true)
    }
}

/**
 * The account a new entry starts on: the one last used for its type if it is
 * in the currency that type usually comes in (income in dollars, spending in
 * taka…), else the first account in that currency — cash first — else the
 * last used, a cash account, or the first.
 */
class StartAccounts(data: LedgerData, private val lastUsed: (EntryType) -> String?) {
    private val live = data.live()
    private val active = live.accounts.filter { it.isActive }.sortedWith(ACCOUNT_ORDER)

    private fun usualCurrency(type: EntryType): String? = when (type) {
        EntryType.INCOME -> live.settings.incomeCurrency ?: live.settings.baseCurrency
        EntryType.EXPENSE -> live.settings.expenseCurrency ?: live.settings.baseCurrency
        else -> null
    }

    fun idFor(type: EntryType): String? {
        val last = lastUsed(type)?.let { id -> active.firstOrNull { it.id == id } }
        val fallback = last ?: active.firstOrNull { it.type == AccountType.CASH } ?: active.firstOrNull()
        val currency = usualCurrency(type) ?: return fallback?.id
        if (last?.currency == currency) return last.id
        val inCurrency = active.filter { it.currency == currency }
        return (inCurrency.firstOrNull { it.type == AccountType.CASH } ?: inCurrency.firstOrNull() ?: fallback)?.id
    }

    fun otherThan(id: String?): String? = active.firstOrNull { it.id != id }?.id
}

/** Accounts as they are listed: active ones first, in the person's own order. */
val ACCOUNT_ORDER: Comparator<Account> = compareByDescending<Account> { it.isActive }.thenBy { it.sortOrder }.thenBy { it.createdAt }.thenBy { it.id }

/** Categories as they are listed. */
val CATEGORY_ORDER: Comparator<Category> = compareBy<Category> { it.sortOrder }.thenBy { it.name.lowercase() }

/** The colour an account gets when none was chosen (the website's). */
fun defaultColor(type: AccountType): String = when (type) {
    AccountType.CASH -> "green"
    AccountType.BANK -> "blue"
    AccountType.MOBILE_WALLET -> "rose"
    AccountType.CARD -> "indigo"
    AccountType.EXCHANGE -> "amber"
    AccountType.OTHER -> "slate"
}
