<div align="center">

# AnyShot
**100% Offline Android Screenshot Vault and Floating Action Bar (Powered by Rust)**

[![Version](https://img.shields.io/badge/Version-3.7.1-blue.svg)](https://github.com/matheeshaera-beep/AnyShot/releases/tag/v3.7.1)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B-green.svg)]()
[![Core](https://img.shields.io/badge/Core-Rust%20%2B%20Kotlin-orange.svg)]()
[![Size](https://img.shields.io/badge/Size-~5.8MB-purple.svg)]()
[![Offline](https://img.shields.io/badge/Network-0%25%20Offline-emerald.svg)]()
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](./LICENSE)

</div>

## Overview

**AnyShot** is a lightweight, offline screenshot manager for Android built with **Rust** and **Kotlin (Jetpack Compose)**. Whenever you take a screenshot, a floating action bar slides in so you can keep, organize, copy text from, blur, share, or schedule it for auto-deletion in one tap, all with zero network access and 0% idle battery drain.

---

## Floating Action Bar

* **One-tap actions:**
  * **Keep:** Save permanently (long-press to file into a Collection).
  * **Auto-Delete Timer:** Expire screenshots automatically in `1m`, `5m`, `15m`, `1h`, or `24h`.
  * **Offline OCR and QR:** Extract text, scan QR codes, and detect OTP codes locally with ML Kit.
  * **Share / Share and Burn:** Strip EXIF metadata before sharing, with an option to auto-delete right after.
  * **More Tools:** Pin to Screen, Smart Privacy Blur, Quick Crop and Markup, Reminders, and Soft-Delete Trash with Undo.
* **4 backdrop styles:** Pick between **Liquid Glass** (`12dp` clear optical blur with glass bezel refraction), **Frosted** (`28dp` matte blur), **Color** (`24dp` accent-tinted glass), and **Solid** (opaque Material 3 pill). On Android 12 to 17, live blur stays strictly inside the pill so the rest of your screen stays sharp.
* **Countdown ring and gestures:** A countdown ring wraps around the thumbnail and pauses whenever you touch the bar or open a menu. Swipe **down, left, or right** to dismiss (swiping **up** bounces back so you never dismiss by mistake). Press and hold for `260 ms` to drag the bar anywhere, or lock its position in Settings.

## The Vault App

* **Vault:** Automatically imports existing screenshots. Filter by `All`, `Timers`, `Kept`, `Collections`, `By App`, `Trash`, or biometric-locked `Private`. Includes a duplicate cleaner, multi-select PDF export, and a zoomable viewer.
* **Search:** Fast offline full-text search (Room FTS4) across OCR text, notes, source apps, and collections.
* **Rules:** Set a default auto-delete timer, Trash retention (`Immediate`, `7 days`, `30 days`), Burn after use, EXIF stripping, automatic PII checks before sharing, system popup hiding, and Per-App Rules.
* **Settings:** Customize bar anchor, auto-hide delay (`5s`, `8s`, `12s`, Manual, or Custom), backdrop style, app-wide Liquid Glass, bar position lock, Private Vault lock, local ZIP Backup/Restore, themes, and Root/Shizuku status toggles.

## Under the Hood

* **Native Rust core:** Compiled to `libanyshot_jni.so` (`arm64-v8a` and `armeabi-v7a`) with zero `unsafe` image blocks and overflow-checked pixel math for fast redaction, EXIF stripping, downscaling, and perceptual `dHash` duplicate grouping.
* **0% idle battery footprint:** Uses an event-driven `MediaStore` observer, `JobScheduler`, and exact alarms for scheduled cleanup, with no background polling loops when hidden.
* **Optional Root and Shizuku support:** Integrates the official Shizuku SDK (with in-app permission prompts) and optional Magisk/`su` root access for silent background deletion and hiding the default system screenshot popup.

---

## Quick Start

1. Download `AnyShot-v3.7.1.apk` from [Releases](https://github.com/matheeshaera-beep/AnyShot/releases) and install it on Android 7.0+ (API 24+).
2. Grant **Photos / Media** and **Display Over Other Apps** during setup.
3. Take a screenshot. The floating bar appears right away so you can act on it in one tap.
4. *(Optional)* Tune backdrop styles, auto-hide timing, and Root/Shizuku in **Settings**, or set default timers and Per-App Rules in **Rules**.

---

## Permissions Explained

AnyShot removes `INTERNET` and `ACCESS_NETWORK_STATE` from its manifest and never sends data off your device.

| Permission | What It Does | Required? |
| :--- | :--- | :---: |
| **Photos / Media (`READ_MEDIA_IMAGES`)** | Detects new screenshots and imports existing ones into the Vault. | Required |
| **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)** | Draws the floating action bar and Pin to Screen overlays. | Recommended |
| **Notifications (`POST_NOTIFICATIONS`)** | Shows screenshot reminders and fallback actions on Android 13+. | Recommended |
| **Exact Alarms (`SCHEDULE_EXACT_ALARM`)** | Deletes expired screenshots right on schedule. | Optional |
| **All Files Access (`MANAGE_EXTERNAL_STORAGE`)** | Allows silent background deletion without system confirmation prompts. | Optional |
| **Accessibility Service** | Tags screenshots with their source app for Per-App Rules and helps hide default popups without root. | Optional |
| **Root / Shizuku** | Enables silent deletion and system popup dismissal (with live status indicators in Settings). | Optional |

---

## Security & Privacy

* **Zero network access:** All OCR, QR scanning, PII detection, EXIF stripping, and ZIP backups run completely on-device.
* **Memory-safe image engine:** Native Rust image processing uses overflow-checked math with zero `unsafe` blocks, and Root/Shizuku helpers strictly sanitize file paths and inputs.
* **No secrets in Git:** Keystores (`*.jks`, `.keystore.env`), local build caches (`.tools/`), and binaries are excluded via `.gitignore`.
* **Verifiable builds:** Every GitHub Release ships with a signed APK and `SHA256SUMS.txt` so you can verify downloads before installing.

---

## Building Locally

### One-Click Script (Linux / Ubuntu / Pop!_OS)

```bash
./BUILD_APK.sh
```

Sets up portable Eclipse Temurin JDK 21, Gradle 9.3.1, Android SDK/NDK (`28.2.13676358`), Rust Android targets, and a local release keystore (`anyshot-release.jks`), then builds `libanyshot_jni.so` and a signed release APK.

### Manual Build

**Requirements:** JDK 21, Rust (`aarch64-linux-android`, `armv7-linux-androideabi`, `cargo-ndk`), Android SDK 36, NDK `28.2.13676358`, and Gradle 9.3.1.

```bash
# 1. Run Rust tests & build native JNI libraries
cd rust
cargo test --workspace
cargo ndk -t arm64-v8a -t armeabi-v7a -o ../app/src/main/jniLibs build --profile release-android -p anyshot-jni
cd ..

# 2. Run Android unit tests
gradle :app:testDebugUnitTest --no-daemon

# 3. Build signed, R8-minified Release APK
KEYSTORE_PATH=/path/to/anyshot-release.jks \
STORE_PASSWORD=... \
KEY_ALIAS=upload \
KEY_PASSWORD=... \
gradle :app:assembleRelease --no-daemon -PanyshotVersionName=3.7.1
```

### GitHub Actions Release Signing

For automated signed builds via `.github/workflows/build-release.yml`, add these secrets under **Settings > Secrets and variables > Actions**:

* `KEYSTORE_BASE64`: Base64-encoded `.jks` or `.keystore` file
* `KEYSTORE_PASSWORD`: Keystore password
* `KEY_ALIAS`: Signing key alias (defaults to `upload`)
* `KEY_PASSWORD`: Key password (optional if identical to `KEYSTORE_PASSWORD`)

---

## License

Licensed under the [GNU General Public License v3.0 (GPL-3.0)](./LICENSE).
