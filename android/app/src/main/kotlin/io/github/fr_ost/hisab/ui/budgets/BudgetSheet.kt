package io.github.fr_ost.hisab.ui.budgets

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Budget
import io.github.fr_ost.hisab.core.Dates
import io.github.fr_ost.hisab.core.Edits
import io.github.fr_ost.hisab.core.ExpenseScope
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.LocalChanges
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.AmountHero
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.FigureLine
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The monthly limit for Personal or Family spending: set, changed or stopped from `month` on. */
@Composable
fun BudgetSheet(scope: ExpenseScope, month: String, onClose: () -> Unit) {
    val c = Hisab.colors
    val changes = LocalChanges.current
    val now = LocalBook.current
    // As it was when the sheet opened: what is saved must not change its words while it slides away.
    val book = remember { now }
    val name = Words.scope(scope)
    val inForce = remember { Edits.budgetFor(book.live, scope, month)?.takeIf { it.amount > 0 } }
    // One that is set from a later month on already: it stays.
    val next = remember { book.live.budgets.filter { it.scope == scope && it.effectiveFrom > Dates.monthStart(month) }.minByOrNull { it.effectiveFrom } }
    val before = inForce?.let { Money.editable(it.amount) }.orEmpty()
    var typed by rememberSaveable { mutableStateOf(before) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    var stopping by rememberSaveable { mutableStateOf(false) }
    val field = remember { BringIntoViewRequester() }
    val scrolling = rememberCoroutineScope()
    val usual by produceState<Usual?>(null) { value = withContext(Dispatchers.Default) { Usual.of(book, scope) } }
    val spent by produceState<Long?>(null) { value = withContext(Dispatchers.Default) { book.analytics.budgets(month, book.fx).first { it.scope == scope }.spent } }
    val amount = Money.parseInput(typed)
    val from = "From ${Words.month(month)} on"

    // Close, or say what is wrong at the amount, which may be out of sight above the button in a low window.
    fun done(refused: String?, close: () -> Unit) {
        problem = refused
        if (refused == null) close() else scrolling.launch { field.bringIntoView() }
    }

    fun save(close: () -> Unit) = done(
        when {
            typed.isBlank() -> "Enter a monthly amount."
            amount == null || amount <= 0 -> "Enter an amount above 0."
            amount == inForce?.amount -> null
            else -> changes.make("$name: ${book.money(amount)} a month", from) { Edits.setBudget(it, scope, month, amount) }?.message
        },
        close,
    )

    HSheet(
        "$name budget",
        onClose,
        subtitle = "The most you want to spend on ${scope.whom} in a month.",
        unsaved = typed != before,
        footer = { close ->
            if (inForce != null) HIconButton(Lucide.Trash2, "Stop this budget", { stopping = true }, tint = c.negativeText)
            HButton(
                if (inForce != null) "Save changes" else if (amount != null && amount > 0) "Set budget · ${book.money(amount)}" else "Set budget",
                { save(close) },
                Modifier.weight(1f),
            )
        },
    ) { close ->
        Gap(10)
        AmountHero(typed, { typed = it; problem = null }, book.base, Modifier.bringIntoViewRequester(field), label = "Monthly budget", error = problem)
        Gap(12)
        Text(counts(book, month, inForce, next), style = Hisab.type.small, color = c.textTertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Gap(20)
        HCard {
            inForce?.let { FigureLine(if (month == book.month) "Now" else "In ${Words.month(month)}", "${book.money(it.amount)} a month", note = "Since ${it.start}") }
            if (inForce != null) Gap(12)
            FigureLine("Spent in ${Words.month(month)}", spent?.let { book.money(it) } ?: "…")
            usual?.let { usual ->
                Gap(12)
                FigureLine(
                    "Usually spent in a month",
                    book.money(usual.amount),
                    note = if (usual.months == 1) "In the last full month. Tap to use it." else "The average of the last ${usual.months} full months. Tap to use it.",
                    valueColor = c.accentText,
                    onClick = { typed = Money.editable(usual.amount); problem = null },
                )
            }
        }
        Text("Everything marked “$name” counts, whatever the category.", style = Hisab.type.small, color = c.textTertiary, modifier = Modifier.padding(top = 12.dp))

        if (stopping) {
            ConfirmDialog(
                title = "Stop the $name budget?",
                text = withoutLimit(book, name, month, inForce, next),
                confirm = "Stop budget",
                cancel = "Keep it",
                onConfirm = {
                    stopping = false
                    done(changes.make("$name budget stopped", from) { Edits.setBudget(it, scope, month, 0) }?.message, close)
                },
                onDismiss = { stopping = false },
            )
        }
    }
}

/** From when the new amount counts, and what becomes of the one before and of one that is set for later. */
private fun counts(book: Book, month: String, inForce: Budget?, next: Budget?): String {
    val until = if (next == null) "on, until you change it" else "until ${next.start}, when it ${next.change(book)}"
    val before = if (inForce != null && Dates.monthOf(inForce.effectiveFrom) < month) " The months before keep ${book.money(inForce.amount)}." else ""
    return "Counts from ${Words.month(month)} $until.$before"
}

/** What stopping the budget from this month on means. */
private fun withoutLimit(book: Book, name: String, month: String, inForce: Budget?, next: Budget?): String {
    val until = if (next != null && next.amount > 0) "until ${next.start}, when it ${next.change(book)}" else "on"
    val before = if (inForce != null && Dates.monthOf(inForce.effectiveFrom) < month) " The months before keep theirs." else ""
    return "There is no limit for ${name.lowercase()} spending from ${Words.month(month)} $until.$before"
}

private fun Budget.change(book: Book): String = if (amount > 0) "becomes ${book.money(amount)}" else "stops"
private val Budget.start: String get() = Words.month(Dates.monthOf(effectiveFrom))
