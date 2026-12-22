package io.github.fr_ost.hisab.ui.sms

import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalNav
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.Sheet
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.rememberNotificationAccess
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the page's buttons do. The work goes on when the page is left, and what came of it is said wherever the person is by then. */
@Stable
internal class SmsActions(private val scope: CoroutineScope, val list: SmsList, private val notices: Notices) {
    fun run(what: suspend SmsList.() -> Told?): Job = scope.launch { list.what()?.let(::tell) }

    private fun tell(told: Told) {
        val undo = told.undo
        notices.show(told.text, told.detail, told.kind, if (undo != null) "Undo" else null) { if (undo != null) run { undo() } }
    }
}

/** What stands in the list, one under the other: a message, or what the ones after it have in common. */
@Immutable
private sealed interface Entry {
    data class Group(val title: String) : Entry
    data class Message(val message: ListedSms) : Entry
}

/** The results of the account and category sheets opened here; what follows is the message they were opened for, if any. */
internal const val OWN_MADE = "sms.own:"
internal const val OTHER_MADE = "sms.other:"
internal const val CATEGORY_MADE = "sms.category:"

/** Import from SMS: reading messages by itself, pasting them, and everything Hisab wants a word about before it is in the ledger. */
@Composable
fun SmsScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val book = LocalBook.current
    val notices = LocalNotices.current
    val list = remember(app) { app.desk.getOrPut("sms") { SmsList(app.repository, app.preferences) } as SmsList }
    val actions = remember(list, notices) { SmsActions(app.scope, list, notices) }
    val state by list.state.collectAsStateWithLifecycle()
    val waiting by app.repository.waiting.collectAsStateWithLifecycle()
    val access = rememberSmsAccess()
    val notifications = rememberNotificationAccess()
    // What is open over the page: "help", "senders", "skip", or something of one message ("edit:<its key>").
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(list, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { list.follow() } }

    val shared by app.sharedText.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        val text = shared ?: return@LaunchedEffect
        if (app.sharedText.compareAndSet(text, null)) actions.run { read(text, auto = true) }
    }

    val made = nav.results.keys.firstOrNull { it.startsWith("sms.") }
    LaunchedEffect(made) {
        val id = made?.let(nav.results::remove) ?: return@LaunchedEffect
        val message = made.substringAfter(':').ifEmpty { null }
        actions.run {
            when {
                made.startsWith(CATEGORY_MADE) -> message?.let { categoryMade(id, it) }
                else -> accountMade(id, message, other = made.startsWith(OTHER_MADE))
            }
        }
    }

    val nothing = state.messages.isEmpty() && waiting.isEmpty()
    val accountless = book.activeAccounts.isEmpty()
    val rows = remember(state.messages) {
        val (pasted, phones) = state.messages.partition { it.pasted }
        val groups = pasted.isNotEmpty() && phones.isNotEmpty()
        buildList {
            if (groups) add(Entry.Group("Pasted"))
            pasted.mapTo(this) { Entry.Message(it) }
            if (groups) add(Entry.Group("From this phone"))
            phones.mapTo(this) { Entry.Message(it) }
        }
    }
    // One account for one message: its card has the offer itself.
    val offers = state.accounts.size > 1 || state.accounts.any { it.messages > 1 } || accountless
    // The page's title and the cards above the list come first.
    val heading = 3 + (if (offers) 1 else 0)

    // A new reading: to the accounts it needs, else its first message, or the one that was on the list already.
    val page = rememberLazyListState()
    var shownTurn by rememberSaveable { mutableIntStateOf(state.turn) }
    LaunchedEffect(state.turn, state.messages.isEmpty()) {
        val earlier = state.turn <= shownTurn
        if (!earlier && state.messages.isEmpty()) return@LaunchedEffect
        shownTurn = state.turn
        if (earlier) return@LaunchedEffect
        val at = state.focus?.let { key -> rows.indexOfFirst { it is Entry.Message && it.message.key == key } } ?: -1
        page.animateScrollToItem(if (at >= 0) heading + 1 + at else if (offers) heading - 1 else heading)
    }

    val cards = remember(actions, nav) { SmsCardActions(actions, nav) { open = it } }
    fun newAccount(found: FoundAccount?) = nav.open(
        Sheet.NewAccount(found?.suggestion?.name.orEmpty(), found?.suggestion?.type, found?.currency, found?.suggestion?.openingBalance, found?.suggestion?.openingDate, resultKey = OWN_MADE),
    )

    Page("Import from SMS", subtitle = if (nothing) "Paste a transaction message from your bank or mobile wallet. Hisab reads the amount, bank, type, date and time, and adds it for you." else null, list = page) {
        // Without an account nothing can be added: that comes first, until there are messages to say which.
        if (accountless && nothing) item(key = "accounts") { SmsAccountsCard(state.accounts, first = true, actions, onReview = ::newAccount) }
        item(key = "reading") { SmsReadingCard(access, notifications, state.lastAdded, state.addedLately, slim = !nothing, onHelp = { open = "help" }, onSenders = { open = "senders" }) }
        item(key = "paste") { SmsPasteCard(actions, state.reading, roomy = nothing, prominent = access.on || !nothing) }
        if (offers && !nothing) item(key = "accounts") { SmsAccountsCard(state.accounts, first = accountless, actions, onReview = ::newAccount) }
        if (state.messages.isNotEmpty()) {
            item(key = "heading") { ListHeading(state, actions, onSkipAll = { open = "skip" }, onSenders = { open = "senders" }) }
            items(
                rows,
                key = { if (it is Entry.Message) it.message.key else (it as Entry.Group).title },
                contentType = { it::class },
            ) { row ->
                val motion = Modifier.animateItem(fadeInSpec = tween(180), placementSpec = tween(220), fadeOutSpec = tween(120))
                when (row) {
                    is Entry.Group -> GroupTitle(row.title, motion.padding(top = 4.dp))
                    is Entry.Message -> SmsCard(row.message, cards, motion)
                }
            }
        } else if (nothing && state.loaded) {
            item(key = "steps") { SmsStepsCard() }
        }
    }

    val message = open?.substringAfter(':', "")?.ifEmpty { null }?.let { key -> state.messages.firstOrNull { it.key == key } }
    val close = { open = null }

    // Of a message that has left the list there is nothing to show; right after a restart the list isn't there yet.
    @Composable
    fun Gone() = LaunchedEffect(state.loaded) { if (state.loaded) open = null }

    when (val what = open?.substringBefore(':')) {
        null -> Unit
        "help" -> SmsHelpSheet(close)
        "senders" -> SmsSendersSheet(actions, close)
        "skip" -> {
            val keys = state.messages.filter { !it.finished }.map { it.key }
            if (keys.isEmpty()) Gone() else ConfirmDialog(
                title = "Skip ${if (keys.size == 1) "this message" else "all ${keys.size} messages"}?",
                text = "Hisab takes them off this list and doesn't offer them again. Your ledger stays as it is.",
                confirm = if (keys.size == 1) "Skip" else "Skip all",
                onConfirm = { open = null; actions.run { skip(keys) } },
                onDismiss = close,
            )
        }
        else -> if (message == null) Gone() else SmsMessageSheet(what, message, cards, close)
    }
}

/** How many there are and what is left to do, what came of the last reading, and what can be done with all of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListHeading(state: SmsListState, actions: SmsActions, onSkipAll: () -> Unit, onSenders: () -> Unit) {
    val c = Hisab.colors
    val adding by actions.list.adding.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(start = 2.dp, top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.Bottom) {
                Text(if (state.toReview == 0) "All done" else "${state.toReview} to review", style = Hisab.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
                Text(Words.count(state.messages.size, "message"), style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(bottom = 2.dp))
            }
            ListMenu(canSkip = state.toReview > 0, onSkipAll, onSenders)
        }
        val progress = state.progress
        val said = when {
            progress != null && !state.loaded -> "Reading ${progress.done} of ${progress.total}"
            state.result != null -> state.result
            state.messages.any { !it.pasted && !it.finished } -> "Hisab couldn't add these on its own."
            else -> null
        }
        if (said != null) Text(said, style = Hisab.type.small, color = c.textSecondary, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val bulk = adding
        if (state.loaded && (state.ready.size > 1 || state.hasFinished) || bulk != null) {
            Buttons {
                if (bulk != null) {
                    HButton("Adding ${bulk.done + 1} of ${bulk.total}", {}, busy = true, compact = true)
                } else if (state.ready.size > 1) {
                    HButton("Add ${state.ready.size} ready", { actions.run { add(state.ready) } }, icon = Lucide.ListChecks, compact = true)
                }
                if (state.hasFinished) HButton("Clear finished", { actions.run { clearFinished() } }, kind = ButtonKind.SOFT, compact = true)
            }
        }
    }
}

@Composable
private fun ListMenu(canSkip: Boolean, onSkipAll: () -> Unit, onSenders: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        HIconButton(Lucide.EllipsisVertical, "More for this list", { open = true })
        SmsMenu(open, { open = false }) {
            if (canSkip) SmsMenuItem("Skip all", Lucide.SkipForward) { open = false; onSkipAll() }
            SmsMenuItem("Senders you ignore", Lucide.BellOff) { open = false; onSenders() }
        }
    }
}

@Composable
internal fun SmsMenu(open: Boolean, onDismiss: () -> Unit, items: @Composable () -> Unit) {
    DropdownMenu(open, onDismiss, containerColor = Hisab.colors.surface, shape = Hisab.control, border = BorderStroke(1.dp, Hisab.colors.border)) { items() }
}

@Composable
internal fun SmsMenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    val c = Hisab.colors
    DropdownMenuItem(
        text = { Text(text, style = Hisab.type.body, color = c.text) },
        onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null, tint = c.textSecondary) },
    )
}
