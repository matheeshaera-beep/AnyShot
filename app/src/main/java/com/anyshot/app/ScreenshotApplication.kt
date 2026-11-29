package com.anyshot.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import com.anyshot.app.data.AppDatabase
import com.anyshot.app.data.MonitorEngineMode
import com.anyshot.app.data.ScreenshotRepository
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.service.ZeroBatteryEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ScreenshotApplication : Application() {

    private val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    val database: AppDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppDatabase.getDatabase(this)
    }

    val repository: ScreenshotRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ScreenshotRepository(
            screenshotDao = database.screenshotDao(),
            collectionDao = database.collectionDao(),
            appRuleDao = database.appRuleDao()
        )
    }

    val userPreferences: UserPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UserPreferences(this)
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        appScope.launch {
            repository.ensureDefaultCollections()
        }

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
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val serviceChannel = NotificationChannel(
                CHANNEL_SERVICE,
                "Turbo Monitor",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }

            val alertChannel = NotificationChannel(
                CHANNEL_ALERT,
                "Screenshot Actions",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(false)
                setShowBadge(true)
            }

            val reminderChannel = NotificationChannel(
                CHANNEL_REMINDER,
                "Screenshot Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setShowBadge(true)
            }

            nm.createNotificationChannel(serviceChannel)
            nm.createNotificationChannel(alertChannel)
            nm.createNotificationChannel(reminderChannel)
        }
    }

    companion object {
        const val CHANNEL_SERVICE = "anyshot_monitor_service_channel"
        const val CHANNEL_ALERT = "anyshot_alert_channel"
        const val CHANNEL_REMINDER = "anyshot_reminder_channel"
    }
}
