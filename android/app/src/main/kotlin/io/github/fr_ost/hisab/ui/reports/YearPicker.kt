package io.github.fr_ost.hisab.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HIconButton
import io.github.fr_ost.hisab.ui.theme.Hisab

private const val YEARS = 12

/** Twelve years to jump to, and the ones before them: the month picker's twin for a year's report. */
@Composable
internal fun YearPicker(selected: Int, latest: Int, earliest: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val c = Hisab.colors
    // The last year of the twelve on show.
    var last by rememberSaveable { mutableIntStateOf(latest - (latest - selected) / YEARS * YEARS) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { HButton("Cancel", onDismiss, kind = ButtonKind.GHOST, compact = true) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HIconButton(Lucide.ChevronLeft, "Earlier years", { last -= YEARS }, enabled = last - YEARS >= earliest)
                Text("${last - YEARS + 1}–$last", style = Hisab.type.heading, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                HIconButton(Lucide.ChevronRight, "Later years", { last += YEARS }, enabled = last < latest)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (last - YEARS + 1..last).chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { year ->
                            val on = year == selected
                            if (year < earliest) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(Hisab.control)
                                        .background(if (on) c.ink else c.surfaceMuted)
                                        .then(if (year == latest && !on) Modifier.border(1.dp, c.accent, Hisab.control) else Modifier)
                                        .selectable(selected = on, role = Role.RadioButton) { onPick(year) }
                                        .heightIn(min = 46.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text("$year", style = Hisab.type.bodyStrong, color = if (on) c.onInk else c.text) }
                            }
                        }
                    }
                }
            }
        },
        containerColor = c.surface,
        shape = Hisab.card,
    )
}
