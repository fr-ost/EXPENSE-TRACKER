package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountSummary
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.ACCOUNT_ORDER
import io.github.fr_ost.hisab.core.defaultColor
import io.github.fr_ost.hisab.ui.AccountBadge
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Screen
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.hint
import io.github.fr_ost.hisab.ui.iconKey
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HRow
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.WordsAndAmount
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.title

/** Every account and what it holds today, with the total on top. */
@Composable
fun AccountsScreen() {
    val book = LocalBook.current
    val nav = LocalNav.current
    var showInactive by rememberSaveable { mutableStateOf(false) }
    var ordering by rememberSaveable { mutableStateOf(false) }
    val active = book.summaries.filter { it.account.isActive }
    val inactive = book.summaries.filterNot { it.account.isActive }

    Page(
        "Accounts",
        actions = { if (book.accounts.isNotEmpty()) HButton("New account", { nav.open(Sheet.NewAccount()) }, icon = Lucide.Plus, compact = true) },
    ) {
        if (book.accounts.isEmpty()) {
            item(key = "first") { FirstAccount() }
            return@Page
        }
        item(key = "total") { TotalBalance(Modifier.padding(horizontal = 2.dp, vertical = 4.dp)) }
        if (active.isEmpty()) {
            item(key = "none") { EmptyState(Lucide.Wallet, "No active accounts", "Add one, or open an inactive one below and make it active again.") }
        } else {
            item(key = "active") {
                Column {
                    GroupTitle(
                        if (ordering) "Move them into your order" else "Your accounts",
                        trailing = if (active.size > 1) ({ TextLink(if (ordering) "Done" else "Reorder", { ordering = !ordering }) }) else null,
                    )
                    if (active.size == 1) Spacer(Modifier.size(8.dp))
                    if (ordering && active.size > 1) OrderCard(active.map { it.account }) else AccountsCard(active)
                }
            }
        }
        if (inactive.isNotEmpty()) {
            item(key = "inactive") {
                Column {
                    Fold("Inactive (${inactive.size})", showInactive || active.isEmpty()) { showInactive = !showInactive }
                    AnimatedVisibility(showInactive || active.isEmpty()) { AccountsCard(inactive) }
                }
            }
        }
    }
}

@Composable
private fun AccountsCard(accounts: List<AccountSummary>) {
    val nav = LocalNav.current
    ListCard { accounts.forEach { key(it.account.id) { AccountRow(it) { nav.open(Screen.Account(it.account.id)) } } } }
}

/** When an account last moved, or was last checked: "Balance checked today", "Last activity on 22 Sep". */
internal fun AccountSummary.lastWords(today: String): String {
    val checked = lastUpdate?.date
    val moved = lastActivity
    return when {
        checked != null && (moved == null || checked >= moved) -> "Balance checked ${Words.within(checked, today)}"
        moved != null -> "Last activity ${Words.within(moved, today)}"
        else -> "No transactions yet"
    }
}

/** An account in the list: its badge, name and type, what it holds, and when it last moved. */
@Composable
internal fun AccountRow(summary: AccountSummary, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    val account = summary.account
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 66.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountBadge(account, Modifier.alpha(if (account.isActive) 1f else 0.55f), size = 42.dp)
        Spacer(Modifier.width(13.dp))
        WordsAndAmount(
            Modifier.weight(1f),
            words = {
                Column {
                    Text(account.name, style = Hisab.type.bodyStrong, color = if (account.isActive) c.text else c.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    // "Cash" that is cash says so once.
                    val about = listOfNotNull(account.type.title.takeIf { !it.equals(account.name, ignoreCase = true) }, account.currency.takeIf { it != book.base }).joinToString(" · ")
                    if (about.isNotEmpty()) Text(about, style = Hisab.type.small, color = c.textTertiary)
                    Text(summary.lastWords(book.today), style = Hisab.type.small, color = c.textTertiary)
                }
            },
            amount = { Text(book.money(summary.balance, account.currency), style = Hisab.type.figure.copy(fontSize = Hisab.type.section.fontSize), color = c.balance(summary.balance), maxLines = 1, softWrap = false) },
        )
    }
}

/** A line that opens and closes what is under it. */
@Composable
internal fun Fold(title: String, open: Boolean, onToggle: () -> Unit) {
    val c = Hisab.colors
    val turn by animateFloatAsState(if (open) 0f else -90f, label = "fold")
    Row(
        Modifier.clip(Hisab.small).clickable(role = Role.Button, onClick = onToggle).semantics { stateDescription = if (open) "Open" else "Closed" }.heightIn(min = 48.dp).padding(start = 2.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.ChevronDown, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(17.dp).rotate(turn))
        Spacer(Modifier.width(6.dp))
        Text(title, style = Hisab.type.label, color = c.textSecondary, modifier = Modifier.semantics { heading() })
    }
}

// ---- Their order ---------------------------------------------------------------

/**
 * The records to save when `id` moves `by` places among those shown with it:
 * the places are numbered afresh (10, 20, …, as new ones are).
 */
internal fun <T> moved(shown: List<T>, id: String, by: Int, idOf: (T) -> String, placeOf: (T) -> Int, placed: (T, Int) -> T): List<T> {
    val from = shown.indexOfFirst { idOf(it) == id }
    val to = from + by
    if (from < 0 || to !in shown.indices) return emptyList()
    val next = shown.toMutableList().apply { add(to, removeAt(from)) }
    return next.mapIndexedNotNull { i, item -> if (placeOf(item) == (i + 1) * 10) null else placed(item, (i + 1) * 10) }
}

/** An active account one place up (-1) or down (1) in the list. */
internal fun movedAccount(data: LedgerData, id: String, by: Int): List<Synced> =
    moved(data.live().accounts.filter { it.isActive }.sortedWith(ACCOUNT_ORDER), id, by, { it.id }, { it.sortOrder }, { account, place -> account.copy(sortOrder = place) })

/** The accounts with an arrow up and one down each; every tap is saved at once. */
@Composable
private fun OrderCard(accounts: List<Account>) {
    val changes = LocalChanges.current
    MoveCard(
        accounts, { it.id }, { it.name }, { AccountBadge(it) },
        onMove = { account, by -> changes.make(null, undo = false, tell = true) { movedAccount(it, account.id, by) } },
    )
}

/** Things in the person's own order: an arrow up and one down for each. */
@Composable
internal fun <T> MoveCard(items: List<T>, idOf: (T) -> String, nameOf: (T) -> String, badge: @Composable (T) -> Unit, onMove: (T, by: Int) -> Unit) {
    // What a screen reader says after a move.
    var said by rememberSaveable { mutableStateOf("") }
    ListCard {
        items.forEachIndexed { i, item ->
            key(idOf(item)) {
                val name = nameOf(item)
                HRow(
                    name,
                    leading = { badge(item) },
                    trailing = {
                        HIconButton(Lucide.ArrowUp, "Move $name up", { said = "$name is now ${i} of ${items.size}"; onMove(item, -1) }, enabled = i > 0)
                        HIconButton(Lucide.ArrowDown, "Move $name down", { said = "$name is now ${i + 2} of ${items.size}"; onMove(item, 1) }, enabled = i < items.lastIndex)
                    },
                )
            }
        }
        if (said.isNotEmpty()) Text(said, style = Hisab.type.small, color = Hisab.colors.textTertiary, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

// ---- The first one -------------------------------------------------------------

private class Start(val name: String, val about: String, val type: AccountType, val sheet: Sheet.NewAccount)

private val STARTS = listOf(
    Start("Cash", AccountType.CASH.hint, AccountType.CASH, Sheet.NewAccount("Cash", AccountType.CASH)),
    Start("bKash", "Mobile wallet", AccountType.MOBILE_WALLET, Sheet.NewAccount("bKash", AccountType.MOBILE_WALLET)),
    Start("Nagad", "Mobile wallet", AccountType.MOBILE_WALLET, Sheet.NewAccount("Nagad", AccountType.MOBILE_WALLET)),
    Start("Bank", AccountType.BANK.hint, AccountType.BANK, Sheet.NewAccount(type = AccountType.BANK)),
    Start("Something else", "A card, savings, another currency…", AccountType.OTHER, Sheet.NewAccount()),
)

/** Before there is any account: what one is, and the usual ones to start with. */
@Composable
private fun FirstAccount() {
    val c = Hisab.colors
    val nav = LocalNav.current
    Column {
        EmptyState(
            Lucide.Wallet,
            "Add your first account",
            "Start with where your money is right now: a cash wallet, a bank account, bKash or Nagad. Say what it holds, and every transaction after that keeps it up to date.",
        )
        ListCard {
            STARTS.forEach { start ->
                HRow(
                    start.name,
                    subtitle = start.about,
                    subtitleLines = 2,
                    leading = { IconBadge(Lucide.ledger(start.type.iconKey), c.palette(defaultColor(start.type))) },
                    trailing = { Icon(Lucide.Plus, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(18.dp)) },
                    onClick = { nav.open(start.sheet) },
                )
            }
        }
    }
}
