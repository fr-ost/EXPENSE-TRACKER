package io.github.fr_ost.hisab.ui.sms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.content.PackageManagerCompat
import androidx.core.content.UnusedAppRestrictionsConstants
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.fr_ost.hisab.phone.PhoneMaker
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.TextLink
import io.github.fr_ost.hisab.ui.overview.ENDS_IN_LINK
import io.github.fr_ost.hisab.ui.theme.Hisab

/**
 * What to do when messages are only added once Hisab is opened: the steps for
 * this maker's phones with a button that leads there, and Android's own habit
 * of taking SMS access away from apps nobody has opened for months.
 */
@Composable
fun BackgroundHelpSheet(onClose: () -> Unit) {
    HSheet(
        "Let Hisab run in the background",
        onClose,
        subtitle = "Some phones stop apps that aren't open. Bank SMS are then added only when you open Hisab: nothing is lost, but it comes late.",
        footer = { OpenBackgroundSetting(Modifier.weight(1f)) },
    ) { BackgroundSteps() }
}

/** To the setting this maker keeps it in. With that seen to, what came late before says nothing any more. */
@Composable
internal fun OpenBackgroundSetting(modifier: Modifier = Modifier, kind: ButtonKind = ButtonKind.PRIMARY) {
    val app = LocalApp.current
    val context = LocalContext.current
    HButton("Open the setting", {
        thisPhone.open(context)
        app.preferences.lateSms.value = 0
    }, modifier, kind = kind, icon = Lucide.ExternalLink)
}

/** Where this maker's phones let an app run while it isn't open. */
@Composable
internal fun BackgroundSteps() {
    val c = Hisab.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (thisPhone === PhoneMaker.other) "On this phone" else "On ${thisPhone.name} phones", style = Hisab.type.bodyStrong, color = c.text)
        thisPhone.steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.sizeIn(minWidth = 24.dp, minHeight = 24.dp).background(c.surfaceMuted, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${index + 1}", style = Hisab.type.label, color = c.textSecondary)
                }
                Text(step, style = Hisab.type.body, color = c.textSecondary, modifier = Modifier.weight(1f).padding(top = 1.dp))
            }
        }
        Text("The names differ a little from one version to another.", style = Hisab.type.small, color = c.textTertiary)
        UnusedApps()
    }
}

private val thisPhone get() = PhoneMaker.here ?: PhoneMaker.other

/** Android 11 and later (and older ones with Google Play): "Pause app activity if unused" also takes back the SMS permission. */
@Composable
private fun UnusedApps() {
    val app = LocalApp.current
    val context = LocalContext.current
    val c = Hisab.colors
    var paused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        val asked = PackageManagerCompat.getUnusedAppRestrictionsStatus(context)
        asked.addListener({
            val status = runCatching { asked.get() }.getOrDefault(UnusedAppRestrictionsConstants.ERROR)
            paused = status in setOf(UnusedAppRestrictionsConstants.API_30_BACKPORT, UnusedAppRestrictionsConstants.API_30, UnusedAppRestrictionsConstants.API_31)
        }, context.mainExecutor())
        onPauseOrDispose { }
    }
    if (!paused) return
    HCard(Modifier.fillMaxWidth(), padding = ENDS_IN_LINK) {
        Text("If you don't open Hisab for months", style = Hisab.type.bodyStrong, color = c.text)
        Text(
            "Android then takes its SMS access away. Turn off “Pause app activity if unused” (or “Remove permissions”) for Hisab, and it keeps it.",
            style = Hisab.type.small, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp),
        )
        TextLink("Open that setting", {
            runCatching { context.startActivity(IntentCompat.createManageUnusedAppRestrictionsIntent(context, context.packageName)) }.onSuccess { app.lock.expectReturn() }
        }, Modifier.padding(top = 6.dp).offset(x = (-4).dp))
    }
}

/** `Context.getMainExecutor` is newer than Android 8. */
private fun android.content.Context.mainExecutor() = androidx.core.content.ContextCompat.getMainExecutor(this)
