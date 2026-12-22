package io.github.fr_ost.hisab.ui.activity

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntrySort
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.data.Book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the list shows for a filter, against a small ledger added up by hand. */
class ListingTest {
    private val today = "2027-03-10"
    private var made = 0L

    private fun entry(id: String, type: EntryType, taka: Long, date: String, account: String = "cash", category: String? = null, scope: ExpenseScope? = null, to: String? = null, counted: Boolean = false, sms: String? = null, words: String = "") =
        Transaction(id, type, taka * 100, date, accountId = account, toAccountId = to, categoryId = category, countAsExpense = counted, scope = scope, description = words, smsKey = sms, createdAt = ++made)

    private val ledger = LedgerData(
        accounts = listOf(
            Account("cash", "Cash", AccountType.CASH, "BDT", 0, "2027-01-01", createdAt = 1),
            Account("bank", "City Bank", AccountType.BANK, "BDT", 0, "2027-01-01", createdAt = 2),
            Account("dollars", "Dollars", AccountType.OTHER, "USD", 0, "2027-01-01", createdAt = 3),
        ),
        categories = listOf(
            Category("food", "Food", CategoryKind.EXPENSE, icon = "utensils", color = "orange", createdAt = 1),
            Category("salary", "Salary", CategoryKind.INCOME, icon = "briefcase", color = "green", createdAt = 1),
        ),
        transactions = listOf(
            entry("next", EntryType.EXPENSE, 90, "2027-03-12", category = "food", scope = ExpenseScope.PERSONAL),
            entry("later", EntryType.EXPENSE, 60, "2027-04-01", category = "food", scope = ExpenseScope.PERSONAL),
            entry("lunch", EntryType.EXPENSE, 350, today, category = "food", scope = ExpenseScope.PERSONAL, words = "Lunch"),
            entry("bazaar", EntryType.EXPENSE, 1_250, today, category = "food", scope = ExpenseScope.FAMILY, sms = "sms:x:0"),
            entry("pay", EntryType.INCOME, 50_000, "2027-03-09", "bank", "salary"),
            entry("cash", EntryType.TRANSFER, 5_000, "2027-03-09", "bank", to = "cash"),
            entry("home", EntryType.TRANSFER, 2_000, "2027-03-01", "bank", "food", ExpenseScope.FAMILY, to = "cash", counted = true),
            entry("fixed", EntryType.ADJUSTMENT, -40, "2027-02-20"),
            entry("abroad", EntryType.EXPENSE, 20, "2027-02-18", "dollars", "food", ExpenseScope.PERSONAL),
        ),
    )
    private val book = Book(ledger, today)

    private fun listing(filter: EntryFilter = EntryFilter()) = Listing(book, filter)

    @Test
    fun goesByDay() {
        val shown = listing()
        assertEquals(listOf("next", "later"), shown.upcoming.map { it.id })
        assertEquals(-150_00L, shown.upcomingNet)
        assertEquals(listOf(today, "2027-03-09", "2027-03-01", "2027-02-20", "2027-02-18"), shown.days.map { it.date })
        assertEquals(listOf("bazaar", "lunch"), shown.days.first().entries.map { it.id })
        assertEquals(listOf<Long?>(-1_600_00, 50_000_00, -2_000_00, null, null), shown.days.map { it.net })
        assertEquals("the dollars have no rate", listOf("USD"), shown.totals.uncounted)
        assertEquals(50_000_00L, shown.totals.income)
        assertEquals(3_750_00L, shown.totals.spending)
        assertEquals(3_250_00L, shown.family)
        assertTrue(shown.hasAdjustments && shown.hasSms && shown.hasCounted)
    }

    @Test
    fun countsOtherCurrenciesAtTheirRate() {
        val rated = Listing(Book(ledger.copy(rates = listOf(Rate("rate", "BDT", "USD", "120"))), today), EntryFilter())
        assertEquals(3_750_00L + 2_400_00L, rated.totals.spending)
        assertEquals(-2_400_00L, rated.days.last().net)
        assertTrue(rated.totals.uncounted.isEmpty())
    }

    @Test
    fun oldestFirstPutsWhatIsToComeAtTheEnd() {
        val shown = listing(EntryFilter(sort = EntrySort.OLDEST))
        assertEquals("2027-02-18", shown.days.first().date)
        assertEquals(listOf("next", "later"), shown.upcoming.map { it.id })
    }

    @Test
    fun byAmountThereAreNoDays() {
        val shown = listing(EntryFilter(kind = EntryKind.SPENDING, sort = EntrySort.HIGHEST))
        assertFalse(shown.byDay)
        assertTrue(shown.days.isEmpty() && shown.upcoming.isEmpty())
        assertEquals(listOf("home", "bazaar", "lunch", "next", "later", "abroad"), shown.entries.map { it.id })
    }

    @Test
    fun namesItsDaysAndPeriods() {
        assertEquals("Today", dayName(today, today))
        assertEquals("Yesterday", dayName("2027-03-09", today))
        assertEquals("Monday, 1 March", dayName("2027-03-01", today))
        assertEquals("Thursday, 31 December 2026", dayName("2026-12-31", today))
        assertNull(EntryFilter().period(today))
        assertEquals("February 2027", EntryFilter().inMonth("2027-02").period(today))
        assertEquals("2026", EntryFilter().inYear(2026).period(today))
        assertEquals("Today", EntryFilter(from = today, to = today).period(today))
        assertEquals("1 Mar 2027 – 9 Mar 2027", EntryFilter(from = "2027-03-01", to = "2027-03-09").period(today))
        assertEquals("Since 5 Mar 2027", EntryFilter(from = "2027-03-05").period(today))
        assertEquals("Until 5 Mar 2027", EntryFilter(to = "2027-03-05").period(today))
    }

    @Test
    fun hasAPillForEachFilterAndEachCanGo() {
        val filter = EntryFilter(
            query = "lunch", kind = EntryKind.SPENDING, accountId = "cash", categoryId = "food", scope = ExpenseScope.PERSONAL, min = 100_00, max = 1_00_000_00, countedTransfers = true, fromSms = true, sort = EntrySort.LOWEST,
        ).inMonth("2027-03")
        val pills = filter.pills(book)
        assertEquals(listOf("March 2027", "Cash", "Food", "Personal", "৳100 – ৳1,00,000", "Counted as expense", "From SMS", "Lowest amount"), pills.map { it.name })
        // One after the other, all of them gone: the search and the tab stay.
        val left = generateSequence(filter) { it.pills(book).firstOrNull()?.without }.last()
        assertEquals(EntryFilter(query = "lunch", kind = EntryKind.SPENDING), left)
        assertEquals("≥ ৳100", EntryFilter(min = 100_00).pills(book).single().name)
        assertEquals("A deleted account", EntryFilter(accountId = "gone").pills(book).single().name)
    }
}
