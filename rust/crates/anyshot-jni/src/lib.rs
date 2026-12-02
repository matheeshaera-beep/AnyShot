//! Zero-copy JNI bridge (`libanyshot_jni.so`) for Android OS services
//! (`JobService`, `SYSTEM_ALERT_WINDOW` HUD, `AccessibilityService`, `MediaStore`).

use anyshot_core::image_ops::{
    build_hud_blur_backdrop, compute_dhash_rgba, compute_mean_luminance_rgba,
    downscale_and_blur_rgba, redact_rgba_in_place, strip_jpeg_metadata, strip_png_metadata,
};
use anyshot_core::model::{AppRule, HudPosition};
use anyshot_core::pii::{detect_pii_matches, RectI32, RedactionStyle};
use anyshot_core::rules::resolve_capture_rule;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jbyteArray, jfloat, jint, jlong, jstring};
use jni::JNIEnv;

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_detectPiiJson(
    mut env: JNIEnv,
    _class: JClass,
    ocr_text: JString,
) -> jstring {
    let input: String = match env.get_string(&ocr_text) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let matches = detect_pii_matches(&input);
    let json = serde_json::to_string(&matches).unwrap_or_else(|_| "[]".to_owned());
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_computeDHashRgba(
    env: JNIEnv,
    _class: JClass,
    rgba_bytes: JByteArray,
    width: jint,
    height: jint,
) -> jlong {
    let Ok(bytes) = env.convert_byte_array(rgba_bytes) else {
        return 0;
    };
    compute_dhash_rgba(&bytes, width.max(0) as u32, height.max(0) as u32)
        .map(|h| h as jlong)
        .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_redactRgba(
    mut env: JNIEnv,
    _class: JClass,
    rgba_bytes: JByteArray,
    width: jint,
    height: jint,
    regions_json: JString,
    blackout: jint,
) -> jbyteArray {
    let Ok(mut bytes) = env.convert_byte_array(rgba_bytes) else {
        return std::ptr::null_mut();
    };
    let regions_str: String = env
        .get_string(&regions_json)
        .map(Into::into)
        .unwrap_or_else(|_| "[]".to_owned());
    let regions: Vec<RectI32> = serde_json::from_str(&regions_str).unwrap_or_default();
    let style = if blackout != 0 {
        RedactionStyle::Blackout
    } else {
        RedactionStyle::Pixelate
    };

    redact_rgba_in_place(
        &mut bytes,
        width.max(0) as u32,
        height.max(0) as u32,
        &regions,
        style,
    );

    env.byte_array_from_slice(&bytes)
        .map(|arr| arr.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_buildHudBlurBackdrop(
    env: JNIEnv,
    _class: JClass,
    rgba_bytes: JByteArray,
    width: jint,
    height: jint,
    hud_pos_ordinal: jint,
) -> jbyteArray {
    let Ok(bytes) = env.convert_byte_array(rgba_bytes) else {
        return std::ptr::null_mut();
    };
    let pos = match hud_pos_ordinal {
        1 => HudPosition::TopIsland,
        2 => HudPosition::RightVertical,
        _ => HudPosition::BottomDock,
    };
    let Some((blurred, _bw, _bh)) =
        build_hud_blur_backdrop(&bytes, width.max(0) as usize, height.max(0) as usize, pos)
    else {
        return std::ptr::null_mut();
    };
    env.byte_array_from_slice(&blurred)
        .map(|arr| arr.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_stripJpegExif(
    env: JNIEnv,
    _class: JClass,
    jpeg_bytes: JByteArray,
) -> jbyteArray {
    let Ok(bytes) = env.convert_byte_array(jpeg_bytes) else {
        return std::ptr::null_mut();
    };
    let clean = strip_jpeg_metadata(&bytes);
    env.byte_array_from_slice(&clean)
        .map(|arr| arr.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_stripPngMetadata(
    env: JNIEnv,
    _class: JClass,
    png_bytes: JByteArray,
) -> jbyteArray {
    let Ok(bytes) = env.convert_byte_array(png_bytes) else {
        return std::ptr::null_mut();
    };
    let clean = strip_png_metadata(&bytes);
    env.byte_array_from_slice(&clean)
        .map(|arr| arr.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_resolveAppRuleJson(
    mut env: JNIEnv,
    _class: JClass,
    rule_json: JString,
    default_minutes: jlong,
    now_ms: jlong,
) -> jstring {
    let rule_str: String = env
        .get_string(&rule_json)
        .map(Into::into)
        .unwrap_or_default();
    let rule: Option<AppRule> = if rule_str.trim().is_empty() || rule_str.trim() == "null" {
        None
    } else {
        serde_json::from_str(&rule_str).ok()
    };
    let resolved = resolve_capture_rule(rule.as_ref(), default_minutes.max(0) as u64, now_ms);
    let out = serde_json::to_string(&resolved).unwrap_or_else(|_| "{}".to_owned());
    env.new_string(out)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_computeMeanLuminanceRgba(
    env: JNIEnv,
    _class: JClass,
    rgba_bytes: JByteArray,
    width: jint,
    height: jint,
) -> jfloat {
    let Ok(bytes) = env.convert_byte_array(rgba_bytes) else {
        return 0.5;
    };
    compute_mean_luminance_rgba(&bytes, width.max(0) as u32, height.max(0) as u32)
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_downscaleAndBlurRgba(
    env: JNIEnv,
    _class: JClass,
    rgba_bytes: JByteArray,
    src_w: jint,
    src_h: jint,
    dst_w: jint,
    dst_h: jint,
    blur_radius: jint,
    blur_passes: jint,
) -> jbyteArray {
    let Ok(bytes) = env.convert_byte_array(rgba_bytes) else {
        return std::ptr::null_mut();
    };
    let Some(out) = downscale_and_blur_rgba(
        &bytes,
        src_w.max(0) as u32,
        src_h.max(0) as u32,
        dst_w.max(0) as u32,
        dst_h.max(0) as u32,
        blur_radius.max(0) as u32,
        blur_passes.max(0) as u32,
    ) else {
        return std::ptr::null_mut();
    };
    env.byte_array_from_slice(&out)
        .map(|arr| arr.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
