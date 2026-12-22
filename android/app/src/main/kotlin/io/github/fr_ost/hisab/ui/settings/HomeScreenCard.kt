package io.github.fr_ost.hisab.ui.settings

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.R
import io.github.fr_ost.hisab.phone.HomeWidget
import io.github.fr_ost.hisab.phone.QuickTile
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.CardTitle
import io.github.fr_ost.hisab.ui.kit.Gap
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.kit.NoticeKind
import io.github.fr_ost.hisab.ui.kit.Notices
import io.github.fr_ost.hisab.ui.theme.Hisab

/** Hisab outside the app: its widget, and its button among the quick settings. Android puts them there itself where it can; otherwise it says how. */
@Composable
fun HomeScreenCard() {
    val context = LocalContext.current
    val notices = LocalNotices.current
    val widgets = remember { AppWidgetManager.getInstance(context) }
    HCard {
        CardTitle("On your home screen", "Without opening Hisab first.")
        Gap(16)
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (widgets?.isRequestPinAppWidgetSupported == true) {
                Place(Lucide.LayoutGrid, "blue", "Widget", "Your balance, this month's spending, and a button for a new transaction.") {
                    HButton(
                        "Add the widget",
                        { if (!widgets.requestPinAppWidget(ComponentName(context, HomeWidget::class.java), null, null)) notices.problem("Your home screen didn't take it.", "Hold an empty place there, tap Widgets and choose Hisab.") },
                        kind = ButtonKind.SECONDARY,
                        compact = true,
                    )
                }
            } else {
                Place(Lucide.LayoutGrid, "blue", "Widget", "Your balance, this month's spending, and a button for a new transaction. To add it, hold an empty place on the home screen, tap Widgets and choose Hisab.")
            }
            if (Build.VERSION.SDK_INT >= 33) {
                Place(Lucide.Zap, "amber", "Quick settings", "A button for a new transaction where the torch and Wi-Fi are, when you pull down from the top.") {
                    HButton("Add the button", { addTile(context, notices) }, kind = ButtonKind.SECONDARY, compact = true)
                }
            } else {
                Place(Lucide.Zap, "amber", "Quick settings", "A button for a new transaction where the torch and Wi-Fi are. Pull down from the top twice, tap the pencil, and drag “${stringResource(R.string.new_entry)}” up to the others.")
            }
        }
    }
}

/** Android asks the person itself, and says so when it is there now; not when it was there before. */
@RequiresApi(33)
private fun addTile(context: Context, notices: Notices) {
    context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
        ComponentName(context, QuickTile::class.java),
        context.getString(R.string.new_entry),
        Icon.createWithResource(context, R.drawable.ic_add),
        context.mainExecutor,
    ) { answer ->
        when (answer) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> notices.show("The button is there already.", "Pull down from the top to see it.", NoticeKind.INFO)
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED, StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
            else -> notices.problem("Android didn't add the button.", "Pull down from the top twice, tap the pencil, and drag it up from there.")
        }
    }
}

@Composable
private fun Place(icon: ImageVector, color: String, title: String, text: String, action: (@Composable () -> Unit)? = null) {
    val c = Hisab.colors
    Row(Modifier.fillMaxWidth()) {
        IconBadge(icon, c.palette(color))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Hisab.type.bodyStrong, color = c.text)
            Text(text, style = Hisab.type.small, color = c.textTertiary)
            if (action != null) Column(Modifier.padding(top = 6.dp)) { action() }
        }
    }
}
