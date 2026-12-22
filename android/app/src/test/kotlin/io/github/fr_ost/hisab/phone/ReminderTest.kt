package io.github.fr_ost.hisab.phone

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.LedgerData
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

/** The evening's reminder: when it comes, and when there is nothing to remind of. */
class ReminderTest : PhoneTest() {
    private val alarms get() = alarms(ReminderReceiver::class.java)
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val said get() = manager.activeNotifications.map { it.notification.extras.getString("android.title") }
    private val opened: Boolean get() = ReflectionHelpers.getField<Lazy<*>>(app, "repository\$delegate").isInitialized()

    @Before
    fun allow() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun comes(action: String? = null) {
        val done = deliver(ReminderReceiver(), Intent(app, ReminderReceiver::class.java).setAction(action))
        until("the reminder to finish") { done.isDone }
    }

    private fun localTimes() = alarms.map { Instant.ofEpochMilli(it.triggerAtMs).atZone(ZoneId.systemDefault()) }

    /** The time zone where it is this hour of the day right now. */
    private fun whereItIs(hour: Int) {
        val zone = (-12..14).map { ZoneId.of(if (it <= 0) "Etc/GMT+${-it}" else "Etc/GMT-$it") }.first { LocalTime.now(it).hour == hour }
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    /** Accounts, and nothing recorded today or yesterday. */
    private fun idle(now: Long = System.currentTimeMillis()) = LedgerData(small().settings, small().accounts, Edits.starterCategories(now - 40 * DAY))

    @Test
    fun itIsSetForTheNextTimeAndTakenBack() {
        whereItIs(20)
        app.preferences.reminder.value = "21:00"
        Reminder.schedule(app)
        assertEquals("One for a phone in use, one for a phone asleep", 2, alarms.size)
        assertTrue(alarms.all { it.getType() == AlarmManager.RTC_WAKEUP })
        assertEquals(setOf(LocalDate.now().atTime(21, 0)), localTimes().map { it.toLocalDateTime() }.toSet())
        assertTrue("Within a quarter of an hour", alarms.any { it.windowLengthMs == 15 * 60_000L })
        assertTrue("Also for a phone in deep sleep", alarms.any { it.isAllowWhileIdle })

        app.preferences.reminder.value = "19:30"
        Reminder.schedule(app)
        assertEquals("That time is over for today", setOf(LocalDate.now().plusDays(1).atTime(19, 30)), localTimes().map { it.toLocalDateTime() }.toSet())
        app.preferences.reminder.value = null
        Reminder.schedule(app)
        assertEquals(0, alarms.size)
    }

    @Test
    fun aTimeThatIsNoneSetsNothing() {
        app.preferences.reminder.value = "nine"
        Reminder.schedule(app)
        assertEquals(0, alarms.size)
        comes()
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun itRemindsOnADayWithNothingRecordedAndComesAgainTomorrow() {
        begin(idle())
        whereItIs(21)
        app.preferences.reminder.value = "21:00"
        comes()
        assertEquals(listOf("Record today's spending"), said)
        assertEquals(setOf(LocalDate.now().plusDays(1).atTime(21, 0)), localTimes().map { it.toLocalDateTime() }.toSet())
        // The second alarm of the same evening, or the clock put back a little.
        manager.cancelAll()
        comes()
        assertEquals(emptyList<String>(), said)
        // Another time was chosen: that one is due as well.
        app.preferences.reminder.value = "${LocalTime.now().hour}:00".padStart(5, '0')
        app.preferences.remember("reminder.said", null)
        comes()
        assertEquals(1, said.size)
    }

    @Test
    fun itStaysQuietWhenSomethingWasRecordedByHand() {
        begin(idle().copy(transactions = listOf(entry("Tea"))))
        whereItIs(21)
        app.preferences.reminder.value = "21:00"
        comes()
        assertEquals(emptyList<String>(), said)
        assertEquals(2, alarms.size)
    }

    @Test
    fun whatHisabAddedItselfIsNotRecordedByHand() {
        begin(idle().copy(transactions = listOf(entry("From an SMS").copy(smsKey = "sms:1:0"), entry("Rent").copy(recurringId = "rent", occurrenceDate = "2026-01-01"))))
        whereItIs(21)
        app.preferences.reminder.value = "21:00"
        comes()
        assertEquals(1, said.size)
    }

    @Test
    fun withoutAccountsThereIsNothingToRecordOn() {
        whereItIs(21)
        app.preferences.reminder.value = "21:00"
        comes()
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun pastMidnightItIsStillAboutTheDayBefore() {
        whereItIs(0)
        app.preferences.reminder.value = "23:59"
        val yesterday = LocalDateTime.now().minusDays(1).withHour(22).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        begin(idle().copy(transactions = listOf(entry("Dinner").copy(createdAt = yesterday))))
        comes()
        assertEquals("Dinner was recorded that evening", emptyList<String>(), said)
        app.repository.removeEntries(listOf("Dinner"))
        app.preferences.remember("reminder.said", null)
        comes()
        assertEquals(1, said.size)
    }

    @Test
    fun aRestartAndAnotherTimeZoneSetItAnewWithoutOpeningTheLedger() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Dhaka"))
        app.preferences.reminder.value = "21:00"
        comes(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(setOf(LocalTime.of(21, 0)), localTimes().map { it.toLocalTime() }.toSet())
        val dhaka = alarms.first().triggerAtMs
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        comes(Intent.ACTION_TIMEZONE_CHANGED)
        assertEquals(setOf(LocalTime.of(21, 0)), localTimes().map { it.toLocalTime() }.toSet())
        assertEquals(3 * 3_600_000L, Math.floorMod(dhaka - alarms.first().triggerAtMs, DAY))
        comes(Intent.ACTION_TIME_CHANGED)
        assertEquals(2, alarms.size)
        assertEquals(emptyList<String>(), said)
        assertFalse("None of this needs the ledger", opened)
    }

    @Test
    fun whenTheClocksChangeItKeepsItsTimeOfDay() {
        val zone = ZoneId.of("America/New_York")
        fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        fun next(time: String, now: String) = Instant.ofEpochMilli(Reminder.next(LocalTime.parse(time), zone, at(now))).atZone(zone).toLocalDateTime().toString()
        // The night of 8 March 2026 has no hour from two to three; the one of 1 November has the hour from one to two twice.
        assertEquals("2026-03-08T21:00", next("21:00", "2026-03-07T21:00"))
        assertEquals("2026-03-08T03:30", next("02:30", "2026-03-07T02:30"))
        assertEquals("2026-03-09T02:30", next("02:30", "2026-03-08T03:30"))
        assertEquals("2026-11-01T21:00", next("21:00", "2026-10-31T21:00"))
        assertEquals("2026-11-02T01:30", next("01:30", "2026-11-01T01:30"))
        assertEquals("2026-06-02T21:00", next("21:00", "2026-06-01T21:00"))
        assertEquals("2026-06-01T21:00", next("21:00", "2026-06-01T20:59:59"))
    }
}
