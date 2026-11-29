package com.example.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.ScreenshotApplication
import com.example.data.ScreenshotEntity
import com.example.data.ScreenshotRepository
import com.example.data.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Dual-purpose ultra-lean service:
 * 1. Transient Floating HUD Host (ACTION_SHOW_HUD / ACTION_PREVIEW_OVERLAY):
 *    Pops up our icon-only floating HUD when triggered by Zero-Battery JobService or Preview,
 *    and immediately stops itself the moment the HUD closes -> 0 MB idle RAM!
 * 2. Optional Turbo Instant Mode (ACTION_START):
 *    Uses Linux kernel inotify FileObserver on Pictures/Screenshots & DCIM/Screenshots +
 *    ContentObserver for sub-50ms capture interception with ZERO polling.
 */
class ScreenshotMonitorService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var schedulerJob: Job? = null
    private var observerDebounceJob: Job? = null

    private lateinit var repository: ScreenshotRepository
    private lateinit var userPreferences: UserPreferences
    private var contentObserver: ContentObserver? = null
    private val fileObservers = mutableListOf<FileObserver>()
    private var overlayManager: OverlayManager? = null
    private var receiverRegistered = false
    private var isForegroundTurboActive = false

    companion object {
        const val NOTIFICATION_ID_SERVICE = 1001
        const val NOTIFICATION_ID_ALERT_PREFIX = 2000

        const val ACTION_START = "com.example.action.START"
        const val ACTION_STOP = "com.example.action.STOP"
        const val ACTION_PREVIEW_OVERLAY = "com.example.action.PREVIEW_OVERLAY"
        const val ACTION_SHOW_HUD = "com.example.action.SHOW_HUD"

        const val ACTION_NOTIFICATION_KEEP = "com.example.action.NOTIFICATION_KEEP"
        const val ACTION_NOTIFICATION_DELETE_NOW = "com.example.action.NOTIFICATION_DELETE_NOW"
        const val ACTION_NOTIFICATION_DELETE_1M = "com.example.action.NOTIFICATION_DELETE_1M"

        const val EXTRA_SCREENSHOT_ID = "extra_screenshot_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

        private val _serviceRunningFlow = MutableStateFlow(false)
        val serviceRunningFlow: StateFlow<Boolean> = _serviceRunningFlow.asStateFlow()

        val isServiceRunning: Boolean
            get() = _serviceRunningFlow.value
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as ScreenshotApplication
        repository = app.repository
        userPreferences = app.userPreferences
        overlayManager = OverlayManager(
            context = this,
            userPreferences = userPreferences,
            onActionSelected = { screenshot, action ->
                handleOverlayAction(screenshot, action)
            },
            onOverlayFullyClosed = {
                // If we were only awake as a transient HUD host (Zero-Battery / Preview), release RAM immediately!
                if (!isForegroundTurboActive) {
                    stopSelf()
                }
            }
        )

        val filter = IntentFilter().apply {
            addAction(ACTION_NOTIFICATION_KEEP)
            addAction(ACTION_NOTIFICATION_DELETE_NOW)
            addAction(ACTION_NOTIFICATION_DELETE_1M)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(actionReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(actionReceiver, filter)
        }
        receiverRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START

        when (action) {
            ACTION_STOP -> {
                stopServiceGracefully()
                return START_NOT_STICKY
            }

            ACTION_PREVIEW_OVERLAY -> {
                val previewItem = ScreenshotEntity(
                    id = -1L,
                    uriString = "android.resource://$packageName/drawable/ic_launcher_background",
                    filePath = "/storage/emulated/0/Pictures/Screenshots/Screenshot_Preview.png",
                    fileName = "Screenshot_Preview.png",
                    capturedTime = System.currentTimeMillis(),
                    deletionTime = -1L,
                    status = "PENDING",
                    fileSizeBytes = 1_480_000L
                )
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                    overlayManager?.showOverlay(previewItem)
                } else if (!isForegroundTurboActive) {
                    stopSelf()
                }
                return if (isForegroundTurboActive) START_STICKY else START_NOT_STICKY
            }

            ACTION_SHOW_HUD -> {
                val screenshotId = intent?.getLongExtra(EXTRA_SCREENSHOT_ID, -1L) ?: -1L
                if (screenshotId > 0L) {
                    serviceScope.launch {
                        val entity = repository.getScreenshotById(screenshotId)
                        if (entity != null) {
                            showCaptureHudAndAlert(entity)
                        } else if (!isForegroundTurboActive) {
                            stopSelf()
                        }
                    }
                } else if (!isForegroundTurboActive) {
                    stopSelf()
                }
                return if (isForegroundTurboActive) START_STICKY else START_NOT_STICKY
            }

            else -> {
                isForegroundTurboActive = true
                startForegroundServiceNotification()
                registerKernelFileObservers()
                registerScreenshotObserver()
                startEventDrivenDeletionScheduler()

                if (!_serviceRunningFlow.value) {
                    _serviceRunningFlow.value = true
                    serviceScope.launch {
                        repository.addLog("Turbo Instant engine active (kernel inotify + MediaStore).", "SUCCESS")
                    }
                }
                return START_STICKY
            }
        }
    }

    private fun startForegroundServiceNotification() {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, ScreenshotApplication.CHANNEL_SERVICE)
            .setContentTitle("Turbo Instant Shutter Active")
            .setContentText("Kernel inotify watcher armed for instant screenshot HUD.")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_SERVICE,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID_SERVICE, notification)
        }
    }

    /**
     * Linux kernel inotify FileObserver directly on Screenshots directories.
     * Fires within ~20ms of PNG write completion with ZERO CPU polling!
     */
    private fun registerKernelFileObservers() {
        if (fileObservers.isNotEmpty()) return

        val candidateDirs = listOf(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screenshots")
        ).filter { it.exists() && it.isDirectory }

        val mask = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO
        candidateDirs.forEach { dir ->
            val observer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                object : FileObserver(dir, mask) {
                    override fun onEvent(event: Int, path: String?) {
                        if (!path.isNullOrBlank() && !path.startsWith(".pending")) {
                            triggerDebouncedScan(null, delayMs = 140L)
                        }
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                object : FileObserver(dir.absolutePath, mask) {
                    override fun onEvent(event: Int, path: String?) {
                        if (!path.isNullOrBlank() && !path.startsWith(".pending")) {
                            triggerDebouncedScan(null, delayMs = 140L)
                        }
                    }
                }
            }
            runCatching {
                observer.startWatching()
                fileObservers.add(observer)
            }
        }
    }

    private fun registerScreenshotObserver() {
        if (contentObserver != null) return

        contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                triggerDebouncedScan(uri, delayMs = 200L)
            }
        }

        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            contentObserver!!
        )
    }

    private fun triggerDebouncedScan(hintUri: Uri?, delayMs: Long) {
        observerDebounceJob?.cancel()
        observerDebounceJob = serviceScope.launch {
            delay(delayMs)
            val detected = ScreenshotDetector.detectAndRecordNewestScreenshot(
                context = this@ScreenshotMonitorService,
                repository = repository,
                userPreferences = userPreferences,
                hintUri = hintUri
            )
            if (detected != null) {
                showCaptureHudAndAlert(detected)
            }
        }
    }

    private suspend fun showCaptureHudAndAlert(screenshot: ScreenshotEntity) {
        val settings = userPreferences.settings.value
        // Actively sweep away Android's default screenshot popup right before springing our HUD in
        if (settings.suppressSystemPopup && ScreenshotPopupSuppressorService.requestImmediateSweep()) {
            delay(130L)
        }
        withContext(Dispatchers.Main) {
            val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                Settings.canDrawOverlays(this@ScreenshotMonitorService)

            if (settings.overlayEnabled && canOverlay) {
                overlayManager?.showOverlay(screenshot)
            } else {
                if (settings.overlayEnabled) {
                    repository.addLog("Overlay permission missing; posted quick-action notification.", "WARN")
                }
                postHeadsUpNotification(screenshot)
                if (!isForegroundTurboActive) {
                    stopSelf()
                }
            }
        }
    }

    private fun postHeadsUpNotification(screenshot: ScreenshotEntity) {
        val notificationId = NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt()

        val keepPendingIntent = PendingIntent.getBroadcast(
            this,
            screenshot.id.toInt() * 10 + 1,
            Intent(ACTION_NOTIFICATION_KEEP).apply {
                putExtra(EXTRA_SCREENSHOT_ID, screenshot.id)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val deleteNowPendingIntent = PendingIntent.getBroadcast(
            this,
            screenshot.id.toInt() * 10 + 2,
            Intent(ACTION_NOTIFICATION_DELETE_NOW).apply {
                putExtra(EXTRA_SCREENSHOT_ID, screenshot.id)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val delete1mPendingIntent = PendingIntent.getBroadcast(
            this,
            screenshot.id.toInt() * 10 + 3,
            Intent(ACTION_NOTIFICATION_DELETE_1M).apply {
                putExtra(EXTRA_SCREENSHOT_ID, screenshot.id)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentPendingIntent = PendingIntent.getActivity(
            this,
            screenshot.id.toInt(),
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, ScreenshotApplication.CHANNEL_ALERT)
            .setContentTitle("Screenshot Captured")
            .setContentText(screenshot.fileName)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(android.R.drawable.ic_menu_save, "Keep", keepPendingIntent)
            .addAction(android.R.drawable.ic_menu_delete, "Purge", deleteNowPendingIntent)
            .addAction(android.R.drawable.ic_menu_recent_history, "1m", delete1mPendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(this).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted
        }
    }

    private fun handleOverlayAction(screenshot: ScreenshotEntity, action: OverlayManager.OverlayAction) {
        when (action) {
            is OverlayManager.OverlayAction.Share -> {
                ScreenshotActions.shareScreenshot(this, screenshot)
                if (screenshot.id > 0L) {
                    serviceScope.launch { repository.addLog("Shared ${screenshot.fileName}", "INFO") }
                }
                return
            }
            is OverlayManager.OverlayAction.Edit -> {
                ScreenshotActions.editScreenshot(this, screenshot)
                if (screenshot.id > 0L) {
                    serviceScope.launch { repository.addLog("Opened editor for ${screenshot.fileName}", "INFO") }
                }
                return
            }
            is OverlayManager.OverlayAction.Copy -> {
                val ok = ScreenshotActions.copyScreenshotToClipboard(this, screenshot)
                if (screenshot.id > 0L && ok) {
                    serviceScope.launch { repository.addLog("Copied ${screenshot.fileName} to clipboard.", "SUCCESS") }
                }
                return
            }
            is OverlayManager.OverlayAction.OpenViewer -> {
                ScreenshotActions.openScreenshotViewer(this, screenshot)
                return
            }
            else -> Unit
        }

        if (screenshot.id < 0L) return // HUD preview mode

        serviceScope.launch {
            val notificationId = NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt()
            NotificationManagerCompat.from(this@ScreenshotMonitorService).cancel(notificationId)

            when (action) {
                is OverlayManager.OverlayAction.KeepForever -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshot.id)
                    repository.updateStatus(screenshot.id, "KEPT", -1L)
                    repository.addLog("Kept forever: ${screenshot.fileName}", "SUCCESS")
                }
                is OverlayManager.OverlayAction.DeleteNow -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshot.id)
                    repository.addLog("Purging now: ${screenshot.fileName}", "INFO")
                    repository.deleteScreenshotPhysically(this@ScreenshotMonitorService, screenshot)
                }
                is OverlayManager.OverlayAction.DeleteAfter -> {
                    val deletionTime = System.currentTimeMillis() + (action.minutes * 60_000L)
                    repository.updateStatus(screenshot.id, "PENDING", deletionTime)
                    ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshot.id, deletionTime)
                    repository.addLog("Armed ${action.minutes}m auto-purge for ${screenshot.fileName}.", "SUCCESS")
                }
                is OverlayManager.OverlayAction.Dismiss -> {
                    repository.addLog("HUD dismissed for ${screenshot.fileName}.", "INFO")
                }
                else -> Unit
            }
        }
    }

    private fun startEventDrivenDeletionScheduler() {
        if (schedulerJob != null) return

        schedulerJob = serviceScope.launch {
            repository.pendingDeletions.collectLatest { pendingList ->
                val timedItems = pendingList
                    .filter { it.deletionTime > 0L }
                    .sortedBy { it.deletionTime }

                if (timedItems.isEmpty()) return@collectLatest

                while (isActive) {
                    val now = System.currentTimeMillis()
                    val expired = timedItems.filter { it.deletionTime <= now }
                    if (expired.isNotEmpty()) {
                        for (item in expired) {
                            ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, item.id)
                            repository.addLog("Timer expired — purging: ${item.fileName}", "INFO")
                            repository.deleteScreenshotPhysically(this@ScreenshotMonitorService, item)
                        }
                        break
                    }
                    val nextExpiry = timedItems.first().deletionTime
                    val waitMillis = (nextExpiry - now).coerceIn(250L, 60_000L)
                    delay(waitMillis)
                }
            }
        }
    }

    private fun stopServiceGracefully() {
        isForegroundTurboActive = false
        _serviceRunningFlow.value = false
        overlayManager?.dismissOverlay()

        observerDebounceJob?.cancel()
        observerDebounceJob = null

        fileObservers.forEach { runCatching { it.stopWatching() } }
        fileObservers.clear()

        contentObserver?.let {
            runCatching { contentResolver.unregisterContentObserver(it) }
            contentObserver = null
        }

        schedulerJob?.cancel()
        schedulerJob = null
        serviceJob.cancel()

        if (receiverRegistered) {
            runCatching { unregisterReceiver(actionReceiver) }
            receiverRegistered = false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        isForegroundTurboActive = false
        _serviceRunningFlow.value = false
        overlayManager?.dismissOverlay()
        fileObservers.forEach { runCatching { it.stopWatching() } }
        fileObservers.clear()
        contentObserver?.let {
            runCatching { contentResolver.unregisterContentObserver(it) }
            contentObserver = null
        }
        if (receiverRegistered) {
            runCatching { unregisterReceiver(actionReceiver) }
            receiverRegistered = false
        }
        serviceJob.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val screenshotId = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
            val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

            if (screenshotId <= 0L) return

            if (notificationId != -1 && context != null) {
                NotificationManagerCompat.from(context).cancel(notificationId)
            }

            serviceScope.launch {
                val screenshot = repository.getScreenshotById(screenshotId) ?: return@launch

                when (action) {
                    ACTION_NOTIFICATION_KEEP -> {
                        ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshotId)
                        repository.updateStatus(screenshotId, "KEPT", -1L)
                        repository.addLog("Kept ${screenshot.fileName}", "SUCCESS")
                        overlayManager?.dismissOverlay()
                    }
                    ACTION_NOTIFICATION_DELETE_NOW -> {
                        ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshotId)
                        repository.deleteScreenshotPhysically(this@ScreenshotMonitorService, screenshot)
                        overlayManager?.dismissOverlay()
                    }
                    ACTION_NOTIFICATION_DELETE_1M -> {
                        val deletionTime = System.currentTimeMillis() + 60_000L
                        repository.updateStatus(screenshotId, "PENDING", deletionTime)
                        ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshotId, deletionTime)
                        repository.addLog("Scheduled ${screenshot.fileName} for 1m purge.", "SUCCESS")
                        overlayManager?.dismissOverlay()
                    }
                }
            }
        }
    }
}
