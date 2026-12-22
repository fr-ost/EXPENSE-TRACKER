package io.github.fr_ost.hisab

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * The door for everything outside Hisab: text shared from another app (an
 * SMS from the messages app), "Hisab" in the menu of selected text, and the
 * shortcuts on the app's icon. Shows nothing itself; it hands over to the
 * one window, which keeps what was open there.
 */
class OpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = when (intent?.action) {
            Intent.ACTION_SEND -> listOf(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            Intent.ACTION_PROCESS_TEXT -> listOf(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString())
            else -> emptyList()
        }.mapNotNull { text -> text?.trim()?.takeIf { it.isNotEmpty() } }.distinct().joinToString("\n\n").take(MAX_TEXT)
        val open = if (shared.isNotEmpty()) "sms" else SHORTCUTS[intent?.action]
        startActivity(open?.let { MainActivity.intent(this, it, shared.ifEmpty { null }) } ?: Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        /** The longest text Hisab takes from another app. */
        private const val MAX_TEXT = 20_000
        const val NEW = "io.github.fr_ost.hisab.NEW"
        /** The actions of res/xml/shortcuts.xml and the quick tile, and where each goes. */
        private val SHORTCUTS = mapOf(NEW to "new", "io.github.fr_ost.hisab.SMS" to "sms", "io.github.fr_ost.hisab.REPORTS" to "reports")
    }
}
