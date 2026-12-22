package io.github.fr_ost.hisab.phone

import android.app.PendingIntent
import android.content.Intent
import android.content.res.XmlResourceParser
import android.os.BadParcelableException
import android.os.Build
import android.text.SpannableString
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.OpenActivity
import io.github.fr_ost.hisab.R
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowTileService
import org.robolectric.util.ReflectionHelpers

/** What opens Hisab from outside: a text shared or selected in another app, the shortcuts on its icon, the tile among the quick settings. */
class DoorsTest : PhoneTest() {
    private val message = "You have received Tk 500.00 from 01700000000. TrxID AB12CD34EF"

    /** Where Hisab opens for an intent from another app. */
    private fun opened(intent: Intent): String? {
        val door = Robolectric.buildActivity(OpenActivity::class.java, intent).create().get()
        assertTrue("It shows nothing itself", door.isFinishing)
        return window(shadowOf(door).nextStartedActivity)
    }

    private fun window(intent: Intent): String? {
        assertEquals(MainActivity::class.java.name, intent.component!!.className)
        assertTrue("Hisab as it was left, not a second one", intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0 && intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        return intent.getStringExtra("open")
    }

    private fun share(text: CharSequence?, subject: String? = null) = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, subject)

    private fun taken(): String? = app.sharedText.value.also { app.sharedText.value = null }

    @Test
    fun aTextFromAnotherAppGoesToImportSms() {
        assertEquals("sms", opened(share("\n$message \n")))
        assertEquals(message, taken())
        opened(share(SpannableString(message)))
        assertEquals(message, taken())
        opened(share(message, subject = "Fwd: SMS from bKash"))
        assertEquals("A title beside the text isn't part of it", message, taken())
        opened(share("  ", subject = message))
        assertEquals("Some apps have only that", message, taken())
        assertEquals("sms", opened(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, message)))
        assertEquals(message, taken())
        opened(share("অর্থ গ্রহণ ৫০০ টাকা"))
        assertEquals("অর্থ গ্রহণ ৫০০ টাকা", taken())
    }

    @Test
    fun nothingAnotherAppSendsStopsHisab() {
        val empty = listOf(
            share(null), share(" \n "), Intent(Intent.ACTION_PROCESS_TEXT), Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, 500),
            // Something in the intent of a class that Hisab doesn't have: nothing in it can be read.
            object : Intent(ACTION_SEND) {
                override fun getCharSequenceExtra(name: String?): CharSequence? = throw BadParcelableException("ClassNotFoundException when unmarshalling")
            },
        )
        for (intent in empty) {
            assertEquals("sms", opened(intent))
            assertNull(taken())
        }
        opened(share("x".repeat(1_000_000)))
        assertEquals("Import SMS says itself that this is too much", 200_000, taken()!!.length)
        assertNull("Hisab just opens", opened(Intent("something.else")))
        assertNull(opened(Intent()))
    }

    @Test
    fun aTextWaitingForThePagesIsKeptUntilAnotherComes() {
        opened(share(message))
        opened(share(null))
        opened(Intent(OpenActivity.NEW))
        assertEquals(message, app.sharedText.value)
        opened(share("$message 2"))
        assertEquals("$message 2", app.sharedText.value)
    }

    @Test
    fun theShortcutsOnTheIconGoWhereTheySay() {
        val places = mutableMapOf<String, String?>()
        val android = "http://schemas.android.com/apk/res/android"
        app.resources.getXml(R.xml.shortcuts).use { xml ->
            var label = ""
            while (xml.next() != XmlResourceParser.END_DOCUMENT) {
                if (xml.eventType != XmlResourceParser.START_TAG) continue
                if (xml.name == "shortcut") label = app.getString(xml.getAttributeResourceValue(android, "shortcutShortLabel", 0))
                if (xml.name == "intent") {
                    assertEquals(app.packageName, xml.getAttributeValue(android, "targetPackage"))
                    assertEquals(OpenActivity::class.java.name, xml.getAttributeValue(android, "targetClass"))
                    places[label] = opened(Intent(xml.getAttributeValue(android, "action")))
                }
            }
        }
        assertEquals(mapOf<String, String?>("New transaction" to "new", "Import SMS" to "sms", "Reports" to "reports"), places)
        assertNull("A shortcut brings no text along", app.sharedText.value)
        // The app people install has a file of its own, because it goes by another name: nothing else in it may differ.
        fun file(kind: String) = File("src/$kind/res/xml/shortcuts.xml").readText().substringAfter("<shortcuts")
        assertEquals(file("main").replace("\"${app.packageName.removeSuffix(".debug")}\"", "\"${app.packageName}\""), file("debug"))
    }

    private fun tile(locked: Boolean): Pair<QuickTile, ShadowTileService> {
        val tile = Robolectric.setupService(QuickTile::class.java)
        val phone = Shadow.extract<ShadowTileService>(tile)
        phone.setLocked(locked)
        tile.onStartListening()
        return tile to phone
    }

    /** What Android was asked to start, which since version 14 has to be a pending intent. */
    private fun startsFrom(tile: QuickTile): MutableList<PendingIntent> {
        val started = mutableListOf<PendingIntent>()
        val service = Class.forName("android.service.quicksettings.IQSService")
        val phone = Proxy.newProxyInstance(service.classLoader, arrayOf(service)) { _, method, arguments ->
            if (method.name == "startActivity") started += arguments.filterIsInstance<PendingIntent>()
            null
        }
        ReflectionHelpers.setField(tile, "mService", phone)
        return started
    }

    @Test
    fun theTileOpensANewTransaction() {
        val (tile, phone) = tile(locked = false)
        val started = startsFrom(tile)
        tile.onClick()
        assertEquals("new", window(shadowOf(started.single()).savedIntent))
        assertTrue(started.single().isImmutable)
        // On a locked phone it asks for that lock first.
        phone.setLocked(true)
        tile.onClick()
        assertEquals(2, started.size)
        assertEquals("Unlocked on the way", false, ReflectionHelpers.callInstanceMethod(tile, "isLocked"))
    }

    @Test
    fun theTileBeforeAndroid14() {
        val version = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 33)
        try {
            val (tile, _) = tile(locked = true)
            tile.onClick()
            assertEquals("new", window(shadowOf(app).nextStartedActivity))
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", version)
        }
    }
}
