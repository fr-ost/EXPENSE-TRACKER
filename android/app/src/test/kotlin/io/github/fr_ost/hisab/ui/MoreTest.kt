package io.github.fr_ost.hisab.ui

import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.RecurringInput
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.ui.backup.BY_HAND
import io.github.fr_ost.hisab.ui.backup.Made
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The More page: what stands under each name is how things are. */
class MoreTest : ScreenTest() {
    private val today = Dates.today()

    private fun ledger(ends: String?): LedgerData {
        val small = SmallLedger(today).account("cash", 1_00_000, name = "Cash")
        val course = RecurringInput(
            EntryType.EXPENSE, 3_000_00, "cash", categoryId = small.category("Education"), scope = ExpenseScope.PERSONAL, description = "Course fees",
            frequency = Frequency.WEEKLY, startDate = Dates.addDays(today, -20), endDate = ends,
        )
        return small.data().let { it.withRecords(Recurrings.create(it, course, today, backfill = true, id = "course")) }
    }

    @Test
    fun aRuleThatHasEndedIsNotActive() {
        start(ledger(ends = Dates.addDays(today, -5)))
        tap("More", exact = true)
        assertFalse(shows("1 active"))
        assertTrue(shows("Rent, bills, salary — added when they fall due"))
        close()
        start(ledger(ends = null))
        tap("More", exact = true)
        assertTrue(shows("1 active"))
    }

    @Test
    fun aBackupMadeByHandIsSaid() {
        start(Demo.ledger(today, System.currentTimeMillis()))
        tap("More", exact = true)
        assertTrue(shows("Everything is only on this phone so far"))
        close()
        app.preferences.remember(BY_HAND, Made(System.currentTimeMillis()).toString())
        start(Demo.ledger(today, System.currentTimeMillis()))
        tap("More", exact = true)
        assertFalse(shows("Everything is only on this phone so far"))
        assertTrue(shows("Backed up by hand: today"))
        shoot("more-by-hand")
    }
}
