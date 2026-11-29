package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(val key: String, val label: String) {
    SYSTEM("system", "System"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light");

    companion object {
        fun fromKey(key: String?): AppThemeMode = when (key) {
            "dark", "darkroom" -> DARK
            "light", "daylight" -> LIGHT
            else -> SYSTEM
        }
    }
}

enum class MonitorEngineMode(val key: String, val label: String) {
    ZERO_BATTERY("zero_battery", "Zero-Battery"),
    TURBO_INSTANT("turbo_instant", "Turbo");

    companion object {
        fun fromKey(key: String?): MonitorEngineMode =
            entries.firstOrNull { it.key == key } ?: ZERO_BATTERY
    }
}

enum class HudPosition(val key: String, val label: String) {
    BOTTOM_DOCK("bottom", "Bottom"),
    TOP_ISLAND("top", "Top"),
    RIGHT_VERTICAL("right_vertical", "Vertical");

    val isVertical: Boolean
        get() = this == RIGHT_VERTICAL

    companion object {
        fun fromKey(key: String?): HudPosition =
            entries.firstOrNull { it.key == key } ?: BOTTOM_DOCK
    }
}

@Immutable
data class UserSettings(
    val monitorArmed: Boolean = true,
    val engineMode: MonitorEngineMode = MonitorEngineMode.ZERO_BATTERY,
    val hudPosition: HudPosition = HudPosition.BOTTOM_DOCK,
    val suppressSystemPopup: Boolean = true,
    val defaultAutoDeleteMinutes: Long = -1L,
    val overlayEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM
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
            themeMode = AppThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.key))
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
