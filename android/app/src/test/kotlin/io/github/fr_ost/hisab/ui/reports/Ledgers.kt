package io.github.fr_ost.hisab.ui.reports

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction
import kotlin.random.Random

/** Ledgers made up for the report tests, as of any day. */
internal class LedgerMaker(val today: String) {
    val accounts = mutableListOf<Account>()
    val categories = mutableListOf<Category>()
    val transactions = mutableListOf<Transaction>()
    val checkpoints = mutableListOf<Checkpoint>()
    val rates = mutableListOf<Rate>()
    private var made = 0L

    fun account(name: String, opening: Long, currency: String = "BDT", opened: String = "2020-01-01", color: String = "blue", isActive: Boolean = true): String =
        "account-${accounts.size}".also { accounts += Account(it, name, AccountType.BANK, currency, opening, opened, isActive = isActive, color = color, sortOrder = accounts.size, createdAt = 1) }

    fun category(name: String, kind: CategoryKind = CategoryKind.EXPENSE, color: String = "orange", icon: String = "utensils"): String =
        "category-${categories.size}".also { categories += Category(it, name, kind, icon = icon, color = color, sortOrder = categories.size, createdAt = 1) }

    fun add(
        type: EntryType, amount: Long, date: String, account: String, category: String? = null, scope: ExpenseScope? = if (type == EntryType.EXPENSE) ExpenseScope.PERSONAL else null,
        description: String = "", to: String? = null, toAmount: Long? = null, counted: Boolean = false, affectsBalance: Boolean = true, time: String? = null,
    ): String {
        made++
        val id = "entry-$made"
        transactions += Transaction(
            id, type, amount, date, time = time, accountId = account, toAccountId = to, toAmount = toAmount, categoryId = category, countAsExpense = counted,
            scope = if (counted) ExpenseScope.PERSONAL else scope, description = description, affectsBalance = affectsBalance, createdAt = 1_000L + made,
        )
        return id
    }

    fun update(account: String, balance: Long, date: String) {
        checkpoints += Checkpoint("update-${checkpoints.size}", account, date, "20:00", balance = balance, createdAt = 1_000L + made)
    }

    fun rate(currency: String, rate: String) {
        rates += Rate(Rate.idOf("BDT", currency), "BDT", currency, rate)
    }

    fun ledger(settings: Settings = Settings(displayName = "Nadia")): LedgerData = LedgerData(settings, accounts, categories, transactions, checkpoints, rates = rates)
}

private val COLORS = listOf("orange", "blue", "green", "rose", "indigo", "teal", "slate", "amber", "purple", "pink", "terracotta", "violet")

/** As much as a report has to hold: 40 categories, 12 accounts, names that don't fit and amounts in crores, in three currencies. */
internal fun crowdedLedger(today: String): LedgerData = LedgerMaker(today).run {
    val month = Dates.monthOf(today)
    fun day(n: Int, back: Long = 0) = "${Dates.shiftMonth(month, -back)}-${n.toString().padStart(2, '0')}"
    val names = listOf(
        "Dutch-Bangla Bank Savings Account 2", "ব্র্যাক ব্যাংক সঞ্চয়ী হিসাব", "City Bank American Express Platinum Credit Card", "bKash", "Nagad", "Cash at home and in the office drawer",
        "Islami Bank Mudaraba Monthly Savings Scheme", "Standard Chartered", "Rocket", "Old account",
    )
    val taka = names.mapIndexed { i, name -> account(name, (i + 1) * 1_23_45_678_50L, color = COLORS[i], isActive = i != 9) }
    val dollars = account("Freelance earnings in dollars (Payoneer)", 12_345_67, "USD", color = "orange")
    val euros = account("Euro account", 500_00, "EUR", color = "teal")
    rate("USD", "122.45")
    val income = listOf("Salary", "Freelance design work for clients abroad", "ভাড়া", "Gifts").mapIndexed { i, name -> category(name, CategoryKind.INCOME, COLORS[i], "briefcase") }
    val spending = (1..40).map { i ->
        category(if (i == 1) "Food and everything else for the kitchen every week" else if (i == 2) "বাজার ও মুদি" else "Category $i", color = COLORS[i % COLORS.size])
    }
    for (back in 0L..14L) {
        add(EntryType.INCOME, 12_34_56_789_50, day(1, back), taka[0], income[0], description = "Salary")
        add(EntryType.INCOME, 2_500_00, day(1, back), dollars, income[1], description = "Invoice 42")
        add(EntryType.INCOME, 45_000_00 + back * 1000_00, day(1, back), taka[1], income[2])
        add(EntryType.INCOME, 50_00, day(1, back), euros, income[0])
        spending.forEachIndexed { i, id ->
            val amount = if (i == 0) 1_23_45_678_90 else (40 - i) * 1_234_56L
            add(EntryType.EXPENSE, amount, day(1 + i % 28, back).coerceAtMost(if (back == 0L) today else "9999"), taka[i % 9], id, if (i % 3 == 0) ExpenseScope.FAMILY else ExpenseScope.PERSONAL, "Something with a rather long description, number $i")
        }
        add(EntryType.TRANSFER, 5_00_000_00, day(1, back), taka[0], to = taka[2], counted = true, category = spending[3], description = "Card bill")
        add(EntryType.TRANSFER, 1_00_000_00, day(1, back), taka[0], to = taka[3])
        add(EntryType.TRANSFER, 100_00, day(1, back), dollars, to = taka[3], toAmount = 12_100_00)
        add(EntryType.EXPENSE, 750_00, day(1, back), taka[4], spending[4], affectsBalance = false)
    }
    update(taka[5], 7_00_00_000_25, day(1))
    ledger()
}

/** Twenty thousand transactions over three years: more than most people ever record. */
internal fun longLedger(today: String, count: Int = 20_000): LedgerData = LedgerMaker(today).run {
    val random = Random(7)
    val held = (0 until 8).map { account("Account $it", 1_00_000_00, if (it == 7) "USD" else "BDT") }
    rate("USD", "122.45")
    val spending = (0 until 20).map { category("Category $it", color = COLORS[it % COLORS.size]) }
    val income = (0 until 4).map { category("Source $it", CategoryKind.INCOME) }
    repeat(count) { i ->
        val date = Dates.addDays(today, -random.nextLong(0, 3 * 365))
        val amount = random.nextLong(10_00, 20_000_00)
        when (i % 10) {
            0 -> add(EntryType.INCOME, amount, date, held.random(random), income.random(random))
            1 -> add(EntryType.TRANSFER, amount, date, held[random.nextInt(0, 3)], to = held[random.nextInt(3, 7)])
            else -> add(EntryType.EXPENSE, amount, date, held.random(random), spending.random(random), if (i % 3 == 0) ExpenseScope.FAMILY else ExpenseScope.PERSONAL, "Something bought")
        }
    }
    for (back in 1L..30L) update(held[(back % 6).toInt()], 50_000_00, Dates.addDays(today, -back * 30))
    ledger()
}
