package io.github.fr_ost.hisab.ui.about

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.theme.Hisab

@Composable
fun PrivacyScreen() = Page("Privacy policy") { item { PrivacyText() } }

/** The same text over whatever is open (the explanation before SMS is read). */
@Composable
fun PrivacySheet(onClose: () -> Unit) = HSheet("Privacy policy", onClose) { PrivacyText() }

/** The policy as it is written in Policy.kt and docs/privacy-android.md. */
@Composable
fun PrivacyText() {
    val c = Hisab.colors
    val context = LocalContext.current
    val notices = LocalNotices.current
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                Lines(Policy.OPENING)
                Policy.SECTIONS.forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(section.title, style = Hisab.type.section, color = c.text, modifier = Modifier.semantics { heading() })
                        Lines(section.lines)
                    }
                }
                Text("Last updated: ${Policy.UPDATED}.", style = Hisab.type.small, color = c.textTertiary)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HButton("Open the policy on the web", dropUnlessResumed {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Policy.ADDRESS.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    notices.problem("This phone has no app that opens web pages.", "The policy is at ${Policy.ADDRESS}")
                }
            }, kind = ButtonKind.SECONDARY, icon = Lucide.ExternalLink)
            SelectionContainer { Text(Policy.ADDRESS.removePrefix("https://"), style = Hisab.type.small, color = c.textTertiary) }
        }
    }
}

/** Paragraphs, and the items of a list ("- …"). */
@Composable
private fun Lines(lines: List<String>) {
    val c = Hisab.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lines.forEach { line ->
            val text = remember(line, c) { strong(line.removePrefix("- "), c.text) }
            if (line.startsWith("- ")) {
                Row {
                    Text("•", style = Hisab.type.body, color = c.textTertiary, modifier = Modifier.padding(start = 2.dp, end = 10.dp))
                    Text(text, style = Hisab.type.body, color = c.textSecondary)
                }
            } else {
                Text(text, style = Hisab.type.body, color = c.textSecondary)
            }
        }
    }
}

/** The words between ** stand out. */
private fun strong(line: String, color: Color): AnnotatedString = buildAnnotatedString {
    line.split("**").forEachIndexed { index, part ->
        if (index % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = color)) { append(part) } else append(part)
    }
}
