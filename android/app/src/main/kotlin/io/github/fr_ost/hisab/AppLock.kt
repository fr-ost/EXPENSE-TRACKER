package io.github.fr_ost.hisab

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import io.github.fr_ost.hisab.core.Pin
import io.github.fr_ost.hisab.data.Pref
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app lock, on this phone only (it is never in a backup): off, a PIN of
 * the person's own (core Pin: a slow hash, growing waits after wrong
 * guesses), or the phone's own screen lock — fingerprint, face or the
 * phone's PIN. With either, Hisab starts locked and locks again after being
 * away for the chosen minutes. A forgotten Hisab PIN gives way to the
 * phone's screen lock, which removes it.
 */
class AppLock(context: Context) {
    enum class Method { NONE, PIN, DEVICE }

    private val prefs = context.applicationContext.getSharedPreferences("hisab.lock", Context.MODE_PRIVATE)
    private val appContext = context.applicationContext

    private val chosen = MutableStateFlow(runCatching { Method.valueOf(prefs.getString(METHOD, null) ?: "NONE") }.getOrDefault(Method.NONE))
    val methods: StateFlow<Method> = chosen.asStateFlow()
    val method: Method get() = chosen.value

    /** Minutes away before it locks again: 0 right away, `NEVER` only when Hisab starts. */
    val delay = Pref(prefs.getInt(DELAY, 1)) { prefs.edit { putInt(DELAY, it) } }

    private val state = MutableStateFlow(method != Method.NONE)
    /** Whether the screens are hidden behind the lock right now. */
    val locked: StateFlow<Boolean> = state.asStateFlow()

    // Moments by the clock that runs since the phone was started: the date and time can be changed by hand.
    private var awaySince = 0L
    /** Hisab is about to open another app for a moment. */
    private var expectedAt = 0L
    /** The phone's screen lock is being asked for, on a page of its own. */
    private var asking = false
    /** It went away for one of these two. */
    private var errand = false

    /** Can the phone's own screen lock (or fingerprint, face) unlock Hisab? */
    fun deviceLockAvailable(): Boolean =
        BiometricManager.from(appContext).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    fun setPin(pin: String) {
        require(Pin.isValid(pin))
        val hash = Pin.hash(pin)
        choose(Method.PIN) { putString(HASH, hash) }
    }

    fun useDeviceLock() = choose(Method.DEVICE) { remove(HASH) }

    @Synchronized
    private fun choose(method: Method, more: SharedPreferences.Editor.() -> Unit) {
        prefs.edit {
            putString(METHOD, method.name)
            putInt(DELAY, delay.value)
            forgetTries()
            more()
        }
        chosen.value = method
    }

    @Synchronized
    fun turnOff() {
        prefs.edit {
            remove(METHOD)
            remove(HASH)
            forgetTries()
        }
        chosen.value = Method.NONE
        state.value = false
    }

    /** As if there had never been one. */
    fun clear() {
        turnOff()
        delay.value = 1
        prefs.edit { clear() }
    }

    /**
     * Version 2 kept the minutes in the ledger's settings: `minutes` there is
     * how long that lock waited, 0 meaning right away. True when a lock of
     * that version takes them over now.
     */
    fun adopt(minutes: Int): Boolean {
        if (method == Method.NONE || prefs.contains(DELAY)) return false
        delay.value = minutes
        return true
    }

    // ---- The PIN ---------------------------------------------------------------

    /** Is this the PIN? Wrong ones are counted, also when it is asked for to change the lock. */
    @Synchronized
    fun verify(pin: String): Pin.Check {
        val stored = prefs.getString(HASH, null) ?: return Pin.Check.Incorrect(Pin.TRIES)
        val left = waitLeft()
        val now = SystemClock.elapsedRealtime()
        val (check, attempts) = Pin.check(pin, stored, Pin.Attempts(prefs.getInt(FAILURES, 0), if (left > 0) now + left else 0), now)
        // A wait that is running goes on as it began.
        if (left > 0) return check
        // Written before the answer is shown: stopping Hisab doesn't give a try back.
        prefs.edit(commit = true) {
            forgetTries()
            if (attempts.failures > 0) putInt(FAILURES, attempts.failures)
            if (attempts.waitUntil > 0) {
                putLong(WAIT, attempts.waitUntil - now)
                putLong(WAIT_SINCE, now)
                putInt(WAIT_START, starts())
            }
        }
        return check
    }

    /**
     * How much of a wait after wrong PINs is left (milliseconds). It is
     * counted in time the phone was on, so setting the clock ahead doesn't
     * shorten it; how long a phone was off isn't known, so after a restart
     * the wait starts over.
     */
    private fun waitLeft(): Long {
        val wait = prefs.getLong(WAIT, 0)
        if (wait <= 0) return 0
        val now = SystemClock.elapsedRealtime()
        val since = prefs.getLong(WAIT_SINCE, 0)
        val sameStart = prefs.getInt(WAIT_START, -1) == starts() && now >= since
        return (wait - if (sameStart) now - since else now).coerceAtLeast(0)
    }

    /** How often this phone has been started. */
    private fun starts(): Int = Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, 0)

    private fun SharedPreferences.Editor.forgetTries() = listOf(FAILURES, WAIT, WAIT_SINCE, WAIT_START, OLD_WAIT).forEach(::remove)

    /** Until when wrong guesses keep the PIN from being tried (milliseconds since 1970, by the clock as it is now), or 0. */
    val waitUntil: Long get() = waitLeft().let { if (it > 0) System.currentTimeMillis() + it else 0 }

    fun unlock(pin: String): Pin.Check = verify(pin).also { if (it == Pin.Check.Correct) state.value = false }

    // ---- The phone's screen lock --------------------------------------------------

    /** Ask the phone's screen lock; `done` says whether it was the owner, and why not when that is worth saying. */
    fun askDevice(activity: FragmentActivity, title: String, done: (Boolean, String?) -> Unit) {
        // Up to Android 10 the phone's PIN is asked on a page of its own: being there isn't having been away.
        asking = Build.VERSION.SDK_INT < 30
        fun answer(ok: Boolean, message: String?) {
            asking = false
            // It can come before Hisab is back in front: what it unlocked must not lock again then.
            if (ok) awaySince = 0L
            done(ok, message)
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = answer(true, null)
            // Put away or cancelled by the person: nothing to say about it.
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = answer(false, errString.toString().takeUnless { errorCode in PUT_AWAY })
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
    }

    fun unlockedByDevice() {
        // The phone's owner: a forgotten Hisab PIN's waits end too.
        prefs.edit { forgetTries() }
        state.value = false
    }

    fun lockNow() {
        if (method != Method.NONE) state.value = true
    }

    // ---- Away and back ----------------------------------------------------------

    /** Hisab opened another app for a moment (a file picker): coming back doesn't lock. */
    fun expectReturn() {
        expectedAt = SystemClock.elapsedRealtime()
    }

    /** Something is in front of Hisab now, or about to be: what it was opened for counts only if that was just now. */
    fun leaving() {
        errand = asking || (expectedAt > 0 && SystemClock.elapsedRealtime() - expectedAt < JUST_NOW)
        expectedAt = 0L
    }

    fun wentAway() {
        awaySince = SystemClock.elapsedRealtime()
    }

    /** Back in Hisab: locked again when it was away long enough. */
    fun cameBack() {
        val away = if (awaySince == 0L) 0L else SystemClock.elapsedRealtime() - awaySince
        awaySince = 0L
        // Its page is gone, whether it answered or not (a question can get lost when the window is made anew).
        asking = false
        if (method == Method.NONE || away == 0L || delay.value == NEVER) return
        if (errand && away < MAX_ERRAND) return
        if (away >= delay.value * 60_000L) state.value = true
    }

    companion object {
        const val NEVER = -1
        private val PUT_AWAY = setOf(BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED)
        /** The longest a visit to a file picker can last without locking. */
        private const val MAX_ERRAND = 10 * 60_000L
        /** The longest another app takes to come up. */
        private const val JUST_NOW = 3_000L
        private const val METHOD = "method"
        private const val DELAY = "delay"
        private const val HASH = "hash"
        private const val FAILURES = "failures"
        private const val WAIT = "wait"
        private const val WAIT_SINCE = "waitSince"
        private const val WAIT_START = "waitStart"
        /** Version 2's, by the phone's clock. */
        private const val OLD_WAIT = "waitUntil"
    }
}
