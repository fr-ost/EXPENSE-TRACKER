package io.github.fr_ost.hisab.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Demo
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountHero
import io.github.fr_ost.hisab.ui.kit.AmountInput
import io.github.fr_ost.hisab.ui.kit.BarChart
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.ChartLine
import io.github.fr_ost.hisab.ui.kit.ChartRow
import io.github.fr_ost.hisab.ui.kit.ChartTip
import io.github.fr_ost.hisab.ui.kit.Chip
import io.github.fr_ost.hisab.ui.kit.DatePick
import io.github.fr_ost.hisab.ui.kit.FigureLine
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.LineChart
import io.github.fr_ost.hisab.ui.kit.ListCard
import io.github.fr_ost.hisab.ui.kit.Meter
import io.github.fr_ost.hisab.ui.kit.Note
import io.github.fr_ost.hisab.ui.kit.NoteTone
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The pieces every screen is made of. */
@RunWith(RobolectricTestRunner::class)
class KitTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shoot(name: String) {
        rule.waitForIdle()
        val dir = System.getenv("HISAB_SHOTS")?.let(::File) ?: return
        dir.mkdirs()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(dir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Gallery() {
        val c = Hisab.colors
        Column(Modifier.fillMaxSize().background(c.canvas).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HCard {
                CardTitle("Cash flow", "Income and spending by month")
                Gap(12)
                BarChart(
                    values = (0 until 6).map { listOf(9_200_000L + it * 300_000, 6_000_000L + it * 700_000) },
                    colors = listOf(c.chartIncome, c.chartExpense),
                    axis = { Money.short(it) },
                    label = { listOf("Jul", "Aug", "Sep", "Oct", "Nov", "Dec")[it] },
                    description = "Six months",
                    tip = { ChartTip("Month $it", listOf(ChartRow("Income", "৳92,000", c.chartIncome))) },
                    strongLabel = 5,
                )
                LineChart(
                    listOf(ChartLine((1..31).map { if (it > 22) null else it * 250_000L }, c.chartExpense), ChartLine((1..31).map { it * 210_000L }, c.chartMuted, strong = false)),
                    axis = { Money.short(it) }, label = { "${it + 1}" }, description = "Pace", tip = { null }, height = 160.dp,
                )
            }
            HCard {
                FigureLine("Income", "৳1,19,016", valueColor = c.positiveText, note = "Everything recorded as income")
                FigureLine("A line with rather long words that wrap", "−৳12,34,56,789.50")
                Meter(0.6f, c.accent)
                Note("98% used · ৳1,226 left", NoteTone.WARNING, Lucide.CircleAlert)
            }
            Segmented(listOf("Expense", "Income", "Transfer"), "Expense", { it }, {})
            HButton("Save", {}, icon = Lucide.Check)
            HButton("Delete", {}, kind = ButtonKind.DANGER)
            Chip("Family", true, {})
        }
    }

    @Test
    fun galleryInBothThemesAndLargeLetters() {
        var dark by mutableStateOf(false)
        rule.setContent { HisabTheme(dark) { Gallery() } }
        shoot("kit-light")
        dark = true
        shoot("kit-dark")
    }

    @Test
    fun galleryInLargeLetters() {
        rule.activityRule.scenario.close()
        RuntimeEnvironment.setFontScale(1.6f)
        androidx.test.core.app.ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { HisabTheme(false) { Gallery() } } }
            shoot("kit-large")
        }
    }

    /** The ledger's own pieces, on invented data. */
    @Composable
    private fun WithBook(content: @Composable () -> Unit) {
        val book = androidx.compose.runtime.remember { Book(Demo.ledger(Dates.today(), System.currentTimeMillis()), Dates.today()).prepare() }
        HisabTheme(false) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalApp provides androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>() as io.github.fr_ost.hisab.HisabApplication,
                LocalBook provides book,
                LocalNav provides rememberNavigator(),
            ) { content() }
        }
    }

    @Test
    fun entryRowsInEveryKind() {
        rule.setContent {
            WithBook {
                val book = LocalBook.current
                Column(Modifier.fillMaxSize().background(Hisab.colors.canvas).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonthSwitcher(book.month, {})
                    ListCard {
                        val all = book.live.transactions.sortedByDescending { it.date }
                        val some = all.filter { it.type == EntryType.TRANSFER }.take(3) + all.filter { it.type == EntryType.INCOME }.take(2) + all.filter { it.type == EntryType.EXPENSE }.take(5) + all.filter { it.type == EntryType.ADJUSTMENT }.take(1) + all.filter { !it.affectsBalance }.take(1)
                        some.forEach { EntryRow(it, showDate = true) }
                    }
                }
            }
        }
        shoot("rows")
    }

    @Test
    fun pickers() {
        var which by mutableStateOf("account")
        rule.setContent {
            WithBook {
                when (which) {
                    "account" -> AccountPicker(LocalBook.current.accounts[1].id, {}, {}, onNew = {})
                    "category" -> CategoryPicker(CategoryKind.EXPENSE, LocalBook.current.categories(CategoryKind.EXPENSE)[2].id, {}, {}, onNew = {})
                    "currency" -> CurrencyPicker("USD", {}, {}, none = "The main currency")
                    "month" -> MonthPicker("2026-10", {}, {})
                }
            }
        }
        for (one in listOf("account", "category", "currency", "month")) {
            which = one
            shoot("pick-$one")
        }
    }

    /** A rule until 2099 from a backup, or a phone whose date is years behind after its battery ran out. */
    @Test
    fun aDateFarFromTodayCanBeChangedInTheCalendar() {
        var date by mutableStateOf("2099-12-31")
        var picked = ""
        rule.setContent { HisabTheme(false) { key(date) { DatePick(date, onPick = { picked = it }, onDismiss = {}) } } }
        for (far in listOf("2099-12-31", "1969-02-28")) {
            date = far
            rule.onNodeWithText("Choose").performClick()
            rule.waitForIdle()
            assertEquals(far, picked)
        }
    }

    @Test
    fun aSheetWithSomethingTypedAsksBeforeItCloses() {
        var closed = 0
        var typed = ""
        rule.setContent {
            HisabTheme(false) {
                var open by rememberSaveable { mutableStateOf(true) }
                var amount by rememberSaveable { mutableStateOf("") }
                var words by rememberSaveable { mutableStateOf("") }
                typed = amount
                Text("Page behind")
                if (open) {
                    HSheet(
                        "New transaction",
                        onClose = { open = false; closed++ },
                        unsaved = amount.isNotEmpty() || words.isNotEmpty(),
                        footer = { close -> HButton("Add expense", close, Modifier.weight(1f)) },
                    ) {
                        AmountHero(amount, { amount = it }, "BDT")
                        Gap()
                        TextInput(words, { words = it }, label = "Description", optional = true, placeholder = "What was it?")
                        Gap()
                        AmountInput("-1234567.5", {}, label = "Balance", currency = "BDT", signed = true, hint = "What the account holds")
                        Gap()
                        ToggleRow("Don't change the balance", false, {}, subtitle = "Only for reports")
                    }
                }
            }
        }
        shoot("sheet-empty")
        rule.onNodeWithContentDescription("Amount, ৳").performTextInput("1234567")
        rule.waitForIdle()
        assertEquals("1234567", typed)
        shoot("sheet-typed")
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Discard what you typed?").assertIsDisplayed()
        shoot("sheet-asks")
        assertEquals(0, closed)
        rule.onNodeWithText("Keep editing").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Description").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Discard").performClick()
        rule.waitForIdle()
        assertEquals(1, closed)
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("Description")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aCommaIsWhatItIsInThePhonesLanguage() {
        var typed by mutableStateOf("")
        rule.activity.setContent { HisabTheme { AmountHero(typed, { typed = it }, "BDT") } }
        fun typing(keys: String): String {
            rule.runOnIdle { typed = "" }
            keys.forEach { rule.onNodeWithContentDescription("Amount, ৳").performTextInput(it.toString()) }
            return rule.runOnIdle { typed }
        }
        val usual = Locale.getDefault()
        try {
            // Number pads have a comma beside the 0: "1,500" is fifteen hundred here, as on the website.
            for (language in listOf("en-US", "en-BD", "bn-BD")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                assertEquals(language, "1500", typing("1,500"))
                assertEquals(language, "125000.75", typing("1,25,000.75"))
            }
            // Where amounts are written 12,50 the keyboard may have nothing else for it.
            Locale.setDefault(Locale.GERMANY)
            assertEquals("12.50", typing("12,50"))
            assertEquals("12.50", typing("12.50"))
        } finally {
            Locale.setDefault(usual)
        }
    }
}
