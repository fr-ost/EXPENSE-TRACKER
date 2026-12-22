package io.github.fr_ost.hisab.ui

import androidx.compose.runtime.saveable.SaverScope
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryKind
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the person is, kept while the phone is turned or the app is out of sight: every page and sheet there is. */
class NavigatorTest {
    private fun again(nav: Navigator): Navigator {
        val saved = with(Navigator.Saver) { SaverScope { true }.save(nav) }!!
        return Navigator.Saver.restore(saved)!!
    }

    @Test
    fun everyPageIsStillOpen() {
        val pages = listOf(
            Screen.Overview, Screen.Activity(EntryFilter(kind = EntryKind.SPENDING, accountId = "a", from = "2026-09-01")), Screen.Accounts, Screen.More, Screen.Account("a"),
            Screen.Budgets("2026-09"), Screen.Recurring, Screen.Reports("2026"), Screen.Categories, Screen.Rates, Screen.Sms, Screen.Settings, Screen.Lock, Screen.Backup,
            Screen.Privacy, Screen.Licences,
        )
        val nav = Navigator().also { nav -> pages.drop(1).forEach(nav::open) }
        assertEquals(pages, again(nav).state.stacks.getValue(Tab.OVERVIEW).map { it.screen })
    }

    @Test
    fun everySheetIsStillOpen() {
        val sheets = listOf(
            Sheet.NewEntry(EntryType.TRANSFER, "a", "2026-09-28"), Sheet.EditEntry("t"), Sheet.AgainEntry("t"), Sheet.NewAccount("Nagad", AccountType.MOBILE_WALLET, "BDT", 100, "2026-09-28", "key"),
            Sheet.EditAccount("a"), Sheet.UpdateBalance("a"), Sheet.NewCategory(CategoryKind.INCOME, "key"), Sheet.EditCategory("c"), Sheet.EditBudget(ExpenseScope.FAMILY, "2026-09"),
            Sheet.NewRecurring("t"), Sheet.EditRecurring("r"), Sheet.EditRate("USD"),
        )
        val nav = Navigator().also { nav -> sheets.forEach(nav::open) }
        assertEquals(nav.state, again(nav).state)
        assertEquals(sheets, again(nav).sheets.map { it.sheet })
    }
}
