package io.github.fr_ost.hisab.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.ui.kit.BarChart
import io.github.fr_ost.hisab.ui.kit.ChartLine
import io.github.fr_ost.hisab.ui.kit.LineChart
import io.github.fr_ost.hisab.ui.kit.SignedBarChart
import io.github.fr_ost.hisab.ui.kit.axisTicks
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import java.math.BigDecimal
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the charts say and draw at their edges: labels, a month of one day, a bar beside one a thousand times its size. */
@RunWith(RobolectricTestRunner::class)
class ChartsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** What a label stands for, in paisa: "1.25L" is ৳1,25,000. */
    private fun read(label: String): Long {
        val sizes = mapOf("K" to 1_000L, "L" to 100_000L, "Cr" to 10_000_000L, "M" to 1_000_000L, "B" to 1_000_000_000L)
        val unit = label.takeLastWhile { it.isLetter() }
        val number = BigDecimal(label.removeSuffix(unit).replace('−', '-'))
        return number.multiply(BigDecimal.valueOf(sizes[unit] ?: 1L)).movePointRight(2).longValueExact()
    }

    /** Two lines of one axis never say the same, and none says what it isn't. */
    @Test
    fun eachLineOfAnAxisSaysItsOwnAmount() {
        val taka = listOf(1L, 7, 10, 40, 85, 100, 950, 1_250, 1_800, 9_999, 45_000, 99_999, 1_00_000, 1_20_000, 1_82_500, 4_75_000, 9_99_999, 11_20_000, 25_00_000, 99_99_999, 1_05_00_000, 14_25_00_000)
        for (format in NumberFormat.entries) for (highest in taka) {
            // Bars from zero, and what is left below it when more was spent than earned.
            val ranges = listOf(0L to highest, -highest to 0L, -highest / 3 to highest) +
                // A balance that hardly moves, which is drawn without the space under it.
                listOf(0L, highest / 200, highest / 30, highest / 12, highest / 4).map { moved -> (highest - moved).let { it - maxOf(moved, it / 20) } to highest }
            for ((low, high) in ranges) {
                val ticks = axisTicks(low * 100, high * 100)
                assertEquals("from ৳$low to ৳$high, $format", ticks, ticks.map { read(Money.short(it, format)) })
            }
        }
    }

    private fun drawn(chart: @Composable () -> Unit): Bitmap {
        rule.setContent { HisabTheme(false) { Column(Modifier.fillMaxSize().background(Color.White)) { chart() } } }
        rule.waitForIdle()
        return InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
    }

    private fun Bitmap.count(color: Color): Int {
        val pixels = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
        fun near(a: Int, b: Float) = abs(a - b * 255) < 12
        return pixels.count { near(it shr 16 and 255, color.red) && near(it shr 8 and 255, color.green) && near(it and 255, color.blue) }
    }

    /** On the first of a month its line is a single day, which must be seen all the same. */
    @Test
    fun aLineOfOneDayIsSeen() {
        val before = ChartLine(List(30) { (it + 1) * 900_00L }, Color.Gray, strong = false)
        val picture = drawn { LineChart(listOf(before, ChartLine(listOf(6_000_00L) + List(29) { null }, Color.Red)), axis = { Money.short(it) }, label = { "${it + 1}" }, description = "Pace", tip = { null }) }
        assertTrue("a point for the day there is", picture.count(Color.Red) > 10)
    }

    /** A hospital bill in a month of rickshaws: the days with a little are still days with something. */
    @Test
    fun aSmallBarBesideAHugeOneIsStillThere() {
        val days = listOf(listOf(60_00L, 0L), listOf(0L, 4_50_000_00L), listOf(0L, 0L))
        val picture = drawn { BarChart(days, listOf(Color.Red, Color.Blue), axis = { Money.short(it) }, label = { "$it" }, description = "Days", tip = { null }) }
        assertTrue(picture.count(Color.Blue) > 1_000)
        assertTrue("the small one is a thin line", picture.count(Color.Red) in 4..200)
    }

    @Test
    fun soIsAMonthALittleOverspent() {
        var overspent = Color.Unspecified
        val picture = drawn {
            overspent = Hisab.colors.negative
            SignedBarChart(listOf(4_50_000_00L, -60_00L, 0L), axis = { Money.short(it) }, label = { "$it" }, description = "Saved", tip = { null })
        }
        assertTrue(picture.count(overspent) in 4..200)
    }
}
