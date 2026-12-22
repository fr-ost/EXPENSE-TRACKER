package io.github.fr_ost.hisab.phone

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.ui.openAppSettings

/**
 * Many phone makers stop apps that aren't open and don't let them start again
 * when an SMS arrives, until the person allows it in a setting of the maker's
 * own. Android can't say whether that is so here. Hisab notices by an SMS
 * that came while the phone was on and that it only found in the inbox later
 * (`SmsReading.catchUp`); this knows where each maker keeps the setting.
 */
class PhoneMaker private constructor(val name: String, val steps: List<String>, private val pages: List<ComponentName> = emptyList()) {
    /** The maker's own page, or, where that isn't found, Hisab's page in Android's settings. */
    fun open(context: Context) {
        for (page in pages) {
            val intent = Intent().setComponent(page)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                (context.applicationContext as HisabApplication).lock.expectReturn()
                return
            } catch (_: ActivityNotFoundException) {
                // Another version of the maker's Android: its page has another name.
            } catch (_: SecurityException) {
                // There, but not for other apps to open.
            }
        }
        openAppSettings(context)
    }

    companion object {
        /** This phone's maker, if its phones are known to stop apps. */
        val here: PhoneMaker? by lazy { of(Build.MANUFACTURER, Build.BRAND) }

        fun of(manufacturer: String, brand: String): PhoneMaker? {
            val names = listOf(brand, manufacturer).map { it.trim().lowercase() }
            return names.firstNotNullOfOrNull { name -> makers.firstOrNull { (known, _) -> known.any { name.startsWith(it) } }?.second }
        }

        private fun page(app: String, screen: String) = ComponentName(app, screen)

        private val color = listOf(
            page("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            page("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            page("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
        )

        private fun colorSteps() = listOf(
            "Open Hisab's page in the phone's settings and tap “Battery usage”.",
            "Turn on “Allow auto launch” and “Allow background activity”.",
        )

        private val makers: List<Pair<List<String>, PhoneMaker>> = listOf(
            listOf("xiaomi", "redmi", "poco", "blackshark") to PhoneMaker(
                "Xiaomi",
                listOf("Find “Autostart” and turn it on for Hisab.", "On Hisab's page in the phone's settings, set “Battery saver” to “No restrictions”."),
                listOf(page("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            ),
            listOf("oppo") to PhoneMaker("Oppo", colorSteps(), color),
            listOf("realme") to PhoneMaker("Realme", colorSteps(), color),
            listOf("oneplus") to PhoneMaker(
                "OnePlus",
                colorSteps(),
                listOf(page("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity")) + color,
            ),
            listOf("vivo", "iqoo") to PhoneMaker(
                "Vivo",
                listOf("Find “Autostart” and turn it on for Hisab.", "In Settings → Battery → “Background power consumption management”, choose “Don't restrict” for Hisab."),
                listOf(
                    page("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                    page("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                    page("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
                ),
            ),
            listOf("samsung") to PhoneMaker(
                "Samsung",
                listOf("In Settings → Battery, tap “Background usage limits”.", "Tap “Never auto sleeping apps” (or “Never sleeping apps”), then +, and add Hisab."),
                listOf(
                    page("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                    page("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
                ),
            ),
            listOf("huawei") to PhoneMaker(
                "Huawei",
                listOf("Find “App launch”, and Hisab in it.", "Turn off “Manage automatically”, and leave all three switches on."),
                listOf(
                    page("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                    page("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
                ),
            ),
            listOf("honor") to PhoneMaker(
                "Honor",
                listOf("Find “App launch”, and Hisab in it.", "Turn off “Manage automatically”, and leave all three switches on."),
                listOf(
                    page("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                    page("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ),
            ),
            listOf("tecno") to PhoneMaker("Tecno", transsionSteps(), transsion()),
            listOf("infinix") to PhoneMaker("Infinix", transsionSteps(), transsion()),
            listOf("itel") to PhoneMaker("itel", transsionSteps(), transsion()),
            listOf("asus") to PhoneMaker(
                "Asus",
                listOf("In Mobile Manager, tap “Auto-start manager”.", "Allow Hisab."),
                listOf(page("com.asus.mobilemanager", "com.asus.mobilemanager.powersaver.PowerSaverSettings"), page("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity")),
            ),
        )

        private fun transsionSteps() = listOf("In Phone Master, open the toolbox and tap “Auto-start management”.", "Turn it on for Hisab.")

        private fun transsion() = listOf(page("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity"))

        /** For a phone of another maker that kept Hisab from running all the same. */
        val other = PhoneMaker("Android", listOf("Open Hisab's page in the phone's settings and tap “Battery” (or “App battery usage”).", "Choose “Unrestricted”."))
    }
}
