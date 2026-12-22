package io.github.fr_ost.hisab.ui.entry

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Calc
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountHero
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.LocalGrouping
import io.github.fr_ost.hisab.ui.theme.Hisab

private const val OPERATORS = "÷×−+"
private const val BACK = '⌫'

/** The keypad, row by row: the digits as a phone's number keyboard has them. */
private val KEYS = listOf("789÷", "456×", "123−", ".0=+")

/** Longer than any sum a person would type. */
private const val LONGEST = 120

/** What a key makes of the sum typed so far: "1200" and "+" is "1200+"; a second operator takes the first one's place. */
internal fun press(sum: String, key: Char): String {
    val number = sum.takeLastWhile { it !in OPERATORS }
    return when {
        key == BACK -> sum.dropLast(1)
        sum.length >= LONGEST -> sum
        key !in OPERATORS -> sum.dropLast(number.length) + Money.typed(number + key)
        sum.isEmpty() -> sum
        number.isEmpty() -> sum.dropLast(1) + key
        else -> sum.trimEnd('.') + key
    }
}

/** The sum as it is read: "1,200 + 350 × 2". */
internal fun readable(sum: String, grouping: NumberFormat): String = buildString {
    var number = ""
    for (key in sum) {
        if (key in OPERATORS) {
            append(Money.grouped(number, grouping)).append(" $key ")
            number = ""
        } else {
            number += key
        }
    }
    append(Money.grouped(number, grouping))
}

/**
 * The amount of a transaction, large and in the middle. The key beside it
 * opens a small calculator under it: what the sum comes to is the amount,
 * from the first key on; "=" puts the calculator away.
 */
@Composable
internal fun AmountField(value: String, onValueChange: (String) -> Unit, currency: String, type: EntryType, error: String?) {
    val c = Hisab.colors
    val focus = LocalFocusManager.current
    var sum by rememberSaveable { mutableStateOf<String?>(null) }
    // It stands where the keyboard would: Back puts it away first.
    BackHandler(enabled = sum != null) { sum = null }

    Column {
        // Typing into the amount itself puts the calculator away: only one of the two keyboards is ever open.
        AmountHero(
            value, { sum = null; onValueChange(it) }, currency, Modifier.onFocusChanged { if (it.hasFocus) sum = null },
            error = error, color = if (type == EntryType.INCOME) c.positiveText else c.text,
            trailing = {
                HIconButton(Lucide.Calculator, if (sum == null) "Open the calculator" else "Close the calculator", {
                    if (sum == null) {
                        focus.clearFocus()
                        sum = value.trimEnd('.')
                    } else {
                        sum = null
                    }
                }, tint = if (sum == null) c.textTertiary else c.accentText)
            },
        )
        AnimatedVisibility(sum != null) {
            Keypad(sum.orEmpty()) { key ->
                if (key == '=') {
                    sum = null
                } else {
                    val now = press(sum.orEmpty(), key)
                    sum = now
                    onValueChange(Calc.evaluate(now)?.takeIf { it > 0 }?.let(Money::editable).orEmpty())
                }
            }
        }
    }
}

@Composable
private fun Keypad(sum: String, onKey: (Char) -> Unit) {
    val c = Hisab.colors
    val grouping = LocalGrouping.current
    // A sum that comes to nothing or less says so: it is no amount.
    val short = Calc.evaluate(sum)?.takeIf { it <= 0 && sum.any { key -> key in OPERATORS } }
    fun comesTo(result: Long?) = result?.let { " = ${Money.grouped(Money.editable(it), grouping)}" }.orEmpty()
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(Hisab.card).background(c.surfaceSubtle).border(1.dp, c.border, Hisab.card).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (sum.isEmpty()) "A sum, like ${readable("1200+350", grouping)}" else readable(sum, grouping) + comesTo(short),
                style = Hisab.type.amount, color = if (sum.isEmpty()) c.textTertiary else if (short != null) c.negativeText else c.textSecondary,
                maxLines = 1, overflow = TextOverflow.StartEllipsis, textAlign = TextAlign.End,
                modifier = Modifier.weight(1f).padding(start = 6.dp).semantics {
                    // Who can't see the amount change hears the sum after each key, and what it comes to.
                    liveRegion = LiveRegionMode.Polite
                    if (sum.any { it in OPERATORS } && sum.last() !in OPERATORS) contentDescription = readable(sum, grouping) + comesTo(Calc.evaluate(sum))
                },
            )
            HIconButton(Lucide.Delete, "Delete the last key", { onKey(BACK) }, enabled = sum.isNotEmpty())
        }
        KEYS.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { key -> Key(key, Modifier.weight(1f)) { onKey(key) } } }
        }
    }
}

@Composable
private fun Key(key: Char, modifier: Modifier, onClick: () -> Unit) {
    val c = Hisab.colors
    val operator = key in OPERATORS
    Box(
        modifier
            .clip(Hisab.control)
            .background(if (key == '=') c.ink else if (operator) c.accentSoft else c.surface)
            .then(if (key == '=' || operator) Modifier else Modifier.border(1.dp, c.border, Hisab.control))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken(key) }
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("$key", style = Hisab.type.figure, color = if (key == '=') c.onInk else if (operator) c.accentText else c.text, modifier = Modifier.clearAndSetSemantics {})
    }
}

private fun spoken(key: Char): String = when (key) {
    '÷' -> "Divided by"
    '×' -> "Times"
    '−' -> "Minus"
    '+' -> "Plus"
    '=' -> "Equals"
    '.' -> "Point"
    else -> "$key"
}
