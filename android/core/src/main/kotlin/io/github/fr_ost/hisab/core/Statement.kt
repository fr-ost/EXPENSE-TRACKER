package io.github.fr_ost.hisab.core

/**
 * How everything you have changed over a period, in the main currency: what
 * there was when it began, each thing that moved it, and what there was when
 * it ended. Opening and all the changes add up to closing, to the paisa, and
 * one period's closing is the next one's opening.
 */
data class Statement(
    val opening: Long,
    /** What moved the total. Income and spending are always there, the others when there is something. */
    val changes: List<Change>,
    val closing: Long,
    /** What is in none of the lines, because its currency has no exchange rate. */
    val leftOut: List<LeftOut>,
) {
    data class Change(val kind: Kind, val amount: Long)

    enum class Kind(val title: String, val note: String) {
        NEW_ACCOUNTS("New accounts", "What they held when you added them"),
        INCOME("Income", "Everything recorded as income"),
        SPENDING("Spending", "Expenses, and transfers counted as expense"),
        /** A transfer counted as expense is spending, but the money arrived in another account of yours (a card, a savings account). */
        STAYED("Stayed in your accounts", "Transfers counted as expense that went to another account of yours"),
        /** Entries that count in reports and leave every balance alone. */
        OUTSIDE("Didn't change a balance", "Recorded with “Don't change the balance”, but counted above"),
        CORRECTIONS("Balance corrections", "Balance updates correcting what wasn't recorded"),
        NOT_COUNTED("Moved to or from accounts not counted", "Transfers with an account whose currency has no exchange rate"),
        EXCHANGE("Exchange differences", "Money changed at another rate than yours, and rounding"),
    }

    /** One currency without a rate: what was recorded in it, and what its accounts held at the end. */
    data class LeftOut(val currency: String, val income: Long, val spending: Long, val closing: Long)

    fun amount(kind: Kind): Long = changes.firstOrNull { it.kind == kind }?.amount ?: 0L
}
