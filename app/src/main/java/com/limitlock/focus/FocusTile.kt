package com.limitlock.focus

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.limitlock.MainActivity
import com.limitlock.core.fmtDur

/**
 * "Focus" in the Quick Settings panel. Tapping it opens LimitLock straight to the focus picker,
 * or to the home screen with the countdown when focus is already on. The tile never ends focus:
 * that has to stay as hard as it is in the app.
 */
class FocusTile : TileService() {

    override fun onStartListening() = show()

    // The PendingIntent form only exists from Android 14; older phones need the Intent form.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val open = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_FOCUS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(open)
        }
    }

    private fun show() {
        val tile = qsTile ?: return
        val left = Focus.remaining(this)
        tile.state = if (left > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Focus"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (left > 0) "${fmtDur(left)} left" else "Off"
        tile.updateTile()
    }

    companion object {
        /** Ask Android to redraw the tile, e.g. right after focus starts or is undone. */
        fun refresh(ctx: Context) {
            runCatching { requestListeningState(ctx, ComponentName(ctx, FocusTile::class.java)) }
        }
    }
}
