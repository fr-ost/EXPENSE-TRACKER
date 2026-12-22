package io.github.fr_ost.hisab.ui.activity

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import io.github.fr_ost.hisab.ui.ScreenTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a screen reader meets on the list and the form: everything there is to tap has a name, and says what it is. */
class SpokenTest : ScreenTest() {
    private fun everythingIsNamed(where: String) {
        rule.waitForIdle()
        val wrong = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            val config = node.config
            if (SemanticsActions.OnClick in config) {
                val name = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                val kind = SemanticsProperties.Role in config || SemanticsActions.SetText in config || name.any { it in MATERIAL }
                if (!kind || name.none { words -> words.any(Char::isLetterOrDigit) }) wrong += "$name at ${node.boundsInRoot}"
            }
            node.children.forEach(::walk)
        }
        walk(rule.onAllNodes(isRoot()).fetchSemanticsNodes().last())
        assertEquals(where, emptyList<String>(), wrong)
    }

    @Test
    fun everyTargetSaysWhatItIs() {
        start(size = "w392dp-h1600dp")
        tap("Activity")
        rule.waitUntil(20_000) { shows("transactions") }
        everythingIsNamed("the list")
        tap("Filters")
        tap("From – to")
        everythingIsNamed("the filters")
        tap("Close")
        go("new")
        everythingIsNamed("an expense")
        tap("Transfer")
        tap("Open the calculator")
        everythingIsNamed("a transfer, with the calculator")
        go("entry:${app.repository.book.value!!.entries.newest.first().id}")
        rule.waitUntil(20_000) { shows("Edit transaction") }
        everythingIsNamed("one being changed")
    }

    private companion object {
        /** Material's own around a sheet: named, without a role. */
        val MATERIAL = setOf("Close sheet", "Drag handle")
    }
}
