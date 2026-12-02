package com.anyshot.app.service

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.anyshot.app.MainActivity
import com.anyshot.app.R
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.ScreenshotEntity

/**
 * Thin compatibility shim delegating explicit overlay intents to [HudOverlayController]
 * and terminating immediately via [stopSelf].
 *
 * Also hosts [postHeadsUpNotification] as the fallback when overlay permission is disabled
 * or unavailable.
 */
class ScreenshotMonitorService : Service() {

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
                Intent(context, NotificationActionReceiver::class.java).apply {
                    this.action = action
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> HudOverlayController.dismissAll()
            ACTION_PREVIEW_OVERLAY -> HudOverlayController.showPreview(applicationContext)
            ACTION_PIN_SCREENSHOT -> {
                val id = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
                if (id > 0L) HudOverlayController.pinScreenshot(applicationContext, id)
            }
            ACTION_SHOW_HUD -> {
                val id = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
                if (id > 0L) HudOverlayController.showHud(applicationContext, id)
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
