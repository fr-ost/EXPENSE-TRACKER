@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.fr_ost.hisab.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput as TypedTime
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.getSelectedDate
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.Locale

// Everything a person types into or picks from. A label sits above its field,
// a hint or what is wrong under it, as on the website.

@Composable
private fun FieldLabel(label: String?, optional: Boolean, end: (@Composable () -> Unit)? = null, said: Boolean = false) {
    if (label == null) return
    val words = @Composable {
        // As one word: with large letters it goes on a line of its own.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = Hisab.type.label, color = Hisab.colors.text, modifier = if (said) Modifier.alreadySaid() else Modifier)
            // As high as the label itself, or a field beside one without it would stand lower.
            if (optional) Text("(optional)", style = Hisab.type.small.copy(lineHeight = Hisab.type.label.lineHeight), color = Hisab.colors.textTertiary)
        }
    }
    if (end == null) {
        Box(Modifier.padding(bottom = 6.dp)) { words() }
    } else {
        // With large letters the end goes on a line of its own.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            words()
            end()
        }
    }
}

@Composable
private fun FieldNote(hint: String?, error: String?) {
    val c = Hisab.colors
    val text = error ?: hint ?: return
    Text(text, style = Hisab.type.small, color = if (error != null) c.negativeText else c.textTertiary, modifier = Modifier.padding(top = 5.dp).then(if (error != null) Modifier.announced() else Modifier))
}

/** What is wrong is read out as it appears: the button that found it is where a screen reader still is. */
fun Modifier.announced(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }

/** For words that are in the description of what they stand in, or beside: a screen reader would read them twice. */
fun Modifier.alreadySaid(): Modifier = semantics { hideFromAccessibility() }

/** A field to type in. The keyboard only opens when it is tapped. */
@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    optional: Boolean = false,
    placeholder: String? = null,
    hint: String? = null,
    error: String? = null,
    icon: ImageVector? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 8,
    enabled: Boolean = true,
    style: TextStyle = Hisab.type.body,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    prefix: String? = null,
    suffix: (@Composable () -> Unit)? = null,
) {
    val c = Hisab.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).semantics { if (error != null) error(error) },
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        // No hyphen that wasn't typed.
        textStyle = style.copy(color = c.text, hyphens = Hyphens.None),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        interactionSource = interaction,
        decorationBox = { field ->
            Column {
                FieldLabel(label, optional)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(Hisab.control)
                        .background(c.surface)
                        .border(if (focused || error != null) 1.5.dp else 1.dp, if (error != null) c.negative else if (focused) c.accent else c.borderStrong, Hisab.control)
                        .heightIn(min = 48.dp)
                        .padding(start = 14.dp, end = if (suffix != null) 4.dp else 14.dp),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                ) {
                    // A button at the end may be as high as the whole field.
                    val room = Modifier.padding(vertical = 11.dp)
                    if (icon != null) {
                        Icon(icon, contentDescription = null, tint = c.textTertiary, modifier = room.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    if (prefix != null) {
                        Text(prefix, style = style, color = c.textTertiary, modifier = room)
                        Spacer(Modifier.width(6.dp))
                    }
                    Box(Modifier.weight(1f).then(room)) {
                        if (value.isEmpty() && placeholder != null) Text(placeholder, style = style, color = c.textTertiary, maxLines = if (singleLine) 1 else 4, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                    if (suffix != null) {
                        Spacer(Modifier.width(4.dp))
                        suffix()
                    }
                }
                FieldNote(hint, error)
            }
        },
    )
}

/** Looks through what is under it. `label` is its name for a screen reader: the placeholder says it only until something is typed. */
@Composable
fun SearchInput(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, label: String = placeholder) {
    val focus = LocalFocusManager.current
    TextInput(
        value, onValueChange, modifier.semantics { if (value.isNotEmpty() || label != placeholder) contentDescription = label }, placeholder = placeholder, icon = Lucide.Search,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

/** How the person writes large numbers (1,00,000 or 100,000), for fields that show an amount while it is typed. */
val LocalGrouping = staticCompositionLocalOf { NumberFormat.SOUTH_ASIAN }

/** A typed amount shown with its digits grouped: "1234567.5" as "12,34,567.5". */
class GroupedAmount(private val grouping: NumberFormat) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val typed = text.text
        val shown = if (typed.any { it.isDigit() }) Money.grouped(typed, grouping) else typed.replace('-', '−')
        // Where the cursor stands in what is shown, after each typed character.
        val after = IntArray(typed.length + 1)
        var at = 0
        for (i in typed.indices) {
            val wanted = if (typed[i] == '-') '−' else typed[i]
            while (at < shown.length && shown[at] != wanted) at++
            at = minOf(at + 1, shown.length)
            after[i + 1] = at
        }
        val offsets = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = after[offset.coerceIn(0, typed.length)]
            override fun transformedToOriginal(offset: Int): Int = after.indexOfLast { it <= offset }.coerceAtLeast(0)
        }
        return TransformedText(AnnotatedString(shown), offsets)
    }

    override fun equals(other: Any?): Boolean = other is GroupedAmount && other.grouping == grouping
    override fun hashCode(): Int = grouping.hashCode()
}

/**
 * What a keypress made of an amount. A comma typed at the end is the decimal
 * point where amounts are written 12,50 (some keyboards there have no other).
 * Elsewhere it only groups the digits: "1,500" is fifteen hundred.
 */
fun typedAmount(before: String, now: String, signed: Boolean = false): String {
    val comma = now.length == before.length + 1 && now.endsWith(",") && now.dropLast(1) == before
    return Money.typed(if (comma && DecimalFormatSymbols.getInstance().decimalSeparator == ',') "$before." else now, signed)
}

/** Turns an amount into money out, or back ("500" and "-500"): number keyboards have no minus. */
@Composable
fun SignButton(value: String, onValueChange: (String) -> Unit) {
    val negative = value.startsWith("-")
    HIconButton(
        Lucide.Diff,
        label = if (negative) "Make it positive" else "Make it negative",
        onClick = { onValueChange(if (negative) value.drop(1) else "-$value") },
        tint = if (negative) Hisab.colors.accentText else Hisab.colors.textSecondary,
    )
}

/** An amount being typed: digits, one point, two decimals, its thousands grouped as they come. */
@Composable
fun AmountInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    optional: Boolean = false,
    currency: String? = null,
    placeholder: String = "0",
    hint: String? = null,
    error: String? = null,
    signed: Boolean = false,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    imeAction: ImeAction = ImeAction.Default,
) {
    TextInput(
        value = value,
        onValueChange = { onValueChange(typedAmount(value, it, signed)) },
        modifier = modifier,
        label = label,
        optional = optional,
        placeholder = placeholder,
        hint = hint,
        error = error,
        style = Hisab.type.amount.copy(fontSize = Hisab.type.section.fontSize),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
        keyboardActions = keyboardActions,
        visualTransformation = GroupedAmount(LocalGrouping.current),
        prefix = currency?.let(Money::symbol),
        suffix = if (signed) ({ SignButton(value, onValueChange) }) else null,
    )
}

/**
 * The amount a form is about: large, in the middle, smaller as it gets
 * longer. Tapping anywhere on the line opens the keyboard.
 */
@Composable
fun AmountHero(
    value: String,
    onValueChange: (String) -> Unit,
    currency: String,
    modifier: Modifier = Modifier,
    label: String = "Amount",
    error: String? = null,
    signed: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
    trailing: (@Composable () -> Unit)? = null,
    color: Color = Hisab.colors.text,
) {
    val c = Hisab.colors
    val grouping = LocalGrouping.current
    val keyboard = LocalSoftwareKeyboardController.current
    val measurer = rememberTextMeasurer()
    val symbol = Money.symbol(currency).trim()
    val shown = if (value.any { it.isDigit() }) Money.grouped(value, grouping) else value.replace('-', '−')
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (trailing != null || signed) Box(Modifier.size(44.dp)) { if (signed) SignButton(value, onValueChange) }
            BoxWithConstraints(
                // For fingers only: the field itself is what is spoken, with its currency.
                Modifier.weight(1f).pointerInput(focusRequester, keyboard) {
                    detectTapGestures {
                        focusRequester.requestFocus()
                        keyboard?.show()
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val room = constraints.maxWidth - with(density) { 16.dp.roundToPx() }
                val base = Hisab.type.hero
                // The largest size at which the whole amount fits on its line.
                val fit = remember(shown, symbol, room, base, density) {
                    val wanted = measurer.measure(shown.ifEmpty { "0" }, base, maxLines = 1, softWrap = false).size.width +
                        measurer.measure("$symbol ", base.copy(fontSize = base.fontSize * SYMBOL), maxLines = 1, softWrap = false).size.width
                    if (wanted <= room || wanted == 0) 1f else (room.toFloat() / wanted).coerceAtLeast(0.2f)
                }
                // Of the size in pixels: the phone's larger letters make small text grow more than large text, so half as many sp isn't half as wide.
                fun fitting(size: TextUnit): TextUnit = with(density) { (size.toPx() * fit).toSp() }
                val style = base.copy(fontSize = fitting(base.fontSize))
                Row {
                    Text(symbol, style = style.copy(fontSize = fitting(base.fontSize * SYMBOL), fontWeight = FontWeight.Medium), color = c.textTertiary, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline().clearAndSetSemantics {})
                    Spacer(Modifier.width(5.dp))
                    BasicTextField(
                        value = value,
                        onValueChange = { onValueChange(typedAmount(value, it, signed)) },
                        modifier = Modifier.alignByBaseline().width(IntrinsicSize.Min).focusRequester(focusRequester).semantics {
                            contentDescription = "$label, ${Money.symbol(currency).trim()}"
                            if (error != null) error(error)
                        },
                        singleLine = true,
                        textStyle = style.copy(color = color),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                        visualTransformation = GroupedAmount(grouping),
                        decorationBox = { field ->
                            Box {
                                if (value.isEmpty()) Text("0", style = style, color = c.textTertiary.copy(alpha = 0.75f), maxLines = 1)
                                field()
                            }
                        },
                    )
                }
            }
            if (trailing != null || signed) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { trailing?.invoke() }
        }
        if (error != null) Text(error, style = Hisab.type.small, color = c.negativeText, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).announced())
    }
}

/** How large a currency's sign is beside the large amount. */
private const val SYMBOL = 0.56f

/** A field that opens a list or a picker when tapped. */
@Composable
fun SelectInput(
    value: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    optional: Boolean = false,
    placeholder: String = "Choose",
    hint: String? = null,
    error: String? = null,
    leading: (@Composable () -> Unit)? = null,
    detail: String? = null,
    trailingIcon: ImageVector = Lucide.ChevronDown,
    onClear: (() -> Unit)? = null,
    /** What stands at the end of the label's line: quick choices. */
    labelEnd: (@Composable () -> Unit)? = null,
) {
    val c = Hisab.colors
    val focus = LocalFocusManager.current
    Column(modifier.fillMaxWidth()) {
        // The field says its name itself. Before quick choices the label tells what they are for.
        FieldLabel(label, optional, labelEnd, said = labelEnd == null && !optional)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Hisab.control)
                .background(c.surface)
                .border(if (error != null) 1.5.dp else 1.dp, if (error != null) c.negative else c.borderStrong, Hisab.control)
                .clickable(role = Role.DropdownList) {
                    // A keyboard left open would come back when what opens now closes.
                    focus.clearFocus()
                    onClick()
                }
                .semantics {
                    contentDescription = listOfNotNull(label, value ?: placeholder, detail).joinToString(", ")
                    if (error != null) error(error)
                }
                .heightIn(min = 48.dp)
                .padding(start = if (leading != null) 9.dp else 14.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(10.dp))
            }
            Text(
                value ?: placeholder,
                style = Hisab.type.body,
                color = if (value == null) c.textTertiary else c.text,
                modifier = Modifier.weight(1f).alreadySaid(),
            )
            if (detail != null) {
                Spacer(Modifier.width(8.dp))
                Text(detail, style = Hisab.type.smallAmount, color = c.textTertiary, maxLines = 1, modifier = Modifier.alreadySaid())
            }
            Spacer(Modifier.width(8.dp))
            if (onClear != null && value != null) {
                Icon(
                    Lucide.X, contentDescription = "Clear${label?.let { " ${it.lowercase()}" } ?: ""}", tint = c.textTertiary,
                    modifier = Modifier.clip(Hisab.small).clickable(role = Role.Button, onClick = onClear).padding(10.dp).size(16.dp),
                )
            } else {
                Icon(trailingIcon, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(17.dp))
            }
        }
        FieldNote(hint, error)
    }
}

/** A date, picked from a calendar. */
@Composable
fun DateInput(value: String?, onChange: (String) -> Unit, today: String, modifier: Modifier = Modifier, label: String? = null, optional: Boolean = false, hint: String? = null, error: String? = null, onClear: (() -> Unit)? = null, latest: String? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    SelectInput(
        value = value?.let { Words.day(it, today) }, onClick = { open = true }, modifier = modifier, label = label, optional = optional, placeholder = "Choose a date",
        hint = hint, error = error, trailingIcon = Lucide.CalendarDays, onClear = onClear,
    )
    if (open) DatePick(value ?: today, onPick = { onChange(it); open = false }, onDismiss = { open = false }, latest = latest)
}

/**
 * The calendar in the phone's language, with the figures its number keys type:
 * on a phone in Bangla a date typed as 15/08/2024 is read in Bangla figures
 * otherwise, and refused.
 */
@Composable
private fun rememberCalendar(start: LocalDate, years: IntRange, offered: SelectableDates): DatePickerState {
    val phone = LocalLocale.current.platformLocale
    val locale = remember(phone) { runCatching { Locale.Builder().setLocale(phone).setUnicodeLocaleKeyword("nu", "latn").build() }.getOrDefault(phone) }
    return rememberSaveable(
        saver = listSaver(
            save = { listOf(it.selectedDateMillis, it.displayedMonthMillis, if (it.displayMode == DisplayMode.Input) 1L else 0L) },
            restore = { (picked, month, typing) -> DatePickerState(locale, picked, month, years, if (typing == 1L) DisplayMode.Input else DisplayMode.Picker, offered) },
        ),
    ) { DatePickerState(locale, start, yearRange = years, selectableDates = offered) }
}

/** A day in milliseconds, as the calendar counts them. */
private const val DAY = 86_400_000L

/** A calendar to pick from. Days after `latest` are greyed: they can't be chosen. */
@Composable
fun DatePick(initial: String, onPick: (String) -> Unit, onDismiss: () -> Unit, latest: String? = null) {
    val c = Hisab.colors
    val start = remember(initial) { runCatching { LocalDate.parse(initial) }.getOrDefault(LocalDate.now()) }
    val last = latest?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val offered = remember(last) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = last == null || utcTimeMillis <= last.toEpochDay() * DAY
            override fun isSelectableYear(year: Int) = last == null || year <= last.year
        }
    }
    // Loans run for decades. The date it has is always one to choose from: a rule from a backup may end in 2099, and a phone's clock may be years behind.
    val state = rememberCalendar(start, minOf(1970, start.year)..maxOf(LocalDate.now().year + 30, start.year), offered)
    val low = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val picked = state.getSelectedDate()
            HButton("Choose", { picked?.let { onPick(it.toString()) } }, compact = true, enabled = picked != null && (last == null || !picked.isAfter(last)), modifier = Modifier.padding(end = 8.dp, bottom = 4.dp))
        },
        dismissButton = { HButton("Cancel", onDismiss, kind = ButtonKind.GHOST, compact = true) },
        colors = DatePickerDefaults.colors(containerColor = c.surface),
    ) {
        // Material cuts off the first and last weeks where a month is higher than the window (a phone on its side,
        // half of the screen): there it scrolls instead, without the heading, which takes the place of the days.
        val scrolling = Modifier.verticalScroll(rememberScrollState())
        val colors = DatePickerDefaults.colors(
            containerColor = c.surface, selectedDayContainerColor = c.ink, selectedDayContentColor = c.onInk, todayDateBorderColor = c.accent, todayContentColor = c.accentText,
            selectedYearContainerColor = c.ink, selectedYearContentColor = c.onInk, dividerColor = c.border,
        )
        if (low && state.displayMode == DisplayMode.Picker) DatePicker(state, scrolling, title = null, headline = null, showModeToggle = false, colors = colors)
        else DatePicker(state, scrolling, colors = colors)
    }
}

/** A time of day ("14:05"), or none. */
@Composable
fun TimeInput(value: String?, onChange: (String?) -> Unit, modifier: Modifier = Modifier, label: String? = null, optional: Boolean = false, hint: String? = null, error: String? = null, placeholder: String = "Any time") {
    var open by rememberSaveable { mutableStateOf(false) }
    SelectInput(
        value = value?.let(Words::time), onClick = { open = true }, modifier = modifier, label = label, optional = optional, placeholder = placeholder,
        hint = hint, error = error, trailingIcon = Lucide.Clock, onClear = if (value != null) ({ onChange(null) }) else null,
    )
    if (open) TimePick(value ?: Dates.now(), onPick = { onChange(it); open = false }, onDismiss = { open = false })
}

@Composable
fun TimePick(initial: String, onPick: (String) -> Unit, onDismiss: () -> Unit, title: String = "What time?") {
    val state = rememberTimePickerState(initialHour = initial.take(2).toIntOrNull() ?: 12, initialMinute = initial.drop(3).take(2).toIntOrNull() ?: 0, is24Hour = false)
    // The clock with its title and buttons is higher than half of a screen, and too wide for one beside the hours: there the time is typed.
    val window = LocalWindowInfo.current.containerSize
    val clock = with(LocalDensity.current) { if (window.width > window.height) window.width.toDp() >= 500.dp else window.height.toDp() >= 560.dp }
    TimePickerDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = Hisab.type.section, color = Hisab.colors.text, modifier = Modifier.padding(bottom = 16.dp).semantics { heading() }) },
        confirmButton = { HButton("Choose", { onPick(Dates.time(state.hour, state.minute)) }, compact = true, enabled = state.isInputValid) },
        dismissButton = { HButton("Cancel", onDismiss, kind = ButtonKind.GHOST, compact = true) },
        containerColor = Hisab.colors.surface,
    ) { if (clock) TimePicker(state) else TypedTime(state) }
}

/** A setting that is on or off; all of the row turns it. */
@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, subtitle: String? = null, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = Hisab.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(Hisab.control)
            .alpha(if (enabled) 1f else 0.5f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 52.dp)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.body, color = c.text)
            if (subtitle != null) Text(subtitle, style = Hisab.type.small, color = c.textTertiary)
        }
        Spacer(Modifier.width(14.dp))
        HSwitch(checked, enabled = enabled)
    }
}

/** The switch itself; the row around it takes the tap unless `onChange` is given. */
@Composable
fun HSwitch(checked: Boolean, enabled: Boolean = true, onChange: ((Boolean) -> Unit)? = null, label: String? = null) {
    val c = Hisab.colors
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        modifier = if (label != null) Modifier.semantics { contentDescription = label } else Modifier,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.accent, checkedThumbColor = if (c.isDark) c.onInk else Color.White, checkedBorderColor = Color.Transparent,
            uncheckedTrackColor = c.surfaceSunken, uncheckedThumbColor = c.textTertiary, uncheckedBorderColor = c.textTertiary,
        ),
    )
}

/** A gap between fields. */
@Composable
fun Gap(size: Int = 16) = Spacer(Modifier.height(size.dp))
