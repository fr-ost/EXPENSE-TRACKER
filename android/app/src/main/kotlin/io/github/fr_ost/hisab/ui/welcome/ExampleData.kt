package io.github.fr_ost.hisab.ui.welcome

import android.database.sqlite.SQLiteException
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.fr_ost.hisab.HisabApplication
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.data.Book
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.LocalBook
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ConfirmDialog
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.theme.Hisab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Is this the example (core Demo) someone is looking around in? Known by its first account, so starting over or restoring a backup ends it by itself. */
val Book.isExample: Boolean get() = account(EXAMPLE_ACCOUNT) != null

private val EXAMPLE_ACCOUNT = Ids.stable("demo", "account", "bank")

/** Says that nothing here is real, with the way out. For the top of a page; nothing when the ledger is the person's own. */
@Composable
fun ExampleCard(modifier: Modifier = Modifier) {
    if (!LocalBook.current.isExample) return
    val c = Hisab.colors
    val app = LocalApp.current
    val context = LocalContext.current
    val notices = LocalNotices.current
    var asking by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    HCard(modifier) {
        IconBadge(Lucide.Sparkles, c.palette("violet"))
        Gap(12)
        Text("This is example data", style = Hisab.type.section, color = c.text, modifier = Modifier.semantics { heading() })
        Gap(4)
        Text("A year of an invented person's money, to look around in and try things out. When you have seen enough, start with your own.", style = Hisab.type.body, color = c.textSecondary)
        Gap(14)
        HButton("Remove the example data and start", { asking = true }, Modifier.fillMaxWidth(), busy = busy)
    }
    if (asking) {
        ConfirmDialog(
            title = "Remove the example data?",
            text = "Everything in the example goes, also what you added or changed in it. Then Hisab starts with your own money.",
            confirm = "Remove and start",
            danger = false,
            onConfirm = {
                asking = false
                busy = true
                app.leaveExample(if (context.getsSms()) Step.SMS else Step.YOU) { why ->
                    busy = false
                    notices.problem("The example couldn't be removed. This phone's storage may be full.", why)
                }
            },
            onDismiss = { asking = false },
        )
    }
}

/** On to the first start's own steps: hello has been said. */
private fun HisabApplication.leaveExample(next: Step, onProblem: (String?) -> Unit) {
    scope.launch(Dispatchers.Main) {
        try {
            startOver { Welcoming.of(this@leaveExample).begin(next) }
        } catch (e: SQLiteException) {
            Welcoming.of(this@leaveExample).done()
            onProblem(e.message)
        }
    }
}
