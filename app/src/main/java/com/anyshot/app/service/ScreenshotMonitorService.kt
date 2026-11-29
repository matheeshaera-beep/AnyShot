package com.anyshot.app.service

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
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.anyshot.app.MainActivity
import com.anyshot.app.R
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ScreenshotRepository
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.ui.editor.EditorActivity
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
 * Lean transient HUD + Pin-to-Screen host service, plus optional Turbo Instant kernel inotify watcher.
 * Self-terminates immediately when both the HUD and Pinned window close in Zero-Battery mode.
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
    private var pinnedOverlay: PinnedScreenshotOverlay? = null
    private var receiverRegistered = false
    private var isForegroundTurboActive = false

    companion object {
        const val NOTIFICATION_ID_SERVICE = 1001
        const val NOTIFICATION_ID_ALERT_PREFIX = 2000

        const val ACTION_START = "com.anyshot.app.action.START"
        const val ACTION_STOP = "com.anyshot.app.action.STOP"
        const val ACTION_PREVIEW_OVERLAY = "com.anyshot.app.action.PREVIEW_OVERLAY"
        const val ACTION_SHOW_HUD = "com.anyshot.app.action.SHOW_HUD"
        const val ACTION_PIN_SCREENSHOT = "com.anyshot.app.action.PIN_SCREENSHOT"

        const val ACTION_NOTIFICATION_KEEP = "com.anyshot.app.action.NOTIFICATION_KEEP"
        const val ACTION_NOTIFICATION_DELETE_NOW = "com.anyshot.app.action.NOTIFICATION_DELETE_NOW"
        const val ACTION_NOTIFICATION_DELETE_1M = "com.anyshot.app.action.NOTIFICATION_DELETE_1M"

        const val EXTRA_SCREENSHOT_ID = "extra_screenshot_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val BURN_AFTER_SHARE_DELAY_MS = 25_000L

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

        pinnedOverlay = PinnedScreenshotOverlay(
            context = this,
            onCloseAndDelete = { shot ->
                if (shot.id > 0L) {
                    serviceScope.launch {
                        val retentionDays = userPreferences.settings.value.trashRetentionDays
                        ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, shot.id)
                        repository.moveToTrash(this@ScreenshotMonitorService, shot, retentionDays)
                        Toast.makeText(
                            this@ScreenshotMonitorService,
                            if (retentionDays > 0) "Pinned shot moved to Trash" else "Pinned shot deleted",
                            Toast.LENGTH_SHORT
                        ).show()
                        maybeStopTransientService()
                    }
                }
            },
            onClosed = { maybeStopTransientService() }
        )

        overlayManager = OverlayManager(
            context = this,
            userPreferences = userPreferences,
            onActionSelected = { screenshot, action ->
                handleOverlayAction(screenshot, action)
            },
            onOverlayFullyClosed = {
                maybeStopTransientService()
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

    private fun maybeStopTransientService() {
        if (!isForegroundTurboActive && pinnedOverlay?.isShowing() != true) {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_START) {
            ACTION_STOP -> {
                stopServiceGracefully()
                return START_NOT_STICKY
            }

            ACTION_PREVIEW_OVERLAY -> {
                val previewItem = ScreenshotEntity(
                    id = -1L,
                    uriString = "",
                    filePath = "",
                    fileName = "Preview.png",
                    capturedTime = System.currentTimeMillis(),
                    deletionTime = -1L,
                    status = "PENDING",
                    fileSizeBytes = 0L
                )
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                    serviceScope.launch {
                        val cols = repository.getAllCollectionsList()
                        overlayManager?.showOverlay(previewItem, cols)
                    }
                } else {
                    maybeStopTransientService()
                }
                return if (isForegroundTurboActive) START_STICKY else START_NOT_STICKY
            }

            ACTION_PIN_SCREENSHOT -> {
                val screenshotId = intent?.getLongExtra(EXTRA_SCREENSHOT_ID, -1L) ?: -1L
                if (screenshotId > 0L && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))) {
                    serviceScope.launch {
                        val entity = repository.getScreenshotById(screenshotId)
                        if (entity != null) {
                            pinnedOverlay?.show(entity)
                        } else {
                            maybeStopTransientService()
                        }
                    }
                } else {
                    maybeStopTransientService()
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
                        } else {
                            maybeStopTransientService()
                        }
                    }
                } else {
                    maybeStopTransientService()
                }
                return if (isForegroundTurboActive) START_STICKY else START_NOT_STICKY
            }

            else -> {
                isForegroundTurboActive = true
                startForegroundServiceNotification()
                registerKernelFileObservers()
                registerScreenshotObserver()
                startEventDrivenDeletionScheduler()
                _serviceRunningFlow.value = true
                return START_STICKY
            }
        }
    }

    private fun startForegroundServiceNotification() {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, ScreenshotApplication.CHANNEL_SERVICE)
            .setContentTitle("AnyShot")
            .setContentText("Turbo instant detection active")
            .setSmallIcon(R.drawable.ic_hud_ocr)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID_SERVICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID_SERVICE, notification)
        }
    }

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
                            triggerDebouncedScan(null, delayMs = 30L)
                        }
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                object : FileObserver(dir.absolutePath, mask) {
                    override fun onEvent(event: Int, path: String?) {
                        if (!path.isNullOrBlank() && !path.startsWith(".pending")) {
                            triggerDebouncedScan(null, delayMs = 30L)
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
                triggerDebouncedScan(uri, delayMs = 50L)
            }
        }

        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            contentObserver!!
        )
    }

    private fun triggerDebouncedScan(hintUri: Uri?, delayMs: Long) {
        val settings = userPreferences.settings.value
        if (settings.suppressSystemPopup && !settings.hudPosition.isVertical) {
            ScreenshotPopupSuppressorService.requestImmediateSweep()
        }
        observerDebounceJob?.cancel()
        observerDebounceJob = serviceScope.launch {
            delay(delayMs)
            val detected = ScreenshotDetector.detectAndRecordNewestScreenshot(
                context = this@ScreenshotMonitorService,
                repository = repository,
                userPreferences = userPreferences,
                hintUri = hintUri
            )
            if (detected != null && detected.shouldShowHud) {
                showCaptureHudAndAlert(detected.entity)
            }
        }
    }

    private suspend fun showCaptureHudAndAlert(screenshot: ScreenshotEntity) {
        val settings = userPreferences.settings.value
        if (settings.suppressSystemPopup && !settings.hudPosition.isVertical) {
            ScreenshotPopupSuppressorService.requestImmediateSweep()
        }
        val collections = withContext(Dispatchers.IO) { repository.getAllCollectionsList() }
        withContext(Dispatchers.Main) {
            val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                Settings.canDrawOverlays(this@ScreenshotMonitorService)

            if (settings.overlayEnabled && canOverlay) {
                overlayManager?.showOverlay(screenshot, collections)
            } else {
                postHeadsUpNotification(screenshot)
                maybeStopTransientService()
            }
        }
    }

    private fun postHeadsUpNotification(screenshot: ScreenshotEntity) {
        val notificationId = NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt()

        fun actionPendingIntent(action: String, reqOffset: Int) = PendingIntent.getBroadcast(
            this,
            screenshot.id.toInt() * 10 + reqOffset,
            Intent(action).apply {
                putExtra(EXTRA_SCREENSHOT_ID, screenshot.id)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentIntent = PendingIntent.getActivity(
            this,
            screenshot.id.toInt(),
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, ScreenshotApplication.CHANNEL_ALERT)
            .setContentTitle("Screenshot Captured")
            .setContentText(screenshot.fileName)
            .setSmallIcon(R.drawable.ic_hud_ocr)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_hud_keep, "Keep", actionPendingIntent(ACTION_NOTIFICATION_KEEP, 1))
            .addAction(R.drawable.ic_hud_delete, "Delete", actionPendingIntent(ACTION_NOTIFICATION_DELETE_NOW, 2))
            .addAction(R.drawable.ic_hud_timer, "1m", actionPendingIntent(ACTION_NOTIFICATION_DELETE_1M, 3))
            .build()

        runCatching { NotificationManagerCompat.from(this).notify(notificationId, notification) }
    }

    private fun handleOverlayAction(screenshot: ScreenshotEntity, action: OverlayManager.OverlayAction) {
        val settings = userPreferences.settings.value

        when (action) {
            is OverlayManager.OverlayAction.RunOcrAndQr -> {
                if (screenshot.id < 0L) {
                    ScreenshotActions.copyTextToClipboard(this, "AnyShot Preview", "Sample OTP: 482910")
                    action.onResult(
                        OverlayManager.OcrOverlayFeedback(true, "Copied OTP · Preview")
                    )
                    return
                }
                serviceScope.launch {
                    val scan = OcrAndBarcodeEngine.scanScreenshot(this@ScreenshotMonitorService, screenshot)
                    if (scan.fullText.isNotBlank()) {
                        repository.updateOcrText(screenshot.id, scan.fullText)
                    }
                    val toCopy = scan.bestClipboardText
                    if (toCopy.isNotBlank()) {
                        ScreenshotActions.copyTextToClipboard(this@ScreenshotMonitorService, "AnyShot OCR", toCopy)
                        if (settings.copyAndBurnEnabled) {
                            repository.moveToTrash(this@ScreenshotMonitorService, screenshot, settings.trashRetentionDays)
                            Toast.makeText(
                                this@ScreenshotMonitorService,
                                "${scan.bestClipboardLabel} copied & burned",
                                Toast.LENGTH_SHORT
                            ).show()
                            action.onResult(
                                OverlayManager.OcrOverlayFeedback(true, scan.bestClipboardLabel, autoBurned = true)
                            )
                        } else {
                            action.onResult(
                                OverlayManager.OcrOverlayFeedback(true, "${scan.bestClipboardLabel} copied")
                            )
                        }
                    } else {
                        val msg = scan.errorMessage ?: "No text or QR found"
                        action.onResult(OverlayManager.OcrOverlayFeedback(false, msg))
                    }
                }
                return
            }

            is OverlayManager.OverlayAction.Share -> {
                if (screenshot.id > 0L && settings.autoDetectPiiBeforeShare) {
                    serviceScope.launch {
                        val scan = OcrAndBarcodeEngine.scanScreenshot(this@ScreenshotMonitorService, screenshot)
                        if (scan.fullText.isNotBlank()) {
                            repository.updateOcrText(screenshot.id, scan.fullText)
                        }
                        val pii = PiiRedactionEngine.detectPiiMatches(scan.fullText)
                        if (pii.isNotEmpty()) {
                            Toast.makeText(
                                this@ScreenshotMonitorService,
                                "${pii.size} sensitive item(s) found — opening Smart Redact",
                                Toast.LENGTH_LONG
                            ).show()
                            ScreenshotActions.openEditor(
                                this@ScreenshotMonitorService,
                                screenshot.id,
                                EditorActivity.MODE_SMART_REDACT
                            )
                        } else {
                            ScreenshotActions.shareScreenshot(
                                this@ScreenshotMonitorService,
                                screenshot,
                                stripExif = settings.stripExifOnShare
                            )
                        }
                    }
                } else {
                    ScreenshotActions.shareScreenshot(this, screenshot, stripExif = settings.stripExifOnShare)
                }
                return
            }

            is OverlayManager.OverlayAction.ShareAndBurn -> {
                val shared = ScreenshotActions.shareScreenshot(this, screenshot, stripExif = settings.stripExifOnShare)
                if (shared || screenshot.id < 0L) {
                    Toast.makeText(this, "Share & Burn: auto-deleting shortly", Toast.LENGTH_SHORT).show()
                }
                if (screenshot.id > 0L) {
                    serviceScope.launch {
                        NotificationManagerCompat.from(this@ScreenshotMonitorService)
                            .cancel(NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt())
                        val burnAt = System.currentTimeMillis() + BURN_AFTER_SHARE_DELAY_MS
                        repository.updateStatus(screenshot.id, "PENDING", burnAt)
                        ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshot.id, burnAt)
                    }
                }
                return
            }

            is OverlayManager.OverlayAction.PinToScreen -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                    pinnedOverlay?.show(screenshot)
                }
                return
            }

            is OverlayManager.OverlayAction.SmartPrivacyBlur -> {
                if (screenshot.id > 0L) {
                    ScreenshotActions.openEditor(this, screenshot.id, EditorActivity.MODE_SMART_REDACT)
                }
                return
            }

            is OverlayManager.OverlayAction.QuickCropMarkup -> {
                if (screenshot.id > 0L) {
                    ScreenshotActions.openEditor(this, screenshot.id, EditorActivity.MODE_CROP_MARKUP)
                }
                return
            }

            is OverlayManager.OverlayAction.CreateNewCollection -> {
                val intent = Intent(this, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_NEW_COLLECTION, true)
                    if (screenshot.id > 0L) putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                runCatching { startActivity(intent) }
                return
            }

            is OverlayManager.OverlayAction.OpenCustomReminder,
            is OverlayManager.OverlayAction.OpenViewer -> {
                if (screenshot.id > 0L) {
                    val intent = Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    runCatching { startActivity(intent) }
                }
                return
            }

            else -> Unit
        }

        if (screenshot.id < 0L) return

        serviceScope.launch {
            NotificationManagerCompat.from(this@ScreenshotMonitorService)
                .cancel(NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt())

            when (action) {
                is OverlayManager.OverlayAction.KeepForever -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshot.id)
                    repository.updateStatus(screenshot.id, "KEPT", -1L)
                    indexOcrLazily(screenshot)
                }
                is OverlayManager.OverlayAction.KeepInCollection -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshot.id)
                    repository.updateStatus(screenshot.id, "KEPT", -1L)
                    repository.updateCollection(screenshot.id, action.collectionId)
                    Toast.makeText(this@ScreenshotMonitorService, "Saved to ${action.collectionName}", Toast.LENGTH_SHORT).show()
                    indexOcrLazily(screenshot)
                }
                is OverlayManager.OverlayAction.SetReminder -> {
                    repository.updateReminder(screenshot.id, action.triggerAtMillis)
                    ZeroBatteryEngine.scheduleReminderAlarm(this@ScreenshotMonitorService, screenshot.id, action.triggerAtMillis)
                    Toast.makeText(this@ScreenshotMonitorService, "Reminder set: ${action.label}", Toast.LENGTH_SHORT).show()
                }
                is OverlayManager.OverlayAction.MoveToTrash -> {
                    val retentionDays = settings.trashRetentionDays
                    repository.moveToTrash(this@ScreenshotMonitorService, screenshot, retentionDays)
                    if (retentionDays > 0) {
                        val purgeAt = System.currentTimeMillis() + retentionDays.toLong() * 86_400_000L
                        ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshot.id, purgeAt)
                    }
                }
                is OverlayManager.OverlayAction.UndoTrash -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshot.id)
                    val refreshed = repository.getScreenshotById(screenshot.id) ?: screenshot
                    repository.restoreFromTrash(
                        context = this@ScreenshotMonitorService,
                        screenshot = refreshed,
                        targetStatus = "PENDING",
                        deletionTime = -1L
                    )
                }
                is OverlayManager.OverlayAction.DeleteAfter -> {
                    val deletionTime = System.currentTimeMillis() + (action.minutes * 60_000L)
                    repository.updateStatus(screenshot.id, "PENDING", deletionTime)
                    ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshot.id, deletionTime)
                }
                else -> Unit
            }
        }
    }

    private fun indexOcrLazily(screenshot: ScreenshotEntity) {
        if (!screenshot.ocrText.isNullOrBlank()) return
        serviceScope.launch(Dispatchers.IO) {
            val scan = OcrAndBarcodeEngine.scanScreenshot(this@ScreenshotMonitorService, screenshot)
            if (scan.fullText.isNotBlank()) {
                repository.updateOcrText(screenshot.id, scan.fullText)
            }
        }
    }

    private fun startEventDrivenDeletionScheduler() {
        if (schedulerJob != null) return

        schedulerJob = serviceScope.launch {
            repository.scheduledDeletions.collectLatest { scheduledList ->
                val timedItems = scheduledList
                    .filter { it.deletionTime > 0L }
                    .sortedBy { it.deletionTime }

                if (timedItems.isEmpty()) return@collectLatest

                while (isActive) {
                    val now = System.currentTimeMillis()
                    val expired = timedItems.filter { it.deletionTime <= now }
                    if (expired.isNotEmpty()) {
                        for (item in expired) {
                            ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, item.id)
                            repository.deleteScreenshotPhysically(this@ScreenshotMonitorService, item)
                        }
                        break
                    }
                    delay((timedItems.first().deletionTime - now).coerceIn(250L, 60_000L))
                }
            }
        }
    }

    private fun stopServiceGracefully() {
        isForegroundTurboActive = false
        _serviceRunningFlow.value = false
        overlayManager?.dismissOverlay()
        pinnedOverlay?.dismiss(notify = false)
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
        pinnedOverlay?.dismiss(notify = false)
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
                        indexOcrLazily(screenshot)
                        overlayManager?.dismissOverlay()
                    }
                    ACTION_NOTIFICATION_DELETE_NOW -> {
                        ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshotId)
                        repository.moveToTrash(
                            this@ScreenshotMonitorService,
                            screenshot,
                            userPreferences.settings.value.trashRetentionDays
                        )
                        overlayManager?.dismissOverlay()
                    }
                    ACTION_NOTIFICATION_DELETE_1M -> {
                        val deletionTime = System.currentTimeMillis() + 60_000L
                        repository.updateStatus(screenshotId, "PENDING", deletionTime)
                        ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshotId, deletionTime)
                        overlayManager?.dismissOverlay()
                    }
                }
            }
        }
    }
}
