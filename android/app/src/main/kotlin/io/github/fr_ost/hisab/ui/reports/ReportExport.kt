package io.github.fr_ost.hisab.ui.reports

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.fr_ost.hisab.core.Csv
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.core.reportWorkbook
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.ExportFile
import io.github.fr_ost.hisab.ui.ExportSheet
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The report of one month or year as a file: to read and print, to work on in a spreadsheet, or just its transactions. */
@Composable
internal fun ReportExport(period: ReportPeriod, onClose: () -> Unit) {
    val book = LocalBook.current
    val context = LocalContext.current.applicationContext
    val files = remember(book, period) { reportFiles(context, book, period) }
    val name = if (period is ReportPeriod.Month) Words.month(period.month) else period.key
    ExportSheet("Export $name", files, onClose, subtitle = if (book.hidden) "Your amounts are hidden on the screen, but a file shows them." else null)
}

/** The three files, named as the website names them. Each works its report out when it is made, from the ledger as it is then on the screen. */
internal fun reportFiles(context: Context, book: Book, period: ReportPeriod): List<ExportFile> {
    val count = Words.count(book.analytics.dates(period.from, period.to).size, "transaction")
    return listOf(
        ExportFile("hisab-report-${period.key}.pdf", Files.PDF, "Report (PDF)", "To read, print or send", Lucide.FileText) { file ->
            ReportPdf(context, book, ReportView.of(book, period)).write(file)
        },
        ExportFile("hisab-report-${period.key}.xlsx", Files.XLSX, "Report with transactions (Excel)", "As sheets, with $count", Lucide.FileSpreadsheet) { file ->
            file.writeBytes(reportWorkbook(book.live, ReportView.of(book, period).report, Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()))
        },
        ExportFile("hisab-transactions-${period.key}-${book.today}.csv", Files.CSV, "Transactions (CSV)", "$count in one plain table", Lucide.List) { file ->
            file.writeText(Csv.transactions(book.live, period.from, period.to))
        },
    )
}
