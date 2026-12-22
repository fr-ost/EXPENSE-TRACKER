package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.BalanceTotals
import io.github.fr_ost.hisab.core.ForeignCurrency
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.theme.Hisab

/** "$1 = ৳122.45": one unit of a currency in the main one. */
internal fun Book.rateWords(currency: String, rate: String): String = "${Money.symbol(currency)}1 = ${Money.symbol(base)}$rate"

/**
 * Everything you hold, added up in the main currency (large), then what each
 * currency holds on its own (small) and the rates used. Inactive accounts
 * count too. A currency without a rate is said to be left out, and its rate
 * can be added right there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TotalBalance(modifier: Modifier = Modifier, label: String = "Total balance", style: TextStyle = Hisab.type.hero) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val totals = remember(book) { BalanceTotals.of(book.summaries, book.fx) }
    val held = totals.byCurrency.map { it.first }
    val foreign = book.currencies.foreign.filter { it.currency in held }
    val rated = foreign.filter { it.rate != null }

    Column(modifier.fillMaxWidth()) {
        // Said as one: what it is and how much.
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(label, style = Hisab.type.label, color = c.textTertiary)
            FitText(book.money(totals.total), style, Modifier.fillMaxWidth().padding(top = 2.dp), color = c.balance(totals.total))
        }
        if (foreign.isEmpty()) {
            Text("Across ${Words.count(book.activeAccounts.size, "account")}", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 4.dp))
        } else {
            FlowRow(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                totals.byCurrency.forEach { (currency, amount, rate) ->
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = c.textSecondary, fontWeight = Hisab.type.smallAmount.fontWeight)) { append(book.money(amount, currency)) }
                            append(" in $currency${if (rate == null) " (not counted)" else ""}")
                        },
                        style = Hisab.type.small,
                        color = c.textTertiary,
                    )
                }
            }
        }
        if (rated.isNotEmpty()) {
            Text(
                buildAnnotatedString {
                    append(
                        rated.joinToString(" · ") { f ->
                            val conversion = f.lastConversion?.takeIf { f.source == ForeignCurrency.Source.CONVERSION }
                            book.rateWords(f.currency, f.rate.orEmpty()) + conversion?.let { (_, date) -> " (your conversion ${Words.within(date, book.today)})" }.orEmpty()
                        },
                    )
                    append("  ")
                    withStyle(SpanStyle(color = c.accentText, fontWeight = Hisab.type.label.fontWeight)) { append("Change") }
                },
                style = Hisab.type.small,
                color = c.textTertiary,
                modifier = Modifier
                    .offset(x = (-4).dp)
                    .clip(Hisab.small)
                    .clickable(role = Role.Button) { if (foreign.size == 1) nav.open(Sheet.EditRate(foreign.first().currency)) else nav.open(Screen.Rates) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
        foreign.filter { it.rate == null }.forEach { MissingRate(it.currency, Modifier.padding(top = 10.dp)) }
    }
}

/** A currency that isn't in the totals because its rate isn't known, with the way to add it. */
@Composable
internal fun MissingRate(currency: String, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    Note("$currency isn't counted in your totals yet: Hisab doesn't know its rate.", NoteTone.WARNING, Lucide.Coins, modifier) {
        HButton("Add rate", { nav.open(Sheet.EditRate(currency)) }, kind = ButtonKind.SECONDARY, compact = true)
    }
}
