package io.github.fr_ost.hisab.core

import java.math.BigDecimal
import java.math.RoundingMode

/** The little calculator behind an amount field: "1200 + 350 × 2" is 1,900. */
object Calc {
    private val TOKEN = Regex("""\s*(?:([0-9]+(?:\.[0-9]*)?|\.[0-9]+)|([-+*/×÷−]))""")

    /** The sum in paisa, or null while it isn't one (nothing typed, or a division by zero). */
    fun evaluate(text: String): Long? {
        val numbers = ArrayDeque<BigDecimal>()
        val operators = ArrayDeque<Char>()
        fun apply(): Boolean {
            val b = numbers.removeLast()
            val a = numbers.removeLast()
            numbers += when (operators.removeLast()) {
                '+' -> a + b
                '-' -> a - b
                '*' -> a * b
                else -> if (b.signum() == 0) return false else a.divide(b, 10, RoundingMode.HALF_UP)
            }
            return true
        }
        fun rank(operator: Char) = if (operator == '+' || operator == '-') 1 else 2

        // A sum still being typed ("1200 +") counts up to its last number.
        val typed = text.trim().trimEnd('+', '-', '*', '/', '×', '÷', '−', ' ')
        if (typed.isEmpty()) return null
        var at = 0
        var number = true
        while (at < typed.length) {
            val match = TOKEN.matchAt(typed, at) ?: return null
            val (digits, sign) = match.destructured
            if (number != digits.isNotEmpty()) return null
            if (digits.isNotEmpty()) {
                numbers += BigDecimal(digits.removeSuffix(".").ifEmpty { "0" })
            } else {
                val operator = when (sign) { "×", "*" -> '*'; "÷", "/" -> '/'; "+" -> '+'; else -> '-' }
                while (operators.isNotEmpty() && rank(operators.last()) >= rank(operator)) if (!apply()) return null
                operators += operator
            }
            number = !number
            at = match.range.last + 1
        }
        while (operators.isNotEmpty()) if (!apply()) return null
        val minor = numbers.last().movePointRight(2).setScale(0, RoundingMode.HALF_UP)
        return if (minor.abs() > BigDecimal.valueOf(Money.MAX_MINOR)) null else minor.toLong()
    }
}
