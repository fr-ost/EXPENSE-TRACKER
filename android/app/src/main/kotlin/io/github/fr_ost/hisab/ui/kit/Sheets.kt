@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.fr_ost.hisab.ui.kit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.launch

/** How many open sheets hold something typed and not saved, so the app can ask before it closes them by itself. */
class UnsavedSheets {
    var count by mutableIntStateOf(0)
}

val LocalUnsavedSheets = staticCompositionLocalOf { UnsavedSheets() }

/** Scrolling the content never drags the sheet away: only its handle and title do. */
private val KeepScrollInside = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

/**
 * A sheet from the bottom of the screen. Its title and `footer` stay put
 * while the content scrolls, and the footer rides above the keyboard, so the
 * button that saves is always in reach (on a very low screen, a phone held
 * sideways, all of it scrolls). `onClose` is called once it has slid away;
 * content gets a `close` that slides it away. With `unsaved`, a tap outside,
 * Back, the handle and the X ask before what was typed is lost.
 */
@Composable
fun HSheet(
    title: String?,
    onClose: () -> Unit,
    subtitle: String? = null,
    scrolls: Boolean = true,
    unsaved: Boolean = false,
    footer: (@Composable RowScope.(close: () -> Unit) -> Unit)? = null,
    actions: (@Composable RowScope.(close: () -> Unit) -> Unit)? = null,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val c = Hisab.colors
    val scope = rememberCoroutineScope()
    val guarded by rememberUpdatedState(unsaved)
    var leaving by remember { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    // The same function for the sheet's whole life: a new one would start its state afresh.
    val mayHide = remember {
        { value: SheetValue ->
            val stays = value == SheetValue.Hidden && guarded && !leaving
            if (stays) asking = true
            !stays
        }
    }
    val state = rememberBottomSheetState(SheetValue.Hidden, remember { setOf(SheetValue.Hidden, SheetValue.Expanded) }, mayHide)
    val close: () -> Unit = {
        leaving = true
        scope.launch { state.hide() }.invokeOnCompletion { onClose() }
    }
    val askToClose: () -> Unit = { if (unsaved) asking = true else close() }

    val open = LocalUnsavedSheets.current
    DisposableEffect(unsaved, open) {
        if (unsaved) open.count++
        onDispose { if (unsaved) open.count-- }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!state.isVisible) onClose() },
        modifier = Modifier.statusBarsPadding().padding(top = 10.dp),
        sheetState = state,
        sheetMaxWidth = 640.dp,
        shape = Hisab.sheet,
        containerColor = if (c.isDark) c.surfaceSubtle else c.surface,
        contentColor = c.text,
        scrimColor = if (c.isDark) Color.Black.copy(alpha = 0.6f) else c.text.copy(alpha = 0.32f),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(c.borderStrong)) },
        contentWindowInsets = { WindowInsets(0) },
        // While something is typed Back asks (below), without the sheet shrinking first.
        properties = remember(unsaved) { ModalBottomSheetProperties(shouldDismissOnBackPress = !unsaved) },
    ) {
        BackHandler(enabled = unsaved) { asking = true }
        val low = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
        Box(contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.imePadding().then(if (low && scrolls) Modifier.nestedScroll(KeepScrollInside).verticalScroll(rememberScrollState()) else Modifier)) {
                if (title != null) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, style = Hisab.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
                            if (subtitle != null) Text(subtitle, style = Hisab.type.small, color = c.textTertiary)
                        }
                        actions?.invoke(this, close)
                        HIconButton(Lucide.X, "Close", askToClose, size = 36.dp, back = c.surfaceMuted)
                    }
                }
                val body = Modifier.then(if (low && scrolls) Modifier else Modifier.weight(1f, fill = false)).fillMaxWidth()
                when {
                    !scrolls -> Column(body.nestedScroll(KeepScrollInside)) { content(close) }
                    low -> Column(body.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)) { content(close) }
                    else -> Column(body.nestedScroll(KeepScrollInside).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)) { content(close) }
                }
                if (footer != null) {
                    Hairline()
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { footer(close) }
                } else {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
            // Said while the sheet stays open; the page shows it otherwise.
            if (!leaving) NoticeHost(Modifier.imePadding().navigationBarsPadding().padding(bottom = if (footer != null) 60.dp else 0.dp))
        }
        if (asking) {
            ConfirmDialog(
                title = "Discard what you typed?",
                text = "It isn't saved yet.",
                confirm = "Discard",
                cancel = "Keep editing",
                onConfirm = { asking = false; close() },
                onDismiss = { asking = false },
            )
        }
    }
}

/** One thing to choose in a `PickSheet`. */
data class Pick<T>(val value: T, val title: String, val subtitle: String? = null, val detail: String? = null, val leading: (@Composable () -> Unit)? = null)

/** Choose one of a list; a long list can be searched. `extra` is a last row for something new ("Add an account"). */
@Composable
fun <T> PickSheet(title: String, options: List<Pick<T>>, selected: T?, onPick: (T) -> Unit, onClose: () -> Unit, subtitle: String? = null, extra: Pair<String, () -> Unit>? = null) {
    val c = Hisab.colors
    var query by rememberSaveable { mutableStateOf("") }
    val words = query.trim()
    val shown = if (words.isEmpty()) options else options.filter { it.title.contains(words, ignoreCase = true) || it.subtitle?.contains(words, ignoreCase = true) == true }
    HSheet(title, onClose, subtitle = subtitle, scrolls = false) { close ->
        if (options.size > 12) {
            TextInput(query, { query = it }, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp), placeholder = "Search", icon = Lucide.Search)
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(shown) { option ->
                PickRow(option.title, option.value == selected, { onPick(option.value); close() }, subtitle = option.subtitle, detail = option.detail, leading = option.leading)
            }
            if (shown.isEmpty()) item { Text("Nothing matches “$words”.", style = Hisab.type.body, color = c.textTertiary, modifier = Modifier.padding(20.dp)) }
            if (extra != null) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { extra.second(); close() }.heightIn(min = 54.dp).padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Lucide.Plus, contentDescription = null, tint = c.accentText, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(extra.first, style = Hisab.type.bodyStrong, color = c.accentText)
                    }
                }
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

/** One choice in a list, with a check mark when it is the one. */
@Composable
fun PickRow(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, subtitle: String? = null, detail: String? = null, leading: (@Composable () -> Unit)? = null) {
    val c = Hisab.colors
    Row(
        modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.bodyStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = Hisab.type.small, color = c.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (detail != null) {
            Spacer(Modifier.width(10.dp))
            Text(detail, style = Hisab.type.smallAmount, color = c.textTertiary, maxLines = 1)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Lucide.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
        }
    }
}

/** "Are you sure?", saying what happens. `extra` goes under the words: a choice, a field. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = true,
    busy: Boolean = false,
    enabled: Boolean = true,
    cancel: String = "Cancel",
    icon: ImageVector? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = Hisab.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = if (icon != null) ({ Icon(icon, contentDescription = null, tint = if (danger) c.negativeText else c.textSecondary, modifier = Modifier.size(22.dp)) }) else null,
        title = { Text(title, style = Hisab.type.heading, color = c.text) },
        text = {
            // Long words at a large text size scroll; the buttons stay.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(text, style = Hisab.type.body, color = c.textSecondary)
                if (extra != null) {
                    Gap(14)
                    extra()
                }
            }
        },
        confirmButton = { HButton(confirm, onConfirm, kind = if (danger) ButtonKind.DANGER else ButtonKind.PRIMARY, compact = true, busy = busy, enabled = enabled) },
        dismissButton = { HButton(cancel, onDismiss, kind = ButtonKind.GHOST, compact = true) },
        containerColor = c.surface,
        shape = Hisab.card,
    )
}
