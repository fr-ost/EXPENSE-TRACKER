package io.github.fr_ost.hisab.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.theme.Hisab

/** The room between two cards. The page's own list leaves none, as a long card is several of its items. */
private val BETWEEN = 14.dp

/** How strongly the cards show: they step back while the report on the screen isn't the one asked for any more. */
internal val LocalStrength = staticCompositionLocalOf<() -> Float> { { 1f } }

@Composable
private fun Modifier.inStrength(): Modifier = LocalStrength.current.let { strength -> graphicsLayer { alpha = strength() } }

/** One card of the page, as one item. */
internal fun LazyListScope.card(key: String, content: @Composable () -> Unit) = item(key = key) { Box(Modifier.inStrength().padding(bottom = BETWEEN)) { content() } }

/**
 * A card with any number of rows, each an item of the page's list: only the
 * rows on the screen are made. Rows are told apart by their place, so another
 * month's rows take the place of these without the page moving.
 */
internal fun LazyListScope.cardRows(key: String, title: String, subtitle: String?, size: Int, row: @Composable (Int) -> Unit) {
    item(key = key, contentType = "title") { CardPart(first = true, last = size == 0) { CardTitle(title, subtitle, Modifier.padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 6.dp)) } }
    items(size, key = { "$key-$it" }, contentType = { key }) { index -> CardPart(first = false, last = index == size - 1) { row(index) } }
}

/** A part of a card: its edge is drawn as if it went on above and below, so the parts look like one. */
@Composable
private fun CardPart(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    val c = Hisab.colors
    val shape = Hisab.card
    Column(
        Modifier
            .inStrength()
            .fillMaxWidth()
            .padding(bottom = if (last) BETWEEN else 0.dp)
            .clip(shape.copy(topStart = if (first) shape.topStart else ZeroCornerSize, topEnd = if (first) shape.topEnd else ZeroCornerSize, bottomEnd = if (last) shape.bottomEnd else ZeroCornerSize, bottomStart = if (last) shape.bottomStart else ZeroCornerSize))
            .background(c.surface)
            .drawWithContent {
                drawContent()
                val line = 1.dp.toPx()
                val round = shape.topStart.toPx(size, this)
                val top = if (first) 0f else -2 * round
                val bottom = size.height + if (last) 0f else 2 * round
                drawRoundRect(c.border, Offset(line / 2, top + line / 2), Size(size.width - line, bottom - top - line), CornerRadius(round - line / 2), Stroke(line))
            }
            .padding(bottom = if (last) 8.dp else 0.dp),
    ) { content() }
}
