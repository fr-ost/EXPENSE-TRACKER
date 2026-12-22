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
        val action = intent?.action
        val open = if (action == Intent.ACTION_SEND || action == Intent.ACTION_PROCESS_TEXT) {
            // Any app can start this, with anything in it: what can't be read counts as no text.
            val text = runCatching { textIn(intent) }.getOrNull()?.trim()
            if (!text.isNullOrEmpty()) (application as HisabApplication).sharedText.value = text.take(MAX_TEXT)
            "sms"
        } else {
            SHORTCUTS[action]
        }
        startActivity(MainActivity.intent(this, open))
        finish()
    }

    private fun textIn(intent: Intent): String? =
        if (intent.action == Intent.ACTION_PROCESS_TEXT) intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        // Some apps put a title beside the text; it is only the text when there is no other.
        else (intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() } ?: intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT))?.toString()

    companion object {
        /** More than Import SMS takes in at once: it says so itself. */
        private const val MAX_TEXT = 200_000
        const val NEW = "io.github.fr_ost.hisab.NEW"
        /** The actions of res/xml/shortcuts.xml, and where each goes. */
        private val SHORTCUTS = mapOf(NEW to "new", "io.github.fr_ost.hisab.SMS" to "sms", "io.github.fr_ost.hisab.REPORTS" to "reports")
    }
}
