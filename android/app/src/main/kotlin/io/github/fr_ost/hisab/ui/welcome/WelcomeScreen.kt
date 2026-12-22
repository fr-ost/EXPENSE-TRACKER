package io.github.fr_ost.hisab.ui.welcome

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.Hairline
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeHost
import io.github.fr_ost.hisab.ui.kit.NoticeTimer
import io.github.fr_ost.hisab.ui.theme.Hisab

/** A phone that gets SMS (a tablet without a SIM card doesn't). */
internal fun Context.getsSms(): Boolean = packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

/**
 * The first start: hello, reading SMS, a name and currency, the accounts,
 * and keeping it all safe. Each step can be gone back to, and most passed
 * over; `Welcoming` remembers where it was left.
 */
@Composable
fun WelcomeScreen() {
    val app = LocalApp.current
    val book = LocalBook.current
    val notices = LocalNotices.current
    val context = LocalContext.current
    val welcome = remember { Welcoming.of(app) }
    val waiting by app.repository.waiting.collectAsStateWithLifecycle()
    val steps = remember { Step.entries.filter { it != Step.HELLO && (it != Step.SMS || context.getsSms()) } }
    val step = welcome.draft.step
    val at = steps.indexOf(step)
    // What came out of a backup is there already: nothing to go back to.
    val before = if (at < 0 || welcome.draft.restored) null else steps.getOrElse(at - 1) { Step.HELLO }

    NoticeTimer(notices)
    LaunchedEffect(welcome.problem) {
        welcome.problem?.let(notices::problem)
        welcome.problem = null
    }
    // Which accounts the messages are about: again when another message comes or an account is made.
    LaunchedEffect(waiting, book.accounts.size) { welcome.lookForAccounts(waiting) }
    BackHandler(enabled = before != null) { if (!welcome.busy) before?.let(welcome::go) }

    Column(Modifier.fillMaxSize().background(Hisab.colors.canvas).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).imePadding()) {
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val on = targetState > initialState
                (fadeIn(tween(240, delayMillis = 60)) + slideInHorizontally(tween(300)) { if (on) it / 12 else -it / 12 }) togetherWith fadeOut(tween(100))
            },
            label = "step",
        ) { shown ->
            Column(Modifier.fillMaxSize().deafWhile(comingIn()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (shown != Step.HELLO) StepBar(steps.indexOf(shown), steps.size, mark = !welcome.draft.restored, onBack = before?.let { { if (!welcome.busy) welcome.go(it) } })
                when (shown) {
                    Step.HELLO -> HelloStep(welcome) { welcome.begin(steps.first()) }
                    Step.SMS -> SmsStep(welcome) { welcome.go(Step.YOU) }
                    Step.YOU -> YouStep(welcome)
                    Step.ACCOUNTS -> AccountsStep(welcome)
                    Step.SAFE -> SafeStep(welcome)
                }
            }
        }
    }
}

/** True for a moment when a step has just come: another one's place, or that of the page everything was erased from. */
@Composable
private fun comingIn(): Boolean {
    var coming by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val since = withFrameNanos { it }
        while (withFrameNanos { it } - since < 280_000_000L) Unit
        coming = false
    }
    return coming
}

/** The second tap on a button that led here isn't meant for the one now in its place. */
private fun Modifier.deafWhile(deaf: Boolean): Modifier =
    if (!deaf) this else pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }

/** An arrow back, and how far it is: a short line for each step, filled up to this one. */
@Composable
private fun StepBar(at: Int, of: Int, mark: Boolean, onBack: (() -> Unit)?) {
    val c = Hisab.colors
    Row(Modifier.widthIn(max = 592.dp).fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) HIconButton(Lucide.ArrowLeft, "Back", onBack, tint = c.text) else Spacer(Modifier.size(48.dp))
        Row(
            Modifier.weight(1f).then(if (mark) Modifier.semantics { contentDescription = "Step ${at + 1} of $of" } else Modifier),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            if (mark) repeat(of) { n ->
                val full by animateFloatAsState(if (n <= at) 1f else 0f, tween(300), label = "step $n")
                Box(Modifier.width(30.dp).height(4.dp).clip(CircleShape).background(c.surfaceSunken)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(full).clip(CircleShape).background(c.ink))
                }
            }
        }
        // As wide as the arrow, so the marks are in the middle.
        Spacer(Modifier.size(48.dp))
    }
}

/** One step: what it asks in a few words, what there is to say, and its buttons. */
@Composable
internal fun StepPage(title: String, text: String, buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Hisab.colors
    StepBody(buttons, Modifier.semantics { paneTitle = title }) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 24.dp)) {
            Text(title, style = Hisab.type.title.copy(lineBreak = LineBreak.Heading, hyphens = Hyphens.None), color = c.text, modifier = Modifier.semantics { heading() })
            Gap(6)
            Text(text, style = Hisab.type.body, color = c.textSecondary)
            Gap(22)
            content()
        }
    }
}

/**
 * The buttons stay at the bottom while the rest scrolls, with messages just
 * above them. On a very low screen (a phone held sideways) all of it scrolls.
 */
@Composable
internal fun StepBody(buttons: @Composable ColumnScope.() -> Unit, modifier: Modifier = Modifier, centred: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val low = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
    val scroll = rememberScrollState()
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight),
                verticalArrangement = if (centred) Arrangement.Center else Arrangement.Top,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                content()
                if (low) StepButtons(buttons)
            }
            NoticeHost(Modifier.align(Alignment.BottomCenter))
        }
        if (!low) {
            Hairline(Modifier.alpha(if (scroll.canScrollForward) 1f else 0f))
            StepButtons(buttons)
        }
    }
}

@Composable
private fun StepButtons(buttons: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = buttons,
    )
}
