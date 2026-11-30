package com.anyshot.app.service

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight transient service that hosts the floating triage bar and Pin-to-Screen window.
 * Self-terminates immediately once overlays close (0% idle battery/RAM).
 */
class ScreenshotMonitorService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    private lateinit var repository: ScreenshotRepository
    private lateinit var userPreferences: UserPreferences
    private var overlayManager: OverlayManager? = null
    private var pinnedOverlay: PinnedScreenshotOverlay? = null
    private var receiverRegistered = false

    companion object {
        const val NOTIFICATION_ID_ALERT_PREFIX = 2000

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

        fun postHeadsUpNotification(context: Context, screenshot: ScreenshotEntity) {
            val notificationId = NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt()

            fun actionPendingIntent(action: String, reqOffset: Int) = PendingIntent.getBroadcast(
                context,
                screenshot.id.toInt() * 10 + reqOffset,
                Intent(action).apply {
                    setPackage(context.packageName)
                    putExtra(EXTRA_SCREENSHOT_ID, screenshot.id)
                    putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val contentIntent = PendingIntent.getActivity(
                context,
                screenshot.id.toInt(),
                Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = NotificationCompat.Builder(context, ScreenshotApplication.CHANNEL_ALERT)
                .setContentTitle("Screenshot captured")
                .setContentText(screenshot.fileName)
                .setSmallIcon(R.drawable.ic_hud_ocr)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .addAction(R.drawable.ic_hud_keep, "Keep", actionPendingIntent(ACTION_NOTIFICATION_KEEP, 1))
                .addAction(R.drawable.ic_hud_delete, "Delete", actionPendingIntent(ACTION_NOTIFICATION_DELETE_NOW, 2))
                .addAction(R.drawable.ic_hud_timer, "1m", actionPendingIntent(ACTION_NOTIFICATION_DELETE_1M, 3))
                .build()

            runCatching { NotificationManagerCompat.from(context).notify(notificationId, notification) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as ScreenshotApplication
        repository = app.repository
        userPreferences = app.userPreferences

        pinnedOverlay = PinnedScreenshotOverlay(
            context = this,
            userPreferences = userPreferences,
            onCloseAndDelete = { shot ->
                if (shot.id > 0L) {
                    serviceScope.launch {
                        val retentionDays = userPreferences.settings.value.trashRetentionDays
                        ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, shot.id)
                        repository.moveToTrash(this@ScreenshotMonitorService, shot, retentionDays)
                        Toast.makeText(
                            this@ScreenshotMonitorService,
                            if (retentionDays > 0) "Moved to Trash" else "Deleted",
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
        if (pinnedOverlay?.isShowing() != true) {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                overlayManager?.dismissOverlay()
                pinnedOverlay?.dismiss(notify = false)
                stopSelf()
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
                    overlayManager?.showOverlay(previewItem)
                } else {
                    maybeStopTransientService()
                }
            }

            ACTION_PIN_SCREENSHOT -> {
                val screenshotId = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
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
            }

            ACTION_SHOW_HUD -> {
                val screenshotId = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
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
            }

            else -> maybeStopTransientService()
        }
        return START_NOT_STICKY
    }

    private suspend fun showCaptureHudAndAlert(screenshot: ScreenshotEntity) {
        val settings = userPreferences.settings.value
        if (settings.suppressSystemPopup && !settings.hudPosition.isVertical) {
            ScreenshotPopupSuppressorService.requestImmediateSweep()
        }
        withContext(Dispatchers.Main) {
            val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                Settings.canDrawOverlays(this@ScreenshotMonitorService)

            if (settings.overlayEnabled && canOverlay) {
                overlayManager?.showOverlay(screenshot)
            } else {
                postHeadsUpNotification(this@ScreenshotMonitorService, screenshot)
                maybeStopTransientService()
            }
        }
    }



    private fun handleOverlayAction(screenshot: ScreenshotEntity, action: OverlayManager.OverlayAction) {
        val settings = userPreferences.settings.value

        when (action) {
            is OverlayManager.OverlayAction.RunOcrAndQr -> {
                if (screenshot.id < 0L) {
                    ScreenshotActions.copyTextToClipboard(this, "AnyShot Preview", "482910")
                    action.onResult(OverlayManager.OcrOverlayFeedback(true, "Copied sample code"))
                    return
                }
                serviceScope.launch {
                    val scan = OcrAndBarcodeEngine.scanScreenshot(this@ScreenshotMonitorService, screenshot)
                    if (scan.fullText.isNotBlank()) {
                        repository.updateOcrText(screenshot.id, scan.fullText)
                    }
                    val toCopy = scan.bestClipboardText
                    if (toCopy.isNotBlank()) {
                        ScreenshotActions.copyTextToClipboard(this@ScreenshotMonitorService, "AnyShot", toCopy)
                        if (settings.burnAfterUseEnabled) {
                            val outcome = repository.moveToTrash(this@ScreenshotMonitorService, screenshot, settings.trashRetentionDays)
                            val toastMsg = if (outcome is com.anyshot.app.data.DeletionOutcome.Completed) {
                                "${scan.bestClipboardLabel} copied & trashed"
                            } else {
                                repository.updateStatus(screenshot.id, "PENDING", System.currentTimeMillis())
                                "${scan.bestClipboardLabel} copied · queued for cleanup in Vault"
                            }
                            Toast.makeText(this@ScreenshotMonitorService, toastMsg, Toast.LENGTH_SHORT).show()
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
                val burnAfter = settings.burnAfterUseEnabled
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
                                "Sensitive info detected — opening Redact",
                                Toast.LENGTH_LONG
                            ).show()
                            ScreenshotActions.openEditor(
                                this@ScreenshotMonitorService,
                                screenshot.id,
                                EditorActivity.MODE_SMART_REDACT
                            )
                        } else {
                            shareAndMaybeBurn(screenshot, settings.stripExifOnShare, burnAfter)
                        }
                    }
                } else {
                    shareAndMaybeBurn(screenshot, settings.stripExifOnShare, burnAfter)
                }
                return
            }

            is OverlayManager.OverlayAction.OpenViewer -> {
                if (screenshot.id > 0L) {
                    val intent = Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    runCatching { startActivity(intent) }
                } else {
                    Toast.makeText(this, "Preview: Opens screenshot details", Toast.LENGTH_SHORT).show()
                }
                return
            }
            is OverlayManager.OverlayAction.PinToScreen -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(this, "Preview: Pins screenshot floating on screen", Toast.LENGTH_SHORT).show()
                } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                    pinnedOverlay?.show(screenshot)
                }
                return
            }
            is OverlayManager.OverlayAction.OpenEditor -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(this, "Preview: Opens Crop & Markup editor", Toast.LENGTH_SHORT).show()
                } else {
                    ScreenshotActions.openEditor(this, screenshot.id, EditorActivity.MODE_CROP_MARKUP)
                }
                return
            }
            is OverlayManager.OverlayAction.OpenSmartRedact -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(this, "Preview: Opens Smart Privacy Redact", Toast.LENGTH_SHORT).show()
                } else {
                    ScreenshotActions.openEditor(this, screenshot.id, EditorActivity.MODE_SMART_REDACT)
                }
                return
            }
            is OverlayManager.OverlayAction.ShareAndBurn -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(this, "Preview: Shares & auto-deletes screenshot", Toast.LENGTH_SHORT).show()
                } else {
                    shareAndMaybeBurn(screenshot, settings.stripExifOnShare, burnAfter = true)
                }
                return
            }
            is OverlayManager.OverlayAction.OpenReminder -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(this, "Preview: Opens Reminder scheduler", Toast.LENGTH_SHORT).show()
                } else {
                    val intent = Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
                        putExtra(MainActivity.EXTRA_OPEN_REMINDER, true)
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
                is OverlayManager.OverlayAction.MoveToTrash -> {
                    val retentionDays = settings.trashRetentionDays
                    val outcome = repository.moveToTrash(this@ScreenshotMonitorService, screenshot, retentionDays)
                    if (outcome is com.anyshot.app.data.DeletionOutcome.Completed) {
                        if (retentionDays > 0) {
                            val purgeAt = System.currentTimeMillis() + retentionDays.toLong() * 86_400_000L
                            ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshot.id, purgeAt)
                        }
                    } else if (outcome is com.anyshot.app.data.DeletionOutcome.RequiresUserConfirmation) {
                        // Android 11+ scoped storage cannot show MediaStore confirmation from a background service;
                        // mark as expired PENDING so Vault's one-tap cleanup banner handles it.
                        repository.updateStatus(screenshot.id, "PENDING", System.currentTimeMillis())
                        Toast.makeText(this@ScreenshotMonitorService, "Queued for cleanup in Vault", Toast.LENGTH_SHORT).show()
                    }
                }
                is OverlayManager.OverlayAction.UndoTrash -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(this@ScreenshotMonitorService, screenshot.id)
                    val refreshed = repository.getScreenshotById(screenshot.id) ?: screenshot
                    if (refreshed.status == "TRASHED") {
                        repository.restoreFromTrash(
                            context = this@ScreenshotMonitorService,
                            screenshot = refreshed,
                            targetStatus = "PENDING",
                            deletionTime = -1L
                        )
                    } else {
                        repository.updateStatus(screenshot.id, "PENDING", -1L)
                    }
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

    private fun shareAndMaybeBurn(screenshot: ScreenshotEntity, stripExif: Boolean, burnAfter: Boolean) {
        val shared = ScreenshotActions.shareScreenshot(this, screenshot, stripExif = stripExif)
        if (burnAfter && screenshot.id > 0L && shared) {
            Toast.makeText(this, "Auto-deleting shortly after share", Toast.LENGTH_SHORT).show()
            serviceScope.launch {
                NotificationManagerCompat.from(this@ScreenshotMonitorService)
                    .cancel(NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt())
                val burnAt = System.currentTimeMillis() + BURN_AFTER_SHARE_DELAY_MS
                repository.updateStatus(screenshot.id, "PENDING", burnAt)
                ZeroBatteryEngine.scheduleDeletionAlarm(this@ScreenshotMonitorService, screenshot.id, burnAt)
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

    override fun onDestroy() {
        overlayManager?.dismissOverlay()
        pinnedOverlay?.dismiss(notify = false)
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
