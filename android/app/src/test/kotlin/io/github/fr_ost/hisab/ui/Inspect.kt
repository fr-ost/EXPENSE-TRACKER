package io.github.fr_ost.hisab.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.max
import kotlin.math.min

// What a program can tell of a page that a person looking at it, or listening
// to it, would mind: said by `ScreenTest.faults`.

/** Everything under this one, itself included. */
internal fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }

/** What it says itself: what it is called, else its words, and what is typed in it. */
private val SemanticsNode.own: List<String>
    get() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().ifEmpty { config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } } +
        listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text?.takeIf { it.isNotEmpty() })

/** What a screen reader says for it, a node of the unmerged tree: a stop says what is in it too, one after the other, but for the stops of their own in there. */
internal val SemanticsNode.spoken: String get() = (own + if (config.isMergingSemanticsOfDescendants) within else emptyList()).filter(String::isNotBlank).joinToString(", ")

/** What the parts of a stop add to what it is called. */
private val SemanticsNode.within: List<String>
    get() = if (config.isClearingSemantics) emptyList() else children.filterNot { it.config.isMergingSemanticsOfDescendants }
        .flatMap { (if (SemanticsProperties.HideFromAccessibility in it.config) emptyList() else it.own) + it.within }

internal fun SemanticsNode.layouts(): List<TextLayoutResult> = mutableListOf<TextLayoutResult>().also { config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }

/** Some of it is outside what shows: scrolled away. */
private val SemanticsNode.partlyAway: Boolean get() = boundsInRoot.height < size.height - 1.5f || boundsInRoot.width < size.width - 1.5f

/** The rows of letters as they are drawn, in the window. What is asked for afterwards is laid out in all the room there was: words in the middle or at the end are further along in it than on the screen. */
private fun SemanticsNode.lines(layout: TextLayoutResult): List<Rect> {
    val beyond = layout.multiParagraph.width - layout.size.width
    val along = when (layout.layoutInput.style.textAlign) {
        TextAlign.Center -> beyond / 2
        TextAlign.End, TextAlign.Right -> beyond
        else -> 0f
    }
    return (0 until layout.lineCount).map { Rect(layout.getLineLeft(it) - along, layout.getLineTop(it), layout.getLineRight(it) - along, layout.getLineBottom(it)).translate(positionInRoot) }
}

internal fun contrast(a: Color, b: Color): Double {
    val (light, dark) = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sortedDescending()
    return (light + 0.05) / (dark + 0.05)
}

/** A picture of the whole screen. */
internal fun picture(): Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()

/** The topmost layer of the screen: a dialog, a menu or a sheet when one is open. */
private fun ScreenTest.top(unmerged: Boolean): SemanticsNode = rule.onAllNodes(isRoot(), useUnmergedTree = unmerged).fetchSemanticsNodes().last()

/** How wide and high the place is that a finger can come down on for this: at least 48 dp around it, as far as nothing else to tap is there. */
private fun reachable(node: SemanticsNode, root: SemanticsNode, least: Float): Pair<Float, Float> {
    val own = node.boundsInRoot
    val family = generateSequence(node) { it.parent }.map { it.id }.toSet() + node.all().map { it.id }
    val others = root.all().filter { it.id !in family && SemanticsActions.OnClick in it.config && !it.boundsInRoot.isEmpty }.map { it.boundsInRoot }
    val byWidth = max(0f, (least - own.width) / 2)
    val byHeight = max(0f, (least - own.height) / 2)
    var left = own.left - byWidth
    var right = own.right + byWidth
    var top = own.top - byHeight
    var bottom = own.bottom + byHeight
    for (other in others) {
        // Between two small ones the nearer is meant.
        fun half(gap: Float, size: Float) = if (size < least) gap / 2 else 0f
        if (other.left < own.right && other.right > own.left) {
            if (other.bottom <= own.top) top = max(top, other.bottom + half(own.top - other.bottom, other.height))
            if (other.top >= own.bottom) bottom = min(bottom, other.top - half(other.top - own.bottom, other.height))
        }
        if (other.top < own.bottom && other.bottom > own.top) {
            if (other.right <= own.left) left = max(left, other.right + half(own.left - other.right, other.width))
            if (other.left >= own.right) right = min(right, other.left - half(other.left - own.right, other.width))
        }
    }
    return right - left to bottom - top
}

/** What is wrong on the topmost layer. */
internal fun ScreenTest.faults(contrast: Boolean = true, edge: Float = 8f): List<String> {
    rule.waitForIdle()
    val found = mutableListOf<String>()
    val density = rule.density.density
    fun Float.dp() = (this / density).let { if (it == it.toInt().toFloat()) "${it.toInt()}" else "%.1f".format(it) }

    val spokenRoot = top(unmerged = false)
    val stops = top(unmerged = true).all().associateBy { it.id }
    val names = stops.mapValues { it.value.spoken }
    for (node in spokenRoot.all()) {
        val config = node.config
        val acts = SemanticsActions.OnClick in config
        if (!acts || node.boundsInRoot.isEmpty) continue
        val name = names[node.id] ?: node.spoken
        val field = SemanticsActions.SetText in config
        val plain = name in setOf("Close sheet", "Drag handle")
        if (name.none(Char::isLetterOrDigit)) found += "NAMELESS ${node.boundsInRoot}"
        if (!field && !plain && SemanticsProperties.Role !in config) found += "NO ROLE “$name”"
        stops[node.id]?.let { stop ->
            val called = stop.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
            stop.within.filter { it.length > 1 && it.lowercase() in called.lowercase() }.forEach { found += "TWICE “$name”: “$it”" }
        }
        if (!node.partlyAway && !plain) {
            val (wide, high) = reachable(node, spokenRoot, 48 * density)
            if (high < 47.5f * density || wide < 47.5f * density) found += "SMALL TARGET “$name” ${wide.dp()}×${high.dp()}"
        }
    }

    val drawnRoot = top(unmerged = true)
    val width = drawnRoot.size.width
    val messages = drawnRoot.all().filter { SemanticsProperties.LiveRegion in it.config && SemanticsProperties.Text !in it.config }.map { it.boundsInRoot }
    class Words(val node: SemanticsNode, val layout: TextLayoutResult, val lines: List<Rect>, val text: String)
    val words = drawnRoot.all().filter { SemanticsProperties.Text in it.config || SemanticsProperties.EditableText in it.config }.flatMap { node -> node.layouts().map { Words(node, it, node.lines(it), it.layoutInput.text.text) } }
        .filter { !it.node.boundsInRoot.isEmpty && it.text.isNotBlank() }
        // A message at the bottom lies over the page for a moment, and goes by itself.
        .filterNot { word -> messages.any { it.overlaps(word.node.boundsInRoot) } }
    for (one in words) {
        val layout = one.layout
        val last = layout.lineCount - 1
        val shown = one.text.replace('\n', '⏎').take(70)
        val field = SemanticsProperties.EditableText in one.node.config
        val ended = (0..last).any { layout.isLineEllipsized(it) }
        // Without dots it is worse: "৳12,34,56,789" for "৳12,34,56,789.50".
        val gone = !field && layout.getLineEnd(last) < one.text.trimEnd().length
        if (ended) found += "CUT “$shown”" else if (gone) found += "CUT OFF “$shown” after “${one.text.take(layout.getLineEnd(last)).takeLast(12)}”"
        // A line has some room of its own above and below its letters.
        val room = (layout.getLineBottom(last) - layout.getLineTop(last)) / 10
        // A space at the end may hang over the edge.
        val wider = !one.text.last().isWhitespace() && one.lines.any { it.width > one.node.size.width + 1.5f }
        if (!field && !ended && !one.node.partlyAway && (layout.getLineBottom(last) > one.node.size.height + room || wider)) found += "CLIPPED “$shown” ${layout.size} in ${one.node.size}"
        for (line in 0 until last) {
            val end = layout.getLineEnd(line, visibleEnd = false)
            val before = one.text.substring(layout.getLineStart(line), end)
            val after = one.text.substring(end)
            if (before.isEmpty() || after.isEmpty() || after[0].isWhitespace()) continue
            // "−" at the end of a line and "৳350" on the next is an amount in two pieces as well, "4:41" and "pm" a time.
            if (before.last() in "−+" || before.last().isLetterOrDigit() && after[0].isLetterOrDigit() || Regex("\\d:\\d\\d $").containsMatchIn(before) && Regex("^[ap]m\\b").containsMatchIn(after)) {
                found += "BROKEN “${before.take(30)}|${after.take(20)}”"
                break
            }
        }
        // "·" between two phrases, on a line of its own.
        if ((0..last).any { one.text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim().let { line -> line.length == 1 && line[0] in "·−+→" } } && one.text.trim().length > 1) found += "ALONE in “$shown”"
        if (layout.lineCount >= 4 && layout.size.width < 90 * density && one.text.length > 12) found += "SQUEEZED “$shown” in ${layout.size.width.toFloat().dp()} dp, ${layout.lineCount} lines"
        val left = one.lines.minOf { it.left }
        val right = one.lines.maxOf { it.right }
        if (!field && !one.node.partlyAway && (left < edge * density - 1 || right > width - edge * density + 1)) found += "AT THE EDGE “$shown” ${left.dp()}..${right.dp()} of ${width.toFloat().dp()}"
    }
    // Letters over letters.
    for (i in words.indices) for (j in i + 1 until words.size) {
        val a = words[i]
        val b = words[j]
        if (a.node.id == b.node.id || a.text == b.text) continue
        // What is typed says where it is from the field's own corner, label and all.
        if (SemanticsProperties.EditableText in a.node.config || SemanticsProperties.EditableText in b.node.config) continue
        val over = a.lines.any { x ->
            b.lines.any { y ->
                val wide = min(x.right, y.right) - max(x.left, y.left)
                val high = min(x.bottom, y.bottom) - max(x.top, y.top)
                // What has been scrolled under a bar isn't over it.
                wide > 3 && high > 4 * density && a.node.boundsInRoot.overlaps(b.node.boundsInRoot) && !a.node.partlyAway && !b.node.partlyAway
            }
        }
        if (over) found += "OVER EACH OTHER “${a.text.take(30)}” “${b.text.take(30)}”"
    }

    if (contrast) {
        val image = picture()
        fun pixel(x: Int, y: Int) = Color(image.getPixel(x.coerceIn(0, image.width - 1), y.coerceIn(0, image.height - 1)))
        fun back(on: Rect): Color {
            val counts = HashMap<Int, Int>()
            var y = on.top.toInt()
            while (y < on.bottom) {
                var x = on.left.toInt()
                while (x < on.right) {
                    counts.merge(pixel(x, y).toArgb(), 1, Int::plus)
                    x += 2
                }
                y += 2
            }
            return Color(counts.maxBy { it.value }.key)
        }
        val off = words.filter { w -> generateSequence(w.node) { it.parent }.any { SemanticsProperties.Disabled in it.config } }.map { it.node.id }.toSet()
        for (one in words) {
            if (one.node.id in off || one.node.partlyAway) continue
            val place = one.node.positionOnScreen - one.node.positionInRoot
            val on = one.lines.first().translate(place)
            if (on.width < 2 || on.height < 2 || on.bottom > image.height || on.top < 0) continue
            val behind = back(on)
            val style = one.layout.layoutInput.style
            val spans = one.layout.layoutInput.text.spanStyles.map { it.item.color }.filter { it.isSpecified }
            for (color in (listOf(style.color) + spans).filter { it.isSpecified && it.alpha > 0.01f }.distinct()) {
                val seen = Color(color.red * color.alpha + behind.red * (1 - color.alpha), color.green * color.alpha + behind.green * (1 - color.alpha), color.blue * color.alpha + behind.blue * (1 - color.alpha))
                val large = style.fontSize.isSp && (style.fontSize.value >= 24f || style.fontSize.value >= 18.6f && (style.fontWeight ?: FontWeight.Normal) >= FontWeight.Bold)
                val ratio = contrast(seen, behind)
                if (ratio < (if (large) 3.0 else 4.5)) found += "FAINT ${"%.2f".format(ratio)} “${one.text.replace('\n', '⏎').take(40)}” ${hex(seen)} on ${hex(behind)}"
            }
        }
        // Pictures to tap, without words: 3 to 1.
        for (node in spokenRoot.all()) {
            val config = node.config
            if (SemanticsActions.OnClick !in config || node.partlyAway || SemanticsProperties.Disabled in config || !config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() || SemanticsActions.SetText in config) continue
            val on = Rect(node.positionOnScreen, androidx.compose.ui.geometry.Size(node.size.width.toFloat(), node.size.height.toFloat()))
            if (on.width < 4 || on.height < 4 || on.width > 90 * density || on.bottom > image.height || on.top < 0) continue
            val behind = back(on)
            var most = 1.0
            var y = on.top.toInt()
            while (y < on.bottom) {
                var x = on.left.toInt()
                while (x < on.right) {
                    most = max(most, contrast(pixel(x, y), behind))
                    x += 1
                }
                y += 1
            }
            if (most < 3) found += "FAINT PICTURE ${"%.2f".format(most)} “${names[node.id]}” on ${hex(behind)}"
        }
    }
    return found.distinct()
}

private fun hex(color: Color) = "%06X".format(color.toArgb() and 0xFFFFFF)

/** Everything a screen reader stops at on the topmost layer, in the order it is put there: its words, what it is, and how things stand with it. */
internal fun ScreenTest.stops(): List<String> {
    rule.waitForIdle()
    val density = rule.density.density
    val names = top(unmerged = true).all().associate { it.id to it.spoken }
    fun SemanticsNode.name() = names[id].orEmpty()
    return top(unmerged = false).all().filter { it.name().isNotBlank() || SemanticsActions.OnClick in it.config || SemanticsProperties.ProgressBarRangeInfo in it.config }.map { node ->
        val config = node.config
        val marks = buildList {
            config.getOrNull(SemanticsProperties.Role)?.let { add("$it") }
            if (SemanticsActions.SetText in config) add("Field")
            if (SemanticsActions.OnClick in config && SemanticsProperties.Role !in config && SemanticsActions.SetText !in config) add("tappable")
            if (SemanticsProperties.Heading in config) add("HEADING")
            config.getOrNull(SemanticsProperties.Selected)?.let { add(if (it) "selected" else "not selected") }
            config.getOrNull(SemanticsProperties.ToggleableState)?.let { add(if (it == ToggleableState.On) "on" else "off") }
            config.getOrNull(SemanticsProperties.StateDescription)?.let { add("state “$it”") }
            if (SemanticsProperties.Disabled in config) add("disabled")
            config.getOrNull(SemanticsProperties.LiveRegion)?.let { add("live") }
            config.getOrNull(SemanticsProperties.Error)?.let { add("error “$it”") }
            config.getOrNull(SemanticsActions.OnClick)?.label?.let { add("to “$it”") }
            config.getOrNull(SemanticsActions.OnLongClick)?.let { add("long press “${it.label}”") }
            config.getOrNull(SemanticsActions.CustomActions)?.forEach { add("action “${it.label}”") }
            config.getOrNull(SemanticsProperties.PaneTitle)?.let { add("pane “$it”") }
        }
        val at = node.boundsInRoot
        "${(at.left / density).toInt()},${(at.top / density).toInt()} ${(node.size.width / density).toInt()}×${(node.size.height / density).toInt()}  ${node.name().replace("\n", "⏎")}  ${marks.joinToString(" · ").let { if (it.isEmpty()) "" else "[$it]" }}"
    }
}
