//! Single-source-of-truth floating HUD layout solver, 120Hz RK4 spring physics,
//! and gesture arbitration engine for AnyShot's zero-Compose native overlay.

use crate::model::HudPosition;
use crate::motion::{rubber_band, Spring1D, Spring2D, SpringConfig};

pub const MIN_HUD_SCALE: f32 = 0.75;
pub const MAX_HUD_SCALE: f32 = 1.35;

pub const HUD_SLOT_MAIN: i32 = 0;
pub const HUD_SLOT_TIMER: i32 = 1;
pub const HUD_SLOT_MORE: i32 = 2;
pub const HUD_SLOT_OCR_RESULT: i32 = 3;
pub const HUD_SLOT_UNDO_TRASH: i32 = 4;

pub const ACTION_NONE: i32 = 0;
pub const ACTION_THUMBNAIL: i32 = 1;
pub const ACTION_KEEP: i32 = 2;
pub const ACTION_TIMER: i32 = 3;
pub const ACTION_EDIT: i32 = 4;
pub const ACTION_COPY_IMAGE: i32 = 5;
pub const ACTION_SHARE: i32 = 6;
pub const ACTION_DELETE: i32 = 7;
pub const ACTION_MORE: i32 = 8;
pub const ACTION_TIMER_1M: i32 = 9;
pub const ACTION_TIMER_5M: i32 = 10;
pub const ACTION_TIMER_15M: i32 = 11;
pub const ACTION_TIMER_1H: i32 = 12;
pub const ACTION_TIMER_24H: i32 = 13;
pub const ACTION_BACK: i32 = 14;
pub const ACTION_OCR: i32 = 15;
pub const ACTION_PIN: i32 = 16;
pub const ACTION_REDACT: i32 = 17;
pub const ACTION_SHARE_BURN: i32 = 18;
pub const ACTION_REMINDER: i32 = 19;
pub const ACTION_UNDO_TRASH: i32 = 20;
pub const ACTION_OPEN_SITE: i32 = 21;
pub const ACTION_OCR_LABEL: i32 = 22;
pub const ACTION_DELETED_LABEL: i32 = 23;
pub const ACTION_CAPTURE_MORE: i32 = 24;

pub const POINTER_DOWN: i32 = 0;
pub const POINTER_UP: i32 = 1;
pub const POINTER_MOVE: i32 = 2;
pub const POINTER_CANCEL: i32 = 3;

pub const DISMISS_NONE: i32 = 0;
pub const DISMISS_DOWN: i32 = 1;
pub const DISMISS_LEFT: i32 = 2;
pub const DISMISS_RIGHT: i32 = 3;

pub const FLAG_DIRTY_DRAW: i32 = 1 << 0;
pub const FLAG_DIRTY_WINDOW_POS: i32 = 1 << 1;
pub const FLAG_REQUEST_DISMISS: i32 = 1 << 2;
pub const FLAG_HAPTIC_LONG_PRESS: i32 = 1 << 3;
pub const FLAG_COMMIT_CUSTOM_POS: i32 = 1 << 4;
pub const FLAG_KEEP_TICKING: i32 = 1 << 5;
pub const FLAG_TAP_ACTION: i32 = 1 << 6;

pub const MAX_ELEMENTS: usize = 12;
pub const PARAM_COUNT: usize = 16;
pub const METRICS_COUNT: usize = 16;
pub const RECT_STRIDE: usize = 6;
pub const STATE_COUNT: usize = 24;

pub const LONG_PRESS_REPOSITION_MS: i64 = 260;
pub const MAX_UPWARD_RUBBER_BAND_DP: f32 = 16.0;
pub const UPWARD_RUBBER_COEFF: f32 = 0.55;
pub const DISMISS_DOWN_DISTANCE_DP: f32 = 56.0;
pub const DISMISS_DOWN_VELOCITY_DP_S: f32 = 800.0;
pub const DISMISS_SIDE_DISTANCE_DP: f32 = 80.0;
pub const DISMISS_SIDE_VELOCITY_DP_S: f32 = 900.0;

// Re-baselined 1.0x metrics: ~327dp horizontal (fits ~407dp at 1.25x cleanly without squishing).
const BASE_PAD_DP: f32 = 7.0;
const BASE_POD_DP: f32 = 35.0;
const BASE_POD_CORNER_DP: f32 = 13.0;
const BASE_ICON_DP: f32 = 17.5;
const BASE_THUMB_DP: f32 = 34.0;
const BASE_THUMB_CORNER_DP: f32 = 10.5;
const BASE_RING_GAP_DP: f32 = 2.0;
const BASE_POD_GAP_DP: f32 = 4.0;
const BASE_THUMB_GAP_H_DP: f32 = 6.0;
const BASE_THUMB_GAP_V_DP: f32 = 5.0;
const BASE_URL_CHIP_H_DP: f32 = 26.0;
const BASE_URL_CHIP_GAP_DP: f32 = 5.0;
const SAFE_MARGIN_DP: f32 = 10.0;

const CALM_ENTER: SpringConfig = SpringConfig {
    stiffness: 520.0,
    damping_ratio: 0.90,
    epsilon: 0.35,
};
const CALM_SNAP: SpringConfig = SpringConfig {
    stiffness: 480.0,
    damping_ratio: 0.86,
    epsilon: 0.35,
};
const CALM_EXIT: SpringConfig = SpringConfig {
    stiffness: 560.0,
    damping_ratio: 0.95,
    epsilon: 1.5,
};
const POD_PRESS: SpringConfig = SpringConfig {
    stiffness: 760.0,
    damping_ratio: 0.82,
    epsilon: 0.002,
};
const SPECULAR_GLIDE: SpringConfig = SpringConfig {
    stiffness: 620.0,
    damping_ratio: 0.92,
    epsilon: 0.004,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HudSlot {
    Main,
    Timer,
    More,
    OcrResult,
    UndoTrash,
}

impl HudSlot {
    #[inline]
    pub const fn from_i32(v: i32) -> Self {
        match v {
            HUD_SLOT_TIMER => Self::Timer,
            HUD_SLOT_MORE => Self::More,
            HUD_SLOT_OCR_RESULT => Self::OcrResult,
            HUD_SLOT_UNDO_TRASH => Self::UndoTrash,
            _ => Self::Main,
        }
    }

    #[inline]
    pub const fn as_i32(self) -> i32 {
        match self {
            Self::Main => HUD_SLOT_MAIN,
            Self::Timer => HUD_SLOT_TIMER,
            Self::More => HUD_SLOT_MORE,
            Self::OcrResult => HUD_SLOT_OCR_RESULT,
            Self::UndoTrash => HUD_SLOT_UNDO_TRASH,
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub struct HudLayoutInput {
    pub is_vertical: bool,
    pub scale: f32,
    pub density: f32,
    pub slot: HudSlot,
    pub has_actionable_url: bool,
    pub screen_w: i32,
    pub screen_h: i32,
    pub safe_left: i32,
    pub safe_top: i32,
    pub safe_right: i32,
    pub safe_bottom: i32,
    pub preset: HudPosition,
    pub has_custom_pos: bool,
    pub norm_x: f32,
    pub norm_y: f32,
    pub aux_label_w_px: f32,
}

impl HudLayoutInput {
    pub fn from_flat(p: &[f32]) -> Self {
        let g = |i: usize, def: f32| p.get(i).copied().filter(|v| v.is_finite()).unwrap_or(def);
        let preset = match g(11, 0.0).round() as i32 {
            1 => HudPosition::TopIsland,
            2 => HudPosition::RightVertical,
            _ => HudPosition::BottomDock,
        };
        let screen_w = (g(5, 1080.0).round() as i32).max(1);
        let screen_h = (g(6, 2400.0).round() as i32).max(1);
        let safe_l = (g(7, 0.0).round() as i32).clamp(0, screen_w - 1);
        let safe_t = (g(8, 0.0).round() as i32).clamp(0, screen_h - 1);
        let safe_r = (g(9, screen_w as f32).round() as i32).clamp(safe_l + 1, screen_w);
        let safe_b = (g(10, screen_h as f32).round() as i32).clamp(safe_t + 1, screen_h);
        Self {
            is_vertical: g(0, 0.0) > 0.5,
            scale: g(1, 1.0).clamp(MIN_HUD_SCALE, MAX_HUD_SCALE),
            density: g(2, 2.625).clamp(0.75, 6.0),
            slot: HudSlot::from_i32(g(3, 0.0).round() as i32),
            has_actionable_url: g(4, 0.0) > 0.5,
            screen_w,
            screen_h,
            safe_left: safe_l,
            safe_top: safe_t,
            safe_right: safe_r,
            safe_bottom: safe_b,
            preset,
            has_custom_pos: g(12, 0.0) > 0.5,
            norm_x: g(13, 0.5).clamp(0.0, 1.0),
            norm_y: g(14, 0.88).clamp(0.0, 1.0),
            aux_label_w_px: g(15, 0.0).max(0.0),
        }
    }
}

#[derive(Debug, Clone, Copy, Default)]
pub struct HudElementRect {
    pub action_id: i32,
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
    pub corner_px: f32,
}

#[derive(Debug, Clone, Copy)]
pub struct HudLayout {
    pub pill_w_px: f32,
    pub pill_h_px: f32,
    pub rest_x: f32,
    pub rest_y: f32,
    pub effective_scale: f32,
    pub pad_px: f32,
    pub pod_size_px: f32,
    pub pod_corner_px: f32,
    pub pill_corner_px: f32,
    pub icon_size_px: f32,
    pub thumb_size_px: f32,
    pub thumb_corner_px: f32,
    pub ring_gap_px: f32,
    pub norm_x: f32,
    pub norm_y: f32,
    pub element_count: usize,
    pub elements: [HudElementRect; MAX_ELEMENTS],
}

impl HudLayout {
    pub fn write_flat(&self, out_metrics: &mut [f32], out_rects: &mut [f32]) -> usize {
        if out_metrics.len() >= METRICS_COUNT {
            out_metrics[0] = self.pill_w_px;
            out_metrics[1] = self.pill_h_px;
            out_metrics[2] = self.rest_x;
            out_metrics[3] = self.rest_y;
            out_metrics[4] = self.effective_scale;
            out_metrics[5] = self.pad_px;
            out_metrics[6] = self.pod_size_px;
            out_metrics[7] = self.pod_corner_px;
            out_metrics[8] = self.pill_corner_px;
            out_metrics[9] = self.icon_size_px;
            out_metrics[10] = self.thumb_size_px;
            out_metrics[11] = self.thumb_corner_px;
            out_metrics[12] = self.ring_gap_px;
            out_metrics[13] = self.element_count as f32;
            out_metrics[14] = self.norm_x;
            out_metrics[15] = self.norm_y;
        }
        let max_rects = (out_rects.len() / RECT_STRIDE).min(self.element_count);
        for i in 0..max_rects {
            let r = self.elements[i];
            let base = i * RECT_STRIDE;
            out_rects[base] = r.action_id as f32;
            out_rects[base + 1] = r.left;
            out_rects[base + 2] = r.top;
            out_rects[base + 3] = r.right;
            out_rects[base + 4] = r.bottom;
            out_rects[base + 5] = r.corner_px;
        }
        max_rects
    }
}

fn slot_pods(slot: HudSlot, is_vertical: bool) -> &'static [i32] {
    match slot {
        HudSlot::Main => &[
            ACTION_KEEP,
            ACTION_TIMER,
            ACTION_EDIT,
            ACTION_COPY_IMAGE,
            ACTION_SHARE,
            ACTION_DELETE,
            ACTION_MORE,
        ],
        HudSlot::Timer => &[
            ACTION_TIMER_1M,
            ACTION_TIMER_5M,
            ACTION_TIMER_15M,
            ACTION_TIMER_1H,
            ACTION_TIMER_24H,
            ACTION_BACK,
        ],
        HudSlot::More => &[
            ACTION_CAPTURE_MORE,
            ACTION_OCR,
            ACTION_PIN,
            ACTION_REDACT,
            ACTION_SHARE_BURN,
            ACTION_REMINDER,
            ACTION_BACK,
        ],
        HudSlot::OcrResult => {
            if is_vertical {
                &[ACTION_BACK, ACTION_DELETE]
            } else {
                &[ACTION_OCR_LABEL, ACTION_DELETE]
            }
        }
        HudSlot::UndoTrash => {
            if is_vertical {
                &[ACTION_UNDO_TRASH]
            } else {
                &[ACTION_DELETED_LABEL, ACTION_UNDO_TRASH]
            }
        }
    }
}

fn measure_pill_unscaled(input: &HudLayoutInput, eff_scale: f32) -> (f32, f32) {
    let d = input.density;
    let s = eff_scale;
    let pad = BASE_PAD_DP * s * d;
    let pod = BASE_POD_DP * s * d;
    let pod_gap = BASE_POD_GAP_DP * s * d;
    let ring_gap = BASE_RING_GAP_DP * d;
    let thumb_outer = BASE_THUMB_DP * s * d + ring_gap * 2.0;
    let show_url = input.has_actionable_url && input.slot == HudSlot::Main;
    let url_h = if show_url {
        BASE_URL_CHIP_GAP_DP * s * d + BASE_URL_CHIP_H_DP * s * d
    } else {
        0.0
    };

    let pods = slot_pods(input.slot, input.is_vertical);
    if input.is_vertical {
        let thumb_gap = BASE_THUMB_GAP_V_DP * s * d;
        let pods_h = if pods.is_empty() {
            0.0
        } else {
            pods.len() as f32 * pod + (pods.len() - 1) as f32 * pod_gap
        };
        let content_w = thumb_outer.max(pod);
        let content_h = thumb_outer + thumb_gap + pods_h + url_h;
        (content_w + pad * 2.0, content_h + pad * 2.0)
    } else {
        let thumb_gap = BASE_THUMB_GAP_H_DP * s * d;
        let row_pods_w = match input.slot {
            HudSlot::OcrResult => {
                let label_w = input.aux_label_w_px.clamp(68.0 * s * d, 160.0 * s * d);
                let btn_w = 60.0 * s * d;
                label_w + 8.0 * s * d + btn_w
            }
            HudSlot::UndoTrash => {
                let label_w = 66.0 * s * d;
                let btn_w = 58.0 * s * d;
                label_w + 8.0 * s * d + btn_w
            }
            _ => {
                if pods.is_empty() {
                    0.0
                } else {
                    pods.len() as f32 * pod + (pods.len() - 1) as f32 * pod_gap
                }
            }
        };
        let content_w = thumb_outer + thumb_gap + row_pods_w;
        let content_h = thumb_outer.max(pod) + url_h;
        (content_w + pad * 2.0, content_h + pad * 2.0)
    }
}

/// Computes exact deterministic pill dimensions, hit-test rectangles, and clamped resting window
/// coordinates. Never mutates user-saved scale; auto-fits `effective_scale` uniformly if the
/// requested scale would exceed safe display bounds.
pub fn compute_hud_layout(input: &HudLayoutInput) -> HudLayout {
    let d = input.density.clamp(0.75, 6.0);
    let requested = input.scale.clamp(MIN_HUD_SCALE, MAX_HUD_SCALE);
    let safe_margin = (SAFE_MARGIN_DP * d).round();
    let avail_w = ((input.safe_right - input.safe_left) as f32 - safe_margin * 2.0).max(80.0);
    let avail_h = ((input.safe_bottom - input.safe_top) as f32 - safe_margin * 2.0).max(80.0);

    // Solve uniform proportional effective_scale so no single pod is ever squished or clipped.
    let (raw_w, raw_h) = measure_pill_unscaled(input, requested);
    let mut eff_scale = requested;
    if raw_w > avail_w || raw_h > avail_h {
        let ratio_w = avail_w / raw_w.max(1.0);
        let ratio_h = avail_h / raw_h.max(1.0);
        let factor = ratio_w.min(ratio_h).clamp(0.35, 1.0);
        eff_scale = (requested * factor).clamp(0.45, requested);
        // Refine one pass because ring_gap is density-only (non-scaled).
        let (check_w, check_h) = measure_pill_unscaled(input, eff_scale);
        if check_w > avail_w || check_h > avail_h {
            let f2 = (avail_w / check_w.max(1.0)).min(avail_h / check_h.max(1.0)).min(1.0);
            eff_scale = (eff_scale * f2 * 0.995).clamp(0.40, eff_scale);
        }
    }

    let pad = BASE_PAD_DP * eff_scale * d;
    let pod = BASE_POD_DP * eff_scale * d;
    let pod_corner = BASE_POD_CORNER_DP * eff_scale * d;
    let pill_corner_raw = pod_corner + pad;
    let icon = BASE_ICON_DP * eff_scale * d;
    let thumb = BASE_THUMB_DP * eff_scale * d;
    let thumb_corner = BASE_THUMB_CORNER_DP * eff_scale * d;
    let ring_gap = BASE_RING_GAP_DP * d;
    let thumb_outer = thumb + ring_gap * 2.0;
    let pod_gap = BASE_POD_GAP_DP * eff_scale * d;
    let show_url = input.has_actionable_url && input.slot == HudSlot::Main;
    let url_gap = BASE_URL_CHIP_GAP_DP * eff_scale * d;
    let url_h = BASE_URL_CHIP_H_DP * eff_scale * d;

    let (pill_w_f, pill_h_f) = measure_pill_unscaled(input, eff_scale);
    let pill_w = pill_w_f.ceil().min(avail_w.max(64.0));
    let pill_h = pill_h_f.ceil().min(avail_h.max(56.0));
    let pill_corner = pill_corner_raw.min(pill_w.min(pill_h) * 0.5);

    let mut elements = [HudElementRect::default(); MAX_ELEMENTS];
    let mut count = 0usize;
    let pods = slot_pods(input.slot, input.is_vertical);

    if input.is_vertical {
        let cx = pill_w * 0.5;
        let mut cursor_y = pad;
        elements[count] = HudElementRect {
            action_id: ACTION_THUMBNAIL,
            left: cx - thumb_outer * 0.5,
            top: cursor_y,
            right: cx + thumb_outer * 0.5,
            bottom: cursor_y + thumb_outer,
            corner_px: thumb_corner + ring_gap,
        };
        count += 1;
        cursor_y += thumb_outer + BASE_THUMB_GAP_V_DP * eff_scale * d;

        for &act in pods {
            if count >= MAX_ELEMENTS {
                break;
            }
            elements[count] = HudElementRect {
                action_id: act,
                left: cx - pod * 0.5,
                top: cursor_y,
                right: cx + pod * 0.5,
                bottom: cursor_y + pod,
                corner_px: pod_corner,
            };
            count += 1;
            cursor_y += pod + pod_gap;
        }
        if show_url && count < MAX_ELEMENTS {
            let chip_w = (pill_w - pad * 2.0).max(pod);
            let top = pill_h - pad - url_h;
            elements[count] = HudElementRect {
                action_id: ACTION_OPEN_SITE,
                left: cx - chip_w * 0.5,
                top,
                right: cx + chip_w * 0.5,
                bottom: top + url_h,
                corner_px: url_h * 0.5,
            };
            count += 1;
        }
    } else {
        let top_row_h = thumb_outer.max(pod);
        let row_cy = pad + top_row_h * 0.5;
        let mut cursor_x = pad;

        elements[count] = HudElementRect {
            action_id: ACTION_THUMBNAIL,
            left: cursor_x,
            top: row_cy - thumb_outer * 0.5,
            right: cursor_x + thumb_outer,
            bottom: row_cy + thumb_outer * 0.5,
            corner_px: thumb_corner + ring_gap,
        };
        count += 1;
        cursor_x += thumb_outer + BASE_THUMB_GAP_H_DP * eff_scale * d;

        match input.slot {
            HudSlot::OcrResult | HudSlot::UndoTrash => {
                let chip_h = (pod * 0.86).max(28.0 * d);
                let label_id = if input.slot == HudSlot::OcrResult {
                    ACTION_OCR_LABEL
                } else {
                    ACTION_DELETED_LABEL
                };
                let btn_id = if input.slot == HudSlot::OcrResult {
                    ACTION_DELETE
                } else {
                    ACTION_UNDO_TRASH
                };
                let btn_w = if input.slot == HudSlot::OcrResult {
                    60.0 * eff_scale * d
                } else {
                    58.0 * eff_scale * d
                };
                let gap = 8.0 * eff_scale * d;
                let avail_label = (pill_w - pad - cursor_x - gap - btn_w).max(48.0 * d);
                elements[count] = HudElementRect {
                    action_id: label_id,
                    left: cursor_x,
                    top: row_cy - chip_h * 0.5,
                    right: cursor_x + avail_label,
                    bottom: row_cy + chip_h * 0.5,
                    corner_px: chip_h * 0.5,
                };
                count += 1;
                let bx = cursor_x + avail_label + gap;
                elements[count] = HudElementRect {
                    action_id: btn_id,
                    left: bx,
                    top: row_cy - chip_h * 0.5,
                    right: (bx + btn_w).min(pill_w - pad),
                    bottom: row_cy + chip_h * 0.5,
                    corner_px: chip_h * 0.5,
                };
                count += 1;
            }
            _ => {
                for &act in pods {
                    if count >= MAX_ELEMENTS {
                        break;
                    }
                    elements[count] = HudElementRect {
                        action_id: act,
                        left: cursor_x,
                        top: row_cy - pod * 0.5,
                        right: cursor_x + pod,
                        bottom: row_cy + pod * 0.5,
                        corner_px: pod_corner,
                    };
                    count += 1;
                    cursor_x += pod + pod_gap;
                }
            }
        }

        if show_url && count < MAX_ELEMENTS {
            let chip_w = input
                .aux_label_w_px
                .clamp(92.0 * eff_scale * d, (pill_w - pad * 2.0).max(92.0 * eff_scale * d));
            let top = pad + top_row_h + url_gap;
            let cx = pill_w * 0.5;
            elements[count] = HudElementRect {
                action_id: ACTION_OPEN_SITE,
                left: cx - chip_w * 0.5,
                top,
                right: cx + chip_w * 0.5,
                bottom: top + url_h,
                corner_px: url_h * 0.5,
            };
            count += 1;
        }
    }

    let min_x = input.safe_left as f32 + safe_margin;
    let max_x = (input.safe_right as f32 - safe_margin - pill_w).max(min_x);
    let min_y = input.safe_top as f32 + safe_margin;
    let max_y = (input.safe_bottom as f32 - safe_margin - pill_h).max(min_y);

    let (rest_x, rest_y) = if input.has_custom_pos {
        let x = min_x + input.norm_x.clamp(0.0, 1.0) * (max_x - min_x);
        let y = min_y + input.norm_y.clamp(0.0, 1.0) * (max_y - min_y);
        (x.clamp(min_x, max_x).round(), y.clamp(min_y, max_y).round())
    } else {
        match input.preset {
            HudPosition::BottomDock => (
                (min_x + (max_x - min_x) * 0.5).round(),
                (max_y - (4.0 * d).round()).clamp(min_y, max_y).round(),
            ),
            HudPosition::TopIsland => (
                (min_x + (max_x - min_x) * 0.5).round(),
                (min_y + (4.0 * d).round()).clamp(min_y, max_y).round(),
            ),
            HudPosition::RightVertical => (
                max_x.round(),
                (min_y + (max_y - min_y) * 0.58).clamp(min_y, max_y).round(),
            ),
        }
    };

    let span_x = (max_x - min_x).max(1.0);
    let span_y = (max_y - min_y).max(1.0);
    let norm_x = ((rest_x - min_x) / span_x).clamp(0.0, 1.0);
    let norm_y = ((rest_y - min_y) / span_y).clamp(0.0, 1.0);

    HudLayout {
        pill_w_px: pill_w,
        pill_h_px: pill_h,
        rest_x,
        rest_y,
        effective_scale: eff_scale,
        pad_px: pad,
        pod_size_px: pod,
        pod_corner_px: pod_corner,
        pill_corner_px: pill_corner,
        icon_size_px: icon,
        thumb_size_px: thumb,
        thumb_corner_px: thumb_corner,
        ring_gap_px: ring_gap,
        norm_x,
        norm_y,
        element_count: count,
        elements,
    }
}

/// Evaluates whether a swipe release should dismiss the HUD. Swipe UP NEVER dismisses.
pub fn evaluate_swipe_dismiss(
    dx_px: f32,
    dy_px: f32,
    vel_x_px_s: f32,
    vel_y_px_s: f32,
    density: f32,
) -> i32 {
    let d = density.max(0.5);
    let dx_dp = dx_px / d;
    let dy_dp = dy_px / d;
    let vx_dp = vel_x_px_s / d;
    let vy_dp = vel_y_px_s / d;

    if dy_dp < 0.0 && dy_dp.abs() >= dx_dp.abs() {
        return DISMISS_NONE;
    }

    let horizontal = dx_dp.abs() > dy_dp.abs() * 1.1 || vx_dp.abs() > vy_dp.abs() * 1.25;
    if horizontal {
        if dx_dp >= DISMISS_SIDE_DISTANCE_DP || vx_dp >= DISMISS_SIDE_VELOCITY_DP_S {
            DISMISS_RIGHT
        } else if dx_dp <= -DISMISS_SIDE_DISTANCE_DP || vx_dp <= -DISMISS_SIDE_VELOCITY_DP_S {
            DISMISS_LEFT
        } else {
            DISMISS_NONE
        }
    } else if dy_dp >= DISMISS_DOWN_DISTANCE_DP || vy_dp >= DISMISS_DOWN_VELOCITY_DP_S {
        DISMISS_DOWN
    } else {
        DISMISS_NONE
    }
}

#[inline]
pub fn compute_upward_rubber_band_px(raw_dy_px: f32, density: f32) -> f32 {
    if raw_dy_px >= 0.0 {
        return raw_dy_px;
    }
    let max_give = MAX_UPWARD_RUBBER_BAND_DP * density.max(0.5);
    rubber_band(raw_dy_px, max_give, UPWARD_RUBBER_COEFF).clamp(-max_give, 0.0)
}

#[derive(Debug, Clone)]
pub struct HudSession {
    pub input: HudLayoutInput,
    pub layout: HudLayout,
    pub locked: bool,
    pub timeout_ms: u64,
    pub countdown_progress: f32,
    pub is_paused: bool,
    pub is_closing: bool,
    pub dismiss_direction: i32,

    win_spring: Spring2D,
    reposition_glow: Spring1D,
    touch_intensity: Spring1D,
    pod_press_scale: Spring1D,

    touch_x: f32,
    touch_y: f32,
    pressed_action_id: i32,
    pending_tap_action_id: i32,

    pointer_active: bool,
    down_time_ms: i64,
    down_raw_x: f32,
    down_raw_y: f32,
    last_raw_x: f32,
    last_raw_y: f32,
    last_time_ms: i64,
    vel_x_px_s: f32,
    vel_y_px_s: f32,
    start_win_x: f32,
    start_win_y: f32,
    is_move_mode: bool,
    is_swipe_mode: bool,
    pending_haptic: bool,
    pending_commit_pos: bool,
    last_emitted_win_x: i32,
    last_emitted_win_y: i32,
}

impl HudSession {
    pub fn new(input: HudLayoutInput, locked: bool, timeout_ms: u64) -> Self {
        let layout = compute_hud_layout(&input);
        let mut s = Self {
            input,
            layout,
            locked,
            timeout_ms,
            countdown_progress: 1.0,
            is_paused: false,
            is_closing: false,
            dismiss_direction: DISMISS_NONE,
            win_spring: Spring2D::new(layout.rest_x, layout.rest_y, CALM_ENTER),
            reposition_glow: Spring1D::new(0.0, SPECULAR_GLIDE),
            touch_intensity: Spring1D::new(0.0, SPECULAR_GLIDE),
            pod_press_scale: Spring1D::new(1.0, POD_PRESS),
            touch_x: -1000.0,
            touch_y: -1000.0,
            pressed_action_id: ACTION_NONE,
            pending_tap_action_id: ACTION_NONE,
            pointer_active: false,
            down_time_ms: 0,
            down_raw_x: 0.0,
            down_raw_y: 0.0,
            last_raw_x: 0.0,
            last_raw_y: 0.0,
            last_time_ms: 0,
            vel_x_px_s: 0.0,
            vel_y_px_s: 0.0,
            start_win_x: layout.rest_x,
            start_win_y: layout.rest_y,
            is_move_mode: false,
            is_swipe_mode: false,
            pending_haptic: false,
            pending_commit_pos: false,
            last_emitted_win_x: layout.rest_x.round() as i32,
            last_emitted_win_y: layout.rest_y.round() as i32,
        };
        s.start_enter();
        s
    }

    fn offscreen_anchor(&self, direction: i32) -> (f32, f32) {
        let pad_off = (44.0 * self.input.density).round();
        let w = self.layout.pill_w_px;
        let h = self.layout.pill_h_px;
        let sw = self.input.screen_w as f32;
        let sh = self.input.screen_h as f32;
        match direction {
            DISMISS_LEFT => (-w - pad_off, self.win_spring.y.value),
            DISMISS_RIGHT => (sw + pad_off, self.win_spring.y.value),
            DISMISS_DOWN => (self.win_spring.x.value, sh + h + pad_off),
            _ => match self.input.preset {
                HudPosition::TopIsland => (self.layout.rest_x, -h - pad_off),
                HudPosition::RightVertical => (sw + pad_off, self.layout.rest_y),
                HudPosition::BottomDock => (self.layout.rest_x, sh + h + pad_off),
            },
        }
    }

    pub fn start_enter(&mut self) {
        self.is_closing = false;
        self.dismiss_direction = DISMISS_NONE;
        let (sx, sy) = self.offscreen_anchor(DISMISS_NONE);
        self.win_spring.x = Spring1D::new(sx, CALM_ENTER);
        self.win_spring.y = Spring1D::new(sy, CALM_ENTER);
        self.win_spring.set_target(self.layout.rest_x, self.layout.rest_y);
        self.last_emitted_win_x = i32::MIN;
        self.last_emitted_win_y = i32::MIN;
    }

    pub fn start_exit(&mut self, direction: i32) {
        if self.is_closing {
            return;
        }
        self.is_closing = true;
        self.dismiss_direction = direction;
        let (ex, ey) = self.offscreen_anchor(direction);
        self.win_spring.x.config = CALM_EXIT;
        self.win_spring.y.config = CALM_EXIT;
        self.win_spring.set_target(ex, ey);
    }

    pub fn reconfigure(
        &mut self,
        input: HudLayoutInput,
        locked: bool,
        timeout_ms: u64,
        reset_countdown: bool,
    ) {
        self.input = input;
        self.locked = locked;
        self.timeout_ms = timeout_ms;
        self.layout = compute_hud_layout(&input);
        if reset_countdown {
            self.countdown_progress = 1.0;
        }
        if !self.is_closing && !self.is_move_mode && !self.is_swipe_mode {
            self.win_spring.x.config = CALM_SNAP;
            self.win_spring.y.config = CALM_SNAP;
            self.win_spring.set_target(self.layout.rest_x, self.layout.rest_y);
        }
    }

    pub fn set_paused(&mut self, paused: bool) {
        self.is_paused = paused;
    }

    pub fn hit_test(&self, local_x: f32, local_y: f32) -> i32 {
        let slop = 2.0 * self.input.density;
        for i in 0..self.layout.element_count {
            let r = self.layout.elements[i];
            if local_x >= r.left - slop
                && local_x <= r.right + slop
                && local_y >= r.top - slop
                && local_y <= r.bottom + slop
            {
                return r.action_id;
            }
        }
        ACTION_NONE
    }

    fn clamp_win(&self, x: f32, y: f32) -> (f32, f32) {
        let safe_margin = (SAFE_MARGIN_DP * self.input.density).round();
        let min_x = self.input.safe_left as f32 + safe_margin;
        let max_x = (self.input.safe_right as f32 - safe_margin - self.layout.pill_w_px).max(min_x);
        let min_y = self.input.safe_top as f32 + safe_margin;
        let max_y = (self.input.safe_bottom as f32 - safe_margin - self.layout.pill_h_px).max(min_y);
        (x.clamp(min_x, max_x), y.clamp(min_y, max_y))
    }

    fn compute_norm_from_win(&self, x: f32, y: f32) -> (f32, f32) {
        let safe_margin = (SAFE_MARGIN_DP * self.input.density).round();
        let min_x = self.input.safe_left as f32 + safe_margin;
        let max_x = (self.input.safe_right as f32 - safe_margin - self.layout.pill_w_px).max(min_x + 1.0);
        let min_y = self.input.safe_top as f32 + safe_margin;
        let max_y = (self.input.safe_bottom as f32 - safe_margin - self.layout.pill_h_px).max(min_y + 1.0);
        (
            ((x - min_x) / (max_x - min_x)).clamp(0.0, 1.0),
            ((y - min_y) / (max_y - min_y)).clamp(0.0, 1.0),
        )
    }

    pub fn on_pointer(
        &mut self,
        action: i32,
        local_x: f32,
        local_y: f32,
        raw_x: f32,
        raw_y: f32,
        event_time_ms: i64,
    ) -> i32 {
        if self.is_closing {
            return 0;
        }
        let mut flags = FLAG_DIRTY_DRAW | FLAG_KEEP_TICKING;
        let touch_slop = 8.0 * self.input.density;

        match action {
            POINTER_DOWN => {
                self.pointer_active = true;
                self.down_time_ms = event_time_ms;
                self.last_time_ms = event_time_ms;
                self.down_raw_x = raw_x;
                self.down_raw_y = raw_y;
                self.last_raw_x = raw_x;
                self.last_raw_y = raw_y;
                self.vel_x_px_s = 0.0;
                self.vel_y_px_s = 0.0;
                self.start_win_x = self.win_spring.x.value;
                self.start_win_y = self.win_spring.y.value;
                self.is_move_mode = false;
                self.is_swipe_mode = false;
                self.is_paused = true;
                self.touch_x = local_x;
                self.touch_y = local_y;
                self.touch_intensity.set_target(1.0);
                self.pressed_action_id = self.hit_test(local_x, local_y);
                self.pending_tap_action_id = ACTION_NONE;
                if self.pressed_action_id != ACTION_NONE {
                    self.pod_press_scale.set_target(0.92);
                }
            }
            POINTER_MOVE => {
                if !self.pointer_active {
                    return 0;
                }
                let dt_ms = (event_time_ms - self.last_time_ms).max(1) as f32;
                let inst_vx = (raw_x - self.last_raw_x) * (1000.0 / dt_ms);
                let inst_vy = (raw_y - self.last_raw_y) * (1000.0 / dt_ms);
                self.vel_x_px_s = self.vel_x_px_s * 0.45 + inst_vx * 0.55;
                self.vel_y_px_s = self.vel_y_px_s * 0.45 + inst_vy * 0.55;
                self.last_raw_x = raw_x;
                self.last_raw_y = raw_y;
                self.last_time_ms = event_time_ms;

                self.touch_x = local_x;
                self.touch_y = local_y;

                let dx = raw_x - self.down_raw_x;
                let dy = raw_y - self.down_raw_y;
                let dist = (dx * dx + dy * dy).sqrt();

                if !self.is_move_mode && !self.is_swipe_mode {
                    if dist > touch_slop {
                        self.is_swipe_mode = true;
                        self.pressed_action_id = ACTION_NONE;
                        self.pod_press_scale.set_target(1.0);
                    } else if !self.locked
                        && (event_time_ms - self.down_time_ms) >= LONG_PRESS_REPOSITION_MS
                    {
                        self.enter_reposition_mode();
                        flags |= FLAG_HAPTIC_LONG_PRESS;
                    }
                }

                if self.is_move_mode {
                    let (cx, cy) = self.clamp_win(self.start_win_x + dx, self.start_win_y + dy);
                    self.win_spring.x.value = cx;
                    self.win_spring.y.value = cy;
                    self.win_spring.x.velocity = 0.0;
                    self.win_spring.y.velocity = 0.0;
                    self.win_spring.set_target(cx, cy);
                    flags |= FLAG_DIRTY_WINDOW_POS;
                } else if self.is_swipe_mode {
                    let horiz = dx.abs() > dy.abs() * 1.1;
                    let (nx, ny) = if horiz {
                        (self.start_win_x + dx, self.start_win_y)
                    } else {
                        let eff_dy = compute_upward_rubber_band_px(dy, self.input.density);
                        (self.start_win_x, self.start_win_y + eff_dy)
                    };
                    self.win_spring.x.value = nx;
                    self.win_spring.y.value = ny;
                    self.win_spring.x.velocity = 0.0;
                    self.win_spring.y.velocity = 0.0;
                    self.win_spring.set_target(nx, ny);
                    flags |= FLAG_DIRTY_WINDOW_POS;
                }
            }
            POINTER_UP | POINTER_CANCEL => {
                if !self.pointer_active {
                    return 0;
                }
                self.pointer_active = false;
                self.touch_intensity.set_target(0.0);
                self.pod_press_scale.set_target(1.0);

                if self.is_move_mode {
                    self.is_move_mode = false;
                    self.reposition_glow.set_target(0.0);
                    let (cx, cy) = self.clamp_win(self.win_spring.x.value, self.win_spring.y.value);
                    self.layout.rest_x = cx.round();
                    self.layout.rest_y = cy.round();
                    let (nx, ny) = self.compute_norm_from_win(self.layout.rest_x, self.layout.rest_y);
                    self.layout.norm_x = nx;
                    self.layout.norm_y = ny;
                    self.input.has_custom_pos = true;
                    self.input.norm_x = nx;
                    self.input.norm_y = ny;
                    self.win_spring.x.config = CALM_SNAP;
                    self.win_spring.y.config = CALM_SNAP;
                    self.win_spring.set_target(self.layout.rest_x, self.layout.rest_y);
                    self.pending_commit_pos = true;
                    self.is_paused = self.input.slot != HudSlot::Main;
                    flags |= FLAG_COMMIT_CUSTOM_POS | FLAG_DIRTY_WINDOW_POS;
                } else if self.is_swipe_mode {
                    self.is_swipe_mode = false;
                    let dx = raw_x - self.down_raw_x;
                    let dy = raw_y - self.down_raw_y;
                    let dir = if action == POINTER_CANCEL {
                        DISMISS_NONE
                    } else {
                        evaluate_swipe_dismiss(dx, dy, self.vel_x_px_s, self.vel_y_px_s, self.input.density)
                    };
                    if dir != DISMISS_NONE {
                        self.start_exit(dir);
                    } else {
                        self.win_spring.x.config = CALM_SNAP;
                        self.win_spring.y.config = CALM_SNAP;
                        self.win_spring.set_target(self.layout.rest_x, self.layout.rest_y);
                        self.is_paused = self.input.slot != HudSlot::Main;
                    }
                    flags |= FLAG_DIRTY_WINDOW_POS;
                } else {
                    let up_hit = self.hit_test(local_x, local_y);
                    if action == POINTER_UP
                        && self.pressed_action_id != ACTION_NONE
                        && up_hit == self.pressed_action_id
                    {
                        self.pending_tap_action_id = up_hit;
                        flags |= FLAG_TAP_ACTION;
                    }
                    self.pressed_action_id = ACTION_NONE;
                    self.is_paused = self.input.slot != HudSlot::Main;
                }
            }
            _ => {}
        }
        flags
    }

    fn enter_reposition_mode(&mut self) {
        self.is_move_mode = true;
        self.pressed_action_id = ACTION_NONE;
        self.pod_press_scale.set_target(1.0);
        self.reposition_glow.set_target(1.0);
        self.pending_haptic = true;
    }

    /// Advances physics, long-press timer, and countdown by `dt_sec`. Zero heap allocations.
    pub fn step(&mut self, dt_sec: f32, out_state: &mut [f32; STATE_COUNT]) -> i32 {
        let dt = if dt_sec.is_finite() && dt_sec > 0.0 {
            dt_sec.clamp(1.0 / 480.0, 1.0 / 24.0)
        } else {
            1.0 / 120.0
        };

        let mut flags = 0i32;

        // Check hold-to-reposition while finger is stationary (without requiring MOVE events).
        if self.pointer_active && !self.is_move_mode && !self.is_swipe_mode && !self.locked {
            self.last_time_ms += (dt * 1000.0).round() as i64;
            if (self.last_time_ms - self.down_time_ms) >= LONG_PRESS_REPOSITION_MS {
                self.enter_reposition_mode();
            }
        }

        if self.pending_haptic {
            self.pending_haptic = false;
            flags |= FLAG_HAPTIC_LONG_PRESS | FLAG_DIRTY_DRAW;
        }
        if self.pending_commit_pos {
            self.pending_commit_pos = false;
            flags |= FLAG_COMMIT_CUSTOM_POS;
        }

        let mut ticking = self.pointer_active;

        if !self.is_move_mode && !self.is_swipe_mode {
            let win_moving = self.win_spring.step(dt);
            if win_moving {
                ticking = true;
            }
            if self.is_closing && !win_moving {
                flags |= FLAG_REQUEST_DISMISS;
            }
        }

        let glow_moving = self.reposition_glow.step(dt);
        let touch_moving = self.touch_intensity.step(dt);
        let press_moving = self.pod_press_scale.step(dt);
        if glow_moving || touch_moving || press_moving {
            flags |= FLAG_DIRTY_DRAW;
            ticking = true;
        }

        // Countdown timer progression
        if !self.is_closing && !self.is_paused && self.timeout_ms > 0 {
            let prev = self.countdown_progress;
            let step_frac = (dt * 1000.0) / (self.timeout_ms as f32);
            self.countdown_progress = (self.countdown_progress - step_frac).clamp(0.0, 1.0);
            if (self.countdown_progress - prev).abs() > 0.0002 {
                flags |= FLAG_DIRTY_DRAW;
            }
            if self.countdown_progress <= 0.0005 {
                self.start_exit(DISMISS_NONE);
                ticking = true;
            } else {
                ticking = true;
            }
        }

        let cur_x = self.win_spring.x.value.round() as i32;
        let cur_y = self.win_spring.y.value.round() as i32;
        if cur_x != self.last_emitted_win_x || cur_y != self.last_emitted_win_y {
            self.last_emitted_win_x = cur_x;
            self.last_emitted_win_y = cur_y;
            flags |= FLAG_DIRTY_WINDOW_POS;
        }

        if self.pending_tap_action_id != ACTION_NONE {
            flags |= FLAG_TAP_ACTION;
        }
        if ticking && (flags & FLAG_REQUEST_DISMISS) == 0 {
            flags |= FLAG_KEEP_TICKING;
        }

        let is_warning = self.timeout_ms > 0 && self.countdown_progress < 0.20;
        out_state[0] = self.win_spring.x.value;
        out_state[1] = self.win_spring.y.value;
        out_state[2] = self.layout.rest_x;
        out_state[3] = self.layout.rest_y;
        out_state[4] = self.layout.pill_w_px;
        out_state[5] = self.layout.pill_h_px;
        out_state[6] = self.layout.effective_scale;
        out_state[7] = self.reposition_glow.value;
        out_state[8] = self.touch_x;
        out_state[9] = self.touch_y;
        out_state[10] = self.touch_intensity.value;
        out_state[11] = self.countdown_progress;
        out_state[12] = self.layout.norm_x;
        out_state[13] = self.layout.norm_y;
        out_state[14] = self.pressed_action_id as f32;
        out_state[15] = self.pod_press_scale.value;
        out_state[16] = self.pending_tap_action_id as f32;
        out_state[17] = self.dismiss_direction as f32;
        out_state[18] = if self.is_move_mode { 1.0 } else { 0.0 };
        out_state[19] = if is_warning { 1.0 } else { 0.0 };
        out_state[20] = if self.is_closing { 1.0 } else { 0.0 };
        out_state[21] = 0.0;
        out_state[22] = 0.0;
        out_state[23] = 0.0;

        self.pending_tap_action_id = ACTION_NONE;
        flags
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pixel7a_portrait(scale: f32) -> HudLayoutInput {
        HudLayoutInput {
            is_vertical: false,
            scale,
            density: 2.625,
            slot: HudSlot::Main,
            has_actionable_url: false,
            screen_w: 1080,
            screen_h: 2400,
            safe_left: 0,
            safe_top: 110,
            safe_right: 1080,
            safe_bottom: 2336,
            preset: HudPosition::BottomDock,
            has_custom_pos: false,
            norm_x: 0.5,
            norm_y: 0.88,
            aux_label_w_px: 0.0,
        }
    }

    #[test]
    fn more_starts_with_capture_and_keeps_the_back_button() {
        let mut input = pixel7a_portrait(1.34);
        input.slot = HudSlot::More;
        for vertical in [false, true] {
            input.is_vertical = vertical;
            let layout = compute_hud_layout(&input);
            assert_eq!(layout.element_count, 8);
            assert_eq!(layout.elements[1].action_id, ACTION_CAPTURE_MORE);
            assert_eq!(layout.elements[7].action_id, ACTION_BACK);
        }
    }

    #[test]
    fn layout_rebaselined_1x_and_125x_fit_pixel_7a_without_squishing() {
        let l1 = compute_hud_layout(&pixel7a_portrait(1.0));
        assert!((l1.effective_scale - 1.0).abs() < 0.001);
        let width_dp = l1.pill_w_px / 2.625;
        assert!(width_dp > 315.0 && width_dp < 340.0, "got {width_dp}dp");
        assert_eq!(l1.element_count, 8); // thumbnail + 7 main pods

        // Check all 7 pods have strictly identical width (zero squishing)
        let first_pod_w = l1.elements[1].right - l1.elements[1].left;
        for i in 2..8 {
            let w = l1.elements[i].right - l1.elements[i].left;
            assert!((w - first_pod_w).abs() < 0.01, "pod {i} squished: {w} vs {first_pod_w}");
        }

        // Narrow 360dp portrait phone at 1.35x: must uniformly auto-fit inside safe bounds
        let mut narrow = pixel7a_portrait(1.35);
        narrow.screen_w = 945; // 360dp at 2.625
        narrow.safe_right = 945;
        let ln = compute_hud_layout(&narrow);
        let safe_avail = 945.0 - 2.0 * (10.0 * 2.625_f32).round();
        assert!(ln.pill_w_px <= safe_avail + 0.5);
        assert!(ln.effective_scale < 1.35);
        let pw = ln.elements[1].right - ln.elements[1].left;
        for i in 2..8 {
            let w = ln.elements[i].right - ln.elements[i].left;
            assert!((w - pw).abs() < 0.01, "pod {i} squished on narrow screen");
        }
    }

    #[test]
    fn landscape_right_vertical_autofits_height_uniformly() {
        let input = HudLayoutInput {
            is_vertical: true,
            scale: 1.35,
            density: 2.625,
            slot: HudSlot::Main,
            has_actionable_url: false,
            screen_w: 2400,
            screen_h: 945, // 360dp landscape height
            safe_left: 110,
            safe_top: 0,
            safe_right: 2336,
            safe_bottom: 945,
            preset: HudPosition::RightVertical,
            has_custom_pos: false,
            norm_x: 1.0,
            norm_y: 0.55,
            aux_label_w_px: 0.0,
        };
        let layout = compute_hud_layout(&input);
        let avail_h = 945.0 - 2.0 * (10.0 * 2.625_f32).round();
        assert!(layout.pill_h_px <= avail_h + 0.5, "pill_h={} > avail={}", layout.pill_h_px, avail_h);
        let ph = layout.elements[1].bottom - layout.elements[1].top;
        for i in 2..8 {
            let h = layout.elements[i].bottom - layout.elements[i].top;
            assert!((h - ph).abs() < 0.01);
        }
    }

    #[test]
    fn session_step_clamps_nan_zero_and_huge_dt() {
        let mut session = HudSession::new(pixel7a_portrait(1.1), false, 5_000);
        let mut out = [0.0f32; STATE_COUNT];
        for bad_dt in [0.0, f32::NAN, -1.0, 5.0] {
            session.step(bad_dt, &mut out);
            assert!(out[0].is_finite() && out[1].is_finite());
        }
        // Converges cleanly to rest_x, rest_y within 120 frames at 120Hz
        for _ in 0..120 {
            session.step(1.0 / 120.0, &mut out);
        }
        assert!((out[0] - out[2]).abs() < 1.0);
        assert!((out[1] - out[3]).abs() < 1.0);
    }

    #[test]
    fn swipe_up_never_dismisses_and_springs_back() {
        let mut session = HudSession::new(pixel7a_portrait(1.0), false, 0);
        let mut out = [0.0f32; STATE_COUNT];
        for _ in 0..100 {
            session.step(1.0 / 120.0, &mut out);
        }
        let rest_y = out[3];
        let d = 2.625;
        session.on_pointer(POINTER_DOWN, 100.0, 40.0, 500.0, rest_y + 40.0, 1000);
        session.on_pointer(POINTER_MOVE, 100.0, -460.0, 500.0, rest_y - 500.0 * d, 1050);
        session.step(1.0 / 120.0, &mut out);
        assert!(out[1] < rest_y);
        assert!(out[1] >= rest_y - MAX_UPWARD_RUBBER_BAND_DP * d - 1.0);

        let flags = session.on_pointer(POINTER_UP, 100.0, -460.0, 500.0, rest_y - 500.0 * d, 1060);
        assert_eq!(flags & FLAG_REQUEST_DISMISS, 0);
        assert!(!session.is_closing);

        for _ in 0..120 {
            session.step(1.0 / 120.0, &mut out);
        }
        assert!((out[1] - rest_y).abs() < 1.0);
    }

    #[test]
    fn position_lock_blocks_260ms_hold_while_unlocked_triggers_haptic_and_commit() {
        let mut locked_s = HudSession::new(pixel7a_portrait(1.0), true, 0);
        let mut out = [0.0f32; STATE_COUNT];
        locked_s.on_pointer(POINTER_DOWN, 50.0, 40.0, 300.0, 1800.0, 1000);
        let mut saw_haptic = false;
        for _ in 0..40 {
            let f = locked_s.step(1.0 / 120.0, &mut out);
            if (f & FLAG_HAPTIC_LONG_PRESS) != 0 {
                saw_haptic = true;
            }
        }
        assert!(!saw_haptic);
        assert_eq!(out[18], 0.0);

        let mut unlocked_s = HudSession::new(pixel7a_portrait(1.0), false, 0);
        for _ in 0..100 {
            unlocked_s.step(1.0 / 120.0, &mut out);
        }
        unlocked_s.on_pointer(POINTER_DOWN, 50.0, 40.0, 300.0, 1800.0, 1000);
        for _ in 0..45 {
            let f = unlocked_s.step(1.0 / 120.0, &mut out);
            if (f & FLAG_HAPTIC_LONG_PRESS) != 0 {
                saw_haptic = true;
            }
        }
        assert!(saw_haptic, "expected long-press haptic after 260ms");
        assert_eq!(out[18], 1.0);
        unlocked_s.on_pointer(POINTER_MOVE, 50.0, 40.0, 320.0, 1400.0, 1400);
        let up_flags = unlocked_s.on_pointer(POINTER_UP, 50.0, 40.0, 320.0, 1400.0, 1420);
        assert_ne!(up_flags & FLAG_COMMIT_CUSTOM_POS, 0);
    }

    #[test]
    fn swipe_down_dismiss_and_countdown_warning() {
        assert_eq!(evaluate_swipe_dismiss(0.0, 200.0, 0.0, 1200.0, 2.625), DISMISS_DOWN);
        assert_eq!(evaluate_swipe_dismiss(-300.0, 10.0, -2500.0, 0.0, 2.625), DISMISS_LEFT);
        assert_eq!(evaluate_swipe_dismiss(300.0, 10.0, 2500.0, 0.0, 2.625), DISMISS_RIGHT);
        assert_eq!(evaluate_swipe_dismiss(0.0, -500.0, 0.0, -5000.0, 2.625), DISMISS_NONE);

        let mut s = HudSession::new(pixel7a_portrait(1.0), false, 1_000);
        let mut out = [0.0f32; STATE_COUNT];
        for _ in 0..102 {
            s.step(1.0 / 120.0, &mut out);
        }
        assert!(out[11] < 0.20, "countdown should be in warning phase: {}", out[11]);
        assert_eq!(out[19], 1.0);

        s.set_paused(true);
        let paused_val = out[11];
        s.step(1.0 / 60.0, &mut out);
        assert!((out[11] - paused_val).abs() < 0.0001);
    }
}
