package io.github.fr_ost.hisab.phone

import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.fragment.app.FragmentActivity
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.Pin
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowPausedSystemClock
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

/** The app lock: waits after wrong PINs that nothing shortens, and when it locks again. */
class LockTest : PhoneTest() {
    private val lock get() = app.lock

    @Before
    fun started() {
        startPhone(times = 4)
    }

    private fun startPhone(times: Int) {
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, times)
    }

    private fun pass(seconds: Long) = ShadowSystemClock.advanceBy(seconds, TimeUnit.SECONDS)

    private fun withPin(): AppLock = lock.apply {
        setPin("2468")
        lockNow()
    }

    private fun wrong(times: Int, lock: AppLock = this.lock): Pin.Check = (1..times).map { lock.unlock("1111") }.last()

    // ---- Waiting after wrong PINs --------------------------------------------------------

    @Test
    fun fiveWrongPinsMeanAMinuteAndThenItOpens() {
        withPin()
        assertEquals(Pin.Check.Incorrect(1), wrong(4))
        assertEquals(0L, lock.waitUntil)
        assertEquals(Pin.Check.Wait(60), wrong(1))
        assertTrue("What the screen counts down from", lock.waitUntil - System.currentTimeMillis() in 59_000..60_000)
        assertEquals("Not even the right one is looked at", Pin.Check.Wait(60), lock.unlock("2468"))
        pass(45)
        assertEquals(Pin.Check.Wait(15), lock.unlock("2468"))
        pass(16)
        assertEquals(0L, lock.waitUntil)
        assertEquals(Pin.Check.Correct, lock.unlock("2468"))
        assertFalse(lock.locked.value)
    }

    @Test
    fun theWaitsGrow() {
        withPin()
        for (minutes in listOf(1, 5, 30, 24 * 60, 24 * 60)) {
            assertEquals(Pin.Check.Wait(minutes * 60L), wrong(5))
            pass(minutes * 60L + 1)
        }
        lock.unlock("2468")
        assertEquals("The right one ends the counting", Pin.Check.Incorrect(4), wrong(1))
    }

    /** What the phone's clock says has nothing to do with it: Robolectric's stands still while time passes here. */
    @Test
    fun aWaitIsCountedInTimeThePhoneWasOnNotByItsClock() {
        withPin()
        wrong(5)
        val clock = System.currentTimeMillis()
        pass(61)
        assertTrue("The clock has moved on by less than a minute", System.currentTimeMillis() - clock < 60_000)
        assertEquals(Pin.Check.Correct, lock.unlock("2468"))
    }

    @Test
    fun aWaitGoesOnWhenHisabIsClosed() {
        withPin()
        wrong(5)
        pass(20)
        assertEquals(Pin.Check.Wait(40), AppLock(app).unlock("2468"))
        // Trying during a wait doesn't begin it anew.
        pass(20)
        assertEquals(Pin.Check.Wait(20), AppLock(app).unlock("2468"))
    }

    @Test
    fun restartingThePhoneStartsTheWaitOver() {
        withPin()
        wrong(5)
        pass(61)
        wrong(5)
        pass(200)
        // Started again: that clock begins at nothing.
        startPhone(times = 5)
        ShadowPausedSystemClock.reset()
        val again = AppLock(app)
        assertTrue("${again.unlock("2468")}", (again.unlock("2468") as Pin.Check.Wait).seconds in 299..300)
        pass(250)
        assertTrue((again.unlock("2468") as Pin.Check.Wait).seconds in 49..50)
        pass(51)
        assertEquals(Pin.Check.Correct, again.unlock("2468"))
    }

    @Test
    fun aPhoneThatDoesNotCountItsStartsWaitsAllTheSame() {
        startPhone(times = 0)
        withPin()
        pass(5_000)
        wrong(5)
        ShadowPausedSystemClock.reset()
        assertTrue(AppLock(app).unlock("2468") is Pin.Check.Wait)
    }

    @Test
    fun wrongPinsAreCountedAlsoWhereTheLockIsChanged() {
        withPin()
        lock.unlock("2468")
        repeat(4) { lock.verify("1111") }
        assertEquals(Pin.Check.Wait(60), lock.verify("1111"))
        assertFalse("Asked for inside Hisab, it doesn't lock it", lock.locked.value)
    }

    @Test
    fun thePhonesOwnerEndsTheWait() {
        withPin()
        wrong(5)
        lock.unlockedByDevice()
        assertEquals(0L, lock.waitUntil)
        assertFalse(lock.locked.value)
        assertEquals(Pin.Check.Correct, lock.unlock("2468"))
    }

    // ---- Away and back -----------------------------------------------------------------------

    private fun leave(seconds: Long) {
        lock.leaving()
        lock.wentAway()
        pass(seconds)
        lock.cameBack()
    }

    @Test
    fun itLocksAfterTheChosenMinutes() {
        withPin()
        lock.unlock("2468")
        lock.delay.value = 5
        leave(299)
        assertFalse(lock.locked.value)
        leave(300)
        assertTrue(lock.locked.value)

        lock.unlock("2468")
        lock.delay.value = 0
        leave(1)
        assertTrue("Right away", lock.locked.value)

        lock.unlock("2468")
        lock.delay.value = AppLock.NEVER
        leave(100_000)
        assertFalse(lock.locked.value)
        assertTrue("Only when Hisab starts", AppLock(app).locked.value)
        assertEquals(AppLock.NEVER, AppLock(app).delay.value)
    }

    @Test
    fun withoutALockNothingLocks() {
        leave(100_000)
        lock.lockNow()
        assertFalse(lock.locked.value)
        assertFalse(AppLock(app).locked.value)
    }

    @Test
    fun choosingAFileDoesNotLock() {
        withPin()
        lock.unlock("2468")
        lock.delay.value = 0
        lock.expectReturn()
        leave(120)
        assertFalse(lock.locked.value)
        // Going away later has nothing to do with that file.
        leave(5)
        assertTrue(lock.locked.value)
    }

    @Test
    fun aPickerThatNeverCameUpExcusesNothingLater() {
        withPin()
        lock.unlock("2468")
        lock.delay.value = 0
        lock.expectReturn()
        pass(30)
        leave(5)
        assertTrue(lock.locked.value)
    }

    @Test
    fun anErrandOfHoursLocks() {
        withPin()
        lock.unlock("2468")
        lock.expectReturn()
        leave(11 * 60)
        assertTrue(lock.locked.value)
    }

    /** Up to Android 10 the phone's own PIN is asked for on a page of its own, over Hisab. */
    @Test
    fun askingForThePhonesPinDoesNotLockButAnAnswerThatNeverComesExcusesNothingLater() {
        withPin()
        lock.unlock("2468")
        lock.delay.value = 0
        val window = Robolectric.buildActivity(FragmentActivity::class.java).apply { get().setTheme(R.style.Theme_Hisab) }.setup().get()
        val android = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 29)
        try {
            lock.askDevice(window, "Unlock Hisab") { _, _ -> }
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", android)
        }
        leave(30)
        assertFalse(lock.locked.value)
        leave(5)
        assertTrue("That page is long gone", lock.locked.value)
    }

    @Test
    fun theClockOfThePhoneDoesNotMatterForThatEither() {
        withPin()
        lock.unlock("2468")
        val before = SystemClock.elapsedRealtime()
        leave(60)
        assertEquals(60_000L, SystemClock.elapsedRealtime() - before)
        assertTrue("A minute away is a minute away", lock.locked.value)
    }

    // ---- Changing it ---------------------------------------------------------------------------

    @Test
    fun theChoiceIsStillThereAfterARestart() {
        lock.setPin("123456")
        lock.delay.value = 15
        val again = AppLock(app)
        assertEquals(AppLock.Method.PIN, again.method)
        assertEquals(15, again.delay.value)
        assertTrue(again.locked.value)
        assertEquals(Pin.Check.Correct, again.unlock("123456"))

        lock.useDeviceLock()
        assertEquals(AppLock.Method.DEVICE, AppLock(app).method)
        assertEquals("No PIN is left", Pin.Check.Incorrect(Pin.TRIES), lock.verify("123456"))
        lock.turnOff()
        assertEquals(AppLock.Method.NONE, AppLock(app).method)
        assertFalse(AppLock(app).locked.value)
    }

    @Test
    fun onlyALockWithoutMinutesOfItsOwnTakesTheOldOnes() {
        assertFalse("There is no lock", lock.adopt(15))
        lock.setPin("2468")
        assertFalse("Set by this version: a minute, as the page said", lock.adopt(15))
        assertEquals(1, AppLock(app).delay.value)
    }
}
