package io.github.fr_ost.hisab.ui.rates

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.ForeignCurrency
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.CURRENCIES
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.currencyName
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HRow
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Pick
import io.github.fr_ost.hisab.ui.kit.PickSheet
import io.github.fr_ost.hisab.ui.kit.Tag
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.theme.Hisab

/** What is known about one currency: its rate, where that comes from, and the latest conversion (a transfer that shows one). */
internal class KnownRate(val currency: String, val rate: String?, val own: String?, val conversion: Pair<String, String>?, val held: Boolean)

/** What Hisab knows about `currency` in the main one. */
internal fun Book.knownRate(currency: String): KnownRate {
    val foreign = currencies.foreign.firstOrNull { it.currency == currency }
    val own = foreign?.manualRate ?: live.rates.firstOrNull { it.base == base && it.currency == currency }?.rate
    return KnownRate(currency, foreign?.rate ?: own, own, foreign?.lastConversion, foreign != null)
}

/** What the currencies of your accounts are worth in the main one. */
@Composable
fun RatesScreen() {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    var adding by rememberSaveable { mutableStateOf(false) }
    // Those without a rate first: they are what is missing from the totals.
    val used = book.currencies.foreign.sortedBy(ForeignCurrency::currency).sortedBy { it.rate != null }.map { book.knownRate(it.currency) }
    val others = book.live.rates.filter { it.base == book.base && used.none { rate -> rate.currency == it.currency } }.sortedBy { it.currency }.map { book.knownRate(it.currency) }
    val free = CURRENCIES.map { it.first }.filter { code -> code != book.base && used.none { it.currency == code } && others.none { it.currency == code } }

    Page("Exchange rates", "What other currencies are worth in ${book.base}, for totals and reports. Each account keeps its own currency.") {
        if (used.isEmpty()) {
            item(key = "none") {
                EmptyState(Lucide.Coins, "All your accounts are in ${book.base}", "Add an account in another currency, and what it is worth is set here.")
            }
        } else {
            item(key = "used") {
                Column {
                    GroupTitle("Currencies of your accounts")
                    Spacer(Modifier.size(8.dp))
                    ListCard { used.forEach { RateRow(it) } }
                }
            }
        }
        if (others.isNotEmpty()) {
            item(key = "others") {
                Column {
                    GroupTitle("Other rates")
                    Spacer(Modifier.size(8.dp))
                    ListCard { others.forEach { RateRow(it) } }
                }
            }
        }
        if (free.isNotEmpty()) {
            item(key = "add") {
                ListCard {
                    HRow("Another currency", onClick = { adding = true }, titleColor = c.accentText, leading = { Icon(Lucide.Plus, contentDescription = null, tint = c.accentText, modifier = Modifier.size(18.dp)) })
                }
            }
        }
        item(key = "how") {
            Text(
                "Hisab uses your own rate, or else your latest conversion: a transfer between two of your accounts in these currencies. A new rate applies to every amount in that currency, earlier ones too.",
                style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            )
        }
    }
    if (adding) {
        PickSheet("Currency", free.map { Pick(it, currencyName(it), detail = it) }, null, { nav.open(Sheet.EditRate(it)) }, { adding = false })
    }
}

@Composable
private fun RateRow(known: KnownRate) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { nav.open(Sheet.EditRate(known.currency)) }.heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WordsAndAmount(
            Modifier.weight(1f),
            words = {
                Text("${currencyName(known.currency)} (${known.currency})", style = Hisab.type.bodyStrong, color = c.text)
                Text(
                    when {
                        known.own != null -> "Your own rate"
                        known.conversion != null -> "Your conversion ${Words.within(known.conversion.second, book.today)}"
                        else -> "Not in your totals until it has a rate"
                    },
                    style = Hisab.type.small, color = c.textTertiary,
                )
            },
            amount = { if (known.rate != null) Text("${Money.symbol(book.base)}${known.rate}", style = Hisab.type.amount, color = c.text) else Tag("Add rate", NoteTone.WARNING) },
        )
        Spacer(Modifier.width(8.dp))
        Icon(Lucide.ChevronRight, contentDescription = null, tint = c.textQuaternary, modifier = Modifier.size(18.dp))
    }
}
