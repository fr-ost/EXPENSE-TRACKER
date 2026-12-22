package io.github.fr_ost.hisab.core

import java.time.LocalDate

/**
 * Dates and times as Hisab writes them, the same words as the website's
 * (src/lib/dates.ts), always in English and with the digits 0-9 — whatever
 * language the phone is set to. Something that isn't a date comes back as it
 * is: showing a date must never fail.
 */
object Words {
    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    private fun LocalDate.monthName() = MONTHS[monthValue - 1]
    private fun LocalDate.dayName() = DAYS[dayOfWeek.value - 1]
    private fun say(value: String, words: (LocalDate) -> String): String = if (Dates.isValid(value)) words(LocalDate.parse(value)) else value

    /** "28 Sep". */
    fun short(value: String): String = say(value) { "${it.dayOfMonth} ${it.monthName().take(3)}" }

    /** "28 Sep 2026". */
    fun medium(value: String): String = say(value) { "${it.dayOfMonth} ${it.monthName().take(3)} ${it.year}" }

    /** "Monday, 28 September 2026". */
    fun long(value: String): String = say(value) { "${it.dayName()}, ${it.dayOfMonth} ${it.monthName()} ${it.year}" }

    /** "Today", "Yesterday", "Tomorrow", "Mon, 28 Sep", or "28 Sep 2025" in another year. */
    fun day(value: String, today: String): String = when {
        !Dates.isValid(value) || !Dates.isValid(today) -> value
        value == today -> "Today"
        value == Dates.addDays(today, -1) -> "Yesterday"
        value == Dates.addDays(today, 1) -> "Tomorrow"
        value.take(4) == today.take(4) -> say(value) { "${it.dayName().take(3)}, ${it.dayOfMonth} ${it.monthName().take(3)}" }
        else -> medium(value)
    }

    /** "today", "yesterday", "tomorrow" or "on 22 Sep": inside a sentence. */
    fun within(value: String, today: String): String = when {
        !Dates.isValid(value) || !Dates.isValid(today) -> value
        value == today -> "today"
        value == Dates.addDays(today, -1) -> "yesterday"
        value == Dates.addDays(today, 1) -> "tomorrow"
        else -> "on ${if (value.take(4) == today.take(4)) short(value) else medium(value)}"
    }

    /** "2026-09" → "September 2026". */
    fun month(key: String): String = say("$key-01") { "${it.monthName()} ${it.year}" }.removeSuffix("-01")

    /** "2026-09" → "Sep 2026". */
    fun monthShort(key: String): String = say("$key-01") { "${it.monthName().take(3)} ${it.year}" }.removeSuffix("-01")

    /** "2026-09" → "Sep". */
    fun monthName(key: String): String = say("$key-01") { it.monthName().take(3) }.removeSuffix("-01")

    /** "14:05" → "2:05 pm". */
    fun time(value: String): String {
        val hour = value.take(2).toIntOrNull() ?: return value
        if (value.length < 5 || value[2] != ':' || hour !in 0..23) return value
        return "${if (hour % 12 == 0) 12 else hour % 12}:${value.substring(3, 5)} ${if (hour < 12) "am" else "pm"}"
    }

    private fun ordinal(n: Int): String = if (n % 100 in 11..13) "${n}th" else "$n${listOf("th", "st", "nd", "rd").getOrElse(n % 10) { "th" }}"

    /** "Monthly on the 3rd", "Weekly on Monday", "Yearly on 3 June". */
    fun schedule(frequency: Frequency, startDate: String): String = say(startDate) {
        when (frequency) {
            Frequency.WEEKLY -> "Weekly on ${it.dayName()}"
            Frequency.MONTHLY -> "Monthly on the ${ordinal(it.dayOfMonth)}${if (it.dayOfMonth >= 29) " (or the month's last day)" else ""}"
            Frequency.YEARLY -> "Yearly on ${it.dayOfMonth} ${it.monthName()}"
        }
    }

    fun scope(scope: ExpenseScope): String = if (scope == ExpenseScope.FAMILY) "Family" else "Personal"

    fun count(n: Int, one: String, many: String = one + "s"): String = "$n ${if (n == 1) one else many}"
}
