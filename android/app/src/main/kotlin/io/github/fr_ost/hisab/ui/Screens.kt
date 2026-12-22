package io.github.fr_ost.hisab.ui

import androidx.compose.runtime.Composable
import io.github.fr_ost.hisab.ui.about.LicencesScreen
import io.github.fr_ost.hisab.ui.about.PrivacyScreen
import io.github.fr_ost.hisab.ui.accounts.AccountScreen
import io.github.fr_ost.hisab.ui.accounts.AccountSheet
import io.github.fr_ost.hisab.ui.accounts.AccountsScreen
import io.github.fr_ost.hisab.ui.accounts.UpdateBalanceSheet
import io.github.fr_ost.hisab.ui.activity.ActivityScreen
import io.github.fr_ost.hisab.ui.backup.BackupScreen
import io.github.fr_ost.hisab.ui.budgets.BudgetSheet
import io.github.fr_ost.hisab.ui.budgets.BudgetsScreen
import io.github.fr_ost.hisab.ui.categories.CategoriesScreen
import io.github.fr_ost.hisab.ui.categories.CategorySheet
import io.github.fr_ost.hisab.ui.entry.EntrySheet
import io.github.fr_ost.hisab.ui.lock.LockSettingsScreen
import io.github.fr_ost.hisab.ui.overview.OverviewScreen
import io.github.fr_ost.hisab.ui.rates.RateSheet
import io.github.fr_ost.hisab.ui.rates.RatesScreen
import io.github.fr_ost.hisab.ui.recurring.RecurringScreen
import io.github.fr_ost.hisab.ui.recurring.RecurringSheet
import io.github.fr_ost.hisab.ui.reports.ReportsScreen
import io.github.fr_ost.hisab.ui.settings.SettingsScreen
import io.github.fr_ost.hisab.ui.sms.SmsScreen

/** Which composable draws a page. */
@Composable
fun ScreenContent(screen: Screen) = when (screen) {
    Screen.Overview -> OverviewScreen()
    is Screen.Activity -> ActivityScreen(screen.filter)
    Screen.Accounts -> AccountsScreen()
    Screen.More -> MoreScreen()
    is Screen.Account -> AccountScreen(screen.id)
    is Screen.Budgets -> BudgetsScreen(screen.month)
    Screen.Recurring -> RecurringScreen()
    is Screen.Reports -> ReportsScreen(screen.period)
    Screen.Categories -> CategoriesScreen()
    Screen.Rates -> RatesScreen()
    Screen.Sms -> SmsScreen()
    Screen.Settings -> SettingsScreen()
    Screen.Lock -> LockSettingsScreen()
    Screen.Backup -> BackupScreen()
    Screen.Privacy -> PrivacyScreen()
    Screen.Licences -> LicencesScreen()
}

/** Which composable draws a sheet; `onClose` once it has slid away. */
@Composable
fun SheetContent(sheet: Sheet, onClose: () -> Unit) = when (sheet) {
    is Sheet.NewEntry, is Sheet.EditEntry, is Sheet.AgainEntry -> EntrySheet(sheet, onClose)
    is Sheet.NewAccount, is Sheet.EditAccount -> AccountSheet(sheet, onClose)
    is Sheet.UpdateBalance -> UpdateBalanceSheet(sheet.accountId, onClose)
    is Sheet.NewCategory, is Sheet.EditCategory -> CategorySheet(sheet, onClose)
    is Sheet.EditBudget -> BudgetSheet(sheet.scope, sheet.month, onClose)
    is Sheet.NewRecurring, is Sheet.EditRecurring -> RecurringSheet(sheet, onClose)
    is Sheet.EditRate -> RateSheet(sheet.currency, onClose)
}
