package io.github.fr_ost.hisab.ui

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.test.performScrollTo
import androidx.core.net.toUri
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Frequency
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.RecurringInput
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.phone.CrashLog
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/**
 * Recurring transactions, backup, restore, privacy, licences and the crash
 * report in the shapes phones have, with long names and large amounts: each
 * is walked through, none may fail to draw or hide a button for good, and
 * with HISAB_SHOTS set each is a picture to look at.
 */
class MoreLookTest : ScreenTest() {
    private val today = Dates.today()
    private fun day(ahead: Int) = Dates.addDays(today, ahead.toLong())
    private val categories = Edits.starterCategories(1)
    private fun category(name: String, kind: CategoryKind = CategoryKind.EXPENSE) = categories.first { it.name == name && it.kind == kind }.id
    private val rent = "Rent for the flat in Dhanmondi, with the service charge"

    private fun ledger(): LedgerData {
        val bank = Account("bank", "Dutch-Bangla Bank Savings Account 2", AccountType.BANK, "BDT", 12_34_56_789_50, day(-800), createdAt = 1)
        val savings = Account("savings", "Islami Bank Bangladesh Mudaraba Monthly Savings", AccountType.BANK, "BDT", 12_34_56_789_50, day(-800), createdAt = 2)
        val dollars = Account("dollars", "Dollars", AccountType.OTHER, "USD", 100_00, day(-800), createdAt = 3)
        var data = LedgerData(accounts = listOf(bank, savings, dollars), categories = categories)
        fun add(input: RecurringInput, past: Boolean = false) {
            data = data.withRecords(Recurrings.create(data, input, today, backfill = past, id = "rule${data.recurring.size}", createdAt = data.recurring.size + 1L))
        }
        add(RecurringInput(EntryType.EXPENSE, 12_34_56_789_50, bank.id, categoryId = category("Housing"), scope = ExpenseScope.FAMILY, description = rent, frequency = Frequency.MONTHLY, startDate = day(-65)), past = true)
        add(RecurringInput(EntryType.INCOME, 12_34_56_789_50, savings.id, categoryId = category("Salary", CategoryKind.INCOME), description = "Salary", frequency = Frequency.MONTHLY, startDate = day(8)))
        add(RecurringInput(EntryType.TRANSFER, 1_00_000_00, bank.id, toAccountId = savings.id, frequency = Frequency.WEEKLY, startDate = day(2)))
        add(RecurringInput(EntryType.EXPENSE, 5_00, dollars.id, categoryId = category("Bills"), scope = ExpenseScope.PERSONAL, description = "Hosting", frequency = Frequency.YEARLY, startDate = day(12)))
        return data
    }

    private fun press(text: String, exact: Boolean = true) {
        if (!shows(text, exact)) reach(text, exact)
        runCatching { find(text, exact).performScrollTo() }
        tap(text, exact)
    }

    /** What must show, and a picture of it. */
    private fun look(name: String, vararg words: String) {
        words.forEach { word -> rule.waitUntil("$name shows “$word”", 10_000) { shows(word) } }
        shoot(name)
    }

    /** The same after scrolling a sheet to something in it. */
    private fun further(name: String, word: String) {
        find(word, exact = false).performScrollTo()
        look(name, word)
    }

    /** Until the message at the bottom has gone. */
    private fun rest() {
        rule.mainClock.advanceTimeBy(20_000)
        rule.waitForIdle()
    }

    private fun everything(shape: String, size: String, dark: Boolean = false, letters: Float = 1f) {
        File(app.filesDir, "last-problem.txt").writeText(CrashLog.describe(IllegalStateException()))
        start(ledger(), size, dark, letters)
        rule.waitUntil(10_000) { shows("Hisab stopped unexpectedly last time") }
        press("Details")
        look("crash-$shape", "IllegalStateException")
        press("Close")

        press("More")
        press("Recurring")
        look("recurring-$shape", "Next 30 days", "Money in", "Money out")
        reach("More for $rent")
        look("recurring-rules-$shape", rent, "Added 3 times")
        press("More for $rent")
        look("recurring-menu-$shape", "Skip the next one", "See what it has added")
        press("Edit")
        look("recurring-form-$shape", "Edit recurring transaction", "Save changes")
        press("Ends on a date")
        further("recurring-ends-$shape", "Last payment on or before")
        further("recurring-next-$shape", "Changes count from the next one on.")
        press("See them")
        look("recurring-added-$shape", "What it has added so far: 3 transactions")
        press("Close")
        press("Save changes")
        look("recurring-saved-$shape", "$rent saved", "Undo")
        rest()

        go("backup")
        look("backup-$shape", "Not backed up yet", "Everything is only on this phone.")
        reach("Save or share a file once")
        look("backup-once-$shape", "Save or share a file once")
        reach("Copies on this phone")
        look("backup-copies-$shape", "Copies on this phone")
        reach("What a backup has in it")
        look("backup-contents-$shape", "It isn't encrypted")
        press("Choose a backup file")
        val website = MoreLookTest::class.java.getResource("/website-backup.json")!!.readText()
        // One balance isn't what the file itself says.
        val file = File(app.cacheDir, "hisab-backup-2026-06-10.json").apply { writeText(website.replace("\"balance\": \"23069.75\"", "\"balance\": \"23000.00\"")) }
        activity { a -> shadowOf(a).receiveResult(shadowOf(a).nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().setData(file.toUri())) }
        look("restore-$shape", "Restore this backup?", "Made 10 June 2026")
        further("restore-balances-$shape", "The backup says ৳23,000")
        press("Replace everything")
        look("restore-asks-$shape", "Replace everything here?")
        press("Replace everything")
        look("restore-done-$shape", "Backup restored", "These balances differ")
        press("Undo restore")
        look("restore-undone-$shape", "Restore undone")
        press("Done")
        rest()

        // The first tap shows where More was left, the second goes back to its beginning.
        go("accounts")
        press("More")
        press("More")
        press("Licences")
        look("licences-$shape", "Geist")
        press("Lucide")
        look("licence-$shape", "Permission to use")
        press("Close")
        back()
        press("Privacy")
        look("privacy-$shape", "Privacy policy", "Everything you record stays on this phone.")
        further("privacy-end-$shape", "Open the policy on the web")
        assertTrue(shows("Last updated"))
    }

    @Test
    fun onAUsualPhone() = everything("light", "w392dp-h850dp")

    @Test
    fun inTheDark() = everything("dark", "w392dp-h850dp", dark = true)

    @Test
    fun onASmallPhoneWithLargeLetters() = everything("small", "w360dp-h640dp", letters = 1.3f)

    @Test
    fun withTheLargestLetters() = everything("huge", "w360dp-h640dp", letters = 2f)

    @Test
    fun sideways() = everything("wide", "w640dp-h360dp-land")
}
