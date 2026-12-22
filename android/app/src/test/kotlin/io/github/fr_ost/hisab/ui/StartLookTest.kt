package io.github.fr_ost.hisab.ui

import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.fr_ost.hisab.AppLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

/** The first start, Settings and the lock on other screens than the usual one: what has to be tapped can be reached and seen there too. */
class StartLookTest : ScreenTest() {
    @Test
    fun inTheDark() = walk("dark", dark = true)

    @Test
    fun onASmallPhoneWithLargeLetters() = walk("small", "w360dp-h640dp", letters = 1.3f)

    @Test
    fun sideways() = walk("side", "w640dp-h360dp-land")

    @Test
    fun withTheLargestLetters() = walk("huge", "w360dp-h640dp", letters = 2f)

    @Test
    fun onATablet() = walk("tablet", "w800dp-h1280dp")

    @Test
    fun longNamesAndLargeAmounts() {
        val name = "Dutch-Bangla Bank Savings Account 2"
        start(null, "w360dp-h640dp", letters = 1.3f)
        press("Start")
        press("Continue")
        waitFor("Where is your money?")
        press("Cash")
        press("Bank account")
        rule.onAllNodes(hasText("Name") and hasSetTextAction()).onLast().performScrollTo().performTextInput(name)
        rule.onAllNodes(hasText("What it holds now", substring = true) and hasSetTextAction()).onLast().performScrollTo().performTextInput("123456789.50")
        shoot("long-accounts")
        press("Add 1 account")
        waitFor("Keep it safe")
        back()
        waitFor("Added already")
        assertTrue(shows("৳12,34,56,789.50", exact = true))
        shoot("long-accounts-added")
    }

    private fun press(text: String, exact: Boolean = true) {
        val node = find(text, exact)
        // Not everything is in something that scrolls.
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        node.assertIsDisplayed()
        node.performClick()
        rule.waitForIdle()
    }

    private fun waitFor(text: String) = rule.waitUntil(20_000) { shows(text) }

    private fun walk(name: String, size: String = "w392dp-h850dp", dark: Boolean = false, letters: Float = 1f) {
        fun shot(what: String) = shoot("$name-$what")
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true)
        Shadow.extract<ShadowBiometricManager>(app.getSystemService(BiometricManager::class.java)).setAuthenticatorType(BiometricManager.Authenticators.DEVICE_CREDENTIAL)

        start(null, size, dark, letters)
        shot("1-hello")
        press("Start")
        shot("2-sms")
        press("Turn on automatic reading")
        shot("2-sms-disclosure")
        press("Not now")
        press("Not now")
        shot("3-you")
        press("Continue")
        waitFor("Where is your money?")
        press("bKash")
        shot("4-accounts")
        press("Add 2 accounts")
        waitFor("Keep it safe")
        shot("5-safe")
        press("Open Hisab")
        waitFor("Overview")

        tap("More")
        reach("Settings")
        press("Settings")
        shot("settings-1")
        for ((n, text) in listOf("Spending usually in", "Hide amounts", "Budget alerts", "Quick settings", "Erase everything…").withIndex()) {
            reach(text)
            shot("settings-${n + 2}")
        }
        press("Erase everything…")
        shot("settings-erase")
        press("Close")
        reach("Main currency")
        press("Main currency, ", exact = false)
        press("US dollar", exact = false)
        shot("settings-main")
        press("Close")
        tap("More")

        reach("App lock")
        press("App lock")
        press("A PIN")
        shot("lock-set")
        repeat(2) {
            "2580".forEach { digit -> press(digit.toString()) }
            press(if (it == 0) "Continue" else "Set this PIN")
        }
        rule.waitUntil(20_000) { app.lock.method == AppLock.Method.PIN }
        shot("lock-settings")
        // "App lock is on" lies over the button on a small screen until it goes by itself.
        rule.mainClock.advanceTimeBy(5_000)
        reach("Lock now")
        press("Lock now")
        shot("lock")
        press("Forgot your PIN?")
        shot("lock-forgotten")
        press("Close")
        "2580".forEach { digit -> press(digit.toString()) }
        press("Unlock")
        waitFor("App lock")
        assertFalse(app.lock.locked.value)
        assertEquals(2, app.repository.book.value?.accounts?.size)
    }
}
