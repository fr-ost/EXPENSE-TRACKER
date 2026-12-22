package io.github.fr_ost.hisab

import android.app.PendingIntent
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.fr_ost.hisab.ui.HisabRoot
import io.github.fr_ost.hisab.ui.kit.leaveFieldsAlone
import io.github.fr_ost.hisab.ui.theme.HisabTheme
import io.github.fr_ost.hisab.ui.theme.ThemeChoice
import io.github.fr_ost.hisab.ui.theme.isDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The one window of the app (a FragmentActivity: the phone's screen-lock prompt needs one). */
class MainActivity : FragmentActivity() {
    private val app get() = application as HisabApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dress(
            when (app.preferences.theme.value) {
                ThemeChoice.SYSTEM -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            },
        )
        if (savedInstanceState != null) {
            bringBack(savedInstanceState)
        } else if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            // Opened from the recent apps, the intent is an old one: what it asked for was shown long ago.
            take(intent)
        }
        setContent {
            val theme by app.preferences.theme.flow.collectAsStateWithLifecycle()
            val dark = isDark(theme)
            LaunchedEffect(theme) { tellPhone(theme) }
            LaunchedEffect(dark) { dress(dark) }
            HisabTheme(dark) { HisabRoot(app) }
        }
        window.leaveFieldsAlone()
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

    /** The window behind the pages, which shows before the first of them, and the phone's own bars. */
    private fun dress(dark: Boolean) {
        window.setBackgroundDrawable(getColor(if (dark) R.color.ink else R.color.canvas).toDrawable())
        val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    /** The picture while Hisab starts is drawn by the phone: from Android 12 it can know the theme chosen here. */
    private fun tellPhone(theme: ThemeChoice) {
        if (Build.VERSION.SDK_INT < 31) return
        getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
            when (theme) {
                ThemeChoice.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeChoice.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeChoice.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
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

    override fun onPause() {
        super.onPause()
        app.lock.leaving()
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

    // ---- What it was asked to open ---------------------------------------------------

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        // Other apps can start this window too, with anything in the intent.
        runCatching { intent.getStringExtra(OPEN) }.getOrNull()?.let { app.opens.value = it.take(MAX_OPEN) }
    }

    /** Behind the lock what was asked for waits, also when Android closes Hisab meanwhile. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(OPEN, app.opens.value)
        outState.putString(SHARED, app.sharedText.value?.takeIf { it.length <= MAX_KEPT })
    }

    private fun bringBack(state: Bundle) {
        app.opens.compareAndSet(null, state.getString(OPEN))
        app.sharedText.compareAndSet(null, state.getString(SHARED))
    }

    companion object {
        /** Where to go: "sms", "new", "overview", "activity", "accounts", "budgets", "reports", "backup" or "entry:<id>". */
        private const val OPEN = "open"
        private const val SHARED = "shared"
        private const val MAX_OPEN = 200
        /** The longest text Android can be given to keep: all of a window's state must stay under a megabyte. */
        private const val MAX_KEPT = 50_000

        /** Hisab, where it was left, or at the place asked for. */
        fun intent(context: Context, open: String?): Intent = Intent(context, MainActivity::class.java)
            .putExtra(OPEN, open)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun pending(context: Context, open: String): PendingIntent =
            PendingIntent.getActivity(context, open.hashCode(), intent(context, open), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
