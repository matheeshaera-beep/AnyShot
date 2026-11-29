package com.example.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AppThemeMode
import com.example.data.HudPosition
import com.example.data.MonitorEngineMode
import com.example.data.ScreenshotEntity
import com.example.data.ScreenshotRepository
import com.example.data.UserPreferences
import com.example.data.UserSettings
import com.example.service.ScreenshotActions
import com.example.service.ScreenshotMonitorService
import com.example.service.ZeroBatteryEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

enum class VaultFilter(val label: String) {
    PENDING("Pending"),
    KEPT("Kept"),
    DELETED("Deleted")
}

@Immutable
data class ScreenshotFeed(
    val items: List<ScreenshotEntity> = emptyList()
)

class DashboardViewModel(
    private val repository: ScreenshotRepository,
    private val userPreferences: UserPreferences
) : ViewModel() {

    val userSettings: StateFlow<UserSettings> = userPreferences.settings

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

    private val allScreenshots: StateFlow<List<ScreenshotEntity>> = repository.allScreenshots
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val pendingDeletions: StateFlow<List<ScreenshotEntity>> = repository.pendingDeletions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val screenshotFeed: StateFlow<ScreenshotFeed> = combine(
        allScreenshots,
        pendingDeletions,
        _vaultFilter
    ) { all, pending, filter ->
        val items = when (filter) {
            VaultFilter.PENDING -> pending
            VaultFilter.KEPT -> all.filter { it.status == "KEPT" }
            VaultFilter.DELETED -> all.filter { it.status == "DELETED" }
        }
        ScreenshotFeed(items)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ScreenshotFeed()
        )

    val stats: StateFlow<DashboardStats> = allScreenshots.map { list ->
        var deleted = 0
        var pending = 0
        var kept = 0
        var savedBytes = 0L
        for (item in list) {
            when (item.status) {
                "DELETED" -> {
                    deleted++
                    savedBytes += item.fileSizeBytes
                }
                "PENDING" -> pending++
                "KEPT" -> kept++
            }
        }
        DashboardStats(
            totalDeleted = deleted,
            pendingDeletions = pending,
            totalKept = kept,
            savedBytes = savedBytes
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = DashboardStats()
        )

    fun refreshEngineState(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            ZeroBatteryEngine.refreshArmedState(appContext)
        }
    }

    fun setTab(index: Int) {
        _currentTab.value = index
    }

    fun setVaultFilter(filter: VaultFilter) {
        _vaultFilter.value = filter
    }

    fun setEngineMode(context: Context, mode: MonitorEngineMode) {
        val wasActive = isEngineActive.value
        userPreferences.setEngineMode(mode)
        if (wasActive) {
            stopMonitoring(context)
            startMonitoring(context)
        }
    }

    fun setHudPosition(position: HudPosition) = userPreferences.setHudPosition(position)
    fun setSuppressSystemPopup(enabled: Boolean) = userPreferences.setSuppressSystemPopup(enabled)
    fun setDefaultAutoDeleteMinutes(minutes: Long) = userPreferences.setDefaultAutoDeleteMinutes(minutes)
    fun setOverlayEnabled(enabled: Boolean) = userPreferences.setOverlayEnabled(enabled)
    fun setHapticsEnabled(enabled: Boolean) = userPreferences.setHapticsEnabled(enabled)
    fun setThemeMode(mode: AppThemeMode) = userPreferences.setThemeMode(mode)

    fun startMonitoring(context: Context) {
        userPreferences.setMonitorArmed(true)
        when (userPreferences.settings.value.engineMode) {
            MonitorEngineMode.ZERO_BATTERY -> {
                stopTurboServiceOnly(context)
                ZeroBatteryEngine.armZeroBatteryWatcher(context)
                viewModelScope.launch(Dispatchers.IO) {
                    ZeroBatteryEngine.rescheduleAllPendingAlarms(context, repository)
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

    fun stopMonitoring(context: Context) {
        userPreferences.setMonitorArmed(false)
        ZeroBatteryEngine.disarmZeroBatteryWatcher(context)
        stopTurboServiceOnly(context)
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
    }

    fun keepScreenshotForever(context: Context, id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            ZeroBatteryEngine.cancelDeletionAlarm(context, id)
            repository.updateStatus(id, "KEPT", -1L)
        }
    }

    fun keepAllPending(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.getPendingDeletionsList().forEach {
                ZeroBatteryEngine.cancelDeletionAlarm(context, it.id)
            }
            repository.keepAllPending()
        }
    }

    fun deleteScreenshotImmediately(context: Context, screenshot: ScreenshotEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            ZeroBatteryEngine.cancelDeletionAlarm(context, screenshot.id)
            if (screenshot.status == "DELETED") {
                repository.deleteRecordOnly(screenshot.id)
            } else {
                repository.deleteScreenshotPhysically(context, screenshot)
            }
        }
    }

    fun scheduleDeletion(context: Context, id: Long, minutes: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val deletionTime = System.currentTimeMillis() + (minutes * 60_000L)
            repository.updateStatus(id, "PENDING", deletionTime)
            ZeroBatteryEngine.scheduleDeletionAlarm(context, id, deletionTime)
        }
    }

    fun shareScreenshot(context: Context, screenshot: ScreenshotEntity) {
        ScreenshotActions.shareScreenshot(context, screenshot)
    }

    fun editScreenshot(context: Context, screenshot: ScreenshotEntity) {
        ScreenshotActions.editScreenshot(context, screenshot)
    }

    fun copyScreenshot(context: Context, screenshot: ScreenshotEntity) {
        ScreenshotActions.copyScreenshotToClipboard(context, screenshot)
    }

    fun clearDatabase(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.getPendingDeletionsList().forEach {
                ZeroBatteryEngine.cancelDeletionAlarm(context, it.id)
            }
            repository.clearAll()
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

@Immutable
data class DashboardStats(
    val totalDeleted: Int = 0,
    val pendingDeletions: Int = 0,
    val totalKept: Int = 0,
    val savedBytes: Long = 0L
)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun formatDurationMinutes(minutes: Long): String = when {
    minutes <= 0L -> "Ask"
    minutes < 60L -> "${minutes}m"
    minutes % 60L == 0L -> "${minutes / 60L}h"
    else -> "${minutes}m"
}
