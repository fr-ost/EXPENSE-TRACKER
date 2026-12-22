package io.github.fr_ost.hisab

import android.content.Context
import android.os.Build
import android.os.SystemClock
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

    private var awaySince = 0L
    private var returning = false

    /** Can the phone's own screen lock (or fingerprint, face) unlock Hisab? */
    fun deviceLockAvailable(): Boolean =
        BiometricManager.from(appContext).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    fun setPin(pin: String) {
        require(Pin.isValid(pin))
        prefs.edit {
            putString(METHOD, Method.PIN.name)
            putString(HASH, Pin.hash(pin))
            remove(FAILURES)
            remove(WAIT_UNTIL)
        }
        chosen.value = Method.PIN
    }

    fun useDeviceLock() {
        prefs.edit {
            putString(METHOD, Method.DEVICE.name)
            remove(HASH)
            remove(FAILURES)
            remove(WAIT_UNTIL)
        }
        chosen.value = Method.DEVICE
    }

    fun turnOff() {
        prefs.edit {
            remove(METHOD)
            remove(HASH)
            remove(FAILURES)
            remove(WAIT_UNTIL)
        }
        chosen.value = Method.NONE
        state.value = false
    }

    /** Is this the PIN? Wrong ones are counted, also when it is asked for to change the lock. */
    fun verify(pin: String): Pin.Check {
        val stored = prefs.getString(HASH, null) ?: return Pin.Check.Incorrect(Pin.TRIES)
        val (check, attempts) = Pin.check(pin, stored, Pin.Attempts(prefs.getInt(FAILURES, 0), prefs.getLong(WAIT_UNTIL, 0)), System.currentTimeMillis())
        prefs.edit {
            putInt(FAILURES, attempts.failures)
            putLong(WAIT_UNTIL, attempts.waitUntil)
        }
        return check
    }

    /** Until when wrong guesses keep the PIN from being tried (milliseconds), or 0. */
    val waitUntil: Long get() = prefs.getLong(WAIT_UNTIL, 0)

    fun unlock(pin: String): Pin.Check = verify(pin).also { if (it == Pin.Check.Correct) state.value = false }

    /** Ask the phone's screen lock; `done` says whether it was the owner, and why not when that is worth saying. */
    fun askDevice(activity: FragmentActivity, title: String, done: (Boolean, String?) -> Unit) {
        // Up to Android 10 the phone's PIN is asked on a page of its own: coming back from it isn't having been away.
        if (Build.VERSION.SDK_INT < 30) expectReturn()
        fun answer(ok: Boolean, message: String?) {
            if (awaySince == 0L) returning = false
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
        prefs.edit {
            remove(FAILURES)
            remove(WAIT_UNTIL)
        }
        state.value = false
    }

    fun lockNow() {
        if (method != Method.NONE) state.value = true
    }

    fun wentAway() {
        awaySince = SystemClock.elapsedRealtime()
    }

    /** Hisab opened another app for a moment (a file picker): coming back doesn't lock. */
    fun expectReturn() {
        returning = true
    }

    /** Back in Hisab: locked again when it was away long enough. */
    fun cameBack() {
        val away = if (awaySince == 0L) 0L else SystemClock.elapsedRealtime() - awaySince
        val wasReturning = returning
        returning = false
        awaySince = 0L
        if (method == Method.NONE || away == 0L || delay.value == NEVER) return
        if (wasReturning && away < MAX_ERRAND) return
        if (away >= delay.value * 60_000L) state.value = true
    }

    companion object {
        const val NEVER = -1
        private val PUT_AWAY = setOf(BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED)
        /** The longest a visit to a file picker can last without locking. */
        private const val MAX_ERRAND = 10 * 60_000L
        private const val METHOD = "method"
        private const val DELAY = "delay"
        private const val HASH = "hash"
        private const val FAILURES = "failures"
        private const val WAIT_UNTIL = "waitUntil"
    }
}
