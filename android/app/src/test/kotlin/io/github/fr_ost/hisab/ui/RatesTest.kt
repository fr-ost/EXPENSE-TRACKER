package io.github.fr_ost.hisab.ui

import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.BalanceTotals
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.rates.typedRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exchange rates: by hand, from the latest conversion, or none yet, and what they do to the totals. */
class RatesTest : LedgerFormsTest() {
    private fun changed(id: String, date: String, toMinor: Long) =
        Transaction(id, EntryType.TRANSFER, 100_00, date, accountId = "usd", toAccountId = "cash", toAmount = toMinor, createdAt = 50)

    private val euros = Account("eur", "Euro notes", AccountType.CASH, "EUR", 250_00, daysAgo(9), sortOrder = 50, createdAt = 8)

    /** Dollars changed twice: at 121, and then at 122.5. */
    private val converted = small.copy(accounts = small.accounts + dollars, transactions = listOf(changed("late", daysAgo(3), 12_250_00), changed("early", daysAgo(12), 12_100_00)))

    private fun total(): Long = BalanceTotals.of(book.summaries, book.fx).total

    @Test
    fun aRateComesFromTheLatestConversion() {
        more(converted, "Exchange rates")
        assertTrue(shows("US dollar (USD)", exact = false))
        assertTrue(shows("৳122.5", exact = false))
        assertTrue(shows("Your conversion ${Words.within(daysAgo(3), today)}", exact = false))
        // 1,000 + 24,350 in cash, 5,000 in bKash, and 300 dollars at 122.5.
        assertEquals(25_350_00L + 5_000_00L + 36_750_00L, total())
    }

    @Test
    fun aRateByHandReplacesTheConversionUntilItIsRemoved() {
        more(converted, "Exchange rates")
        tap("US dollar", exact = false)
        assertTrue(shows("In use now: $1 = ৳122.5", exact = false))
        type("1 USD is worth", "0120.500")
        assertTrue(shows("100 USD would count as ৳12,050."))
        recreate()
        tap("Save rate")
        assertEquals("120.5", saved.rates.single().rate)
        assertTrue(shows("Your own rate", exact = false))
        assertTrue(shows("$1 = ৳120.5"))
        assertEquals(30_350_00L + 36_150_00L, total())

        tap("US dollar", exact = false)
        assertTrue(shows("Your latest conversion", exact = false))
        tap("Remove your rate")
        assertTrue(shows("USD follows your latest conversion"))
        assertTrue(saved.rates.isEmpty())
        assertEquals(30_350_00L + 36_750_00L, total())
        tap("Undo")
        assertEquals("120.5", saved.rates.single().rate)
        assertEquals(30_350_00L + 36_150_00L, total())
    }

    @Test
    fun aCurrencyWithoutARateIsLeftOutUntilItHasOne() {
        more(small.copy(accounts = small.accounts + euros), "Exchange rates")
        assertTrue(shows("Not in your totals until it has a rate", exact = false))
        assertEquals(6_000_00L, total())
        tap("Euro", exact = false)
        assertTrue(shows("Until EUR has a rate, it isn't in your totals.", exact = false))
        type("1 EUR is worth", "0")
        tap("Save rate")
        assertTrue(shows("Enter a rate above 0, like 122.45."))
        assertTrue(saved.rates.isEmpty())
        type("1 EUR is worth", "133.")
        assertFalse(shows("Enter a rate above 0, like 122.45."))
        tap("Save rate")
        assertEquals("133", saved.rates.single().rate)
        assertTrue(shows("EUR now counts in your totals."))
        assertEquals(6_000_00L + 33_250_00L, total())
    }

    @Test
    fun anotherCurrencyCanHaveARateBeforeAnyAccountDoes() {
        more(small, "Exchange rates")
        assertTrue(shows("All your accounts are in BDT"))
        tap("Another currency")
        pick("British pound")
        type("1 GBP is worth", "155.25")
        tap("Close")
        assertTrue(shows("Discard what you typed?"))
        tap("Keep editing")
        tap("Save rate")
        assertEquals(listOf("BDT", "GBP", "155.25"), saved.rates.single().let { listOf(it.base, it.currency, it.rate) })
        assertTrue(shows("Other rates"))
        // Nothing is held in it: nothing to say about totals.
        assertFalse(shows("GBP now counts in your totals."))
        assertEquals(6_000_00L, total())
    }

    @Test
    fun aRateFromBeforeTheMainCurrencyChangedIsNotUsed() {
        val old = Rate(Rate.idOf("USD", "EUR"), "USD", "EUR", "1.1")
        more(small.copy(accounts = small.accounts + euros, rates = listOf(old)), "Exchange rates")
        assertTrue(shows("Not in your totals until it has a rate", exact = false))
        tap("Euro", exact = false)
        type("1 EUR is worth", "130")
        tap("Save rate")
        assertEquals(setOf("USD" to "1.1", "BDT" to "130"), saved.rates.map { it.base to it.rate }.toSet())
    }

    @Test
    fun aRateIsTypedAsADecimal() {
        assertEquals("122.45", typedRate("122.4", "122.45"))
        // A comma is the decimal point of some keyboards; one inside is only a separator.
        assertEquals("122.", typedRate("122", "122,"))
        assertEquals("1225", typedRate("", "1,225"))
        assertEquals("122.45", typedRate("122.4", "122.4.5"))
        assertEquals("122", typedRate("", "১২২"))
        assertEquals("0.5", typedRate(".", ".5"))
        assertEquals("0", typedRate("", "00"))
        assertEquals("12", typedRate("0", "012"))
        assertEquals("0.123456", typedRate("0.123456", "0.1234567"))
        assertEquals("", typedRate("1", ""))
        assertEquals("12", typedRate("12", "12a"))
    }
}
