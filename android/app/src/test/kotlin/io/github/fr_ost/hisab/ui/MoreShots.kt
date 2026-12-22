package io.github.fr_ost.hisab.ui

import androidx.compose.ui.test.performScrollTo
import io.github.fr_ost.hisab.phone.CrashLog
import java.io.File
import org.junit.Test

/** Pictures of the pages for a look at them (thrown away afterwards). */
class MoreShots : ScreenTest() {
    private fun to(text: String) {
        if (!shows(text)) reach(text)
        find(text).performScrollTo()
        rule.waitForIdle()
    }

    private fun recurring(prefix: String) {
        tap("More")
        tap("Recurring")
        shoot("$prefix-page")
        to("More for Flat rent")
        to("More for Music subscription")
        shoot("$prefix-page2")
        to("More for Flat rent")
        tap("More for Flat rent")
        shoot("$prefix-menu")
        tap("Edit")
        shoot("$prefix-edit")
        to("Active")
        shoot("$prefix-edit2")
        tap("Close")
        tap("New recurring transaction")
        shoot("$prefix-new")
        to("Ends on a date")
        shoot("$prefix-new2")
        tap("Ends on a date")
        to("Last payment on or before")
        tap("Add recurring transaction")
        shoot("$prefix-new3")
    }

    @Test fun recurringLight() { start(); recurring("r-light") }
    @Test fun recurringDark() { start(dark = true); recurring("r-dark") }
    @Test fun recurringSmall() { start(size = "w360dp-h640dp", letters = 1.3f); recurring("r-small") }

    private fun about(prefix: String) {
        tap("More")
        reach("Privacy")
        tap("Privacy")
        shoot("$prefix-privacy")
        back()
        reach("Licences")
        tap("Licences")
        shoot("$prefix-licences")
        tap("Geist")
        shoot("$prefix-licence")
    }

    @Test fun aboutLight() { start(); about("a-light") }
    @Test fun aboutSmall() { start(size = "w360dp-h640dp", letters = 1.3f); about("a-small") }

    @Test fun backupLight() { start(open = "backup"); shoot("b-light-none") }
    @Test fun backupDark() { start(open = "backup", dark = true); shoot("b-dark-none") }
    @Test fun backupSmall() { start(open = "backup", size = "w360dp-h640dp", letters = 1.3f); shoot("b-small-none") }

    @Test fun crash() {
        File(app.filesDir, "last-problem.txt").writeText(CrashLog.describe(IllegalStateException("secret 1234")))
        start()
        rule.waitUntil(5_000) { shows("Hisab stopped unexpectedly") }
        shoot("c-light")
        tap("Details")
        shoot("c-light-open")
    }
}
