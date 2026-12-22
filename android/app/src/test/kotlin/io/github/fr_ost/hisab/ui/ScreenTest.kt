package io.github.fr_ost.hisab.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.phone.SmsReading
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The real app on the JVM (Robolectric), driven as a person would and drawn
 * with the phone's own graphics. `HISAB_SHOTS` is where pictures go.
 */
@RunWith(RobolectricTestRunner::class)
abstract class ScreenTest {
    @get:Rule val rule = createEmptyComposeRule()

    val app: HisabApplication get() = ApplicationProvider.getApplicationContext<Context>() as HisabApplication
    private var scenario: ActivityScenario<MainActivity>? = null

    /** Closes Hisab after a test. One that failed says what was on the screen then, and leaves a picture of it. */
    @get:Rule(order = 1) val closing = TestRule { test, about ->
        object : Statement() {
            override fun evaluate() = try {
                // What an earlier test read and nobody has said yet would lie over the page as a message.
                SmsReading.told()
                SmsReading.toldRecent()
                test.evaluate()
            } catch (e: Throwable) {
                runCatching { e.addSuppressed(Throwable("On the screen: " + words().joinToString(" | "))) }
                runCatching { shoot("failed-${about.methodName}") }
                throw e
            } finally {
                close()
                // What it still does in the background would reach into the next test.
                app.scope.cancel()
            }
        }
    }

    /** Everything written on the screen. */
    private fun words(): List<String> = rule.onAllNodes(SemanticsMatcher("has text") { it.config.contains(SemanticsProperties.Text) || it.config.contains(SemanticsProperties.EditableText) }, useUnmergedTree = true)
        .fetchSemanticsNodes().map { node -> node.config.getOrNull(SemanticsProperties.EditableText)?.text ?: node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") }

    /**
     * Open Hisab: with a year of invented entries unless another ledger (or
     * null, a new installation) is given; `size` as Android names it,
     * `letters` as the phone's text size, `open` as MainActivity's own.
     */
    fun start(ledger: LedgerData? = Demo.ledger(Dates.today(), System.currentTimeMillis()), size: String = "w392dp-h850dp", dark: Boolean = false, letters: Float = 1f, open: String? = null) {
        RuntimeEnvironment.setQualifiers("+$size-${if (dark) "night" else "notnight"}")
        RuntimeEnvironment.setFontScale(letters)
        rule.waitUntil(20_000) { app.repository.data.value != null }
        if (ledger != null) app.repository.commit(ledger.records())
        rule.waitUntil(20_000) { ledger == null || app.repository.book.value?.accounts?.isNotEmpty() == true || ledger.accounts.isEmpty() }
        app.opens.value = open
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForIdle()
    }

    fun activity(use: (MainActivity) -> Unit) {
        scenario!!.onActivity { use(it) }
        rule.waitForIdle()
    }

    /** Android takes the app's window away and brings it back (rotation, dark mode, a long time in the background). */
    fun recreate() {
        scenario!!.recreate()
        rule.waitForIdle()
    }

    /** Hisab goes out of sight (another app, the home screen), and comes back once `meanwhile` is done. */
    fun away(meanwhile: () -> Unit = {}) {
        scenario!!.moveToState(Lifecycle.State.CREATED)
        meanwhile()
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    fun go(open: String) {
        app.opens.value = open
        rule.waitForIdle()
    }

    fun shoot(name: String) {
        rule.waitForIdle()
        val dir = System.getenv("HISAB_SHOTS")?.let(::File) ?: return
        dir.mkdirs()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The last thing on the screen with this text (or spoken label): what an open sheet shows is after the page under it. */
    fun find(text: String, exact: Boolean = true): SemanticsNodeInteraction =
        rule.onAllNodes(hasText(text, substring = !exact) or hasContentDescription(text, substring = !exact)).onLast()

    /** Tap it. What is worked out in the background comes a moment later on a busy computer: it is waited for. */
    fun tap(text: String, exact: Boolean = true) {
        patiently { find(text, exact).assertExists() }
        waitUntilUncovered(find(text, exact).fetchSemanticsNode())
        find(text, exact).performClick()
        rule.waitForIdle()
    }

    /** A message along the bottom can lie over it, on a slow computer also a moment later than expected: as a person does, wait until that has gone. */
    private fun waitUntilUncovered(node: SemanticsNode) {
        val around = generateSequence(node) { it.parent }.toList()
        val covered = rule.onAllNodes(MESSAGE).fetchSemanticsNodes().any { message ->
            around.none { it.id == message.id } && generateSequence(message) { it.parent }.last().id == around.last().id && message.boundsInRoot.contains(node.boundsInRoot.center)
        }
        if (covered) rule.mainClock.advanceTimeBy(8_000)
        rule.waitForIdle()
    }

    /** Scroll the page until this text shows. */
    fun reach(text: String, exact: Boolean = false) {
        patiently { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = !exact) or hasContentDescription(text, substring = !exact)) }
        rule.waitForIdle()
    }

    /** Again and again for a few seconds, until it no longer fails. */
    private fun patiently(act: () -> Unit) {
        val until = System.currentTimeMillis() + 5_000
        while (true) {
            try {
                return act()
            } catch (e: AssertionError) {
                if (System.currentTimeMillis() > until) throw e
            }
            Thread.sleep(20)
            rule.waitForIdle()
        }
    }

    fun shows(text: String, exact: Boolean = false): Boolean =
        rule.onAllNodes(hasText(text, substring = !exact) or hasContentDescription(text, substring = !exact)).fetchSemanticsNodes().isNotEmpty()

    /** Hisab's window goes, as after swiping it away. */
    fun close() {
        scenario?.close()
    }

    /** Press the phone's Back. */
    fun back() {
        activity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private companion object {
        /** What Hisab says along the bottom (`NoticeCard`). */
        val MESSAGE = SemanticsMatcher("a message along the bottom") { it.config.contains(SemanticsProperties.LiveRegion) && it.config.getOrNull(SemanticsActions.OnClick)?.label == "Dismiss" }
    }
}
