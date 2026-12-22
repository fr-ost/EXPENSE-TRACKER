package io.github.fr_ost.hisab.phone

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.BalanceTotals
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Rate
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Store
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Hisab on the home screen: right, up to date, and giving nothing away. */
class HomeWidgetTest : PhoneTest() {
    private val language = Locale.getDefault()
    private val widgets get() = shadowOf(AppWidgetManager.getInstance(app))
    private var id = 0

    @After
    fun languageAsItWas() = Locale.setDefault(language)

    private val alarms get() = alarms(HomeWidget::class.java)

    /** Never read while it is being painted: one line would be new and the next one still from before. */
    private fun text(view: Int): String = synchronized(HomeWidget) { widgets.getViewFor(id).findViewById<TextView>(view).text.toString() }
    private val total get() = text(R.id.widget_total)
    private val month get() = text(R.id.widget_month)
    private val name get() = Words.month(Dates.monthOf(Dates.today())).substringBefore(' ')

    /** Entries of this month only, whatever today is. */
    private fun ledger(): LedgerData = small().copy(transactions = listOf(entry("Shoes", 1_250_00L), entry("Rice", 250_00L, account = "bkash")))

    private fun place() {
        id = widgets.createWidget(HomeWidget::class.java, R.layout.widget)
        // Its lines are filled one after the other, on another thread: the month is the last.
        until("the widget") { total.isNotEmpty() && month.isNotEmpty() }
    }

    @Test
    fun itShowsWhatThereIsAndWhatWasSpentThisMonth() {
        // Hisab isn't running yet when the phone asks for it.
        Store(app).use { it.replaceAll(ledger().records()) }
        place()
        assertEquals("৳4,500", total)
        assertEquals("৳1,500 spent in $name", month)
        assertEquals(View.VISIBLE, widgets.getViewFor(id).findViewById<View>(R.id.widget_label).visibility)
        app.repository.commit(listOf(entry("Tea", 50_00L)))
        until("the change") { total == "৳4,450" && month == "৳1,550 spent in $name" }
    }

    private fun pixels(dp: Int) = (dp * app.resources.displayMetrics.density).toInt()

    /** The home screen gives the widget in it this much room. */
    private fun size(home: View, width: Int, height: Int) {
        home.measure(View.MeasureSpec.makeMeasureSpec(pixels(width + 16), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(pixels(height + 16), View.MeasureSpec.EXACTLY))
        home.layout(0, 0, home.measuredWidth, home.measuredHeight)
    }

    /** The widget as a home screen of this phone draws it, so many dp wide and high; its picture goes where `HISAB_SHOTS` says. */
    private fun drawn(name: String, width: Int, height: Int): View {
        place()
        val view = widgets.getViewFor(id)
        (view.parent as? ViewGroup)?.removeView(view)
        val home = FrameLayout(app).apply {
            setBackgroundColor(Color.rgb(107, 127, 160))
            setPadding(pixels(8), pixels(8), pixels(8), pixels(8))
            addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        size(home, width, height)
        System.getenv("HISAB_SHOTS")?.let { folder ->
            val picture = Bitmap.createBitmap(home.width, home.height, Bitmap.Config.ARGB_8888)
            home.draw(Canvas(picture))
            File(folder).mkdirs()
            File(folder, "widget-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return view
    }

    /** One row of a home screen is as low as 64 dp on some phones, and the phone's letters may be larger. */
    @Test
    fun allOfItShowsInOneRow() {
        begin(ledger())
        for (letters in listOf(1f, 1.3f)) for (height in listOf(64, 72, 84, 100)) {
            RuntimeEnvironment.setFontScale(letters)
            val view = drawn("$height-$letters", 328, height)
            for (part in listOf(R.id.widget_label, R.id.widget_total, R.id.widget_month)) {
                val line = view.findViewById<TextView>(part)
                val said = "${line.text} in $height dp with letters at $letters"
                assertTrue("$said: ${line.height} of ${line.layout.height}", line.height >= line.layout.height)
                assertEquals(said, 0, line.layout.getEllipsisCount(0))
            }
        }
        RuntimeEnvironment.setFontScale(1f)
        RuntimeEnvironment.setQualifiers("+night")
        drawn("dark", 328, 84)
        app.preferences.hideAmounts.value = true
        until("the dots") { app.repository.bookNow().hidden && total == "৳••••" }
        drawn("hidden", 328, 84)
    }

    /** The total is what the widget is for: with large letters it isn't what gives way first. */
    @Test
    fun inHugeLettersTheTotalIsStillTheLargest() {
        begin(ledger())
        for (letters in listOf(1.3f, 2f)) for (height in listOf(64, 72, 84, 100)) {
            RuntimeEnvironment.setFontScale(letters)
            val view = drawn("huge-$height-$letters", 328, height)
            val total = view.findViewById<TextView>(R.id.widget_total)
            val spent = view.findViewById<TextView>(R.id.widget_month)
            val said = "in $height dp with letters at $letters"
            assertTrue("$said: ${total.height} of ${total.layout.height}", total.height > 0 && total.height >= total.layout.height)
            assertTrue("$said: ${total.textSize} beside ${spent.textSize}", total.textSize >= spent.textSize)
        }
    }

    /** The home screen keeps the widget's views when the person makes it wider: a total made smaller, to fit, must not stay so. */
    @Test
    fun aTotalGrowsWithItsWidget() {
        begin(ledger().let { ledger -> ledger.copy(accounts = ledger.accounts.map { it.copy(openingBalance = 1_23_45_67_890_25L) }) })
        val placedWide = drawn("wide", 328, 84).findViewById<TextView>(R.id.widget_total).textSize
        val view = drawn("narrow", 180, 84)
        val total = view.findViewById<TextView>(R.id.widget_total)
        assertTrue("${total.textSize} on 180 dp, $placedWide on 328", total.textSize < placedWide)
        size(view.parent as View, 328, 84)
        assertEquals(placedWide, total.textSize)
    }

    @Test
    fun aLargeTotalIsSmallerNotCut() {
        begin(ledger().let { ledger -> ledger.copy(accounts = ledger.accounts.map { it.copy(openingBalance = 1_23_45_67_890_25L) }) })
        for (width in listOf(180, 328)) {
            val line = drawn("large-$width", width, 84).findViewById<TextView>(R.id.widget_total)
            assertEquals("৳2,46,91,34,280.50", line.text.toString())
            assertEquals("All of it, $width dp wide", line.text.length to 0, line.layout.getLineEnd(0) to line.layout.getEllipsisCount(0))
        }
    }

    /** Hisab's words and amounts run from left to right also where a home screen doesn't, and the list of widgets shows it as it will be. */
    @Test
    fun aHomeScreenInArabicDoesntTurnItAround() {
        val home = object : ContextWrapper(app) {
            override fun getApplicationInfo() = ApplicationInfo(super.getApplicationInfo()).apply { flags = flags or ApplicationInfo.FLAG_SUPPORTS_RTL }
        }
        val screen = FrameLayout(home).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        for (layout in listOf(R.layout.widget, R.layout.widget_preview)) screen.addView(LayoutInflater.from(app).cloneInContext(home).inflate(layout, screen, false))
        screen.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        assertEquals(View.LAYOUT_DIRECTION_RTL, screen.layoutDirection)
        for (index in 0..1) assertEquals("Layout $index", View.LAYOUT_DIRECTION_LTR, screen.getChildAt(index).layoutDirection)
    }

    /** The phone asks for the widget just as something is recorded: what was before must not be painted over it. */
    @Test
    fun aChangeWhileItIsWorkedOutIsNotLost() {
        begin(ledger())
        place()
        for (round in 1..30) {
            val done = deliver(HomeWidget(), Intent(app, HomeWidget::class.java))
            app.repository.commit(listOf(entry("Tea $round", 10_00L)))
            until("both") { done.isDone && app.repository.book.value?.all === app.repository.data.value }
            until("the change in round $round", 5) { total == app.repository.bookNow().run { money(BalanceTotals.of(summaries, fx).total) } }
        }
        Thread.sleep(200)
        assertEquals("৳4,200", total)
    }

    @Test
    fun aTapOpensHisabAndThePlusANewTransaction() {
        begin(ledger())
        place()
        val view = widgets.getViewFor(id)
        view.findViewById<View>(R.id.widget).performClick()
        assertEquals("overview", shadowOf(app).nextStartedActivity.getStringExtra("open"))
        view.findViewById<View>(R.id.widget_add).performClick()
        assertEquals("new", shadowOf(app).nextStartedActivity.getStringExtra("open"))
        assertEquals("New transaction", view.findViewById<View>(R.id.widget_add).contentDescription)
    }

    @Test
    fun withALockOrHiddenAmountsItShowsNone() {
        Store(app).use { it.replaceAll(ledger().records()) }
        app.preferences.hideAmounts.value = true
        place()
        // From the first moment on, also when it is the widget that starts Hisab.
        assertEquals("৳••••", total)
        assertEquals("৳•••• spent in $name", month)
        assertEquals("Hidden", widgets.getViewFor(id).findViewById<View>(R.id.widget_total).contentDescription)
        app.preferences.hideAmounts.value = false
        until("the amounts") { total == "৳4,500" }
        assertNull(widgets.getViewFor(id).findViewById<View>(R.id.widget_total).contentDescription)
        app.lock.setPin("2468")
        until("the lock to hide them") { total == "৳••••" }
        app.lock.turnOff()
        until("the amounts again") { total == "৳4,500" }
    }

    @Test
    fun withoutAccountsItSaysWhatToDo() {
        begin(LedgerData(small().settings, categories = small().categories))
        place()
        assertEquals("Hisab", total)
        assertEquals("Add your first account", month)
        assertEquals("No balance is shown, so none is named", View.GONE, widgets.getViewFor(id).findViewById<View>(R.id.widget_label).visibility)
    }

    @Test
    fun otherCurrenciesCountAtTheirRateAsInTheApp() {
        val opened = Dates.addDays(Dates.today(), -10)
        val more = ledger().let {
            it.copy(
                accounts = it.accounts + Account("usd", "Dollars", AccountType.CASH, "USD", 100_00L, opened, createdAt = 1) + Account("eur", "Euros", AccountType.CASH, "EUR", 500_00L, opened, createdAt = 2),
                rates = listOf(Rate(Rate.idOf("BDT", "USD"), "BDT", "USD", "120")),
            )
        }
        begin(more)
        place()
        assertEquals("The euros have no rate: they are left out, as on the overview", "৳16,500", total)
    }

    @Test
    fun onAPhoneSetToBanglaTheDigitsAreTheSame() {
        Locale.setDefault(Locale.forLanguageTag("bn-BD"))
        begin(ledger())
        place()
        assertEquals("৳4,500", total)
        assertEquals("৳1,500 spent in $name", month)
    }

    @Test
    fun itFollowsMidnightWithoutWakingThePhone() {
        begin(ledger())
        place()
        // The one alarm there is, for the end of the day it is here.
        fun followsMidnight() = until("the alarm for midnight") {
            alarms.map { Instant.ofEpochMilli(it.triggerAtMs).atZone(ZoneId.systemDefault()).toLocalDateTime() } == listOf(LocalDate.now().plusDays(1).atTime(LocalTime.MIDNIGHT))
        }
        followsMidnight()
        assertEquals("Shown when the phone is next used", AlarmManager.RTC, alarms.single().getType())
        // The day after (taken to another time zone, as far as this test can tell): what came due then is in it.
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT+12"))
        val done = deliver(HomeWidget(), Intent(app, HomeWidget::class.java))
        until("the widget to finish") { done.isDone }
        followsMidnight()
        until("no alarm, with no widget left") {
            HomeWidget().onDisabled(app)
            alarms.isEmpty()
        }
    }

    @Test
    fun withoutAWidgetNothingIsDoneForIt() {
        begin(ledger())
        val done = deliver(HomeWidget(), Intent(app, HomeWidget::class.java))
        assertTrue(done.isDone)
        app.repository.commit(listOf(entry("Tea")))
        until("the book") { app.repository.book.value?.all === app.repository.data.value }
        assertFalse(alarms.isNotEmpty())
    }
}
