package io.github.fr_ost.hisab.core

import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A small Excel file: sheets of text and money, the first row bold on grey.
 * An .xlsx is a zip of a few XML files, so no library is needed. A cell is
 * text, a Long (paisa, shown as money), an Int (a plain number), a decimal
 * number as text in `Number`, or null (empty).
 */
object Xlsx {
    data class Column(val header: String, val width: Int)

    /** A number that isn't money, written exactly as it is ("122.45"). */
    data class Number(val value: String)

    data class Sheet(
        val name: String,
        val columns: List<Column>,
        val rows: List<List<Any?>>,
        /** The heading stays while the rows scroll, with a filter arrow on each column. */
        val list: Boolean = false,
    )

    fun write(sheets: List<Sheet>, createdAt: String = "2026-01-01T00:00:00Z"): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun file(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            file("[Content_Types].xml", HEAD + """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/><Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>""" +
                sheets.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } + "</Types>")
            file("_rels/.rels", HEAD + """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/></Relationships>""")
            file("docProps/core.xml", HEAD + """<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><dc:creator>Hisab</dc:creator><dcterms:created xsi:type="dcterms:W3CDTF">${text(createdAt)}</dcterms:created></cp:coreProperties>""")
            file("xl/workbook.xml", HEAD + """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
                sheets.mapIndexed { i, s -> """<sheet name="${text(s.name.take(31))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") + "</sheets>" +
                sheets.mapIndexedNotNull { i, s ->
                    if (!s.list) null else """<definedName name="_xlnm._FilterDatabase" localSheetId="$i" hidden="1">'${text(s.name.replace("'", "''"))}'!${'$'}A${'$'}1:${'$'}${letters(s.columns.size - 1)}${'$'}1</definedName>"""
                }.joinToString("").let { if (it.isEmpty()) "" else "<definedNames>$it</definedNames>" } + "</workbook>")
            file("xl/_rels/workbook.xml.rels", HEAD + """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                sheets.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } +
                """<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            file("xl/styles.xml", HEAD + STYLES)
            sheets.forEachIndexed { index, sheet ->
                zip.putNextEntry(ZipEntry("xl/worksheets/sheet${index + 1}.xml"))
                // Row by row: a list of twenty thousand entries, as one text, needs more memory than a small phone gives.
                OutputStreamWriter(zip, Charsets.UTF_8).buffered().run {
                    sheet(sheet, index == 0)
                    flush()
                }
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private const val HEAD = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" + "\n"

    // Cell styles: 0 plain, 1 heading (bold on grey), 2 money.
    private const val STYLES = """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00;[Red]\-#,##0.00"/></numFmts><fonts count="2"><font><sz val="11"/><name val="Calibri"/><family val="2"/></font><font><b/><sz val="11"/><name val="Calibri"/><family val="2"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF4F4F6"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""

    private fun Appendable.sheet(sheet: Sheet, selected: Boolean) {
        append(HEAD)
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetViews><sheetView workbookViewId="0"${if (selected) " tabSelected=\"1\"" else ""}""")
        if (sheet.list) append("""><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView>""") else append("/>")
        append("</sheetViews><cols>")
        sheet.columns.forEachIndexed { i, c -> append("""<col min="${i + 1}" max="${i + 1}" width="${c.width}" customWidth="1"/>""") }
        append("</cols><sheetData>")
        (listOf(sheet.columns.map { it.header }) + sheet.rows).forEachIndexed { r, cells ->
            append("""<row r="${r + 1}">""")
            cells.forEachIndexed { c, value -> cell(value, "${letters(c)}${r + 1}", heading = r == 0) }
            append("</row>")
        }
        append("</sheetData>")
        if (sheet.list) append("""<autoFilter ref="A1:${letters(sheet.columns.size - 1)}1"/>""")
        append("</worksheet>")
    }

    private fun Appendable.cell(value: Any?, ref: String, heading: Boolean) {
        when (value) {
            null, "" -> if (heading) append("""<c r="$ref" s="1"/>""")
            is Long -> append("""<c r="$ref" s="2"><v>${Money.decimal(value)}</v></c>""")
            is Int -> append("""<c r="$ref"><v>$value</v></c>""")
            is Number -> append("""<c r="$ref"><v>${value.value}</v></c>""")
            else -> append("""<c r="$ref" t="inlineStr"${if (heading) " s=\"1\"" else ""}><is><t xml:space="preserve">${text(value.toString().take(32_000))}</t></is></c>""")
        }
    }

    /** Column 0 is A, 26 is AA. */
    private fun letters(index: Int): String = if (index < 26) "${'A' + index}" else letters(index / 26 - 1) + ('A' + index % 26)

    /** Safe inside XML: markup escaped, and characters XML doesn't allow left out. */
    private fun text(value: String): String = buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '&' -> append("&amp;")
                c == '<' -> append("&lt;")
                c == '>' -> append("&gt;")
                c == '"' -> append("&quot;")
                c == '\t' || c == '\n' -> append(c)
                c == '\r' -> append("&#13;")
                c.isHighSurrogate() && i + 1 < value.length && value[i + 1].isLowSurrogate() -> append(c).append(value[++i])
                c < ' ' || c.isSurrogate() || c == '\uFFFE' || c == '\uFFFF' -> Unit
                else -> append(c)
            }
            i++
        }
    }
}

/** Entries as an Excel file: the CSV's columns, with a heading that stays and filter arrows. */
fun entriesWorkbook(data: LedgerData, entries: List<Transaction>, createdAt: String): ByteArray = Xlsx.write(listOf(transactionsSheet(data, entries)), createdAt)

private fun transactionsSheet(data: LedgerData, entries: List<Transaction>) = Xlsx.Sheet(
    "Transactions",
    ExportRow.COLUMNS.map { Xlsx.Column(it.header, it.width) },
    ExportRow.of(data, entries).map { row -> row.cells.map { if (it is String) Csv.safeText(it) else it } },
    list = true,
)

/** A report as an Excel file: summary, months (for a year), categories, accounts, and the entries themselves. */
fun reportWorkbook(data: LedgerData, report: Report, createdAt: String): ByteArray {
    fun percent(value: Double?) = value?.let { Money.percent(it) } ?: "—"
    val s = report.summary
    val summary = Xlsx.Sheet(
        "Summary",
        listOf(Xlsx.Column("Report — ${report.label}", 50), Xlsx.Column(report.currency, 20)),
        buildList {
            add(listOf("Income", s.income))
            add(listOf("Spending (expenses + transfers counted as expense)", s.expenses))
            add(listOf("   Direct expenses", s.directExpenses))
            add(listOf("   Transfers counted as expense", s.transferExpenses))
            add(listOf("Net savings (income − spending)", s.netSavings))
            add(listOf("Savings rate", percent(s.savingsRate)))
            add(listOf("Transfers between accounts (not spending)", s.transfers))
            add(listOf("Balance corrections (not income or spending)", s.adjustments))
            add(emptyList())
            add(listOf("Opening balance", report.statement.opening))
            report.statement.changes.forEach { add(listOf("   ${it.kind.title}", it.amount)) }
            add(listOf("Closing balance", report.statement.closing))
            report.statement.leftOut.forEach { add(listOf("Not counted: ${it.currency}, which has no exchange rate")) }
            add(emptyList())
            report.scopes.forEach { add(listOf("${Words.scope(it.scope)} spending", it.total)) }
            if (report.rates.isNotEmpty()) {
                add(emptyList())
                report.rates.forEach { (currency, rate) -> add(listOf("Exchange rate: 1 $currency in ${report.currency}", Xlsx.Number(rate))) }
            }
        },
    )
    val months = Xlsx.Sheet(
        "Months",
        listOf(Xlsx.Column("Month", 18), Xlsx.Column("Income", 16), Xlsx.Column("Spending", 16), Xlsx.Column("Savings", 16), Xlsx.Column("Savings rate", 14)),
        report.months.map { listOf(Words.month(it.month), it.income, it.expenses, it.savings, percent(it.savingsRate)) },
    )
    fun rows(kind: String, totals: List<CategoryTotal>) = totals.map { listOf(kind, Csv.safeText(it.category.name), it.total, percent(it.share), it.count) }
    val categories = Xlsx.Sheet(
        "Categories",
        listOf(Xlsx.Column("Kind", 12), Xlsx.Column("Category", 24), Xlsx.Column("Amount", 16), Xlsx.Column("Share", 10), Xlsx.Column("Transactions", 14)),
        rows("Spending", report.categories) + rows("Income", report.incomeCategories),
    )
    val accounts = Xlsx.Sheet(
        "Accounts",
        listOf(Xlsx.Column("Account", 24), Xlsx.Column("Currency", 10), Xlsx.Column("Opening", 16), Xlsx.Column("Money in", 16), Xlsx.Column("Money out", 16), Xlsx.Column("Corrections", 16), Xlsx.Column("Closing", 16)),
        report.accounts.map { listOf(Csv.safeText(it.account.name), it.account.currency, it.opening, it.inflow, it.outflow, it.corrections, it.closing) },
    )
    val entries = transactionsSheet(data, ExportRow.between(data, report.from, report.to))
    return Xlsx.write(listOfNotNull(summary, months.takeIf { report.months.isNotEmpty() }, categories, accounts, entries), createdAt)
}
