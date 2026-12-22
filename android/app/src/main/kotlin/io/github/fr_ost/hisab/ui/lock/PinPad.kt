package io.github.fr_ost.hisab.ui.lock

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.fr_ost.hisab.core.Pin
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A PIN is typed on Hisab's own keys, the same ones wherever it is asked for:
// on the lock, when it is set, and when it has to be shown before a change.

/** The most digits a PIN can have (Pin.isValid). */
private const val LONGEST = 8

/**
 * A PIN while it is typed, and what has been shown or chosen on the way. In
 * memory only: none of it goes into what Android keeps of a screen.
 */
@Stable
class PinEntry {
    var digits by mutableStateOf("")
        private set

    /** How many digits the PIN had that was just refused: its dots shake once, then go. */
    var refused by mutableIntStateOf(0)
        private set

    /** Goes up with every refusal. */
    var refusals by mutableIntStateOf(0)
        private set

    /** Shown to be the owner: a new PIN may be chosen. */
    var proved by mutableStateOf(false)

    /** A new PIN, typed once, until it has been typed again. */
    var first by mutableStateOf<String?>(null)

    val complete: Boolean get() = Pin.isValid(digits)

    fun type(digit: Char) {
        if (digits.length < LONGEST) digits += digit
    }

    fun delete() {
        digits = digits.dropLast(1)
    }

    fun clear() {
        digits = ""
    }

    fun refuse() {
        refused = digits.length
        refusals++
        clear()
    }

    /** Nothing typed, shown or chosen any more. */
    fun forget() {
        clear()
        proved = false
        first = null
    }

    internal fun shaken() {
        refused = 0
    }
}

/** What is being typed where `name` says. Turning the phone keeps it; leaving Hisab doesn't. */
@Composable
fun rememberPinEntry(name: String): PinEntry {
    val desk = LocalApp.current.desk
    val activity = LocalActivity.current
    val key = "pin.$name"
    val entry = remember(name) { desk[key] as? PinEntry ?: PinEntry() }
    LifecycleStartEffect(entry) {
        desk[key] = entry
        onStopOrDispose {
            if (activity?.isChangingConfigurations != true) {
                desk.remove(key)
                entry.forget()
            }
        }
    }
    return entry
}

/** Asking for the PIN in force: looked at off the main thread (hashing it is slow on purpose), wrong ones said, waits counted down. */
@Stable
class PinCheck internal constructor(val entry: PinEntry, private val run: (PinCheck) -> Unit) {
    var busy by mutableStateOf(false)
        internal set
    internal var left by mutableStateOf<Int?>(null)
    internal var wait by mutableLongStateOf(0L)

    val waiting: Boolean get() = wait > 0

    /** What was wrong with the last one, until something is typed. */
    val problem: String?
        get() = when {
            waiting -> "Too many wrong PINs."
            entry.digits.isEmpty() && !busy -> left?.let { "Incorrect PIN. ${if (it == 1) "1 try" else "$it tries"} left before a wait." }
            else -> null
        }

    val countdown: String? get() = if (waiting) "Try again in ${waitInWords(wait)}." else null

    fun submit() {
        if (!busy && !waiting && entry.complete) run(this)
    }
}

/** `check` looks at a PIN, away from the main thread; `onRight` is called when it was the one. */
@Composable
fun rememberPinCheck(entry: PinEntry, check: (String) -> Pin.Check, onRight: () -> Unit): PinCheck {
    val lock = LocalApp.current.lock
    val scope = rememberCoroutineScope()
    val right by rememberUpdatedState(onRight)
    val look by rememberUpdatedState(check)
    val state = remember(entry) {
        PinCheck(entry) { state ->
            state.busy = true
            // Now: leaving Hisab in the meantime clears them.
            val typed = entry.digits
            scope.launch {
                val result = withContext(Dispatchers.Default) { look(typed) }
                state.busy = false
                state.left = (result as? Pin.Check.Incorrect)?.remaining
                if (result == Pin.Check.Correct) {
                    val left = entry.digits.isEmpty()
                    entry.clear()
                    right()
                    // It has shown who was there then, not who comes back.
                    if (left) entry.forget()
                } else {
                    entry.refuse()
                }
            }
        }
    }
    // How long wrong PINs still keep the next one from being tried. It is kept with the lock, so closing Hisab doesn't shorten it.
    LaunchedEffect(entry.refusals) {
        fun left() = ((lock.waitUntil - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0)
        state.wait = left()
        while (state.wait > 0) {
            delay(250)
            state.wait = left()
        }
    }
    return state
}

/** "4 minutes 32 seconds", "23 hours 59 minutes": the two largest parts. */
internal fun waitInWords(seconds: Long): String {
    val hours = (seconds / 3600).toInt()
    val minutes = (seconds % 3600 / 60).toInt()
    val rest = (seconds % 60).toInt()
    val parts = when {
        hours > 0 -> listOf(hours to "hour", minutes to "minute")
        minutes > 0 -> listOf(minutes to "minute", rest to "second")
        else -> listOf(rest to "second")
    }
    return parts.filter { it.first > 0 }.joinToString(" ") { (count, unit) -> Words.count(count, unit) }
}

/** What the keys are for, or what was wrong with the last PIN; said aloud when it changes. `detail` counts down, so it isn't. */
@Composable
fun PinMessage(text: String, wrong: Boolean, modifier: Modifier = Modifier, detail: String? = null) {
    val c = Hisab.colors
    Column(modifier.fillMaxWidth().heightIn(min = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text,
            style = Hisab.type.body,
            color = if (wrong) c.negativeText else c.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (detail != null) Text(detail, style = Hisab.type.body, color = c.textSecondary, textAlign = TextAlign.Center)
    }
}

/** The field above the keys: a dot for each digit typed. It doesn't say how many the PIN has. */
@Composable
fun PinDots(entry: PinEntry, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    // As the website's field does; without a movement when the phone's animations are off.
    val shift = remember { Animatable(0f) }
    LaunchedEffect(entry.refusals) {
        if (entry.refused == 0) return@LaunchedEffect
        shift.animateTo(0f, keyframes {
            durationMillis = 360
            -8f at 70
            7f at 145
            -5f at 220
            3f at 290
        })
        entry.shaken()
    }
    val refused = entry.digits.isEmpty() && entry.refused > 0
    val dots = if (refused) entry.refused else entry.digits.length
    Row(
        modifier
            .graphicsLayer { translationX = shift.value * density }
            .widthIn(max = 280.dp)
            .fillMaxWidth()
            .clip(Hisab.control)
            .background(c.surface)
            .border(if (refused) 1.5.dp else 1.dp, if (refused) c.negative else c.borderStrong, Hisab.control)
            .heightIn(min = 50.dp)
            // How many, never which: a screen reader must not say a PIN.
            .clearAndSetSemantics {
                contentDescription = "PIN"
                stateDescription = if (dots == 0) "Empty" else "${Words.count(dots, "digit")} typed"
                password()
            },
        horizontalArrangement = Arrangement.spacedBy(13.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dots == 0) {
            Text("PIN", style = Hisab.type.body, color = c.textTertiary)
        } else {
            repeat(dots) { Dot(refused) }
        }
    }
}

@Composable
private fun Dot(refused: Boolean) {
    val size = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { size.animateTo(1f, tween(120)) }
    Box(Modifier.graphicsLayer { scaleX = size.value; scaleY = size.value }.size(11.dp).clip(CircleShape).background(if (refused) Hisab.colors.negative else Hisab.colors.text))
}

/** The ten digits, a key that takes the last one back (held: all of them), and one that is done (`done` is its spoken name). */
@Composable
fun PinPad(entry: PinEntry, done: String, onDone: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, key: Dp = 70.dp) {
    val c = Hisab.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val open = enabled && !busy
    val ready = open && entry.complete

    fun tick() = haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)

    // The keys keep their size, so what is on them can only grow so far.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.25f))) {
        Column(modifier.alpha(if (enabled) 1f else 0.45f), verticalArrangement = Arrangement.spacedBy(key * 0.14f), horizontalAlignment = Alignment.CenterHorizontally) {
            for (row in listOf("123", "456", "789")) {
                Row(horizontalArrangement = Arrangement.spacedBy(key * 0.34f)) {
                    for (digit in row) DigitKey(digit, key, open) { tick(); entry.type(digit) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(key * 0.34f)) {
                val canDelete = open && entry.digits.isNotEmpty()
                Box(
                    Modifier
                        .size(key)
                        .clip(CircleShape)
                        .combinedClickable(
                            enabled = canDelete,
                            onClickLabel = "Delete the last digit",
                            role = Role.Button,
                            onLongClickLabel = "Delete all digits",
                            onLongClick = { tick(); entry.clear() },
                            onClick = { tick(); entry.delete() },
                        )
                        .semantics { contentDescription = "Delete" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Lucide.Delete, contentDescription = null, tint = if (canDelete) c.text else c.textQuaternary, modifier = Modifier.size(24.dp)) }
                DigitKey('0', key, open) { tick(); entry.type('0') }
                Box(
                    Modifier
                        .size(key)
                        .clip(CircleShape)
                        .background(if (ready || busy) c.ink else c.surfaceMuted)
                        .clickable(enabled = ready, role = Role.Button) { tick(); onDone() }
                        .semantics {
                            contentDescription = done
                            if (busy) stateDescription = "Checking"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = c.onInk, strokeWidth = 2.dp)
                    } else {
                        Icon(Lucide.Check, contentDescription = null, tint = if (ready) c.onInk else c.textQuaternary, modifier = Modifier.size(26.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DigitKey(digit: Char, size: Dp, enabled: Boolean, onClick: () -> Unit) {
    val c = Hisab.colors
    Box(
        Modifier.size(size).clip(CircleShape).background(c.surfaceMuted).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { if (!enabled) disabled() },
        contentAlignment = Alignment.Center,
    ) { Text(digit.toString(), style = Hisab.type.title.copy(fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp), color = c.text) }
}

/** The keys of a number block, from 0 to 9: they mean the arrows while its NumLock is off, but nobody wants those here. */
private val NUMBER_BLOCK = listOf(Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9)

/** A keyboard — one that is plugged in, or a number block — types here as the keys on the screen do. */
@Composable
fun Modifier.pinKeyboard(entry: PinEntry, enabled: Boolean, onDone: () -> Unit): Modifier {
    val focus = remember { FocusRequester() }
    val open by rememberUpdatedState(enabled)
    val finish by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    return this
        .focusRequester(focus)
        .onKeyEvent { event ->
            val digit = NUMBER_BLOCK.indexOf(event.key).takeIf { it >= 0 } ?: Character.digit(event.utf16CodePoint, 10)
            val ours = digit >= 0 || event.key == Key.Backspace || event.key == Key.Enter || event.key == Key.NumPadEnter
            if (ours && open && event.type == KeyEventType.KeyDown) {
                when (event.key) {
                    Key.Backspace -> entry.delete()
                    Key.Enter, Key.NumPadEnter -> if (entry.complete) finish()
                    else -> entry.type('0' + digit)
                }
            }
            ours
        }
        .focusable()
}

/** A phone held sideways: too low for the keys under the words, but wide enough for them beside each other. */
@Composable
internal fun heldSideways(): Boolean {
    val window = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { window.height.toDp() < 480.dp && window.width.toDp() >= 560.dp }
}

/** How a PIN is asked for in a sheet: the message, the dots and the keys, and `under` them what else there is to do. */
@Composable
fun PinForm(entry: PinEntry, message: String, wrong: Boolean, done: String, onDone: () -> Unit, detail: String? = null, enabled: Boolean = true, busy: Boolean = false, under: @Composable () -> Unit) {
    val whole = Modifier.fillMaxWidth().pinKeyboard(entry, enabled && !busy, onDone)
    val words: @Composable () -> Unit = {
        PinMessage(message, wrong, detail = detail)
        PinDots(entry, Modifier.padding(top = 12.dp))
    }
    // As high at every step, so the keys don't jump between them.
    val more: @Composable () -> Unit = { Box(Modifier.padding(top = 6.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) { under() } }
    if (heldSideways()) {
        val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        Row(whole, horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                words()
                more()
            }
            PinPad(entry, done, onDone, enabled = enabled, busy = busy, key = ((height - 128.dp) / 4.42f).coerceIn(48.dp, 64.dp))
        }
    } else {
        Column(whole, horizontalAlignment = Alignment.CenterHorizontally) {
            words()
            PinPad(entry, done, onDone, Modifier.padding(top = 18.dp), enabled = enabled, busy = busy, key = 64.dp)
            more()
        }
    }
}
