package io.github.fr_ost.hisab.phone

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.fr_ost.hisab.MainActivity

/** "New transaction" among the phone's quick settings. */
class QuickTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val open = MainActivity.intent(this, "new")
        val start = Runnable {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        if (isLocked) unlockAndRun(start) else start.run()
    }
}
