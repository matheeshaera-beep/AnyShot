use crate::model::{AppRule, AppRuleActionMode, ScreenshotStatus};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct ResolvedCaptureRule {
    pub status: ScreenshotStatus,
    pub deletion_time_ms: i64,
    pub collection_id: Option<i64>,
    pub should_show_hud: bool,
    pub should_auto_index_ocr: bool,
}

/// Zero-allocation deterministic resolver for per-app automation rules at capture time.
#[inline]
pub fn resolve_capture_rule(
    rule: Option<&AppRule>,
    default_auto_delete_minutes: u64,
    now_ms: i64,
) -> ResolvedCaptureRule {
    let default_deletion_ms = if default_auto_delete_minutes > 0 {
        now_ms.saturating_add((default_auto_delete_minutes as i64).saturating_mul(60_000))
    } else {
        -1
    };

    let Some(rule) = rule else {
        return ResolvedCaptureRule {
            status: ScreenshotStatus::Pending,
            deletion_time_ms: default_deletion_ms,
            collection_id: None,
            should_show_hud: true,
            should_auto_index_ocr: false,
        };
    };

    let show_hud = !rule.suppress_hud && rule.action_mode != AppRuleActionMode::SuppressHud;
    match rule.action_mode {
        AppRuleActionMode::AlwaysKeep => ResolvedCaptureRule {
            status: ScreenshotStatus::Kept,
            deletion_time_ms: -1,
            collection_id: rule.collection_id,
            should_show_hud: show_hud,
            should_auto_index_ocr: true,
        },
        AppRuleActionMode::CustomTimer => {
            let custom_deletion = if rule.custom_timer_ms > 0 {
                now_ms.saturating_add(rule.custom_timer_ms)
            } else {
                default_deletion_ms
            };
            ResolvedCaptureRule {
                status: ScreenshotStatus::Pending,
                deletion_time_ms: custom_deletion,
                collection_id: rule.collection_id,
                should_show_hud: show_hud,
                should_auto_index_ocr: false,
            }
        }
        AppRuleActionMode::SuppressHud => ResolvedCaptureRule {
            status: ScreenshotStatus::Pending,
            deletion_time_ms: if rule.custom_timer_ms > 0 {
                now_ms.saturating_add(rule.custom_timer_ms)
            } else {
                default_deletion_ms
            },
            collection_id: rule.collection_id,
            should_show_hud: false,
            should_auto_index_ocr: false,
        },
        AppRuleActionMode::Default => ResolvedCaptureRule {
            status: ScreenshotStatus::Pending,
            deletion_time_ms: if rule.custom_timer_ms > 0 {
                now_ms.saturating_add(rule.custom_timer_ms)
            } else {
                default_deletion_ms
            },
            collection_id: rule.collection_id,
            should_show_hud: show_hud,
            should_auto_index_ocr: false,
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_default_without_rule() {
        let now = 1_700_000_000_000;
        let resolved = resolve_capture_rule(None, 5, now);
        assert_eq!(resolved.status, ScreenshotStatus::Pending);
        assert_eq!(resolved.deletion_time_ms, now + 300_000);
        assert!(resolved.should_show_hud);
        assert!(!resolved.should_auto_index_ocr);
    }

    #[test]
    fn resolves_always_keep_with_collection_and_ocr() {
        let rule = AppRule {
            package_name: "com.bank.app".into(),
            app_label: "Bank".into(),
            action_mode: AppRuleActionMode::AlwaysKeep,
            custom_timer_ms: -1,
            collection_id: Some(3),
            suppress_hud: false,
        };
        let resolved = resolve_capture_rule(Some(&rule), 15, 1_000);
        assert_eq!(resolved.status, ScreenshotStatus::Kept);
        assert_eq!(resolved.deletion_time_ms, -1);
        assert_eq!(resolved.collection_id, Some(3));
        assert!(resolved.should_show_hud);
        assert!(resolved.should_auto_index_ocr);
    }

    #[test]
    fn resolves_suppress_hud() {
        let rule = AppRule {
            package_name: "com.game.app".into(),
            app_label: "Game".into(),
            action_mode: AppRuleActionMode::SuppressHud,
            custom_timer_ms: 60_000,
            collection_id: None,
            suppress_hud: true,
        };
        let resolved = resolve_capture_rule(Some(&rule), 0, 10_000);
        assert!(!resolved.should_show_hud);
        assert_eq!(resolved.deletion_time_ms, 70_000);
    }
}
