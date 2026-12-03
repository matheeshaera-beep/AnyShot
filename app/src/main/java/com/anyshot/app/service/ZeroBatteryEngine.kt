package com.anyshot.app.service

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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.anyshot.app.MainActivity
import com.anyshot.app.R
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.DeletionOutcome
import com.anyshot.app.data.ScreenshotRepository
import com.anyshot.app.data.ThumbnailCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Zero-Battery Engine:
 * - JobScheduler TriggerContentUri for 0% idle battery/RAM screenshot detection
 * - AlarmManager for scheduled auto-deletions and Trash expiration purges
 * - AlarmManager for rich Screenshot Reminders with Keep/Delete quick actions
 */
object ZeroBatteryEngine {

    const val JOB_ID_SCREENSHOT_TRIGGER = 4107
    private const val JOB_ID_SCREENSHOT_TRIGGER_ALT = 4108
    const val ACTION_EXECUTE_SCHEDULED_DELETE = "com.anyshot.app.action.EXECUTE_SCHEDULED_DELETE"
    const val ACTION_SCREENSHOT_REMINDER = "com.anyshot.app.action.SCREENSHOT_REMINDER"
    const val ACTION_REMINDER_KEEP = "com.anyshot.app.action.REMINDER_KEEP"
    const val ACTION_REMINDER_DELETE = "com.anyshot.app.action.REMINDER_DELETE"
    const val ACTION_HOOK_SCREENSHOT_SAVED = "com.anyshot.app.action.HOOK_SCREENSHOT_SAVED"

    const val EXTRA_ALARM_SCREENSHOT_ID = "extra_alarm_screenshot_id"
    const val EXTRA_REMINDER_NOTIF_ID = "extra_reminder_notif_id"
    const val EXTRA_HOOK_HINT_URI = "extra_hook_hint_uri"

    private const val TAG = "AnyShotEngine"
    private val watcherLock = Any()

    private val _isZeroBatteryArmed = MutableStateFlow(false)
    val isZeroBatteryArmed: StateFlow<Boolean> = _isZeroBatteryArmed.asStateFlow()

    internal fun alternateTriggerJobId(currentJobId: Int): Int {
        return if (currentJobId == JOB_ID_SCREENSHOT_TRIGGER) {
            JOB_ID_SCREENSHOT_TRIGGER_ALT
        } else {
            JOB_ID_SCREENSHOT_TRIGGER
        }
    }

    fun refreshArmedState(context: Context): Boolean {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val armed = scheduler.allPendingJobs.any {
            it.id == JOB_ID_SCREENSHOT_TRIGGER || it.id == JOB_ID_SCREENSHOT_TRIGGER_ALT
        }
        _isZeroBatteryArmed.value = armed
        return armed
    }

    /**
     * Ensures at most one screenshot trigger job (4107 or 4108) remains pending at rest
     * without rescheduling an already-armed watcher (preserving its MediaStore snapshot).
     */
    internal fun deduplicateArmedWatchers(context: Context, keepJobId: Int) {
        synchronized(watcherLock) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val pendingIds = scheduler.allPendingJobs
                .map { it.id }
                .filter { it == JOB_ID_SCREENSHOT_TRIGGER || it == JOB_ID_SCREENSHOT_TRIGGER_ALT }
                .toSet()

            when {
                pendingIds.isEmpty() -> armZeroBatteryWatcher(context, keepJobId, cancelAlternate = true)
                pendingIds.size > 1 -> {
                    val toCancel = if (pendingIds.contains(keepJobId)) {
                        alternateTriggerJobId(keepJobId)
                    } else {
                        JOB_ID_SCREENSHOT_TRIGGER_ALT
                    }
                    scheduler.cancel(toCancel)
                    _isZeroBatteryArmed.value = true
                }
                else -> _isZeroBatteryArmed.value = true
            }
        }
    }

    fun armZeroBatteryWatcher(
        context: Context,
        jobId: Int = JOB_ID_SCREENSHOT_TRIGGER,
        cancelAlternate: Boolean = true
    ) {
        synchronized(watcherLock) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (cancelAlternate) {
                scheduler.cancel(alternateTriggerJobId(jobId))
            }
            val component = ComponentName(context, ScreenshotTriggerJobService::class.java)

            val builder = JobInfo.Builder(jobId, component)
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                    )
                )
                .setTriggerContentUpdateDelay(0L)
                .setTriggerContentMaxDelay(0L)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                builder.setPriority(JobInfo.PRIORITY_HIGH)
            }

            val result = scheduler.schedule(builder.build())
            val ok = (result == JobScheduler.RESULT_SUCCESS)
            if (!ok) {
                Log.w(TAG, "Failed to schedule ScreenshotTriggerJobService (jobId=$jobId, result=$result)")
            }
            _isZeroBatteryArmed.value = ok
        }
    }

    fun disarmZeroBatteryWatcher(context: Context) {
        synchronized(watcherLock) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            scheduler.cancel(JOB_ID_SCREENSHOT_TRIGGER)
            scheduler.cancel(JOB_ID_SCREENSHOT_TRIGGER_ALT)
            _isZeroBatteryArmed.value = false
        }
    }

    fun scheduleDeletionAlarm(context: Context, screenshotId: Long, triggerAtMillis: Long) {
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
        scheduleExactOrAllowIdle(context, triggerAtMillis, pendingIntent)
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

    fun scheduleReminderAlarm(context: Context, screenshotId: Long, triggerAtMillis: Long) {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_SCREENSHOT_REMINDER
            putExtra(EXTRA_ALARM_SCREENSHOT_ID, screenshotId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            screenshotId.toInt() + 90000,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        scheduleExactOrAllowIdle(context, triggerAtMillis, pendingIntent)
    }

    fun cancelReminderAlarm(context: Context, screenshotId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_SCREENSHOT_REMINDER
            putExtra(EXTRA_ALARM_SCREENSHOT_ID, screenshotId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            screenshotId.toInt() + 90000,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun scheduleExactOrAllowIdle(
        context: Context,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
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

    suspend fun rescheduleAllPendingAlarms(context: Context, repository: ScreenshotRepository) {
        val now = System.currentTimeMillis()
        val scheduled = repository.getScheduledDeletionsList()
        for (item in scheduled) {
            if (item.deletionTime > 0L) {
                if (item.deletionTime <= now) {
                    repository.deleteScreenshotPhysically(context, item)
                } else {
                    scheduleDeletionAlarm(context, item.id, item.deletionTime)
                }
            }
        }

        val reminders = repository.getPendingRemindersList()
        for (item in reminders) {
            val at = item.reminderAtMillis ?: continue
            if (at > now) {
                scheduleReminderAlarm(context, item.id, at)
            } else if (now - at < 24L * 60L * 60L * 1000L) {
                scheduleReminderAlarm(context, item.id, now + 5_000L)
            }
        }
    }
}

class ScreenshotTriggerJobService : JobService() {

    private val jobScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val activeJobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = application as ScreenshotApplication
        val triggeredUris: Array<Uri>? = params?.triggeredContentUris
        val currentJobId = params?.jobId ?: ZeroBatteryEngine.JOB_ID_SCREENSHOT_TRIGGER
        val nextJobId = ZeroBatteryEngine.alternateTriggerJobId(currentJobId)

        // Pre-arm the alternate trigger ID immediately without cancelling currentJobId
        if (app.userPreferences.settings.value.monitorArmed && !activeJobs.containsKey(nextJobId)) {
            ZeroBatteryEngine.armZeroBatteryWatcher(
                applicationContext,
                jobId = nextJobId,
                cancelAlternate = false
            )
        }

        activeJobs.remove(currentJobId)?.cancel()
        // Reserve slot before launching so concurrent triggers/deduplication see this active job
        lateinit var job: Job
        job = jobScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val hintUri = triggeredUris?.lastOrNull()
                val detected = ScreenshotDetector.detectAndRecordNewestScreenshot(
                    context = applicationContext,
                    repository = app.repository,
                    userPreferences = app.userPreferences,
                    hintUri = hintUri
                )

                if (detected != null && detected.shouldShowHud) {
                    val settings = app.userPreferences.settings.value
                    val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                        Settings.canDrawOverlays(applicationContext) ||
                        ScreenshotPopupSuppressorService.activeService() != null

                    if (settings.overlayEnabled && canOverlay) {
                        HudOverlayController.showHudSuspending(applicationContext, detected.entity.id)
                    } else {
                        ScreenshotMonitorService.postHeadsUpNotification(applicationContext, detected.entity)
                    }
                }
            } finally {
                activeJobs.remove(currentJobId)
                runCatching { jobFinished(params, false) }
                val settings = app.userPreferences.settings.value
                if (settings.monitorArmed) {
                    if (activeJobs.isEmpty()) {
                        ZeroBatteryEngine.deduplicateArmedWatchers(applicationContext, keepJobId = nextJobId)
                    } else if (!ZeroBatteryEngine.refreshArmedState(applicationContext)) {
                        ZeroBatteryEngine.armZeroBatteryWatcher(
                            applicationContext,
                            jobId = currentJobId,
                            cancelAlternate = false
                        )
                    }
                }
            }
        }
        activeJobs[currentJobId] = job
        job.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        val stoppedJobId = params?.jobId ?: ZeroBatteryEngine.JOB_ID_SCREENSHOT_TRIGGER
        activeJobs.remove(stoppedJobId)?.cancel()
        val app = application as ScreenshotApplication
        val settings = app.userPreferences.settings.value
        if (settings.monitorArmed && !ZeroBatteryEngine.refreshArmedState(applicationContext)) {
            ZeroBatteryEngine.armZeroBatteryWatcher(applicationContext, stoppedJobId)
        }
        return false
    }

    override fun onDestroy() {
        val app = application as? ScreenshotApplication
        if (app?.userPreferences?.settings?.value?.monitorArmed == true &&
            !ZeroBatteryEngine.refreshArmedState(applicationContext)
        ) {
            ZeroBatteryEngine.armZeroBatteryWatcher(applicationContext)
        }
        jobScope.cancel()
        super.onDestroy()
    }
}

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
                if (screenshot != null &&
                    (screenshot.status == "PENDING" || screenshot.status == "TRASHED") &&
                    screenshot.deletionTime > 0L
                ) {
                    app.repository.deleteScreenshotPhysically(context.applicationContext, screenshot)
                }
                // Sweep only overdue items without touching or re-registering future alarms
                val now = System.currentTimeMillis()
                val overdue = app.repository.getOverdueDeletionsList(now)
                for (item in overdue) {
                    if (item.id != screenshotId) {
                        app.repository.deleteScreenshotPhysically(context.applicationContext, item)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val screenshotId = intent.getLongExtra(ZeroBatteryEngine.EXTRA_ALARM_SCREENSHOT_ID, -1L)
        if (screenshotId <= 0L) return

        val pendingResult = goAsync()
        val app = context.applicationContext as ScreenshotApplication

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val screenshot = app.repository.getScreenshotById(screenshotId) ?: return@launch
                val notifId = intent.getIntExtra(
                    ZeroBatteryEngine.EXTRA_REMINDER_NOTIF_ID,
                    6000 + screenshotId.toInt()
                )

                when (action) {
                    ZeroBatteryEngine.ACTION_REMINDER_KEEP -> {
                        ZeroBatteryEngine.cancelDeletionAlarm(context, screenshotId)
                        app.repository.updateStatus(screenshotId, "KEPT", -1L)
                        app.repository.updateReminder(screenshotId, null)
                        NotificationManagerCompat.from(context).cancel(notifId)
                    }
                    ZeroBatteryEngine.ACTION_REMINDER_DELETE -> {
                        ZeroBatteryEngine.cancelDeletionAlarm(context, screenshotId)
                        app.repository.updateReminder(screenshotId, null)
                        val retentionDays = app.userPreferences.settings.value.trashRetentionDays
                        val outcome = app.repository.moveToTrash(context.applicationContext, screenshot, retentionDays)
                        if (outcome is DeletionOutcome.Completed && retentionDays > 0) {
                            val purgeAt = System.currentTimeMillis() + retentionDays.toLong() * 86_400_000L
                            ZeroBatteryEngine.scheduleDeletionAlarm(context.applicationContext, screenshotId, purgeAt)
                        } else if (outcome is DeletionOutcome.RequiresUserConfirmation) {
                            app.repository.updateStatus(screenshotId, "PENDING", System.currentTimeMillis())
                        }
                        NotificationManagerCompat.from(context).cancel(notifId)
                    }
                    ZeroBatteryEngine.ACTION_SCREENSHOT_REMINDER -> {
                        if (screenshot.status == "DELETED") return@launch
                        app.repository.updateReminder(screenshotId, null)

                        val thumb = ThumbnailCache.loadBitmapFast(
                            context = context.applicationContext,
                            uriString = screenshot.uriString,
                            filePath = screenshot.filePath,
                            reqWidth = 720,
                            reqHeight = 480
                        )

                        val openIntent = PendingIntent.getActivity(
                            context,
                            notifId,
                            Intent(context, MainActivity::class.java).apply {
                                putExtra(MainActivity.EXTRA_OPEN_SCREENSHOT_ID, screenshotId)
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            },
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                        )

                        fun actionPi(act: String, offset: Int) = PendingIntent.getBroadcast(
                            context,
                            notifId * 10 + offset,
                            Intent(context, ReminderAlarmReceiver::class.java).apply {
                                this.action = act
                                putExtra(ZeroBatteryEngine.EXTRA_ALARM_SCREENSHOT_ID, screenshotId)
                                putExtra(ZeroBatteryEngine.EXTRA_REMINDER_NOTIF_ID, notifId)
                            },
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                        )

                        val subtitle = screenshot.note?.takeIf { it.isNotBlank() }
                            ?: screenshot.sourceAppLabel?.let { "From $it · ${screenshot.fileName}" }
                            ?: screenshot.fileName

                        val builder = NotificationCompat.Builder(context, ScreenshotApplication.CHANNEL_REMINDER)
                            .setSmallIcon(R.drawable.ic_hud_reminder)
                            .setContentTitle("Screenshot Reminder")
                            .setContentText(subtitle)
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setAutoCancel(true)
                            .setContentIntent(openIntent)
                            .addAction(R.drawable.ic_hud_keep, "Keep", actionPi(ZeroBatteryEngine.ACTION_REMINDER_KEEP, 1))
                            .addAction(R.drawable.ic_hud_delete, "Delete", actionPi(ZeroBatteryEngine.ACTION_REMINDER_DELETE, 2))

                        if (thumb != null) {
                            builder.setLargeIcon(thumb)
                            builder.setStyle(
                                NotificationCompat.BigPictureStyle()
                                    .bigPicture(thumb)
                                    .setSummaryText(subtitle)
                            )
                        }

                        runCatching { NotificationManagerCompat.from(context).notify(notifId, builder.build()) }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        val app = context.applicationContext as ScreenshotApplication

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.userPreferences.settings.value
                if (settings.monitorArmed) {
                    ZeroBatteryEngine.armZeroBatteryWatcher(context.applicationContext)
                }
                ZeroBatteryEngine.rescheduleAllPendingAlarms(context.applicationContext, app.repository)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class ScreenshotCapturedHookReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ZeroBatteryEngine.ACTION_HOOK_SCREENSHOT_SAVED) return
        val appContext = context.applicationContext
        val app = appContext as? ScreenshotApplication ?: return
        val settings = app.userPreferences.settings.value
        if (!settings.monitorArmed) return

        val hintUri = intent.getStringExtra(ZeroBatteryEngine.EXTRA_HOOK_HINT_URI)
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val detected = ScreenshotDetector.detectAndRecordNewestScreenshot(
                    context = appContext,
                    repository = app.repository,
                    userPreferences = app.userPreferences,
                    hintUri = hintUri
                )
                if (detected != null && detected.shouldShowHud) {
                    val curSettings = app.userPreferences.settings.value
                    val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                        Settings.canDrawOverlays(appContext) ||
                        ScreenshotPopupSuppressorService.activeService() != null

                    if (curSettings.overlayEnabled && canOverlay) {
                        HudOverlayController.showHudSuspending(appContext, detected.entity.id)
                    } else {
                        ScreenshotMonitorService.postHeadsUpNotification(appContext, detected.entity)
                    }
                }
                if (app.userPreferences.settings.value.monitorArmed &&
                    !ZeroBatteryEngine.refreshArmedState(appContext)
                ) {
                    ZeroBatteryEngine.armZeroBatteryWatcher(appContext)
                }
            } catch (t: Throwable) {
                Log.w("AnyShotEngine", "Hook handoff failed: ${t.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
