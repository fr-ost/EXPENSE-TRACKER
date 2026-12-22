package io.github.fr_ost.hisab.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// Charts drawn like the website's: thin, quiet axes, two colours that stay
// apart for colour-blind people, and the exact figures on a small dark card
// when a bar or day is touched. Values are paisa; labels come from outside.

/** One line of the card a touch brings up. */
data class ChartRow(val label: String, val value: String, val color: Color? = null)

data class ChartTip(val title: String, val rows: List<ChartRow>)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLegend(items: List<Pair<String, Color>>, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items.forEach { (name, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDot(color)
                Spacer(Modifier.width(7.dp))
                Text(name, style = Hisab.type.small, color = Hisab.colors.textSecondary)
            }
        }
    }
}

/** Round steps for an axis that covers `low`..`high` (low is 0 or below), about four of them. */
internal fun axisTicks(low: Long, high: Long, wanted: Int = 4): List<Long> {
    val span = (high - low).coerceAtLeast(400).toDouble()
    val raw = span / wanted
    val magnitude = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * magnitude >= raw - 1e-9 } * magnitude
    val from = floor(low / step).toLong()
    val to = max(ceil(high / step).toLong(), from + 1)
    return (from..to).map { (it * step).toLong() }
}

private class Plot(val area: Rect, val low: Long, val high: Long, val slots: Int) {
    val slot: Float get() = area.width / slots
    fun y(value: Long): Float = area.bottom - area.height * ((value - low).toFloat() / (high - low).toFloat())
    fun center(index: Int): Float = area.left + slot * (index + 0.5f)
}

/**
 * Where the names along the bottom go (slot to left edge): as many as fit
 * without touching, evenly spaced, and always the last one. Slots without a
 * name are left out, so a year of days can name only its months.
 */
private fun spots(widths: List<Int?>, plot: Plot, right: Float, gap: Float, over: Float): Map<Int, Float> {
    val named = widths.mapIndexedNotNull { i, width -> width?.let { i to it } }
    val lefts = named.map { (i, width) -> (plot.center(i) - width / 2f).coerceAtMost(right - width).coerceAtLeast(plot.area.left - over) }
    fun clear(a: Int, b: Int) = lefts[a] + named[a].second + gap <= lefts[b]
    val last = named.lastIndex
    val every = (1..last).firstOrNull { step -> (step..last step step).all { clear(it - step, it) } } ?: named.size
    val shown = named.indices.filter { it == last || (it % every == 0 && clear(it, last)) }
    // Among many days, one more or less between two names isn't seen, but a wide gap before the last one is: spread them out then.
    val spread = if (last < 24 || last % every == 0) null else {
        (last / 6 downTo 1).map { gaps -> (0..gaps).map { (2 * it * last + gaps) / (2 * gaps) } }.firstOrNull { it.zipWithNext().all { (a, b) -> clear(a, b) } }
    }
    return (spread ?: shown).associate { named[it].first to lefts[it] }
}

/**
 * The frame all charts share: value axis with hairlines, labels along the
 * bottom (as many as fit), touch to pick a slot, and the card with its figures.
 */
@Composable
private fun Chart(
    slots: Int,
    low: Long,
    high: Long,
    axis: (Long) -> String,
    bottom: (Int) -> String?,
    description: String,
    tip: (Int) -> ChartTip?,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    strongLabel: Int? = null,
    /** Which slot is touched, when the page wants to know (and to keep it); otherwise the chart keeps it to itself. */
    touched: MutableState<Int?>? = null,
    /** Bars pick their slot; lines pick the nearest day and show a marker. */
    draw: DrawScope.(plot: PlotScope) -> Unit,
) {
    val c = Hisab.colors
    val measurer = rememberTextMeasurer()
    val axisStyle = Hisab.type.axis.copy(color = c.textTertiary)
    val ticks = remember(low, high) { axisTicks(low, high) }
    val own = remember(slots, low, high) { mutableStateOf<Int?>(null) }
    val pickedIn = touched ?: own
    var picked by pickedIn
    val haptic = LocalHapticFeedback.current
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(500, easing = FastOutSlowInEasing)) }

    BoxWithConstraints(modifier.fillMaxWidth().height(height).clearAndSetSemantics { contentDescription = description }) {
        val density = LocalDensity.current
        val labels = remember(ticks, axisStyle) { ticks.map { measurer.measure(axis(it), axisStyle, maxLines = 1) } }
        val leftPx = with(density) { labels.maxOf { it.size.width } + 10.dp.toPx() }
        val bottomPx = with(density) { labels.maxOf { it.size.height } + 10.dp.toPx() }
        val topPx = with(density) { 8.dp.toPx() }
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val plot = remember(widthPx, heightPx, ticks, slots, leftPx) { Plot(Rect(leftPx, topPx, widthPx, heightPx - bottomPx), ticks.first(), ticks.last(), slots) }
        val names = remember(slots, axisStyle, bottom) { (0 until slots).map { i -> bottom(i)?.let { measurer.measure(it, axisStyle, maxLines = 1) } } }

        val spots = remember(plot, names) { with(density) { spots(names.map { it?.size?.width }, plot, widthPx, gap = 8.dp.toPx(), over = 6.dp.toPx()) } }

        fun slotAt(x: Float): Int? = if (x < plot.area.left - 8 || slots == 0) null else ((x - plot.area.left) / plot.slot).toInt().coerceIn(0, slots - 1)
        fun pick(index: Int?) {
            if (index != picked && index != null) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            picked = index
        }

        // Also when only the figures changed and the axis is the same: a touch must reach what is picked now, not before.
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(plot, pickedIn) { detectTapGestures { at -> slotAt(at.x).let { pick(if (it == picked) null else it) } } }
                .pointerInput(plot, pickedIn) { detectHorizontalDragGestures(onDragStart = { pick(slotAt(it.x)) }) { change, _ -> pick(slotAt(change.position.x)); change.consume() } },
        ) {
            ticks.forEachIndexed { i, tick ->
                val y = plot.y(tick)
                drawLine(if (tick == 0L && low < 0) c.borderStrong else c.chartGrid, Offset(plot.area.left, y), Offset(plot.area.right, y), strokeWidth = 1.dp.toPx())
                val label = labels[i]
                drawText(label, topLeft = Offset(plot.area.left - 10.dp.toPx() - label.size.width, (y - label.size.height / 2f).coerceIn(0f, size.height)))
            }
            spots.forEach { (i, x) ->
                val name = names[i] ?: return@forEach
                drawText(name, color = if (i == strongLabel) c.text else c.textTertiary, topLeft = Offset(x, plot.area.bottom + 8.dp.toPx()))
            }
            draw(PlotScope(plot, grow.value, picked))
        }

        val shown = picked?.let { index -> tip(index)?.let { index to it } }
        if (shown != null) TipCard(shown.second, atX = plot.center(shown.first))
    }
}

/** What a chart needs to draw itself: where values go, how far the first animation is, and what is touched. */
private class PlotScope(val plot: Plot, val grow: Float, val picked: Int?)

@Composable
private fun TipCard(tip: ChartTip, atX: Float) {
    val dark = Color(0xFF0E0E12)
    Layout(
        content = {
            Column(Modifier.clip(RoundedCornerShape(11.dp)).background(if (Hisab.colors.isDark) Color(0xFF2E2E37) else dark).padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(tip.title, style = Hisab.type.smallStrong, color = Color.White)
                tip.rows.forEach { row ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (row.color != null) {
                            ColorDot(row.color, size = 7.dp)
                            Spacer(Modifier.width(7.dp))
                        }
                        Text(row.label, style = Hisab.type.small, color = Color.White.copy(alpha = 0.72f))
                        Spacer(Modifier.width(14.dp))
                        Text(row.value, style = Hisab.type.smallAmount, color = Color.White)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val card = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val gap = 14.dp.roundToPx()
            // Beside the finger, on the side with room.
            val right = atX.roundToInt() + gap
            val x = if (right + card.width <= constraints.maxWidth) right else (atX.roundToInt() - gap - card.width).coerceAtLeast(0)
            card.place(x, 4.dp.roundToPx())
        }
    }
}

/** A bar from zero to a value. Beside a very large one a small one is still a thin line: only nothing at all is left empty. */
private fun DrawScope.bar(left: Float, width: Float, from: Float, to: Float, color: Color) {
    if (from == to) return
    val h = abs(from - to).coerceAtLeast(1.dp.toPx())
    val up = to < from
    val top = if (up) from - h else from
    val r = CornerRadius(min(width / 2, 4.dp.toPx()).coerceAtMost(h))
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(left, top, left + width, top + h),
                topLeft = if (up) r else CornerRadius.Zero, topRight = if (up) r else CornerRadius.Zero,
                bottomLeft = if (up) CornerRadius.Zero else r, bottomRight = if (up) CornerRadius.Zero else r,
            ),
        )
    }
    drawPath(path, color)
}

private fun PlotScope.fade(index: Int): Float = if (picked == null || picked == index) 1f else 0.35f

/**
 * Groups of bars side by side, one group for each label (income and spending
 * by month; spending by day). `touched`, when given, holds which group is.
 */
@Composable
fun BarChart(
    values: List<List<Long>>,
    colors: List<Color>,
    axis: (Long) -> String,
    label: (Int) -> String?,
    description: String,
    tip: (Int) -> ChartTip?,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    maxBar: Dp = 18.dp,
    strongLabel: Int? = null,
    touched: MutableState<Int?>? = null,
) {
    val high = values.maxOfOrNull { it.maxOrNull() ?: 0L } ?: 0L
    Chart(values.size, 0L, high, axis, label, description, tip, modifier, height, strongLabel, touched) { scope ->
        val plot = scope.plot
        val series = colors.size
        val gap = if (series > 1) 2.dp.toPx() else 0f
        val width = min((plot.slot * 0.72f - gap * (series - 1)) / series, maxBar.toPx()).coerceAtLeast(1.5f)
        val total = width * series + gap * (series - 1)
        values.forEachIndexed { i, group ->
            val left = plot.center(i) - total / 2
            group.forEachIndexed { s, value -> bar(left + s * (width + gap), width, plot.y(0), plot.y((value * scope.grow).toLong()), colors[s].copy(alpha = scope.fade(i))) }
        }
    }
}

/** Bars up from zero for what was saved, down for what was overspent. */
@Composable
fun SignedBarChart(
    values: List<Long>,
    axis: (Long) -> String,
    label: (Int) -> String?,
    description: String,
    tip: (Int) -> ChartTip?,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    touched: MutableState<Int?>? = null,
) {
    val c = Hisab.colors
    Chart(values.size, min(0L, values.minOrNull() ?: 0L), max(0L, values.maxOrNull() ?: 0L), axis, label, description, tip, modifier, height, touched = touched) { scope ->
        val plot = scope.plot
        val width = min(plot.slot * 0.6f, 22.dp.toPx())
        values.forEachIndexed { i, value ->
            bar(plot.center(i) - width / 2, width, plot.y(0), plot.y((value * scope.grow).toLong()), (if (value < 0) c.negative else c.positive).copy(alpha = scope.fade(i)))
        }
    }
}

/** A line over the days of a month: running totals, this month against the one before. A null is a day still to come. */
data class ChartLine(val values: List<Long?>, val color: Color, val strong: Boolean = true)

@Composable
fun LineChart(
    lines: List<ChartLine>,
    axis: (Long) -> String,
    label: (Int) -> String?,
    description: String,
    tip: (Int) -> ChartTip?,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
) {
    val c = Hisab.colors
    val slots = lines.maxOfOrNull { it.values.size } ?: 0
    val high = lines.maxOfOrNull { line -> line.values.maxOfOrNull { it ?: 0L } ?: 0L } ?: 0L
    Chart(slots, 0L, high, axis, label, description, tip, modifier, height) { scope ->
        val plot = scope.plot
        clipRect(right = plot.area.left + plot.area.width * scope.grow + 4.dp.toPx()) {
            lines.sortedBy { it.strong }.forEach { line ->
                val points = line.values.mapIndexedNotNull { i, value -> value?.let { Offset(plot.center(i), plot.y(it)) } }
                // On the first of a month only one day has come, and a line needs two to be seen.
                points.singleOrNull()?.let { drawCircle(line.color, 3.dp.toPx(), it) }
                val path = Path()
                points.forEachIndexed { i, at -> if (i == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y) }
                drawPath(path, line.color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        scope.picked?.let { i ->
            drawLine(c.borderStrong, Offset(plot.center(i), plot.area.top), Offset(plot.center(i), plot.area.bottom), 1.dp.toPx())
            lines.forEach { line -> line.values.getOrNull(i)?.let { marker(Offset(plot.center(i), plot.y(it)), line.color, c.surface) } }
        }
    }
}

private fun DrawScope.marker(at: Offset, color: Color, around: Color) {
    drawCircle(around, 6.dp.toPx(), at)
    drawCircle(color, 4.dp.toPx(), at)
}

/** What an account held day by day: a step line with a soft wash under it. */
@Composable
fun BalanceChart(
    values: List<Long>,
    color: Color,
    axis: (Long) -> String,
    label: (Int) -> String?,
    description: String,
    tip: (Int) -> ChartTip?,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
) {
    val c = Hisab.colors
    val low = min(0L, values.minOrNull() ?: 0L)
    val lowest = values.minOrNull() ?: 0L
    val highest = values.maxOrNull() ?: 0L
    // A balance that never comes near zero is easier to read without all the space under it.
    val from = if (lowest > 0 && highest - lowest < lowest / 2) lowest - (highest - lowest).coerceAtLeast(lowest / 20) else low
    Chart(values.size, from.coerceAtLeast(low), max(highest, 0L), axis, label, description, tip, modifier, height) { scope ->
        val plot = scope.plot
        if (values.isEmpty()) return@Chart
        val line = Path()
        values.forEachIndexed { i, value ->
            val x = plot.area.left + plot.slot * i
            val y = plot.y(value)
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
            line.lineTo(x + plot.slot, y)
        }
        val wash = Path().apply {
            addPath(line)
            lineTo(plot.area.right, plot.y(max(0L, plot.low)))
            lineTo(plot.area.left, plot.y(max(0L, plot.low)))
            close()
        }
        clipRect(right = plot.area.left + plot.area.width * scope.grow + 2.dp.toPx()) {
            drawPath(wash, color.copy(alpha = 0.1f))
            drawPath(line, color, style = Stroke(1.75.dp.toPx(), join = StrokeJoin.Round))
        }
        scope.picked?.let { i ->
            val at = Offset(plot.center(i), plot.y(values[i]))
            drawLine(c.borderStrong, Offset(at.x, plot.area.top), Offset(at.x, plot.area.bottom), 1.dp.toPx())
            marker(at, color, c.surface)
        }
    }
}
