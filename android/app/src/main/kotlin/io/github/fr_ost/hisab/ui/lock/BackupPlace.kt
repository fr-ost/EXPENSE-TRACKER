package io.github.fr_ost.hisab.ui.lock

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.CreateFile
import io.github.fr_ost.hisab.ui.LocalApp
import io.github.fr_ost.hisab.ui.kit.LocalNotices

/** Has the person choose a file with Android's picker; from then on Hisab writes the backup there after every change (Backups). */
@Composable
internal fun rememberBackupPlace(): () -> Unit {
    val app = LocalApp.current
    val notices = LocalNotices.current
    val picker = rememberLauncherForActivityResult(CreateFile) { uri -> if (uri != null) app.backups.choose(uri, isFolder = false) }
    return {
        app.lock.expectReturn()
        try {
            picker.launch(Backups.FILE_NAME to Files.JSON)
        } catch (_: ActivityNotFoundException) {
            notices.problem("This phone has no app for choosing where to save.")
        }
    }
}
