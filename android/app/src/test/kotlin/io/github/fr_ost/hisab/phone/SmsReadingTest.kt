package io.github.fr_ost.hisab.phone

import android.Manifest
import android.app.NotificationManager
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.Intent
import io.github.fr_ost.hisab.IncomingSms
import io.github.fr_ost.hisab.SmsFilter
import io.github.fr_ost.hisab.SmsReceiver
import io.github.fr_ost.hisab.core.Clock
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.sms.Received
import io.github.fr_ost.hisab.core.sms.ReceivedAt
import io.github.fr_ost.hisab.core.sms.SmsImport
import io.github.fr_ost.hisab.core.sms.SmsSender
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.data.bigLedger
import java.io.File
import java.io.IOException
import java.time.Duration
import java.util.Collections
import java.util.concurrent.Future
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

/** Messages from the moment they come: none is lost, none is read twice, and what isn't Hisab's business is left alone. */
class SmsReadingTest : PhoneTest() {
    private val today = Dates.today()

    @Before
    fun reading() {
        app.preferences.readsSms.value = true
        app.preferences.smsReadUntil = System.currentTimeMillis()
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun money(id: Int, amount: Int = 500, balance: Int = 9_000, on: String = today) =
        "You have received Tk $amount.00 from 01700000000. Fee Tk 0.00. Balance Tk $balance.00. TrxID ${"AB" + id.toString().padStart(8, '0')} at ${on.substring(8)}/${on.substring(5, 7)}/${on.take(4)} 00:01"

    private val advert = "Shop at Daraz with bKash and get Tk 100 cashback! Offer ends soon."

    private fun receive(intent: Intent) = deliver(SmsReceiver(), intent)

    private fun wait(future: Future<*>) = until("the receiver to finish") { future.isDone }

    /** The ledger is only opened when it is needed. */
    private val opened: Boolean get() = ReflectionHelpers.getField<Lazy<*>>(app, "repository\$delegate").isInitialized()

    private val job get() = app.getSystemService(JobScheduler::class.java).getPendingJob(8)
    private val notifications get() = app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.notification.extras.getString("android.title") }

    private fun fromSms(): List<String> = app.repository.data.value!!.live().transactions.filter { it.smsKey != null }.map { it.smsKey!! }

    /** A ledger in the phone's storage, and Hisab not running: the message starts it. */
    private fun closed(ledger: LedgerData = small()) {
        Store(app).use { it.replaceAll(ledger.records()) }
        assertFalse(opened)
    }

    // ---- As they come -------------------------------------------------------------------

    @Test
    fun aMessageStartsHisabAndIsAdded() {
        closed()
        wait(receive(FakeSms.arrives("bKash", money(1))))
        assertEquals(1, fromSms().size)
        assertEquals(9_000_00L, app.repository.bookNow().summary("bkash")!!.balance)
        assertTrue("$notifications", notifications.any { "500" in it.orEmpty() })
        assertEquals("It has been read", 0, app.store.arrived().size)
        assertNull("Nothing is left for later", job)
    }

    /** The battery was out, and the phone starts with a date from long ago; the network says with every message when it was sent. */
    @Test
    fun aClockFarBehindDoesNotMoveAMessageToAnotherYear() {
        val really = System.currentTimeMillis() + 400 * DAY
        val day = Dates.local(really).first
        app.preferences.smsReadUntil = really - DAY
        // The balance was last given on the day before, with the clock right.
        closed()
        wait(receive(FakeSms.arrives("bKash", money(1, on = day).substringBefore(" at "), sentAt = really)))
        wait(receive(FakeSms.arrives("bKash", money(2, amount = 700, balance = 9_700, on = day).replace("00:01", Dates.local(really).second), sentAt = really + 60_000L)))
        val live = app.repository.data.value!!.live()
        assertEquals(listOf(day, day), live.transactions.filter { it.smsKey != null }.map { it.date })
        assertEquals("No message waits", 0, app.repository.waiting.value.size)
        assertEquals("Once the date is right", 9_700_00L, Book(live, day).summary("bkash")!!.balance)
    }

    /** Somebody set the date more than a year ahead; the network's time goes on from when Hisab last looked. */
    @Test
    fun aClockFarAheadDoesNotMoveAMessageToAnotherYear() {
        val really = System.currentTimeMillis() - 400 * DAY
        val day = Dates.local(really).first
        app.preferences.smsReadUntil = really - 2 * DAY
        val ledger = small()
        closed(ledger.copy(accounts = ledger.accounts.map { it.copy(openingDate = Dates.addDays(day, -10)) }))
        wait(receive(FakeSms.arrives("bKash", money(1, on = day).substringBefore(" at "), sentAt = really)))
        wait(receive(FakeSms.arrives("bKash", money(2, amount = 700, balance = 9_700, on = day).replace("00:01", Dates.local(really).second), sentAt = really + 60_000L)))
        val live = app.repository.data.value!!.live()
        assertEquals(listOf(day, day), live.transactions.filter { it.smsKey != null }.map { it.date })
        assertEquals("Once the date is right", 9_700_00L, Book(live, day).summary("bkash")!!.balance)
    }

    @Test
    fun aLongMessageInPartsIsOne() {
        closed()
        val text = money(2) + "\nThank you for using bKash. Dial *247# for help. Never share your PIN or OTP with anyone, not even bKash."
        assertTrue(text.length > 140)
        wait(receive(FakeSms.arrives("bKash", text)))
        assertEquals(listOf(SmsImport.key(text, "0")), fromSms())
        assertEquals(text, app.repository.data.value!!.transactions.single { it.smsKey != null }.notes)
    }

    @Test
    fun theSameMessageOnTwoSimsIsAddedOnce() {
        closed()
        val results = listOf(receive(FakeSms.arrives("bKash", money(3))), receive(FakeSms.arrives("bKash", money(3))))
        results.forEach(::wait)
        until("both to be read") { app.store.arrived().isEmpty() && job == null }
        assertEquals(1, fromSms().size)
    }

    @Test
    fun whatIsNotHisabsBusinessDoesNotEvenOpenIt() {
        closed()
        wait(receive(FakeSms.arrives("+8801712345678", "Send me Tk 500 please")))
        wait(receive(FakeSms.arrives("bKash", "Your verification code is 123456")))
        wait(receive(FakeSms.arrives("bKash", advert)))
        wait(receive(FakeSms.arrives("Shwapno", "Thank you for shopping. You paid Tk 950.00 at SHWAPNO on $today.")))
        assertEquals(0, app.store.arrived().size)
        assertNull(job)
        assertFalse("The whole ledger was read for it", opened)
    }

    @Test
    fun aSenderThePersonIgnoresIsLeftAlone() {
        closed()
        app.preferences.ignoredSenders.value = setOf("BKASH")
        wait(receive(FakeSms.arrives("bKash", money(4))))
        assertFalse(opened)
    }

    @Test
    fun switchedOffNothingIsReadNorKept() {
        closed()
        app.preferences.readsSms.value = false
        wait(receive(FakeSms.arrives("bKash", money(5))))
        assertEquals(0, app.store.arrived().size)
        assertFalse(opened)
    }

    @Test
    fun aBrokenOrStrangeBroadcastIsNothing() {
        closed()
        for (intent in listOf(
            Intent("android.provider.Telephony.SMS_RECEIVED"),
            Intent("android.provider.Telephony.SMS_RECEIVED").putExtra("pdus", arrayOf<Any>(ByteArray(3))).putExtra("format", "3gpp"),
            Intent("something.else"),
            Intent(),
        )) receive(intent)
        assertFalse(opened)
    }

    /** What can't be told without the ledger is the ledger's business; what is dropped before never mattered to it. */
    @Test
    fun whatIsLeftAloneWouldHaveBeenDroppedAnyway() {
        val corpus = JSONObject(File("../core/src/test/resources/sms-corpus.json").readText())
        val cases = corpus.getJSONArray("cases")
        val ledger = begin()
        val received = Clock.at(System.currentTimeMillis())
        val (date, time) = Dates.local(System.currentTimeMillis())
        var left = 0
        for (index in 0 until cases.length()) {
            val text = cases.getJSONObject(index).getString("text")
            for (sender in listOf("bKash", "CityBank", "SHWAPNO", "16216")) {
                if (SmsReading.concerns(app, IncomingSms(sender, text, System.currentTimeMillis()))) continue
                left++
                val outcome = SmsImport.receive(ledger, text.trim(), ReceivedAt(date, time), received, emptyMap(), System.currentTimeMillis(), SmsSender(sender, null))
                assertEquals("$sender: $text", Received.Ignored, outcome)
            }
        }
        assertTrue("$left of ${cases.length() * 4}", left > 50)
    }

    // ---- When there isn't time ---------------------------------------------------------------

    @Test
    fun manyAtOnceAreAllAddedOnce() {
        closed()
        val texts = (1..40).map { money(100 + it, amount = 100 + it, balance = 9_000 + it) }
        val futures = Collections.synchronizedList(mutableListOf<Future<*>>())
        // Two threads, as Android may deliver to one receiver while the other still works.
        listOf(texts, texts.reversed()).map { list -> thread { list.forEach { futures += receive(FakeSms.arrives("bKash", it)) } } }.forEach { it.join() }
        futures.forEach(::wait)
        until("everything to be read") { app.store.arrived().isEmpty() && job == null }
        assertEquals(texts.map { SmsImport.key(it, "0") }.toSet(), fromSms().toSet())
        assertEquals(40, fromSms().size)
        assertEquals(0, app.repository.waiting.value.size)
    }

    @Test
    fun withTwentyThousandEntriesAMessageIsStoredAtOnceAndReadInTime() {
        closed(bigLedger())
        val began = System.nanoTime()
        val future = receive(FakeSms.arrives("bKash", money(6)))
        until("the message to be stored") { app.store.arrived().isNotEmpty() || opened }
        val stored = (System.nanoTime() - began) / 1_000_000
        wait(future)
        val read = (System.nanoTime() - began) / 1_000_000
        println("SPEED a message with 20,000 entries and Hisab closed: stored within $stored ms, added within $read ms")
        assertTrue("$read ms", read < 5_000)
        assertTrue(SmsImport.key(money(6), "0") in fromSms())
    }

    @Test
    fun stoppedInTheMiddleTheMessageIsReadByTheJob() {
        closed()
        // Android stopped Hisab after the message was stored, before it was read.
        app.store.arrive(listOf(IncomingSms("bKash", money(7), System.currentTimeMillis())))
        SmsJob.schedule(app)
        assertTrue(job!!.isPersisted)
        val service = Robolectric.buildService(SmsJob::class.java).create().get()
        assertTrue(service.onStartJob(ReflectionHelpers.newInstance(JobParameters::class.java)))
        until("the job to finish") { shadowOf(service).isJobFinished }
        assertFalse(shadowOf(service).isRescheduleNeeded)
        assertEquals(1, fromSms().size)
        assertEquals(1, notifications.count { "500" in it.orEmpty() })
        assertNull(job)
    }

    @Test
    fun stoppedInTheMiddleTheMessageIsReadWhenHisabIsOpenedAndOnlyOnce() {
        closed()
        val inbox = FakeSms.inbox(app)
        val message = IncomingSms("bKash", money(8), System.currentTimeMillis())
        inbox.messages += message
        app.store.arrive(listOf(message))
        app.cameToFront()
        until("the message to be read") { opened && app.store.arrived().isEmpty() && app.repository.data.value != null && fromSms().isNotEmpty() }
        until("the inbox to be looked at") { inbox.queries == 1 && SmsReading.caughtUp.value != null }
        assertEquals(1, fromSms().size)
        // Hisab's own screen says it.
        assertEquals(1, SmsReading.caughtUp.value!!.added)
        assertEquals(emptyList<String>(), notifications)
    }

    @Test
    fun onAFullPhoneTheMessageIsReadLater() {
        closed()
        app.store.writableDatabase.execSQL("CREATE TRIGGER no_room BEFORE INSERT ON records BEGIN SELECT RAISE(ABORT, 'full'); END")
        app.store.writableDatabase.execSQL("CREATE TRIGGER no_room_either BEFORE INSERT ON inbox BEGIN SELECT RAISE(ABORT, 'full'); END")
        wait(receive(FakeSms.arrives("bKash", money(9))))
        assertEquals("It is still here", 1, app.store.arrived().size)
        assertNotNull("and will be tried again", job)
        val service = Robolectric.buildService(SmsJob::class.java).create().get()
        service.onStartJob(ReflectionHelpers.newInstance(JobParameters::class.java))
        until("the job to finish") { shadowOf(service).isJobFinished }
        assertTrue(shadowOf(service).isRescheduleNeeded)

        app.store.writableDatabase.execSQL("DROP TRIGGER no_room")
        app.store.writableDatabase.execSQL("DROP TRIGGER no_room_either")
        runBlocking { SmsReading.readArrived(app) }
        assertEquals(1, fromSms().size)
        assertEquals(0, app.store.arrived().size)
        assertNull(job)
    }

    @Test
    fun switchedOffMeanwhileWhatCameIsNotReadAnyMore() {
        closed()
        app.store.arrive(listOf(IncomingSms("bKash", money(10), System.currentTimeMillis())))
        app.preferences.readsSms.value = false
        runBlocking { SmsReading.readArrived(app) }
        assertEquals(0, app.store.arrived().size)
        assertFalse(opened)
    }

    @Test
    fun aMessageOfAlmostNothingButLinesIsRead() {
        closed()
        val strange = "Tk 5\n".repeat(395)
        assertTrue(strange.length in 1_900..SmsFilter.MAX_TEXT)
        val began = System.nanoTime()
        SmsReading.concerns(app, IncomingSms("bKash", strange, System.currentTimeMillis()))
        SmsReading.concerns(app, IncomingSms("bKash", "Tk 1" + "\n".repeat(1_900) + "Bal", System.currentTimeMillis()))
        val took = (System.nanoTime() - began) / 1_000_000
        assertTrue("$took ms", took < 2_000)
    }

    // ---- What came while Hisab couldn't run -----------------------------------------------------

    private fun catchUp() = runBlocking { SmsReading.catchUp(app) }

    @Test
    fun whatCameMeanwhileIsReadFromTheInbox() {
        begin()
        val inbox = FakeSms.inbox(app)
        val now = System.currentTimeMillis()
        app.preferences.smsReadUntil = now - 3 * 3_600_000L
        inbox.messages += IncomingSms("bKash", money(20), now - 5 * 3_600_000L)
        inbox.messages += IncomingSms("bKash", money(21), now - 2 * 3_600_000L)
        inbox.messages += IncomingSms("bKash", advert, now - 2 * 3_600_000L)
        inbox.messages += IncomingSms("+8801712345678", "Tk 500 please", now - 3_600_000L)
        catchUp()
        assertEquals("The one from before was read then", listOf(SmsImport.key(money(21), "0")), fromSms())
        assertEquals(1, SmsReading.caughtUp.value!!.added)
        assertTrue(app.preferences.smsReadUntil >= now)
        SmsReading.told()

        // Again: nothing is added twice, and nothing is said.
        app.preferences.smsReadUntil = now - 3 * 3_600_000L
        catchUp()
        assertEquals(1, fromSms().size)
        assertNull(SmsReading.caughtUp.value)
    }

    /** "Your balance is Tk 8,000" is still in the inbox the next time: it has been said, and nobody held it back. */
    @Test
    fun aBalanceSeenAgainIsNoNews() {
        begin()
        val inbox = FakeSms.inbox(app)
        val now = System.currentTimeMillis()
        val balance = IncomingSms("bKash", "Your bKash account balance is Tk 8,000.00.", now - 3_600_000L)
        app.preferences.smsReadUntil = now - 3 * 3_600_000L
        inbox.messages += balance
        catchUp()
        assertEquals(1, SmsReading.caughtUp.value!!.balances)
        val late = app.preferences.lateSms.value
        SmsReading.told()

        app.preferences.smsReadUntil = now - 3 * 3_600_000L
        catchUp()
        assertNull(SmsReading.caughtUp.value)
        assertEquals("It came once", late, app.preferences.lateSms.value)
        runBlocking { SmsReading.read(app, listOf(balance)) }
        assertEquals(emptyList<String>(), notifications)
        assertEquals(SmsReading.Summary(read = 1, added = 0, balances = 0, existing = 1, waiting = 0), runBlocking { SmsReading.readRecent(app) })
    }

    /** Android took the permission back: what came until it was given again is read then, and the phone isn't blamed for it. */
    @Test
    fun whatCameWithoutThePermissionIsReadAndNotCalledLate() {
        begin()
        val inbox = FakeSms.inbox(app)
        ShadowSystemClock.advanceBy(Duration.ofDays(2))
        val now = System.currentTimeMillis()
        app.preferences.smsReadUntil = now - 20 * 3_600_000L
        shadowOf(app).denyPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        catchUp()
        (1..3).forEach { inbox.messages += IncomingSms("bKash", money(30 + it, 100 * it), now - it * 3_600_000L) }
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        catchUp()
        assertEquals(3, fromSms().size)
        assertEquals(0, app.preferences.lateSms.value)

        // From then on it is the phone's doing again.
        app.preferences.smsReadUntil = now - 20 * 3_600_000L
        (1..2).forEach { inbox.messages += IncomingSms("bKash", money(40 + it, 1_000 + it), now - it * 3_600_000L) }
        catchUp()
        assertEquals(5, fromSms().size)
        assertEquals(2, app.preferences.lateSms.value)
    }

    @Test
    fun anInboxThatCannotBeReadIsReadNextTime() {
        begin()
        val inbox = FakeSms.inbox(app)
        val before = System.currentTimeMillis() - 3_600_000L
        app.preferences.smsReadUntil = before
        inbox.fails = true
        catchUp()
        assertEquals(before, app.preferences.smsReadUntil)
        inbox.fails = false
        inbox.messages += IncomingSms("bKash", money(22), before + 1_000)
        catchUp()
        assertEquals(1, fromSms().size)
    }

    /** Nothing in the inbox is another thing than no answer from it: what came in between would never be read, and nobody would know. */
    @Test
    fun anInboxThatDoesNotAnswerIsReadNextTime() {
        begin()
        val inbox = FakeSms.inbox(app)
        val before = System.currentTimeMillis() - 3_600_000L
        app.preferences.smsReadUntil = before
        inbox.messages += IncomingSms("bKash", money(24), before + 1_000)
        inbox.silent = true
        catchUp()
        assertEquals(before, app.preferences.smsReadUntil)
        assertThrows(IOException::class.java) { runBlocking { SmsReading.readRecent(app) } }
        inbox.silent = false
        catchUp()
        assertEquals(1, fromSms().size)
    }

    @Test
    fun aClockThatWasSetAheadDoesNotStopTheReading() {
        begin()
        val inbox = FakeSms.inbox(app)
        val now = System.currentTimeMillis()
        app.preferences.smsReadUntil = now + 400 * DAY
        inbox.messages += IncomingSms("bKash", money(23), now - 60_000L)
        catchUp()
        assertEquals(1, fromSms().size)
        assertTrue(app.preferences.smsReadUntil < now + DAY)
    }

    /** A phone whose battery was empty can come up with a date from long ago, until it finds the network. */
    @Test
    fun aClockFarBehindDoesNotFetchTheWholeInbox() = aClockFarBehind(saysWhenSent = true)

    /** Not every phone's inbox says when a message was sent. */
    @Test
    fun aClockFarBehindIsNoticedWithoutTheNetworksTime() = aClockFarBehind(saysWhenSent = false)

    private fun aClockFarBehind(saysWhenSent: Boolean) {
        begin()
        val inbox = FakeSms.inbox(app)
        // It is really 400 days later than the phone thinks. Reading was turned on yesterday; all of these came long before that.
        val now = System.currentTimeMillis()
        val really = now + 400 * DAY
        val until = really - DAY
        app.preferences.smsReadUntil = until
        for (id in 1..20) {
            val at = really - (id + 40) * DAY
            // Every other one says no date of its own.
            val text = money(400 + id, amount = 100 + id, on = Dates.local(at).first).let { if (id % 2 == 0) it else it.substringBefore(" at ") }
            val message = IncomingSms("bKash", text, at)
            inbox.messages += message
            if (saysWhenSent) inbox.sent[message] = at
        }
        catchUp()
        assertEquals("Added", emptyList<String>(), fromSms())
        assertEquals("Offered", 0, app.repository.waiting.value.size)
        assertEquals("It goes on from there when the clock is right again", until, app.preferences.smsReadUntil)
        val asked = runCatching { runBlocking { SmsReading.readRecent(app) } }
        assertEquals("This phone's date is wrong. Set it right, then try again.", asked.exceptionOrNull()?.message)
        assertEquals(0, app.repository.waiting.value.size)
    }

    /** The date was set ahead for an hour, and a message came then: that one is no reason to read nothing until its day comes. */
    @Test
    fun aMessageFromADateSetAheadDoesNotStopTheReading() {
        begin()
        val inbox = FakeSms.inbox(app)
        val now = System.currentTimeMillis()
        app.preferences.smsReadUntil = now - DAY
        val ahead = IncomingSms("bKash", money(31), now + 200 * DAY)
        inbox.messages += ahead
        inbox.sent[ahead] = ahead.receivedAt
        for (id in 32..34) inbox.messages += IncomingSms("bKash", money(id, amount = 100 + id), now - id * 60_000L)
        // Another one from then, which says no date; the network had it right.
        val undated = IncomingSms("bKash", money(35, amount = 777).substringBefore(" at "), now + 200 * DAY + 60_000L)
        inbox.messages += undated
        inbox.sent[undated] = now - 3 * DAY
        catchUp()
        assertEquals(5, fromSms().size)
        assertEquals(Dates.local(now - 3 * DAY).first, app.repository.data.value!!.live().transactions.single { it.amount == 777_00L }.date)
        assertTrue(app.preferences.smsReadUntil in now..now + DAY)
    }

    /** From Android 15 on, "the phone has started" is also said when Hisab is opened after the phone had stopped it. */
    @Test
    fun messagesAreLateAlsoWhereOpeningHisabIsSaidToBeAStart() {
        begin()
        val inbox = FakeSms.inbox(app)
        val now = System.currentTimeMillis()
        ShadowSystemClock.advanceBy(Duration.ofDays(5))
        app.preferences.unlockedAt = now - 5 * DAY + 60_000L
        app.preferences.smsReadUntil = now - DAY
        inbox.messages += IncomingSms("bKash", money(27), now - 3 * 3_600_000L)
        inbox.messages += IncomingSms("bKash", money(28, amount = 700), now - 2 * 3_600_000L)
        deliver(ReminderReceiver(), Intent(Intent.ACTION_BOOT_COMPLETED))
        catchUp()
        assertEquals(2, fromSms().size)
        assertEquals("The phone was on and unlocked all the time", 2, app.preferences.lateSms.value)

        // The clock was a year ahead when the phone was last unlocked.
        app.preferences.unlockedAt = now + 365 * DAY
        deliver(ReminderReceiver(), Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(app.preferences.unlockedAt < now + DAY)
    }

    @Test
    fun afterTheUpdateFromVersionTwoTheReadingBeginsNow() {
        begin()
        val inbox = FakeSms.inbox(app)
        app.preferences.smsReadUntil = 0
        inbox.messages += IncomingSms("bKash", money(24), System.currentTimeMillis() - 5 * DAY)
        catchUp()
        assertEquals("Twenty old messages would be offered again that were dealt with long ago", 0, fromSms().size)
        assertTrue(app.preferences.smsReadUntil > 0)
        assertEquals(0, app.repository.waiting.value.size)
    }

    @Test
    fun withoutThePermissionTheInboxIsLeftAlone() {
        begin()
        val inbox = FakeSms.inbox(app)
        shadowOf(app).denyPermissions(Manifest.permission.READ_SMS)
        catchUp()
        assertEquals(0, inbox.queries)
    }

    /** Android takes the permission from an app that isn't opened for long; and the person may have taken it. */
    @Test
    fun whatCameWithoutThePermissionIsReadOnceItIsBackAndWasNobodysFault() {
        // The phone has been on for long, and Hisab's receiver was told so.
        ShadowSystemClock.advanceBy(Duration.ofDays(40))
        begin()
        val inbox = FakeSms.inbox(app)
        val now = System.currentTimeMillis()
        app.preferences.unlockedAt = now - 40 * DAY
        app.preferences.smsReadUntil = now - 20 * DAY
        for (days in listOf(9L, 5L, 2L)) inbox.messages += IncomingSms("bKash", money(30 + days.toInt(), on = Dates.addDays(today, -days)), now - days * DAY)
        shadowOf(app).denyPermissions(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        catchUp()
        assertEquals(0, fromSms().size)
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        SmsReading.turnOn(app)
        until("what came meanwhile") { SmsReading.caughtUp.value?.added == 3 }
        assertEquals(3, fromSms().size)
        assertEquals("No battery saver held them back", 0, app.preferences.lateSms.value)
        // From here on it would be one.
        ShadowSystemClock.advanceBy(Duration.ofHours(5))
        app.preferences.smsReadUntil = now - 3 * 3_600_000L
        app.preferences.unlockedAt = now - 40 * DAY
        inbox.messages += IncomingSms("bKash", money(50), now - 3_600_000L)
        catchUp()
        assertEquals(1, app.preferences.lateSms.value)
    }

    @Test
    fun turnedOnItReadsWhatComesFromThenOn() {
        begin()
        val inbox = FakeSms.inbox(app)
        app.preferences.readsSms.value = false
        app.preferences.smsReadUntil = System.currentTimeMillis() - 20 * DAY
        inbox.messages += IncomingSms("bKash", money(27, on = Dates.addDays(today, -5)), System.currentTimeMillis() - 5 * DAY)
        SmsReading.turnOn(app)
        catchUp()
        assertTrue(app.preferences.readsSms.value)
        assertEquals("Read only when it is asked for", 0, fromSms().size)
    }

    @Test
    fun theLastThirtyDaysAreReadWhenAskedFor() {
        begin()
        val inbox = FakeSms.inbox(app)
        val now = System.currentTimeMillis()
        inbox.messages += IncomingSms("bKash", money(25, on = Dates.addDays(today, -29)), now - 29 * DAY)
        inbox.messages += IncomingSms("bKash", money(26, on = Dates.addDays(today, -31)), now - 31 * DAY)
        inbox.messages += IncomingSms("CityBank", "Your card ending 4567 was used for Tk 950.00 at SHWAPNO", now - DAY)
        val summary = runBlocking { SmsReading.readRecent(app) }
        assertEquals(SmsReading.Summary(read = 2, added = 1, balances = 0, existing = 0, waiting = 1), summary)
        assertNull(SmsReading.progress.value)
        assertEquals("Nothing in the notifications: the page says it", emptyList<String>(), notifications)
    }

    @Test
    fun aMessageCountsFromWhenItWasSentUnlessThatCannotBe() {
        val now = System.currentTimeMillis()
        assertEquals("The phone was off for two days", now - 2 * DAY, SmsReading.moment(now - 2 * DAY, now))
        assertEquals("From tomorrow", now, SmsReading.moment(now + DAY, now))
        assertEquals("Not said", now, SmsReading.moment(0, now))
        assertEquals("From years ago", now, SmsReading.moment(now - 900 * DAY, now))
    }

    @Test
    fun nothingIsSaidAboutALedgerThatWasErasedMeanwhile() {
        begin()
        val messages = (1..10).map { IncomingSms("bKash", money(300 + it, amount = 100 + it), System.currentTimeMillis() - 1_000L * (10 - it)) }
        val outcomes = runBlocking { SmsReading.read(app, messages) { if (it == 2) app.repository.wipe() } }
        assertEquals(2, outcomes.count { it is Received.Added })
        assertEquals(emptyList<String>(), notifications)
        assertEquals(0, app.repository.waiting.value.size)
    }

    @Test
    fun anErasedLedgerIsNotFilledAgain() {
        begin()
        val inbox = FakeSms.inbox(app)
        repeat(30) { inbox.messages += IncomingSms("bKash", money(200 + it), System.currentTimeMillis() - 30_000L + it) }
        app.preferences.smsReadUntil = System.currentTimeMillis() - DAY
        val reading = thread { catchUp() }
        until("the first message to be added", 20) { fromSms().isNotEmpty() || !reading.isAlive }
        app.repository.wipe()
        reading.join()
        assertTrue(app.repository.data.value!!.isEmpty())
        assertEquals(0, app.repository.waiting.value.size)
        assertEquals("Nothing is said about what is gone", emptyList<String>(), notifications)
    }
}
