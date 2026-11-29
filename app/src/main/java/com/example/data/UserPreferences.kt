package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(val key: String, val label: String) {
    DARKROOM("darkroom", "Darkroom"),
    DAYLIGHT("daylight", "Daylight"),
    SYSTEM("system", "System");

    companion object {
        fun fromKey(key: String?): AppThemeMode =
            entries.firstOrNull { it.key == key } ?: DARKROOM
    }
}

enum class MonitorEngineMode(val key: String, val label: String, val subtitle: String) {
    ZERO_BATTERY(
        key = "zero_battery",
        label = "Zero-Battery",
        subtitle = "OS kernel trigger • 0% idle CPU & 0 MB idle RAM"
    ),
    TURBO_INSTANT(
        key = "turbo_instant",
        label = "Turbo Instant",
        subtitle = "Kernel inotify FileObserver • sub-50ms capture HUD"
    );

    companion object {
        fun fromKey(key: String?): MonitorEngineMode =
            entries.firstOrNull { it.key == key } ?: ZERO_BATTERY
    }
}

enum class HudPosition(val key: String, val label: String) {
    BOTTOM_DOCK("bottom", "Bottom"),
    TOP_ISLAND("top", "Top");

    companion object {
        fun fromKey(key: String?): HudPosition =
            entries.firstOrNull { it.key == key } ?: BOTTOM_DOCK
    }
}

data class UserSettings(
    val monitorArmed: Boolean = true,
    val engineMode: MonitorEngineMode = MonitorEngineMode.ZERO_BATTERY,
    val hudPosition: HudPosition = HudPosition.BOTTOM_DOCK,
    val suppressSystemPopup: Boolean = true,
    val defaultAutoDeleteMinutes: Long = -1L, // -1 = Ask via Popup HUD
    val overlayEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.DARKROOM
)

class UserPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private fun readSettings(): UserSettings {
        return UserSettings(
            monitorArmed = prefs.getBoolean(KEY_MONITOR_ARMED, true),
            engineMode = MonitorEngineMode.fromKey(prefs.getString(KEY_ENGINE_MODE, MonitorEngineMode.ZERO_BATTERY.key)),
            hudPosition = HudPosition.fromKey(prefs.getString(KEY_HUD_POSITION, HudPosition.BOTTOM_DOCK.key)),
            suppressSystemPopup = prefs.getBoolean(KEY_SUPPRESS_SYSTEM_POPUP, true),
            defaultAutoDeleteMinutes = prefs.getLong(KEY_DEFAULT_MINUTES, -1L),
            overlayEnabled = prefs.getBoolean(KEY_OVERLAY_ENABLED, true),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS_ENABLED, true),
            themeMode = AppThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, AppThemeMode.DARKROOM.key))
        )
    }

    fun setMonitorArmed(armed: Boolean) {
        prefs.edit().putBoolean(KEY_MONITOR_ARMED, armed).apply()
        _settings.value = _settings.value.copy(monitorArmed = armed)
    }

    fun setEngineMode(mode: MonitorEngineMode) {
        prefs.edit().putString(KEY_ENGINE_MODE, mode.key).apply()
        _settings.value = _settings.value.copy(engineMode = mode)
    }

    fun setHudPosition(position: HudPosition) {
        prefs.edit().putString(KEY_HUD_POSITION, position.key).apply()
        _settings.value = _settings.value.copy(hudPosition = position)
    }

    fun setSuppressSystemPopup(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SUPPRESS_SYSTEM_POPUP, enabled).apply()
        _settings.value = _settings.value.copy(suppressSystemPopup = enabled)
    }

    fun setDefaultAutoDeleteMinutes(minutes: Long) {
        prefs.edit().putLong(KEY_DEFAULT_MINUTES, minutes).apply()
        _settings.value = _settings.value.copy(defaultAutoDeleteMinutes = minutes)
    }

    fun setOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(overlayEnabled = enabled)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(hapticsEnabled = enabled)
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.key).apply()
        _settings.value = _settings.value.copy(themeMode = mode)
    }

    companion object {
        private const val PREFS_NAME = "screenshot_darkroom_prefs"
        private const val KEY_MONITOR_ARMED = "monitor_armed"
        private const val KEY_ENGINE_MODE = "engine_mode"
        private const val KEY_HUD_POSITION = "hud_position"
        private const val KEY_SUPPRESS_SYSTEM_POPUP = "suppress_system_popup"
        private const val KEY_DEFAULT_MINUTES = "default_auto_delete_minutes"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
