package io.github.fr_ost.hisab.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Dates are ISO strings, "2026-09-28", as on the website: they sort as text,
 * and the backup file and the SMS reader use them as they are. Months are
 * "2026-09". Times of day are "14:30" (to the minute) or "14:30:05".
 */
object Dates {
    private val ISO = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val TIME = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")
    private val TIME_SECONDS = Regex("""^([01]\d|2[0-3]):[0-5]\d:[0-5]\d$""")

    /**
     * A day of the years the website knows too. With one far outside them, what counts on day by day or year by year
     * would not end, and "28/09/2620:15" in a message is a date and a time without a space, not the year 2620.
     */
    fun isValid(value: String): Boolean = ISO.matches(value) && try {
        LocalDate.parse(value).year in 1900..2200
    } catch (_: DateTimeException) {
        false
    }

    fun isTime(value: String): Boolean = TIME.matches(value)

    fun isTimeWithSeconds(value: String): Boolean = TIME_SECONDS.matches(value)

    // Written digit by digit: "%02d".format follows the phone's language, and on
    // a phone set to Bangla it writes ০৯, which is not a date to anything else.
    private fun two(value: Int): String = value.toString().padStart(2, '0')

    fun of(year: Int, month: Int, day: Int): String = "${year.toString().padStart(4, '0')}-${two(month)}-${two(day)}"

    /** "14:05". */
    fun time(hour: Int, minute: Int): String = "${two(hour)}:${two(minute)}"

    fun parse(value: String): LocalDate = LocalDate.parse(value)

    fun addDays(value: String, days: Long): String = parse(value).plusDays(days).toString()

    fun addMonths(value: String, months: Long): String = parse(value).plusMonths(months).toString()

    fun addYears(value: String, years: Long): String = parse(value).plusYears(years).toString()

    fun daysBetween(later: String, earlier: String): Long = ChronoUnit.DAYS.between(parse(earlier), parse(later))

    fun monthOf(value: String): String = value.substring(0, 7)

    fun monthStart(month: String): String = "$month-01"

    fun monthEnd(month: String): String = YearMonth.parse(month).atEndOfMonth().toString()

    fun shiftMonth(month: String, months: Long): String = YearMonth.parse(month).plusMonths(months).toString()

    /** Every day from `from` to `to`, both included. */
    fun days(from: String, to: String): List<String> = generateSequence(parse(from)) { it.plusDays(1) }.takeWhile { it <= parse(to) }.map { it.toString() }.toList()

    fun min(a: String, b: String): String = if (a <= b) a else b

    fun max(a: String, b: String): String = if (a >= b) a else b

    /** Today where the person is. */
    fun today(zone: ZoneId = ZoneId.systemDefault()): String = LocalDate.now(zone).toString()

    /** The time of day where the person is: "14:30", or "14:30:05" with `seconds`. */
    fun now(zone: ZoneId = ZoneId.systemDefault(), seconds: Boolean = false): String =
        LocalTime.now(zone).let { time(it.hour, it.minute) + if (seconds) ":${two(it.second)}" else "" }

    /** A moment (milliseconds since 1970) as the date and time it was where the person is. */
    fun local(instant: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<String, String> {
        val at = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(instant), zone)
        return at.toLocalDate().toString() to time(at.hour, at.minute)
    }
}

/** "Now" for the person: today, and the time of day to the second when known. */
data class Clock(val today: String, val time: String? = null) {
    /**
     * Now, but after what an account is known to have held today. A clock can
     * go back (at the border to India, or because it was wrong), and a message
     * is read as of when it came: what comes now isn't in that balance yet.
     */
    fun after(known: List<Checkpoint>): Clock {
        val last = known.filter { !it.deleted && it.date == today }.mapNotNull { it.time ?: it.loggedTime }.maxOrNull()
        if (time == null || last == null || last <= time) return this
        return copy(time = minOf(LocalTime.parse(last), LocalTime.of(23, 59, 58)).plusSeconds(1).format(DateTimeFormatter.ISO_LOCAL_TIME))
    }

    companion object {
        fun now(zone: ZoneId = ZoneId.systemDefault()) = Clock(Dates.today(zone), Dates.now(zone, seconds = true))

        /** The clock as it stood at a moment (milliseconds since 1970). */
        fun at(instant: Long, zone: ZoneId = ZoneId.systemDefault()): Clock {
            val at = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(instant), zone)
            return Clock(at.toLocalDate().toString(), Dates.time(at.hour, at.minute) + ":" + at.second.toString().padStart(2, '0'))
        }
    }
}
