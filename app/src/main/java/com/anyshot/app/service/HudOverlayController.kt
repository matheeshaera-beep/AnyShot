package com.anyshot.app.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.anyshot.app.MainActivity
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.DeletionOutcome
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.ui.editor.EditorActivity
import com.anyshot.rust.PrivilegeBridge
import com.anyshot.xposed.XposedHookStatus
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/**
 * ApplicationContext-scoped singleton controller for the Liquid Glass Floating Pill
 * and Pin-to-Screen overlay windows.
 *
 * Directly attaches TYPE_APPLICATION_OVERLAY views via WindowManager on Dispatchers.Main
 * without calling startService(), avoiding BackgroundServiceStartNotAllowedException
 * on Android 12–16 (targetSdk = 36).
 *
 * Cleans up all overlay views, bitmaps, and overlay-scoped jobs immediately when overlays
 * close so idle RAM and battery remain 0%.
 */
object HudOverlayController {

    private var overlayJob: CompletableJob? = null
    private var mainScope: CoroutineScope? = null
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var overlayManager: OverlayManager? = null
    private var pinnedOverlay: PinnedScreenshotOverlay? = null

    private fun ensureMainScope(): CoroutineScope {
        val currentJob = overlayJob
        val currentScope = mainScope
        if (currentJob != null && currentJob.isActive && currentScope != null) {
            return currentScope
        }
        val newJob = SupervisorJob()
        val newScope = CoroutineScope(Dispatchers.Main.immediate + newJob)
        overlayJob = newJob
        mainScope = newScope
        return newScope
    }

    private fun ensureOverlayManager(appContext: Context): OverlayManager {
        overlayManager?.let { return it }
        val app = appContext as ScreenshotApplication
        return OverlayManager(
            context = appContext,
            userPreferences = app.userPreferences,
            onActionSelected = { screenshot, action ->
                handleOverlayAction(appContext, screenshot, action)
            },
            onOverlayFullyClosed = {
                cleanupIfIdle()
            }
        ).also { overlayManager = it }
    }

    private fun ensurePinnedOverlay(appContext: Context): PinnedScreenshotOverlay {
        pinnedOverlay?.let { return it }
        val app = appContext as ScreenshotApplication
        return PinnedScreenshotOverlay(
            context = appContext,
            userPreferences = app.userPreferences,
            onCloseAndDelete = { shot ->
                if (shot.id > 0L) {
                    ioScope.launch {
                        val retentionDays = app.userPreferences.settings.value.trashRetentionDays
                        ZeroBatteryEngine.cancelDeletionAlarm(appContext, shot.id)
                        app.repository.moveToTrash(appContext, shot, retentionDays)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                appContext,
                                if (retentionDays > 0) "Moved to Trash" else "Deleted",
                                Toast.LENGTH_SHORT
                            ).show()
                            cleanupIfIdle()
                        }
                    }
                }
            },
            onClosed = { cleanupIfIdle() }
        ).also { pinnedOverlay = it }
    }

    private fun cleanupIfIdle() {
        val pillShowing = overlayManager?.isShowing() == true
        val pinShowing = pinnedOverlay?.isShowing() == true
        if (!pillShowing && !pinShowing) {
            overlayManager?.destroy()
            overlayManager = null
            pinnedOverlay?.dismiss(notify = false)
            pinnedOverlay = null
            overlayJob?.cancel()
            overlayJob = null
            mainScope = null
        }
    }

    // Restore only the original actions, without starting a new popup sweep or alert.
    fun restoreAfterCapture(context: Context, id: Long, owner: String) {
        val app = context.applicationContext as ScreenshotApplication
        ioScope.launch {
            val shot = app.repository.getScreenshotById(id) ?: return@launch
            if (shot.isPrivateVault || shot.status !in setOf("PENDING", "KEPT")) return@launch
            withContext(Dispatchers.Main) {
                if (app.userPreferences.settings.value.overlayEnabled && overlayManager?.isShowing() != true) {
                    if (!ensureOverlayManager(app).showOverlay(shot, owner)) cleanupIfIdle()
                }
            }
        }
    }

    fun showHud(context: Context, screenshotId: Long) {
        if (screenshotId <= 0L) return
        ioScope.launch {
            showHudSuspending(context, screenshotId)
        }
    }

    suspend fun showHudSuspending(context: Context, screenshotId: Long) {
        if (screenshotId <= 0L) return
        val appContext = context.applicationContext
        val app = appContext as? ScreenshotApplication ?: return
        val entity = withContext(Dispatchers.IO) {
            app.repository.getScreenshotById(screenshotId)
        } ?: return
        showCaptureHudAndAlert(appContext, app, entity)
    }

    fun showPreview(context: Context) {
        val appContext = context.applicationContext
        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            Settings.canDrawOverlays(appContext) ||
            ScreenshotPopupSuppressorService.activeService() != null
        if (!canOverlay) return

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
        ensureMainScope().launch {
            runCatching {
                ensureOverlayManager(appContext).showOverlay(previewItem)
            }.onFailure {
                cleanupIfIdle()
            }
        }
    }

    fun pinScreenshot(context: Context, screenshotId: Long) {
        if (screenshotId <= 0L) return
        val appContext = context.applicationContext
        val app = appContext as? ScreenshotApplication ?: return
        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            Settings.canDrawOverlays(appContext) ||
            ScreenshotPopupSuppressorService.activeService() != null
        if (!canOverlay) return

        ioScope.launch {
            val entity = app.repository.getScreenshotById(screenshotId) ?: return@launch
            withContext(Dispatchers.Main) {
                runCatching {
                    ensurePinnedOverlay(appContext).show(entity)
                }.onFailure {
                    cleanupIfIdle()
                }
            }
        }
    }

    fun dismissAll() {
        val scope = mainScope ?: CoroutineScope(Dispatchers.Main.immediate)
        scope.launch {
            overlayManager?.dismissOverlay()
            pinnedOverlay?.dismiss(notify = false)
            overlayManager?.destroy()
            overlayManager = null
            pinnedOverlay = null
            overlayJob?.cancel()
            overlayJob = null
            mainScope = null
        }
    }

    private suspend fun showCaptureHudAndAlert(
        appContext: Context,
        app: ScreenshotApplication,
        screenshot: ScreenshotEntity
    ) {
        val settings = app.userPreferences.settings.value
        val hookActive = XposedHookStatus.isHookActive()

        withContext(Dispatchers.Main) {
            if (settings.suppressSystemPopup && !hookActive) {
                ScreenshotPopupSuppressorService.requestImmediateSweep()
            }

            val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                Settings.canDrawOverlays(appContext) ||
                ScreenshotPopupSuppressorService.activeService() != null

            if (settings.overlayEnabled && canOverlay) {
                val shown = runCatching {
                    ensureOverlayManager(appContext).showOverlay(screenshot)
                }.getOrDefault(false)
                if (!shown) {
                    ScreenshotMonitorService.postHeadsUpNotification(appContext, screenshot)
                    cleanupIfIdle()
                }
            } else {
                ScreenshotMonitorService.postHeadsUpNotification(appContext, screenshot)
                cleanupIfIdle()
            }
        }

        // Best-effort non-blocking privileged dismiss without delaying HUD or gating Accessibility
        if (settings.suppressSystemPopup && !hookActive && (settings.useRootAccess || settings.useShizukuAccess)) {
            ioScope.launch {
                withTimeoutOrNull(750L) {
                    runInterruptible {
                        PrivilegeBridge.dismissSystemScreenshotPopupPrivileged(appContext)
                    }
                }
            }
        }
    }

    private fun handleOverlayAction(
        appContext: Context,
        screenshot: ScreenshotEntity,
        action: OverlayManager.OverlayAction
    ) {
        val app = appContext as ScreenshotApplication
        val repository = app.repository
        val settings = app.userPreferences.settings.value

        when (action) {
            is OverlayManager.OverlayAction.RunOcrAndQr -> {
                if (screenshot.id < 0L) {
                    ScreenshotActions.copyTextToClipboard(appContext, "AnyShot Preview", "482910")
                    action.onResult(OverlayManager.OcrOverlayFeedback(true, "Copied sample code"))
                    return
                }
                ioScope.launch {
                    val scan = OcrAndBarcodeEngine.scanScreenshot(appContext, screenshot)
                    if (scan.fullText.isNotBlank()) {
                        repository.updateOcrText(screenshot.id, scan.fullText)
                    }
                    val toCopy = scan.bestClipboardText
                    if (toCopy.isNotBlank()) {
                        withContext(Dispatchers.Main) {
                            ScreenshotActions.copyTextToClipboard(
                                context = appContext,
                                label = "AnyShot",
                                text = toCopy,
                                isSensitive = !scan.detectedOtp.isNullOrBlank()
                            )
                        }
                        if (settings.burnAfterUseEnabled) {
                            val outcome = repository.moveToTrash(appContext, screenshot, settings.trashRetentionDays)
                            val toastMsg = if (outcome is DeletionOutcome.Completed) {
                                if (settings.trashRetentionDays > 0) {
                                    val purgeAt = System.currentTimeMillis() + settings.trashRetentionDays.toLong() * 86_400_000L
                                    ZeroBatteryEngine.scheduleDeletionAlarm(appContext, screenshot.id, purgeAt)
                                }
                                "${scan.bestClipboardLabel} copied & trashed"
                            } else if (outcome is DeletionOutcome.RequiresUserConfirmation) {
                                val launched = ScreenshotActions.launchIntentFromAnywhere(
                                    appContext,
                                    com.anyshot.app.ui.MediaConfirmationActivity.createIntent(
                                        appContext,
                                        outcome,
                                        settings.trashRetentionDays
                                    )
                                )
                                if (launched) {
                                    "${scan.bestClipboardLabel} copied · confirm delete"
                                } else {
                                    "${scan.bestClipboardLabel} copied · delete from Vault"
                                }
                            } else {
                                repository.updateStatus(screenshot.id, "PENDING", System.currentTimeMillis())
                                "${scan.bestClipboardLabel} copied · delete from Vault"
                            }
                            withContext(Dispatchers.Main) {
                                Toast.makeText(appContext, toastMsg, Toast.LENGTH_SHORT).show()
                                action.onResult(
                                    OverlayManager.OcrOverlayFeedback(true, scan.bestClipboardLabel, autoBurned = true)
                                )
                            }
                        } else {
                            withContext(Dispatchers.Main) {
                                action.onResult(
                                    OverlayManager.OcrOverlayFeedback(true, "${scan.bestClipboardLabel} copied")
                                )
                            }
                        }
                    } else {
                        val msg = scan.errorMessage ?: "No text or QR found"
                        withContext(Dispatchers.Main) {
                            action.onResult(OverlayManager.OcrOverlayFeedback(false, msg))
                        }
                    }
                }
                return
            }

            is OverlayManager.OverlayAction.CopyImage -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(appContext, "Preview: Copies image to clipboard", Toast.LENGTH_SHORT).show()
                    return
                }
                ioScope.launch {
                    val uri = ScreenshotActions.resolveShareableUri(appContext, screenshot, stripExif = false)
                    withContext(Dispatchers.Main) {
                        if (uri == null) {
                            Toast.makeText(appContext, "Unable to copy screenshot", Toast.LENGTH_SHORT).show()
                        } else {
                            val copied = runCatching {
                                val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newUri(appContext.contentResolver, screenshot.fileName, uri))
                                true
                            }.getOrDefault(false)
                            Toast.makeText(
                                appContext,
                                if (copied) "Copied to clipboard" else "Unable to copy screenshot",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                return
            }

            is OverlayManager.OverlayAction.OpenUrl -> {
                val opened = runCatching {
                    val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(action.url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    appContext.startActivity(viewIntent)
                    true
                }.getOrDefault(false)
                if (!opened) {
                    Toast.makeText(appContext, "No browser available to open link", Toast.LENGTH_SHORT).show()
                }
                return
            }

            is OverlayManager.OverlayAction.Share -> {
                val burnAfter = settings.burnAfterUseEnabled
                if (screenshot.id > 0L && settings.autoDetectPiiBeforeShare) {
                    ioScope.launch {
                        val scan = OcrAndBarcodeEngine.scanScreenshot(appContext, screenshot)
                        if (scan.fullText.isNotBlank()) {
                            repository.updateOcrText(screenshot.id, scan.fullText)
                        }
                        val pii = PiiRedactionEngine.detectPiiMatches(scan.fullText)
                        if (pii.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    appContext,
                                    "Sensitive info detected — opening Redact",
                                    Toast.LENGTH_LONG
                                ).show()
                                ScreenshotActions.openEditor(
                                    appContext,
                                    screenshot.id,
                                    EditorActivity.MODE_SMART_REDACT
                                )
                            }
                        } else {
                            shareAndMaybeBurn(appContext, app, screenshot, settings.stripExifOnShare, burnAfter)
                        }
                    }
                } else {
                    shareAndMaybeBurn(appContext, app, screenshot, settings.stripExifOnShare, burnAfter)
                }
                return
            }

            is OverlayManager.OverlayAction.OpenViewer -> {
                if (screenshot.id > 0L) {
                    val intent = Intent(appContext, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    runCatching { appContext.startActivity(intent) }
                } else {
                    Toast.makeText(appContext, "Preview: Opens screenshot details", Toast.LENGTH_SHORT).show()
                }
                return
            }

            is OverlayManager.OverlayAction.PinToScreen -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(appContext, "Preview: Pins screenshot floating on screen", Toast.LENGTH_SHORT).show()
                } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(appContext)) {
                    ensurePinnedOverlay(appContext).show(screenshot)
                }
                return
            }

            is OverlayManager.OverlayAction.CaptureMore -> {
                val service = ScreenshotPopupSuppressorService.activeService()
                val hint = when {
                    screenshot.id < 0 -> "Capture More · Try it after a screenshot"
                    Build.VERSION.SDK_INT < 30 -> "Capture More needs Android 11 or later"
                    service == null -> "Enable AnyShot Accessibility for Capture More"
                    else -> null
                }
                if (hint != null) Toast.makeText(appContext, hint, Toast.LENGTH_SHORT).show()
                else service?.startLongCapture(screenshot, action.layout)
                return
            }

            is OverlayManager.OverlayAction.OpenEditor -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(appContext, "Preview: Opens Crop & Markup editor", Toast.LENGTH_SHORT).show()
                } else {
                    ScreenshotActions.openEditor(appContext, screenshot.id, EditorActivity.MODE_CROP_MARKUP)
                }
                return
            }

            is OverlayManager.OverlayAction.OpenSmartRedact -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(appContext, "Preview: Opens Smart Privacy Redact", Toast.LENGTH_SHORT).show()
                } else {
                    ScreenshotActions.openEditor(appContext, screenshot.id, EditorActivity.MODE_SMART_REDACT)
                }
                return
            }

            is OverlayManager.OverlayAction.ShareAndBurn -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(appContext, "Preview: Shares & auto-deletes screenshot", Toast.LENGTH_SHORT).show()
                } else {
                    shareAndMaybeBurn(appContext, app, screenshot, settings.stripExifOnShare, burnAfter = true)
                }
                return
            }

            is OverlayManager.OverlayAction.OpenReminder -> {
                if (screenshot.id < 0L) {
                    Toast.makeText(appContext, "Preview: Opens Reminder scheduler", Toast.LENGTH_SHORT).show()
                } else {
                    val intent = Intent(appContext, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshot.id)
                        putExtra(MainActivity.EXTRA_OPEN_REMINDER, true)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    runCatching { appContext.startActivity(intent) }
                }
                return
            }

            else -> Unit
        }

        if (screenshot.id < 0L) return

        ioScope.launch {
            NotificationManagerCompat.from(appContext)
                .cancel(ScreenshotMonitorService.NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt())

            when (action) {
                is OverlayManager.OverlayAction.KeepForever -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(appContext, screenshot.id)
                    repository.updateStatus(screenshot.id, "KEPT", -1L)
                    indexOcrLazily(appContext, app, screenshot)
                }

                is OverlayManager.OverlayAction.MoveToTrash -> {
                    val retentionDays = settings.trashRetentionDays
                    val outcome = runCatching { repository.moveToTrash(appContext, screenshot, retentionDays) }
                        .getOrElse { DeletionOutcome.Failed("Could not delete screenshot") }
                    withContext(Dispatchers.Main) {
                        action.onResult(outcome is DeletionOutcome.Completed && retentionDays > 0)
                        if (outcome is DeletionOutcome.Failed) {
                            Toast.makeText(appContext, outcome.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (outcome is DeletionOutcome.Completed) {
                        if (retentionDays > 0) {
                            val purgeAt = System.currentTimeMillis() + retentionDays.toLong() * 86_400_000L
                            ZeroBatteryEngine.scheduleDeletionAlarm(appContext, screenshot.id, purgeAt)
                        }
                    } else if (outcome is DeletionOutcome.RequiresUserConfirmation) {
                        val launched = ScreenshotActions.launchIntentFromAnywhere(
                            appContext,
                            com.anyshot.app.ui.MediaConfirmationActivity.createIntent(
                                appContext,
                                outcome,
                                retentionDays
                            )
                        )
                        if (!launched) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    appContext,
                                    "Could not open confirmation. Delete from Vault.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }

                is OverlayManager.OverlayAction.UndoTrash -> {
                    ZeroBatteryEngine.cancelDeletionAlarm(appContext, screenshot.id)
                    val refreshed = repository.getScreenshotById(screenshot.id) ?: screenshot
                    if (refreshed.status == "TRASHED") {
                        repository.restoreFromTrash(
                            context = appContext,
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
                    ZeroBatteryEngine.scheduleDeletionAlarm(appContext, screenshot.id, deletionTime)
                }

                else -> Unit
            }
        }
    }

    private fun shareAndMaybeBurn(
        appContext: Context,
        app: ScreenshotApplication,
        screenshot: ScreenshotEntity,
        stripExif: Boolean,
        burnAfter: Boolean
    ) {
        ioScope.launch {
            val shared = ScreenshotActions.shareScreenshot(
                appContext,
                screenshot,
                stripExif = stripExif
            )
            if (burnAfter && screenshot.id > 0L && shared) {
                NotificationManagerCompat.from(appContext)
                    .cancel(ScreenshotMonitorService.NOTIFICATION_ID_ALERT_PREFIX + screenshot.id.toInt())
                val burnAt = System.currentTimeMillis() + ScreenshotMonitorService.BURN_AFTER_SHARE_DELAY_MS
                app.repository.updateStatus(screenshot.id, "PENDING", burnAt)
                ZeroBatteryEngine.scheduleDeletionAlarm(appContext, screenshot.id, burnAt)
            }
        }
    }

    private fun indexOcrLazily(
        appContext: Context,
        app: ScreenshotApplication,
        screenshot: ScreenshotEntity
    ) {
        if (!screenshot.ocrText.isNullOrBlank()) return
        ioScope.launch {
            val scan = OcrAndBarcodeEngine.scanScreenshot(appContext, screenshot)
            if (scan.fullText.isNotBlank()) {
                app.repository.updateOcrText(screenshot.id, scan.fullText)
            }
        }
    }
}
