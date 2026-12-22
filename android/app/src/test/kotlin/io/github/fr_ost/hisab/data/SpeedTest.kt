package io.github.fr_ost.hisab.data

import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.core.Backup
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.phone.PhoneTest
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hisab with 20,000 transactions and 4,000 balance updates, about ten years
 * of a busy person's. The limits are several times what a computer needs, so
 * that a slow one passes too; they are for a change that makes something
 * many times slower. A phone takes two to five times as long as a computer.
 */
class SpeedTest : PhoneTest() {
    private fun <T> within(limit: Int, what: String, action: () -> T): T {
        val began = System.nanoTime()
        val result = action()
        val took = (System.nanoTime() - began) / 1_000_000.0
        println("$what: ${took.toInt()} ms")
        assertTrue("$what took $took ms", took < limit)
        return result
    }

    @Test
    fun openingReadingAndChangingALargeLedger() {
        val ledger = bigLedger()
        Store(app).use { store -> within(6_000, "saving all of it") { store.replaceAll(ledger.records()) } }
        repeat(3) {
            // As when Hisab starts.
            val repository = Repository(app, app.preferences, Store(app))
            within(2_000, "from the start to the first page") { runBlocking { repository.loaded() }; while (repository.book.value == null) Thread.sleep(1) }
        }
        val repository = app.repository
        runBlocking { repository.loaded() }
        repeat(3) { within(1_000, "the book") { Book(repository.data.value!!, Dates.today()).prepare() } }
        repeat(5) { round -> within(500, "one new entry") { repository.commit(listOf(entry("Tea $round", account = ledger.accounts.last().id))) } }
        val text = within(3_000, "a backup's text") { repository.backupText("test") }
        val read = within(4_000, "reading a backup") { Backup.read(text) }
        assertEquals(20_005, (read as? Backup.Read.Ok ?: throw AssertionError(read)).data.transactions.size)
    }

    private fun messages(count: Int): List<IncomingSms> {
        val today = Dates.today()
        return (1..count).map {
            val text = "You have received Tk ${100 + it}.00 from 01700000000. Fee Tk 0.00. Balance Tk ${9_000 + it}.00. TrxID AB${it.toString().padStart(8, '0')} at ${today.substring(8)}/${today.substring(5, 7)}/${today.take(4)} 00:01"
            IncomingSms("bKash", text, System.currentTimeMillis() - 1_000L * (count - it))
        }
    }

    @Test
    fun readingManyMessagesIntoALargeLedgerLeavesItUsable() {
        begin(LedgerData().withRecords(small().records() + bigLedger().records()))
        val waits = mutableListOf<Long>()
        val reading = thread { within(60_000, "100 messages") { app.repository.receive(messages(100)) } }
        // The person goes on using Hisab meanwhile.
        while (reading.isAlive) {
            val began = System.nanoTime()
            app.repository.edit { listOf(entry("Tea ${waits.size}")) }
            waits += (System.nanoTime() - began) / 1_000_000
            Thread.sleep(20)
        }
        println("the longest wait of a tap: ${waits.max()} ms, of ${waits.size}")
        assertTrue("A tap waited ${waits.max()} ms: $waits", waits.max() < 1_500)
        assertTrue("${waits.size} changes went through", waits.size >= 10)
    }
}
