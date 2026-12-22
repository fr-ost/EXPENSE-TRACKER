package io.github.fr_ost.hisab.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.BalanceTotals
import io.github.fr_ost.hisab.core.ForeignCurrency
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.outset
import io.github.fr_ost.hisab.ui.theme.Hisab

/** "$1 = ৳122.45": one unit of a currency in the main one. */
internal fun Book.rateWords(currency: String, rate: String): String = "${Money.symbol(currency)}1 = ${Money.symbol(base)}$rate"

/**
 * What all accounts hold together, in the main currency. With more than one
 * currency: what is held in each and at which rate it counts; a currency
 * without a rate is said to be left out, and gets one from here. `month`: the
 * one the page shows; the balance is always today's, and says so beside
 * another month. `onOpen`: a tap leads to the accounts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TotalBalance(modifier: Modifier = Modifier, month: String = LocalBook.current.month, onOpen: (() -> Unit)? = null) {
    val c = Hisab.colors
    val book = LocalBook.current
    val totals = remember(book) { BalanceTotals.of(book.summaries, book.fx) }
    val held = totals.byCurrency
    val missing = held.filter { (_, _, rate) -> rate == null }.map { (currency, total, _) -> currency to total }

    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .outset(8.dp)
                .clip(Hisab.control)
                .then(if (onOpen == null) Modifier.semantics(mergeDescendants = true) {} else Modifier.clickable(onClickLabel = "See your accounts", role = Role.Button, onClick = onOpen))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .fillMaxWidth(),
        ) {
            Text("Total balance", style = Hisab.type.label, color = c.textTertiary)
            FitText(book.money(totals.total), Hisab.type.hero, color = c.balance(totals.total))
            // An inactive account counts too, for as long as it holds something.
            val inactive = book.summaries.count { !it.account.isActive && it.balance != 0L }
            Text(
                "Across ${Words.count(book.activeAccounts.size + inactive, "account")}${if (inactive > 0) " ($inactive inactive)" else ""}${if (month != book.month) ", today" else ""}",
                style = Hisab.type.small, color = c.textTertiary,
            )
        }
        if (held.size > 1) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                held.forEach { (currency, total, rate) ->
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = if (total < 0) c.negativeText else c.textSecondary, fontWeight = FontWeight.Medium)) { append(book.money(total, currency)) }
                            // "SAR 900" says its currency already.
                            if (Money.symbol(currency).trim() != currency) append(" in $currency")
                            if (rate == null) append(" (not counted)")
                        },
                        style = Hisab.type.small,
                        color = c.textTertiary,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
        }
        book.currencies.foreign.filter { f -> f.rate != null && held.any { it.first == f.currency } }.forEach { RateLine(it) }
        if (missing.isNotEmpty()) LeftOutNote(missing, where = "in this total", modifier = Modifier.padding(top = 10.dp))
    }
}

/** "$1 = ৳122.50 (your conversion on 13 Nov) · Change". */
@Composable
private fun RateLine(foreign: ForeignCurrency) {
    val c = Hisab.colors
    val book = LocalBook.current
    val nav = LocalNav.current
    val conversion = foreign.lastConversion?.takeIf { foreign.source == ForeignCurrency.Source.CONVERSION }
    Text(
        buildAnnotatedString {
            append(book.rateWords(foreign.currency, foreign.rate.orEmpty()))
            conversion?.let { (_, date) -> append(" (your conversion ${Words.within(date, book.today)})") }
            append(" · ")
            withStyle(SpanStyle(color = c.accentText, fontWeight = FontWeight.Medium)) { append("Change") }
        },
        style = Hisab.type.small,
        color = c.textTertiary,
        modifier = Modifier.outset(4.dp).clip(Hisab.small).clickable(role = Role.Button) { nav.open(Sheet.EditRate(foreign.currency)) }.padding(horizontal = 4.dp, vertical = 3.dp),
    )
}

/** "€1,300 isn't in this total: Hisab doesn't know what it is worth yet", with the way to give each currency its rate. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LeftOutNote(amounts: List<Pair<String, Long>>, where: String, modifier: Modifier = Modifier, which: String = "") {
    val book = LocalBook.current
    val nav = LocalNav.current
    val one = amounts.size == 1
    val all = amounts.map { (currency, amount) -> book.money(amount, currency) }
    val list = if (one) all.single() else "${all.dropLast(1).joinToString(", ")} and ${all.last()}"
    Note(
        "$list$which ${if (one) "isn't" else "aren't"} $where: Hisab doesn't know what ${if (one) "it is" else "they are"} worth yet.",
        tone = NoteTone.WARNING,
        icon = Lucide.Coins,
        modifier = modifier,
        action = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
                amounts.forEach { (currency, _) -> HButton("Add $currency rate", { nav.open(Sheet.EditRate(currency)) }, kind = ButtonKind.SECONDARY, compact = true) }
            }
        },
    )
}
