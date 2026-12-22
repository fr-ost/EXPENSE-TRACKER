package io.github.fr_ost.hisab.ui.reports

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withTranslation
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.kit.axisTicks
import io.github.fr_ost.hisab.ui.theme.LightColors
import io.github.fr_ost.hisab.ui.title
import java.io.File

/**
 * A report on paper: the page's figures in the page's order, on A4 (in
 * points). Everything is placed first and drawn afterwards, on whatever
 * canvas is handed in, a PDF's or in a test a picture's. Letters Geist
 * doesn't have (৳ and Bengali names) come from the phone's own fonts. No font
 * features here: what they put in a digit's place has no character of its own,
 * and Android would leave it out of the PDF's text.
 */
class ReportPdf(context: Context, private val book: Book, private val view: ReportView) {
    private val report = view.report
    private val regular = context.resources.getFont(R.font.geist_regular)
    private val medium = context.resources.getFont(R.font.geist_medium)
    private val bold = context.resources.getFont(R.font.geist_semibold)

    private val pages = mutableListOf<MutableList<(Canvas) -> Unit>>()
    private var y = TOP

    val pageCount: Int get() = pages.size

    init {
        newPage()
        opening()
        keyFigures()
        statement()
        if (report.period is ReportPeriod.Month) days() else months()
        standsOut()
        scopes()
        categories("Spending by category", view.spending)
        categories("Income by source", view.income)
        accounts()
        footers()
    }

    /** Draw one page, counted from 0, at 72 points an inch. */
    fun draw(page: Int, canvas: Canvas) = pages[page].forEach { it(canvas) }

    fun write(file: File) {
        val document = PdfDocument()
        try {
            pages.indices.forEach { index ->
                val page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, index + 1).create())
                draw(index, page.canvas)
                document.finishPage(page)
            }
            file.outputStream().use(document::writeTo)
        } finally {
            document.close()
        }
    }

    // ---- Pens ------------------------------------------------------------------

    private fun pen(size: Float, color: Int = INK, face: Typeface = regular, end: Boolean = false, spacing: Float = 0f) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        // Letters keep their true widths: rounded to whole points they would stand unevenly on paper.
        hinting = Paint.HINTING_OFF
        typeface = face
        textSize = size
        this.color = color
        textAlign = if (end) Paint.Align.RIGHT else Paint.Align.LEFT
        letterSpacing = spacing
    }

    private fun line(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeWidth = width; style = Paint.Style.STROKE }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    // Files always show the amounts, also while the screen hides them.
    private fun money(minor: Long, currency: String = report.currency, sign: Money.Sign = Money.Sign.NEGATIVE): String =
        Money.format(minor, currency, book.settings.numberFormat, alwaysDecimals = true, sign = sign)

    // ---- Placing ---------------------------------------------------------------

    private fun mark(drawing: (Canvas) -> Unit) { pages.last() += drawing }

    private fun newPage() {
        pages += mutableListOf<(Canvas) -> Unit>()
        y = TOP
    }

    /** What comes next needs `height` in one piece. */
    private fun need(height: Float) { if (y + height > BOTTOM) newPage() }

    private fun text(value: String, x: Float, baseline: Float, pen: TextPaint) = mark { it.drawText(value, x, baseline, pen) }

    private fun rule(at: Float, color: Int = RULE, width: Float = 0.5f) {
        val pen = line(color, width)
        mark { it.drawLine(LEFT, at, RIGHT, at, pen) }
    }

    /** Running text over as many lines as it takes. */
    private fun paragraph(value: String, pen: TextPaint, after: Float = 0f) {
        val lines = StaticLayout.Builder.obtain(value, 0, value.length, pen, (RIGHT - LEFT).toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1f).setIncludePad(false).build()
        need(lines.height.toFloat())
        val top = y
        mark { canvas -> canvas.withTranslation(LEFT, top) { lines.draw(this) } }
        y += lines.height + after
    }

    /** The name of a part, kept on one page with the `keep` points that follow it. */
    private fun heading(title: String, note: String? = null, keep: Float) {
        if (y > TOP) y += 18f
        need((if (note == null) 20f else 34f) + keep)
        text(title, LEFT, y + 12f, pen(12f, face = bold))
        y += 20f
        if (note != null) paragraph(note, pen(8.5f, FAINT), after = 5f)
    }

    // ---- Tables ----------------------------------------------------------------

    private class Column(val name: String, val end: Boolean = true)

    /** `dot` is a category's colour in front of the words; `note` a quiet line under them. */
    private class Cell(val text: String, val color: Int = INK, val dot: Int? = null, val note: String? = null)

    /** A row with its first cell's words already over the lines they take. */
    private class Row(val cells: List<Cell>, val name: List<String>, val strong: Boolean) {
        val height = PADDING + name.size * LINE + if (cells[0].note != null) NOTE else 0f
    }

    /**
     * Rows under a line of names, and a title over them. The first column
     * takes the room the others leave, over two lines if need be, and a name
     * too long even for that ends in "…". Amounts are never cut: when they
     * need more room than there is, the whole table is set smaller. A short
     * table stays in one piece; where a long one goes on over a new page, the
     * names come again, and no row is split.
     */
    private fun table(columns: List<Column>, rows: List<List<Cell>>, total: List<Cell>? = null, title: String? = null, note: String? = null) {
        val named = columns.any { it.name.isNotEmpty() }
        val all = rows + listOfNotNull(total)
        var size = 9.5f
        var widths = widths(columns, all, size)
        while (size > 5f && widths.first() < 130f) {
            size -= 0.5f
            widths = widths(columns, all, size)
        }
        val ends = widths.runningFold(LEFT) { at, width -> at + width }.drop(1)
        val quiet = pen(8f, MUTED)
        fun start(cell: Cell) = if (cell.dot == null) LEFT else LEFT + 12f
        fun room(cell: Cell) = ends[0] - start(cell) - GAP

        val laid = all.mapIndexed { index, cells ->
            val strong = total != null && index == all.lastIndex
            Row(cells, fold(cells[0].text, pen(size, face = if (strong) bold else regular), room(cells[0])), strong)
        }

        fun names() {
            if (!named) return
            columns.forEachIndexed { i, column -> text(column.name, if (column.end) ends[i] else LEFT, y + 11f, pen(minOf(8.5f, size), MUTED, medium, column.end)) }
            y += NAMES
            rule(y, RULE_STRONG, 0.6f)
        }

        fun draw(row: Row) {
            val face = if (row.strong) bold else regular
            val first = row.cells[0]
            // The first baseline: the lines as a block in the middle of the row.
            var baseline = y + PADDING / 2 + LINE / 2 + size * 0.36f
            if (first.dot != null) {
                val color = fill(first.dot)
                val at = baseline - size * 0.34f
                mark { it.drawCircle(LEFT + 3f, at, 2.6f, color) }
            }
            row.name.forEach { line ->
                text(line, start(first), baseline, pen(size, first.color, face))
                baseline += LINE
            }
            if (first.note != null) text(cut(first.note, quiet, room(first)), start(first), baseline - 1f, quiet)
            row.cells.forEachIndexed { i, cell -> if (i > 0) text(cell.text, ends[i], y + row.height / 2 + size * 0.36f, pen(size, cell.color, face, end = true)) }
            y += row.height
            rule(y)
        }

        if (title != null) {
            fun height(rows: List<Row>) = (if (named) NAMES else 0f) + rows.map { it.height }.sum()
            heading(title, note, keep = height(laid).takeIf { it <= SHORT } ?: height(laid.take(3)))
        }
        names()
        laid.forEachIndexed { index, row ->
            // The total stays with the row above it.
            val together = row.height + if (total != null && index == rows.lastIndex) laid.last().height else 0f
            if (y + together > BOTTOM) {
                newPage()
                names()
            }
            draw(row)
        }
    }

    private fun widths(columns: List<Column>, rows: List<List<Cell>>, size: Float): List<Float> {
        val words = pen(size, face = bold)
        val names = pen(minOf(8.5f, size), face = medium)
        val others = (1..columns.lastIndex).map { i -> maxOf(names.measureText(columns[i].name), rows.maxOfOrNull { words.measureText(it[i].text) } ?: 0f) + GAP }
        return listOf(RIGHT - LEFT - others.sum()) + others
    }

    /** A name over one or two lines, broken where its script allows it. */
    private fun fold(value: String, pen: TextPaint, room: Float): List<String> {
        if (pen.measureText(value) <= room) return listOf(value)
        val lines = StaticLayout.Builder.obtain(value, 0, value.length, pen, room.toInt().coerceAtLeast(1)).build()
        val end = lines.getLineEnd(0)
        return listOf(value.take(end).trimEnd(), cut(value.drop(end), pen, room)).filter { it.isNotEmpty() }
    }

    private fun cut(value: String, pen: TextPaint, room: Float): String = TextUtils.ellipsize(value, pen, room, TextUtils.TruncateAt.END).toString()

    // ---- The report ------------------------------------------------------------

    private fun opening() {
        text("HISAB", LEFT, y + 7f, pen(9f, FAINT, medium, spacing = 0.18f))
        y += 22f
        val title = pen(20f, face = bold, spacing = -0.015f)
        while (title.measureText(report.title) > RIGHT - LEFT) title.textSize -= 0.5f
        text(report.title, LEFT, y + 18f, title)
        y += 30f
        val facts = listOfNotNull(
            "${Words.medium(report.from)} – ${Words.medium(report.to)}",
            "Amounts in ${report.currency}",
            report.ratesInWords().ifEmpty { null },
            "Generated ${Words.medium(book.today)}",
        )
        paragraph(facts.joinToString("  ·  "), pen(9f, MUTED), after = 12f)
    }

    private fun keyFigures() {
        val s = report.summary
        fun change(change: Change?): String = when (change) {
            is Change.Moved -> "${if (change.up) "+" else "−"}${change.by} ${change.against}"
            is Change.Said -> change.words
            null -> ""
        }
        val before = view.before
        val figures = listOf(
            Triple("Income", money(s.income), before?.let { Change.of(s.income, it.summary.income, it) }),
            Triple("Spending", money(s.expenses), before?.let { Change.of(s.expenses, it.summary.expenses, it) }),
            Triple("Saved", money(s.netSavings), before?.let { Change.of(s.netSavings, it.summary.netSavings, it) }),
            Triple("Savings rate", s.savingsRate?.let(Money::percent) ?: "—", before?.let { Change.ofRate(s.savingsRate, it.summary.savingsRate, it) }),
        )
        val height = if (before == null) 56f else 70f
        val top = y
        val box = fill(BOX)
        mark { it.drawRoundRect(RectF(LEFT, top, RIGHT, top + height), 8f, 8f, box) }
        val wide = (RIGHT - LEFT - 2 * 14f) / figures.size
        val value = pen(13f, face = bold)
        while (figures.any { value.measureText(it.second) > wide - 12f }) value.textSize -= 0.25f
        val quiet = pen(8f, MUTED)
        while (figures.any { quiet.measureText(change(it.third)) > wide - 12f }) quiet.textSize -= 0.25f
        figures.forEachIndexed { i, (label, amount, change) ->
            val x = LEFT + 14f + i * wide
            text(label, x, top + 20f, pen(8.5f, MUTED))
            text(amount, x, top + 38f, value)
            text(change(change), x, top + 54f, quiet)
        }
        y += height
        if (report.isEmpty) {
            y += 8f
            paragraph("Nothing is recorded in ${report.label}.", pen(8.5f, MUTED))
        }
        report.statement.leftOut.forEach { left ->
            y += 8f
            paragraph("${left.currency} has no exchange rate, so this report leaves out ${left.inWords { money(it, left.currency) }}.", pen(8.5f, MUTED))
        }
    }

    private fun statement() {
        val s = report.summary
        val statement = report.statement
        val rows = buildList {
            add(listOf(Cell("Opening balance", note = view.openingNote()), Cell(money(statement.opening))))
            statement.changes.forEach { change ->
                add(listOf(Cell(change.kind.title, note = report.noteFor(change.kind) { money(it) }), Cell(money(change.amount, sign = Money.Sign.ALWAYS))))
            }
        }
        table(listOf(Column("", end = false), Column("")), rows, listOf(Cell("Closing balance", note = view.closingNote(book)), Cell(money(statement.closing))), title = "Statement")
        if (s.transferCount > 0) {
            y += 7f
            paragraph("${Words.count(s.transferCount, "move")} between your own accounts, ${money(s.transfers)} in all, ${if (s.transferCount == 1) "is" else "are"} neither income nor spending.", pen(8.5f, MUTED))
        }
    }

    private fun days() {
        if (report.summary.expenses == 0L) return
        heading("Daily spending", keep = CHART)
        chart(report.daily.map { listOf(it.second) }, listOf(EXPENSE)) { "${it + 1}" }
    }

    private fun months() {
        val months = report.months
        val s = report.summary
        heading("Month by month", keep = CHART + 70f)
        if (months.any { it.income > 0 || it.expenses > 0 }) {
            chart(months.map { listOf(it.income, it.expenses) }, listOf(INCOME, EXPENSE), listOf("Income", "Spending")) { Words.monthName(months[it].month) }
            y += 8f
        }
        table(
            listOf(Column("Month", end = false), Column("Income"), Column("Spending"), Column("Saved"), Column("Savings rate")),
            months.map { listOf(Cell(Words.month(it.month)), Cell(money(it.income)), Cell(money(it.expenses)), Cell(money(it.savings)), Cell(it.savingsRate?.let(Money::percent) ?: "—")) },
            listOf(Cell("Total"), Cell(money(s.income)), Cell(money(s.expenses)), Cell(money(s.netSavings)), Cell(s.savingsRate?.let(Money::percent) ?: "—")),
        )
    }

    private fun standsOut() {
        val rows = listOfNotNull(
            view.highestDay?.let { listOf(Cell("Highest day", note = Words.long(it.date)), Cell(money(it.spent))) },
            report.highestMonth?.let { listOf(Cell("Highest month", note = Words.month(it.month)), Cell(money(it.expenses))) },
            view.spending.firstOrNull { it.category != null }?.let { listOf(Cell("Largest category", note = "${it.category?.name} · ${share(it.share, it.total)} of spending"), Cell(money(it.total))) },
            view.largest?.let { listOf(Cell("Largest expense", note = "${book.title(it.entry)} · ${Words.medium(it.entry.date)}"), Cell(money(it.worth))) },
        )
        if (rows.isNotEmpty()) table(listOf(Column("", end = false), Column("")), rows, title = "Worth knowing")
    }

    private fun scopes() {
        if (report.summary.expenses == 0L) return
        table(
            listOf(Column("Spent for", end = false), Column("Transactions"), Column("Share"), Column("Amount")),
            view.scopes.map { listOf(Cell(Words.scope(it.scope), dot = LightColors.palette(if (it.scope == ExpenseScope.FAMILY) "terracotta" else "violet").toArgb()), Cell("${it.count}"), Cell(share(it.share, it.total)), Cell(money(it.total))) },
            title = "Personal and Family",
        )
    }

    private fun categories(title: String, lines: List<CategoryLine>) {
        if (lines.isEmpty()) return
        val before = view.before
        fun change(change: Change?) = when (change) {
            is Change.Moved -> "${if (change.up) "+" else "−"}${change.by}"
            is Change.Said -> change.brief
            null -> ""
        }
        fun cells(name: String, dot: Int?, count: Int, share: String, change: String, total: Long) =
            listOfNotNull(Cell(name, dot = dot), Cell("$count"), Cell(share), if (before == null) null else Cell(change, MUTED), Cell(money(total)))
        table(
            listOfNotNull(Column("Category", end = false), Column("Transactions"), Column("Share"), before?.let { Column("vs ${it.span.name}") }, Column("Amount")),
            lines.map { cells(it.category?.name ?: "Without a category", LightColors.palette(it.category?.color).toArgb(), it.count, share(it.share, it.total), change(it.change), it.total) },
            cells("Total", null, lines.sumOf { it.count }, "", "", lines.sumOf { it.total }),
            title,
        )
    }

    private fun accounts() {
        val accounts = report.accounts
        if (accounts.isEmpty()) return
        val corrected = accounts.any { it.corrections != 0L }
        table(
            listOfNotNull(Column("Account", end = false), Column("Opening"), Column("In"), Column("Out"), if (corrected) Column("Corrections") else null, Column("Closing")),
            accounts.map { a ->
                fun cell(amount: Long, sign: Money.Sign = Money.Sign.NEGATIVE) = Cell(money(amount, a.account.currency, sign))
                listOfNotNull(Cell(a.account.name), cell(a.opening), cell(a.inflow), cell(a.outflow), when {
                    !corrected -> null
                    a.corrections == 0L -> Cell("—", FAINT)
                    else -> cell(a.corrections, Money.Sign.ALWAYS)
                }, cell(a.closing))
            },
            title = "Account activity", note = "Opening and closing balances for the period, in each account's own currency.",
        )
    }

    private fun footers() {
        val pen = pen(8f, FAINT).apply { textAlign = Paint.Align.CENTER }
        pages.forEachIndexed { index, page -> page += { it.drawText("Hisab  ·  ${report.label}  ·  Page ${index + 1} of ${pages.size}", WIDTH / 2f, HEIGHT - 30f, pen) } }
    }

    // ---- The chart ---------------------------------------------------------------

    /** Bars from zero, a group for each day or month, with a quiet axis: the page's chart on paper. */
    private fun chart(values: List<List<Long>>, colors: List<Int>, names: List<String> = emptyList(), label: (Int) -> String) {
        val ticks = axisTicks(0, values.maxOf { it.max() }, wanted = 3)
        val words = pen(7.5f, MUTED)
        val ends = pen(7.5f, MUTED, end = true)
        val axis = ticks.map { Money.short(it, book.settings.numberFormat) }
        if (names.isNotEmpty()) {
            var x = LEFT
            names.forEachIndexed { i, name ->
                val at = x
                val top = y
                val color = fill(colors[i])
                mark { it.drawCircle(at + 3f, top + 5f, 2.6f, color) }
                val pen = pen(8.5f, MUTED)
                text(name, x + 10f, y + 8f, pen)
                x += 10f + pen.measureText(name) + 16f
            }
            y += 16f
        }
        val left = LEFT + axis.maxOf { words.measureText(it) } + 8f
        val top = y + 4f
        val bottom = top + CHART - 40f
        fun height(value: Long) = bottom - (bottom - top) * (value.toFloat() / ticks.last().toFloat())
        val grid = line(RULE, 0.5f)
        ticks.forEachIndexed { i, tick ->
            val at = height(tick)
            mark { it.drawLine(left, at, RIGHT, at, grid) }
            text(axis[i], left - 6f, at + 2.6f, ends)
        }
        val slot = (RIGHT - left) / values.size
        val width = minOf(slot * 0.66f / colors.size, 15f)
        val centred = pen(7.5f, MUTED).apply { textAlign = Paint.Align.CENTER }
        values.forEachIndexed { i, group ->
            val centre = left + slot * (i + 0.5f)
            text(label(i), centre, bottom + 11f, centred)
            group.forEachIndexed { series, value ->
                if (value <= 0) return@forEachIndexed
                val start = centre - width * colors.size / 2 + series * width
                val round = minOf(width / 2, 2f)
                // Beside a very large one a small one is still a thin line, as on the page.
                val end = minOf(height(value), bottom - 0.75f)
                val bar = Path().apply { addRoundRect(RectF(start + 0.4f, end, start + width - 0.4f, bottom), floatArrayOf(round, round, round, round, 0f, 0f, 0f, 0f), Path.Direction.CW) }
                val color = fill(colors[series])
                mark { it.drawPath(bar, color) }
            }
        }
        y = bottom + 16f
    }

    companion object {
        const val WIDTH = 595
        const val HEIGHT = 842
        private const val LEFT = 48f
        private const val RIGHT = WIDTH - 48f
        private const val TOP = 48f
        private const val BOTTOM = HEIGHT - 48f
        /** Between columns. */
        private const val GAP = 14f
        /** Of a table's row: above and below its words, a line of them, and the quiet line under them. */
        private const val PADDING = 5.5f
        private const val LINE = 11.5f
        private const val NOTE = 10.5f
        /** The line of names over a table, and how high a table may be to be kept on one page. */
        private const val NAMES = 17f
        private const val SHORT = 250f
        private const val CHART = 110f

        private const val INK = 0xFF0E0E12.toInt()
        private const val MUTED = 0xFF5C5C69.toInt()
        private const val FAINT = 0xFF8A8A97.toInt()
        private const val RULE = 0xFFE6E6EA.toInt()
        private const val RULE_STRONG = 0xFFC9C9D1.toInt()
        private const val BOX = 0xFFF7F7F9.toInt()
        private const val INCOME = 0xFF2E9E62.toInt()
        private const val EXPENSE = 0xFF3A7BD5.toInt()
    }
}
