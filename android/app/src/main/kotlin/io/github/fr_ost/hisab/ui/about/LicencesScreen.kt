package io.github.fr_ost.hisab.ui.about

import androidx.annotation.RawRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.HRow
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A licence and its full text, as its owners publish it (res/raw). */
enum class Licence(val title: String, @param:RawRes val text: Int) {
    OFL("SIL Open Font License 1.1", R.raw.licence_geist),
    ISC("ISC License, and MIT License for Feather's icons", R.raw.licence_lucide),
    APACHE("Apache License 2.0", R.raw.licence_apache),
}

/** Something of others that is in Hisab as it is installed: from app/build.gradle.kts and what that brings with it. */
private class Part(val name: String, val what: String, val owner: String, val licence: Licence)

private val PARTS = listOf(
    Part("Geist", "The letters and figures", "Vercel, in collaboration with basement.studio", Licence.OFL),
    Part("Lucide", "The icons, some of them from Feather", "Lucide Icons and Contributors, Cole Bemis", Licence.ISC),
    Part("Jetpack Compose and Material 3", "What the screens are drawn with", "The Android Open Source Project", Licence.APACHE),
    Part("AndroidX", "Activity, Biometric, Core, Fragment, Lifecycle and the parts they need", "The Android Open Source Project", Licence.APACHE),
    Part("Kotlin", "The language Hisab is written in", "JetBrains and the Kotlin contributors", Licence.APACHE),
    Part("kotlinx.coroutines", "Work away from the screen", "JetBrains and the Kotlin contributors", Licence.APACHE),
    Part("kotlinx.serialization", "Reading and writing backup files", "JetBrains and the Kotlin contributors", Licence.APACHE),
    Part("JetBrains annotations, JSpecify, ListenableFuture", "Small parts the others need", "JetBrains, the JSpecify Authors, the Guava Authors", Licence.APACHE),
)

/** The parts Hisab is made of that others wrote, and what they ask in return. */
@Composable
fun LicencesScreen() {
    val c = Hisab.colors
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    Page("Licences") {
        item(key = "intro") {
            Text("Hisab is made with these parts, which others share with everyone. Tap one to read its licence.", style = Hisab.type.body, color = c.textSecondary)
        }
        item(key = "parts") {
            ListCard {
                PARTS.forEachIndexed { index, part ->
                    if (index > 0) Hairline(inset = 18.dp)
                    HRow(
                        part.name,
                        subtitle = "${part.what}\n${part.licence.title}",
                        subtitleLines = 8,
                        trailing = { Icon(Lucide.ChevronRight, contentDescription = null, tint = c.textQuaternary, modifier = Modifier.size(18.dp)) },
                        onClick = { open = index },
                    )
                }
            }
        }
    }
    open?.let { index -> PARTS.getOrNull(index)?.let { LicenceSheet(it) { open = null } } }
}

@Composable
private fun LicenceSheet(part: Part, onClose: () -> Unit) {
    val app = LocalApp.current
    val paragraphs by produceState(emptyList<Paragraph>(), part) {
        value = withContext(Dispatchers.IO) { paragraphs(app.resources.openRawResource(part.licence.text).use { it.readBytes() }.toString(Charsets.UTF_8)) }
    }
    HSheet(part.name, onClose, subtitle = "By ${part.owner}. ${part.licence.title}.", scrolls = false) {
        SelectionContainer(Modifier.weight(1f, fill = false)) {
            LazyColumn(Modifier.fillMaxWidth()) {
                items(paragraphs) {
                    Text(
                        it.text,
                        style = if (it.heading) Hisab.type.smallStrong else Hisab.type.small,
                        color = if (it.heading) Hisab.colors.text else Hisab.colors.textSecondary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = if (it.heading) 14.dp else 5.dp, bottom = 5.dp).then(if (it.heading) Modifier.semantics { heading() } else Modifier),
                    )
                }
                item { Column(Modifier.padding(bottom = 16.dp)) {} }
            }
        }
    }
}

/** A paragraph of a licence's text, or a heading in it. */
class Paragraph(val text: String, val heading: Boolean)

/**
 * A licence's text for a narrow screen: the lines of a paragraph, broken for a
 * wide page, are joined again and lines of dashes left out. The words stay as
 * they are.
 */
fun paragraphs(text: String): List<Paragraph> = text.replace("\r\n", "\n").split(Regex("\n\\s*\n")).flatMap { block ->
    val lines = block.lines().map { it.trim() }.filter { line -> line.isNotEmpty() && !line.all { it == '-' } }
    // "PREAMBLE", right over the text it is for.
    val first = lines.firstOrNull().orEmpty()
    val heading = first.length < 60 && first.none { it.isLowerCase() } && first.any { it.isLetter() } && first.last() !in ".,"
    when {
        lines.isEmpty() -> emptyList()
        heading && lines.size > 1 -> listOf(Paragraph(first, heading = true), Paragraph(lines.drop(1).joinToString(" "), heading = false))
        else -> listOf(Paragraph(lines.joinToString(" "), heading = heading || (lines.size == 1 && HEADING.matches(first))))
    }
}

/** "1. Definitions.", "ISC License": a line of its own that names what follows. */
private val HEADING = Regex("""\d+\. [A-Z][\w ,&-]{2,50}\.|[A-Z][\w ]{2,30}Licen[sc]e.{0,40}""")
