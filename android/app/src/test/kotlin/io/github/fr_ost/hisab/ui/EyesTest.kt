package io.github.fr_ost.hisab.ui

import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.kit.FitText
import io.github.fr_ost.hisab.ui.kit.Prose
import io.github.fr_ost.hisab.ui.kit.QuietNote
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What only somebody looking at Hisab, or listening to it, would notice: every
 * page and form with long names and amounts in crores, gone through by
 * `faults`, and what once looked or sounded wrong.
 */
class EyesTest : LedgerFormsTest() {
    private fun Float.dp() = this / rule.density.density

    /** These words themselves, not what they stand in: the last ones of the page. */
    private fun words(text: String, exact: Boolean = true): SemanticsNode = rule.onAllNodes(hasText(text, substring = !exact), useUnmergedTree = true).fetchSemanticsNodes().last()

    /** Words line by line, as they are drawn. */
    private fun lines(words: SemanticsNode): List<String> = words.layouts().first().let { drawn ->
        (0 until drawn.lineCount).map { drawn.layoutInput.text.text.substring(drawn.getLineStart(it), drawn.getLineEnd(it)).replace("\u2060", "").replace('\u00A0', ' ').trim() }
    }

    private fun wait(text: String) = rule.waitUntil("shows “$text”", 15_000) { shows(text) }

    /** What is cut, broken or squeezed on the topmost layer. */
    private fun badWords() = faults(contrast = false).filter { it.substringBefore(' ') in setOf("CUT", "CLIPPED", "BROKEN", "SQUEEZED") }

    // ---- Every page and form ----------------------------------------------------

    /** What is as it should be, and what a page can't help. */
    private fun fine(fault: String) = when {
        // Only the details of a transaction may end in dots: a tap shows all of it. And the example in an empty search field.
        fault.startsWith("CUT “") -> " · " in fault || " → " in fault || "“Find a word or amount”" in fault
        // Java, which tells how wide the longest word is, would break a time after its colon ("8:|00 pm"). Android wouldn't.
        fault.startsWith("BROKEN “") -> Regex("“\\d+:\\d\\d.[ap]\\|m").containsMatchIn(fault) ||
            // One word, wider in huge letters than the narrowest screen: a name in a list with a picture beside it.
            "“Entertain|ment”" in fault || "“kotlinx.serializati|on”" in fault
        fault.startsWith("SMALL TARGET") -> {
            val (wide, high) = fault.substringAfterLast(' ').split('×').map(String::toFloat)
            // Side by side in equal parts of one line (colours, pictures, a choice): not as wide as they are high. A link beside a title has a row right under it.
            wide >= 35 && high >= 48 || high >= 40 && ("“All accounts”" in fault || "“View all”" in fault)
        }
        // The handle is there to see; the X beside it does the same. The colours of categories and accounts are the website's.
        fault.startsWith("FAINT PICTURE") -> listOf("Drag handle", "Orange", "Amber", "Lime", "Knife and fork").any { "“$it”" in fault }
        else -> false
    }

    private fun nothingIsWrong(
        size: String, dark: Boolean = false, letters: Float = 1f, contrast: Boolean = true,
        ledger: LedgerData = everything(today), pages: List<Pair<Screen, String>> = everyPage(today), sheets: List<Pair<Sheet, String>> = everySheet(ledger, today),
    ) {
        host(ledger, Screen.Licences, size = size, dark = dark, letters = letters)
        val found = mutableListOf<String>()
        fun look(at: Any, word: String) {
            wait(word)
            faults(contrast).filterNot(::fine).mapTo(found) { "$at: $it" }
        }
        for ((screen, word) in pages) {
            rule.runOnIdle { nav.open(screen) }
            look(screen, word)
        }
        for ((sheet, word) in sheets) {
            rule.runOnIdle { nav.open(sheet) }
            look(sheet, word)
            rule.runOnIdle { nav.sheets.toList().forEach(nav::close) }
        }
        assertEquals("", found.joinToString("\n"))
    }

    @Test fun nothingIsWrong() = nothingIsWrong("w392dp-h4600dp")

    @Test fun nothingIsWrongInTheDarkInLargeLetters() = nothingIsWrong("w360dp-h5600dp", dark = true, letters = 1.3f)

    @Test fun nothingIsWrongInHugeLetters() = nothingIsWrong("w360dp-h7600dp", letters = 2f, contrast = false)

    /** Android makes everything on the screen larger when it is asked to, but never leaves an app less than this. */
    @Test fun nothingIsWrongInHugeLettersOnTheNarrowestScreen() = nothingIsWrong("w320dp-h7600dp", letters = 2f, contrast = false)

    /** Letters so little larger that the day still stands beside what comes. */
    @Test fun nothingIsWrongWithWhatComesOnTheNarrowestScreen() = nothingIsWrong("w320dp-h5600dp", letters = 1.15f, contrast = false, pages = listOf(Screen.Recurring to "Next 30 days"), sheets = emptyList())

    @Test fun nothingIsWrongWithNothingRecorded() = nothingIsWrong("w360dp-h4600dp", letters = 2f, contrast = false, ledger = LedgerData(categories = categories), pages = everyPageWithNothing(), sheets = emptyList())

    @Test
    fun nothingIsWrongWhileAmountsAreHidden() {
        app.preferences.hideAmounts.value = true
        nothingIsWrong("w360dp-h7600dp", letters = 2f, contrast = false, sheets = emptyList())
    }

    // ---- To look at -------------------------------------------------------------

    @Test fun aLinkStandsOnTheLineOfItsTitle() = aLinkStandsOnTheLineOfItsTitle(1f)

    @Test fun aLinkStandsOnTheFirstLineOfItsTitleInHugeLetters() = aLinkStandsOnTheLineOfItsTitle(2f)

    private fun aLinkStandsOnTheLineOfItsTitle(letters: Float) {
        host(everything(today), Screen.Account("bank"), size = "w392dp-h7600dp", letters = letters)
        wait("Current balance")
        val title = words("Balance updates")
        val link = words("Update").boundsInRoot
        assertEquals((title.boundsInRoot.top + title.layouts().first().getLineBottom(0) / 2).dp(), link.center.y.dp(), 1.5f)
        // The words under them have the width of the card, not what the link leaves of it.
        assertTrue(words("What you checked or an SMS reported.", exact = false).boundsInRoot.right > link.left)
    }

    @Test
    fun aLinkBeginsWhereTheWordsAboveItDo() {
        host(small, Screen.Sms, size = "w392dp-h1200dp")
        press("Turn on automatic reading")
        // Its letters: around them is some room of the link's own.
        assertEquals(words("Hisab collects SMS", exact = false).positionInRoot.x.dp(), words("Privacy policy").positionInRoot.x.dp() + 4, 1f)
    }

    @Test
    fun theXOfAFormStaysBesideTheFirstLineOfItsName() {
        host(small, Screen.More, Sheet.NewRecurring(), size = "w360dp-h640dp", letters = 2f)
        val name = words("New recurring transaction")
        assertTrue(lines(name).size > 1)
        val x = rule.onAllNodes(hasContentDescription("Close")).onLast().fetchSemanticsNode().boundsInRoot
        assertTrue("$x beside ${name.boundsInRoot}", x.center.y < name.boundsInRoot.top + name.layouts().first().getLineBottom(0))
    }

    @Test
    fun fieldsBesideEachOtherStandOnOneLine() {
        host(small, Screen.More, Sheet.UpdateBalance("cash"))
        val (date, time) = listOf("As of, ", "Time, ").map { find(it, exact = false).fetchSemanticsNode().positionInRoot.y }
        assertEquals(date, time)
    }

    /** "−" at the end of one line and "৳33,95,564.51" on the next is no amount. */
    @Test
    fun anAmountStaysWithItsMinusSign() {
        host(everything(today), Screen.Account("bank"), size = "w392dp-h850dp")
        wait("Current balance")
        reach("From an SMS")
        press("Remove the balance update of ", exact = false)
        val asked = words("still holds −৳33,95,564.51 now", exact = false)
        assertEquals(emptyList<String>(), lines(asked).filter { it.endsWith("−") })
    }

    /** Nor is it without its plus sign, or broken where it has a comma; and "4:41" at the end of a line and "pm" on the next is no time. */
    @Test
    fun anAmountAndATimeAreInOnePieceHoweverNarrowTheirPlaceIs() {
        host(small, Screen.Licences)
        val said = "Opened at −৳12,34,56,789.50 and corrected by +৳24,34,25,789.49 at 4:41 pm"
        var width by mutableIntStateOf(330)
        activity { it.setContent { HisabTheme { Column(Modifier.width(width.dp)) { Prose("$said.", Hisab.type.small); QuietNote(said) } } } }
        val broken = mutableListOf<String>()
        for (narrower in 330 downTo 60) {
            rule.runOnIdle { width = narrower }
            // Prose has the size it has: the amount itself fits in 130 dp.
            for (text in listOfNotNull("$said.".takeIf { narrower >= 130 }, said)) {
                val lines = lines(words(text))
                if (listOf("−৳12,34,56,789.50", "+৳24,34,25,789.49", "4:41 pm").any { piece -> lines.none { piece in it } }) broken += "$narrower dp: ${lines.joinToString("|")}"
            }
        }
        assertEquals("", broken.joinToString("\n"))
    }

    /** The totals over a list get smaller together until the longest fits, to its last digit. Letters stand on whole pixels, so half as large isn't quite half as wide. */
    @Test
    fun theTotalsOfAListFitHoweverWideTheyMayBe() {
        host(everything(today), Screen.Activity(), size = "w620dp-h900dp")
        wait("17 transactions")
        val cut = mutableListOf<String>()
        for (width in 340..620 step 5) {
            activity { it.findViewById<View>(android.R.id.content).apply { layoutParams = layoutParams.apply { this.width = (width * rule.density.density).toInt() } } }
            for (amount in listOf("৳12,35,51,789.50", "৳49,41,04,458.49", "−৳37,05,52,668.99").map(::words)) {
                val needs = amount.layouts().first().multiParagraph.intrinsics.maxIntrinsicWidth
                if (needs > amount.size.width) cut += "$width dp: ${amount.spoken} has ${amount.size.width} of $needs"
            }
        }
        assertEquals("", cut.joinToString("\n"))
    }

    /** An amount on a line of its own room is as large as it should be when it fits, and as much smaller as it takes when it doesn't. */
    @Test
    fun anAmountIsSmallerOnlyWhenItHasToBe() {
        host(small, Screen.Licences)
        val said = "−৳12,34,56,789.50"
        var width by mutableIntStateOf(330)
        activity { it.setContent { HisabTheme { Column { Box(Modifier.width(width.dp)) { FitText(said, Hisab.type.amount) }; Text(said, style = Hisab.type.amount) } } } }
        fun drawn() = rule.onAllNodes(hasText(said)).fetchSemanticsNodes().map { it.layouts().first().multiParagraph.intrinsics.maxIntrinsicWidth to it.size.width }
        val usual = drawn().last().first
        assertEquals(usual, drawn().first().first)
        for (narrower in 200 downTo 60 step 7) {
            rule.runOnIdle { width = narrower }
            val (needs, has) = drawn().first()
            assertTrue("$narrower dp: $needs in $has", needs <= has && (needs == usual || needs > has * 0.9f))
        }
    }

    private fun severalChosen(letters: Float): List<SemanticsNode> {
        host(everything(today), Screen.Activity(), size = "w360dp-h640dp", letters = letters)
        wait("17 transactions")
        press("Select")
        press("Select all")
        return listOf("Category", "Spent for", "Delete").map { find(it).fetchSemanticsNode() }
    }

    @Test
    fun whatCanBeDoneWithSeveralIsReadableInHugeLetters() {
        severalChosen(2f)
        assertEquals(emptyList<String>(), badWords().filter { "BROKEN" in it })
    }

    @Test
    fun whatCanBeDoneWithSeveralSharesTheLine() {
        val buttons = severalChosen(1f).map { it.boundsInRoot }
        assertEquals(1, buttons.map { it.top }.distinct().size)
        buttons.zipWithNext { a, b -> assertEquals(a.width.dp(), b.width.dp(), 1f) }
    }

    @Test
    fun whatCanBeDoneWithSeveralStaysAsItIsWhileTheyAreSaved() {
        val before = severalChosen(1f).map { it.boundsInRoot }
        val (held, done) = listOf(CountDownLatch(1), CountDownLatch(1))
        thread { synchronized(app.repository) { held.countDown(); done.await(30, TimeUnit.SECONDS) } }
        held.await()
        press("Spent for")
        press("Family")
        rule.waitUntil("being saved", 15_000) { SemanticsProperties.Disabled in find("Delete").fetchSemanticsNode().config }
        rule.waitForIdle()
        val broken = badWords().filter { "BROKEN" in it }
        val after = listOf("Category", "Spent for", "Delete").map { find(it).fetchSemanticsNode().boundsInRoot }
        done.countDown()
        assertEquals(emptyList<String>(), broken)
        assertEquals(before, after)
        rule.waitUntil("saved", 15_000) { shows("Changed ", exact = false) }
    }

    @Test
    fun aNameIsWholeWhereItIsChosen() {
        val name = "Dutch-Bangla Bank Savings Account 2 (joint with Mother)"
        host(everything(today), Screen.More, Sheet.NewEntry(EntryType.EXPENSE), size = "w360dp-h2400dp", letters = 1.3f)
        press("Paid from, ", exact = false)
        wait(name)
        assertEquals(emptyList<String>(), badWords())
        tap(name, exact = false)
        assertEquals(emptyList<String>(), badWords())
    }

    @Test
    fun aNameIsWholeWhereAccountsArePutInOrder() {
        host(everything(today), Screen.Accounts, size = "w360dp-h2400dp", letters = 1.3f)
        wait("Across 6 accounts")
        press("Reorder")
        assertEquals(emptyList<String>(), badWords())
    }

    @Test
    fun aPagesNameIsWholeInItsBar() {
        host(everything(today), Screen.Activity(), size = "w360dp-h640dp", letters = 2f)
        wait("17 transactions")
        reach("Ride to Dhanmondi")
        assertEquals(listOf("Transactions"), lines(words("Transactions")))
        assertEquals(emptyList<String>(), badWords().filter { "“Transactions”" in it })
    }

    @Test
    fun choicesKeepApartWhenTheyNeedMoreThanOneLine() {
        host(small, Screen.More, Sheet.NewAccount(), size = "w360dp-h2400dp", letters = 2f)
        val choices = listOf("Cash", "Bank", "Mobile wallet", "Card", "Exchange", "Other").map { find(it).fetchSemanticsNode().boundsInRoot }
        val rows = choices.groupBy { it.top }.values.sortedBy { it.first().top }
        assertTrue(rows.size > 1)
        rows.zipWithNext { above, below -> assertTrue("${above.first()} over ${below.first()}", (below.first().top - above.first().bottom).dp() >= 6) }
    }

    @Test
    fun theDetailsOfATransactionAreWholeInHugeLetters() {
        val example = Demo.ledger(today, System.currentTimeMillis())
        host(example, Screen.Account(example.accounts.first { it.name.startsWith("Salary") }.id), size = "w360dp-h4600dp", letters = 2f)
        wait("History")
        assertTrue(shows(" · Salary account 4567 → bKash"))
        assertEquals(emptyList<String>(), badWords())
    }

    @Test
    fun aNoticeIsWholeInHugeLetters() {
        host(everything(today), Screen.Activity(), Sheet.NewEntry(EntryType.EXPENSE), size = "w360dp-h640dp", letters = 2f)
        wait("New transaction")
        rule.onNode(hasSetTextAction() and hasContentDescription("Amount, ", substring = true)).performTextReplacement("350")
        press("Food")
        type("Description", "Vegetables, fish and a chicken from the bazaar")
        press("Add expense", exact = false)
        wait("Added ৳350")
        val said = words("Vegetables, fish and a chicken from the bazaar · ", exact = false).layouts().first()
        assertFalse(lines(words("Vegetables, fish and a chicken from the bazaar · ", exact = false)).toString(), said.hasVisualOverflow)
    }

    @Test
    fun theMarkOfATransactionStandsBesideTheFirstLineOfItsName() {
        host(everything(today), Screen.Account("bank"), size = "w392dp-h4600dp")
        wait("Current balance")
        val name = words("Rent for the flat in Dhanmondi", exact = false)
        assertTrue(lines(name).size > 1)
        val mark = rule.onAllNodes(hasContentDescription("Recurring"), useUnmergedTree = true).fetchSemanticsNodes().last().boundsInRoot
        assertTrue("$mark beside ${name.boundsInRoot}", mark.center.y < name.boundsInRoot.top + name.layouts().first().getLineBottom(0))
    }

    @Test
    fun aPictureStandsInTheMiddleOfTheFirstLineBesideIt() {
        host(everything(today), Screen.Backup, size = "w360dp-h7600dp", letters = 2f)
        wait("What a backup has in it")
        val beside = words("It isn't encrypted", exact = false)
        val line = beside.layouts().first().getLineBottom(0)
        val drawn = picture()
        val (left, top) = beside.boundsInRoot
        val columns = (left - 30 * rule.density.density).toInt() until (left - 4 * rule.density.density).toInt()
        val rows = (top.toInt() until (top + 2 * line).toInt()).filter { y -> columns.any { x -> drawn.getPixel(x, y) != drawn.getPixel(columns.first, y) } }
        assertEquals("the eye beside a line ${line.dp()} high", line.dp() / 2, ((rows.first() + rows.last() + 1) / 2f - top).dp(), 1.5f)
    }

    /** Six weeks are higher than a phone held sideways: a finger brings up the last ones. */
    private fun choose(day: LocalDate, size: String) {
        host(small, Screen.More, Sheet.NewEntry(EntryType.EXPENSE), size = size)
        press("Date, ", exact = false)
        val other = "${day.year}" != today.take(4)
        if (other) {
            press("change the year", exact = false)
            press("Navigate to year ${day.year}")
        }
        val name = day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US))
        rule.onAllNodes(hasContentDescription(name.substringAfter(", ").replace(Regex(" \\d+,"), " 1,"), substring = true) or hasText(name.substringAfter(", ").replace(Regex(" \\d+,"), " 1,"), substring = true)).onFirst()
            .performTouchInput { swipe(center, center - Offset(0f, 150.dp.toPx()), 300) }
        rule.waitForIdle()
        tap(name, exact = false)
        tap("Choose")
        assertTrue(shows("Date, " + if (other) Words.medium("$day") else Words.long("$day").removeSuffix(" ${day.year}"), exact = true))
    }

    private val lastDay = LocalDate.parse(Dates.monthEnd(Dates.monthOf(today)))

    @Test fun theLastDayOfAMonthCanBeChosen() = choose(lastDay, "w392dp-h850dp")

    @Test fun theLastDayOfAMonthCanBeChosenOnAPhoneHeldSideways() = choose(lastDay, "w640dp-h360dp-land")

    @Test fun aDayOfAnotherYearCanBeChosen() = choose(lastDay.minusYears(1), "w392dp-h850dp")

    @Test fun aDayOfAnotherYearCanBeChosenOnAPhoneHeldSideways() = choose(lastDay.minusYears(1), "w640dp-h360dp-land")

    // ---- To listen to -----------------------------------------------------------

    @Test
    fun anAccountIsNamedOnce() {
        host(small, Screen.Overview, size = "w392dp-h2400dp")
        wait("Total balance")
        assertEquals(emptyList<String>(), stops().filter { "Cash, Cash" in it })
        rule.runOnIdle { nav.open(Sheet.NewEntry(EntryType.EXPENSE)) }
        press("Paid from, ", exact = false)
        assertEquals(1, stops().count { "Cash, ৳1,000" in it })
        assertEquals(emptyList<String>(), stops().filter { "Cash, Cash" in it })
    }

    private fun isReadOut(text: String) = words(text, exact = false).config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite

    @Test
    fun whatIsWrongIsReadOut() {
        host(small, Screen.More, Sheet.NewEntry(EntryType.EXPENSE))
        press("Add expense")
        assertTrue(isReadOut("Enter an amount"))
        assertTrue(isReadOut("Choose a category"))
    }

    @Test
    fun theCalculatorSaysWhatASumComesTo() {
        host(small, Screen.More, Sheet.NewEntry(EntryType.EXPENSE))
        press("Open the calculator")
        for (key in listOf("1", "2", "0", "0", "Plus", "3", "5", "0")) press(key)
        val said = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion), useUnmergedTree = true).fetchSemanticsNodes().map { it.spoken.replace("\u00A0", " ") }
        assertTrue("$said", said.any { "1,200 + 350 = 1,550" in it })
    }

    private fun isHeading(text: String) = SemanticsProperties.Heading in words(text).config

    @Test
    fun theNameOfADialogIsAHeading() {
        host(everything(today), Screen.Account("cash"))
        wait("Current balance")
        reach("Remove the balance update of ")
        press("Remove the balance update of ", exact = false)
        assertTrue(isHeading("Remove this balance update?"))
        tap("Cancel")
        rule.runOnIdle { nav.open(Sheet.NewEntry(EntryType.EXPENSE)) }
        press("Time")
        assertTrue(isHeading("What time?"))
    }

    /** What is in the empty field is gone with the first letter, and what it is for with it. */
    @Test
    fun aSearchFieldSaysWhatItIsForWhileSomethingIsTypedInIt() {
        host(small, Screen.More, Sheet.NewAccount())
        press("All icons")
        val field = rule.onAllNodes(hasSetTextAction()).onLast()
        field.performTextReplacement("bank")
        rule.onNode(hasSetTextAction() and hasContentDescription("Search the icons") and hasImeAction(ImeAction.Search)).assertExists()
    }

    // ---- To type in -------------------------------------------------------------

    @Test
    fun theLastFieldOfAFormSaysItIsDone() {
        host(everything(today), Screen.Settings)
        press("Main currency, ", exact = false)
        pick("US dollar")
        wait("What are your other currencies worth in it?")
        assertEquals(ImeAction.Done, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().last().config[SemanticsProperties.ImeAction])
    }

    /** The commas are only drawn: what is typed at the front stays at the front. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aDigitAtTheFrontOfAnAmountStaysThere() {
        host(small, Screen.More, Sheet.NewEntry(EntryType.EXPENSE))
        val field = rule.onNode(hasSetTextAction() and hasContentDescription("Amount, ", substring = true))
        field.performTextReplacement("234567")
        field.performTextInputSelection(TextRange(0))
        field.performTextInput("1")
        field.performTextInput("9")
        assertEquals("1,92,34,567", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
}
