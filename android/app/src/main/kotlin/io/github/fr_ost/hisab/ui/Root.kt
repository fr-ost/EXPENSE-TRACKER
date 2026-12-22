package io.github.fr_ost.hisab.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Synced
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.data.Undo
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.about.CrashReport
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.LocalGrouping
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.LocalUnsavedSheets
import io.github.fr_ost.hisab.ui.kit.NoticeHost
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.NoticeTimer
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.kit.UnsavedSheets
import io.github.fr_ost.hisab.ui.lock.LockScreen
import io.github.fr_ost.hisab.ui.sms.SmsAccess
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.welcome.WelcomeScreen

/** The app's parts (its ledger, preferences, backups, lock), for every screen. */
val LocalApp = staticCompositionLocalOf<HisabApplication> { error("No app") }

/** The ledger as it is now: balances, totals and names. */
val LocalBook = compositionLocalOf<Book> { error("No ledger") }

/** How a screen changes the ledger: the change is saved, said, and can be taken back. */
@Stable
class Changes(private val app: HisabApplication, private val notices: Notices) {
    /**
     * Make a change with the ledger's rules. Done: `said` shows, with Undo
     * (unless `undo` is false). Refused: nothing has changed, and why comes
     * back for a form to show beside its field — or shows as a message with
     * `tell`, where there is no form.
     */
    fun make(said: String?, detail: String? = null, undo: Boolean = true, tell: Boolean = false, change: (LedgerData) -> List<Synced>): Outcome.Refused? =
        say(app.repository.edit(change), said, detail, undo, tell)

    /** The same for a change that is made already. */
    fun say(outcome: Outcome, said: String?, detail: String? = null, undo: Boolean = true, tell: Boolean = false): Outcome.Refused? = when (outcome) {
        is Outcome.Refused -> outcome.also { if (tell) notices.problem(it.message) }
        is Outcome.Done -> {
            // A second tap on the same button changes nothing: what was said of the first stays, with the Undo that works.
            if (said != null && outcome.undo.before.isNotEmpty()) notices.show(said, detail, action = if (undo) "Undo" else null) { takeBack(outcome.undo) }
            null
        }
    }

    fun takeBack(undo: Undo) {
        when (val outcome = app.repository.undo(undo)) {
            is Outcome.Refused -> notices.problem(outcome.message)
            is Outcome.Done -> notices.show("Undone", kind = NoticeKind.INFO)
        }
    }
}

val LocalChanges = staticCompositionLocalOf<Changes> { error("No changes") }

/** The whole app: the lock, the first start, or its pages. */
@Composable
fun HisabRoot(app: HisabApplication) {
    val book by app.repository.book.collectAsStateWithLifecycle()
    val problem by app.repository.problem.collectAsStateWithLifecycle()
    // Always followed, also while Hisab is out of sight: the first picture on coming back is the lock.
    val locked by app.lock.locked.collectAsState()
    val welcoming by app.preferences.welcoming.flow.collectAsStateWithLifecycle()
    // What was open, typed or scrolled is kept while the lock covers it.
    val kept = rememberSaveableStateHolder()
    // Not with the window: an Undo is still there when the phone is turned, and what takes a while is said in the window that is there by then.
    val notices = remember { (app.desk.getOrPut("notices") { Notices() } as Notices).apply { turned() } }
    val recent by SmsReading.recent.collectAsStateWithLifecycle()
    LaunchedEffect(recent) {
        val it = recent ?: return@LaunchedEffect
        SmsReading.toldRecent()
        SmsAccess.say(it, notices)
    }

    CompositionLocalProvider(LocalApp provides app, LocalNotices provides notices) {
        Box(Modifier.fillMaxSize().background(Hisab.colors.canvas)) {
            val now = book
            when {
                problem != null -> StorageProblem(problem.orEmpty()) { app.repository.open() }
                now == null -> Unit // a moment, on the same background as the start picture
                locked -> LockScreen()
                else -> CompositionLocalProvider(LocalBook provides now, LocalGrouping provides now.settings.numberFormat) {
                    if (welcoming || now.all.isEmpty()) {
                        // What was just said of what is gone now, and its Undo, went with it.
                        LaunchedEffect(Unit) { notices.current?.let(notices::dismiss) }
                        kept.SaveableStateProvider("welcome") { WelcomeScreen() }
                        // Everything was erased: the app opens afresh after this, not on the page it was erased from.
                        LaunchedEffect(Unit) { kept.removeState("app") }
                    } else {
                        kept.SaveableStateProvider("app") { HisabApp(app, notices) }
                    }
                    CrashReport()
                }
            }
        }
    }
}

@Composable
private fun StorageProblem(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        EmptyState(
            Lucide.HardDrive,
            "Hisab can't read its records",
            "This phone's storage may be full. Make some room, then try again. Nothing has been deleted. ($message)",
            action = { HButton("Try again", onRetry, icon = Lucide.RefreshCw) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HisabApp(app: HisabApplication, notices: Notices) {
    val nav = rememberNavigator()
    val pages = rememberSaveableStateHolder()
    SideEffect { nav.onGone = { pages.removeState(it.id) } }
    val unsaved = remember { UnsavedSheets() }
    val changes = remember { Changes(app, notices) }
    NoticeTimer(notices)
    BackHandler(enabled = !nav.atStart) { nav.back() }

    CompositionLocalProvider(LocalNav provides nav, LocalUnsavedSheets provides unsaved, LocalChanges provides changes) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Box(Modifier.weight(1f)) {
                val rise = with(LocalDensity.current) { 6.dp.roundToPx() }
                AnimatedContent(
                    targetState = nav.place,
                    modifier = Modifier.fillMaxSize(),
                    contentKey = { it.id },
                    transitionSpec = { (fadeIn(tween(220)) + slideInVertically(tween(280)) { rise }) togetherWith fadeOut(tween(90)) },
                    label = "page",
                ) { place ->
                    pages.SaveableStateProvider(place.id) {
                        CompositionLocalProvider(LocalIsRoot provides (place.id <= Tab.entries.size)) { ScreenContent(place.screen) }
                    }
                }
                NoticeHost(Modifier.align(Alignment.BottomCenter))
            }
            // The keyboard needs the room more.
            if (!WindowInsets.isImeVisible) TabBar(nav)
        }
        nav.sheets.forEach { open -> key(open.id) { SheetContent(open.sheet) { nav.close(open) } } }
        OpenFromOutside(app, nav, notices, unsaved)
        CaughtUp(nav, notices)
    }
}

/** Messages that came while Hisab couldn't run have just been added: say so, once. */
@Composable
private fun CaughtUp(nav: Navigator, notices: Notices) {
    val summary by SmsReading.caughtUp.collectAsStateWithLifecycle()
    LaunchedEffect(summary) {
        val it = summary ?: return@LaunchedEffect
        SmsReading.told()
        val said = if (it.added > 0) "Added ${Words.count(it.added, "transaction")} from SMS" else "Updated ${Words.count(it.balances, "balance")} from SMS"
        notices.show(said, "They came while Hisab was closed.", action = "See", lasts = false) { nav.select(if (it.added > 0) Tab.ACTIVITY else Tab.ACCOUNTS) }
    }
}

/** A notification, a shortcut, the widget or another app asked for something. */
@Composable
private fun OpenFromOutside(app: HisabApplication, nav: Navigator, notices: Notices, unsaved: UnsavedSheets) {
    val wanted by app.opens.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf<String?>(null) }

    fun go(open: String) {
        nav.closeSheets()
        when (open) {
            "overview" -> nav.select(Tab.OVERVIEW)
            "activity" -> nav.select(Tab.ACTIVITY)
            "accounts" -> nav.select(Tab.ACCOUNTS)
            "new" -> nav.open(Sheet.NewEntry())
            "sms" -> nav.open(Screen.Sms)
            "budgets" -> nav.open(Screen.Budgets())
            "reports" -> nav.open(Screen.Reports())
            "backup" -> nav.open(Screen.Backup)
            else -> open.removePrefix("entry:").takeIf { it != open }?.let { id ->
                if (app.repository.data.value?.transactions?.any { it.id == id && !it.deleted } == true) nav.open(Sheet.EditEntry(id)) else notices.show("That transaction was deleted.", kind = NoticeKind.INFO)
            }
        }
    }

    LaunchedEffect(wanted) {
        val open = wanted ?: return@LaunchedEffect
        app.opens.value = null
        if (unsaved.count > 0) asking = open else go(open)
    }
    asking?.let { open ->
        ConfirmDialog(
            title = "Discard what you typed?",
            text = "It isn't saved yet.",
            confirm = "Discard",
            cancel = "Keep editing",
            onConfirm = { asking = null; go(open) },
            onDismiss = { asking = null },
        )
    }
}

/** Hide the amounts, and lock now: at the top of every tab's first page. */
@Composable
fun RowScope.StandardActions() {
    val app = LocalApp.current
    val hidden by app.preferences.hideAmounts.flow.collectAsStateWithLifecycle()
    val lock by app.lock.methods.collectAsStateWithLifecycle()
    HIconButton(if (hidden) Lucide.EyeOff else Lucide.Eye, if (hidden) "Show amounts" else "Hide amounts", { app.preferences.hideAmounts.value = !hidden })
    if (lock != AppLock.Method.NONE) HIconButton(Lucide.LockKeyhole, "Lock now", { app.lock.lockNow() })
}

@Composable
private fun TabBar(nav: Navigator) {
    val c = Hisab.colors
    val waiting by LocalApp.current.repository.waiting.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    // Larger letters than these don't fit under the icons.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.2f))) {
        Column(Modifier.fillMaxWidth().background(c.canvas), horizontalAlignment = Alignment.CenterHorizontally) {
            Hairline()
            Row(Modifier.navigationBarsPadding().widthIn(max = 640.dp).fillMaxWidth().height(62.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TabItem(nav, Tab.OVERVIEW)
                TabItem(nav, Tab.ACTIVITY)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(50.dp)
                            .shadow(5.dp, CircleShape)
                            .clip(CircleShape)
                            .background(c.ink)
                            .clickable(role = Role.Button) { nav.open(Sheet.NewEntry()) }
                            .semantics { contentDescription = "New transaction" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Lucide.Plus, contentDescription = null, tint = c.onInk, modifier = Modifier.size(24.dp)) }
                }
                TabItem(nav, Tab.ACCOUNTS)
                TabItem(nav, Tab.MORE, dot = waiting.isNotEmpty())
            }
        }
    }
}

@Composable
private fun RowScope.TabItem(nav: Navigator, tab: Tab, dot: Boolean = false) {
    val c = Hisab.colors
    val on = nav.tab == tab
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(selected = on, interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = 36.dp), role = Role.Tab) { nav.select(tab) }
            .semantics { if (dot) stateDescription = "Messages waiting" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(tab.icon, contentDescription = null, tint = if (on) c.text else c.textTertiary, modifier = Modifier.size(22.dp))
            if (dot) {
                Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-3).dp).size(10.dp).clip(CircleShape).background(c.canvas).padding(1.5.dp).clip(CircleShape).background(c.accent))
            }
        }
        Text(tab.title, style = Hisab.type.tab, color = if (on) c.text else c.textTertiary, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
    }
}
