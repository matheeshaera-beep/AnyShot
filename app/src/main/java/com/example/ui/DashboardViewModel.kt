package com.example.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AppThemeMode
import com.example.data.HudPosition
import com.example.data.LogEntity
import com.example.data.MonitorEngineMode
import com.example.data.ScreenshotEntity
import com.example.data.ScreenshotRepository
import com.example.data.UserPreferences
import com.example.data.UserSettings
import com.example.service.ScreenshotActions
import com.example.service.ScreenshotMonitorService
import com.example.service.ZeroBatteryEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class VaultFilter(val label: String) {
    PENDING("QUEUE"),
    KEPT("KEPT"),
    DELETED("PURGED"),
    ALL("ALL")
}

enum class LogFilter(val label: String) {
    ALL("ALL"),
    SUCCESS("OK"),
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERR")
}

class DashboardViewModel(
    private val repository: ScreenshotRepository,
    private val userPreferences: UserPreferences
) : ViewModel() {

    val userSettings: StateFlow<UserSettings> = userPreferences.settings

    // True whenever EITHER Zero-Battery OS Trigger OR Turbo Instant Foreground Watcher is active
    val isEngineActive: StateFlow<Boolean> = combine(
        ZeroBatteryEngine.isZeroBatteryArmed,
        ScreenshotMonitorService.serviceRunningFlow,
        userSettings
    ) { zeroArmed, turboRunning, settings ->
        when (settings.engineMode) {
            MonitorEngineMode.ZERO_BATTERY -> zeroArmed
            MonitorEngineMode.TURBO_INSTANT -> turboRunning
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    private val _currentTab = MutableStateFlow(0)
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    private val _vaultFilter = MutableStateFlow(VaultFilter.PENDING)
    val vaultFilter: StateFlow<VaultFilter> = _vaultFilter.asStateFlow()

    private val _logFilter = MutableStateFlow(LogFilter.ALL)
    val logFilter: StateFlow<LogFilter> = _logFilter.asStateFlow()

    val allScreenshots: StateFlow<List<ScreenshotEntity>> = repository.allScreenshots
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val pendingDeletions: StateFlow<List<ScreenshotEntity>> = repository.pendingDeletions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val filteredScreenshots: StateFlow<List<ScreenshotEntity>> = combine(
        allScreenshots,
        pendingDeletions,
        _vaultFilter
    ) { all, pending, filter ->
        when (filter) {
            VaultFilter.PENDING -> pending
            VaultFilter.KEPT -> all.filter { it.status == "KEPT" }
            VaultFilter.DELETED -> all.filter { it.status == "DELETED" }
            VaultFilter.ALL -> all
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val hasActiveCountdowns: StateFlow<Boolean> = pendingDeletions
        .map { list -> list.any { it.deletionTime > 0L } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val logs: StateFlow<List<LogEntity>> = repository.allLogs
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val filteredLogs: StateFlow<List<LogEntity>> = combine(logs, _logFilter) { all, filter ->
        if (filter == LogFilter.ALL) all else all.filter { it.type == filter.name }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val stats: StateFlow<DashboardStats> = allScreenshots.map { list ->
        var deleted = 0
        var pending = 0
        var kept = 0
        var savedBytes = 0L
        var pendingBytes = 0L
        for (item in list) {
            when (item.status) {
                "DELETED" -> {
                    deleted++
                    savedBytes += item.fileSizeBytes
                }
                "PENDING" -> {
                    pending++
                    pendingBytes += item.fileSizeBytes
                }
                "KEPT" -> kept++
            }
        }
        DashboardStats(
            totalMonitored = list.size,
            totalDeleted = deleted,
            pendingDeletions = pending,
            totalKept = kept,
            savedBytes = savedBytes,
            pendingBytes = pendingBytes
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardStats()
    )

    fun refreshEngineState(context: Context) {
        ZeroBatteryEngine.refreshArmedState(context)
    }

    fun setTab(index: Int) {
        _currentTab.value = index
    }

    fun setVaultFilter(filter: VaultFilter) {
        _vaultFilter.value = filter
    }

    fun setLogFilter(filter: LogFilter) {
        _logFilter.value = filter
    }

    fun setEngineMode(context: Context, mode: MonitorEngineMode) {
        val wasActive = isEngineActive.value
        userPreferences.setEngineMode(mode)
        if (wasActive) {
            // Seamlessly hand off between Zero-Battery OS Trigger and Turbo Instant FileObserver
            stopMonitoring(context, silent = true)
            startMonitoring(context)
        }
    }

    fun setHudPosition(position: HudPosition) {
        userPreferences.setHudPosition(position)
    }

    fun setSuppressSystemPopup(enabled: Boolean) {
        userPreferences.setSuppressSystemPopup(enabled)
    }

    fun setDefaultAutoDeleteMinutes(minutes: Long) {
        userPreferences.setDefaultAutoDeleteMinutes(minutes)
        viewModelScope.launch {
            repository.addLog("Default capture rule: ${formatDurationMinutes(minutes)}", "INFO")
        }
    }

    fun setOverlayEnabled(enabled: Boolean) {
        userPreferences.setOverlayEnabled(enabled)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        userPreferences.setHapticsEnabled(enabled)
    }

    fun setThemeMode(mode: AppThemeMode) {
        userPreferences.setThemeMode(mode)
    }

    fun cycleThemeMode() {
        val next = when (userPreferences.settings.value.themeMode) {
            AppThemeMode.DARKROOM -> AppThemeMode.DAYLIGHT
            AppThemeMode.DAYLIGHT -> AppThemeMode.DARKROOM
            AppThemeMode.SYSTEM -> AppThemeMode.DARKROOM
        }
        userPreferences.setThemeMode(next)
    }

    fun startMonitoring(context: Context) {
        userPreferences.setMonitorArmed(true)
        when (userPreferences.settings.value.engineMode) {
            MonitorEngineMode.ZERO_BATTERY -> {
                stopTurboServiceOnly(context)
                ZeroBatteryEngine.armZeroBatteryWatcher(context)
                viewModelScope.launch {
                    ZeroBatteryEngine.rescheduleAllPendingAlarms(context, repository)
                    repository.addLog("Zero-Battery OS watcher armed (0% idle CPU/RAM).", "SUCCESS")
                }
            }
            MonitorEngineMode.TURBO_INSTANT -> {
                ZeroBatteryEngine.disarmZeroBatteryWatcher(context)
                val intent = Intent(context, ScreenshotMonitorService::class.java).apply {
                    action = ScreenshotMonitorService.ACTION_START
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }

    fun stopMonitoring(context: Context, silent: Boolean = false) {
        userPreferences.setMonitorArmed(false)
        ZeroBatteryEngine.disarmZeroBatteryWatcher(context)
        stopTurboServiceOnly(context)
        if (!silent) {
            viewModelScope.launch {
                repository.addLog("Screenshot monitoring paused.", "INFO")
            }
        }
    }

    private fun stopTurboServiceOnly(context: Context) {
        if (ScreenshotMonitorService.isServiceRunning) {
            val intent = Intent(context, ScreenshotMonitorService::class.java).apply {
                action = ScreenshotMonitorService.ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    fun previewOverlayHud(context: Context) {
        val intent = Intent(context, ScreenshotMonitorService::class.java).apply {
            action = ScreenshotMonitorService.ACTION_PREVIEW_OVERLAY
        }
        runCatching { context.startService(intent) }
        viewModelScope.launch {
            repository.addLog("Launched interactive icon HUD preview.", "INFO")
        }
    }

    fun keepScreenshotForever(context: Context, id: Long) {
        viewModelScope.launch {
            ZeroBatteryEngine.cancelDeletionAlarm(context, id)
            repository.updateStatus(id, "KEPT", -1L)
            repository.addLog("Frame #$id archived permanently.", "SUCCESS")
        }
    }

    fun keepAllPending(context: Context) {
        viewModelScope.launch {
            val pending = repository.getPendingDeletionsList()
            pending.forEach { ZeroBatteryEngine.cancelDeletionAlarm(context, it.id) }
            repository.keepAllPending()
        }
    }

    fun deleteScreenshotImmediately(context: Context, screenshot: ScreenshotEntity) {
        viewModelScope.launch {
            ZeroBatteryEngine.cancelDeletionAlarm(context, screenshot.id)
            if (screenshot.status == "DELETED") {
                repository.deleteRecordOnly(screenshot.id)
                repository.addLog("Removed history record: ${screenshot.fileName}", "INFO")
            } else {
                repository.addLog("Purging frame: ${screenshot.fileName}", "INFO")
                repository.deleteScreenshotPhysically(context, screenshot)
            }
        }
    }

    fun scheduleDeletion(context: Context, id: Long, name: String, minutes: Long) {
        viewModelScope.launch {
            val deletionTime = System.currentTimeMillis() + (minutes * 60_000L)
            repository.updateStatus(id, "PENDING", deletionTime)
            ZeroBatteryEngine.scheduleDeletionAlarm(context, id, deletionTime)
            repository.addLog("Armed ${formatDurationMinutes(minutes)} OS alarm for $name.", "SUCCESS")
        }
    }

    fun shareScreenshot(context: Context, screenshot: ScreenshotEntity) {
        ScreenshotActions.shareScreenshot(context, screenshot)
    }

    fun editScreenshot(context: Context, screenshot: ScreenshotEntity) {
        ScreenshotActions.editScreenshot(context, screenshot)
    }

    fun copyScreenshot(context: Context, screenshot: ScreenshotEntity) {
        if (ScreenshotActions.copyScreenshotToClipboard(context, screenshot)) {
            viewModelScope.launch {
                repository.addLog("Copied ${screenshot.fileName} to clipboard.", "SUCCESS")
            }
        }
    }

    fun clearDatabase(context: Context) {
        viewModelScope.launch {
            val pending = repository.getPendingDeletionsList()
            pending.forEach { ZeroBatteryEngine.cancelDeletionAlarm(context, it.id) }
            repository.clearAll()
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogsOnly()
        }
    }

    fun insertMockScreenshotForTesting(context: Context) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val defaultMinutes = userPreferences.settings.value.defaultAutoDeleteMinutes
            val deletionTime = if (defaultMinutes > 0L) now + (defaultMinutes * 60_000L) else -1L
            val simulatedSize = Random.nextLong(650_000L, 3_400_000L)
            val shortStamp = (now % 100000).toString().padStart(5, '0')
            val fileName = "Screenshot_2026_$shortStamp.png"

            val mockScreenshot = ScreenshotEntity(
                uriString = "android.resource://${context.packageName}/drawable/ic_launcher_background",
                filePath = "/storage/emulated/0/Pictures/Screenshots/$fileName",
                fileName = fileName,
                capturedTime = now,
                deletionTime = deletionTime,
                status = "PENDING",
                fileSizeBytes = simulatedSize
            )
            val id = repository.insertScreenshot(mockScreenshot)
            if (deletionTime > 0L) {
                ZeroBatteryEngine.scheduleDeletionAlarm(context, id, deletionTime)
            }
            val ruleLabel = if (defaultMinutes > 0L) "armed for ${formatDurationMinutes(defaultMinutes)}" else "awaiting action"
            repository.addLog("Simulated capture: $fileName ($ruleLabel).", "INFO")
        }
    }

    class Factory(
        private val repository: ScreenshotRepository,
        private val userPreferences: UserPreferences
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DashboardViewModel::class.java)) {
                return DashboardViewModel(repository, userPreferences) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}

data class DashboardStats(
    val totalMonitored: Int = 0,
    val totalDeleted: Int = 0,
    val pendingDeletions: Int = 0,
    val totalKept: Int = 0,
    val savedBytes: Long = 0L,
    val pendingBytes: Long = 0L
)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(java.util.Locale.US, "%.2f GB", gb)
}

fun formatDurationMinutes(minutes: Long): String = when {
    minutes <= 0L -> "Ask"
    minutes < 60L -> "${minutes}m"
    minutes % 60L == 0L -> "${minutes / 60L}h"
    else -> "${minutes}m"
}
