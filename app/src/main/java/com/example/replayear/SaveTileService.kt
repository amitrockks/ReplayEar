package com.example.replayear

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.annotation.SuppressLint

/**
 * Quick Settings tile.
 * - While listening: tapping the tile saves the last clip.
 * - While stopped: tapping opens the app, because Android only lets the mic start
 *   from a visible app, and the user presses "Start listening" there.
 */
class SaveTileService : TileService() {

    override fun onStartListening() {
        refresh()
    }

    override fun onClick() {
        if (RecorderService.running.value) {
            try {
                startService(
                    Intent(this, RecorderService::class.java)
                        .setAction(RecorderService.ACTION_SAVE)
                )
            } catch (_: Exception) {
                // Service could not be reached; nothing to save.
            }
        } else {
            openApp()
        }
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val on = RecorderService.running.value
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Save last clip"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (on) "Tap to save" else "Off - tap to open"
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_mic)
        tile.updateTile()
    }
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
