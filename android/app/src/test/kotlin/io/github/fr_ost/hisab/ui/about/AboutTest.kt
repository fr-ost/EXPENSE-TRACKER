package io.github.fr_ost.hisab.ui.about

import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.test.performScrollTo
import androidx.core.net.toUri
import io.github.fr_ost.hisab.phone.CrashLog
import io.github.fr_ost.hisab.ui.ScreenTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The policy, the licences, and what Hisab says after it stopped unexpectedly. */
class AboutTest : ScreenTest() {
    private fun open(row: String) {
        start()
        tap("More")
        reach(row, exact = true)
        press(row)
    }

    private fun press(text: String) {
        runCatching { find(text).performScrollTo() }
        tap(text)
    }

    /** What was handed to Android since the last look, for an action. */
    private fun handedOver(action: String): Intent? = generateSequence { shadowOf(app).nextStartedActivity }.firstOrNull { it.action == action }

    // ---- The policy ----------------------------------------------------------------

    @Test
    fun thePolicyIsInTheAppAndOnTheWeb() {
        open("Privacy")
        assertTrue(shows("Privacy policy", exact = true))
        Policy.SECTIONS.forEach { assertTrue(it.title, shows(it.title, exact = true)) }
        assertTrue(shows("Last updated: ${Policy.UPDATED}."))
        // Marks of the document don't show.
        assertFalse(shows("**"))
        shoot("privacy")
        press("Open the policy on the web")
        assertEquals(Policy.ADDRESS.toUri(), handedOver(Intent.ACTION_VIEW)?.data)
    }

    @Test
    fun withoutABrowserTheAddressIsSaid() {
        shadowOf(app).checkActivities(true)
        open("Privacy")
        press("Open the policy on the web")
        rule.waitUntil(5_000) { shows("This phone has no app that opens web pages.") }
        assertTrue(shows(Policy.ADDRESS))
        shoot("privacy-no-browser")
    }

    /** A permission more, and the policy, the disclosure and Google's forms have to say so. */
    @Test
    fun androidIsAskedForWhatThePolicyNames() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().filter { it.startsWith("android.permission.") }
        assertEquals(
            setOf("RECEIVE_SMS", "READ_SMS", "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "USE_BIOMETRIC", "USE_FINGERPRINT"),
            asked.map { it.removePrefix("android.permission.") }.toSet(),
        )
    }

    // ---- The licences ---------------------------------------------------------------

    @Test
    fun eachPartOpensItsLicence() {
        open("Licences")
        shoot("licences")
        for ((part, words) in listOf("Geist" to "SIL OPEN FONT LICENSE", "Lucide" to "Permission to use, copy, modify", "Kotlin" to "TERMS AND CONDITIONS")) {
            press(part)
            rule.waitUntil("The licence of $part", 5_000) { shows(words) }
            if (part == "Geist") shoot("licence-geist")
            press("Close")
        }
    }

    /** Lines are joined for a narrow screen; the words are the owners' own. */
    @Test
    fun noWordOfALicenceIsLost() {
        for (licence in Licence.entries) {
            val text = app.resources.openRawResource(licence.text).use { it.readBytes() }.decodeToString()
            fun words(text: String) = text.split(Regex("\\s+")).filter { word -> word.isNotEmpty() && !word.all { it == '-' } }
            assertEquals(licence.title, words(text), words(paragraphs(text).joinToString("\n") { it.text }))
        }
    }

    // ---- After a crash ------------------------------------------------------------------

    @Test
    fun aCrashIsToldOnceAndCanBePassedOn() {
        val report = CrashLog.describe(IllegalStateException("The amount 12,345 of Rahima"))
        // What an error says itself can hold what was typed.
        assertFalse("12,345" in report || "Rahima" in report)
        val kept = File(app.filesDir, "last-problem.txt").apply { writeText(report) }
        start()
        rule.waitUntil(5_000) { shows("Hisab stopped unexpectedly last time") }
        assertFalse(shows("IllegalStateException"))
        shoot("crash")
        press("Details")
        assertTrue(shows("IllegalStateException"))
        shoot("crash-details")

        press("Copy details")
        assertEquals(report, app.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString())
        press("Share details")
        @Suppress("DEPRECATION") val send = handedOver(Intent.ACTION_CHOOSER)!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(report, send.getStringExtra(Intent.EXTRA_TEXT))

        press("Close")
        rule.waitUntil(5_000) { !kept.exists() }
        recreate()
        assertFalse(shows("Hisab stopped unexpectedly last time"))
    }

    @Test
    fun withoutOneNothingIsSaid() {
        start()
        assertFalse(shows("Hisab stopped unexpectedly last time"))
    }
}
