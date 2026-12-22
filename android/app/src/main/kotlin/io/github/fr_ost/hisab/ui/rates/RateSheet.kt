package io.github.fr_ost.hisab.ui.rates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.accounts.rememberProblems
import io.github.fr_ost.hisab.ui.currencyName
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.rateWords
import io.github.fr_ost.hisab.ui.theme.Hisab

/**
 * What a person types into a rate, kept to what a rate can be: digits
 * (Bengali ones too), one point, nine digits before it and six after. A
 * comma typed at the end is the point some keyboards have instead.
 */
internal fun typedRate(before: String, now: String): String {
    val text = if (now == "$before,") "$before." else now
    val cleaned = buildString {
        for (char in text) {
            when {
                char in '0'..'9' -> append(char)
                char in '০'..'৯' -> append('0' + (char - '০'))
                char == '.' && '.' !in this -> append(char)
            }
        }
    }
    val whole = cleaned.substringBefore('.').trimStart('0').take(9)
    if ('.' !in cleaned) return whole.ifEmpty { if (cleaned.isEmpty()) "" else "0" }
    return "${whole.ifEmpty { "0" }}.${cleaned.substringAfter('.').take(6)}"
}

/** What one currency is worth in the main one: your own rate, or your latest conversion's. */
@Composable
fun RateSheet(currency: String, onClose: () -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val changes = LocalChanges.current
    val known = book.knownRate(currency)
    val start = remember(currency) { known.own.orEmpty() }
    var typed by rememberSaveable { mutableStateOf(start) }
    // "122." is on its way to a decimal, and a rate already.
    val entered = typed.removeSuffix(".")
    var done by rememberSaveable { mutableStateOf(false) }
    // Turned while it was closing.
    LaunchedEffect(Unit) { if (done) onClose() }
    val problems = rememberProblems()
    val conversion = known.conversion

    /** Save a rate, or null to go back to the latest conversion's. */
    fun set(rate: String?, close: () -> Unit) {
        if (done) return
        if (rate != null && rate == known.own) return close()
        val said = when {
            rate != null && Money.isRate(rate) -> book.rateWords(currency, Money.normalizeRate(rate))
            conversion != null -> "$currency follows your latest conversion"
            else -> "Rate removed"
        }
        val counted = "$currency now counts in your totals.".takeIf { rate != null && known.held && known.rate == null }
        val refused = changes.make(said, counted) { listOf(Edits.setRate(it, currency, rate)) }
        if (refused != null) return problems.show(mapOf("rate" to refused.message))
        done = true
        close()
    }

    HSheet(
        currencyName(currency),
        onClose,
        unsaved = typed != start && !done,
        footer = { close ->
            if (known.own != null) HIconButton(Lucide.Trash2, "Remove your rate", { set(null, close) }, tint = c.negativeText)
            HButton("Save rate", { set(entered, close) }, Modifier.weight(1f))
        },
    ) { close ->
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            TextInput(
                typed,
                { typed = typedRate(typed, it); problems.drop("rate") },
                problems.place("rate"),
                label = "1 $currency is worth",
                prefix = Money.symbol(book.base),
                placeholder = conversion?.first ?: "0",
                hint = if (Money.isRate(entered)) "100 $currency would count as ${book.money(Money.convert(100_00, entered))}." else null,
                error = problems["rate"],
                style = Hisab.type.amount.copy(fontSize = Hisab.type.section.fontSize),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { set(entered, close) }),
            )
            if (conversion != null) {
                val (latest, date) = conversion
                Note(
                    if (known.own == null) "In use now: ${book.rateWords(currency, latest)}, from your conversion ${Words.within(date, book.today)}. A rate of your own replaces it."
                    else "Your latest conversion, ${Words.within(date, book.today)}, was at ${book.rateWords(currency, latest)}.",
                    icon = Lucide.ArrowLeftRight,
                    action = if (known.own != null) ({ HButton("Use it instead", { set(null, close) }, kind = ButtonKind.SECONDARY, compact = true) }) else null,
                )
            }
            Text(
                "${if (known.held && known.rate == null) "Until $currency has a rate, it isn't in your totals. " else ""}Rates are only for totals and reports: each account keeps its own currency.",
                style = Hisab.type.small, color = c.textTertiary,
            )
        }
    }
}
