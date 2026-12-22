package io.github.fr_ost.hisab.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.core.Money
import io.github.fr_ost.hisab.core.NumberFormat
import io.github.fr_ost.hisab.ui.kit.Segmented
import io.github.fr_ost.hisab.ui.theme.Hisab

/** How large numbers are written, chosen by looking at one. */
@Composable
fun NumberFormatInput(format: NumberFormat, currency: String, modifier: Modifier = Modifier, onChange: (NumberFormat) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Number format", style = Hisab.type.label, color = Hisab.colors.text)
        Segmented(NumberFormat.entries, format, { if (it == NumberFormat.SOUTH_ASIAN) "1,00,000" else "100,000" }, onChange)
        Text(
            (if (format == NumberFormat.SOUTH_ASIAN) "Lakh and crore: " else "Thousands and millions: ") + Money.format(12_50_000_00, currency, format),
            style = Hisab.type.small, color = Hisab.colors.textTertiary,
        )
    }
}
