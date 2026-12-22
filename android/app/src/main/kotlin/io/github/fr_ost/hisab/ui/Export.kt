package io.github.fr_ost.hisab.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.data.Files
import io.github.fr_ost.hisab.ui.entry.chipRows
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.ButtonKind
import io.github.fr_ost.hisab.ui.kit.HButton
import io.github.fr_ost.hisab.ui.kit.HCard
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.IconBadge
import io.github.fr_ost.hisab.ui.kit.LocalNotices
import io.github.fr_ost.hisab.ui.theme.Hisab
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file made of what is on the screen. `type` is one of `Files`' types; `write` runs away from the main thread. */
class ExportFile(val name: String, val type: String, val title: String, val hint: String, val icon: ImageVector, val write: (File) -> Unit)

/** "Where to?" for a file with a name and a type. */
object CreateFile : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.second).putExtra(Intent.EXTRA_TITLE, input.first)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data?.takeIf { resultCode == Activity.RESULT_OK }
}

/**
 * What can be taken out of Hisab as a file: each can be saved where the
 * person likes or handed to another app, and a PDF printed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportSheet(title: String, files: List<ExportFile>, onClose: () -> Unit, subtitle: String? = null) {
    val app = LocalApp.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val notices = LocalNotices.current
    var saving by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    /** Make the file and use it. It goes on when this sheet is closed meanwhile: a file is never left half written. */
    fun make(file: ExportFile, use: suspend (File) -> Unit) {
        if (busy != null) return
        busy = file.name
        app.scope.launch(Dispatchers.Main) {
            try {
                use(withContext(Dispatchers.IO) { Files.make(app, file.name, file.write) })
            } catch (_: ActivityNotFoundException) {
                notices.problem("No app on this phone can take this file.")
            } catch (e: Exception) {
                notices.problem("The file couldn't be made.", e.message)
            } finally {
                busy = null
            }
        }
    }

    HSheet(title, onClose, subtitle = subtitle) { close ->
        val save = rememberLauncherForActivityResult(CreateFile) { uri ->
            // By its type: the name can carry the day, which may be another one by now.
            val file = files.firstOrNull { it.type == saving }
            saving = null
            if (uri != null && file != null) {
                make(file) { made ->
                    withContext(Dispatchers.IO) { Files.saveNew(app, uri, made.readBytes()) }
                    notices.show("Saved ${file.name}")
                }
                close()
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            files.forEach { file ->
                HCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(file.icon, Hisab.colors.palette("blue"))
                        Spacer(Modifier.width(13.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.title, style = Hisab.type.bodyStrong, color = Hisab.colors.text)
                            Text(file.hint, style = Hisab.type.small, color = Hisab.colors.textTertiary)
                        }
                    }
                    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = chipRows()) {
                        HButton("Save", {
                            saving = file.type
                            app.lock.expectReturn()
                            try {
                                save.launch(file.name to file.type)
                            } catch (_: ActivityNotFoundException) {
                                notices.problem("This phone has no app for choosing where to save.")
                            }
                        }, kind = ButtonKind.SECONDARY, icon = Lucide.Download, compact = true, enabled = busy == null)
                        HButton("Share", {
                            make(file) { made ->
                                app.lock.expectReturn()
                                context.startActivity(Files.shareIntent(app, made, file.type).apply { if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                            }
                        }, kind = ButtonKind.SECONDARY, icon = Lucide.Share2, compact = true, enabled = busy == null, busy = busy == file.name)
                        if (file.type == Files.PDF && activity != null) {
                            HButton("Print", {
                                make(file) { made ->
                                    app.lock.expectReturn()
                                    activity.getSystemService(PrintManager::class.java)?.print(file.name, PrintPdf(made), null)
                                }
                            }, kind = ButtonKind.SECONDARY, icon = Lucide.Printer, compact = true, enabled = busy == null)
                        }
                    }
                }
            }
        }
    }
}

/** Hands a finished PDF to Android's printing. */
private class PrintPdf(private val file: File) : PrintDocumentAdapter() {
    override fun onLayout(before: PrintAttributes?, now: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
        if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build()
        callback.onLayoutFinished(info, before != now)
    }

    override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
        try {
            FileInputStream(file).use { from -> FileOutputStream(destination.fileDescriptor).use { from.copyTo(it) } }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            callback.onWriteFailed(e.message)
        }
    }
}
