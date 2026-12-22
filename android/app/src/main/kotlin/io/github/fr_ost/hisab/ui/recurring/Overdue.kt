package io.github.fr_ost.hisab.ui.recurring

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Recurrings
import io.github.fr_ost.hisab.core.Words
import io.github.fr_ost.hisab.data.Outcome
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.Notices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Recurring transactions that came due long ago (`Repository.overdue`): added
 * or left out in one go, each with a way back. Asked on the overview and on
 * the page of the recurring ones.
 */
internal class OverdueAnswer(private val app: HisabApplication, private val notices: Notices) {
    private val repository = app.repository

    /** The answer is being carried out. */
    var working by mutableStateOf(false)
        private set

    fun add() = work {
        val before = repository.loaded().live()
        val outcome = repository.addDue()
        val now = repository.loaded().live()
        val added = now.transactions.size - before.transactions.size
        val stopped = now.recurring.count { !it.isActive } - before.recurring.count { !it.isActive }
        say(
            outcome,
            if (added > 0) "Added ${Words.count(added, "recurring transaction")}" else "Nothing could be added",
            if (stopped > 0) "${Words.count(stopped, "recurring transaction")} couldn't go on and ${if (stopped == 1) "is" else "are"} paused now." else null,
        ) {
            // What was added once is never added again, so taken back it is left out.
            repository.skipDue()
        }
    }

    fun leaveOut() = work { due ->
        say(repository.skipDue(), "Left out ${Words.count(due.count, "recurring transaction")}", "The next ones are added on their dates.") {
            // Looked at again as when Hisab opens: the question comes back too.
            repository.newDay()
        }
    }

    /** Years of them take a moment, so not on the screen's own thread; and once: a second tap would find nothing left to do, and say so. */
    private fun work(act: suspend (Recurrings.Due) -> Unit) {
        val due = repository.overdue.value
        if (working || due == null) return
        working = true
        app.scope.launch(Dispatchers.Default) {
            try {
                act(due)
            } finally {
                // The question goes with its answer. It stays when that was refused, to be answered again.
                working = repository.overdue.value == null
            }
        }
    }

    private fun say(outcome: Outcome, words: String, detail: String?, takenBack: () -> Unit) = when (outcome) {
        is Outcome.Refused -> notices.problem(outcome.message)
        is Outcome.Done -> notices.show(words, detail, action = "Undo") {
            app.scope.launch(Dispatchers.Default) {
                when (val back = repository.undo(outcome.undo)) {
                    is Outcome.Refused -> notices.problem(back.message)
                    is Outcome.Done -> {
                        takenBack()
                        notices.show("Undone", kind = NoticeKind.INFO)
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberOverdueAnswer(): OverdueAnswer {
    val app = LocalApp.current
    val notices = LocalNotices.current
    return remember(app, notices) { OverdueAnswer(app, notices) }
}
