package io.github.fr_ost.hisab.ui.overview

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.delay

/** "Good morning, Nadia Rahman": morning from 5, afternoon from 12, evening from 17 and through the night. */
internal fun greeting(time: String?, name: String): String {
    val words = when (time?.take(2)?.toIntOrNull()) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    return if (name.isBlank()) words else "$words, ${name.trim()}"
}

/** Today's date over the greeting, which follows the clock while the page is open. */
@Composable
internal fun Greeting() {
    val c = Hisab.colors
    val book = LocalBook.current
    val repository = LocalApp.current.repository
    val owner = LocalLifecycleOwner.current
    var time by remember { mutableStateOf(repository.clock().time) }
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                time = repository.clock().time
                delay(60_000)
            }
        }
    }
    Text(Words.long(book.today), style = Hisab.type.small, color = c.textTertiary)
    Text(greeting(time, book.settings.displayName), style = Hisab.type.title.copy(lineBreak = LineBreak.Heading, hyphens = Hyphens.None), color = c.text, modifier = Modifier.semantics { heading() })
}
