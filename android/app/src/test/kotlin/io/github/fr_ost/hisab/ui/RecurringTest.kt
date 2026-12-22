package io.github.fr_ost.hisab.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryInput
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Recurring
import io.github.fr_ost.hisab.core.RecurringInput
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.recurring.RecurringSheet
import io.github.fr_ost.hisab.ui.recurring.comingDay
import io.github.fr_ost.hisab.ui.recurring.comingOn
import io.github.fr_ost.hisab.ui.recurring.countedFrom
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Two taps on a phone that is busy: the second one counts before anything on the screen could follow the first. */
internal fun ScreenTest.twiceAtOnce(text: String) {
    val tap = find(text).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
    activity { tap(); tap() }
}

/** Recurring transactions: made, paused, skipped, ended, deleted and brought back, with the figures the ledger gives. */
class RecurringTest : ScreenTest() {
    private val today = Dates.today()
    private fun day(ahead: Int) = Dates.addDays(today, ahead.toLong())

    private val categories = Edits.starterCategories(1)
    private fun category(name: String, kind: CategoryKind = CategoryKind.EXPENSE) = categories.first { it.name == name && it.kind == kind }.id

    private val bank = Account("bank", "City Bank", AccountType.BANK, "BDT", 50_000_00, day(-800), createdAt = 1)
    private val cash = Account("cash", "Cash", AccountType.CASH, "BDT", 5_000_00, day(-800), createdAt = 2)
    private val dollars = Account("dollars", "Dollars", AccountType.OTHER, "USD", 100_00, day(-800), createdAt = 3)
    private val nothing = LedgerData(accounts = listOf(bank, cash, dollars), categories = categories)

    private fun expense(name: String, amount: Long, start: String, frequency: Frequency = Frequency.YEARLY, account: Account = bank, end: String? = null) =
        RecurringInput(EntryType.EXPENSE, amount, account.id, categoryId = category("Bills"), scope = ExpenseScope.FAMILY, description = name, frequency = frequency, startDate = start, endDate = end)

    /** This ledger with one more rule, made as the form makes it; `past`: with what it has added since its start. */
    private fun LedgerData.with(id: String, input: RecurringInput, past: Boolean = false) = withRecords(Recurrings.create(this, input, today, backfill = past, id = id, createdAt = recurring.size + 1L))

    private val live: LedgerData get() = app.repository.data.value!!.live()
    private fun rule(id: String): Recurring? = live.recurring.firstOrNull { it.id == id }

    private fun open(ledger: LedgerData, size: String = "w392dp-h850dp", dark: Boolean = false, letters: Float = 1f) {
        start(ledger, size, dark, letters)
        soon("More", exact = true)
        tap("More")
        tap("Recurring")
    }

    private fun soon(text: String, exact: Boolean = false) = rule.waitUntil("“$text” shows", 5_000) { shows(text, exact) }

    /** Tap it, wherever it is on the page or the sheet. */
    private fun press(text: String, exact: Boolean = true) {
        runCatching { find(text, exact).performScrollTo() }
        tap(text, exact)
    }

    private fun type(field: String, text: String) {
        rule.onAllNodes(hasSetTextAction() and (hasText(field, substring = true) or hasContentDescription(field, substring = true))).onFirst().performTextInput(text)
        rule.waitForIdle()
    }

    /** Its switch shows what was changed, a moment later: only then does a person tap again. */
    private fun turned(on: Boolean) = rule.waitUntil("the switch is ${if (on) "on" else "off"}", 5_000) {
        rule.waitForIdle()
        find("House rent, active").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState(on)
    }

    /** Two taps as quick as a finger makes them, while what was tapped is still going away. */
    private fun twiceQuickly(text: String) {
        find(text).performTouchInput {
            click()
            advanceEventTime(60)
            click()
        }
    }

    /** Categories and accounts are chips on some forms, and a list to open on others. */
    private fun choose(field: String, value: String) {
        if (!shows(value, exact = true)) press(field, exact = false)
        press(value)
    }

    // ---- The next 30 days --------------------------------------------------------------

    @Test
    fun theNextThirtyDaysAddUp() {
        val ledger = nothing
            .with("internet", expense("Internet bill", 1_250_50, day(1)))
            .with("water", expense("Water", 800_00, day(5)))
            .with("allowance", RecurringInput(EntryType.INCOME, 9_000_00, bank.id, categoryId = category("Salary", CategoryKind.INCOME), description = "Allowance", frequency = Frequency.YEARLY, startDate = day(3)))
            .with("saving", RecurringInput(EntryType.TRANSFER, 2_000_00, bank.id, toAccountId = cash.id, description = "Saving", frequency = Frequency.YEARLY, startDate = day(10)))
            .with("hosting", expense("Hosting", 5_00, day(12), account = dollars))
            .with("insurance", expense("Insurance", 7_000_00, day(45)))
        open(ledger)
        assertTrue(shows("5 scheduled"))
        assertTrue(shows("+৳9,000"))
        // The transfer between own accounts is neither; what is in a currency without a rate is said, not added.
        assertTrue(shows("−৳2,050.50"))
        assertTrue(shows("Tomorrow"))
        reach("USD isn't in the totals")
        assertTrue(shows("USD isn't in the totals"))
        shoot("recurring-figures")
        press("Add rate")
        assertTrue(shows("USD"))
    }

    @Test
    fun daysAreSaidAsAPersonWould() {
        assertEquals("Today", comingDay("2026-12-22", "2026-12-22"))
        assertEquals("Tomorrow", comingDay("2026-12-23", "2026-12-22"))
        assertEquals("Friday", comingDay("2026-12-25", "2026-12-22"))
        assertEquals("29 December", comingDay("2026-12-29", "2026-12-22"))
        assertEquals("1 January", comingDay("2027-01-01", "2026-12-22"))
        assertEquals("3 June 2027", comingDay("2027-06-03", "2026-12-22"))
        assertEquals("30 September", comingDay("2026-09-30", "2026-01-02"))
    }

    // ---- Making one ----------------------------------------------------------------------

    @Test
    fun aNewOneIsExactlyWhatWasTyped() {
        open(nothing)
        press("New recurring transaction")
        type("Amount", "1250.50")
        choose("Category", "Bills")
        type("Description", "Internet bill")
        if (shows("Add a note")) press("Add a note")
        type("Notes", "Line 3")
        press("Weekly")
        shoot("recurring-typed")
        press("Add ৳1,250.50 every week")

        val made = live.recurring.single()
        assertEquals(1_250_50L, made.amount)
        assertEquals(EntryType.EXPENSE, made.type)
        assertEquals(category("Bills"), made.categoryId)
        assertEquals("Internet bill", made.description)
        assertEquals("Line 3", made.notes)
        assertEquals(Frequency.WEEKLY, made.frequency)
        assertEquals(today, made.startDate)
        assertNull(made.endDate)
        assertEquals(day(7), made.nextOccurrence)
        // Its first day is today: that one is in the ledger already, and it is said.
        val first = live.transactions.single()
        assertEquals(today, first.date)
        assertEquals(1_250_50L, first.amount)
        assertEquals(made.id, first.recurringId)
        soon("The first one has just been added.")
        soon("Internet bill repeats every week")
        shoot("recurring-made")
    }

    @Test
    fun everyProblemStandsAtItsField() {
        open(nothing)
        press("New recurring transaction")
        press("Add recurring transaction")
        assertTrue(shows("Enter an amount."))
        assertTrue(shows("Choose a category."))
        assertTrue(live.recurring.isEmpty())
        type("Amount", "300")
        assertFalse(shows("Enter an amount."))
        assertTrue(shows("Choose a category."))
        shoot("recurring-problems")
    }

    @Test
    fun anEndIsKeptAndSaid() {
        open(nothing)
        press("New recurring transaction")
        type("Amount", "500")
        choose("Category", "Education")
        press("Ends on a date")
        // A year of them, until another day is picked; the first is added today.
        assertTrue(shows("12 payments, the last on ${Words.medium(Dates.addMonths(today, 11))}."))
        shoot("recurring-end")
        press("Add ৳500 every month")
        val made = live.recurring.single()
        assertEquals(Dates.addMonths(today, 11), made.endDate)
        assertEquals(Dates.addMonths(today, 1), made.nextOccurrence)
        assertEquals(1, live.transactions.size)
    }

    /** A house loan runs for longer than the ten years the calendar went on for. */
    @Test
    fun anEndManyYearsAheadIsInTheCalendar() {
        val end = LocalDate.parse(Dates.addYears(today, 19)).withDayOfMonth(15)
        open(nothing.with("loan", expense("House loan", 30_000_00, day(9), Frequency.MONTHLY, end = end.toString())))
        soon("House loan")
        press("More for House loan")
        press("Edit")
        press("Last payment on or before", exact = false)
        assertTrue(shows(end.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))))
        // The bank gave another month.
        tap("Change to next month")
        tap(end.plusMonths(1).format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)), exact = false)
        tap("Choose")
        press("Save changes")
        rule.waitUntil(20_000) { rule("loan")?.endDate == end.plusMonths(1).toString() }
    }

    @Test
    fun oneThatHasEndedIsSaidToHave() {
        open(nothing.with("course", expense("Course fees", 3_000_00, day(-20), Frequency.WEEKLY, end = day(-5)), past = true))
        assertTrue(shows("Nothing scheduled"))
        reach("Ended ${Words.medium(day(-5))}")
        assertTrue(shows("Added 3 times"))
        // Nothing to switch on or to skip any more.
        assertFalse(shows("Course fees, active"))
        shoot("recurring-ended")
        press("More for Course fees")
        assertFalse(shows("Skip the next one"))
        press("See what it has added")
        assertTrue(shows("What it has added so far: 3 transactions"))
        shoot("recurring-added")
    }

    @Test
    fun startsFromATransaction() {
        val at = day(-10)
        val paid = EntryInput(EntryType.EXPENSE, 24_000_00, at, accountId = bank.id, categoryId = category("Housing"), scope = ExpenseScope.FAMILY, description = "Flat rent", notes = "To the landlord")
        val ledger = nothing.withRecords(listOf(Edits.addTransaction(nothing, paid, Clock(today), "rent")))
        start(ledger)
        sheet(Sheet.NewRecurring(like = "rent"))
        val next = Dates.addMonths(at, 1)
        assertTrue(shows("The one from ${Words.medium(at)} is recorded already"))
        press("Add ৳24,000 every month")
        val made = live.recurring.single()
        assertEquals("Flat rent", made.description)
        assertEquals("To the landlord", made.notes)
        assertEquals(ExpenseScope.FAMILY, made.scope)
        assertEquals(category("Housing"), made.categoryId)
        // Recorded once already: it goes on with the next one, and doesn't add this one again.
        assertEquals(next, made.nextOccurrence)
        assertEquals(1, live.transactions.size)
    }

    @Test
    fun aLastDayStaysALastDay() {
        val monthly = Frequency.MONTHLY
        // A salary of 31 August: 30 September, then 31 October again.
        assertEquals("2026-08-31", countedFrom("2026-09-30", "2026-08-31", monthly, "2026-09-05"))
        assertEquals("2025-12-31", countedFrom("2026-02-28", "2025-12-31", monthly, "2026-02-01"))
        assertEquals("2024-02-29", countedFrom("2025-02-28", "2024-02-29", Frequency.YEARLY, "2025-01-10"))
        // Its own day, another day picked by hand, or nothing earlier: counted from the first one itself.
        assertEquals("2026-10-31", countedFrom("2026-10-31", "2026-08-31", monthly, "2026-10-05"))
        assertEquals("2026-09-29", countedFrom("2026-09-29", "2026-08-31", monthly, "2026-09-05"))
        assertEquals("2026-09-30", countedFrom("2026-09-30", null, monthly, "2026-09-05"))
        assertEquals("2026-09-07", countedFrom("2026-09-07", "2026-08-31", Frequency.WEEKLY, "2026-09-05"))

        // And as the form saves it, on whatever day this runs.
        val at = Dates.monthEnd(Dates.shiftMonth(Dates.monthOf(today), -1))
        val paid = EntryInput(EntryType.INCOME, 60_000_00, at, accountId = bank.id, categoryId = category("Salary", CategoryKind.INCOME), description = "Salary")
        start(nothing.withRecords(listOf(Edits.addTransaction(nothing, paid, Clock(today), "salary"))))
        sheet(Sheet.NewRecurring(like = "salary"))
        press("Add ৳60,000 every month")
        val made = live.recurring.single()
        val coming = (1..4).map { Dates.addMonths(at, it.toLong()) }.filter { it > today }
        assertEquals(coming[0], made.nextOccurrence)
        // When one falls on this very day it is left out, and the next one is where counting begins.
        if (Dates.addMonths(at, 1) != today) assertEquals(coming[1], Recurrings.occurrenceDate(made.startDate, monthly, made.occurrenceIndex + 1))
        assertEquals(1, live.transactions.size)
    }

    /** One of its sheets by itself, as the app opens it. */
    private fun sheet(sheet: Sheet) = activity {
        val book = app.repository.book.value!!
        it.setContent {
            val notices = remember { Notices() }
            HisabTheme(false) {
                CompositionLocalProvider(
                    LocalApp provides app, LocalBook provides book, LocalNav provides rememberNavigator(), LocalNotices provides notices,
                    LocalChanges provides remember { Changes(app, notices) },
                ) { RecurringSheet(sheet) {} }
            }
        }
    }

    @Test
    fun whatIsTypedOutlivesTheWindow() {
        open(nothing)
        press("New recurring transaction")
        type("Amount", "77.25")
        type("Description", "Newspaper")
        press("Yearly")
        press("Ends on a date")
        recreate()
        soon("New recurring transaction")
        assertTrue(shows("Newspaper"))
        assertTrue(shows("Add ৳77.25 every year"))
        assertTrue(shows("Last payment on or before"))
    }

    // ---- Changing one -----------------------------------------------------------------------

    private fun rent() = nothing.with("rent", expense("House rent", 24_000_00, day(-65), Frequency.MONTHLY).copy(notes = "To the landlord"), past = true)

    @Test
    fun pausedItAddsNothingAndGoesOnLater() {
        open(rent())
        val before = rule("rent")!!
        reach("House rent, active")
        find("House rent, active").assertIsOn()
        press("House rent, active")
        assertFalse(rule("rent")!!.isActive)
        soon("House rent paused")
        soon("Paused", exact = true)
        find("House rent, active").assertIsOff()
        soon("Nothing scheduled")
        shoot("recurring-paused")
        tap("Undo")
        assertTrue(rule("rent")!!.isActive)
        turned(on = true)
        press("House rent, active")
        turned(on = false)
        press("House rent, active")
        soon("House rent goes on")
        turned(on = true)
        assertEquals(before.nextOccurrence, rule("rent")!!.nextOccurrence)
        assertEquals(3, live.transactions.size)
    }

    /** What is tapped twice happens once, and Undo takes back just that. */
    @Test
    fun aSecondTapChangesNothingMore() {
        open(rent())
        val before = rule("rent")!!
        reach("House rent, active")
        twiceAtOnce("House rent, active")
        soon("House rent paused")
        assertFalse(rule("rent")!!.isActive)
        tap("Undo")
        assertTrue(rule("rent")!!.isActive)
        turned(on = true)

        for (twice in listOf<(String) -> Unit>(::twiceAtOnce, ::twiceQuickly)) {
            press("More for House rent")
            twice("Skip the next one")
            soon("Skipped the one")
            assertEquals(Dates.addMonths(day(-65), 4), rule("rent")!!.nextOccurrence)
            tap("Undo")
            assertEquals(before.nextOccurrence, rule("rent")!!.nextOccurrence)
            rule.waitUntil(5_000) { !shows("Skip the next one") }
        }

        press("More for House rent")
        press("Delete")
        twiceAtOnce("Delete")
        soon("Recurring transaction deleted")
        assertNull(rule("rent"))
        tap("Undo")
        assertEquals(before.nextOccurrence, rule("rent")!!.nextOccurrence)
    }

    @Test
    fun aFormTappedTwiceSavesOnce() {
        open(nothing)
        press("New recurring transaction")
        type("Amount", "300")
        choose("Category", "Bills")
        twiceAtOnce("Add ৳300 every month")
        soon("repeats every month")
        assertEquals(1, live.recurring.size)
        tap("Undo")
        assertTrue(live.recurring.isEmpty())
        assertTrue(live.transactions.isEmpty())
    }

    @Test
    fun theNextOneIsSkippedAndBroughtBack() {
        open(rent())
        val next = rule("rent")!!.nextOccurrence!!
        reach("More for House rent")
        press("More for House rent")
        shoot("recurring-row-menu")
        press("Skip the next one")
        val after = rule("rent")!!.nextOccurrence!!
        assertEquals(Dates.addMonths(day(-65), 4), after)
        assertTrue(after > next)
        soon("Skipped the one")
        shoot("recurring-skipped")
        tap("Undo")
        assertEquals(next, rule("rent")!!.nextOccurrence)
    }

    /** The bank took it before its date and wrote so: it isn't to come any more, and the next one is the one after it. */
    @Test
    fun oneThatCameEarlyIsNotToComeAgain() {
        val ledger = nothing.with("rent", expense("House rent", 24_000_00, day(3), Frequency.MONTHLY)).with("internet", expense("Internet bill", 1_250_00, day(5)))
        val paid = Transaction("paid", EntryType.EXPENSE, 24_000_00, day(-1), accountId = "bank", categoryId = category("Bills"), scope = ExpenseScope.FAMILY, description = "House rent", smsKey = "sms:paid:0", createdAt = 50)
        open(ledger.copy(transactions = listOf(paid)))
        assertTrue(shows("1 scheduled"))
        assertTrue(shows("−৳1,250"))
        reach("is recorded already")
        assertTrue(shows("The one ${comingOn(day(3), today)} is recorded already"))
        val after = Dates.addMonths(day(3), 1)
        assertTrue(shows("Next: ${comingDay(after, today)}"))
        shoot("recurring-early")
        press("More for House rent")
        press("Skip the next one", exact = false)
        soon("Skipped the one ${comingOn(after, today)}")
        assertEquals(Dates.addMonths(day(3), 2), rule("rent")!!.nextOccurrence)
        tap("Undo")
        assertEquals(day(3), rule("rent")!!.nextOccurrence)
    }

    @Test
    fun deletedItsTransactionsStay() {
        open(rent())
        reach("More for House rent")
        press("More for House rent")
        press("Delete")
        assertTrue(shows("The 3 transactions it has added stay."))
        assertNotNull(rule("rent"))
        shoot("recurring-delete")
        press("Delete")
        assertNull(rule("rent"))
        assertEquals(3, live.transactions.size)
        soon("Nothing recurring yet")
        tap("Undo")
        assertNotNull(rule("rent"))
        assertEquals(3, live.transactions.count { it.recurringId == "rent" })
        soon("Added 3 times")
    }

    @Test
    fun aChangeCountsFromTheNextOneOn() {
        open(rent())
        reach("House rent")
        press("More for House rent")
        press("Edit")
        assertTrue(shows("It has added 3 transactions so far."))
        rule.onAllNodes(hasSetTextAction() and hasText("Description", substring = true)).onFirst().performTextInput("New ")
        press("Save changes")
        assertEquals("New House rent".length, rule("rent")!!.description.length)
        assertEquals("To the landlord", rule("rent")!!.notes)
        assertEquals(3, live.transactions.count { it.description == "House rent" })
        assertEquals(3, live.transactions.size)
    }

    @Test
    fun oneThatCantAddSaysWhy() {
        val ledger = rent().let { data -> data.withRecords(listOf(data.accounts.first { it.id == "bank" }.copy(isActive = false), data.recurring.single().copy(isActive = false))) }
        open(ledger)
        reach("House rent, active")
        assertTrue(shows("It can't be added: City Bank is inactive."))
        press("House rent, active")
        soon("House rent can't go on yet.")
        assertFalse(rule("rent")!!.isActive)
        shoot("recurring-stuck")
        tap("Edit")
        assertTrue(shows("Edit recurring transaction"))
    }

    // ---- None yet, and long overdue ------------------------------------------------------------

    @Test
    fun anExampleStartsFilledIn() {
        open(nothing)
        assertTrue(shows("Nothing recurring yet"))
        shoot("recurring-empty")
        reach("Internet bill")
        press("Internet bill")
        assertTrue(shows("First ${comingOn(Dates.monthStart(Dates.shiftMonth(Dates.monthOf(today), 1)), today)}, then on "))
        shoot("recurring-example")
        type("Amount", "1200")
        press("Add ৳1,200 every month")
        val made = live.recurring.single()
        assertEquals("Internet bill", made.description)
        assertEquals(category("Bills"), made.categoryId)
        assertEquals(Dates.monthStart(Dates.shiftMonth(Dates.monthOf(today), 1)), made.nextOccurrence)
        assertTrue(live.transactions.isEmpty())
    }

    @Test
    fun withoutAnAccountItAsksForOneFirst() {
        open(LedgerData(categories = categories))
        press("New recurring transaction")
        assertTrue(shows("Add an account first"))
        shoot("recurring-no-account")
        press("Add an account")
        type("Name", "Wallet")
        press("Add account")
        // Back on the form, with the new account chosen.
        soon("Repeats", exact = true)
        type("Amount", "300")
        choose("Category", "Bills")
        press("Add ৳300 every month")
        assertEquals(live.accounts.single().id, live.recurring.single().accountId)
    }

    @Test
    fun whatIsLongOverdueWaitsForAnAnswer() {
        val old = nothing.with("rent", expense("House rent", 24_000_00, day(1), Frequency.MONTHLY)).let { data ->
            data.withRecords(listOf(data.recurring.single().copy(startDate = day(-200), nextOccurrence = day(-200), occurrenceIndex = 0)))
        }
        start(old)
        app.repository.newDay()
        tap("More")
        tap("Recurring")
        soon("7 recurring transactions came due since ${Words.medium(day(-200))}")
        assertTrue(live.transactions.isEmpty())
        shoot("recurring-overdue")
        press("Leave out")
        soon("Left out")
        rule.waitUntil(5_000) { rule("rent")!!.nextOccurrence!! > today }
        assertTrue(live.transactions.isEmpty())
        // Taken back, it asks again.
        tap("Undo")
        soon("7 recurring transactions came due")
        twiceAtOnce("Add them")
        soon("Added 7 recurring transactions")
        assertEquals(7, live.transactions.size)
        rule.waitUntil(5_000) { !shows("came due since") }
        assertTrue(shows("Added 7 recurring transactions"))
        // Taken back, they are gone, and the rent goes on from its next date.
        tap("Undo")
        rule.waitUntil(5_000) { rule.waitForIdle(); live.transactions.isEmpty() }
        rule.waitUntil(5_000) { rule.waitForIdle(); rule("rent")!!.nextOccurrence!! > today }
        assertFalse(shows("came due since"))
    }

    /** Its account was made inactive meanwhile: that is said, and why stands beside it. */
    @Test
    fun whatCantBeAddedIsPausedAndSaysSo() {
        val old = nothing.with("rent", expense("House rent", 24_000_00, day(1), Frequency.MONTHLY)).let { data ->
            data.withRecords(listOf(data.recurring.single().copy(startDate = day(-200), nextOccurrence = day(-200), occurrenceIndex = 0), data.accounts.first { it.id == data.recurring.single().accountId }.copy(isActive = false)))
        }
        start(old)
        app.repository.newDay()
        tap("More")
        tap("Recurring")
        soon("7 recurring transactions came due since")
        press("Add them")
        soon("Nothing could be added")
        assertTrue(shows("1 recurring transaction couldn't go on and is paused now."))
        assertTrue(live.transactions.isEmpty())
        reach("It can't be added:")
        assertTrue(shows("Paused"))
    }
}
