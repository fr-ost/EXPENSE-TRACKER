package io.github.fr_ost.hisab.ui.reports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.data.Book
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The report on paper: drawn on a picture instead of a PDF, by the same code. */
@RunWith(RobolectricTestRunner::class)
class ReportPdfTest {
    private val today = Dates.today()
    private val month = Dates.monthOf(today)

    /** A word on a page and the room it takes. */
    private class Word(val text: String, val box: RectF)

    /** A picture's canvas that also remembers which words were written where. */
    private class Page(bitmap: Bitmap, private val scale: Float) : Canvas(bitmap) {
        val words = mutableListOf<Word>()

        init {
            drawColor(Color.WHITE)
            scale(scale, scale)
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            super.drawText(text, x, y, paint)
            val width = paint.measureText(text)
            val left = when (paint.textAlign) {
                Paint.Align.RIGHT -> x - width
                Paint.Align.CENTER -> x - width / 2
                else -> x
            }
            if (text.isNotEmpty()) words += Word(text, RectF(left, y - paint.textSize * 0.72f, left + width, y + paint.textSize * 0.2f))
        }
    }

    private fun draw(name: String, data: LedgerData, period: ReportPeriod, scale: Float = 2f): List<Page> {
        val book = Book(data, today).prepare()
        val pdf = ReportPdf(ApplicationProvider.getApplicationContext<Context>(), book, ReportView.of(book, period))
        return (0 until pdf.pageCount).map { index ->
            val bitmap = Bitmap.createBitmap((ReportPdf.WIDTH * scale).toInt(), (ReportPdf.HEIGHT * scale).toInt(), Bitmap.Config.ARGB_8888)
            val page = Page(bitmap, scale)
            pdf.draw(index, page)
            System.getenv("HISAB_SHOTS")?.let { dir -> File(dir, "pdf-$name-${index + 1}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            page
        }
    }

    private fun check(pages: List<Page>) {
        pages.forEachIndexed { index, page ->
            assertTrue("${page.words.last().text} on page ${index + 1}", page.words.any { it.text.endsWith("Page ${index + 1} of ${pages.size}") })
            page.words.forEach { word ->
                assertTrue("\"${word.text}\" leaves page ${index + 1}: ${word.box}", word.box.left >= 47f && word.box.right <= ReportPdf.WIDTH - 47f && word.box.top >= 40f && word.box.bottom <= ReportPdf.HEIGHT - 24f)
            }
            for (i in page.words.indices) for (j in i + 1 until page.words.size) {
                val a = page.words[i]
                val b = page.words[j]
                assertTrue("\"${a.text}\" and \"${b.text}\" overlap on page ${index + 1}", !RectF.intersects(a.box, b.box))
            }
        }
    }

    @Test
    fun aMonth() = check(draw("month", Demo.ledger(today, System.currentTimeMillis()), ReportPeriod.Month(month)))

    @Test
    fun aYear() = check(draw("year", Demo.ledger(today, System.currentTimeMillis()), ReportPeriod.Year(month.take(4).toInt())))

    @Test
    fun aMonthWithNothingInIt() {
        val pages = draw("empty", Demo.ledger(today, System.currentTimeMillis()), ReportPeriod.Month(Dates.shiftMonth(month, -30)))
        check(pages)
        assertEquals(1, pages.size)
    }

    @Test
    fun fortyCategoriesAndTwelveAccounts() {
        check(draw("crowded", crowdedLedger(today), ReportPeriod.Month(Dates.shiftMonth(month, -1))))
        check(draw("crowded-year", crowdedLedger(today), ReportPeriod.Year(month.take(4).toInt())))
    }
}
