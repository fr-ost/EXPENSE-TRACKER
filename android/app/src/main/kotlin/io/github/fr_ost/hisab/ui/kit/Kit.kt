package io.github.fr_ost.hisab.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlin.math.roundToInt

// The pieces every screen is made of, so they all look and behave the same.

// ---- Surfaces ----------------------------------------------------------------

/** A white card with a hairline border; `onClick` makes all of it one button. */
@Composable
fun HCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Hisab.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(Hisab.card)
            .background(c.surface)
            .border(1.dp, c.border, Hisab.card)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** A card of rows: no inner padding, the rows bring their own. */
@Composable
fun ListCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = HCard(modifier, padding = PaddingValues(vertical = 6.dp), content = content)

/** What a card is about, maybe with a link at the end of that line, and a quiet line under both. */
@Composable
fun CardTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            // Rather a little smaller than "Ac-counts" beside a long link.
            BasicText(title, Modifier.weight(1f).semantics { heading() }, style = Hisab.type.section.copy(color = Hisab.colors.text), autoSize = InWholeWords)
            action?.invoke()
        }
        if (!subtitle.isNullOrEmpty()) Text(subtitle, style = Hisab.type.small, color = Hisab.colors.textTertiary)
    }
}

/** The name of a group of cards or rows on a screen. */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Hisab.type.label, color = Hisab.colors.textTertiary, modifier = Modifier.weight(1f).semantics { heading() })
        trailing?.invoke()
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier, inset: Dp = 0.dp) {
    Box(modifier.fillMaxWidth().padding(horizontal = inset).height(1.dp).background(Hisab.colors.border))
}

/** An empty part of a screen: what belongs here and how to start. */
@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val c = Hisab.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(c.surfaceMuted), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = Hisab.type.section, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(4.dp))
        Text(text, style = Hisab.type.body, color = c.textTertiary, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}

enum class NoteTone { INFO, POSITIVE, WARNING, NEGATIVE, PLAIN }

/** A short remark in its own tinted box. */
@Composable
fun Note(text: String, tone: NoteTone = NoteTone.PLAIN, icon: ImageVector? = null, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val c = Hisab.colors
    val (soft, strong) = when (tone) {
        NoteTone.INFO -> c.accentSoft to c.accentText
        NoteTone.POSITIVE -> c.positiveSoft to c.positiveText
        NoteTone.WARNING -> c.warningSoft to c.warningText
        NoteTone.NEGATIVE -> c.negativeSoft to c.negativeText
        NoteTone.PLAIN -> c.surfaceMuted to c.textSecondary
    }
    val said = if (tone == NoteTone.NEGATIVE) Modifier.announced() else Modifier
    Row(modifier.fillMaxWidth().clip(Hisab.control).background(soft).padding(horizontal = 14.dp, vertical = 11.dp).then(said), verticalAlignment = Alignment.Top) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = strong, modifier = Modifier.onFirstLine(Hisab.type.small, 16.dp))
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Prose(text, Hisab.type.small, color = strong)
            action?.invoke()
        }
    }
}

// ---- Icons and marks ------------------------------------------------------------

/** The tinted rounded glyph of a category or account: a wash of its colour behind the icon. */
@Composable
fun IconBadge(icon: ImageVector, color: Color, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    val c = Hisab.colors
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(color.copy(alpha = if (c.isDark) 0.18f else 0.11f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.47f))
    }
}

/** How high a line of `style` is in pixels. It grows as its letters do, and Android lets large letters grow less than small ones: `lineHeight.toPx()` would be too little. */
fun Density.lineOf(style: TextStyle): Float = style.fontSize.toPx() * style.lineHeight.value / style.fontSize.value

/** For a small picture beside words: `wide` wide and as high as a line of `style`, so it stands in the middle of the first one, however large the letters are. */
@Composable
fun Modifier.onFirstLine(style: TextStyle, wide: Dp): Modifier = size(wide, with(LocalDensity.current) { lineOf(style).toDp() })

/** As many lines as hold what `usual` ones do of the phone's usual letters: larger ones are wider too, and so is what stands beside them. */
@Composable
fun linesFor(usual: Int): Int = LocalDensity.current.fontScale.let { usual * it * it }.roundToInt().coerceAtLeast(usual)

@Composable
fun ColorDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

// ---- Buttons --------------------------------------------------------------------

enum class ButtonKind { PRIMARY, SECONDARY, SOFT, GHOST, DANGER }

/** `label`: what a screen reader says when `text` is short. */
@Composable
fun HButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.PRIMARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    compact: Boolean = false,
    label: String? = null,
) {
    val c = Hisab.colors
    val (back, front) = when (kind) {
        ButtonKind.PRIMARY -> c.ink to c.onInk
        ButtonKind.SECONDARY -> c.surface to c.text
        ButtonKind.SOFT -> c.surfaceMuted to c.text
        ButtonKind.GHOST -> Color.Transparent to c.text
        ButtonKind.DANGER -> c.negativeSoft to c.negativeText
    }
    val shape = if (compact) Hisab.small else Hisab.control
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .alpha(if (enabled && !busy) 1f else 0.45f)
            .clip(shape)
            .background(back)
            .then(if (kind == ButtonKind.SECONDARY) Modifier.border(1.dp, c.borderStrong, shape) else Modifier)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
            .defaultMinSize(minHeight = if (compact) 36.dp else 48.dp)
            .padding(horizontal = if (compact) 13.dp else 18.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(16.dp), color = front, strokeWidth = 2.dp)
            Spacer(Modifier.width(9.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = front, modifier = Modifier.size(if (compact) 15.dp else 17.dp))
            Spacer(Modifier.width(if (compact) 7.dp else 9.dp))
        }
        Text(text, style = if (compact) Hisab.type.label else Hisab.type.button, color = front, textAlign = TextAlign.Center, modifier = if (label != null) Modifier.alreadySaid() else Modifier)
    }
}

/** A round target for one icon; `label` is what a screen reader says, `back` a colour behind it. */
@Composable
fun HIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Hisab.colors.textSecondary, enabled: Boolean = true, framed: Boolean = false, size: Dp = 44.dp, back: Color = Color.Transparent) {
    val c = Hisab.colors
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(if (framed) Hisab.control else CircleShape)
            .then(if (framed) Modifier.background(c.surface).border(1.dp, c.borderStrong, Hisab.control) else Modifier.background(back))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(minOf(20.dp, size * 0.5f)))
    }
}

/** Whether the letters are so large for this window that words have to be shortened. */
@Composable
fun cramped(): Boolean = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() < 240.dp * fontScale }

/** A button at the end of a page's bar, "New account"; only its picture where the words would push the page's name out. `label`: what a screen reader says when `text` is short. */
@Composable
fun BarAction(text: String, onClick: () -> Unit, icon: ImageVector = Lucide.Plus, kind: ButtonKind = ButtonKind.PRIMARY, label: String = text) {
    if (cramped()) {
        HIconButton(icon, label, onClick, tint = Hisab.colors.text)
    } else {
        HButton(text, onClick, Modifier.padding(end = 8.dp), kind = kind, icon = icon, compact = true, label = label.takeIf { it != text })
    }
}

/** A link in running text or at the end of a card's title. */
@Composable
fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, style: TextStyle = Hisab.type.label) {
    Text(
        text,
        style = style,
        color = Hisab.colors.accentText,
        modifier = modifier.minimumInteractiveComponentSize().clip(Hisab.small).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

// ---- Choices --------------------------------------------------------------------

/** The square mark of something that can be ticked. */
@Composable
fun Tick(on: Boolean) {
    val c = Hisab.colors
    val shape = RoundedCornerShape(7.dp)
    Box(Modifier.size(22.dp).clip(shape).then(if (on) Modifier.background(c.ink) else Modifier.border(1.5.dp, c.borderStrong, shape)), contentAlignment = Alignment.Center) {
        if (on) Icon(Lucide.Check, contentDescription = null, tint = c.onInk, modifier = Modifier.size(15.dp))
    }
}

/**
 * A few choices side by side, one of them chosen. They share the line
 * equally; when a longer name wouldn't fit its part, each takes what it
 * needs, and only when that is too much too they scroll sideways. `fill`
 * off: no wider than their names. `mark` puts something small before a
 * choice's name (a coloured dot).
 */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, fill: Boolean = true, mark: (@Composable (T) -> Unit)? = null) {
    val c = Hisab.colors
    val shape = Hisab.control
    val scroll = rememberScrollState()
    // When they don't all fit, the chosen one is scrolled into sight.
    var chosen by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(chosen, scroll.maxValue) {
        val at = chosen?.takeIf { scroll.maxValue > 0 } ?: return@LaunchedEffect
        val end = scroll.value + scroll.viewportSize
        if (at.left < scroll.value || at.right > end) scroll.animateScrollTo((if (at.left < scroll.value) at.left - at.height / 2 else at.right + at.height / 2 - scroll.viewportSize).roundToInt())
    }
    Layout(
        content = {
            options.forEach { option ->
                val on = option == selected
                val back by animateColorAsState(if (on) (if (c.isDark) c.surfaceSunken else c.surface) else Color.Transparent, tween(150), label = "segment")
                Box(
                    Modifier
                        .then(if (on) Modifier.onPlaced { chosen = it.boundsInParent() } else Modifier)
                        .then(if (on && !c.isDark) Modifier.shadow(1.dp, Hisab.small) else Modifier)
                        .clip(Hisab.small)
                        .background(back)
                        .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(option) })
                        .heightIn(min = 42.dp)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        mark?.invoke(option)
                        Text(label(option), style = Hisab.type.button.copy(fontSize = Hisab.type.body.fontSize * 0.94f), color = if (on) c.text else c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        modifier = modifier
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .clip(shape)
            .background(c.surfaceMuted)
            // What scrolls is told how wide the line is by its least width. With room for all of them it is no scrolling part of the page.
            .horizontalScroll(scroll, enabled = scroll.maxValue > 0)
            .padding(3.dp)
            .selectableGroup(),
    ) { parts, constraints ->
        val least = parts.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        // What a choice likes to have around its name beyond the least.
        val ease = 12.dp.roundToPx()
        val room = constraints.minWidth
        fun share(all: Int, index: Int) = all * (index + 1) / parts.size - all * index / parts.size
        val widths = when {
            least.sum() > room -> least.map { it + ease }
            least.all { (it + ease) * parts.size <= room } -> least.indices.map { share(room, it) }
            else -> least.mapIndexed { index, width -> width + share(room - least.sum(), index) }
        }
        val placed = parts.mapIndexed { index, part -> part.measure(Constraints.fixedWidth(widths[index])) }
        val height = placed.maxOfOrNull { it.height } ?: 0
        layout(maxOf(widths.sum(), room), height) {
            var x = 0
            placed.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width
            }
        }
    }
}

/** A small rounded choice, on or off. With a `tint` (a category's colour) it is washed in it when chosen, otherwise it turns to ink. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, tint: Color? = null) {
    val c = Hisab.colors
    val shape = CircleShape
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(if (!selected) c.surface else if (tint != null) tint.copy(alpha = if (c.isDark) 0.22f else 0.1f) else c.ink)
            .border(1.dp, if (!selected) c.borderStrong else tint ?: c.ink, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint ?: if (selected) c.onInk else c.textSecondary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, style = Hisab.type.label, color = if (!selected) c.textSecondary else if (tint != null) c.text else c.onInk, maxLines = linesFor(2), overflow = TextOverflow.Ellipsis)
    }
}

/** A word or two on a tinted pill: "Paused", "Archived", "From SMS". */
@Composable
fun Tag(text: String, tone: NoteTone = NoteTone.PLAIN, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    val (soft, strong) = when (tone) {
        NoteTone.INFO -> c.accentSoft to c.accentText
        NoteTone.POSITIVE -> c.positiveSoft to c.positiveText
        NoteTone.WARNING -> c.warningSoft to c.warningText
        NoteTone.NEGATIVE -> c.negativeSoft to c.negativeText
        NoteTone.PLAIN -> c.surfaceMuted to c.textSecondary
    }
    Text(text, style = Hisab.type.tab, color = strong, modifier = modifier.clip(CircleShape).background(soft).padding(horizontal = 8.dp, vertical = 3.dp))
}

// ---- Rows -----------------------------------------------------------------------

/** One line of a list: a mark, a title over a quiet line, and what goes at the end. */
@Composable
fun HRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    subtitleLines: Int = 1,
    titleColor: Color = Hisab.colors.text,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.bodyStrong, color = titleColor)
            if (!subtitle.isNullOrEmpty()) {
                Prose(subtitle, Hisab.type.small, color = Hisab.colors.textTertiary, maxLines = subtitleLines)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** A row that leads to another screen. */
@Composable
fun NavRow(title: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, subtitle: String? = null, badge: String? = null, badgeTone: NoteTone = NoteTone.INFO) {
    val c = Hisab.colors
    HRow(
        title = title,
        subtitle = subtitle,
        subtitleLines = linesFor(4),
        modifier = modifier,
        leading = {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(c.surfaceMuted), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
        },
        trailing = {
            if (badge != null) {
                Tag(badge, badgeTone)
                Spacer(Modifier.width(8.dp))
            }
            Icon(Lucide.ChevronRight, contentDescription = null, tint = c.textQuaternary, modifier = Modifier.size(18.dp))
        },
        onClick = onClick,
    )
}

/** Two words and an amount on one line, as in a statement; `onClick` shows what the amount is made of. */
@Composable
fun FigureLine(label: String, value: String, modifier: Modifier = Modifier, strong: Boolean = false, valueColor: Color = Hisab.colors.text, note: String? = null, onClick: (() -> Unit)? = null) {
    WordsAndAmount(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(Hisab.small).clickable(role = Role.Button, onClick = onClick) else Modifier),
        words = {
            Column {
                Text(label, style = if (strong) Hisab.type.bodyStrong else Hisab.type.body, color = if (strong) Hisab.colors.text else Hisab.colors.textSecondary)
                if (note != null) Text(note, style = Hisab.type.small, color = Hisab.colors.textTertiary)
            }
        },
        amount = { FitText(value, Hisab.type.amount, color = valueColor) },
    )
}

/** Figures in a grid of two columns with hairlines between them. */
@Composable
fun FigureGrid(figures: List<@Composable () -> Unit>, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    Column(modifier.fillMaxWidth()) {
        figures.chunked(2).forEachIndexed { row, pair ->
            if (row > 0) Hairline()
            // The line between two figures is drawn, not laid out: asked for their height in advance, an amount that shrinks to fit and words that wrap both say too little, and the last line is cut.
            Row(Modifier.fillMaxWidth().drawBehind { if (pair.size == 2) drawRect(c.border, Offset((size.width - 1.dp.toPx()) / 2, 0f), Size(1.dp.toPx(), size.height)) }) {
                pair.forEach { figure -> Box(Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 15.dp)) { figure() } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ---- Meters ----------------------------------------------------------------------

/** How much of something is used, as a bar; `fraction` above 1 shows full. */
@Composable
fun Meter(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp, track: Color = Hisab.colors.surfaceSunken, label: String? = null) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(450), label = "meter")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(track)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
                if (label != null) contentDescription = label
            },
    ) {
        if (shown > 0f) Box(Modifier.fillMaxWidth(shown.coerceAtLeast(0.012f)).fillMaxHeight().clip(CircleShape).background(color))
    }
}

/** Parts of a whole on one bar, each in its colour. */
@Composable
fun StackedBar(parts: List<Pair<Color, Long>>, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    val shown = parts.filter { it.second > 0 }
    Row(modifier.fillMaxWidth().height(height).clip(CircleShape).background(Hisab.colors.surfaceSunken), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        shown.forEach { (color, amount) -> Box(Modifier.weight(amount.toFloat()).fillMaxHeight().background(color)) }
    }
}

// ---- Words and amounts --------------------------------------------------------------

/** What is tapped reaches a little beyond its words on both sides, so the mark of a touch doesn't cling to them. */
fun Modifier.outset(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(placeable.width - 2 * extra, placeable.height) { placeable.place(-extra, 0) }
}

/** The hairline frame of a control. */
@Composable
fun Modifier.framed(): Modifier = border(1.dp, Hisab.colors.border, Hisab.control)

/**
 * Words at the start and an amount at the end of one line. An amount is
 * never cut and a word never broken: when the two don't fit side by side
 * (large letters, a narrow phone), the amount goes on its own line under the
 * words. So it does when long words would be squeezed beside it.
 */
@Composable
fun WordsAndAmount(modifier: Modifier = Modifier, words: @Composable () -> Unit, amount: @Composable () -> Unit) {
    Layout(contents = listOf(words, amount), modifier = modifier) { (wordParts, amountParts), constraints ->
        val gap = 12.dp.roundToPx()
        val room = constraints.maxWidth
        val figures = amountParts.map { it.measure(Constraints(maxWidth = room)) }
        val figuresWidth = figures.maxOfOrNull { it.width } ?: 0
        val figuresHeight = figures.sumOf { it.height }
        val longestWord = wordParts.maxOfOrNull { it.minIntrinsicWidth(Constraints.Infinity) } ?: 0
        val left = room - figuresWidth - gap
        fun high(width: Int) = wordParts.sumOf { it.minIntrinsicHeight(width) }
        // Squeezed: more than a line higher than with all of the width, the amount under them included.
        fun squeezed() = wordParts.any { it.maxIntrinsicWidth(Constraints.Infinity) > left } && high(left) > high(room) + figuresHeight + 20.sp.roundToPx()
        val beside = figuresWidth == 0 || (figuresWidth + gap <= room * 0.58f && left >= maxOf(longestWord, 80.sp.roundToPx()) && !squeezed())
        val wordsWidth = if (figuresWidth == 0 || !beside) room else left
        val texts = wordParts.map { it.measure(Constraints(maxWidth = wordsWidth)) }
        val textsHeight = texts.sumOf { it.height }
        val height = (if (beside) maxOf(textsHeight, figuresHeight) else textsHeight + 2.dp.roundToPx() + figuresHeight).coerceAtLeast(constraints.minHeight)
        layout(room, height) {
            var y = if (beside) (height - textsHeight) / 2 else 0
            texts.forEach { it.placeRelative(0, y); y += it.height }
            y = if (beside) (height - figuresHeight) / 2 else height - figuresHeight
            figures.forEach { it.placeRelative(if (beside) room - it.width else 0, y); y += it.height }
        }
    }
}

/** One line of text that shrinks to fit the room it has, so a long amount is never cut. */
@Composable
fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Hisab.colors.text, textAlign: TextAlign = TextAlign.Start) =
    BasicText(text, modifier, style = style.copy(color = color, textAlign = textAlign), maxLines = 1, softWrap = false, autoSize = OnItsLine)

/** Where a line may break and shouldn't: after a sign, which leaves "−" at its end and "৳350" on the next, and between "4:41" and "pm". */
private fun drawn(text: String) = text.replace("−", "−\u2060").replace("+", "+\u2060").replace(BEFORE_PM, "\u00A0")

private val BEFORE_PM = Regex("(?<=:\\d\\d) (?=[ap]m\\b)")

/** Words with amounts and times among them, each in one piece. Only as they are drawn: a screen reader gets the words as they are. */
@Composable
fun Prose(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Hisab.colors.text, maxLines: Int = Int.MAX_VALUE) {
    val drawn = drawn(text)
    Text(
        drawn,
        if (drawn != text) modifier.semantics { this.text = AnnotatedString(text) } else modifier,
        color = color,
        style = style,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Quiet words with amounts among them, in as many lines as they need. An amount wider than the room isn't broken in two: the letters get as much smaller as it takes. */
@Composable
fun QuietNote(text: String, modifier: Modifier = Modifier, style: TextStyle = Hisab.type.small, color: Color = Hisab.colors.textTertiary) {
    BasicText(drawn(text), modifier.semantics { this.text = AnnotatedString(text) }, style = style.copy(color = color), autoSize = InWholeWords)
}

/** The size that letters should have or, as long as something is wrong with them in the room there is, a little less. */
private abstract class Smaller(private val least: Float) : TextAutoSize {
    abstract fun wrong(drawn: TextLayoutResult): Boolean

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        var size = 1f
        while (size > least && wrong(performLayout(constraints, text, size.em))) size -= 0.02f
        return size.em
    }

    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

private object OnItsLine : Smaller(least = 0.35f) {
    override fun wrong(drawn: TextLayoutResult) = drawn.hasVisualOverflow
}

private object InWholeWords : Smaller(least = 0.5f) {
    override fun wrong(drawn: TextLayoutResult) = (0 until drawn.lineCount - 1).any { line ->
        val text = drawn.layoutInput.text
        val end = drawn.getLineEnd(line)
        !text[end - 1].isWhitespace() && text.getOrNull(end)?.isWhitespace() == false
    }
}
