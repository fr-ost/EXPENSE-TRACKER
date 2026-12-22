package io.github.fr_ost.hisab.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.provider.Telephony
import android.widget.TextView
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import io.github.fr_ost.hisab.AppLock
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.SmsReceiver
import io.github.fr_ost.hisab.core.Pin
import io.github.fr_ost.hisab.phone.HomeWidget
import java.time.Duration
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager
import org.robolectric.shadows.ShadowBiometricPrompt
import org.robolectric.shadows.ShadowSystemClock

/** The app lock: opening Hisab with a PIN or the phone's own screen lock, and changing it, which only its owner may. */
class LockTest : ScreenTest() {
    private fun phoneHasScreenLock(yes: Boolean) =
        Shadow.extract<ShadowBiometricManager>(app.getSystemService(BiometricManager::class.java)).setAuthenticatorType(if (yes) BiometricManager.Authenticators.DEVICE_CREDENTIAL else BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)

    /** The phone's own question is on the screen just now. */
    private val phoneAsks get() = ShadowBiometricPrompt.getCurrentPrompt() != null

    private fun screenLockSays(ok: Boolean) {
        rule.runOnIdle { if (ok) ShadowBiometricPrompt.authenticateCurrentSessionSuccessfully() else ShadowBiometricPrompt.authenticateCurrentSessionWithError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "Fingerprint operation cancelled by user.") }
        rule.waitForIdle()
    }

    private fun type(pin: String) = pin.forEach { tap(it.toString()) }

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    private fun waitUntilOpen() = rule.waitUntil(20_000) { !app.lock.locked.value }

    private fun typed(): String? = find("PIN").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    private fun lockWith(pin: String) {
        app.lock.setPin(pin)
        app.lock.lockNow()
    }

    /** The time wrong PINs cost has gone by. */
    private fun theWaitIsOver() {
        ShadowSystemClock.advanceBy(Duration.ofMillis(app.lock.waitUntil - System.currentTimeMillis() + 1))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun lockPage() {
        start()
        tap("More")
        reach("App lock")
        tap("App lock")
    }

    @Test
    fun aPinOpensHisabAndAWrongOneDoesNot() {
        lockWith("2580")
        start()
        assertTrue(shows("Hisab is locked"))
        assertFalse("The ledger stays out of sight", shows("Total balance"))
        shoot("lock-pin")
        type("258")
        find("Unlock").assertIsNotEnabled()
        type("1")
        shoot("lock-typed")
        assertEquals("How many digits, never which", "4 digits typed", typed())
        tap("Unlock")
        waitFor("Incorrect PIN. 4 tries left before a wait.")
        assertEquals("Empty", typed())
        shoot("lock-wrong")
        assertTrue(app.lock.locked.value)
        type("2")
        assertFalse("What was wrong is gone with the next digit", shows("Incorrect PIN."))
        type("580")
        tap("Unlock")
        waitUntilOpen()
        waitFor("Overview")
    }

    @Test
    fun digitsAreTakenBackAndAreEightAtMost() {
        lockWith("12345678")
        start()
        type("1239")
        tap("Delete")
        assertEquals("3 digits typed", typed())
        type("4567890")
        assertEquals("8 digits typed", typed())
        find("Delete").performTouchInput { longClick() }
        assertEquals("Held, it takes all of them back", "Empty", typed())
        type("12345678")
        tap("Unlock")
        waitUntilOpen()
    }

    @Test
    fun turningThePhoneKeepsWhatWasTypedAndLeavingForgetsIt() {
        lockWith("2580")
        start()
        type("25")
        recreate()
        assertEquals("2 digits typed", typed())
        away()
        assertEquals("Empty", typed())
        type("2580")
        tap("Unlock")
        waitUntilOpen()
    }

    @Test
    fun aKeyboardTypesToo() {
        lockWith("2580")
        start()
        rule.onAllNodes(isRoot()).onLast().performKeyInput {
            pressKey(Key.Two)
            pressKey(Key.NumPad5)
            pressKey(Key.Nine)
            pressKey(Key.Backspace)
            pressKey(Key.Eight)
        }
        assertEquals("3 digits typed", typed())
        rule.onAllNodes(isRoot()).onLast().performKeyInput {
            pressKey(Key.Enter)
            pressKey(Key.Zero)
            pressKey(Key.Enter)
        }
        waitUntilOpen()
    }

    @Test
    fun fiveWrongPinsMakeAWaitThatClosingHisabDoesNotEnd() {
        lockWith("2580")
        start()
        repeat(4) {
            type("1111")
            tap("Unlock")
            rule.waitUntil(20_000) { app.lock.locked.value && shows(if (it == 3) "1 try left before a wait." else "${4 - it} tries left before a wait.") }
        }
        type("1111")
        tap("Unlock")
        waitFor("Too many wrong PINs.")
        assertTrue(shows("Try again in "))
        shoot("lock-wait")
        find("1").assertIsNotEnabled()

        val opened = AppLock(app)
        assertTrue("Hisab started again: still locked, still waiting", opened.locked.value && opened.waitUntil > System.currentTimeMillis())
        assertTrue("The right one isn't looked at either", opened.verify("2580") is Pin.Check.Wait)
        away()
        assertTrue(shows("Too many wrong PINs."))

        theWaitIsOver()
        assertFalse(shows("Too many wrong PINs."))
        assertTrue(shows("Enter your PIN to open it."))
        find("1").assertIsEnabled()
        type("2580")
        tap("Unlock")
        waitUntilOpen()
        assertEquals("Counted from the start again", 0L, app.lock.waitUntil)
    }

    @Test
    fun thePhonesScreenLockIsAskedAtOnceAndAgainOnAButton() {
        phoneHasScreenLock(true)
        app.lock.useDeviceLock()
        app.lock.lockNow()
        start()
        assertTrue("Asked by itself", phoneAsks)
        assertFalse("The ledger stays out of sight", shows("Total balance"))
        screenLockSays(false)
        assertTrue(app.lock.locked.value)
        assertFalse("Putting it away is nothing to complain about", shows("cancelled"))
        shoot("lock-device")
        recreate()
        assertFalse("Not again after turning the phone", phoneAsks)
        away()
        assertTrue("But again when Hisab comes back", phoneAsks)
        screenLockSays(false)
        tap("Unlock")
        assertTrue(phoneAsks)
        screenLockSays(true)
        waitUntilOpen()
        waitFor("Overview")
    }

    @Test
    fun withoutTheScreenLockItOpenedWithItSaysWhatToDo() {
        phoneHasScreenLock(true)
        app.lock.useDeviceLock()
        app.lock.lockNow()
        phoneHasScreenLock(false)
        start()
        assertFalse(phoneAsks)
        assertTrue(shows("the phone no longer has one"))
        shoot("lock-device-gone")
        tap("Open Android's settings")
        away { phoneHasScreenLock(true) }
        assertTrue("Set up again, it is asked", phoneAsks)
        screenLockSays(true)
        waitUntilOpen()
    }

    @Test
    fun aPinIsSetTwiceAndChangedOnlyWithTheOneInForce() {
        phoneHasScreenLock(true)
        lockPage()
        shoot("lock-settings-off")
        tap("A PIN")
        shoot("lock-set")
        type("2580")
        tap("Continue")
        assertTrue(shows("Type it once more."))
        shoot("lock-set-again")
        type("2581")
        tap("Set this PIN")
        assertTrue(shows("The two PINs don't match. Choose one again."))
        shoot("lock-set-differed")
        assertEquals(AppLock.Method.NONE, app.lock.method)
        type("2580")
        tap("Continue")
        type("2580")
        tap("Set this PIN")
        waitFor("App lock is on")
        assertEquals(AppLock.Method.PIN, app.lock.method)
        assertFalse("Setting it doesn't lock the one who just did", app.lock.locked.value)
        shoot("lock-settings-pin")

        tap("Change PIN")
        assertTrue(shows("Enter your PIN first."))
        shoot("lock-prove")
        type("9999")
        tap("Continue")
        waitFor("Incorrect PIN. 4 tries left before a wait.")
        type("2580")
        tap("Continue")
        waitFor("Choose a PIN of 4 to 8 digits.")
        type("135790")
        tap("Continue")
        type("135790")
        tap("Set this PIN")
        waitFor("PIN changed")
        assertEquals(Pin.Check.Correct, app.lock.verify("135790"))
        assertTrue(app.lock.verify("2580") is Pin.Check.Incorrect)
    }

    @Test
    fun switchingAndTurningOffTakeTheLockInForce() {
        phoneHasScreenLock(true)
        app.lock.setPin("2580")
        app.lock.unlockedByDevice()
        lockPage()
        tap("Off")
        type("1111")
        tap("Continue")
        waitFor("Incorrect PIN.")
        tap("Close")
        assertEquals("Not without the PIN", AppLock.Method.PIN, app.lock.method)

        tap("This phone's screen lock")
        type("2580")
        tap("Continue")
        waitFor("App lock is on")
        assertEquals(AppLock.Method.DEVICE, app.lock.method)
        shoot("lock-settings-device")

        tap("Off")
        assertTrue(phoneAsks)
        screenLockSays(false)
        assertEquals("Not without the phone's lock", AppLock.Method.DEVICE, app.lock.method)
        assertFalse(shows("cancelled"))
        tap("A PIN")
        screenLockSays(false)
        assertFalse(shows("Choose a PIN of 4 to 8 digits."))
        tap("Off")
        screenLockSays(true)
        waitFor("App lock is off")
        assertEquals(AppLock.Method.NONE, app.lock.method)

        tap("This phone's screen lock")
        screenLockSays(false)
        assertEquals("Shown to work before it is relied on", AppLock.Method.NONE, app.lock.method)
        tap("This phone's screen lock")
        screenLockSays(true)
        assertEquals(AppLock.Method.DEVICE, app.lock.method)
    }

    @Test
    fun whenItLocksIsChosen() {
        app.lock.setPin("2580")
        app.lock.unlockedByDevice()
        lockPage()
        assertEquals("A minute, unless chosen otherwise", 1, app.lock.delay.value)
        reach("When to lock")
        tap("After 5 minutes")
        away { ShadowSystemClock.advanceBy(Duration.ofMinutes(4)) }
        assertFalse(shows("Hisab is locked"))
        away { ShadowSystemClock.advanceBy(Duration.ofMinutes(5)) }
        assertTrue(shows("Hisab is locked"))
        app.lock.unlockedByDevice()
        rule.waitForIdle()
        assertTrue("Back on the page it was left on", shows("When to lock"))
        tap("Right away")
        away { ShadowSystemClock.advanceBy(Duration.ofSeconds(1)) }
        assertTrue(shows("Hisab is locked"))
        app.lock.unlockedByDevice()
        rule.waitForIdle()
        tap("Only when I lock it")
        away { ShadowSystemClock.advanceBy(Duration.ofDays(1)) }
        assertFalse(shows("Hisab is locked"))
        reach("Lock now")
        tap("Lock now")
        assertTrue(shows("Hisab is locked"))
    }

    @Test
    fun outsideHisabNothingIsSaidUnlessChosen() {
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        widgets.addBoundWidget(1, AppWidgetProviderInfo().apply { provider = ComponentName(app, HomeWidget::class.java) })
        fun widget() = widgets.getViewFor(1)?.findViewById<TextView>(R.id.widget_total)?.text.toString()
        phoneHasScreenLock(true)
        lockPage()
        assertFalse("Only with a lock", shows("Show amounts and names in notifications"))
        rule.waitUntil(20_000) { widget().startsWith("৳") && '•' !in widget() }
        tap("This phone's screen lock")
        screenLockSays(true)
        rule.waitUntil(20_000) { '•' in widget() }
        waitFor("App lock is on")
        rule.mainClock.advanceTimeBy(5_000)
        assertFalse("What was said goes by itself", shows("App lock is on"))
        reach("Show amounts and names in notifications")
        shoot("lock-settings-below")
        assertFalse(app.preferences.notifyDetails.value)
        tap("Show amounts and names in notifications")
        assertTrue(app.preferences.notifyDetails.value)
        reach("Off")
        tap("Off")
        screenLockSays(true)
        rule.waitUntil(20_000) { '•' !in widget() }
    }

    @Test
    fun aForgottenPinGivesWayToThePhonesScreenLock() {
        phoneHasScreenLock(true)
        lockPage()
        tap("A PIN")
        repeat(2) {
            type("2580")
            tap(if (it == 0) "Continue" else "Set this PIN")
        }
        waitFor("App lock is on")
        tap("Lock now")
        repeat(5) {
            type("1111")
            tap("Unlock")
            rule.waitUntil(20_000) { typed() == "Empty" }
        }
        waitFor("Too many wrong PINs.")
        tap("Forgot your PIN?")
        shoot("lock-forgotten")
        tap("Use the phone's screen lock")
        screenLockSays(false)
        assertFalse("Not without it", shows("Turn the app lock off"))
        tap("Use the phone's screen lock")
        screenLockSays(true)
        assertTrue("What now is the owner's to say", app.lock.locked.value)
        shoot("lock-forgotten-proved")
        tap("Choose a new PIN")
        shoot("lock-forgotten-new")
        repeat(2) {
            type("4711")
            tap(if (it == 0) "Continue" else "Set this PIN")
        }
        waitUntilOpen()
        assertEquals(0L, app.lock.waitUntil)
        assertEquals(Pin.Check.Correct, app.lock.verify("4711"))

        // Locked again before Hisab was even drawn: what was shown then doesn't count any more.
        app.lock.lockNow()
        rule.waitForIdle()
        tap("Forgot your PIN?")
        assertFalse(shows("Turn the app lock off"))
        tap("Use the phone's screen lock")
        screenLockSays(true)
        tap("Turn the app lock off")
        waitUntilOpen()
        assertEquals(AppLock.Method.NONE, app.lock.method)
    }

    /** The owner showed who they are, began to choose a new PIN and put the phone down. */
    @Test
    fun aNewPinIsOnlyForWhoeverHasJustShownWhoTheyAre() {
        phoneHasScreenLock(true)
        lockWith("2580")
        start()
        tap("Forgot your PIN?")
        tap("Use the phone's screen lock")
        screenLockSays(true)
        tap("Choose a new PIN")
        recreate()
        assertTrue("Turning the phone goes on where it was", shows("Choose a PIN of 4 to 8 digits."))
        away()
        assertTrue(app.lock.locked.value)
        assertFalse("Anyone could choose one now, and get in with it", shows("Choose a PIN of 4 to 8 digits."))
        assertTrue("The screen lock is asked for again", shows("Use the phone's screen lock"))
    }

    @Test
    fun aScreenLockSetUpLaterDoesNotOpenAForgottenPin() {
        phoneHasScreenLock(false)
        lockPage()
        shoot("lock-settings-no-screen-lock")
        tap("A PIN")
        assertTrue("What a forgotten PIN means is said first", shows("nothing on this phone can open Hisab again"))
        shoot("lock-before-pin")
        tap("Go on without a backup")
        repeat(2) {
            type("2580")
            tap(if (it == 0) "Continue" else "Set this PIN")
        }
        waitFor("App lock is on")
        tap("Lock now")
        tap("Forgot your PIN?")
        assertTrue(shows("This phone has no screen lock that could show it's you."))
        shoot("lock-forgotten-lost")
        away { phoneHasScreenLock(true) }
        assertTrue(shows("was set up after Hisab was last opened"))
        assertFalse("Whoever holds the phone could have set it up", shows("Use the phone's screen lock"))
        tap("Close")
        type("2580")
        tap("Unlock")
        waitUntilOpen()
        app.lock.lockNow()
        rule.waitForIdle()
        tap("Forgot your PIN?")
        assertTrue("There when Hisab was last opened: it helps from now on", shows("Use the phone's screen lock"))
    }

    /** Someone who wants a PIN because others know the phone's own has to hear that it doesn't keep those out. */
    @Test
    fun whoeverCanOpenThePhoneIsSaidToGetPastAPin() {
        phoneHasScreenLock(true)
        lockPage()
        tap("A PIN")
        shoot("lock-set-said")
        assertTrue(shows("Whoever can unlock this phone can replace a forgotten PIN."))
    }

    @Test
    fun aPinInPlaceOfTheScreenLockIsOnlyForWhoeverHasJustShownIt() {
        phoneHasScreenLock(true)
        app.lock.useDeviceLock()
        app.lock.unlockedByDevice()
        app.lock.delay.value = 5
        lockPage()
        tap("A PIN")
        screenLockSays(true)
        assertTrue(shows("Choose a PIN of 4 to 8 digits."))
        recreate()
        assertTrue("Turning the phone goes on where it was", shows("Choose a PIN of 4 to 8 digits."))
        away()
        assertFalse(app.lock.locked.value)
        assertFalse("Whoever has the phone now could choose their own", shows("Choose a PIN of 4 to 8 digits."))
        tap("A PIN")
        assertTrue("The screen lock is asked for again", phoneAsks)
        screenLockSays(true)
        assertTrue(shows("Choose a PIN of 4 to 8 digits."))
    }

    /** Looking at a PIN is slow on purpose: here it takes until Hisab is out of sight. */
    @Test
    fun aPinThatTurnsOutRightAfterHisabWasLeftShowsNothing() {
        phoneHasScreenLock(true)
        app.lock.setPin("2580")
        app.lock.delay.value = 5
        lockPage()
        tap("Change PIN")
        type("2580")
        val held = CountDownLatch(1)
        val gone = CountDownLatch(1)
        thread { synchronized(app.lock) { held.countDown(); gone.await() } }
        held.await()
        tap("Continue")
        away {
            gone.countDown()
            repeat(40) {
                Thread.sleep(25)
                rule.mainClock.advanceTimeBy(25)
            }
        }
        assertFalse(app.lock.locked.value)
        assertTrue("Whoever has the phone now could choose their own", shows("Enter your PIN first."))
    }

    /** Hisab isn't opened in between, but it runs: for a message, whoever it is from. */
    @Test
    fun aScreenLockTakenOffAndSetUpAnewDoesNotOpenAForgottenPinEither() = withoutAScreenLockFor { SmsReceiver().onReceive(app, Intent(Telephony.Sms.Intents.SMS_RECEIVED_ACTION)) }

    /** Or Android starts it, for its widget or after the phone was started. */
    @Test
    fun norWhenHisabWasOnlyStartedMeanwhile() = withoutAScreenLockFor { app.onCreate() }

    private fun withoutAScreenLockFor(meanwhile: () -> Unit) {
        phoneHasScreenLock(true)
        lockPage()
        tap("A PIN")
        repeat(2) {
            type("2580")
            tap(if (it == 0) "Continue" else "Set this PIN")
        }
        waitFor("App lock is on")
        tap("Lock now")
        away {
            phoneHasScreenLock(false)
            meanwhile()
            phoneHasScreenLock(true)
        }
        tap("Forgot your PIN?")
        assertFalse("Whoever holds the phone could have set it up", shows("Use the phone's screen lock"))
    }

    @Test
    fun aHalfSetPinIsForgottenWithTheSheet() {
        phoneHasScreenLock(true)
        lockPage()
        tap("A PIN")
        type("2580")
        tap("Continue")
        recreate()
        assertTrue("Turning the phone goes on where it was", shows("Type it once more."))
        away()
        assertTrue("Leaving starts again", shows("Choose a PIN of 4 to 8 digits."))
        tap("Close")
        assertNull(app.desk["pin.sheet"])
        assertEquals(AppLock.Method.NONE, app.lock.method)
        assertNotNull(app.repository.book.value)
    }
}
