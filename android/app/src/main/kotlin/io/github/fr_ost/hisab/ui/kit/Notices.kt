package io.github.fr_ost.hisab.ui.kit

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.theme.Emerald
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.delay

enum class NoticeKind { DONE, PROBLEM, INFO }

/**
 * A short message at the bottom of the screen: what was done, and maybe how
 * to take it back. `lasts`: what its button does isn't bound to the window it
 * was shown in.
 */
@Immutable
class Notice(val text: String, val detail: String? = null, val kind: NoticeKind = NoticeKind.DONE, val action: String? = null, val lasts: Boolean = true, val onAction: () -> Unit = {}) {
    internal val since = SystemClock.elapsedRealtime()
}

/** The one message showing; a new one takes the place of the last. */
@Stable
class Notices {
    var current by mutableStateOf<Notice?>(null)
        private set

    fun show(text: String, detail: String? = null, kind: NoticeKind = NoticeKind.DONE, action: String? = null, lasts: Boolean = true, onAction: () -> Unit = {}) {
        current = Notice(text, detail, kind, action, lasts, onAction)
    }

    /** Another window shows them from now on, as the phone was turned: what was only just said stays, with its Undo. */
    fun turned() {
        current = current?.takeIf { it.lasts && SystemClock.elapsedRealtime() - it.since < 10_000L }
    }

    fun problem(text: String, detail: String? = null) = show(text, detail, NoticeKind.PROBLEM)

    fun dismiss(notice: Notice) {
        if (current === notice) current = null
    }
}

val LocalNotices = staticCompositionLocalOf { Notices() }

/** Takes a message away after a while: longer with a button on it, and as long as the person's accessibility settings ask. */
@Composable
fun NoticeTimer(notices: Notices) {
    val accessibility = LocalAccessibilityManager.current
    val notice = notices.current
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        val wanted = if (notice.action != null || notice.kind == NoticeKind.PROBLEM) 7_000L else 4_000L
        delay(accessibility?.calculateRecommendedTimeoutMillis(wanted, containsIcons = true, containsText = true, containsControls = notice.action != null) ?: wanted)
        notices.dismiss(notice)
    }
}

/** Where the message shows: over a page, and over an open sheet. */
@Composable
fun NoticeHost(modifier: Modifier = Modifier) {
    val notices = LocalNotices.current
    AnimatedContent(
        targetState = notices.current,
        modifier = modifier,
        transitionSpec = { (fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 3 }) togetherWith fadeOut(tween(140)) },
        contentAlignment = Alignment.BottomCenter,
        label = "notice",
    ) { notice ->
        if (notice == null) {
            Box(Modifier.fillMaxWidth())
        } else {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.BottomCenter) { NoticeCard(notice) { notices.dismiss(notice) } }
        }
    }
}

@Composable
private fun NoticeCard(notice: Notice, onDismiss: () -> Unit) {
    val dark = Hisab.colors.isDark
    val back = if (dark) Color(0xFF2E2E37) else Color(0xFF0E0E12)
    Row(
        Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .shadow(8.dp, Hisab.control)
            .clip(Hisab.control)
            .background(back)
            .then(if (dark) Modifier.border(1.dp, Color(0xFF3E3E49), Hisab.control) else Modifier)
            .clickable(onClickLabel = "Dismiss", onClick = onDismiss)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 52.dp)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (icon, tint) = when (notice.kind) {
            NoticeKind.DONE -> Lucide.CircleCheck to Emerald
            NoticeKind.PROBLEM -> Lucide.CircleAlert to Color(0xFFFF8E91)
            NoticeKind.INFO -> Lucide.Info to Color(0xFFA3B8FF)
        }
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
            Text(notice.text, style = Hisab.type.bodyStrong, color = Color.White, maxLines = linesFor(4), overflow = TextOverflow.Ellipsis)
            if (notice.detail != null) Prose(notice.detail, Hisab.type.small, color = Color.White.copy(alpha = 0.72f), maxLines = linesFor(3))
        }
        if (notice.action != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                notice.action,
                style = Hisab.type.button,
                color = Color.White,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(Hisab.small)
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable(role = Role.Button) { onDismiss(); notice.onAction() }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
            )
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}
