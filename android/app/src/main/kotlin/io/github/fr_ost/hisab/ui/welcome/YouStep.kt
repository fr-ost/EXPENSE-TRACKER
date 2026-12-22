package io.github.fr_ost.hisab.ui.welcome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.CurrencyPicker
import io.github.fr_ost.hisab.ui.currencyName
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.SelectInput
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.settings.NumberFormatInput

/** The longest name (Edits.updateSettings). */
internal const val LONGEST_NAME = 60

/** A name for the greeting, the main currency, and how large numbers are written. All of it can stay as it is. */
@Composable
internal fun YouStep(welcome: Welcoming) {
    val draft = welcome.draft
    val focus = LocalFocusManager.current
    var picking by rememberSaveable { mutableStateOf(false) }
    StepPage(
        "About you",
        "You can change all of this later in Settings.",
        buttons = { HButton("Continue", { focus.clearFocus(); welcome.saveYou() }, Modifier.fillMaxWidth(), busy = welcome.busy) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            TextInput(
                draft.name,
                { name -> welcome.change { it.copy(name = name.take(LONGEST_NAME)) } },
                label = "Your name",
                optional = true,
                placeholder = "e.g. Rafi",
                hint = "Used in the greeting on the overview.",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
            SelectInput(
                "${draft.currency} ${currencyName(draft.currency)}",
                { picking = true },
                label = "Main currency",
                hint = "Totals are shown in it; other currencies count at their exchange rate.",
            )
            NumberFormatInput(draft.grouping, draft.currency) { format -> welcome.change { it.copy(format = format) } }
        }
    }
    if (picking) CurrencyPicker(draft.currency, { code -> if (code != null) welcome.change { it.copy(currency = code) } }, { picking = false }, title = "Main currency")
}
