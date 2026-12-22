package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.theme.Hisab

// What keeps the words of a card in line: links need more room for a finger than their words take.

/** What is tapped reaches a little beyond its words on both sides, so the mark of a touch doesn't cling to them. */
internal fun Modifier.outset(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(placeable.width - 2 * extra, placeable.height) { placeable.place(-extra, 0) }
}

/** Words that stay on one line together when a text has to break. */
internal fun String.unbroken(): String = replace(' ', '\u00A0')

/** A link at the end of a card's title, on the title's own line. */
@Composable
internal fun TitleLink(text: String, onClick: () -> Unit) = TextLink(
    text,
    onClick,
    Modifier.layout { measurable, constraints ->
        val link = measurable.measure(constraints)
        val line = Hisab.type.section.lineHeight.roundToPx()
        layout(link.width - 4.dp.roundToPx(), line) { link.place(0, (line - link.height) / 2) }
    },
)

/** The last line of a card, in line with what is above it. */
@Composable
internal fun EndLink(text: String, onClick: () -> Unit) = TextLink(text, onClick, Modifier.outset(4.dp))

/** For a card whose last line is a link: the link brings some of the room under it. */
internal val ENDS_IN_LINK = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 6.dp)
