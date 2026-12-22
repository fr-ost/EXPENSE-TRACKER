package io.github.fr_ost.hisab.phone

import android.content.Context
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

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
    }

    @After
    fun zoneAsItWas() {
        TimeZone.setDefault(zone)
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
