package io.github.fr_ost.hisab.ui.overview

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.kit.lineOf
import io.github.fr_ost.hisab.ui.kit.outset
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlin.math.roundToInt

// What keeps the parts of a card in line at every size of letters; links need more room for a finger than their words take.

/** Whether half the width holds a name or an amount at the chosen size of letters. If not, what stands side by side goes one under the other. */
@Composable
internal fun twoColumnsFit(): Boolean {
    val density = LocalDensity.current
    return with(density) { LocalWindowInfo.current.containerSize.width.toDp() } / density.fontScale >= 260.dp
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
        val line = lineOf(Hisab.type.section).roundToInt()
        layout(link.width - 4.dp.roundToPx(), line) { link.place(0, (line - link.height) / 2) }
    },
)

/** The last line of a card, in line with what is above it. */
@Composable
internal fun EndLink(text: String, onClick: () -> Unit) = TextLink(text, onClick, Modifier.outset(4.dp))

/** For a card whose last line is a link: the link brings some of the room under it. */
internal val ENDS_IN_LINK = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 6.dp)
