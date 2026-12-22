package io.github.fr_ost.hisab.phone

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Account
import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.core.Settings
import io.github.fr_ost.hisab.core.Transaction
import java.util.TimeZone
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowBroadcastPendingResult
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The parts of Hisab under its screens, on the JVM: its storage, backups,
 * SMS, notifications and lock, as Android would call them.
 */
@RunWith(RobolectricTestRunner::class)
abstract class PhoneTest {
    val app: HisabApplication get() = ApplicationProvider.getApplicationContext<Context>() as HisabApplication
    private val zone = TimeZone.getDefault()

    @Before
    fun quiet() {
        SmsReading.told()
        SmsReading.toldRecent()
        // All tests have one list of notifications here: the Hisab of the last one may have said something after its end.
        app.getSystemService(NotificationManager::class.java).cancelAll()
    }

    @After
    fun over() {
        TimeZone.setDefault(zone)
        app.scope.cancel()
    }

    /** Wait for something Hisab does in the background. */
    fun until(what: String, seconds: Int = 15, happened: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (happened()) return
            if (System.nanoTime() > end) throw AssertionError("Waited $seconds seconds: $what")
            Thread.sleep(5)
        }
    }

    /** Android hands a broadcast to a receiver of Hisab's; the result is done when it lets go of it again. */
    fun deliver(receiver: BroadcastReceiver, intent: Intent): Future<*> {
        val pending = ReflectionHelpers.callStaticMethod<Any>(
            ShadowBroadcastPendingResult::class.java, "create",
            ClassParameter.from(Int::class.javaPrimitiveType, 0), ClassParameter.from(String::class.java, ""), ClassParameter.from(Bundle::class.java, Bundle()), ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(receiver, "setPendingResult", ClassParameter.from(BroadcastReceiver.PendingResult::class.java, pending))
        receiver.onReceive(app, intent)
        val works = ReflectionHelpers.callInstanceMethod<Any?>(receiver, "getPendingResult") == null
        return if (works) Shadow.extract<ShadowBroadcastPendingResult>(pending).future else CompletableFuture.completedFuture(null)
    }

    /** What the phone will start this receiver of Hisab's for, and when. */
    @Suppress("DEPRECATION") // Nothing else says what an alarm starts.
    fun alarms(receiver: Class<out BroadcastReceiver>): List<ShadowAlarmManager.ScheduledAlarm> =
        shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter { shadowOf(it.operation).savedIntent.component!!.className == receiver.name }

    /** Hisab with this ledger recorded in it. */
    fun begin(ledger: LedgerData = small()): LedgerData = runBlocking {
        app.repository.loaded()
        app.repository.commit(ledger.records())
        until("the book of the ledger") { app.repository.book.value?.all === app.repository.data.value }
        app.repository.loaded()
    }

    companion object {
        const val DAY = 86_400_000L

        /** Two accounts and three entries of these days. */
        fun small(today: String = Dates.today(), now: Long = System.currentTimeMillis()): LedgerData {
            val categories = Edits.starterCategories(now - 40 * DAY)
            val opened = Dates.addDays(today, -30)
            return LedgerData(
                settings = Settings(displayName = "Rafi", baseCurrency = "BDT", updatedAt = 1),
                accounts = listOf(
                    Account("cash", "Cash", AccountType.CASH, "BDT", 1_000_00L, opened, createdAt = now - 30 * DAY),
                    Account("bkash", "bKash", AccountType.MOBILE_WALLET, "BDT", 5_000_00L, opened, createdAt = now - 30 * DAY + 1),
                ),
                categories = categories,
                transactions = listOf(
                    Transaction("lunch", EntryType.EXPENSE, 250_00L, Dates.addDays(today, -2), accountId = "cash", categoryId = food, scope = ExpenseScope.PERSONAL, description = "Lunch", createdAt = now - 2 * DAY),
                    Transaction("rice", EntryType.EXPENSE, 400_00L, Dates.addDays(today, -1), accountId = "bkash", categoryId = food, scope = ExpenseScope.FAMILY, description = "Rice", createdAt = now - DAY),
                    Transaction("move", EntryType.TRANSFER, 500_00L, Dates.addDays(today, -1), accountId = "bkash", toAccountId = "cash", createdAt = now - DAY + 1),
                ),
            )
        }

        private val food = Edits.starterCategories(0).first { it.kind == CategoryKind.EXPENSE }.id

        /** Something bought today, by the name of its id. */
        fun entry(id: String, amount: Long = 100_00L, today: String = Dates.today(), account: String = "cash") =
            Transaction(id, EntryType.EXPENSE, amount, today, accountId = account, categoryId = food, scope = ExpenseScope.PERSONAL, description = id, createdAt = System.currentTimeMillis())
    }
}
