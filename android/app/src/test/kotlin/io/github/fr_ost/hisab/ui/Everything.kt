package io.github.fr_ost.hisab.ui

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.RecurringInput
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction

/** Something of everything a ledger can hold, with names as long as people write them and amounts in crores. */
internal fun everything(today: String): LedgerData {
    fun day(ahead: Long) = Dates.addDays(today, ahead)
    val starters = Edits.starterCategories(1)
    fun category(name: String, kind: CategoryKind = CategoryKind.EXPENSE) = starters.first { it.name == name && it.kind == kind }.id
    val long = day(-800)
    val accounts = listOf(
        Account("bank", "Dutch-Bangla Bank Savings Account 2 (joint with Mother)", AccountType.BANK, "BDT", 12_34_56_789_50, long, sortOrder = 10, createdAt = 1),
        Account("card", "City Bank American Express Platinum Credit Card", AccountType.CARD, "BDT", -12_34_56_789_50, long, sortOrder = 20, createdAt = 2),
        Account("cash", "Cash", AccountType.CASH, "BDT", 1_000_00, long, sortOrder = 30, createdAt = 3),
        Account("bkash", "bKash", AccountType.MOBILE_WALLET, "BDT", 5_000_00, long, sortOrder = 40, createdAt = 4),
        Account("dollars", "Freelance earnings in dollars (Payoneer)", AccountType.OTHER, "USD", 12_345_67, long, sortOrder = 50, createdAt = 5),
        Account("euros", "Euros from the last trip", AccountType.CASH, "EUR", 1_300_00, long, sortOrder = 60, createdAt = 6),
        Account("closed", "Old savings account that was closed last year", AccountType.BANK, "BDT", 0, long, isActive = false, sortOrder = 70, createdAt = 7),
    )
    val categories = starters + listOf(
        Category("kitchen", "Kitchen things and other household goods", CategoryKind.EXPENSE, ExpenseScope.FAMILY, icon = "utensils", color = "amber", sortOrder = 5, createdAt = 2),
        Category("old", "Things we no longer buy", CategoryKind.EXPENSE, ExpenseScope.PERSONAL, icon = "gift", color = "teal", isArchived = true, sortOrder = 900, createdAt = 3),
    )
    var made = 0
    fun entry(
        type: EntryType, amount: Long, date: String, account: String, category: String?, words: String, scope: ExpenseScope? = if (type == EntryType.EXPENSE) ExpenseScope.PERSONAL else null,
        to: String? = null, toAmount: Long? = null, counted: Boolean = false, affects: Boolean = true, sms: Boolean = false, time: String? = "13:05",
    ): Transaction {
        made++
        return Transaction(
            "entry$made", type, amount, date, time, accountId = account, toAccountId = to, toAmount = toAmount, categoryId = category, countAsExpense = counted, scope = if (counted) ExpenseScope.FAMILY else scope,
            description = words, affectsBalance = affects, smsKey = if (sms) "sms:message$made:0" else null, notes = if (sms) "Payment Tk 1,250.50 to KFC Dhanmondi successful. Balance Tk 3,020.40. TrxID ABC123XYZ" else null, createdAt = 100L + made,
        )
    }
    val transactions = listOf(
        entry(EntryType.EXPENSE, 1_250_50, today, "cash", "kitchen", "Kitchen things from New Market", ExpenseScope.FAMILY),
        entry(EntryType.EXPENSE, 350_00, today, "bkash", category("Transport"), "Ride to Dhanmondi", sms = true),
        entry(EntryType.EXPENSE, 800_00, day(-1), "cash", category("Food"), "Paid by a friend", affects = false),
        entry(EntryType.TRANSFER, 12_34_56_789_50, day(-1), "bank", category("Bills"), "Card bill", to = "card", counted = true),
        entry(EntryType.TRANSFER, 500_00, day(-2), "dollars", null, "", to = "bank", toAmount = 61_225_00, time = null),
        entry(EntryType.INCOME, 12_34_56_789_50, day(-3), "bank", category("Salary", CategoryKind.INCOME), "Salary with the bonus of the whole year"),
        entry(EntryType.EXPENSE, 45_00, day(-4), "euros", category("Food"), "Lunch at the airport"),
        entry(EntryType.EXPENSE, 2_00_000_00, day(3), "bank", category("Education"), "School fees", ExpenseScope.FAMILY),
        entry(EntryType.EXPENSE, 64_000_00, day(-33), "bank", category("Housing"), "Rent", ExpenseScope.FAMILY),
        entry(EntryType.EXPENSE, 9_999_99, day(-40), "card", "kitchen", "Pressure cooker", ExpenseScope.FAMILY),
        entry(EntryType.INCOME, 95_000_00, day(-34), "bank", category("Salary", CategoryKind.INCOME), "Salary"),
    )
    val checkpoints = listOf(
        Checkpoint("update1", "bank", day(-10), "14:05", balance = 12_34_56_789_50, note = "Checked in the bank's app", createdAt = 50),
        Checkpoint("update2", "bank", day(-5), "09:10", balance = 11_99_99_999_99, source = CheckpointSource.SMS, smsKey = "sms:balance:b", messageDate = day(-5), messageTime = "09:10", createdAt = 60),
        Checkpoint("update3", "cash", day(-6), "20:00", balance = 3_000_00, createdAt = 61),
    )
    val month = Dates.monthStart(Dates.monthOf(today))
    val budgets = listOf(
        Budget(Budget.idOf(ExpenseScope.PERSONAL, month), ExpenseScope.PERSONAL, month, 1_000_00),
        Budget(Budget.idOf(ExpenseScope.FAMILY, month), ExpenseScope.FAMILY, month, 12_34_56_789_50),
    )
    var data = LedgerData(Settings(displayName = "Mohammad Abdur Rahman Chowdhury"), accounts, categories, transactions, checkpoints, budgets, listOf(Rate(Rate.idOf("BDT", "USD"), "BDT", "USD", "122.45")))
    fun repeats(input: RecurringInput, past: Boolean = false) {
        data = data.withRecords(Recurrings.create(data, input, today, backfill = past, id = "rule${data.recurring.size}", createdAt = data.recurring.size + 1L))
    }
    repeats(RecurringInput(EntryType.EXPENSE, 12_34_56_789_50, "bank", categoryId = category("Housing"), scope = ExpenseScope.FAMILY, description = "Rent for the flat in Dhanmondi, with the service charge", frequency = Frequency.MONTHLY, startDate = day(-65)), past = true)
    repeats(RecurringInput(EntryType.TRANSFER, 1_00_000_00, "bank", toAccountId = "bkash", frequency = Frequency.WEEKLY, startDate = day(2)))
    repeats(RecurringInput(EntryType.EXPENSE, 5_00, "euros", categoryId = category("Bills"), scope = ExpenseScope.PERSONAL, description = "Hosting", frequency = Frequency.YEARLY, startDate = day(12)))
    repeats(RecurringInput(EntryType.EXPENSE, 1_150_00, "bkash", categoryId = category("Bills"), scope = ExpenseScope.FAMILY, description = "Internet", frequency = Frequency.MONTHLY, startDate = day(20), isActive = false))
    repeats(RecurringInput(EntryType.EXPENSE, 300_00, "cash", categoryId = category("Bills"), scope = ExpenseScope.PERSONAL, description = "Newspaper", frequency = Frequency.WEEKLY, startDate = day(-30), endDate = day(-10)), past = true)
    return data
}

/** Every page, with a word that is there once it has worked out what it shows. */
internal fun everyPage(today: String): List<Pair<Screen, String>> = listOf(
    Screen.Overview to "Across 6 accounts",
    Screen.Activity() to "17 transactions",
    Screen.Accounts to "Across 6 accounts",
    Screen.More to "Import SMS",
    Screen.Account("bank") to "Current balance",
    Screen.Account("cash") to "Current balance",
    Screen.Budgets() to "Both together",
    Screen.Recurring to "Next 30 days",
    Screen.Reports() to "Spending",
    Screen.Reports(today.take(4)) to "Spending",
    Screen.Categories to "Kitchen things",
    Screen.Rates to "Exchange rates",
    Screen.Sms to "Works with bKash",
    Screen.Settings to "Preferences",
    Screen.Lock to "App lock",
    Screen.Backup to "Backup and restore",
    Screen.Privacy to "What you record",
    Screen.Licences to "Lucide",
)

/** The pages that look different before anything is recorded. */
internal fun everyPageWithNothing(): List<Pair<Screen, String>> = listOf(
    Screen.Overview to "Welcome to Hisab",
    Screen.Activity() to "No transactions yet",
    Screen.Accounts to "Add your first account",
    Screen.Budgets() to "Set a budget",
    Screen.Recurring to "Nothing recurring yet",
    Screen.Reports() to "Nothing recorded in",
    Screen.Rates to "All your accounts are in BDT",
    Screen.Sms to "Works with bKash",
    Screen.Backup to "Backup and restore",
)

/** Every form, with a word that is in it. */
internal fun everySheet(ledger: LedgerData, today: String): List<Pair<Sheet, String>> = listOf(
    Sheet.NewEntry(EntryType.EXPENSE) to "New transaction",
    Sheet.NewEntry(EntryType.TRANSFER) to "Add transfer",
    Sheet.EditEntry(ledger.transactions.first { it.recurringId != null }.id) to "From a recurring transaction",
    Sheet.EditEntry("entry2") to "Added from an SMS",
    Sheet.NewAccount() to "New account",
    Sheet.EditAccount("bank") to "Edit account",
    Sheet.UpdateBalance("bank") to "What it holds",
    Sheet.NewCategory() to "New expense category",
    Sheet.EditCategory("kitchen") to "Edit category",
    Sheet.EditBudget(ExpenseScope.FAMILY, Dates.monthOf(today)) to "Monthly budget",
    Sheet.EditBudget(ExpenseScope.PERSONAL, Dates.monthOf(today)) to "Monthly budget",
    Sheet.NewRecurring() to "New recurring transaction",
    Sheet.EditRecurring("rule0") to "Edit recurring transaction",
    Sheet.EditRate("USD") to "1 USD is worth",
    Sheet.EditRate("EUR") to "1 EUR is worth",
)
