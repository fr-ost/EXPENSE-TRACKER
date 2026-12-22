package io.github.fr_ost.hisab

import android.app.Application
import android.app.job.JobScheduler
import android.util.Log
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.data.Preferences
import io.github.fr_ost.hisab.data.Repository
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.phone.Alerts
import io.github.fr_ost.hisab.phone.CrashLog
import io.github.fr_ost.hisab.phone.HomeWidget
import io.github.fr_ost.hisab.phone.Notifier
import io.github.fr_ost.hisab.phone.Reminder
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.lock.missesScreenLock
import io.github.fr_ost.hisab.ui.welcome.Welcoming
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HisabApplication : Application() {
    /** Work that outlives a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val preferences: Preferences by lazy { Preferences(this) }
    val store: Store by lazy { Store(this) }
    /** Reading it begins with the first use: most SMS that start Hisab are none of its business. */
    val repository: Repository by lazy { Repository(this, preferences, store).also(::follow) }
    val backups: Backups by lazy { Backups(this, repository) }
    val lock: AppLock by lazy { AppLock(this) }

    /** What the app was asked to open from outside ("sms", "new", "entry:<id>", see OpenActivity), until the screens take it. */
    val opens = MutableStateFlow<String?>(null)

    /** Text shared with Hisab from another app, until Import SMS takes it. */
    val sharedText = MutableStateFlow<String?>(null)

    /** Everything being erased, while that lasts: it goes on though the screen is made anew (the phone is turned). */
    val erasing = MutableStateFlow<Job?>(null)

    /**
     * Work in progress that is too large for a screen's saved state (pasted
     * messages, a backup file being looked at): kept as long as Hisab runs,
     * through a rotation or the lock, by the name of the screen it is for.
     */
    val desk = ConcurrentHashMap<String, Any>()

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        // With a look of its own: `lock` is only made when it is first needed, like the ledger.
        attempt("screen lock") { missesScreenLock(this, AppLock(this)) }
    }

    /** The backup, the widget, budget alerts and the notification about waiting messages follow every change. */
    private fun follow(repository: Repository) {
        repository.onChange = { backups.changed() }
        scope.launch {
            combine(repository.book.filterNotNull(), lock.methods) { book, _ -> book }.collectLatest { book ->
                attempt("widget") { HomeWidget.update(this@HisabApplication) }
                attempt("budget alerts") { Alerts.check(this@HisabApplication, book) }
            }
        }
        scope.launch {
            combine(lock.methods, preferences.hideAmounts.flow, preferences.notifyDetails.flow) { _, _, _ -> }.collect { attempt("notifications") { Notifier(this@HisabApplication).hush() } }
        }
        scope.launch { repository.waiting.drop(1).collect { attempt("notification") { Notifier(this@HisabApplication).stillWaiting(it.size) } } }
        scope.launch {
            // Version 2's 0 minutes were "right away"; in a backup 0 is "never", as on the website.
            val minutes = repository.loaded().settings.autoLockMinutes
            if (lock.adopt(minutes) && minutes == 0) repository.edit { listOf(Edits.updateSettings(it) { settings -> settings.copy(autoLockMinutes = 1) }) }
        }
    }

    /** One thing going wrong beside the ledger (a storage app, the phone's inbox) must not stop Hisab, nor the rest. */
    private inline fun attempt(what: String, action: () -> Unit) {
        runCatching(action).onFailure {
            if (it is CancellationException) throw it
            Log.e("Hisab", "Failed: $what", it)
        }
    }

    /** The app came to the front: a new day perhaps, and messages that came while Hisab couldn't run. */
    fun cameToFront() {
        scope.launch {
            if (!repository.ready()) return@launch
            repository.newDay()
            attempt("reminder") { Reminder.schedule(this@HisabApplication) }
            attempt("notifications") { Notifier(this@HisabApplication).seen() }
            attempt("messages") { SmsReading.catchUp(this@HisabApplication) }
            attempt("backup") { backups.saveSoon() }
            attempt("shared files") { Files.clean(this@HisabApplication) }
        }
    }

    /**
     * Everything recorded or remembered on this phone, gone: Hisab starts as if
     * just installed, or where `next` lets it begin. Throws when the phone's
     * storage refuses; then nothing has changed.
     */
    suspend fun startOver(next: () -> Unit = {}) = withContext(Dispatchers.IO) {
        // Messages still being read would fill it again.
        SmsReading.betweenReadings {
            repository.wipe {
                preferences.clear()
                desk.clear()
                // The screens show the first start as soon as the ledger is empty: by then it has to know where it begins.
                next()
            }
            // From here on everything finds an empty ledger, so nothing of the old one is written again, or laid on the desk.
            desk.keys.removeAll { it != Welcoming.DESK }
            backups.forget()
            backups.deleteCopies()
            lock.clear()
            opens.value = null
            sharedText.value = null
            SmsReading.told()
            SmsReading.toldRecent()
            Reminder.schedule(this@HisabApplication)
            getSystemService(JobScheduler::class.java)?.cancelAll()
            Notifier(this@HisabApplication).clear()
            Files.clean(this@HisabApplication, all = true)
            CrashLog.clear(this@HisabApplication)
        }
    }
}
