package io.github.fr_ost.hisab.phone

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which messages came late because the phone keeps Hisab from running, and which because it was off, locked or not asked to read yet. */
class LateSmsTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour

    private fun late(vararg arrived: Long, readUntil: Long = now - 10 * hour, started: Long = now - 100 * hour, unlocked: Long = started) =
        SmsReading.late(arrived.toList(), readUntil, started, unlocked, now)

    @Test
    fun `a message of an hour ago should have been handed over then`() {
        assertEquals(1, late(now - hour))
        assertEquals(2, late(now - 3 * hour, now - hour))
    }

    @Test
    fun `one of just now is still on its way`() {
        assertEquals(0, late(now - 60_000))
    }

    @Test
    fun `one from before Hisab last looked, or was asked to read, is nobody's fault`() {
        assertEquals(0, late(now - 10 * hour - 60_000))
    }

    @Test
    fun `while the phone was off, and until it was unlocked, no app hears of messages`() {
        assertEquals(0, late(now - 5 * hour, started = now - 5 * hour, unlocked = now - 2 * hour))
        assertEquals(0, late(now - 3 * hour, started = now - 5 * hour, unlocked = now - 2 * hour))
        assertEquals(1, late(now - hour, started = now - 5 * hour, unlocked = now - 2 * hour))
    }

    @Test
    fun `a phone that never says it was unlocked holds back everything`() {
        assertEquals(1, late(now - 3 * hour, started = now - 5 * hour, unlocked = now - 300 * hour))
        // Right after the start it is busy.
        assertEquals(0, late(now - 5 * hour + 60_000, started = now - 5 * hour, unlocked = 0))
    }
}
