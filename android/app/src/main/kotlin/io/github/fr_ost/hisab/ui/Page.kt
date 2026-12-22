package io.github.fr_ost.hisab.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.lineOf
import io.github.fr_ost.hisab.ui.theme.Emerald
import io.github.fr_ost.hisab.ui.theme.Hisab

/** Whether a page is a tab's own first page (the logo at the top) or was opened on top of one (an arrow back). */
val LocalIsRoot = compositionLocalOf { true }

/** The logo: a lowercase "h" with an emerald full stop, as scripts/generate-icons.mjs draws it. */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val tile = if (Hisab.colors.isDark) Color(0xFF26262D) else Color(0xFF0E0E12)
    Canvas(modifier.size(size)) {
        val unit = this.size.width / 512f
        drawRoundRect(tile, cornerRadius = CornerRadius(116 * unit))
        drawLine(Color.White, Offset(144 * unit, 118 * unit), Offset(144 * unit, 390 * unit), 54 * unit, StrokeCap.Round)
        val arch = Path().apply {
            moveTo(144 * unit, 292 * unit)
            relativeCubicTo(0f, -52 * unit, 32 * unit, -82 * unit, 76 * unit, -82 * unit)
            relativeCubicTo(44 * unit, 0f, 74 * unit, 30 * unit, 74 * unit, 82 * unit)
            relativeLineTo(0f, 98 * unit)
        }
        drawPath(arch, Color.White, style = Stroke(54 * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Emerald, 32 * unit, Offset(374 * unit, 372 * unit))
    }
}

/**
 * Every page: a bar at the top (the logo on a tab's first page, an arrow
 * back on the others), then one scrolling list that starts with the page's
 * title. The title moves into the bar once it has scrolled away. Cards and
 * rows go in `content` as list items, `gap` apart; on a wide screen they
 * keep to a column of 640 dp. `mark` stands before the title (an account's
 * badge). `header` takes the title's place at the top (the overview's
 * greeting); the title then only names the page in the bar. `foot` stands
 * under the list, however far that is scrolled.
 */
@Composable
fun Page(
    title: String,
    subtitle: String? = null,
    list: LazyListState = rememberLazyListState(),
    gap: Dp = 14.dp,
    actions: (@Composable RowScope.() -> Unit)? = null,
    lead: (@Composable ColumnScope.() -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    mark: (@Composable () -> Unit)? = null,
    foot: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val c = Hisab.colors
    val nav = LocalNav.current
    // Its first line, on any screen and at any size of letters.
    val height = with(LocalDensity.current) { lineOf(Hisab.type.title) }
    val titleGone by remember(list, height) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > height } }
    val scrolled by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 8 } }

    // Its tab tapped again: to the top.
    val before = remember { nav.toTop }
    LaunchedEffect(nav.toTop) { if (nav.toTop != before) list.animateScrollToItem(0) }

    Column(Modifier.fillMaxSize().background(c.canvas).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        PageBar(title, titleGone, scrolled, actions)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val side = maxOf(16.dp, (maxWidth - 640.dp) / 2)
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(start = side, end = side, top = 6.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                item(key = "page-title") {
                    Column(Modifier.fillMaxWidth().padding(bottom = if (gap == 0.dp) 12.dp else 4.dp)) {
                        if (header != null) header() else Row(verticalAlignment = Alignment.CenterVertically) {
                            if (mark != null) {
                                mark()
                                Spacer(Modifier.width(14.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(title, style = Hisab.type.title, color = c.text, modifier = Modifier.semantics { heading() })
                                if (subtitle != null) Text(subtitle, style = Hisab.type.body, color = c.textSecondary, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                        if (lead != null) {
                            Spacer(Modifier.size(14.dp))
                            lead()
                        }
                    }
                }
                content()
            }
        }
        foot?.invoke()
    }
}

@Composable
private fun PageBar(title: String, titleGone: Boolean, scrolled: Boolean, actions: (@Composable RowScope.() -> Unit)?) {
    val c = Hisab.colors
    val nav = LocalNav.current
    val isRoot = LocalIsRoot.current
    Column(Modifier.fillMaxWidth().background(c.canvas).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = if (isRoot) 16.dp else 4.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isRoot) {
                BrandMark()
                Spacer(Modifier.width(10.dp))
            } else {
                HIconButton(Lucide.ArrowLeft, "Back", { nav.back() }, tint = c.text)
                Spacer(Modifier.width(2.dp))
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                // The logo's name gives way to the page's once that has scrolled away.
                if (isRoot) this@Row.AnimatedVisibility(!titleGone, enter = fadeIn(tween(160)), exit = fadeOut(tween(100))) { BarText("Hisab") }
                this@Row.AnimatedVisibility(titleGone, enter = fadeIn(tween(160)), exit = fadeOut(tween(100))) { BarText(title) }
            }
            actions?.invoke(this)
            if (isRoot) StandardActions()
        }
        if (scrolled) Hairline() else Spacer(Modifier.size(1.dp))
    }
}

/** A page's name in its bar. Beside the bar's buttons large letters shrink again, to their usual size at most, before the name is cut. */
@Composable
private fun BarText(text: String) {
    val style = Hisab.type.bodyStrong
    val usual = with(LocalDensity.current) { minOf(style.fontSize.toPx(), style.fontSize.value.dp.toPx()).toSp() }
    BasicText(text, style = style.copy(color = Hisab.colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = usual, maxFontSize = style.fontSize, stepSize = 0.5.sp))
}
