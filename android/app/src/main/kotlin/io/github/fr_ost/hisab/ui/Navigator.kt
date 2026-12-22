package io.github.fr_ost.hisab.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.ui.icons.Lucide
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The tabs along the bottom, on every page. */
enum class Tab(val title: String, val icon: ImageVector) {
    OVERVIEW("Overview", Lucide.House),
    ACTIVITY("Activity", Lucide.ArrowLeftRight),
    ACCOUNTS("Accounts", Lucide.Wallet),
    MORE("More", Lucide.Ellipsis),
}

/** A page. What it needs to show comes with it, so it can be opened again as it was. */
@Serializable
sealed interface Screen {
    @Serializable data object Overview : Screen
    /** The transactions; with a filter it opens on what a figure elsewhere is made of. */
    @Serializable data class Activity(val filter: EntryFilter = EntryFilter()) : Screen
    @Serializable data object Accounts : Screen
    @Serializable data object More : Screen
    @Serializable data class Account(val id: String) : Screen
    @Serializable data class Budgets(val month: String? = null) : Screen
    @Serializable data object Recurring : Screen
    /** `period`: "2026-09" or "2026"; null is this month. */
    @Serializable data class Reports(val period: String? = null) : Screen
    @Serializable data object Categories : Screen
    @Serializable data object Rates : Screen
    @Serializable data object Sms : Screen
    @Serializable data object Settings : Screen
    @Serializable data object Lock : Screen
    @Serializable data object Backup : Screen
    @Serializable data object Privacy : Screen
    @Serializable data object Licences : Screen
}

/** What slides up over a page: a form, or the details of one thing. */
@Serializable
sealed interface Sheet {
    @Serializable data class NewEntry(val type: EntryType = EntryType.EXPENSE, val accountId: String? = null, val date: String? = null) : Sheet
    @Serializable data class EditEntry(val id: String) : Sheet
    /** "Add again": a new entry that starts as this one. */
    @Serializable data class AgainEntry(val id: String) : Sheet
    /** `resultKey`: whoever asked gets the new account's id under it (Navigator.results); without one its page opens. */
    @Serializable data class NewAccount(val name: String = "", val type: AccountType? = null, val currency: String? = null, val opening: Long? = null, val openingDate: String? = null, val resultKey: String? = null) : Sheet
    @Serializable data class EditAccount(val id: String) : Sheet
    @Serializable data class UpdateBalance(val accountId: String) : Sheet
    @Serializable data class NewCategory(val kind: CategoryKind = CategoryKind.EXPENSE, val resultKey: String? = null) : Sheet
    @Serializable data class EditCategory(val id: String) : Sheet
    @Serializable data class EditBudget(val scope: ExpenseScope, val month: String) : Sheet
    /** `like`: an entry to repeat, or none. */
    @Serializable data class NewRecurring(val like: String? = null) : Sheet
    @Serializable data class EditRecurring(val id: String) : Sheet
    @Serializable data class EditRate(val currency: String) : Sheet
}

@Serializable
data class Place(val id: Int, val screen: Screen)

@Serializable
data class OpenSheet(val id: Int, val sheet: Sheet)

/** Where the person is: a tab, the pages opened on each tab, and the sheets over them. */
@Serializable
data class NavState(
    val tab: Tab = Tab.OVERVIEW,
    val stacks: Map<Tab, List<Place>> = mapOf(
        Tab.OVERVIEW to listOf(Place(1, Screen.Overview)),
        Tab.ACTIVITY to listOf(Place(2, Screen.Activity())),
        Tab.ACCOUNTS to listOf(Place(3, Screen.Accounts)),
        Tab.MORE to listOf(Place(4, Screen.More)),
    ),
    val sheets: List<OpenSheet> = emptyList(),
    val lastId: Int = 4,
)

@Stable
class Navigator(initial: NavState = NavState()) {
    var state by mutableStateOf(initial)
        private set

    val tab: Tab get() = state.tab
    val place: Place get() = state.stacks.getValue(state.tab).last()
    val sheets: List<OpenSheet> get() = state.sheets
    val isRoot: Boolean get() = state.stacks.getValue(state.tab).size == 1

    /** The first page there is: Back leaves the app from here. */
    val atStart: Boolean get() = isRoot && state.tab == Tab.OVERVIEW

    /** Turned up by a tap on the tab that is open already: its page goes to the top. */
    var toTop by mutableStateOf(0)
        private set

    /** What a sheet made, for whoever opened it (the id of a new account), by the key they gave. */
    val results = mutableStateMapOf<String, String>()

    /** Told which pages are gone, so what they remembered goes too. */
    var onGone: (Place) -> Unit = {}

    fun open(screen: Screen) {
        // A second tap while the page is already opening.
        if (place.screen == screen) return
        val id = state.lastId + 1
        state = state.copy(stacks = state.stacks + (tab to state.stacks.getValue(tab) + Place(id, screen)), lastId = id)
    }

    fun open(sheet: Sheet) {
        if (sheets.lastOrNull()?.sheet == sheet) return
        val id = state.lastId + 1
        state = state.copy(sheets = sheets + OpenSheet(id, sheet), lastId = id)
    }

    fun close(sheet: OpenSheet) {
        state = state.copy(sheets = sheets.filterNot { it.id == sheet.id })
    }

    fun closeSheets() {
        state = state.copy(sheets = emptyList())
    }

    /** One page back; from another tab's first page, to Overview. */
    fun back() {
        val stack = state.stacks.getValue(tab)
        when {
            stack.size > 1 -> {
                state = state.copy(stacks = state.stacks + (tab to stack.dropLast(1)))
                onGone(stack.last())
            }
            tab != Tab.OVERVIEW -> state = state.copy(tab = Tab.OVERVIEW)
        }
    }

    /** To a tab, as it was left; tapped again, back to its first page and then to the top of it. */
    fun select(to: Tab) {
        if (to != tab) {
            state = state.copy(tab = to)
            return
        }
        val stack = state.stacks.getValue(to)
        if (stack.size == 1) {
            toTop++
        } else {
            state = state.copy(stacks = state.stacks + (to to stack.take(1)))
            stack.drop(1).forEach(onGone)
        }
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            // Not "type", the usual word for which page or sheet it is: some have a `type` of their own, and saving those would throw.
            classDiscriminator = "is"
        }
        val Saver: Saver<Navigator, String> = Saver(
            save = { json.encodeToString(it.state) },
            // What an earlier version saved may not fit any more: start on Overview then.
            restore = { saved -> Navigator(runCatching { json.decodeFromString<NavState>(saved) }.getOrDefault(NavState())) },
        )
    }
}

@Composable
fun rememberNavigator(): Navigator = rememberSaveable(saver = Navigator.Saver) { Navigator() }

val LocalNav = staticCompositionLocalOf<Navigator> { error("No navigator") }
