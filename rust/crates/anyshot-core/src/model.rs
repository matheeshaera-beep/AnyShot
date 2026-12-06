use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ScreenshotStatus {
    Pending,
    Kept,
    Trashed,
    Deleted,
}

impl ScreenshotStatus {
    #[inline]
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Pending => "PENDING",
            Self::Kept => "KEPT",
            Self::Trashed => "TRASHED",
            Self::Deleted => "DELETED",
        }
    }

    #[inline]
    pub fn from_db_str(s: &str) -> Self {
        match s {
            "KEPT" => Self::Kept,
            "TRASHED" => Self::Trashed,
            "DELETED" => Self::Deleted,
            _ => Self::Pending,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Screenshot {
    pub id: i64,
    pub uri_string: String,
    pub file_path: String,
    pub file_name: String,
    pub captured_time_ms: i64,
    /// `-1` means kept permanently or undecided without a timer.
    pub deletion_time_ms: i64,
    pub status: ScreenshotStatus,
    pub file_size_bytes: i64,
    pub ocr_text: Option<String>,
    pub source_package: Option<String>,
    pub source_app_label: Option<String>,
    pub collection_id: Option<i64>,
    pub note: Option<String>,
    pub reminder_at_ms: Option<i64>,
    pub trashed_at_ms: Option<i64>,
    pub is_private_vault: bool,
    pub d_hash: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Collection {
    pub id: i64,
    pub name: String,
    pub icon_name: String,
    pub color_token: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum AppRuleActionMode {
    Default,
    CustomTimer,
    AlwaysKeep,
    SuppressHud,
}

impl AppRuleActionMode {
    #[inline]
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Default => "DEFAULT",
            Self::CustomTimer => "CUSTOM_TIMER",
            Self::AlwaysKeep => "ALWAYS_KEEP",
            Self::SuppressHud => "SUPPRESS_HUD",
        }
    }

    #[inline]
    pub fn from_db_str(s: &str) -> Self {
        match s {
            "CUSTOM_TIMER" => Self::CustomTimer,
            "ALWAYS_KEEP" => Self::AlwaysKeep,
            "SUPPRESS_HUD" => Self::SuppressHud,
            _ => Self::Default,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppRule {
    pub package_name: String,
    pub app_label: String,
    pub action_mode: AppRuleActionMode,
    pub custom_timer_ms: i64,
    pub collection_id: Option<i64>,
    pub suppress_hud: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum HudPosition {
    BottomDock,
    TopIsland,
    RightVertical,
}

impl HudPosition {
    #[inline]
    pub const fn label(self) -> &'static str {
        match self {
            Self::BottomDock => "Bottom Dock",
            Self::TopIsland => "Top Island",
            Self::RightVertical => "Right Vertical",
        }
    }

    #[inline]
    pub const fn is_vertical(self) -> bool {
        matches!(self, Self::RightVertical)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum AppThemeMode {
    System,
    Dark,
    Light,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CaptureEngineMode {
    ZeroBatteryJobScheduler,
    TurboInstantObserver,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AppSettings {
    pub monitor_armed: bool,
    pub engine_mode: CaptureEngineMode,
    pub hud_position: HudPosition,
    /// Valid range: `0.80..=1.25`
    pub hud_scale: f32,
    /// Normalized `0.0..=1.0` inside safe bounds; `< 0.0` uses preset.
    pub hud_pos_x: f32,
    pub hud_pos_y: f32,
    pub hud_position_locked: bool,
    pub suppress_system_popup: bool,
    /// `0` means Ask each time.
    pub default_auto_delete_minutes: u64,
    pub overlay_enabled: bool,
    pub theme_mode: AppThemeMode,
    pub hud_timeout_seconds: u32,
    /// `0` = Off (instant delete), `7` = 7 days, `30` = 30 days.
    pub trash_retention_days: u32,
    pub burn_after_use_enabled: bool,
    pub strip_exif_on_share: bool,
    pub auto_detect_pii_before_share: bool,
    pub biometric_vault_enabled: bool,
    pub onboarding_completed: bool,
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            monitor_armed: true,
            engine_mode: CaptureEngineMode::ZeroBatteryJobScheduler,
            hud_position: HudPosition::BottomDock,
            hud_scale: 1.0,
            hud_pos_x: -1.0,
            hud_pos_y: -1.0,
            hud_position_locked: false,
            suppress_system_popup: true,
            default_auto_delete_minutes: 0,
            overlay_enabled: true,
            theme_mode: AppThemeMode::Dark,
            hud_timeout_seconds: 8,
            trash_retention_days: 7,
            burn_after_use_enabled: false,
            strip_exif_on_share: true,
            auto_detect_pii_before_share: false,
            biometric_vault_enabled: false,
            onboarding_completed: true,
        }
    }
}

impl AppSettings {
    pub const MIN_HUD_SCALE: f32 = 0.75;
    pub const MAX_HUD_SCALE: f32 = 1.35;

    #[inline]
    pub fn has_custom_hud_position(&self) -> bool {
        (0.0..=1.0).contains(&self.hud_pos_x) && (0.0..=1.0).contains(&self.hud_pos_y)
    }

    #[inline]
    pub fn set_hud_scale(&mut self, scale: f32) {
        self.hud_scale = scale.clamp(Self::MIN_HUD_SCALE, Self::MAX_HUD_SCALE);
    }

    #[inline]
    pub fn set_custom_hud_position(&mut self, norm_x: f32, norm_y: f32) {
        self.hud_pos_x = norm_x.clamp(0.0, 1.0);
        self.hud_pos_y = norm_y.clamp(0.0, 1.0);
    }

    #[inline]
    pub fn reset_custom_hud_position(&mut self) {
        self.hud_pos_x = -1.0;
        self.hud_pos_y = -1.0;
    }
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct VaultStats {
    pub total_kept: usize,
    pub active_timers: usize,
    pub trashed_count: usize,
    pub total_deleted: usize,
    pub bytes_saved: u64,
}
