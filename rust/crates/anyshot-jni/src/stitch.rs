// Adapted from LongScreenshot under Apache-2.0. See ../../stitch-core/LICENSE.
use std::path::Path;

use jni::objects::{JClass, JIntArray, JString};
use jni::sys::{jint, jlong};
use jni::JNIEnv;

use stitch_core::session::StitchSession;

#[no_mangle]
pub extern "system" fn Java_com_anyshot_app_service_NativeStitcher_nativeCreate(
    mut env: JNIEnv,
    _class: JClass,
    scratch: JString,
) -> jlong {
    let path: String = match env.get_string(&scratch) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };
    let Ok(file) = std::fs::OpenOptions::new()
        .read(true)
        .write(true)
        .open(path)
    else {
        return 0;
    };
    Box::into_raw(Box::new(StitchSession::vertical_on_disk(file))) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_app_service_NativeStitcher_nativeCrop(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
    output: JString,
    top: jint,
    bottom: jint,
) -> jint {
    let Ok(src) = env.get_string(&input).map(String::from) else {
        return 0;
    };
    let Ok(dst) = env.get_string(&output).map(String::from) else {
        return 0;
    };
    stitch_core::crop_draft(
        Path::new(&src),
        Path::new(&dst),
        top as usize,
        bottom as usize,
    )
    .is_ok() as jint
}

/// Read the software bitmap directly, without an intermediate full-frame copy.
#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_com_anyshot_app_service_NativeStitcher_nativePushBitmap(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    bitmap: jni::objects::JObject,
    out_report: JIntArray,
) -> jint {
    if handle == 0 {
        return -1;
    }
    let Some((_guard, info, ptr)) =
        (unsafe { crate::jnigraphics::BitmapLockGuard::lock(env.get_raw(), bitmap.as_raw()) })
    else {
        return -1;
    };
    let stride = info.stride as usize;
    let height = info.height as usize;
    let Some(len) = stride
        .checked_mul(height)
        .filter(|&n| n <= isize::MAX as usize)
    else {
        return -1;
    };
    let rgba = unsafe { std::slice::from_raw_parts(ptr, len) };
    let session = unsafe { &mut *(handle as *mut StitchSession) };
    let report = session.push_rgba(rgba, info.width as usize, height, stride);

    let fixed = session.vertical_margins();
    let arr = [
        report.status as jint,
        report.direction as jint,
        report.frame_count as jint,
        report.total_width as jint,
        report.total_height as jint,
        fixed.start as jint,
        fixed.end as jint,
    ];
    let _ = env.set_int_array_region(&out_report, 0, &arr);
    report.status as jint
}

/// Finishes the session, streaming the PNG to `outPath` and optional thumbnail to `thumbPath`.
/// Writes `[ok(1/0), width, height, frameCount]` into `outResult`.
#[no_mangle]
pub extern "system" fn Java_com_anyshot_app_service_NativeStitcher_nativeFinish(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    out_path: JString,
    thumb_path: JString,
    out_result: JIntArray,
) -> jint {
    if handle == 0 {
        return 0;
    }
    let out_str: String = match env.get_string(&out_path) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };
    let thumb_opt: Option<String> = if thumb_path.is_null() {
        None
    } else {
        env.get_string(&thumb_path)
            .ok()
            .map(Into::into)
            .filter(|s: &String| !s.is_empty())
    };

    let session = unsafe { &mut *(handle as *mut StitchSession) };
    match session.finish(Path::new(&out_str), thumb_opt.as_deref().map(Path::new)) {
        Ok(res) => {
            let arr = [
                1,
                res.width as jint,
                res.height as jint,
                res.frame_count as jint,
            ];
            let _ = env.set_int_array_region(&out_result, 0, &arr);
            1
        }
        Err(_) => {
            let arr = [0, 0, 0, 0];
            let _ = env.set_int_array_region(&out_result, 0, &arr);
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_anyshot_app_service_NativeStitcher_nativeDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe {
            drop(Box::from_raw(handle as *mut StitchSession));
        }
    }
}
