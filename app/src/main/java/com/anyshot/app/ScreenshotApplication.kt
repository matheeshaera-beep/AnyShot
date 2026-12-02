package com.anyshot.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.anyshot.app.data.AppDatabase
import com.anyshot.app.data.ScreenshotRepository
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.service.ZeroBatteryEngine
import com.anyshot.rust.PrivilegeBridge
import rikka.shizuku.Shizuku
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ScreenshotApplication : Application(), ImageLoaderFactory {

    private val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        PrivilegeBridge.onShizukuBinderReceived()
    }

    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        PrivilegeBridge.onShizukuBinderDead()
    }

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

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCachePolicy(CachePolicy.DISABLED)
            .crossfade(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        runCatching {
            // ShizukuProvider runs in this same main process and delivers the binder automatically;
            // only register sticky/dead listeners here (calling requestBinderForNonProviderProcess
            // in the provider process causes duplicate concurrent binder delivery).
            Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
            Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
        }

        appScope.launch {
            repository.ensureDefaultCollections()
        }

        if (userPreferences.settings.value.monitorArmed) {
            ZeroBatteryEngine.armZeroBatteryWatcher(this)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            runCatching { imageLoader.memoryCache?.clear() }
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            runCatching { imageLoader.memoryCache?.trimMemory(level) }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { imageLoader.memoryCache?.clear() }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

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

            nm.createNotificationChannel(alertChannel)
            nm.createNotificationChannel(reminderChannel)
        }
    }

    companion object {
        const val CHANNEL_ALERT = "anyshot_alert_channel"
        const val CHANNEL_REMINDER = "anyshot_reminder_channel"
    }
}
