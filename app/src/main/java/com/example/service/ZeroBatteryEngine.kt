package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import com.example.ScreenshotApplication
import com.example.data.MonitorEngineMode
import com.example.data.ScreenshotRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Zero-Battery Engine:
 * - Uses Android System Server's JobScheduler TriggerContentUri to watch MediaStore with
 *   0% idle CPU, 0 MB idle RAM, and 0% battery drain (app process does not even stay alive!).
 * - Uses OS AlarmManager for timed auto-deletions instead of keeping a background coroutine loop running.
 */
object ZeroBatteryEngine {

    const val JOB_ID_SCREENSHOT_TRIGGER = 4107
    const val ACTION_EXECUTE_SCHEDULED_DELETE = "com.example.action.EXECUTE_SCHEDULED_DELETE"
    const val EXTRA_ALARM_SCREENSHOT_ID = "extra_alarm_screenshot_id"

    private val _isZeroBatteryArmed = MutableStateFlow(false)
    val isZeroBatteryArmed: StateFlow<Boolean> = _isZeroBatteryArmed.asStateFlow()

    fun refreshArmedState(context: Context): Boolean {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val armed = scheduler.allPendingJobs.any { it.id == JOB_ID_SCREENSHOT_TRIGGER }
        _isZeroBatteryArmed.value = armed
        return armed
    }

    fun armZeroBatteryWatcher(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val component = ComponentName(context, ScreenshotTriggerJobService::class.java)

        val builder = JobInfo.Builder(JOB_ID_SCREENSHOT_TRIGGER, component)
            .addTriggerContentUri(
                JobInfo.TriggerContentUri(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                )
            )
            // Fire as fast as Android allows once the screenshot hits MediaStore
            .setTriggerContentUpdateDelay(0L)
            .setTriggerContentMaxDelay(120L)

        val result = scheduler.schedule(builder.build())
        _isZeroBatteryArmed.value = (result == JobScheduler.RESULT_SUCCESS)
    }

    fun disarmZeroBatteryWatcher(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        scheduler.cancel(JOB_ID_SCREENSHOT_TRIGGER)
        _isZeroBatteryArmed.value = false
    }

    fun scheduleDeletionAlarm(context: Context, screenshotId: Long, triggerAtMillis: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, DeletionAlarmReceiver::class.java).apply {
            action = ACTION_EXECUTE_SCHEDULED_DELETE
            putExtra(EXTRA_ALARM_SCREENSHOT_ID, screenshotId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            screenshotId.toInt() + 50000,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1000L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
        } else {
            alarmManager.setExact(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
        }
    }

    fun cancelDeletionAlarm(context: Context, screenshotId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, DeletionAlarmReceiver::class.java).apply {
            action = ACTION_EXECUTE_SCHEDULED_DELETE
            putExtra(EXTRA_ALARM_SCREENSHOT_ID, screenshotId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            screenshotId.toInt() + 50000,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    suspend fun rescheduleAllPendingAlarms(context: Context, repository: ScreenshotRepository) {
        val pending = repository.getPendingDeletionsList()
        val now = System.currentTimeMillis()
        for (item in pending) {
            if (item.deletionTime > 0L) {
                if (item.deletionTime <= now) {
                    repository.deleteScreenshotPhysically(context, item)
                } else {
                    scheduleDeletionAlarm(context, item.id, item.deletionTime)
                }
            }
        }
    }
}

/**
 * Triggered directly by Android System Server when a new image is written to MediaStore.
 * Runs for ~50-200ms, shows the floating icon HUD if it's a screenshot, re-arms itself, and exits!
 */
class ScreenshotTriggerJobService : JobService() {

    private val jobScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = application as ScreenshotApplication
        val triggeredUris: Array<Uri>? = params?.triggeredContentUris

        jobScope.launch {
            try {
                val hintUri = triggeredUris?.lastOrNull()
                val detected = ScreenshotDetector.detectAndRecordNewestScreenshot(
                    context = applicationContext,
                    repository = app.repository,
                    userPreferences = app.userPreferences,
                    hintUri = hintUri
                )

                if (detected != null) {
                    val settings = app.userPreferences.settings.value
                    val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                        Settings.canDrawOverlays(applicationContext)

                    if (settings.overlayEnabled && canOverlay) {
                        // Launch transient HUD host service (self-terminates right after user acts!)
                        val hudIntent = Intent(applicationContext, ScreenshotMonitorService::class.java).apply {
                            action = ScreenshotMonitorService.ACTION_SHOW_HUD
                            putExtra(ScreenshotMonitorService.EXTRA_SCREENSHOT_ID, detected.id)
                        }
                        runCatching { startService(hudIntent) }
                    }
                }
            } finally {
                // Immediately re-arm Zero-Battery trigger so next screenshot wakes us too!
                val settings = app.userPreferences.settings.value
                if (settings.monitorArmed && settings.engineMode == MonitorEngineMode.ZERO_BATTERY) {
                    ZeroBatteryEngine.armZeroBatteryWatcher(applicationContext)
                }
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        jobScope.cancel()
        val app = application as ScreenshotApplication
        val settings = app.userPreferences.settings.value
        if (settings.monitorArmed && settings.engineMode == MonitorEngineMode.ZERO_BATTERY) {
            ZeroBatteryEngine.armZeroBatteryWatcher(applicationContext)
        }
        return false
    }
}

/**
 * Wakes briefly via OS AlarmManager to delete an expired screenshot with 0% idle battery usage.
 */
class DeletionAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ZeroBatteryEngine.ACTION_EXECUTE_SCHEDULED_DELETE) return
        val screenshotId = intent.getLongExtra(ZeroBatteryEngine.EXTRA_ALARM_SCREENSHOT_ID, -1L)
        if (screenshotId <= 0L) return

        val pendingResult = goAsync()
        val app = context.applicationContext as ScreenshotApplication

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val screenshot = app.repository.getScreenshotById(screenshotId)
                if (screenshot != null && screenshot.status == "PENDING" && screenshot.deletionTime > 0L) {
                    app.repository.addLog("Scheduled timer reached — purging ${screenshot.fileName}", "INFO")
                    app.repository.deleteScreenshotPhysically(context.applicationContext, screenshot)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Re-arms the Zero-Battery watcher & pending deletion alarms automatically after device reboot.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        val app = context.applicationContext as ScreenshotApplication

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.userPreferences.settings.value
                if (settings.monitorArmed && settings.engineMode == MonitorEngineMode.ZERO_BATTERY) {
                    ZeroBatteryEngine.armZeroBatteryWatcher(context.applicationContext)
                }
                ZeroBatteryEngine.rescheduleAllPendingAlarms(context.applicationContext, app.repository)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
