package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.EditError
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// What the forms for accounts, categories and rates share.

/** Keeps a form as text while the phone is turned, or while Android has the app's memory back. */
internal inline fun <reified T : Any> formSaver(): Saver<T, String> = Saver(
    save = { Json.encodeToString(it) },
    restore = { saved -> runCatching { Json.decodeFromString<T>(saved) }.getOrNull() },
)

/** What is wrong with a form, by field, and where its fields are: the first one with a problem comes into view. */
@Stable
internal class Problems(shown: Map<String, String> = emptyMap()) {
    var found by mutableStateOf(shown)
        private set
    private val places = LinkedHashMap<String, BringIntoViewRequester>()
    private var tries by mutableIntStateOf(0)

    operator fun get(field: String): String? = found[field]

    fun show(problems: Map<String, String>) {
        found = problems
        tries++
    }

    /** A field was changed: what was wrong with it no longer stands. */
    fun drop(vararg fields: String) {
        if (fields.any { it in found }) found = found - fields.toSet()
    }

    /** Marks where a field is; fields come into view in the order they are first drawn. */
    fun place(field: String): Modifier = Modifier.bringIntoViewRequester(places.getOrPut(field) { BringIntoViewRequester() })

    @Composable
    fun Follow() {
        LaunchedEffect(tries) {
            if (tries == 0) return@LaunchedEffect
            // Once the words under the field are there too.
            withFrameNanos { }
            places.entries.firstOrNull { it.key in found }?.value?.bringIntoView()
        }
    }
}

private val ProblemsSaver = Saver<Problems, String>(
    save = { Json.encodeToString(it.found) },
    restore = { saved -> Problems(runCatching { Json.decodeFromString<Map<String, String>>(saved) }.getOrDefault(emptyMap())) },
)

/** The form's problems, still said after the phone is turned; `Follow` scrolls to them. */
@Composable
internal fun rememberProblems(): Problems = rememberSaveable(saver = ProblemsSaver) { Problems() }.also { it.Follow() }

/**
 * Everything the ledger's rules have against a form, not only the first
 * thing: `check` is asked again with each refused field put right
 * (`mend` gives the input back with a harmless value there).
 */
internal fun <T> refusals(input: T, mend: (T, field: String) -> T?, check: (T) -> Unit): Map<String, String> {
    val found = LinkedHashMap<String, String>()
    var trying = input
    while (true) {
        try {
            check(trying)
            return found
        } catch (e: EditError) {
            val field = e.field ?: ""
            if (field in found) return found
            found[field] = e.message.orEmpty()
            trying = mend(trying, field) ?: return found
        }
    }
}

/** A field that can't be changed any more, and why. */
@Composable
internal fun FixedInput(label: String, value: String, why: String, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, style = Hisab.type.label, color = c.text, modifier = Modifier.padding(bottom = 6.dp))
        Row(
            Modifier.fillMaxWidth().clip(Hisab.control).background(c.surfaceMuted).framed().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, style = Hisab.type.body, color = c.textSecondary, modifier = Modifier.weight(1f))
            Icon(Lucide.LockKeyhole, contentDescription = null, tint = c.textTertiary, modifier = Modifier.padding(start = 10.dp).size(15.dp))
        }
        Text(why, style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 5.dp))
    }
}

/** A name, beside the badge it will have. */
@Composable
internal fun NameInput(value: String, onValueChange: (String) -> Unit, badge: @Composable () -> Unit, placeholder: String, error: String?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Text("Name", style = Hisab.type.label, color = Hisab.colors.text, modifier = Modifier.padding(bottom = 6.dp).clearAndSetSemantics { })
        Row {
            badge()
            Spacer(Modifier.width(10.dp))
            TextInput(value, onValueChange, Modifier.weight(1f).semantics { contentDescription = "Name" }, placeholder = placeholder, error = error)
        }
    }
}

/** Two fields side by side, or under each other where they would be cramped (a narrow phone, large letters). */
@Composable
internal fun FieldPair(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 260.dp * LocalDensity.current.fontScale) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { first() }
                Box(Modifier.weight(1f)) { second() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                first()
                second()
            }
        }
    }
}
