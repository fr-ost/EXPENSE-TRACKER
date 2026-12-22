package io.github.fr_ost.hisab.phone

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The app can't tell anyone about a crash by itself: what the person passes on has to say enough, and nothing about their money. */
class CrashLogTest : PhoneTest() {
    private val before = Thread.getDefaultUncaughtExceptionHandler()
    private var passedOn: Throwable? = null

    @Before
    fun androidsOwnHandler() = Thread.setDefaultUncaughtExceptionHandler { _, error -> passedOn = error }

    @After
    fun asItWas() = Thread.setDefaultUncaughtExceptionHandler(before)

    @Test
    fun aCrashIsKeptForTheNextStartAndAndroidStillGetsToKnow() {
        CrashLog.install(app)
        assertNull(CrashLog.last(app))
        val error = IllegalStateException("Balance Tk 12,345.00", NumberFormatException("For input string: \"Tk 500\""))
        Thread { throw error }.apply { start(); join() }
        val said = CrashLog.last(app)!!
        assertTrue(said, "java.lang.IllegalStateException" in said && "caused by java.lang.NumberFormatException" in said && "phone.CrashLogTest" in said && "Android " in said)
        assertTrue("Nothing of anyone's money: $said", "12,345" !in said && "500" !in said)
        assertTrue("It fits on one picture of the screen", said.lines().size < 20)
        assertSame("Android ends the app, as it does with any other", error, passedOn)
        CrashLog.clear(app)
        assertNull(CrashLog.last(app))
    }

    @Test
    fun anErrorWithinTheErrorIsNoEndlessStory() {
        val round = RuntimeException()
        round.initCause(RuntimeException(round))
        assertEquals(2, CrashLog.describe(round).lines().count { it.startsWith("caused by") })
    }
}
