package io.github.fr_ost.hisab.ui

import org.junit.Test

/** Every page once, for a look at them. */
class LookTest : ScreenTest() {
    @Test
    fun look() {
        start()
        shoot("01-overview")
        for ((tab, name) in listOf("Activity" to "02-activity", "Accounts" to "03-accounts", "More" to "04-more")) {
            tap(tab)
            shoot(name)
        }
    }

    @Test
    fun welcome() {
        start(ledger = null)
        shoot("00-welcome")
    }
}
