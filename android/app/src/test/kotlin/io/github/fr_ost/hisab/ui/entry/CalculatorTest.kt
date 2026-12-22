package io.github.fr_ost.hisab.ui.entry

import io.github.fr_ost.hisab.core.Calc
import io.github.fr_ost.hisab.core.NumberFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The keys of the little calculator, and the rate two amounts mean. */
class CalculatorTest {
    private fun keys(keys: String) = keys.fold("") { sum, key -> press(sum, key) }

    @Test
    fun makesASumOfKeys() {
        assertEquals("1200+350×2", keys("1200+350×2"))
        assertEquals("a second operator takes the first one's place", "1200×2", keys("1200+−×2"))
        assertEquals("nothing to add to yet", "5", keys("+×5"))
        assertEquals("one point, two decimals", "12.34", keys("12.3.45"))
        assertEquals("0.5+0.05", keys(".5+.05"))
        assertEquals("12+3", keys("12.+3"))
        assertEquals("7", keys("007"))
        assertEquals("120", keys("1200+⌫⌫"))
        assertEquals("", keys("5⌫⌫"))
        assertEquals("999999999999", keys("9".repeat(20)))
    }

    @Test
    fun comesToAnAmount() {
        assertEquals(1_900_00L, Calc.evaluate(keys("1200+350×2")))
        assertEquals("a sum half typed counts what is there", 1_200_00L, Calc.evaluate(keys("1200+")))
        assertEquals(333_33L, Calc.evaluate(keys("1000÷3")))
        assertEquals(-50_00L, Calc.evaluate(keys("50−100")))
        assertNull(Calc.evaluate(keys("50÷0")))
    }

    @Test
    fun readsAsWritten() {
        assertEquals("1,20,000 + 350.5 × 2", readable("120000+350.5×2", NumberFormat.SOUTH_ASIAN))
        assertEquals("120,000 − ", readable("120000−", NumberFormat.INTERNATIONAL))
        assertEquals("", readable("", NumberFormat.SOUTH_ASIAN))
    }

    @Test
    fun saysTheRateOfTwoAmounts() {
        assertEquals("$1 = ৳122.50", rateOf(12_250_00, "BDT", 100_00, "USD"))
        assertEquals("the same the other way round", "$1 = ৳122.50", rateOf(100_00, "USD", 12_250_00, "BDT"))
        assertNull(rateOf(null, "USD", 5, "BDT"))
        assertNull(rateOf(5, "USD", 0, "BDT"))
    }
}
