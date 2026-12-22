package io.github.fr_ost.hisab.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.EntryDraft
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.StartAccounts
import io.github.fr_ost.hisab.core.Transaction
import io.github.fr_ost.hisab.ui.AccountPicker
import io.github.fr_ost.hisab.ui.CategoryPicker
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.kit.AmountInput
import io.github.fr_ost.hisab.ui.kit.DateInput
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.kit.SelectInput
import io.github.fr_ost.hisab.ui.kit.TextInput

/** Where the fields of a transaction are being filled in: some of them belong to only some places. */
enum class EntryUse {
    /** A transaction recorded now: every field. */
    ENTRY,
    /** An SMS looked over before it is added: its own date and time, no suggestions from earlier entries. */
    SMS,
    /** What a recurring entry repeats: the date is its first one, without a time or a say about the balance. */
    RECURRING,
}

/**
 * The fields of a transaction: on the transaction sheet, when an SMS is
 * looked over, and for what a recurring entry repeats. The caller keeps the
 * draft and the `problems` by field (as EntryDraft.problems names them), and
 * drops the ones that no longer stand when the draft changes (`standing`).
 * `tries` goes up with each tap on the form's button: the first problem is
 * then scrolled into view.
 */
@Composable
fun EntryFields(
    draft: EntryDraft,
    onChange: (EntryDraft) -> Unit,
    problems: Map<String, String>,
    tries: Int,
    modifier: Modifier = Modifier,
    use: EntryUse = EntryUse.ENTRY,
    /** The transaction being changed, when it is recorded already. */
    existing: Transaction? = null,
) {
    val app = LocalApp.current
    val book = LocalBook.current
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val start = StartAccounts(book.live, app.preferences::lastAccount)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Segmented(listOf(EntryType.EXPENSE, EntryType.INCOME, EntryType.TRANSFER), draft.type, { it.name.lowercase().replaceFirstChar(Char::uppercase) }, { onChange(draft.withType(it, start)) })
        AmountInput(draft.amount, { onChange(draft.copy(amount = it)) }, label = "Amount", currency = book.account(draft.accountId)?.currency, error = problems["amount"])
        SelectInput(book.account(draft.accountId)?.name, { picking = "from" }, label = "Account", error = problems["accountId"])
        if (draft.type == EntryType.TRANSFER) SelectInput(book.account(draft.toAccountId)?.name, { picking = "to" }, label = "To account", error = problems["toAccountId"])
        if (draft.needsToAmount(book.live)) AmountInput(draft.toAmount, { onChange(draft.copy(toAmount = it)) }, label = "Amount received", error = problems["toAmount"])
        if (draft.type == EntryType.INCOME || draft.spending) SelectInput(book.category(draft.categoryId)?.name, { picking = "category" }, label = "Category", error = problems["categoryId"])
        DateInput(draft.date, { onChange(draft.copy(date = it)) }, book.today, label = if (use == EntryUse.RECURRING) "First payment" else "Date", error = problems["date"])
        TextInput(draft.description, { onChange(draft.copy(description = it)) }, label = "Description", optional = true, error = problems["description"])
        TextInput(draft.notes, { onChange(draft.copy(notes = it)) }, label = "Notes", optional = true, singleLine = false, error = problems["notes"])
    }
    when (picking) {
        "from" -> AccountPicker(draft.accountId, { onChange(draft.withAccount(it)) }, { picking = null })
        "to" -> AccountPicker(draft.toAccountId, { onChange(draft.withToAccount(it)) }, { picking = null }, except = draft.accountId)
        "category" -> CategoryPicker(draft.categoryKind, draft.categoryId, { id -> book.category(id)?.let { onChange(draft.withCategory(it)) } }, { picking = null })
    }
}

/** The problems that still stand after a change: a field's own goes as soon as it is changed. */
fun Map<String, String>.standing(before: EntryDraft, now: EntryDraft): Map<String, String> {
    if (isEmpty() || before == now) return this
    val changed = buildSet {
        add("")
        if (before.type != now.type || before.countAsExpense != now.countAsExpense) addAll(listOf("categoryId", "scope", "accountId", "toAccountId", "toAmount"))
        if (before.amount != now.amount) add("amount")
        if (before.accountId != now.accountId || before.toAccountId != now.toAccountId) addAll(listOf("accountId", "toAccountId", "toAmount"))
        if (before.toAmount != now.toAmount) add("toAmount")
        if (before.categoryId != now.categoryId) addAll(listOf("categoryId", "scope"))
        if (before.scope != now.scope) add("scope")
        if (before.date != now.date) addAll(listOf("date", "time"))
        if (before.time != now.time) add("time")
        if (before.description != now.description) add("description")
        if (before.notes != now.notes) add("notes")
    }
    return filterKeys { it !in changed }
}
