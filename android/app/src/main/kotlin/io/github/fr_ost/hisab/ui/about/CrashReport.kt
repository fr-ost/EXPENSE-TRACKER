package io.github.fr_ost.hisab.ui.about

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.fr_ost.hisab.phone.CrashLog
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.framed
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** After Hisab stopped working: what happened, the next time it opens, ready to copy and pass on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CrashReport() {
    val app = LocalApp.current
    val activity = LocalActivity.current
    val notices = LocalNotices.current
    val c = Hisab.colors
    var details by remember { mutableStateOf<String?>(null) }
    var unfolded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { details = withContext(Dispatchers.IO) { CrashLog.last(app) } }
    val text = details ?: return

    HSheet(
        "Hisab stopped unexpectedly last time",
        onClose = {
            details = null
            app.scope.launch(Dispatchers.IO) { CrashLog.clear(app) }
        },
        footer = { close -> HButton("Close", close, Modifier.weight(1f)) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                "What you had saved is safe. If you were typing something, check whether it was recorded.",
                style = Hisab.type.body, color = c.textSecondary,
            )
            Text(
                "If it happens again, you can pass the details on through Hisab's page on Google Play or GitHub. They say where in the program it stopped, with no amounts, names or messages. Nobody gets them unless you send them.",
                style = Hisab.type.body, color = c.textSecondary,
            )
            Column(Modifier.framed()) {
                val turned by animateFloatAsState(if (unfolded) 180f else 0f, label = "fold")
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (unfolded) "Fold" else "Unfold") { unfolded = !unfolded }
                        .semantics { stateDescription = if (unfolded) "Unfolded" else "Folded" }
                        .heightIn(min = 48.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Details", style = Hisab.type.bodyStrong, color = c.text, modifier = Modifier.weight(1f))
                    Icon(Lucide.ChevronDown, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(18.dp).rotate(turned))
                }
                AnimatedVisibility(unfolded) {
                    SelectionContainer(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                        Text(
                            text, style = Hisab.type.small.copy(fontFamily = FontFamily.Monospace), color = c.textSecondary,
                            modifier = Modifier.fillMaxWidth().clip(Hisab.small).background(c.surfaceMuted).padding(12.dp),
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
                HButton("Copy details", {
                    app.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Hisab", text))
                    // Newer phones say so themselves.
                    if (Build.VERSION.SDK_INT < 33) notices.show("Copied")
                }, kind = ButtonKind.SECONDARY, icon = Lucide.Copy, compact = true)
                HButton("Share details", dropUnlessResumed {
                    app.lock.expectReturn()
                    val send = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
                    try {
                        activity?.startActivity(send) ?: app.startActivity(send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: ActivityNotFoundException) {
                        notices.problem("No app on this phone can take this.")
                    }
                }, kind = ButtonKind.SECONDARY, icon = Lucide.Share2, compact = true)
            }
        }
    }
}
