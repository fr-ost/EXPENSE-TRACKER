package io.github.fr_ost.hisab.data

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Checkpoint
import io.github.fr_ost.hisab.core.CheckpointSource
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.sms.SmsImport

/**
 * Many years of somebody's money: `entries` transactions over five accounts,
 * two in five of them made from an SMS with its text and balance, as they are
 * after a long time of use.
 */
fun bigLedger(entries: Int = 20_000, today: String = Dates.today(), now: Long = System.currentTimeMillis()): LedgerData {
    val perDay = 12
    val days = entries / perDay + 1
    val opened = Dates.addDays(today, -days.toLong())
    val categories = Edits.starterCategories(now - days * 86_400_000L)
    val spending = categories.filter { it.kind == CategoryKind.EXPENSE }
    val income = categories.first { it.kind == CategoryKind.INCOME }
    val accounts = listOf("City Bank 4567" to AccountType.BANK, "bKash" to AccountType.MOBILE_WALLET, "Cash" to AccountType.CASH, "Nagad" to AccountType.MOBILE_WALLET, "Card 9876" to AccountType.CARD)
        .mapIndexed { index, (name, type) -> Account("account-$index", name, type, "BDT", 50_000_00L, opened, sortOrder = index, createdAt = now - days * 86_400_000L) }
    val transactions = ArrayList<Transaction>(entries)
    val checkpoints = ArrayList<Checkpoint>()
    var date = opened
    for (index in 0 until entries) {
        if (index % perDay == 0) date = Dates.addDays(date, 1)
        val fromSms = index % 5 < 2
        val account = accounts[if (fromSms) index % 2 else 2 + index % 3]
        val type = when (index % 20) {
            0 -> EntryType.INCOME
            1 -> EntryType.TRANSFER
            else -> EntryType.EXPENSE
        }
        val amount = 100_00L + index % 997 * 100
        val time = Dates.time(7 + index % 15, index % 60)
        val text = "Payment Tk $amount to Shop number $index successful. Balance Tk 12,345.00. TrxID ${"BK%08X".format(java.util.Locale.ROOT, index)} at $date $time"
        val createdAt = now - (entries - index) * 60_000L
        transactions += Transaction(
            id = "entry-$index",
            type = type,
            amount = if (type == EntryType.INCOME) amount * 20 else amount,
            date = date,
            time = time,
            accountId = account.id,
            toAccountId = if (type == EntryType.TRANSFER) accounts[2 + (index + 1) % 3].takeIf { it.id != account.id }?.id ?: accounts[0].id else null,
            categoryId = when (type) {
                EntryType.INCOME -> income.id
                EntryType.EXPENSE -> spending[index % spending.size].id
                else -> null
            },
            scope = if (type == EntryType.EXPENSE) if (index % 3 == 0) ExpenseScope.FAMILY else ExpenseScope.PERSONAL else null,
            description = "Shop number ${index % 400}",
            notes = if (fromSms) text else null,
            smsKey = if (fromSms) SmsImport.key(text, "0") else null,
            createdAt = createdAt,
        )
        if (index % 5 == 0) {
            checkpoints += Checkpoint("balance-$index", account.id, date, time = time, balance = 12_345_00L, source = CheckpointSource.SMS, messageDate = date, messageTime = time, smsKey = if (fromSms) SmsImport.key(text, "b") else null, createdAt = createdAt)
        }
    }
    return LedgerData(
        settings = Settings(displayName = "Rafi", baseCurrency = "BDT", updatedAt = 1),
        accounts = accounts,
        categories = categories,
        transactions = transactions,
        checkpoints = checkpoints,
        budgets = listOf(Budget(Budget.idOf(ExpenseScope.PERSONAL, Dates.monthStart(Dates.monthOf(opened))), ExpenseScope.PERSONAL, Dates.monthStart(Dates.monthOf(opened)), 50_000_00L)),
    )
}
