package io.github.fr_ost.hisab.core

/** One entry as a file lists it, in the website's columns (src/lib/server/export/transaction-rows.ts). */
data class ExportRow(val cells: List<Any?>) {
    companion object {
        /** A money column holds paisa (Long); the others text. */
        data class Column(val header: String, val money: Boolean = false, val width: Int = 16)

        val COLUMNS = listOf(
            Column("Date"), Column("Time", width = 8), Column("Type"), Column("Counts as"), Column("Description", width = 32), Column("Category"),
            Column("Classification"), Column("Account"), Column("To account"), Column("Amount", money = true), Column("Currency"),
            Column("Amount received", money = true), Column("Received currency"), Column("Notes", width = 32), Column("Recurring"), Column("Counts in balance"),
        )

        private fun label(type: EntryType) = when (type) {
            EntryType.INCOME -> "Income"
            EntryType.EXPENSE -> "Expense"
            EntryType.TRANSFER -> "Transfer"
            EntryType.ADJUSTMENT -> "Adjustment"
        }

        fun of(data: LedgerData, entries: List<Transaction>): List<ExportRow> {
            val live = data.live()
            val accounts = live.accounts.associateBy { it.id }
            val categories = live.categories.associateBy { it.id }
            return entries.mapNotNull { t ->
                val account = accounts[t.accountId] ?: return@mapNotNull null
                val to = t.toAccountId?.let { accounts[it] }
                ExportRow(
                    listOf(
                        t.date,
                        t.time.orEmpty(),
                        label(t.type),
                        if (t.isSpending) "Spending" else label(t.type),
                        t.description,
                        categories[t.categoryId]?.name.orEmpty(),
                        t.scope?.let(Words::scope).orEmpty(),
                        account.name,
                        to?.name.orEmpty(),
                        t.amount,
                        account.currency,
                        if (t.type == EntryType.TRANSFER) t.toAmount ?: t.amount else null,
                        to?.currency.orEmpty(),
                        t.notes.orEmpty(),
                        if (t.recurringId != null) "Yes" else "No",
                        if (t.affectsBalance) "Yes" else "No",
                    ),
                )
            }
        }

        /** Entries dated `from`..`to` (either open), oldest first. */
        fun between(data: LedgerData, from: String? = null, to: String? = null): List<Transaction> =
            data.live().transactions
                .filter { (from == null || it.date >= from) && (to == null || it.date <= to) }
                .sortedWith(compareBy<Transaction> { it.date }.thenBy { it.time ?: it.loggedTime ?: Ledger.END_OF_DAY }.thenBy { it.createdAt }.thenBy { it.id })
    }
}

/**
 * Entries as a CSV file, with the website's columns and rules
 * (src/lib/server/export): amounts as plain decimals, and text that a
 * spreadsheet would run as a formula (starting with = + - @) defused with an
 * apostrophe. Starts with a BOM so Excel reads Bengali text right.
 */
object Csv {
    private val FORMULA = Regex("^[=+\\-@\\t\\r]")
    private val NEEDS_QUOTES = Regex("[\",\\r\\n]")

    fun safeText(value: String): String = if (FORMULA.containsMatchIn(value)) "'$value" else value

    private fun quote(value: String): String = if (NEEDS_QUOTES.containsMatchIn(value)) "\"" + value.replace("\"", "\"\"") + "\"" else value

    fun entries(data: LedgerData, entries: List<Transaction>): String {
        val lines = mutableListOf(ExportRow.COLUMNS.joinToString(",") { it.header })
        for (row in ExportRow.of(data, entries)) {
            lines += row.cells.joinToString(",") { cell ->
                when (cell) {
                    null -> ""
                    is Long -> Money.decimal(cell)
                    else -> quote(safeText(cell.toString()))
                }
            }
        }
        return "\uFEFF" + lines.joinToString("\r\n") + "\r\n"
    }

    /** Entries dated `from`..`to` (either open), oldest first. */
    fun transactions(data: LedgerData, from: String? = null, to: String? = null): String = entries(data, ExportRow.between(data, from, to))
}
