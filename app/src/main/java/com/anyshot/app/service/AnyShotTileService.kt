package com.anyshot.app.service

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.MonitorEngineMode

/**
 * Android Quick Settings Tile allowing 1-tap Pause / Resume of AnyShot screenshot monitoring.
 */
class AnyShotTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? ScreenshotApplication ?: return
        val settings = app.userPreferences.settings.value
        val nextArmed = !settings.monitorArmed
        app.userPreferences.setMonitorArmed(nextArmed)

        if (nextArmed) {
            if (settings.engineMode == MonitorEngineMode.ZERO_BATTERY) {
                ZeroBatteryEngine.armZeroBatteryWatcher(applicationContext)
            } else {
                val startIntent = Intent(applicationContext, ScreenshotMonitorService::class.java).apply {
                    action = ScreenshotMonitorService.ACTION_START
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching { startForegroundService(startIntent) }
                } else {
                    runCatching { startService(startIntent) }
                }
            }
        } else {
            ZeroBatteryEngine.disarmZeroBatteryWatcher(applicationContext)
            val stopIntent = Intent(applicationContext, ScreenshotMonitorService::class.java).apply {
                action = ScreenshotMonitorService.ACTION_STOP
            }
            runCatching { startService(stopIntent) }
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
            tile.subtitle = if (armed) "Monitoring" else "Paused"
        }
        tile.updateTile()
    }
}
