package io.github.fr_ost.hisab.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The example ledger is a real one: every rule holds, and it looks lived in on any day of the year. */
class DemoTest {
    private val now = 1_766_400_000_000L

    @Test
    fun isAValidLedgerOnAnyDay() {
        for (today in listOf("2026-12-22", "2026-01-01", "2026-02-28", "2028-02-29", "2026-07-31", "2026-10-15")) {
            val data = Demo.ledger(today, now)
            assertTrue(data.transactions.size > 300, "only ${data.transactions.size} entries on $today")
            assertEquals(data.transactions.size, data.transactions.map { it.id }.toSet().size, "an id twice on $today")
            assertTrue(data.transactions.all { it.date <= today })
            // It restores from its own backup file, so every entry passes the ledger's checks.
            val read = Backup.read(Backup.write(data, today, now, "test"))
            assertIs<Backup.Read.Ok>(read, (read as? Backup.Read.Bad)?.message)
            // Nobody runs out of money in the example.
            val summaries = Ledger(data).summaries(today)
            assertTrue(summaries.filter { it.account.type != AccountType.CARD }.all { it.balance > 0 }, "$today: ${summaries.map { it.account.name to it.balance / 100 }}")
            // Nothing is due that isn't posted.
            assertTrue(Recurrings.postAllDue(data, today).isEmpty(), today)
        }
    }

    @Test
    fun theSameDayGivesTheSameLedger() {
        assertEquals(Demo.ledger("2026-12-22", now), Demo.ledger("2026-12-22", now))
    }

    /** Written for looking at the website and the phone with the same data; only when asked for. */
    @Test
    fun writeItAsABackupFile() {
        val target = System.getenv("HISAB_DEMO_FILE") ?: return
        val today = Dates.today()
        File(target).writeText(Backup.write(Demo.ledger(today, System.currentTimeMillis()), today, System.currentTimeMillis(), "demo"))
    }
}
