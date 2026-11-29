package com.anyshot.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MonitorEngineMode(val label: String) {
    ZERO_BATTERY("Zero-Battery"),
    TURBO_INSTANT("Turbo Instant")
}

enum class HudPosition(val label: String, val isVertical: Boolean) {
    BOTTOM_DOCK("Bottom Dock", false),
    TOP_ISLAND("Top Island", false),
    RIGHT_VERTICAL("Right Vertical", true)
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

/**
 * Strictly 5 primary actions in the collapsed floating HUD bar (customizable order).
 */
enum class HudPrimaryAction(val label: String) {
    KEEP("Keep"),
    TIMER("Timer"),
    OCR("OCR & QR"),
    SHARE("Share"),
    MORE("More Tools")
}

val DEFAULT_HUD_PRIMARY_ORDER: List<HudPrimaryAction> = listOf(
    HudPrimaryAction.KEEP,
    HudPrimaryAction.TIMER,
    HudPrimaryAction.OCR,
    HudPrimaryAction.SHARE,
    HudPrimaryAction.MORE
)

@Immutable
data class AppSettings(
    val monitorArmed: Boolean = true,
    val engineMode: MonitorEngineMode = MonitorEngineMode.ZERO_BATTERY,
    val hudPosition: HudPosition = HudPosition.BOTTOM_DOCK,
    val suppressSystemPopup: Boolean = true,
    val defaultAutoDeleteMinutes: Long = 0L, // 0 = Ask each time
    val overlayEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val maxRefreshRateEnabled: Boolean = true,
    val hudTimeoutSeconds: Int = 8,
    val hudPrimaryOrder: List<HudPrimaryAction> = DEFAULT_HUD_PRIMARY_ORDER,
    val trashRetentionDays: Int = 7, // 0 = Off (direct delete), 7 = 7 days, 30 = 30 days
    val copyAndBurnEnabled: Boolean = false,
    val shareAndBurnDefault: Boolean = false,
    val stripExifOnShare: Boolean = true,
    val autoDetectPiiBeforeShare: Boolean = false,
    val duplicateBurstDetection: Boolean = true,
    val biometricVaultEnabled: Boolean = false,
    val safSyncTreeUri: String = ""
)

class UserPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun readSettings(): AppSettings {
        val modeName = prefs.getString(KEY_ENGINE_MODE, MonitorEngineMode.ZERO_BATTERY.name)
        val engineMode = runCatching {
            MonitorEngineMode.valueOf(modeName ?: MonitorEngineMode.ZERO_BATTERY.name)
        }.getOrDefault(MonitorEngineMode.ZERO_BATTERY)

        val posName = prefs.getString(KEY_HUD_POSITION, HudPosition.BOTTOM_DOCK.name)
        val hudPos = runCatching {
            HudPosition.valueOf(posName ?: HudPosition.BOTTOM_DOCK.name)
        }.getOrDefault(HudPosition.BOTTOM_DOCK)

        val themeName = prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
        val themeMode = runCatching {
            AppThemeMode.valueOf(themeName ?: AppThemeMode.SYSTEM.name)
        }.getOrDefault(AppThemeMode.SYSTEM)

        val savedOrderRaw = prefs.getString(KEY_HUD_PRIMARY_ORDER, null)
        val parsedOrder = savedOrderRaw
            ?.split(",")
            ?.mapNotNull { token -> runCatching { HudPrimaryAction.valueOf(token.trim()) }.getOrNull() }
            ?.distinct()
            .orEmpty()
        val normalizedOrder = if (parsedOrder.size == HudPrimaryAction.entries.size) {
            parsedOrder
        } else {
            (parsedOrder + DEFAULT_HUD_PRIMARY_ORDER).distinct().take(5)
        }

        return AppSettings(
            monitorArmed = prefs.getBoolean(KEY_MONITOR_ARMED, true),
            engineMode = engineMode,
            hudPosition = hudPos,
            suppressSystemPopup = prefs.getBoolean(KEY_SUPPRESS_POPUP, true),
            defaultAutoDeleteMinutes = prefs.getLong(KEY_DEFAULT_TIMER_MINUTES, 0L),
            overlayEnabled = prefs.getBoolean(KEY_OVERLAY_ENABLED, true),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS_ENABLED, true),
            themeMode = themeMode,
            maxRefreshRateEnabled = prefs.getBoolean(KEY_MAX_REFRESH_RATE, true),
            hudTimeoutSeconds = prefs.getInt(KEY_HUD_TIMEOUT_SECONDS, 8),
            hudPrimaryOrder = normalizedOrder,
            trashRetentionDays = prefs.getInt(KEY_TRASH_RETENTION_DAYS, 7),
            copyAndBurnEnabled = prefs.getBoolean(KEY_COPY_AND_BURN, false),
            shareAndBurnDefault = prefs.getBoolean(KEY_SHARE_AND_BURN_DEFAULT, false),
            stripExifOnShare = prefs.getBoolean(KEY_STRIP_EXIF, true),
            autoDetectPiiBeforeShare = prefs.getBoolean(KEY_AUTO_DETECT_PII, false),
            duplicateBurstDetection = prefs.getBoolean(KEY_DUPLICATE_BURST, true),
            biometricVaultEnabled = prefs.getBoolean(KEY_BIOMETRIC_VAULT, false),
            safSyncTreeUri = prefs.getString(KEY_SAF_SYNC_TREE_URI, "").orEmpty()
        )
    }

    fun setMonitorArmed(armed: Boolean) = update(KEY_MONITOR_ARMED, armed)
    fun setEngineMode(mode: MonitorEngineMode) = updateString(KEY_ENGINE_MODE, mode.name)
    fun setHudPosition(pos: HudPosition) = updateString(KEY_HUD_POSITION, pos.name)
    fun setSuppressSystemPopup(enabled: Boolean) = update(KEY_SUPPRESS_POPUP, enabled)
    fun setDefaultAutoDeleteMinutes(minutes: Long) {
        prefs.edit().putLong(KEY_DEFAULT_TIMER_MINUTES, minutes).apply()
        _settings.value = readSettings()
    }
    fun setOverlayEnabled(enabled: Boolean) = update(KEY_OVERLAY_ENABLED, enabled)
    fun setHapticsEnabled(enabled: Boolean) = update(KEY_HAPTICS_ENABLED, enabled)
    fun setThemeMode(mode: AppThemeMode) = updateString(KEY_THEME_MODE, mode.name)
    fun setMaxRefreshRateEnabled(enabled: Boolean) = update(KEY_MAX_REFRESH_RATE, enabled)
    fun setHudTimeoutSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_HUD_TIMEOUT_SECONDS, seconds).apply()
        _settings.value = readSettings()
    }
    fun setHudPrimaryOrder(order: List<HudPrimaryAction>) {
        val normalized = (order + DEFAULT_HUD_PRIMARY_ORDER).distinct().take(5)
        updateString(KEY_HUD_PRIMARY_ORDER, normalized.joinToString(",") { it.name })
    }
    fun setTrashRetentionDays(days: Int) {
        prefs.edit().putInt(KEY_TRASH_RETENTION_DAYS, days).apply()
        _settings.value = readSettings()
    }
    fun setCopyAndBurnEnabled(enabled: Boolean) = update(KEY_COPY_AND_BURN, enabled)
    fun setShareAndBurnDefault(enabled: Boolean) = update(KEY_SHARE_AND_BURN_DEFAULT, enabled)
    fun setStripExifOnShare(enabled: Boolean) = update(KEY_STRIP_EXIF, enabled)
    fun setAutoDetectPiiBeforeShare(enabled: Boolean) = update(KEY_AUTO_DETECT_PII, enabled)
    fun setDuplicateBurstDetection(enabled: Boolean) = update(KEY_DUPLICATE_BURST, enabled)
    fun setBiometricVaultEnabled(enabled: Boolean) = update(KEY_BIOMETRIC_VAULT, enabled)
    fun setSafSyncTreeUri(uriString: String) = updateString(KEY_SAF_SYNC_TREE_URI, uriString)

    private fun update(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        _settings.value = readSettings()
    }

    private fun updateString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
        _settings.value = readSettings()
    }

    companion object {
        private const val PREFS_NAME = "anyshot_user_prefs"
        private const val KEY_MONITOR_ARMED = "monitor_armed"
        private const val KEY_ENGINE_MODE = "engine_mode"
        private const val KEY_HUD_POSITION = "hud_position"
        private const val KEY_SUPPRESS_POPUP = "suppress_system_popup"
        private const val KEY_DEFAULT_TIMER_MINUTES = "default_timer_minutes"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_MAX_REFRESH_RATE = "max_refresh_rate"
        private const val KEY_HUD_TIMEOUT_SECONDS = "hud_timeout_seconds"
        private const val KEY_HUD_PRIMARY_ORDER = "hud_primary_order"
        private const val KEY_TRASH_RETENTION_DAYS = "trash_retention_days"
        private const val KEY_COPY_AND_BURN = "copy_and_burn"
        private const val KEY_SHARE_AND_BURN_DEFAULT = "share_and_burn_default"
        private const val KEY_STRIP_EXIF = "strip_exif_on_share"
        private const val KEY_AUTO_DETECT_PII = "auto_detect_pii_before_share"
        private const val KEY_DUPLICATE_BURST = "duplicate_burst_detection"
        private const val KEY_BIOMETRIC_VAULT = "biometric_vault_enabled"
        private const val KEY_SAF_SYNC_TREE_URI = "saf_sync_tree_uri"
    }
}
