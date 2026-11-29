package com.anyshot.app.service

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.anyshot.app.ScreenshotApplication

/**
 * Android Quick Settings Tile allowing 1-tap Pause / Resume of AnyShot auto-capture.
 */
class AnyShotTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? ScreenshotApplication ?: return
        val nextArmed = !app.userPreferences.settings.value.monitorArmed
        app.userPreferences.setMonitorArmed(nextArmed)

        if (nextArmed) {
            ZeroBatteryEngine.armZeroBatteryWatcher(applicationContext)
        } else {
            ZeroBatteryEngine.disarmZeroBatteryWatcher(applicationContext)
            runCatching {
                startService(
                    Intent(applicationContext, ScreenshotMonitorService::class.java).apply {
                        action = ScreenshotMonitorService.ACTION_STOP
                    }
                )
            }
        }
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val app = application as? ScreenshotApplication ?: return
        val armed = app.userPreferences.settings.value.monitorArmed
        tile.state = if (armed) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "AnyShot"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (armed) "Active" else "Paused"
        }
        tile.updateTile()
    }
}
