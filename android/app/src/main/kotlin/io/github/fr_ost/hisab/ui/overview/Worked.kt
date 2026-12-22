package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.phone.CrashLog
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.EmptyState
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A page and its figures, which are worked out from the ledger away from the
 * screen's own thread, again whenever `keys` change. Nothing shows for the
 * first moment; after that the last figures stay until the next are ready,
 * so nothing flickers. They also stay on the app's desk: opened again or
 * turned, the page has them at once and keeps its place (when they still
 * `fit`). Figures that can't be worked out are said on the page itself: an
 * error here would otherwise close Hisab each time it opens.
 */
@Composable
internal fun <T : Any> Worked(title: String, vararg keys: Any?, fit: (T) -> Boolean, work: () -> T, page: @Composable (T) -> Unit) {
    val desk = LocalApp.current.desk
    val place = "figures: $title"
    @Suppress("UNCHECKED_CAST")
    var figures by remember { mutableStateOf((desk[place] as T?)?.takeIf(fit)) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(work)
    LaunchedEffect(tries, *keys) {
        val worked = withContext(Dispatchers.Default) { runCatching { latest() } }
        worked.onSuccess {
            desk[place] = it
            figures = it
        }
        failure = worked.exceptionOrNull()
    }
    val now = figures
    val failed = failure
    if (failed != null) CouldNotLoad(title, failed) { tries++ } else if (now != null) page(now)
}

/** What to do, and enough in small print that a picture of the screen shows the cause. */
@Composable
private fun CouldNotLoad(title: String, error: Throwable, again: () -> Unit) {
    // Without its indents, which only make long lines break in odd places.
    val details = remember(error) { CrashLog.describe(error).lines().joinToString("\n") { it.trim() } }
    Page(title) {
        item("failed") {
            HCard {
                EmptyState(
                    Lucide.TriangleAlert, "This page couldn't load", "Your data is safe, and the other pages still work. Try again; if it keeps happening, pass on what is written below.",
                    action = { HButton("Try again", again, kind = ButtonKind.SECONDARY, icon = Lucide.RefreshCw, compact = true) },
                )
                SelectionContainer(Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(details, style = Hisab.type.small, color = Hisab.colors.textTertiary) }
            }
        }
    }
}
