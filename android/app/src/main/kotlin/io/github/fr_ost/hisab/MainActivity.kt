package io.github.fr_ost.hisab

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.fr_ost.hisab.ui.HisabRoot
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import io.github.fr_ost.hisab.ui.theme.isDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The one window of the app (a FragmentActivity: the phone's screen-lock prompt needs one). */
class MainActivity : FragmentActivity() {
    private val app get() = application as HisabApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) take(intent)
        setContent {
            val theme by app.preferences.theme.flow.collectAsStateWithLifecycle()
            val dark = isDark(theme)
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            HisabTheme(dark) { HisabRoot(app) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // With a lock on, the recent-apps screen shows no picture of Hisab.
                app.lock.methods.collect { keepOutOfRecents(it != AppLock.Method.NONE) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.cameToFront()
                // Left open past midnight, or taken to another time zone: the day follows.
                while (true) {
                    delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
                    app.repository.followDay()
                }
            }
        }
    }

    private fun keepOutOfRecents(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) {
            setRecentsScreenshotEnabled(!hide)
        } else if (hide) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onStart() {
        super.onStart()
        app.lock.cameBack()
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        app.lock.wentAway()
        app.backups.saveSoon()
    }

    // A file picker opened from Hisab: coming back from it doesn't lock.
    @Deprecated("Called by the activity-result APIs")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        app.lock.expectReturn()
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    @Deprecated("Called by the activity-result APIs")
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        app.lock.expectReturn()
        @Suppress("DEPRECATION")
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent?) {
        intent?.getStringExtra(SHARED)?.takeIf { it.isNotBlank() }?.let { app.sharedText.value = it }
        intent?.getStringExtra(OPEN)?.let { app.opens.value = it }
    }

    companion object {
        /** Where to go: "sms", "new", "activity", "accounts", "budgets", "reports", "backup" or "entry:<id>". */
        private const val OPEN = "open"
        private const val SHARED = "shared"

        fun intent(context: Context, open: String, shared: String? = null): Intent = Intent(context, MainActivity::class.java)
            .putExtra(OPEN, open)
            .putExtra(SHARED, shared)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun pending(context: Context, open: String): PendingIntent =
            PendingIntent.getActivity(context, open.hashCode(), intent(context, open), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
