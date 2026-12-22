package io.github.fr_ost.hisab.ui.kit

import android.os.Build
import android.view.ViewGroup
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * The keyboard opens on a tap, never by itself. Before Android 9 a window
 * always gives the focus to something, though: to its first field when it
 * opens, and again whenever another field lets go of it. Here the frame
 * around the page takes it instead.
 */
fun Window.leaveFieldsAlone() {
    if (Build.VERSION.SDK_INT >= 28) return
    decorView.findViewById<ViewGroup>(android.R.id.content)?.run {
        isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        defaultFocusHighlightEnabled = false
    }
}

/** The same for the window of its own that a sheet or a dialog has. */
@Composable
internal fun FieldsLeftAlone() {
    val view = LocalView.current
    DisposableEffect(view) {
        (view.parent as? DialogWindowProvider)?.window?.leaveFieldsAlone()
        onDispose {}
    }
}
