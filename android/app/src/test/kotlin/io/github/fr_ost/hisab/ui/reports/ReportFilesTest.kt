package io.github.fr_ost.hisab.ui.reports

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Files
import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The files a report can be taken out as, made as the export sheet makes them. (Only a phone can write the PDF; `ReportPdfTest` looks at its pages.) */
@RunWith(RobolectricTestRunner::class)
class ReportFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val today = "2026-09-20"

    private fun files(data: LedgerData, period: ReportPeriod, hidden: Boolean = false) =
        reportFiles(ApplicationProvider.getApplicationContext<Context>(), Book(data, today, hidden), period)

    private fun made(name: String, data: LedgerData, period: ReportPeriod, hidden: Boolean = false): File =
        File(folder.root, name).also { file -> files(data, period, hidden).single { it.name == name }.write(file) }

    private fun File.part(name: String): String = ZipFile(this).use { zip -> zip.getInputStream(zip.getEntry(name)).reader().readText() }

    @Test
    fun namesAndTypes() {
        val data = crowdedLedger(today)
        assertEquals(
            listOf("hisab-report-2026-08.pdf" to Files.PDF, "hisab-report-2026-08.xlsx" to Files.XLSX, "hisab-transactions-2026-08-$today.csv" to Files.CSV),
            files(data, ReportPeriod.Month("2026-08")).map { it.name to it.type },
        )
        assertEquals(listOf("hisab-report-2026.pdf", "hisab-report-2026.xlsx", "hisab-transactions-2026-$today.csv"), files(data, ReportPeriod.Year(2026)).map { it.name })
        assertEquals("0 transactions in one plain table", files(LedgerData(), ReportPeriod.Year(2026)).last().hint)
    }

    @Test
    fun theWorkbookHasTheReportAndItsTransactions() {
        val data = crowdedLedger(today)
        for (period in listOf(ReportPeriod.Month("2026-08"), ReportPeriod.Year(2026))) {
            val file = made("hisab-report-${period.key}.xlsx", data, period)
            val sheets = Regex("""<sheet name="([^"]+)"""").findAll(file.part("xl/workbook.xml")).map { it.groupValues[1] }.toList()
            assertEquals(listOfNotNull("Summary", "Months".takeIf { period is ReportPeriod.Year }, "Categories", "Accounts", "Transactions"), sheets)
            val report = ReportView.of(Book(data, today), period).report
            val rows = file.part("xl/worksheets/sheet${sheets.size}.xml").split("<row ").size - 1
            assertEquals("a line of names and every transaction", report.count + 1, rows)
            val summary = file.part("xl/worksheets/sheet1.xml")
            listOf(report.summary.income, report.summary.expenses, report.statement.opening, report.statement.closing).forEach { assertTrue(Money.decimal(it), "<v>${Money.decimal(it)}</v>" in summary) }
        }
    }

    @Test
    fun theTableHasThePeriodsTransactionsAlsoWhileAmountsAreHidden() {
        val data = crowdedLedger(today)
        val period = ReportPeriod.Month("2026-08")
        val lines = made("hisab-transactions-2026-08-$today.csv", data, period, hidden = true).readText().trim().lines()
        assertEquals(ReportView.of(Book(data, today), period).report.count + 1, lines.size)
        assertTrue(lines.drop(1).all { "2026-08-" in it })
        assertTrue(lines.any { "12345678.90" in it })
        assertEquals(1, made("hisab-transactions-2020-$today.csv", data, ReportPeriod.Year(2020)).readText().trim().lines().size)
    }
}
