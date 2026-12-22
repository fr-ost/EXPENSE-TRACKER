package io.github.fr_ost.hisab.phone

import android.app.UiModeManager
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.ui.ScreenTest
import io.github.fr_ost.hisab.ui.theme.ThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** A shortcut, a notification, the widget, the tile and other apps open Hisab at a certain place, whatever is on its screen just then. */
class OpeningTest : ScreenTest() {
    /** Hisab is running already: Android hands its window another intent. */
    private fun asked(open: String?) = activity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, MainActivity.intent(app, open)) }

    /** Every sheet has one. */
    private fun sheets() = rule.onAllNodes(hasContentDescription("Close")).fetchSemanticsNodes().size

    private fun onTab(title: String) = rule.onAllNodes(hasText(title) and isSelected()).fetchSemanticsNodes().isNotEmpty()

    /** With nothing of Hisab's to go back to, Back is Android's: it shows what is behind Hisab while the finger moves. */
    private fun backIsAndroids(): Boolean {
        var own = true
        activity { own = it.onBackPressedDispatcher.hasEnabledCallbacks() }
        return !own
    }

    @Test
    fun aShortcutWhileLockedOpensAfterUnlocking() {
        app.lock.setPin("2468")
        start(PhoneTest.small())
        app.lock.lockNow()
        rule.waitForIdle()
        asked("new")
        assertEquals("Behind the lock nothing opens", 0, sheets())
        assertEquals("new", app.opens.value)
        app.lock.unlock("1111")
        rule.waitForIdle()
        assertEquals(0, sheets())
        app.lock.unlock("2468")
        rule.waitForIdle()
        assertEquals(1, sheets())
        assertNull(app.opens.value)
    }

    @Test
    fun everyPlaceThePhoneAsksForExists() {
        start(PhoneTest.small())
        assertTrue(onTab("Overview") && backIsAndroids())
        for ((open, tab) in listOf("activity" to "Activity", "accounts" to "Accounts", "overview" to "Overview")) {
            asked(open)
            assertTrue(open, onTab(tab))
        }
        for (open in listOf("sms", "reports", "budgets", "backup")) {
            asked("overview")
            assertTrue(backIsAndroids())
            asked(open)
            assertFalse("$open has a page of its own", backIsAndroids())
            assertNull(app.opens.value)
            back()
        }
        for (open in listOf("new", "entry:lunch")) {
            asked(open)
            assertEquals(open, 1, sheets())
        }
    }

    @Test
    fun askedTwiceItOpensOnce() {
        start(PhoneTest.small())
        asked("new")
        asked("new")
        assertEquals(1, sheets())
        // Its icon was tapped: Hisab as it was left.
        asked(null)
        assertEquals(1, sheets())
        // Turned sideways, or closed by Android in the background: the sheet comes back too.
        recreate()
        assertEquals(1, sheets())
    }

    @Test
    fun aShareWhileASheetIsOpenTakesItsPlace() {
        start(PhoneTest.small())
        asked("new")
        app.sharedText.value = "You have received Tk 500.00"
        asked("sms")
        assertEquals(0, sheets())
        assertFalse(backIsAndroids())
    }

    @Test
    fun aNotificationAboutADeletedTransactionSaysSo() {
        start(PhoneTest.small())
        asked("entry:gone")
        assertEquals(0, sheets())
        assertTrue(shows("That transaction was deleted."))
        asked("nonsense")
        assertTrue(onTab("Overview"))
    }

    /** What was asked for opens once Hisab has been set up. */
    @Test
    fun withNothingSetUpYetTheFirstStartComesFirst() {
        start(null)
        asked("new")
        assertEquals(0, sheets())
        assertEquals("new", app.opens.value)
        app.repository.commit(PhoneTest.small().records())
        rule.waitUntil(10_000) { app.repository.book.value?.accounts?.size == 2 }
        rule.waitForIdle()
        assertEquals(1, sheets())
    }

    /** The picture while Hisab starts is drawn by Android, which has to know a theme chosen in Hisab. */
    @Test
    fun androidLearnsTheThemeChosenHere() {
        start(LedgerData())
        val told = listOf(ThemeChoice.SYSTEM, ThemeChoice.DARK, ThemeChoice.LIGHT, ThemeChoice.SYSTEM).map {
            app.preferences.theme.value = it
            rule.waitForIdle()
            shadowOf(app.getSystemService(UiModeManager::class.java)).applicationNightMode
        }
        assertEquals(listOf(UiModeManager.MODE_NIGHT_AUTO, UiModeManager.MODE_NIGHT_YES, UiModeManager.MODE_NIGHT_NO, UiModeManager.MODE_NIGHT_AUTO), told)
    }
}
