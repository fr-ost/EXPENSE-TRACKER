package io.github.fr_ost.hisab

import android.app.Application
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.data.Preferences
import io.github.fr_ost.hisab.data.Repository
import io.github.fr_ost.hisab.phone.Alerts
import io.github.fr_ost.hisab.phone.CrashLog
import io.github.fr_ost.hisab.phone.HomeWidget
import io.github.fr_ost.hisab.phone.Notifier
import io.github.fr_ost.hisab.phone.Reminder
import io.github.fr_ost.hisab.phone.SmsReading
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class HisabApplication : Application() {
    /** Work that outlives a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val preferences: Preferences by lazy { Preferences(this) }
    val repository: Repository by lazy { Repository(this, preferences) }
    val backups: Backups by lazy { Backups(this, repository) }
    val lock: AppLock by lazy { AppLock(this) }

    /** What the app was asked to open from outside ("sms", "new", "entry:<id>", see OpenActivity), until the screens take it. */
    val opens = MutableStateFlow<String?>(null)

    /** Text shared with Hisab from another app, until Import SMS takes it. */
    val sharedText = MutableStateFlow<String?>(null)

    /**
     * Work in progress that is too large for a screen's saved state (pasted
     * messages, a backup file being looked at): kept as long as Hisab runs,
     * through a rotation or the lock, by the name of the screen it is for.
     */
    val desk = ConcurrentHashMap<String, Any>()

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        // The backup, the widget and budget alerts follow every change.
        repository.onChange = { backups.changed() }
        scope.launch {
            repository.book.filterNotNull().collectLatest { book ->
                HomeWidget.update(this@HisabApplication, book)
                Alerts.check(this@HisabApplication, book)
            }
        }
        // Messages dealt with in Hisab leave its notification too.
        scope.launch { repository.waiting.drop(1).collect { Notifier(this@HisabApplication).stillWaiting(it.size) } }
    }

    /** The app came to the front: a new day perhaps, and messages that came while Hisab couldn't run. */
    fun cameToFront() {
        scope.launch {
            repository.loaded()
            repository.newDay()
            Reminder.schedule(this@HisabApplication)
            Notifier(this@HisabApplication).seen()
            SmsReading.catchUp(this@HisabApplication)
            backups.saveSoon()
            Files.clean(this@HisabApplication)
        }
    }

    /** Everything recorded or remembered on this phone, gone: Hisab starts as if just installed. */
    fun startOver() {
        desk.clear()
        lock.turnOff()
        backups.forget()
        backups.deleteCopies()
        preferences.clear()
        Reminder.schedule(this)
        Files.clean(this, all = true)
        CrashLog.clear(this)
        repository.wipe()
    }
}
