package com.anyshot.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.DeletionOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Manifest-declared BroadcastReceiver for heads-up capture notification actions
 * (Keep, Delete, 1m timer) so buttons always work even when ScreenshotMonitorService
 * is not running (e.g., overlay permission disabled or Android 12+ background start fallback).
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val screenshotId = intent.getLongExtra(ScreenshotMonitorService.EXTRA_SCREENSHOT_ID, -1L)
        val notificationId = intent.getIntExtra(ScreenshotMonitorService.EXTRA_NOTIFICATION_ID, -1)
        if (screenshotId <= 0L) return

        if (notificationId != -1) {
            NotificationManagerCompat.from(context).cancel(notificationId)
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val app = appContext as? ScreenshotApplication
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val screenshot = app.repository.getScreenshotById(screenshotId) ?: return@launch
                when (action) {
                    ScreenshotMonitorService.ACTION_NOTIFICATION_KEEP -> {
                        ZeroBatteryEngine.cancelDeletionAlarm(appContext, screenshotId)
                        app.repository.updateStatus(screenshotId, "KEPT", -1L)
                        if (screenshot.ocrText.isNullOrBlank()) {
                            val scan = OcrAndBarcodeEngine.scanScreenshot(appContext, screenshot)
                            if (scan.fullText.isNotBlank()) {
                                app.repository.updateOcrText(screenshotId, scan.fullText)
                            }
                        }
                    }
                    ScreenshotMonitorService.ACTION_NOTIFICATION_DELETE_NOW -> {
                        ZeroBatteryEngine.cancelDeletionAlarm(appContext, screenshotId)
                        val retentionDays = app.userPreferences.settings.value.trashRetentionDays
                        val outcome = app.repository.moveToTrash(appContext, screenshot, retentionDays)
                        if (outcome is DeletionOutcome.Completed && retentionDays > 0) {
                            val purgeAt = System.currentTimeMillis() + retentionDays.toLong() * 86_400_000L
                            ZeroBatteryEngine.scheduleDeletionAlarm(appContext, screenshotId, purgeAt)
                        } else if (outcome is DeletionOutcome.RequiresUserConfirmation) {
                            // Queue as expired PENDING so Vault's one-tap cleanup banner handles Android 11+ confirmation
                            app.repository.updateStatus(screenshotId, "PENDING", System.currentTimeMillis())
                        }
                    }
                    ScreenshotMonitorService.ACTION_NOTIFICATION_DELETE_1M -> {
                        val deletionTime = System.currentTimeMillis() + 60_000L
                        app.repository.updateStatus(screenshotId, "PENDING", deletionTime)
                        ZeroBatteryEngine.scheduleDeletionAlarm(appContext, screenshotId, deletionTime)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
