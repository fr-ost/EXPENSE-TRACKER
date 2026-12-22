package io.github.fr_ost.hisab.ui

import io.github.fr_ost.hisab.core.AccountInput
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.LedgerData
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every page and sheet of accounts, categories and exchange rates in the
 * shapes phones have: none may fail to draw, and with HISAB_SHOTS set each is
 * a picture to look at.
 */
class AccountsLookTest : LedgerFormsTest() {
    private val demo: LedgerData = Demo.ledger(today, System.currentTimeMillis())
    private val counted = demo.accounts.first { it.name == "Cash" }

    /** The invented year, with a long name, a large amount and a currency without a rate among it. */
    private val full: LedgerData = demo
        .copy(accounts = demo.accounts.map { if (it.name == "Savings") it.copy(name = "Dutch-Bangla Bank Savings Account 2", openingBalance = 12_34_56_789_50) else it })
        .let { data -> data.withRecords(Edits.addAccount(data, AccountInput("Euro notes", AccountType.CASH, "EUR", 250_00, today), app.repository.clock(), holdsNow = true, id = "eur")) }

    private fun look(name: String, vararg words: String) {
        rule.waitForIdle()
        words.forEach { assertTrue("$name shows \"$it\"", shows(it)) }
        shoot(name)
    }

    private fun page(screen: Screen, name: String, vararg words: String, further: () -> Unit = {}) {
        nav.open(screen)
        look(name, *words)
        further()
        nav.back()
        rule.waitForIdle()
    }

    private fun sheet(sheet: Sheet, name: String, vararg words: String, further: () -> Unit = {}) {
        nav.open(sheet)
        rule.waitForIdle()
        further()
        look(name, *words)
        nav.closeSheets()
        rule.waitForIdle()
    }

    private fun everything(shape: String, size: String, dark: Boolean = false, letters: Float = 1f) {
        host(full, Screen.Accounts, size = size, dark = dark, letters = letters)
        look("accounts-$shape", "Accounts", "Total balance")
        reach("Your accounts")
        look("accounts-list-$shape", "Your accounts")
        page(Screen.Account(counted.id), "account-$shape", "Cash", "Current balance") {
            reach("Money in and out")
            look("account-flow-$shape", "Money in")
            reach("Balance updates")
            look("account-updates-$shape", "Balance updates")
            reach("History")
            look("account-history-$shape", "History")
        }
        page(Screen.Account("eur"), "account-new-$shape", "Euro notes")
        page(Screen.Categories, "categories-$shape", "Categories", "Expenses")
        page(Screen.Rates, "rates-$shape", "Exchange rates", "US dollar")
        sheet(Sheet.NewAccount(), "account-add-$shape", "New account", "Name")
        sheet(Sheet.EditAccount(counted.id), "account-edit-$shape", "Edit account")
        sheet(Sheet.UpdateBalance(counted.id), "balance-$shape", "Difference") { type("What it holds, ৳", "12000") }
        sheet(Sheet.NewCategory(CategoryKind.EXPENSE), "category-add-$shape", "New expense category")
        sheet(Sheet.EditCategory(full.categories.first { it.name == "Food" }.id), "category-edit-$shape", "Edit category")
        sheet(Sheet.EditRate("USD"), "rate-$shape", "US dollar")
        sheet(Sheet.EditRate("EUR"), "rate-first-$shape", "Euro")
    }

    @Test
    fun onAUsualPhone() = everything("light", "w392dp-h850dp")

    @Test
    fun inTheDark() = everything("dark", "w392dp-h850dp", dark = true)

    @Test
    fun onASmallPhoneWithLargeLetters() = everything("small", "w360dp-h640dp", letters = 1.3f)

    @Test
    fun withLettersTwiceTheSize() = everything("huge", "w360dp-h640dp", letters = 2f)

    @Test
    fun sideways() = everything("wide", "w640dp-h360dp")

    @Test
    fun beforeThereIsAnything() {
        host(LedgerData(categories = categories), Screen.Accounts)
        look("first-light", "Add your first account", "bKash")
        page(Screen.Categories, "first-categories-light", "Not used yet")
        page(Screen.Rates, "first-rates-light", "All your accounts are in BDT")
    }
}
