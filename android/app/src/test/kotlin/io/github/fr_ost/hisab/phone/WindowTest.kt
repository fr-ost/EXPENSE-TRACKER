package io.github.fr_ost.hisab.phone

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.BadParcelableException
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.view.WindowCompat
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.ui.theme.ThemeChoice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowActivity
import org.robolectric.util.ReflectionHelpers

/** Hisab's one window: what it was asked to open, how it is dressed, and what the recent apps show of it. */
class WindowTest : PhoneTest() {
    /** Without it the pages of a closed window go on for as long as there are tests, and hold on to all that those show. */
    @get:Rule val pages = createEmptyComposeRule()
    private val windows = mutableListOf<ActivityController<MainActivity>>()

    @After
    fun closeThemAll() = windows.forEach { it.close() }

    private fun open(intent: Intent = MainActivity.intent(app, null), state: Bundle? = null): ActivityController<MainActivity> {
        val window = Robolectric.buildActivity(MainActivity::class.java, intent)
        windows += window
        if (state == null) window.setup() else window.create(state).start().restoreInstanceState(state).resume().visible()
        shadowOf(Looper.getMainLooper()).idle()
        return window
    }

    /** What Android keeps of a window it closes in the background; Hisab itself has forgotten everything then. */
    private fun ActivityController<MainActivity>.closedByAndroid(): Bundle {
        val state = Bundle()
        pause().stop().saveInstanceState(state).destroy()
        app.opens.value = null
        app.sharedText.value = null
        return state
    }

    /** Behind the lock what was asked for waits: the pages would take it at once. */
    private fun locked() {
        begin()
        app.lock.setPin("2468")
        app.lock.lockNow()
    }

    @Test
    fun whatWasAskedForWaitsAlsoWhenAndroidClosesHisab() {
        locked()
        val window = open(MainActivity.intent(app, "new"))
        assertEquals("new", app.opens.value)
        app.sharedText.value = "You have received Tk 500.00"
        val state = window.closedByAndroid()
        open(state = state)
        assertEquals("new", app.opens.value)
        assertEquals("You have received Tk 500.00", app.sharedText.value)
    }

    @Test
    fun whatWasShownIsntAskedForAgain() {
        locked()
        val window = open(MainActivity.intent(app, "new"))
        app.opens.value = null // the pages have taken it
        assertNull(window.closedByAndroid().let { open(MainActivity.intent(app, "new"), it); app.opens.value })
        // Turned sideways: the same window again, with the same intent.
        open(MainActivity.intent(app, "new")).also { app.opens.value = null }.recreate()
        assertNull(app.opens.value)
    }

    @Test
    fun somethingNewerIsntReplacedByWhatWasKept() {
        locked()
        val state = open(MainActivity.intent(app, "new")).closedByAndroid()
        // Android starts Hisab again for a tap on a notification, and brings its window back as well.
        app.opens.value = "entry:lunch"
        open(state = state)
        assertEquals("entry:lunch", app.opens.value)
    }

    /** Android refuses to keep more than about a megabyte of a window, and closes the app for it. */
    @Test
    fun aVeryLongTextIsntGivenToAndroidToKeep() {
        locked()
        val window = open()
        app.sharedText.value = "x".repeat(200_000)
        val state = Bundle()
        window.pause().stop().saveInstanceState(state)
        assertNull(state.getString("shared"))
        window.start().resume()
        assertEquals("Hisab itself still has it", 200_000, app.sharedText.value!!.length)
    }

    @Test
    fun openedFromTheRecentAppsItDoesntRepeatWhatItWasStartedFor() {
        locked()
        open(MainActivity.intent(app, "new").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertNull(app.opens.value)
    }

    /** Any app can start this window, with anything in the intent. */
    @Test
    fun oddIntentsAreHarmless() {
        locked()
        open(Intent(app, MainActivity::class.java))
        assertNull(app.opens.value)
        open(Intent(app, MainActivity::class.java).putExtra("open", 5))
        assertNull(app.opens.value)
        // Things of a class Hisab doesn't have can't be unpacked.
        open(object : Intent(app, MainActivity::class.java) {
            override fun getStringExtra(name: String?): String? = throw BadParcelableException("ClassNotFoundException when unmarshalling")
        })
        assertNull(app.opens.value)
        open(Intent(app, MainActivity::class.java).putExtra("open", "entry:" + "x".repeat(500_000)))
        assertTrue(app.opens.value!!.length < 1_000)
    }

    @Test
    fun theWindowAndThePhonesBarsFollowTheTheme() {
        for (phone in listOf("notnight", "night")) for (theme in ThemeChoice.entries) {
            RuntimeEnvironment.setQualifiers("+$phone")
            app.preferences.theme.value = theme
            val dark = if (theme == ThemeChoice.SYSTEM) phone == "night" else theme == ThemeChoice.DARK
            val window = open().get().window
            val said = "$theme on a phone that is $phone"
            assertEquals(said, app.getColor(if (dark) R.color.ink else R.color.canvas), (window.decorView.background as ColorDrawable).color)
            WindowCompat.getInsetsController(window, window.decorView).let {
                assertEquals(said, !dark, it.isAppearanceLightStatusBars)
                assertEquals(said, !dark, it.isAppearanceLightNavigationBars)
            }
            @Suppress("DEPRECATION") // From Android 15 on they always are.
            assertEquals(said, listOf(Color.TRANSPARENT, Color.TRANSPARENT), listOf(window.statusBarColor, window.navigationBarColor))
        }
    }

    /** What an activity asked of Android about its picture among the recent apps. */
    @Implements(Activity::class)
    class RecentPictures : ShadowActivity() {
        var shown = true
            private set

        @Suppress("unused", "ProtectedInFinal") // Called in place of Activity's own.
        @Implementation
        protected fun setRecentsScreenshotEnabled(enabled: Boolean) {
            shown = enabled
        }
    }

    private fun pictured(window: ActivityController<MainActivity>) = (shadowOf(window.get()) as RecentPictures).shown
    private fun secret(window: ActivityController<MainActivity>) = window.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test
    @Config(shadows = [RecentPictures::class])
    fun withALockOnTheRecentAppsShowNothingOfHisab() {
        begin()
        val window = open()
        assertTrue(pictured(window))
        app.lock.setPin("2468")
        until("no picture") { !pictured(window) }
        assertTrue("The person can still make pictures of the screen", !secret(window))
        app.lock.turnOff()
        until("a picture again") { pictured(window) }
    }

    /** Before Android 13 the only way also keeps the person's own pictures of the screen away. */
    @Test
    fun beforeAndroid13TheWindowIsSecretWithALockOn() {
        begin()
        val version = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 32)
        try {
            val window = open()
            assertTrue(!secret(window))
            app.lock.setPin("2468")
            until("a secret window") { secret(window) }
            app.lock.turnOff()
            until("an open one") { !secret(window) }
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", version)
        }
    }
}
