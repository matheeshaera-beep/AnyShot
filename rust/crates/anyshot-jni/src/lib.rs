//! Zero-copy JNI bridge (`libanyshot_jni.so`) for Android OS services
//! (`JobService`, `SYSTEM_ALERT_WINDOW` HUD, `AccessibilityService`, `MediaStore`).

mod stitch;
use anyshot_core::hud_engine::{
    compute_hud_layout, HudLayoutInput, HudSession, METRICS_COUNT, PARAM_COUNT, RECT_STRIDE,
    STATE_COUNT, MAX_ELEMENTS,
};
use anyshot_core::image_ops::{
    build_hud_blur_backdrop, compute_dhash_rgba, compute_mean_luminance_rgba,
    downscale_and_blur_rgba, redact_rgba_in_place, strip_jpeg_metadata, strip_png_metadata,
};
use anyshot_core::model::{AppRule, HudPosition};
use anyshot_core::pii::{detect_pii_matches, RectI32, RedactionStyle};
use anyshot_core::rules::resolve_capture_rule;
use jni::objects::{JByteArray, JClass, JFloatArray, JIntArray, JObject, JString};
use jni::sys::{jboolean, jbyteArray, jfloat, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

#[cfg(target_os = "android")]
mod jnigraphics {
    use std::ffi::c_void;

    pub const ANDROID_BITMAP_RESULT_SUCCESS: i32 = 0;
    pub const ANDROID_BITMAP_FORMAT_RGBA_8888: i32 = 1;

    #[repr(C)]
    #[derive(Default)]
    pub struct AndroidBitmapInfo {
        pub width: u32,
        pub height: u32,
        pub stride: u32,
        pub format: i32,
        pub flags: u32,
    }

    extern "C" {
        pub fn AndroidBitmap_getInfo(
            env: *mut jni::sys::JNIEnv,
            jbitmap: jni::sys::jobject,
            info: *mut AndroidBitmapInfo,
        ) -> i32;

        pub fn AndroidBitmap_lockPixels(
            env: *mut jni::sys::JNIEnv,
            jbitmap: jni::sys::jobject,
            addr_ptr: *mut *mut c_void,
        ) -> i32;

        pub fn AndroidBitmap_unlockPixels(
            env: *mut jni::sys::JNIEnv,
            jbitmap: jni::sys::jobject,
        ) -> i32;
    }

    pub struct BitmapLockGuard {
        env: *mut jni::sys::JNIEnv,
        bitmap: jni::sys::jobject,
    }

    impl BitmapLockGuard {
        pub unsafe fn lock(
            env: *mut jni::sys::JNIEnv,
            bitmap: jni::sys::jobject,
        ) -> Option<(Self, AndroidBitmapInfo, *mut u8)> {
            let mut info = AndroidBitmapInfo::default();
            if AndroidBitmap_getInfo(env, bitmap, &mut info) != ANDROID_BITMAP_RESULT_SUCCESS {
                return None;
            }
            if info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
                || info.width == 0
                || info.height == 0
                || info.stride < info.width.saturating_mul(4)
            {
                return None;
            }
            let mut ptr: *mut c_void = std::ptr::null_mut();
            if AndroidBitmap_lockPixels(env, bitmap, &mut ptr) != ANDROID_BITMAP_RESULT_SUCCESS
                || ptr.is_null()
            {
                return None;
            }
            Some((Self { env, bitmap }, info, ptr as *mut u8))
        }
    }

    impl Drop for BitmapLockGuard {
        fn drop(&mut self) {
            unsafe {
                let _ = AndroidBitmap_unlockPixels(self.env, self.bitmap);
            }
        }
    }
}

fn read_hud_input(env: &JNIEnv, params: &JFloatArray) -> HudLayoutInput {
    let mut buf = [0.0f32; PARAM_COUNT];
    let len = env.get_array_length(params).unwrap_or(0).clamp(0, PARAM_COUNT as i32) as usize;
    if len > 0 {
        let _ = env.get_float_array_region(params, 0, &mut buf[..len]);
    }
    HudLayoutInput::from_flat(&buf)
}

fn write_layout_to_jni(
    env: &JNIEnv,
    layout: &anyshot_core::hud_engine::HudLayout,
    out_metrics: &JFloatArray,
    out_rects: &JFloatArray,
) -> jint {
    let mut m_buf = [0.0f32; METRICS_COUNT];
    let mut r_buf = [0.0f32; MAX_ELEMENTS * RECT_STRIDE];
    let count = layout.write_flat(&mut m_buf, &mut r_buf);
    let m_len = env.get_array_length(out_metrics).unwrap_or(0).clamp(0, METRICS_COUNT as i32) as usize;
    if m_len > 0 {
        let _ = env.set_float_array_region(out_metrics, 0, &m_buf[..m_len]);
    }
    let r_len = env
        .get_array_length(out_rects)
        .unwrap_or(0)
        .clamp(0, (count * RECT_STRIDE) as i32) as usize;
    if r_len > 0 {
        let _ = env.set_float_array_region(out_rects, 0, &r_buf[..r_len]);
    }
    count as jint
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_computeHudLayoutFlat(
    env: JNIEnv,
    _class: JClass,
    params: JFloatArray,
    out_metrics: JFloatArray,
    out_rects: JFloatArray,
) -> jint {
    let input = read_hud_input(&env, &params);
    let layout = compute_hud_layout(&input);
    write_layout_to_jni(&env, &layout, &out_metrics, &out_rects)
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudCreate(
    env: JNIEnv,
    _class: JClass,
    params: JFloatArray,
    locked: jboolean,
    timeout_ms: jlong,
) -> jlong {
    let input = read_hud_input(&env, &params);
    let session = Box::new(HudSession::new(input, locked != JNI_FALSE, timeout_ms.max(0) as u64));
    Box::into_raw(session) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudReconfigure(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    params: JFloatArray,
    locked: jboolean,
    timeout_ms: jlong,
    reset_countdown: jboolean,
    out_metrics: JFloatArray,
    out_rects: JFloatArray,
) -> jint {
    if handle == 0 {
        return 0;
    }
    let input = read_hud_input(&env, &params);
    let session = unsafe { &mut *(handle as *mut HudSession) };
    session.reconfigure(
        input,
        locked != JNI_FALSE,
        timeout_ms.max(0) as u64,
        reset_countdown != JNI_FALSE,
    );
    write_layout_to_jni(&env, &session.layout, &out_metrics, &out_rects)
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudStartEnter(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    let session = unsafe { &mut *(handle as *mut HudSession) };
    session.start_enter();
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudStartExit(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    direction: jint,
) {
    if handle == 0 {
        return;
    }
    let session = unsafe { &mut *(handle as *mut HudSession) };
    session.start_exit(direction);
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudSetPaused(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    paused: jboolean,
) {
    if handle == 0 {
        return;
    }
    let session = unsafe { &mut *(handle as *mut HudSession) };
    session.set_paused(paused != JNI_FALSE);
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudOnPointer(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    action: jint,
    local_x: jfloat,
    local_y: jfloat,
    raw_x: jfloat,
    raw_y: jfloat,
    event_time_ms: jlong,
) -> jint {
    if handle == 0 {
        return 0;
    }
    let session = unsafe { &mut *(handle as *mut HudSession) };
    session.on_pointer(action, local_x, local_y, raw_x, raw_y, event_time_ms)
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudStepFrame(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    dt_sec: jfloat,
    out_state: JFloatArray,
) -> jint {
    if handle == 0 {
        return 0;
    }
    let session = unsafe { &mut *(handle as *mut HudSession) };
    let mut state = [0.0f32; STATE_COUNT];
    let flags = session.step(dt_sec, &mut state);
    let len = env.get_array_length(&out_state).unwrap_or(0).clamp(0, STATE_COUNT as i32) as usize;
    if len > 0 {
        let _ = env.set_float_array_region(&out_state, 0, &state[..len]);
    }
    flags
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudHitTest(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    local_x: jfloat,
    local_y: jfloat,
) -> jint {
    if handle == 0 {
        return 0;
    }
    let session = unsafe { &*(handle as *const HudSession) };
    session.hit_test(local_x, local_y)
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_hudDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe {
            drop(Box::from_raw(handle as *mut HudSession));
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_redactBitmapInPlace(
    env: JNIEnv,
    _class: JClass,
    bitmap: JObject,
    rects_flat: JIntArray,
    blackout: jint,
) -> jboolean {
    #[cfg(target_os = "android")]
    {
        if bitmap.is_null() {
            return JNI_FALSE;
        }
        let raw_len = env.get_array_length(&rects_flat).unwrap_or(0).max(0) as usize;
        if raw_len < 4 {
            return JNI_TRUE;
        }
        let mut flat = vec![0i32; raw_len];
        if env.get_int_array_region(&rects_flat, 0, &mut flat).is_err() {
            return JNI_FALSE;
        }
        let mut regions = Vec::with_capacity(raw_len / 4);
        for chunk in flat.chunks_exact(4) {
            let l = chunk[0].min(chunk[2]);
            let t = chunk[1].min(chunk[3]);
            let r = chunk[0].max(chunk[2]);
            let b = chunk[1].max(chunk[3]);
            if r - l > 1 && b - t > 1 {
                regions.push(RectI32::new(l, t, r, b));
            }
        }
        if regions.is_empty() {
            return JNI_TRUE;
        }
        let style = if blackout != 0 {
            RedactionStyle::Blackout
        } else {
            RedactionStyle::Pixelate
        };
        let raw_env = env.get_raw();
        let raw_bmp = bitmap.as_raw();
        let Some((_guard, info, ptr)) = (unsafe { jnigraphics::BitmapLockGuard::lock(raw_env, raw_bmp) }) else {
            return JNI_FALSE;
        };
        let row_bytes = (info.width as usize).saturating_mul(4);
        if info.stride as usize == row_bytes {
            let total = row_bytes.saturating_mul(info.height as usize);
            let slice = unsafe { std::slice::from_raw_parts_mut(ptr, total) };
            redact_rgba_in_place(slice, info.width, info.height, &regions, style);
            return JNI_TRUE;
        }
        // Stride-padded bitmap: redact row-wise cleanly or fall back safely.
        return JNI_FALSE;
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = (env, bitmap, rects_flat, blackout);
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_rust_AnyShotNative_computeBitmapMeanLuminance(
    env: JNIEnv,
    _class: JClass,
    bitmap: JObject,
) -> jfloat {
    #[cfg(target_os = "android")]
    {
        if bitmap.is_null() {
            return 0.5;
        }
        let raw_env = env.get_raw();
        let raw_bmp = bitmap.as_raw();
        let Some((_guard, info, ptr)) = (unsafe { jnigraphics::BitmapLockGuard::lock(raw_env, raw_bmp) }) else {
            return 0.5;
        };
        let row_bytes = (info.width as usize).saturating_mul(4);
        if info.stride as usize != row_bytes {
            return 0.5;
        }
        let total = row_bytes.saturating_mul(info.height as usize);
        let slice = unsafe { std::slice::from_raw_parts(ptr, total) };
        compute_mean_luminance_rgba(slice, info.width, info.height)
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = (env, bitmap);
        0.5
    }
}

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
