package io.github.fr_ost.hisab.ui

import android.content.Context
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.data.WaitingSms
import org.junit.Assert.assertEquals
import org.junit.Test

/** The overview and the budgets drawn in every size and state they must fit: only for a look at them. */
class OverviewLookTest : ScreenTest() {
    private val today = Dates.today()
    private val month = Dates.monthOf(today)
    private val before = Dates.shiftMonth(month, -1)

    private fun overview(name: String, ledger: LedgerData = Demo.ledger(today, System.currentTimeMillis()), size: String = "w392dp-h3400dp", dark: Boolean = false, letters: Float = 1f) {
        start(ledger, size, dark, letters)
        rule.waitUntil(10_000) { shows("Total balance") }
        shoot(name)
    }

    @Test fun light() = overview("overview-light")

    @Test fun dark() = overview("overview-dark", dark = true)

    @Test fun phone() = overview("overview-phone", size = "w392dp-h850dp")

    @Test fun small() = overview("overview-small", size = "w360dp-h4400dp", letters = 1.3f)

    @Test fun huge() = overview("overview-huge", size = "w360dp-h7000dp", letters = 2f)

    @Test fun wide() = overview("overview-wide", size = "w915dp-h2600dp")

    /** Long names, amounts in crores, five currencies, two of them without a rate, below zero. */
    private fun crowded() = SmallLedger(today, name = "Mohammad Abdur Rahman Chowdhury")
        .account("cash", -12_34_56_789, name = "Dutch-Bangla Bank Savings Account 2", type = AccountType.BANK)
        .account("dollars", 12_345, "USD", name = "Dollar account of the shop in Chattogram", type = AccountType.OTHER)
        .account("euros", 1_250, "EUR", name = "Euros")
        .account("riyals", 900, "SAR", name = "Riyals from the last visit")
        .account("ringgit", 640, "MYR", name = "Ringgit")
        .account("old", 5_000, active = false, name = "Closed account")
        .rate("USD", "122.45").rate("SAR", "32.6")
        .earn(1_23_45_678, Dates.monthStart(month)).earn(400, today, "dollars").earn(70, today, "euros")
        .spend(98_76_543, today, "Housing", ExpenseScope.FAMILY).spend(56_78_901, today, "Shopping").spend(20, today, "Food", account = "euros").spend(15, today, "Food", account = "dollars")
        .move(43_21_098, today, "cash", "old", counts = ExpenseScope.PERSONAL)
        .earn(2_000, Dates.monthStart(before)).spend(9_87_65_432, Dates.monthStart(before))
        .budget(ExpenseScope.PERSONAL, 90_00_000).budget(ExpenseScope.FAMILY, 1_20_00_000, Dates.shiftMonth(month, -3))
        .data()

    @Test fun crowdedPhone() = overview("overview-crowded", crowded(), "w392dp-h4000dp")

    /** Only the details of a transaction may end in dots: a tap shows all of it. */
    private fun nothingIsCut(letters: Float, page: String?) {
        start(crowded(), "w360dp-h12000dp", letters = letters, open = page)
        rule.waitUntil(10_000) { shows(if (page == null) "Total balance" else "Both together") }
        assertEquals(emptyList<String>(), cutWords().filterNot { it.startsWith("Today · 12:00 pm · ") })
    }

    @Test fun nothingIsCut() = nothingIsCut(1f, null)
    @Test fun nothingIsCutInLargeLetters() = nothingIsCut(1.3f, null)
    @Test fun nothingIsCutInVeryLargeLetters() = nothingIsCut(1.5f, null)
    @Test fun nothingIsCutInHugeLetters() = nothingIsCut(2f, null)
    @Test fun nothingIsCutInBudgets() = nothingIsCut(1f, "budgets")
    @Test fun nothingIsCutInBudgetsInLargeLetters() = nothingIsCut(1.3f, "budgets")
    @Test fun nothingIsCutInBudgetsInHugeLetters() = nothingIsCut(2f, "budgets")

    @Test fun crowdedHuge() = overview("overview-crowded-huge", crowded(), "w360dp-h9000dp", letters = 2f)

    @Test fun crowdedSmall() = overview("overview-crowded-small", crowded(), "w360dp-h5200dp", letters = 1.3f)

    @Test
    fun crowdedBudgets() {
        start(crowded(), "w360dp-h2600dp", letters = 1.3f, open = "budgets")
        rule.waitUntil(10_000) { shows("Both together") }
        shoot("budgets-crowded-small")
    }

    @Test
    fun accountsOnly() = overview("overview-nothing-yet", SmallLedger(today).account("cash", 5_000, name = "Cash").data(), "w392dp-h1500dp")

    @Test
    fun noAccounts() {
        start(SmallLedger(today).data(), "w392dp-h1000dp")
        shoot("first-steps")
    }

    @Test
    fun noAccountsSmall() {
        start(SmallLedger(today, name = "").data(), "w360dp-h1200dp", dark = true, letters = 1.3f)
        shoot("first-steps-small-dark")
    }

    @Test
    fun otherMonths() {
        start(size = "w392dp-h2600dp")
        rule.waitUntil(10_000) { shows("Total balance") }
        tap("Previous month", exact = false)
        rule.waitUntil(10_000) { shows("Report for ${Words.month(before)}") }
        shoot("overview-last-month")
        repeat(13) { tap("Previous month", exact = false) }
        rule.waitUntil(10_000) { shows("Your first transaction") }
        shoot("overview-before-the-first")
    }

    @Test
    fun definitions() {
        start()
        rule.waitUntil(10_000) { shows("Total balance") }
        reach("How these are calculated")
        tap("How these are calculated")
        shoot("overview-definitions")
    }

    /** Everything that can need attention at once: only the first three are said. */
    private fun troubled(name: String, dark: Boolean = false, letters: Float = 1f, size: String = "w392dp-h1300dp", unreadable: Boolean = true) {
        app.getSharedPreferences("hisab.backup", Context.MODE_PRIVATE).edit().putString("problem", "Hisab may no longer write there. Choose the place again.").apply()
        app.preferences.readsSms.value = true
        val rule1 = Recurring(
            "rent", EntryType.EXPENSE, 12_000_00, "cash", categoryId = SmallLedger(today).category("Housing"), scope = ExpenseScope.FAMILY, description = "Rent",
            frequency = Frequency.MONTHLY, startDate = Dates.addDays(today, -200), nextOccurrence = Dates.addDays(today, -200), createdAt = 1,
        )
        if (unreadable) {
            rule.waitUntil(20_000) { app.repository.data.value != null }
            Store(app).use { it.writableDatabase.execSQL("INSERT INTO records VALUES ('transaction', 'broken', 1, '{broken')") }
            app.repository.open()
            rule.waitUntil(20_000) { app.repository.unreadable.value == 1 }
        }
        app.repository.bringBack(listOf(WaitingSms("a", "One", "bKash", 2), WaitingSms("b", "Two", "bKash", 1)))
        val ledger = SmallLedger(today).account("cash", 50_000, name = "Cash").spend(500, today).data()
        start(ledger.copy(recurring = if (unreadable) listOf(rule1) else emptyList()), size, dark, letters)
        rule.waitUntil(10_000) { shows("Total balance") }
        app.repository.newDay()
        shoot(name)
    }

    @Test fun trouble() = troubled("overview-attention")

    @Test fun troubleSmall() = troubled("overview-attention-small", dark = true, letters = 1.3f, size = "w360dp-h1700dp")

    @Test fun lesserTrouble() = troubled("overview-attention-lesser", unreadable = false)

    @Test
    fun budgets() {
        start(size = "w392dp-h1700dp", open = "budgets")
        rule.waitUntil(10_000) { shows("Both together") }
        shoot("budgets-light")
        tap("Edit")
        shoot("budget-sheet-family")
    }

    @Test
    fun budgetsDark() {
        start(size = "w392dp-h1700dp", dark = true, open = "budgets")
        rule.waitUntil(10_000) { shows("Both together") }
        shoot("budgets-dark")
        repeat(2) { tap("Next month", exact = false) }
        rule.waitUntil(10_000) { !shows("Food") }
        shoot("budgets-planned")
    }

    @Test
    fun noBudgets() {
        start(SmallLedger(today).account("cash", 50_000, name = "Cash").spend(500, today).data(), "w392dp-h1000dp", open = "budgets")
        rule.waitUntil(10_000) { shows("Personal") }
        shoot("budgets-none")
        tap("Set a budget")
        shoot("budget-sheet-new")
    }

    @Test
    fun budgetSheetSideways() {
        start(size = "w640dp-h360dp", open = "budgets")
        rule.waitUntil(10_000) { shows("Both together") }
        reach("Edit", exact = true)
        tap("Edit")
        shoot("budget-sheet-sideways")
    }

    @Test
    fun budgetSheetSmall() {
        start(crowded(), "w360dp-h640dp", dark = true, letters = 1.3f, open = "budgets")
        rule.waitUntil(10_000) { shows("Both together") }
        reach("Edit", exact = true)
        tap("Edit")
        shoot("budget-sheet-small-dark")
        tap("Stop this budget")
        shoot("budget-stop-small-dark")
    }
}
