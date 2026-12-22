package io.github.fr_ost.hisab.ui.reports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.ReportPeriod
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.SmallLedger
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The report on paper: drawn on a picture instead of a PDF, by the same code. */
@RunWith(RobolectricTestRunner::class)
class ReportPdfTest {
    private val today = Dates.today()
    private val month = Dates.monthOf(today)

    /** A word on a page and the room it takes. */
    private class Word(val text: String, val box: RectF)

    /** A picture's canvas that also remembers which words were written where. */
    private class Page(val bitmap: Bitmap, scale: Float) : Canvas(bitmap) {
        val words = mutableListOf<Word>()
        // Where running text starts: the only thing that is moved into its place.
        private var start = PointF()

        init {
            drawColor(Color.WHITE)
            scale(scale, scale)
        }

        override fun translate(dx: Float, dy: Float) {
            super.translate(dx, dy)
            start = PointF(dx, dy)
        }

        override fun restoreToCount(saveCount: Int) {
            super.restoreToCount(saveCount)
            start = PointF()
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            super.drawText(text, x, y, paint)
            remember(text, x, y, paint)
        }

        /** A line of running text. */
        override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
            super.drawText(text, start, end, x, y, paint)
            remember(text.substring(start, end).trimEnd(), this.start.x + x, this.start.y + y, paint)
        }

        private fun remember(text: String, x: Float, y: Float, paint: Paint) {
            assertNull("What a font feature puts in a letter's place is missing from the PDF's text", paint.fontFeatureSettings)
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
            System.getenv("HISAB_SHOTS")?.let { dir -> File(File(dir).apply { mkdirs() }, "pdf-$name-${index + 1}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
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

    /** An amount's digits line up without a font feature (tools/even-digits.py made the fonts so), and between words "1" stays narrow. */
    @Test
    fun theDigitsAreOfOneWidth() {
        for (font in listOf(R.font.geist_regular, R.font.geist_medium, R.font.geist_semibold, R.font.geist_bold)) {
            val pen = Paint().apply { typeface = ApplicationProvider.getApplicationContext<Context>().resources.getFont(font); textSize = 100f }
            assertEquals("0123456789".map { pen.measureText("$it") }.toString(), 1, "0123456789".map { pen.measureText("$it") }.distinct().size)
            pen.fontFeatureSettings = "pnum"
            assertTrue(pen.measureText("1") < pen.measureText("8") * 0.8f)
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

    /** A hospital bill in a month of rickshaws: on paper too, a day with a little is a day with something. */
    @Test
    fun aSmallDayBesideAHugeOneIsStillThere() {
        val days = SmallLedger("2026-12-01").account("cash", 9_00_000).spend(60, "2026-11-05").spend(4_50_000, "2026-11-20").data()
        val page = draw("huge", days, ReportPeriod.Month("2026-11"), scale = 4f).first()
        // Above the "5" under the chart, and above the "6", on which nothing was spent.
        fun blue(day: String): Int {
            val name = page.words.first { it.text == day }.box
            val x = (name.centerX() * 4).toInt()
            return (((name.top - 8f) * 4).toInt() until (name.top * 4).toInt()).count { y -> Color.blue(page.bitmap.getPixel(x, y)) - Color.red(page.bitmap.getPixel(x, y)) > 60 }
        }
        assertTrue("the 5th", blue("5") > 0)
        assertEquals("the 6th", 0, blue("6"))
    }

    @Test
    @Config(qualifiers = "bn-rBD")
    fun aPhoneInBanglaWritesTheSameDigits() {
        assertEquals("bn", Locale.getDefault().language)
        val data = Demo.ledger(today, System.currentTimeMillis())
        listOf(ReportPeriod.Month(Dates.shiftMonth(month, -1)), ReportPeriod.Year(month.take(4).toInt())).forEach { period ->
            val pages = draw("bangla-${period.key.length}", data, period)
            check(pages)
            val words = pages.flatMap { page -> page.words.map { it.text } }
            assertTrue("$words", words.any { "Generated" in it })
            assertEquals(emptyList<String>(), words.filter { word -> word.any { it in '০'..'৯' } })
        }
    }

    @Test
    fun fortyCategoriesAndTwelveAccounts() {
        check(draw("crowded", crowdedLedger(today), ReportPeriod.Month(Dates.shiftMonth(month, -1))))
        check(draw("crowded-year", crowdedLedger(today), ReportPeriod.Year(month.take(4).toInt())))
    }
}
