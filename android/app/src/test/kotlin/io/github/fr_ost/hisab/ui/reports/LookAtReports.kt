package io.github.fr_ost.hisab.ui.reports

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.LedgerData
import io.github.fr_ost.hisab.ui.ScreenTest
import org.junit.Test

class LookAtReports : ScreenTest() {
    private fun look(name: String, year: Boolean = false, back: Int = 0) {
        go("reports")
        rule.waitUntil(20_000) { shows("Savings rate") || shows("Nothing recorded") }
        rule.waitForIdle()
        if (year) tap("Year")
        repeat(back) { find("Previous ", exact = false).performClick(); rule.waitForIdle() }
        Thread.sleep(900)
        rule.waitForIdle()
        shoot(name)
    }

    @Test fun month() { start(size = "w392dp-h5200dp"); look("whole-month") }
    @Test fun before() { start(size = "w392dp-h5200dp", dark = true); look("whole-before-dark", back = 1) }
    @Test fun year() { start(size = "w392dp-h6400dp"); look("whole-year", year = true) }
    @Test fun yearDark() { start(size = "w392dp-h6400dp", dark = true); look("whole-year-dark", year = true) }
    @Test fun crowded() { start(crowdedLedger(Dates.today()), size = "w360dp-h9000dp", letters = 1.3f); look("whole-crowded") }
    @Test fun crowdedYear() { start(crowdedLedger(Dates.today()), size = "w360dp-h9900dp", letters = 1.3f); look("whole-crowded-year", year = true) }
    @Test fun large() { start(crowdedLedger(Dates.today()), size = "w360dp-h9900dp", letters = 2f); look("whole-large") }
    @Test fun sideways() { start(size = "w850dp-h392dp"); look("whole-sideways") }
    @Test fun nothing() { start(LedgerData(), size = "w360dp-h640dp", letters = 1.3f); look("whole-nothing") }
}
