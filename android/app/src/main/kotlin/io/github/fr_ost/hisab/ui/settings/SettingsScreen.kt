package io.github.fr_ost.hisab.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.phone.Reminder
import io.github.fr_ost.hisab.ui.CurrencyPicker
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.currencyName
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.Chip
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.SelectInput
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.TimePick
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.rememberNotificationAccess
import io.github.fr_ost.hisab.ui.theme.ThemeChoice
import io.github.fr_ost.hisab.ui.welcome.ExampleCard
import io.github.fr_ost.hisab.ui.welcome.LONGEST_NAME
import io.github.fr_ost.hisab.ui.welcome.isExample

/** The preferences. Each is saved as it is chosen. */
@Composable
fun SettingsScreen() {
    val example = LocalBook.current.isExample
    Page("Settings", subtitle = "Each choice is saved as you make it.") {
        if (example) item { ExampleCard() }
        item { MoneyCard() }
        item { LookCard() }
        item { RemindersCard() }
        item { HomeScreenCard() }
        // The example has its own way out, above.
        if (!example) item { EraseCard() }
    }
}

/** The name, and everything about currencies and numbers: the ledger's own settings, which a backup holds too. */
@Composable
private fun MoneyCard() {
    val book = LocalBook.current
    val settings = book.settings
    val changes = LocalChanges.current
    val nav = LocalNav.current
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var newMain by rememberSaveable { mutableStateOf<String?>(null) }

    fun change(edit: (Settings) -> Settings) = changes.make(null, tell = true) { data -> listOf(Edits.updateSettings(data, edit)) }

    /** The main currency itself is kept as "whatever the main currency is". */
    fun usually(code: String?) = code?.takeIf { it != settings.baseCurrency }
    fun inWords(code: String?) = (code ?: settings.baseCurrency).let { "$it ${currencyName(it)}" }

    HCard {
        CardTitle("Preferences")
        Gap(16)
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            NameInput()
            Column {
                SelectInput(inWords(null), { picking = "main" }, label = "Main currency", hint = "Totals are shown in it; other currencies count at their exchange rate.")
                if (book.accounts.any { it.currency != settings.baseCurrency }) TextLink("Exchange rates", { nav.open(Screen.Rates) }, Modifier.offset(x = (-4).dp).closeBelow())
            }
            NumberFormatInput(settings.numberFormat, settings.baseCurrency) { format -> change { it.copy(numberFormat = format) } }
            SelectInput(inWords(settings.incomeCurrency), { picking = "income" }, label = "Income usually in", hint = "A new income starts on an account in this currency.")
            SelectInput(inWords(settings.expenseCurrency), { picking = "expense" }, label = "Spending usually in", hint = "A new expense starts on an account in this currency.")
        }
    }

    when (picking) {
        "main" -> CurrencyPicker(settings.baseCurrency, { code -> if (code != null && code != settings.baseCurrency) newMain = code }, { picking = null }, title = "Main currency")
        "income" -> CurrencyPicker(settings.incomeCurrency ?: settings.baseCurrency, { code -> change { it.copy(incomeCurrency = usually(code)) } }, { picking = null }, title = "Income usually in")
        "expense" -> CurrencyPicker(settings.expenseCurrency ?: settings.baseCurrency, { code -> change { it.copy(expenseCurrency = usually(code)) } }, { picking = null }, title = "Spending usually in")
    }
    newMain?.let { code -> MainCurrencySheet(code) { newMain = null } }
}

/** The room a link keeps around itself for a finger is part of the space before what follows it. */
private fun Modifier.closeBelow() = layout { link, constraints ->
    val placed = link.measure(constraints)
    layout(placed.width, placed.height - 14.dp.roundToPx()) { placed.place(0, 0) }
}

/** The name, saved when the field is left, on Done, and when the page or Hisab is left with it still open. */
@Composable
private fun NameInput() {
    val book = LocalBook.current
    val changes = LocalChanges.current
    val focus = LocalFocusManager.current
    var name by rememberSaveable { mutableStateOf(book.settings.displayName) }
    var typing by rememberSaveable { mutableStateOf(false) }
    val save by rememberUpdatedState {
        if (typing) {
            typing = false
            name = name.trim()
            if (name != book.settings.displayName) changes.make("Name saved", undo = false, tell = true) { data ->
                // Left because everything was erased: nothing is written into what begins afresh.
                if (data.isEmpty()) emptyList() else listOf(Edits.updateSettings(data) { it.copy(displayName = name) })
            }
        }
    }
    LifecycleStartEffect(Unit) { onStopOrDispose { save() } }
    TextInput(
        name,
        { name = it.take(LONGEST_NAME); typing = true },
        Modifier.onFocusChanged { if (!it.isFocused) save() },
        label = "Your name",
        optional = true,
        placeholder = "e.g. Rafi",
        hint = "Used in the greeting on the overview.",
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookCard() {
    val preferences = LocalApp.current.preferences
    val theme by preferences.theme.flow.collectAsStateWithLifecycle()
    val hidden by preferences.hideAmounts.flow.collectAsStateWithLifecycle()
    HCard {
        CardTitle("Look")
        Gap(8)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
            Chip("As the phone", theme == ThemeChoice.SYSTEM, { preferences.theme.value = ThemeChoice.SYSTEM }, icon = Lucide.SunMoon)
            Chip("Light", theme == ThemeChoice.LIGHT, { preferences.theme.value = ThemeChoice.LIGHT }, icon = Lucide.Sun)
            Chip("Dark", theme == ThemeChoice.DARK, { preferences.theme.value = ThemeChoice.DARK }, icon = Lucide.Moon)
        }
        Gap(8)
        Hairline()
        Gap(6)
        ToggleRow("Hide amounts", hidden, { preferences.hideAmounts.value = it }, subtitle = "Dots instead of amounts, everywhere in Hisab. The eye at the top does the same.")
    }
}

/** What Hisab may say by itself, and whether Android lets it. */
@Composable
private fun RemindersCard() {
    val app = LocalApp.current
    val book = LocalBook.current
    val context = LocalContext.current
    val reminder by app.preferences.reminder.flow.collectAsStateWithLifecycle()
    val alerts by app.preferences.budgetAlerts.flow.collectAsStateWithLifecycle()
    // What was turned on while Android still has to allow notifications: kept when it says no, as the way to its settings is offered then.
    var wanted by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }

    fun remind(at: String?) {
        app.preferences.reminder.value = at
        if (at != null) app.preferences.remember(LAST_TIME, at)
        Reminder.schedule(context)
    }

    val access = rememberNotificationAccess { allowed ->
        if (allowed) {
            when (wanted) {
                "reminder" -> remind(app.preferences.recall(LAST_TIME) ?: EVENING)
                "alerts" -> app.preferences.budgetAlerts.value = true
            }
            wanted = null
        }
    }

    fun want(what: String) {
        wanted = what
        access.ask()
    }

    HCard {
        CardTitle("Reminders")
        Gap(6)
        // Without a budget nothing would be said yet.
        if (!access.allowed && (reminder != null || (alerts && book.live.budgets.isNotEmpty()))) {
            Note("Android doesn't let Hisab show notifications yet, so these can't reach you.", NoteTone.WARNING, Lucide.BellOff) {
                HButton("Allow notifications", access::ask, kind = ButtonKind.SECONDARY, compact = true)
            }
            Gap(8)
        }
        ToggleRow(
            "Remind me to record the day",
            reminder != null,
            { on -> if (on) want("reminder") else remind(null) },
            subtitle = "On days when you haven't recorded anything yourself.",
        )
        reminder?.let { at ->
            Gap(4)
            SelectInput(Words.time(at), { picking = true }, label = "At", trailingIcon = Lucide.Clock)
            Gap(10)
            if (picking) TimePick(at, onPick = { remind(it); picking = false }, onDismiss = { picking = false }, title = "Remind me at")
        }
        Gap(4)
        Hairline()
        Gap(4)
        ToggleRow(
            "Budget alerts",
            alerts,
            { on -> if (on) want("alerts") else app.preferences.budgetAlerts.value = false },
            subtitle = "When a month's spending reaches 80% and 100% of its budget.",
        )
    }
}

/** When most people have the day behind them. */
private const val EVENING = "21:00"

/** The time chosen last, for turning the reminder on again. */
private const val LAST_TIME = "reminder.last"

@Composable
private fun EraseCard() {
    var open by rememberSaveable { mutableStateOf(false) }
    HCard {
        CardTitle("Erase everything", "Delete all that is recorded on this phone and start again. You can save a backup file first.")
        Gap(12)
        HButton("Erase everything…", { open = true }, kind = ButtonKind.DANGER, icon = Lucide.Trash2)
    }
    if (open) EraseSheet { open = false }
}
