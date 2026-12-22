package io.github.fr_ost.hisab.phone

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.net.Uri
import io.github.fr_ost.hisab.MainActivity
import io.github.fr_ost.hisab.OpenActivity
import io.github.fr_ost.hisab.SmsReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** What Hisab may do and who may start its parts, with what its libraries add: Google Play and the privacy policy say the same. */
class ManifestTest : PhoneTest() {
    private val everything = app.packageManager.getPackageInfo(
        app.packageName,
        PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS,
    )

    @Test
    fun itAsksForNothingButWhatItUses() {
        // What only the tests bring along.
        val asked = everything.requestedPermissions!!.toSet() - "android.permission.REORDER_TASKS"
        assertEquals(
            setOf(
                Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECEIVE_BOOT_COMPLETED,
                // The phone's own lock (androidx.biometric), and a permission nobody else gets (androidx.core).
                "android.permission.USE_BIOMETRIC", "android.permission.USE_FINGERPRINT", "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ),
            asked,
        )
        assertFalse(Manifest.permission.INTERNET in asked)
    }

    /** Only what has to be reached from outside is; Android alone reaches the SMS receiver and the tile. */
    @Test
    fun nobodyElseReachesItsInside() {
        val parts: List<ComponentInfo> = listOfNotNull(everything.activities, everything.receivers, everything.services, everything.providers).flatMap { it.asIterable() }.filter { it.name.startsWith("io.github.fr_ost.hisab") }
        assertEquals(setOf(MainActivity::class.java.name, OpenActivity::class.java.name, SmsReceiver::class.java.name, QuickTile::class.java.name), parts.filter { it.exported }.map { it.name }.toSet())
        assertEquals("android.permission.BROADCAST_SMS", everything.receivers!!.single { it.name == SmsReceiver::class.java.name }.permission)
        for (service in everything.services!!.filter { it.name.startsWith("io.github.fr_ost.hisab") }) {
            assertEquals(service.name, if (service.name == QuickTile::class.java.name) "android.permission.BIND_QUICK_SETTINGS_TILE" else "android.permission.BIND_JOB_SERVICE", service.permission)
            assertEquals("No service that runs in front, with a notification of its own", 0, service.foregroundServiceType)
        }
        assertEquals(listOf(false), everything.providers!!.filter { it.name == "androidx.core.content.FileProvider" }.map { it.exported })
    }

    /** A ledger never leaves the phone by itself, not into Android's own backup or another phone's set-up either. */
    @Test
    fun androidKeepsNoCopyOfIt() {
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
    }

    @Test
    fun androidFindsItForWhatItOffers() {
        fun found(intent: Intent) = app.packageManager.queryIntentActivities(intent.setPackage(app.packageName), 0).map { it.activityInfo.name }.filter { it.startsWith("io.github.fr_ost.hisab") }
        assertEquals(listOf(MainActivity::class.java.name), found(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)))
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT)) {
            assertEquals(listOf(OpenActivity::class.java.name), found(Intent(action).addCategory(Intent.CATEGORY_DEFAULT).setType("text/plain")))
            assertEquals("Text only", emptyList<String>(), found(Intent(action).addCategory(Intent.CATEGORY_DEFAULT).setType("image/png")))
        }
        assertEquals("No links of its own", emptyList<String>(), found(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/"))))
        val heard = listOf("android.provider.Telephony.SMS_RECEIVED" to SmsReceiver::class.java, Intent.ACTION_BOOT_COMPLETED to ReminderReceiver::class.java, Intent.ACTION_TIME_CHANGED to ReminderReceiver::class.java, Intent.ACTION_TIMEZONE_CHANGED to ReminderReceiver::class.java)
        for ((action, receiver) in heard) assertEquals(listOf(receiver.name), app.packageManager.queryBroadcastReceivers(Intent(action).setPackage(app.packageName), 0).map { it.activityInfo.name })
    }
}
