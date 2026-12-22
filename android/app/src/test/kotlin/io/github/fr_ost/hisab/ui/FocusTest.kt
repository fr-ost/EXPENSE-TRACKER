package io.github.fr_ost.hisab.ui

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * The keyboard opens on a tap, never by itself: also on Android 8, which
 * gives the focus to the first field of a window whenever nothing else has it.
 */
@Config(sdk = [26, 36])
class FocusTest : ScreenTest() {
    private fun field(name: String) = rule.onAllNodes(hasSetTextAction() and (hasText(name, substring = true) or hasContentDescription(name, substring = true))).onLast()

    private fun nothingIsBeingTyped(where: String) {
        rule.waitForIdle()
        assertEquals(where, 0, rule.onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().size)
    }

    @Test
    fun noFieldOfAFormTakesItUnasked() {
        start()
        go("new")
        rule.waitUntil(20_000) { shows("Paid from") }
        nothingIsBeingTyped("The form has just opened")
        field("Amount").performClick()
        rule.waitForIdle()
        field("Amount").assertIsFocused()
        field("Amount").performTextInput("120.50")
        find("Food").performScrollTo().performClick()
        nothingIsBeingTyped("A category was chosen")
        field("Description").performScrollTo().performClick()
        rule.waitForIdle()
        field("Description").assertIsFocused()
        field("Description").performTextInput("Tea and samosa")
        find("Yesterday").performScrollTo().performClick()
        nothingIsBeingTyped("A day was chosen")
    }

    @Test
    fun noFieldOfAPageTakesItUnasked() {
        start(null)
        tap("Start")
        assertTrue(shows("Your name"))
        nothingIsBeingTyped("The page has just come")
        field("Your name").performClick()
        field("Your name").performTextInput("Rafi")
        rule.waitForIdle()
        field("Your name").assertIsFocused()
        tap("Continue")
        rule.waitUntil(20_000) { shows("Where is your money?") }
        nothingIsBeingTyped("The next step has come")
    }
}
