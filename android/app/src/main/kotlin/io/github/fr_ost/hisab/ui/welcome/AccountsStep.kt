package io.github.fr_ost.hisab.ui.welcome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.iconKey
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountInput
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.Tick
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.theme.Hisab

/** Where the person's money is: the accounts found in the messages, filled in, then the usual ones to tick. All of them are made at once. */
@Composable
internal fun AccountsStep(welcome: Welcoming) {
    val focus = LocalFocusManager.current
    // As it was until all of it is recorded: an account whose messages are still being read doesn't hold yet what it holds.
    val now = LocalBook.current
    val before = remember { arrayOf(now) }
    if (!welcome.busy) before[0] = now
    val book = before[0]
    val offers = welcome.offers(book)
    val found = offers.filter { it.found != null }
    val usual = offers.filter { it.found == null }
    val ticked = offers.filter(welcome::ticked)
    val firstRefused = offers.firstOrNull { it.key in welcome.refused }?.key

    StepPage(
        "Where is your money?",
        "Tick what you use, and say what it holds now if you know. There is always time to add more.",
        buttons = {
            welcome.recording?.takeIf { it.total >= WORTH_SHOWING }?.let {
                Column(Modifier.padding(bottom = 6.dp)) { HowFar(it, "Recording from your messages, ${it.done} of ${it.total}") }
            }
            if (ticked.isEmpty()) {
                HButton(if (book.accounts.isEmpty()) "Go on without accounts" else "Continue", { welcome.addAccounts(emptyList()) }, Modifier.fillMaxWidth(), kind = if (book.accounts.isEmpty()) ButtonKind.SECONDARY else ButtonKind.PRIMARY, busy = welcome.busy)
            } else {
                HButton("Add ${Words.count(ticked.size, "account")}", { focus.clearFocus(); welcome.addAccounts(ticked) }, Modifier.fillMaxWidth(), busy = welcome.busy)
            }
        },
    ) {
        if (book.accounts.isNotEmpty()) {
            GroupTitle("Added already", Modifier.padding(bottom = 8.dp))
            ListCard {
                book.accounts.forEachIndexed { index, account ->
                    if (index > 0) Hairline(inset = 18.dp)
                    AddedRow(account)
                }
            }
            Gap(20)
        }
        if (found.isNotEmpty()) {
            GroupTitle("Found in your messages", Modifier.padding(bottom = 8.dp))
            Offers(found, welcome, firstRefused)
            Gap(20)
        }
        if (usual.isNotEmpty()) {
            GroupTitle(if (found.isEmpty() && book.accounts.isEmpty()) "What do you use?" else "What else do you use?", Modifier.padding(bottom = 8.dp))
            Offers(usual, welcome, firstRefused)
        }
    }
}

/** An account that is there already, with what it holds. */
@Composable
private fun AddedRow(account: Account) {
    val c = Hisab.colors
    val book = LocalBook.current
    val holds = book.summary(account.id)?.balance ?: 0L
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 9.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        AccountBadge(account)
        Spacer(Modifier.width(13.dp))
        WordsAndAmount(
            Modifier.weight(1f),
            words = { Text(account.name, style = Hisab.type.bodyStrong, color = c.text) },
            amount = { FitText(book.money(holds, account.currency), Hisab.type.amount, color = c.balance(holds)) },
        )
    }
}

@Composable
private fun Offers(offers: List<Offer>, welcome: Welcoming, firstRefused: String?) {
    ListCard {
        offers.forEachIndexed { index, offer ->
            // Each keeps its own state when a message that has just arrived puts another one before it.
            key(offer.key) {
                if (index > 0) Hairline(inset = 18.dp)
                OfferRow(offer, welcome, isFirstRefused = offer.key == firstRefused)
            }
        }
    }
}

@Composable
private fun OfferRow(offer: Offer, welcome: Welcoming, isFirstRefused: Boolean) {
    val c = Hisab.colors
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(welcome.refusals) { if (isFirstRefused) view.bringIntoView() }
    val on = welcome.ticked(offer)
    val problem = welcome.refused[offer.key]
    val typed = welcome.nameOf(offer).trim()
    Column(Modifier.bringIntoViewRequester(view)) {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = on, enabled = !welcome.busy, role = Role.Checkbox, onValueChange = { tick -> welcome.say(offer) { it.copy(ticked = tick) } })
                .heightIn(min = 60.dp)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(Lucide.ledger(offer.type.iconKey), c.palette(offer.color))
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(if (on && typed.isNotEmpty()) typed else offer.name, style = Hisab.type.bodyStrong, color = c.text)
                Text(offer.hint, style = Hisab.type.small, color = c.textTertiary)
            }
            Spacer(Modifier.width(12.dp))
            Tick(on)
        }
        AnimatedVisibility(on) {
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp, top = 2.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (offer.named) {
                    TextInput(
                        welcome.nameOf(offer),
                        { name -> welcome.say(offer) { it.copy(name = name.take(LONGEST_NAME)) } },
                        label = "Name",
                        optional = true,
                        placeholder = if (offer.type == AccountType.CARD) "e.g. City Bank Card 9876" else "e.g. City Bank 1234",
                        hint = "With the bank and the last digits, its SMS find it by themselves.",
                        error = problem,
                        enabled = !welcome.busy,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    )
                }
                AmountInput(
                    welcome.holds(offer),
                    { holds -> welcome.say(offer) { it.copy(holds = holds) } },
                    label = if (offer.type == AccountType.CARD) "What you owe on it now" else "What it holds now",
                    optional = true,
                    currency = offer.currency,
                    hint = if (offer.found?.latestBalance != null && welcome.holds(offer) == Money.editable(offer.found.latestBalance ?: 0L)) "As its newest message says." else null,
                    error = problem.takeIf { !offer.named },
                    imeAction = ImeAction.Done,
                )
                if (offer.type == AccountType.BANK && offer.named && welcome.draft.banks < MOST_BANKS && offer.key == "bank:${welcome.draft.banks - 1}") {
                    TextLink("Another bank account", welcome::anotherBank, Modifier.offset(x = (-4).dp))
                }
            }
        }
    }
}

/** Fewer messages are read before anyone wonders. */
private const val WORTH_SHOWING = 15

/** As many bank accounts as the step offers; more can be added in Hisab itself. */
private const val MOST_BANKS = 8
