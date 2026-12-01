use regex::Regex;
use serde::{Deserialize, Serialize};
use std::ops::Range;
use std::sync::OnceLock;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PiiKind {
    Email,
    Phone,
    PaymentCard,
    OtpCode,
    Handle,
}

impl PiiKind {
    #[inline]
    pub const fn label(self) -> &'static str {
        match self {
            Self::Email => "Email",
            Self::Phone => "Phone",
            Self::PaymentCard => "Card Number",
            Self::OtpCode => "OTP Code",
            Self::Handle => "@Handle",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PiiMatch {
    pub kind: PiiKind,
    pub value: String,
    pub start_byte: usize,
    pub end_byte: usize,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct RectI32 {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

impl RectI32 {
    #[inline]
    pub const fn new(left: i32, top: i32, right: i32, bottom: i32) -> Self {
        Self {
            left,
            top,
            right,
            bottom,
        }
    }

    #[inline]
    pub const fn width(self) -> i32 {
        self.right - self.left
    }

    #[inline]
    pub const fn height(self) -> i32 {
        self.bottom - self.top
    }

    #[inline]
    pub const fn intersects(self, other: Self) -> bool {
        self.left < other.right
            && other.left < self.right
            && self.top < other.bottom
            && other.top < self.bottom
    }

    #[inline]
    pub const fn contains_rect(self, other: Self) -> bool {
        self.left <= other.left
            && self.top <= other.top
            && self.right >= other.right
            && self.bottom >= other.bottom
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct OcrTextBox {
    pub text: String,
    pub bounds: RectI32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SensitiveRegion {
    pub id: u32,
    pub kind: PiiKind,
    pub matched_text: String,
    pub bounds: RectI32,
    pub enabled: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum RedactionStyle {
    Blackout,
    Pixelate,
}

struct CompiledPiiRegexes {
    email: Regex,
    card: Regex,
    phone: Regex,
    contextual_otp: Regex,
    standalone_otp: Regex,
    handle: Regex,
}

fn regexes() -> &'static CompiledPiiRegexes {
    static INSTANCE: OnceLock<CompiledPiiRegexes> = OnceLock::new();
    INSTANCE.get_or_init(|| CompiledPiiRegexes {
        email: Regex::new(r"[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}").unwrap(),
        // Linear-time DFA patterns (no lookarounds; boundary checks done in O(1) Rust)
        card: Regex::new(r"(?:\d[ \-]?){13,19}").unwrap(),
        phone: Regex::new(r"(?:\+?\d{1,3}[\s.\-]?)?(?:\(?\d{2,4}\)?[\s.\-]?)\d{3,4}[\s.\-]?\d{3,4}")
            .unwrap(),
        contextual_otp: Regex::new(
            r"(?i)(?:otp|code|pin|verification|passcode|token|2fa|security)[\s:\-#is]*(\d{4,8})\b",
        )
        .unwrap(),
        standalone_otp: Regex::new(r"\d{6}").unwrap(),
        handle: Regex::new(r"@[A-Za-z0-9_]{2,30}\b").unwrap(),
    })
}

#[inline]
fn is_digit_boundary(bytes: &[u8], start: usize, end: usize) -> bool {
    let left_ok = start == 0 || !bytes[start - 1].is_ascii_digit();
    let right_ok = end >= bytes.len() || !bytes[end].is_ascii_digit();
    left_ok && right_ok
}

#[inline]
fn is_handle_left_boundary(bytes: &[u8], start: usize) -> bool {
    if start == 0 {
        return true;
    }
    let prev = bytes[start - 1];
    !(prev.is_ascii_alphanumeric() || matches!(prev, b'.' | b'_' | b'%' | b'+' | b'-'))
}

/// Validates a payment card digit sequence with the Luhn checksum in O(n) without heap allocation.
#[inline]
pub fn is_valid_luhn(digits: &str) -> bool {
    let bytes = digits.as_bytes();
    if bytes.len() < 13 || bytes.len() > 19 {
        return false;
    }
    let mut sum: u32 = 0;
    let mut double_digit = false;
    for &b in bytes.iter().rev() {
        if !b.is_ascii_digit() {
            return false;
        }
        let mut d = (b - b'0') as u32;
        if double_digit {
            d *= 2;
            if d > 9 {
                d -= 9;
            }
        }
        sum += d;
        double_digit = !double_digit;
    }
    sum % 10 == 0
}

#[inline]
fn overlaps(occupied: &[Range<usize>], range: &Range<usize>) -> bool {
    occupied
        .iter()
        .any(|existing| range.start < existing.end && existing.start < range.end)
}

/// Linear-time offline PII detection for emails, Luhn payment cards, phone numbers,
/// contextual/6-digit OTPs, and `@handles`.
pub fn detect_pii_matches(text: &str) -> Vec<PiiMatch> {
    if text.trim().is_empty() {
        return Vec::new();
    }
    let rx = regexes();
    let bytes = text.as_bytes();
    let mut matches: Vec<PiiMatch> = Vec::with_capacity(8);
    let mut occupied: Vec<Range<usize>> = Vec::with_capacity(8);

    let mut try_add = |kind: PiiKind, value: &str, range: Range<usize>| {
        if !overlaps(&occupied, &range) {
            occupied.push(range.clone());
            matches.push(PiiMatch {
                kind,
                value: value.to_owned(),
                start_byte: range.start,
                end_byte: range.end,
            });
        }
    };

    // 1. Emails first so @domain never double-matches as @handle
    for m in rx.email.find_iter(text) {
        try_add(PiiKind::Email, m.as_str(), m.range());
    }

    // 2. Payment cards (13-19 digits passing Luhn checksum)
    let mut digit_buf = String::with_capacity(20);
    for m in rx.card.find_iter(text) {
        let trimmed = m.as_str().trim();
        let trim_offset = m.as_str().find(trimmed).unwrap_or(0);
        let start = m.start() + trim_offset;
        let end = start + trimmed.len();
        if !is_digit_boundary(bytes, start, end) {
            continue;
        }
        digit_buf.clear();
        for ch in trimmed.chars() {
            if ch.is_ascii_digit() {
                digit_buf.push(ch);
            }
        }
        if (13..=19).contains(&digit_buf.len()) && is_valid_luhn(&digit_buf) {
            try_add(PiiKind::PaymentCard, trimmed, start..end);
        }
    }

    // 3. Phone numbers (7-15 digits with formatting or 10-15 raw digits)
    for m in rx.phone.find_iter(text) {
        let trimmed = m.as_str().trim();
        let trim_offset = m.as_str().find(trimmed).unwrap_or(0);
        let start = m.start() + trim_offset;
        let end = start + trimmed.len();
        if !is_digit_boundary(bytes, start, end) {
            continue;
        }
        let digit_count = trimmed.bytes().filter(u8::is_ascii_digit).count();
        let has_formatting = trimmed
            .bytes()
            .any(|b| matches!(b, b'+' | b'-' | b'(' | b' '));
        if (10..=15).contains(&digit_count) || (has_formatting && (7..=15).contains(&digit_count)) {
            try_add(PiiKind::Phone, trimmed, start..end);
        }
    }

    // 4. Contextual OTP codes (4-8 digits after OTP/code/verification keyword)
    for cap in rx.contextual_otp.captures_iter(text) {
        if let Some(g) = cap.get(1) {
            try_add(PiiKind::OtpCode, g.as_str(), g.range());
        }
    }

    // 5. Standalone 6-digit OTPs
    for m in rx.standalone_otp.find_iter(text) {
        if is_digit_boundary(bytes, m.start(), m.end()) {
            try_add(PiiKind::OtpCode, m.as_str(), m.range());
        }
    }

    // 6. @handles
    for m in rx.handle.find_iter(text) {
        if is_handle_left_boundary(bytes, m.start()) {
            try_add(PiiKind::Handle, m.as_str(), m.range());
        }
    }

    matches.sort_unstable_by_key(|m| m.start_byte);
    matches
}

/// Maps OCR text bounding boxes containing PII tokens into padded, deduplicated redaction regions.
pub fn find_sensitive_regions(
    text_boxes: &[OcrTextBox],
    image_width: i32,
    image_height: i32,
) -> Vec<SensitiveRegion> {
    let mut regions: Vec<SensitiveRegion> = Vec::new();
    let mut next_id: u32 = 1;
    let pad = ((image_width.min(image_height) as f32) * 0.006)
        .max(4.0) as i32;

    for tbox in text_boxes {
        let found = detect_pii_matches(&tbox.text);
        let Some(first) = found.first() else {
            continue;
        };
        let expanded = RectI32::new(
            (tbox.bounds.left - pad).max(0),
            (tbox.bounds.top - pad).max(0),
            (tbox.bounds.right + pad).min(image_width),
            (tbox.bounds.bottom + pad).min(image_height),
        );
        if expanded.width() < 4 || expanded.height() < 4 {
            continue;
        }
        let already_covered = regions.iter().any(|existing| {
            existing.bounds.intersects(expanded) && existing.bounds.contains_rect(expanded)
        });
        if !already_covered {
            regions.push(SensitiveRegion {
                id: next_id,
                kind: first.kind,
                matched_text: first.value.clone(),
                bounds: expanded,
                enabled: true,
            });
            next_id += 1;
        }
    }
    regions
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_email_without_double_matching_handle() {
        let m = detect_pii_matches("Contact alice.smith@example.com or @alice_dev");
        assert_eq!(m.len(), 2);
        assert_eq!(m[0].kind, PiiKind::Email);
        assert_eq!(m[0].value, "alice.smith@example.com");
        assert_eq!(m[1].kind, PiiKind::Handle);
        assert_eq!(m[1].value, "@alice_dev");
    }

    #[test]
    fn detects_luhn_card_and_otp() {
        let m = detect_pii_matches("Card 4532-0151-1283-0366 verification code: 482910");
        assert!(m.iter().any(|x| x.kind == PiiKind::PaymentCard));
        assert!(m.iter().any(|x| x.kind == PiiKind::OtpCode && x.value == "482910"));
    }

    #[test]
    fn rejects_invalid_luhn() {
        assert!(!is_valid_luhn("4532015112830367"));
        assert!(is_valid_luhn("4532015112830366"));
    }
}
