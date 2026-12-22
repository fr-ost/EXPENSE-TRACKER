package io.github.fr_ost.hisab.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.currencyName
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.rates.typedRate
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.math.BigDecimal
import java.math.RoundingMode

/** The currencies that would have no rate in `currency`, each with one worked out from the rates there are now, if they allow it. */
private fun missingRates(book: Book, currency: String): List<Pair<String, String>> {
    val now = book.fx.rates
    val ofNew = now[currency]?.let(::BigDecimal)?.takeIf { it.signum() > 0 }
    return book.analytics.currencies(currency).foreign.filter { it.rate == null }.map { foreign ->
        val ofThis = now[foreign.currency]?.let(::BigDecimal)
        val rate = if (ofNew != null && ofThis != null) ofThis.divide(ofNew, 6, RoundingMode.HALF_UP).toPlainString().takeIf(Money::isRate)?.let(Money::normalizeRate) else null
        foreign.currency to rate.orEmpty()
    }
}

/** Another main currency: what changes with it and what doesn't, and the rates it needs. */
@Composable
fun MainCurrencySheet(currency: String, onClose: () -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val changes = LocalChanges.current
    val before = rememberSaveable { book.base }
    val missing = remember(currency) { missingRates(book, currency) }
    var typed by rememberSaveable(currency) { mutableStateOf(missing.toMap()) }
    var problems by rememberSaveable { mutableStateOf(mapOf<String, String>()) }

    HSheet(
        "Main currency: $currency",
        onClose,
        subtitle = currencyName(currency),
        unsaved = typed != missing.toMap(),
        footer = { close ->
            HButton("Use $currency from now on", {
                // A rate left out is no problem: that currency then stays out of the totals, and they say so.
                val rates = typed.mapValues { it.value.removeSuffix(".") }.filterValues { it.isNotBlank() }
                problems = rates.filterValues { !Money.isRate(it) }.mapValues { "Enter a rate above 0, like 122.45." }
                if (problems.isEmpty()) {
                    // Without a rate to type there is no field to say it at.
                    val refused = changes.make("Main currency is now $currency", tell = rates.isEmpty()) { data ->
                        val settings = Edits.updateSettings(data) { it.copy(baseCurrency = currency) }
                        val then = data.withRecords(listOf(settings))
                        listOf(settings) + rates.map { (of, rate) -> Edits.setRate(then, of, rate) }
                    }
                    if (refused == null) close() else problems = rates.keys.take(1).associateWith { refused.message }
                }
            }, Modifier.weight(1f))
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(
                "Totals, reports and budgets are shown in $currency from now on. Your accounts and what is recorded on them stay in their own currency.",
                style = Hisab.type.body, color = c.textSecondary,
            )
            book.live.budgets.filter { it.amount > 0 }.maxByOrNull { it.effectiveFrom }?.let { budget ->
                val example = if (book.hidden) ", now in $currency" else ": ${book.money(budget.amount, before)} becomes ${book.money(budget.amount, currency)}"
                Note("Budgets keep their numbers$example. Set them again under Budgets.", NoteTone.WARNING, Lucide.TriangleAlert)
            }
            if (missing.isNotEmpty()) {
                Text("What are your other currencies worth in it?", style = Hisab.type.section, color = c.text, modifier = Modifier.semantics { heading() })
                missing.forEachIndexed { index, (of, _) ->
                    TextInput(
                        typed[of].orEmpty(),
                        { value -> typed = typed + (of to typedRate(typed[of].orEmpty(), value)); problems = problems - of },
                        label = "1 $of",
                        optional = true,
                        placeholder = "0",
                        prefix = Money.symbol(currency),
                        hint = if (typed[of].isNullOrBlank()) "Without a rate, ${currencyName(of)} stays out of the totals." else null,
                        error = problems[of],
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (index < missing.lastIndex) ImeAction.Next else ImeAction.Done),
                    )
                }
            }
        }
    }
}
