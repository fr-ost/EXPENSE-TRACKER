package io.github.fr_ost.hisab

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Paint
import android.os.SystemClock
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fr_ost.hisab.phone.HomeWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What only a phone can answer. The ledger's own tests run beside these. */
class PhoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** The app's typeface has no taka sign: the phone's own fonts have to. */
    @Test
    fun hasATakaSign() = assertTrue(Paint().hasGlyph("৳"))

    /** Android draws a widget itself, from a few kinds of views only; anything else becomes "Problem loading widget". */
    @Test
    fun theWidgetLoads() {
        instrumentation.uiAutomation.executeShellCommand("appwidget grantbind --package ${context.packageName} --user 0").close()
        SystemClock.sleep(1500)
        val manager = AppWidgetManager.getInstance(context)
        val host = AppWidgetHost(context, 7)
        val id = host.allocateAppWidgetId()
        try {
            assertTrue("Android doesn't let the test add a widget.", manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, HomeWidget::class.java)))
            lateinit var view: AppWidgetHostView
            instrumentation.runOnMainSync {
                host.startListening()
                view = host.createView(context, id, manager.getAppWidgetInfo(id))
            }
            var said = ""
            val until = SystemClock.uptimeMillis() + 20_000
            while (said != "Add your first account" && SystemClock.uptimeMillis() < until) {
                SystemClock.sleep(300)
                instrumentation.runOnMainSync { said = view.findViewById<TextView>(R.id.widget_month)?.text?.toString().orEmpty() }
            }
            assertEquals("Add your first account", said)
        } finally {
            instrumentation.runOnMainSync { host.stopListening() }
            host.deleteHost()
        }
    }
}
