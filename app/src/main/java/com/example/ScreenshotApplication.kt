package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import com.example.data.AppDatabase
import com.example.data.MonitorEngineMode
import com.example.data.ScreenshotRepository
import com.example.data.ThumbnailCache
import com.example.data.UserPreferences
import com.example.service.ZeroBatteryEngine

class ScreenshotApplication : Application() {

    val database: AppDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppDatabase.getDatabase(this)
    }

    val repository: ScreenshotRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ScreenshotRepository(database.screenshotDao(), database.logDao())
    }

    val userPreferences: UserPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UserPreferences(this)
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        // Ensure Zero-Battery OS watcher is armed automatically if enabled
        val settings = userPreferences.settings.value
        if (settings.monitorArmed && settings.engineMode == MonitorEngineMode.ZERO_BATTERY) {
            ZeroBatteryEngine.armZeroBatteryWatcher(this)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            ThumbnailCache.clear()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) {
            ThumbnailCache.trimToSize(1024)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        ThumbnailCache.clear()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val serviceChannel = NotificationChannel(
                CHANNEL_SERVICE,
                "Screenshot Monitor Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active only when Turbo Instant mode is enabled."
                setShowBadge(false)
            }

            val alertChannel = NotificationChannel(
                CHANNEL_ALERT,
                "Screenshot Capture Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Quick actions when a screenshot is captured."
                enableVibration(false)
                setShowBadge(true)
            }

            notificationManager.createNotificationChannel(serviceChannel)
            notificationManager.createNotificationChannel(alertChannel)
        }
    }

    companion object {
        const val CHANNEL_SERVICE = "screenshot_monitor_service_channel"
        const val CHANNEL_ALERT = "screenshot_deletion_alert_channel"
    }
}
