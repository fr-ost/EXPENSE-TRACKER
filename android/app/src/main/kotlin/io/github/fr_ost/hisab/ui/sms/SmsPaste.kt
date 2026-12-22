package io.github.fr_ost.hisab.ui.sms

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.kit.ToggleRow
import kotlinx.coroutines.launch

/** This many characters at once were pasted: nobody types them in one go. */
private const val PASTED = 20

/** Messages pasted, typed, or taken from the clipboard with one tap; pasting into the empty box reads them at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmsPasteCard(actions: SmsActions, reading: Boolean, roomy: Boolean, prominent: Boolean) {
    val app = LocalApp.current
    val context = LocalContext.current
    val notices = LocalNotices.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val list = actions.list
    val adds by app.preferences.addsCertainSms.flow.collectAsStateWithLifecycle()

    fun take(text: String, auto: Boolean) {
        list.typed = ""
        focus.clearFocus()
        actions.run { read(text, auto) }
    }

    fun change(now: String) {
        val before = list.typed
        val text = now.take(SmsList.MAX_TEXT)
        list.typed = text
        if (before.isBlank() && text.length - before.length >= PASTED && text.any(Char::isDigit)) {
            // It shows for a moment, so it is plain what happened to it.
            scope.launch {
                withFrameNanos {}
                if (list.typed == text) take(text, auto = true)
            }
        }
    }

    fun paste() {
        val text = clipboardText(context)
        when {
            text == null -> notices.problem("Couldn't read the clipboard.", "Long-press the box and choose Paste instead.")
            text.isBlank() -> notices.show("The clipboard is empty.", "Copy a message in your SMS app first.", NoticeKind.INFO)
            else -> take(text, auto = true)
        }
    }

    HCard(padding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 10.dp)) {
        TextInput(
            list.typed,
            ::change,
            placeholder = "Paste one or more SMS from your bank, bKash, Nagad or Rocket…",
            singleLine = false,
            minLines = if (roomy) 3 else 2,
        )
        Gap(6)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.typed.isBlank()) {
                HButton("Paste", ::paste, Modifier.weight(1f), kind = if (prominent) ButtonKind.PRIMARY else ButtonKind.SECONDARY, icon = Lucide.ClipboardPaste, busy = reading)
            } else {
                HButton("Read", { take(list.typed, auto = false) }, Modifier.weight(1f), busy = reading)
                HButton("Clear", { list.typed = "" }, kind = ButtonKind.SECONDARY)
            }
        }
        Gap(2)
        ToggleRow(
            "Add automatically when certain",
            adds,
            { app.preferences.addsCertainSms.value = it },
            subtitle = if (adds) "Pasted messages that clearly match one of your accounts are added right away, and you can undo it. Others wait for you below." else "Pasted messages wait until you tap Add.",
        )
    }
}

/** What was copied last, as text; empty when there is nothing, null when Android doesn't hand it out. */
private fun clipboardText(context: Context): String? = try {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
    if (clip == null) "" else (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).coerceToText(context)?.toString() }.joinToString("\n\n")
} catch (e: RuntimeException) {
    Log.w("Hisab", "The clipboard couldn't be read", e)
    null
}

internal fun copyText(context: Context, text: String): Boolean = try {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SMS", text))
    true
} catch (e: RuntimeException) {
    Log.w("Hisab", "The message wasn't copied", e)
    false
}
