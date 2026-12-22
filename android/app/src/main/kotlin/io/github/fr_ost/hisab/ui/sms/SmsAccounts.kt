package io.github.fr_ost.hisab.ui.sms

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.defaultColor
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.iconKey
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HRow
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.theme.Hisab

/**
 * The accounts the messages are about and Hisab doesn't have: each added
 * with one tap, or looked over first. With no account at all (`first`) it is
 * where the page begins.
 */
@Composable
internal fun SmsAccountsCard(found: List<FoundAccount>, first: Boolean, actions: SmsActions, onReview: (FoundAccount?) -> Unit) {
    val c = Hisab.colors
    val book = LocalBook.current
    // Until the list knows the new account; only then is its line gone.
    var adding by remember(found) { mutableStateOf<String?>(null) }
    HCard(padding = PaddingValues(top = 16.dp, bottom = if (found.isEmpty() || first) 12.dp else 6.dp)) {
        CardTitle(
            if (first) "Add an account first" else "Accounts found in your messages",
            when {
                found.isEmpty() -> "Messages are recorded on the account they are about: your bKash, a bank account, a card. Hisab finds it by its name."
                first -> "Your messages are about these. Tap one to check it, or add it as it is."
                else -> "Add them, and their messages find where they belong. Tap one to check it first."
            },
            Modifier.padding(horizontal = 18.dp).padding(bottom = 4.dp),
        )
        found.forEach { account ->
            val suggestion = account.suggestion
            HRow(
                suggestion.name,
                subtitle = listOfNotNull(Words.count(account.messages, "message"), account.latestBalance?.let { "balance ${book.money(it, account.currency)}" }).joinToString(" · "),
                subtitleLines = 2,
                leading = { IconBadge(Lucide.ledger(suggestion.type.iconKey), c.palette(defaultColor(suggestion.type))) },
                trailing = {
                    HButton(
                        "Add",
                        {
                            adding = suggestion.name
                            actions.run { addAccount(suggestion, account.currency).also { if (it?.kind == NoticeKind.PROBLEM) adding = null } }
                        },
                        Modifier.semantics { contentDescription = "Add ${suggestion.name}" }, compact = true, busy = adding == suggestion.name, enabled = adding == null,
                    )
                },
                onClick = { onReview(account) },
            )
        }
        if (first) HButton(if (found.isEmpty()) "Add an account" else "Add another account", { onReview(null) }, Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp), kind = if (found.isEmpty()) ButtonKind.PRIMARY else ButtonKind.SECONDARY, icon = Lucide.Plus)
    }
}
