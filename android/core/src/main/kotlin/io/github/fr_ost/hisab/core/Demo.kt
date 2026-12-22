package io.github.fr_ost.hisab.core

/**
 * An example ledger, ending today: a year of an invented person's money, so
 * someone can see what Hisab looks like in use before typing anything in.
 * The same day always gives the same ledger. Everything in it is made up.
 */
object Demo {
    /** Numbers that look random but are the same every time (a small linear congruential generator). */
    private class Dice(private var seed: Long) {
        fun next(until: Int): Int {
            seed = (seed * 6_364_136_223_846_793_005L + 1_442_695_040_888_963_407L)
            return ((seed ushr 33) % until).toInt()
        }

        /** Whole taka between `low` and `high`, rounded to `step`, in paisa. */
        fun taka(low: Int, high: Int, step: Int = 10): Long = (low + next((high - low) / step + 1) * step) * 100L

        fun <T> pick(items: List<T>): T = items[next(items.size)]
        fun chance(percent: Int) = next(100) < percent
        fun time(from: Int, to: Int): String = Dates.time(from + next(to - from), next(60))
    }

    private const val MONTHS = 12

    /** The example ledger as of `today` ("YYYY-MM-DD"); `now` is the moment in milliseconds. */
    fun ledger(today: String, now: Long): LedgerData {
        val dice = Dice(20_260_101)
        val categories = Edits.starterCategories(now - 400L * DAY)
        fun category(kind: CategoryKind, name: String) = categories.first { it.kind == kind && it.name == name }.id
        fun id(vararg parts: String) = Ids.stable("demo", *parts)

        val firstMonth = Dates.shiftMonth(Dates.monthOf(today), -MONTHS.toLong())
        val opened = Dates.monthStart(firstMonth)
        fun account(key: String, name: String, type: AccountType, currency: String, opening: Long, icon: String, color: String, order: Int) =
            Account(id("account", key), name, type, currency, opening, opened, icon = icon, color = color, sortOrder = order, createdAt = now - 390L * DAY + order)

        val bank = account("bank", "Salary account 4567", AccountType.BANK, "BDT", 84_200_00, "landmark", "blue", 1)
        val cash = account("cash", "Cash", AccountType.CASH, "BDT", 6_450_00, "banknote", "green", 2)
        val wallet = account("wallet", "bKash", AccountType.MOBILE_WALLET, "BDT", 3_120_00, "smartphone", "rose", 3)
        val card = account("card", "Credit card 9876", AccountType.CARD, "BDT", -5_800_00, "credit-card", "indigo", 4)
        val savings = account("savings", "Savings", AccountType.BANK, "BDT", 260_000_00, "piggy-bank", "teal", 5)
        val dollars = account("dollars", "Dollar account", AccountType.OTHER, "USD", 420_00, "wallet", "orange", 6)

        val transactions = mutableListOf<Transaction>()
        var made = 0
        fun add(
            type: EntryType, amount: Long, date: String, account: Account, category: String? = null, scope: ExpenseScope? = null, description: String,
            time: String? = null, to: Account? = null, toAmount: Long? = null, countAsExpense: Boolean = false, rule: String? = null, notes: String? = null,
        ) {
            if (date > today || date < opened) return
            made++
            transactions += Transaction(
                id = if (rule != null) Recurrings.occurrenceId(rule, date) else id("entry", made.toString()),
                type = type, amount = amount, date = date, time = time, accountId = account.id, toAccountId = to?.id, toAmount = toAmount,
                categoryId = category, countAsExpense = countAsExpense, scope = scope, description = description, notes = notes,
                recurringId = rule, occurrenceDate = if (rule != null) date else null,
                createdAt = now - Dates.daysBetween(today, date) * DAY - 1_000_000L + made,
            )
        }

        val food = category(CategoryKind.EXPENSE, "Food")
        val family = category(CategoryKind.EXPENSE, "Family")
        val transport = category(CategoryKind.EXPENSE, "Transport")
        val housing = category(CategoryKind.EXPENSE, "Housing")
        val bills = category(CategoryKind.EXPENSE, "Bills")
        val education = category(CategoryKind.EXPENSE, "Education")
        val medical = category(CategoryKind.EXPENSE, "Medical")
        val shopping = category(CategoryKind.EXPENSE, "Shopping")
        val subscriptions = category(CategoryKind.EXPENSE, "Subscriptions")
        val entertainment = category(CategoryKind.EXPENSE, "Entertainment")
        val gifts = category(CategoryKind.EXPENSE, "Gifts")
        val technology = category(CategoryKind.EXPENSE, "Technology")
        val salary = category(CategoryKind.INCOME, "Salary")
        val freelance = category(CategoryKind.INCOME, "Freelance")
        val giftIn = category(CategoryKind.INCOME, "Gifts")
        val personal = ExpenseScope.PERSONAL
        val home = ExpenseScope.FAMILY

        // What repeats every month: posted by their rules, as Hisab itself would.
        data class Repeat(val key: String, val day: Int, val type: EntryType, val amount: Long, val from: Account, val category: String?, val scope: ExpenseScope?, val description: String, val to: Account? = null)
        val repeats = listOf(
            Repeat("salary", 1, EntryType.INCOME, 92_000_00, bank, salary, null, "Monthly salary"),
            Repeat("rent", 3, EntryType.EXPENSE, 24_000_00, bank, housing, home, "Flat rent"),
            Repeat("savings", 5, EntryType.TRANSFER, 20_000_00, bank, null, null, "Monthly saving", savings),
            Repeat("internet", 7, EntryType.EXPENSE, 1_200_00, wallet, bills, home, "Home internet"),
            Repeat("school", 10, EntryType.EXPENSE, 4_500_00, bank, education, home, "School fees"),
            Repeat("music", 18, EntryType.EXPENSE, 219_00, card, subscriptions, personal, "Music subscription"),
        )
        val recurring = repeats.map { r ->
            val start = "$firstMonth-${r.day.toString().padStart(2, '0')}"
            val index = Recurrings.firstIndexOnOrAfter(start, Frequency.MONTHLY, Dates.addDays(today, 1))
            Recurring(
                id("rule", r.key), r.type, r.amount, r.from.id, r.to?.id, null, r.category, false, r.scope, r.description, null, Frequency.MONTHLY, start,
                occurrenceIndex = index, nextOccurrence = Recurrings.occurrenceDate(start, Frequency.MONTHLY, index), createdAt = now - 380L * DAY,
            )
        }

        for (back in MONTHS downTo 0) {
            val month = Dates.shiftMonth(Dates.monthOf(today), -back.toLong())
            fun day(n: Int): String = minOf("$month-${n.toString().padStart(2, '0')}", Dates.monthEnd(month))
            repeats.forEach { r -> add(r.type, r.amount, day(r.day), r.from, r.category, r.scope, r.description, to = r.to, rule = id("rule", r.key)) }

            add(EntryType.TRANSFER, dice.taka(16_000, 21_000, 1_000), day(2), bank, description = "Cash from the machine", time = dice.time(17, 21), to = cash)
            add(EntryType.TRANSFER, dice.taka(9_000, 12_500, 500), day(4), bank, description = "To bKash", time = dice.time(9, 12), to = wallet)
            add(EntryType.TRANSFER, dice.taka(4_000, 7_000, 500), day(20), bank, description = "To bKash", time = dice.time(9, 12), to = wallet)
            for (week in 0..3) {
                val base = 3 + week * 7
                add(EntryType.EXPENSE, dice.taka(1_900, 3_400, 10), day(base), cash, family, home, dice.pick(listOf("Weekly bazaar", "Rice, oil and vegetables", "Fish and vegetables")), dice.time(8, 11))
                add(EntryType.EXPENSE, dice.taka(480, 1_350, 5), day(base + 2), wallet, food, personal, dice.pick(listOf("Lunch with colleagues", "Dinner delivery", "Biryani", "Tea and snacks")), dice.time(13, 21))
                add(EntryType.EXPENSE, dice.taka(90, 420, 10), day(base + 1), cash, transport, personal, dice.pick(listOf("Rickshaw", "CNG to office", "Bus and metro")), dice.time(8, 20))
                add(EntryType.EXPENSE, dice.taka(120, 520, 10), day(base + 4), wallet, transport, personal, dice.pick(listOf("Ride home", "Ride to Dhanmondi", "Metro card top-up")), dice.time(8, 22))
                if (dice.chance(70)) add(EntryType.EXPENSE, dice.taka(140, 460, 10), day(base + 5), cash, food, personal, dice.pick(listOf("Coffee", "Breakfast", "Fuchka", "Bakery")), dice.time(9, 19))
            }
            add(EntryType.EXPENSE, dice.taka(1_450, 3_100, 1), day(12), wallet, bills, home, "Electricity bill", dice.time(10, 20))
            add(EntryType.EXPENSE, dice.taka(975, 1_080, 5), day(14), wallet, bills, home, "Gas bill", dice.time(10, 20))
            add(EntryType.EXPENSE, dice.taka(300, 700, 50), day(16), wallet, bills, personal, "Mobile recharge", dice.time(10, 22))
            add(EntryType.EXPENSE, dice.taka(3_000, 6_000, 500), day(6), wallet, family, home, "Sent to parents", dice.time(18, 21))
            if (dice.chance(75)) add(EntryType.EXPENSE, dice.taka(1_200, 7_800, 10), day(22), card, shopping, dice.pick(listOf(personal, home)), dice.pick(listOf("Clothes", "Online order", "Shoes", "Kitchen things")), dice.time(12, 22))
            if (dice.chance(55)) add(EntryType.EXPENSE, dice.taka(350, 2_600, 10), day(19), cash, medical, home, dice.pick(listOf("Pharmacy", "Doctor's visit", "Tests")), dice.time(17, 21))
            if (dice.chance(50)) add(EntryType.EXPENSE, dice.taka(700, 2_400, 10), day(26), card, entertainment, personal, dice.pick(listOf("Cinema with friends", "Day out", "Books")), dice.time(15, 22))
            if (dice.chance(25)) add(EntryType.EXPENSE, dice.taka(1_500, 4_500, 100), day(24), wallet, gifts, home, dice.pick(listOf("Wedding gift", "Birthday gift")), dice.time(12, 20))
            if (back == 8) add(EntryType.EXPENSE, 28_500_00, day(15), card, technology, personal, "New phone", "16:40")
            if (back == 5) add(EntryType.INCOME, 15_000_00, day(9), cash, giftIn, null, "Eid gift", "11:20")
            add(EntryType.TRANSFER, dice.taka(5_000, 9_000, 500), day(27), bank, description = "Card bill", time = dice.time(9, 12), to = card)
            if (back % 2 == 0) add(EntryType.INCOME, (180 + dice.next(7) * 40) * 100L, day(11), dollars, freelance, null, "Design work", dice.time(20, 23))
            if (back % 3 == 1) {
                val usd = 300L
                val rate = 12_180L + dice.next(12) * 10
                add(EntryType.TRANSFER, usd * 100, day(13), dollars, description = "Changed to taka", time = dice.time(11, 15), to = bank, toAmount = usd * rate)
            }
        }

        val checkpoints = listOf(
            // The bank's own message a few weeks ago, and counting the cash at home.
            Checkpoint(
                id("update", "cash"), cash.id, Dates.addDays(today, -24), "21:10", balance = 14_350_00, note = "Counted at home", createdAt = now - 24L * DAY,
            ),
        )

        val thisMonth = Dates.monthOf(today)
        val budgets = listOf(
            Triple(personal, firstMonth, 16_000_00L), Triple(home, firstMonth, 48_000_00L),
            Triple(personal, Dates.shiftMonth(thisMonth, -4), 18_000_00L), Triple(home, Dates.shiftMonth(thisMonth, -4), 52_000_00L),
        ).map { (scope, month, amount) -> Budget(Budget.idOf(scope, Dates.monthStart(month)), scope, Dates.monthStart(month), amount) }

        return LedgerData(
            settings = Settings(displayName = "Nadia", incomeCurrency = null),
            accounts = listOf(bank, cash, wallet, card, savings, dollars),
            categories = categories,
            transactions = transactions,
            checkpoints = checkpoints,
            budgets = budgets,
            recurring = recurring,
        )
    }

    private const val DAY = 86_400_000L
}
