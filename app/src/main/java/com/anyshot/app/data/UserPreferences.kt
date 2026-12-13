package com.anyshot.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HudPosition(val label: String, val isVertical: Boolean) {
    BOTTOM_DOCK("Bottom", false),
    TOP_ISLAND("Top", false),
    RIGHT_VERTICAL("Side", true)
}

enum class HudBackdropStyle(val label: String) {
    LIQUID_GLASS("Liquid Glass"),
    FROSTED("Frosted"),
    TINTED("Color"),
    SOLID("Solid")
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

@Immutable
data class AppSettings(
    val monitorArmed: Boolean = true,
    val hudPosition: HudPosition = HudPosition.BOTTOM_DOCK,
    val hudScale: Float = 1.0f, // 0.75f..1.35f
    val hudPosX: Float = -1f,   // Normalized 0f..1f inside safe bounds; <0f uses preset
    val hudPosY: Float = -1f,   // Normalized 0f..1f inside safe bounds; <0f uses preset
    val hudPositionLocked: Boolean = false,
    val suppressSystemPopup: Boolean = true,
    val defaultAutoDeleteMinutes: Long = 0L, // 0 = Ask each time
    val overlayEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val hudTimeoutSeconds: Int = 5,
    val hudTimeoutMillis: Long = 5_000L,
    val useRootAccess: Boolean = false,
    val useShizukuAccess: Boolean = false,
    val liquidGlassEnabled: Boolean = false,
    val hudBackdropStyle: HudBackdropStyle = HudBackdropStyle.LIQUID_GLASS,
    val hudBlurStrength: Float = 0.75f,
    val trashRetentionDays: Int = 7, // 0 = Off (instant delete), 7 = 7 days, 30 = 30 days
    val burnAfterUseEnabled: Boolean = false,
    val stripExifOnShare: Boolean = true,
    val autoDetectPiiBeforeShare: Boolean = false,
    val biometricVaultEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false
) {
    val hasCustomHudPosition: Boolean
        get() = hudPosX in 0f..1f && hudPosY in 0f..1f
}

class UserPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun readSettings(): AppSettings {
        val posName = prefs.getString(KEY_HUD_POSITION, HudPosition.BOTTOM_DOCK.name)
        val hudPos = runCatching {
            HudPosition.valueOf(posName ?: HudPosition.BOTTOM_DOCK.name)
        }.getOrDefault(HudPosition.BOTTOM_DOCK)

        val themeName = prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
        val themeMode = runCatching {
            AppThemeMode.valueOf(themeName ?: AppThemeMode.SYSTEM.name)
        }.getOrDefault(AppThemeMode.SYSTEM)

        val legacyBurn = prefs.getBoolean(KEY_LEGACY_COPY_AND_BURN, false) ||
            prefs.getBoolean(KEY_LEGACY_SHARE_AND_BURN, false)
        val burnAfterUse = if (prefs.contains(KEY_BURN_AFTER_USE)) {
            prefs.getBoolean(KEY_BURN_AFTER_USE, false)
        } else {
            legacyBurn
        }

        val scale = prefs.getFloat(KEY_HUD_SCALE, 1.0f).coerceIn(MIN_HUD_SCALE, MAX_HUD_SCALE)
        val posX = prefs.getFloat(KEY_HUD_POS_X, -1f)
        val posY = prefs.getFloat(KEY_HUD_POS_Y, -1f)

        return AppSettings(
            monitorArmed = prefs.getBoolean(KEY_MONITOR_ARMED, true),
            hudPosition = hudPos,
            hudScale = scale,
            hudPosX = posX,
            hudPosY = posY,
            hudPositionLocked = prefs.getBoolean(KEY_HUD_POSITION_LOCKED, false),
            suppressSystemPopup = prefs.getBoolean(KEY_SUPPRESS_POPUP, true),
            defaultAutoDeleteMinutes = prefs.getLong(KEY_DEFAULT_TIMER_MINUTES, 0L),
            overlayEnabled = prefs.getBoolean(KEY_OVERLAY_ENABLED, true),
            themeMode = themeMode,
            hudTimeoutSeconds = prefs.getInt(KEY_HUD_TIMEOUT_SECONDS, 5),
            hudTimeoutMillis = if (prefs.contains(KEY_HUD_TIMEOUT_MILLIS)) {
                prefs.getLong(KEY_HUD_TIMEOUT_MILLIS, 5_000L)
            } else {
                val legacySec = prefs.getInt(KEY_HUD_TIMEOUT_SECONDS, 5)
                if (legacySec <= 0) 0L else (legacySec * 1000L).coerceIn(MIN_CUSTOM_HUD_TIMEOUT_MS, MAX_CUSTOM_HUD_TIMEOUT_MS)
            },
            useRootAccess = prefs.getBoolean(KEY_USE_ROOT_ACCESS, false),
            useShizukuAccess = prefs.getBoolean(KEY_USE_SHIZUKU_ACCESS, false),
            liquidGlassEnabled = prefs.getBoolean(KEY_LIQUID_GLASS, false),
            hudBackdropStyle = runCatching {
                HudBackdropStyle.valueOf(prefs.getString(KEY_HUD_BACKDROP_STYLE, HudBackdropStyle.LIQUID_GLASS.name) ?: HudBackdropStyle.LIQUID_GLASS.name)
            }.getOrDefault(HudBackdropStyle.LIQUID_GLASS),
            hudBlurStrength = prefs.getFloat(KEY_HUD_BLUR_STRENGTH, 0.75f).coerceIn(0f, 1f),
            trashRetentionDays = prefs.getInt(KEY_TRASH_RETENTION_DAYS, 7),
            burnAfterUseEnabled = burnAfterUse,
            stripExifOnShare = prefs.getBoolean(KEY_STRIP_EXIF, true),
            autoDetectPiiBeforeShare = prefs.getBoolean(KEY_AUTO_DETECT_PII, false),
            biometricVaultEnabled = prefs.getBoolean(KEY_BIOMETRIC_VAULT, false),
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        )
    }

    fun setMonitorArmed(armed: Boolean) = update(KEY_MONITOR_ARMED, armed)

    // HUD placement setters use synchronous commit() (like saveHudPlacement below) rather than
    // async apply(): an apply() write that has not flushed to disk yet is lost when the phone
    // shuts down/restarts, which reset the custom bar size to the default 1.0f after reboot.
    fun setHudPosition(pos: HudPosition) {
        prefs.edit()
            .putString(KEY_HUD_POSITION, pos.name)
            .putFloat(KEY_HUD_POS_X, -1f)
            .putFloat(KEY_HUD_POS_Y, -1f)
            .commit()
        _settings.value = readSettings()
    }

    fun setHudScale(scale: Float) {
        prefs.edit()
            .putFloat(KEY_HUD_SCALE, scale.coerceIn(MIN_HUD_SCALE, MAX_HUD_SCALE))
            .commit()
        _settings.value = readSettings()
    }

    fun setHudCustomPosition(normX: Float, normY: Float) {
        prefs.edit()
            .putFloat(KEY_HUD_POS_X, normX.coerceIn(0f, 1f))
            .putFloat(KEY_HUD_POS_Y, normY.coerceIn(0f, 1f))
            .commit()
        _settings.value = readSettings()
    }

    fun resetHudCustomPosition() {
        prefs.edit()
            .putFloat(KEY_HUD_POS_X, -1f)
            .putFloat(KEY_HUD_POS_Y, -1f)
            .commit()
        _settings.value = readSettings()
    }

    fun saveHudPlacement(pos: HudPosition, scale: Float, normX: Float?, normY: Float?) {
        val clampedScale = scale.coerceIn(MIN_HUD_SCALE, MAX_HUD_SCALE)
        val editor = prefs.edit()
            .putString(KEY_HUD_POSITION, pos.name)
            .putFloat(KEY_HUD_SCALE, clampedScale)
        if (normX != null && normY != null) {
            editor.putFloat(KEY_HUD_POS_X, normX.coerceIn(0f, 1f))
            editor.putFloat(KEY_HUD_POS_Y, normY.coerceIn(0f, 1f))
        } else {
            editor.putFloat(KEY_HUD_POS_X, -1f)
            editor.putFloat(KEY_HUD_POS_Y, -1f)
        }
        editor.commit()
        _settings.value = readSettings()
    }

    fun setHudPositionLocked(locked: Boolean) = update(KEY_HUD_POSITION_LOCKED, locked)

    fun setSuppressSystemPopup(enabled: Boolean) = update(KEY_SUPPRESS_POPUP, enabled)
    fun setDefaultAutoDeleteMinutes(minutes: Long) {
        prefs.edit().putLong(KEY_DEFAULT_TIMER_MINUTES, minutes).apply()
        _settings.value = readSettings()
    }
    fun setOverlayEnabled(enabled: Boolean) = update(KEY_OVERLAY_ENABLED, enabled)
    fun setThemeMode(mode: AppThemeMode) = updateString(KEY_THEME_MODE, mode.name)
    fun setHudTimeoutSeconds(seconds: Int) {
        val ms = if (seconds <= 0) 0L else (seconds * 1000L).coerceIn(MIN_CUSTOM_HUD_TIMEOUT_MS, MAX_CUSTOM_HUD_TIMEOUT_MS)
        setHudTimeoutMillis(ms)
    }

    fun setHudTimeoutMillis(millis: Long) {
        val clamped = if (millis <= 0L) 0L else millis.coerceIn(MIN_CUSTOM_HUD_TIMEOUT_MS, MAX_CUSTOM_HUD_TIMEOUT_MS)
        val sec = if (clamped <= 0L) 0 else ((clamped + 500L) / 1000L).toInt().coerceAtLeast(1)
        prefs.edit()
            .putLong(KEY_HUD_TIMEOUT_MILLIS, clamped)
            .putInt(KEY_HUD_TIMEOUT_SECONDS, sec)
            .apply()
        _settings.value = readSettings()
    }

    fun setUseRootAccess(enabled: Boolean) = update(KEY_USE_ROOT_ACCESS, enabled)
    fun setUseShizukuAccess(enabled: Boolean) = update(KEY_USE_SHIZUKU_ACCESS, enabled)
    fun setLiquidGlassEnabled(enabled: Boolean) = update(KEY_LIQUID_GLASS, enabled)
    fun setHudBackdropStyle(style: HudBackdropStyle) = updateString(KEY_HUD_BACKDROP_STYLE, style.name)
    fun setHudBlurStrength(strength: Float) {
        prefs.edit().putFloat(KEY_HUD_BLUR_STRENGTH, strength.coerceIn(0f, 1f)).apply()
        _settings.value = readSettings()
    }
    fun setTrashRetentionDays(days: Int) {
        prefs.edit().putInt(KEY_TRASH_RETENTION_DAYS, days).apply()
        _settings.value = readSettings()
    }
    fun setBurnAfterUseEnabled(enabled: Boolean) = update(KEY_BURN_AFTER_USE, enabled)
    fun setStripExifOnShare(enabled: Boolean) = update(KEY_STRIP_EXIF, enabled)
    fun setAutoDetectPiiBeforeShare(enabled: Boolean) = update(KEY_AUTO_DETECT_PII, enabled)
    fun setBiometricVaultEnabled(enabled: Boolean) = update(KEY_BIOMETRIC_VAULT, enabled)
    fun setOnboardingCompleted(completed: Boolean) = update(KEY_ONBOARDING_COMPLETED, completed)

    private fun update(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        _settings.value = readSettings()
    }

    private fun updateString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
        _settings.value = readSettings()
    }

    companion object {
        const val MIN_HUD_SCALE = 0.75f
        const val MAX_HUD_SCALE = 1.35f

        private const val PREFS_NAME = "anyshot_user_prefs"
        private const val KEY_MONITOR_ARMED = "monitor_armed"
        private const val KEY_HUD_POSITION = "hud_position"
        private const val KEY_HUD_SCALE = "hud_scale"
        private const val KEY_HUD_POS_X = "hud_pos_x"
        private const val KEY_HUD_POS_Y = "hud_pos_y"
        private const val KEY_HUD_POSITION_LOCKED = "hud_position_locked"
        private const val KEY_SUPPRESS_POPUP = "suppress_system_popup"
        private const val KEY_DEFAULT_TIMER_MINUTES = "default_timer_minutes"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_THEME_MODE = "theme_mode"
        const val MIN_CUSTOM_HUD_TIMEOUT_MS = 500L
        const val MAX_CUSTOM_HUD_TIMEOUT_MS = 40_000L
        private const val KEY_HUD_TIMEOUT_SECONDS = "hud_timeout_seconds"
        private const val KEY_HUD_TIMEOUT_MILLIS = "hud_timeout_millis"
        private const val KEY_USE_ROOT_ACCESS = "use_root_access"
        private const val KEY_USE_SHIZUKU_ACCESS = "use_shizuku_access"
        private const val KEY_LIQUID_GLASS = "liquid_glass_enabled"
        private const val KEY_HUD_BACKDROP_STYLE = "hud_backdrop_style"
        private const val KEY_HUD_BLUR_STRENGTH = "hud_blur_strength"
        private const val KEY_TRASH_RETENTION_DAYS = "trash_retention_days"
        private const val KEY_BURN_AFTER_USE = "burn_after_use"
        private const val KEY_LEGACY_COPY_AND_BURN = "copy_and_burn"
        private const val KEY_LEGACY_SHARE_AND_BURN = "share_and_burn_default"
        private const val KEY_STRIP_EXIF = "strip_exif_on_share"
        private const val KEY_AUTO_DETECT_PII = "auto_detect_pii_before_share"
        private const val KEY_BIOMETRIC_VAULT = "biometric_vault_enabled"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
    }
}
