<div align="center">

# AnyShot  
**100% Offline Android Screenshot Vault & Floating Action HUD — Powered by Rust**

[![Version](https://img.shields.io/badge/Version-3.4.1-blue.svg)](https://github.com/matheeshaera-beep/AnyShot/releases/tag/v3.4.1)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B-green.svg)]()
[![Core](https://img.shields.io/badge/Core-Rust%20%2B%20Kotlin-orange.svg)]()
[![Size](https://img.shields.io/badge/Size-~5.8MB-purple.svg)]()
[![Offline](https://img.shields.io/badge/Network-0%25%20Offline-emerald.svg)]()

</div>

## Overview

**AnyShot** is a 100% offline, zero-telemetry Android screenshot vault and instant triage manager built with a native **Rust JNI core** (`anyshot-core` + `anyshot-jni`) and **Kotlin + Jetpack Compose**. It pairs an event-driven, 0% idle battery capture engine with a hardware-accelerated 120 Hz floating action bar so every screenshot can be kept, organized, OCR-copied, redacted, pinned, shared, or auto-deleted in a single tap.

## Core Capabilities

- **Native Rust JNI engine** — compiled for `arm64-v8a` and `armeabi-v7a` (`libanyshot_jni.so`) with zero `unsafe` image blocks and overflow-checked pixel operations for fast redaction, EXIF/metadata stripping, blur preprocessing, and local backup utilities.
- **0% idle battery footprint** — event-driven `MediaStore` observer and 0 ms `JobScheduler` trigger with exact-alarm expired screenshot cleanup and zero background polling loops when nothing is happening.
- **Liquid Glass & live HUD blur** — one-tap **App-wide Liquid Glass** theme mode plus real-time Android 12–17 SurfaceFlinger backdrop blur on the floating bar with 4 styles (**Liquid Glass**, **Frosted**, **Color**, **Solid**) and a customizable **Blur intensity** slider.
- **Fluid floating action HUD** — pure native Android View bar (Bottom Dock, Top Island, or Right Vertical) with GPU hardware-layered entrance animation, directional swipe-to-dismiss (down, left, or right even when position-locked), 260 ms hold-to-move with tactile click feedback when unlocked, and configurable auto-hide (5 s default, 8 s, 12 s, Manual, or Custom).
- **One-tap triage actions** — **Keep** (or long-press to file into a Collection), **Auto-Delete Timer** (`1m`, `5m`, `15m`, `1h`, `24h`), **Offline OCR & QR** (ML Kit Text Recognition v2 with OTP detection and instant copy), **Share / Share & Burn** (EXIF-stripped sharing with optional auto-delete), and **More Tools** (Pin to Screen, Smart Privacy Blur, Quick Crop & Markup, Reminder, and Soft-Delete Trash with Undo).
- **4-tab Vault app** —
  - **Vault**: Automatically imports pre-existing device screenshots, supports filter chips (`All`, `Pending`, `Kept`, `Collections`, `By App`, `Trash`, biometric-locked `Private`), perceptual-hash duplicate cleaner, multi-select PDF export, and zoomable detail viewer.
  - **Search**: Room FTS4 full-text search across OCR text, notes, source apps, and collections with crisp bordered thumbnails.
  - **Rules**: Default auto-delete timer, Trash retention (`Immediate`, `7 days`, `30 days`), Burn after use, Hide default system popup, Strip EXIF on share, Auto-detect PII before share, and Per-App Rules.
  - **Settings**: Floating bar anchor, auto-hide, Liquid Glass & backdrop blur controls, Lock bar position, Root & Shizuku toggles with live green/red status dots, Private Vault lock, Local ZIP Backup/Restore, and Theme switcher.
- **Optional Root & Shizuku support** — official Shizuku SDK (`dev.rikka.shizuku:api` & `provider`) with direct in-app permission prompt and Authorized Apps registration, plus optional Magisk/su root support for silent deletion without system confirmation prompts.

## Permissions Explained

AnyShot declares **no `INTERNET` or `ACCESS_NETWORK_STATE` permissions** and never transmits data off your device.

| Permission | Purpose | Required? |
| :--- | :--- | :---: |
| **Photos / Media (`READ_MEDIA_IMAGES`)** | Detect new screenshots and import existing screenshots into the Vault. | Required |
| **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)** | Render the 120 Hz floating triage bar and Pin to Screen overlay. | Recommended |
| **Notifications (`POST_NOTIFICATIONS`)** | Deliver screenshot reminders and fallback actions on Android 13+. | Recommended |
| **Exact Alarms (`SCHEDULE_EXACT_ALARM`)** | Clean up expired screenshots reliably right on schedule. | Optional |
| **All Files Access (`MANAGE_EXTERNAL_STORAGE`)** | Enables silent background deletion without system confirmation popups (falls back to `MediaStore` requests if not granted). | Optional |
| **Accessibility Service** | Tags screenshots with their source app for Per-App Rules and assists with dismissing default popups on non-root devices. | Optional |
| **Root / Shizuku** | Grants silent deletion and privileged system-popup dismissal with live green/red status indicators in Settings. | Optional |

## Quick Start

1. Download `AnyShot-v3.4.1.apk` from the [Releases](https://github.com/matheeshaera-beep/AnyShot/releases) page and install it on Android 7.0+ (API 24+).
2. Grant **Photos / Media** and **Display Over Other Apps** in the quick setup sheet.
3. Take a screenshot — the floating bar appears immediately so you can Keep, Timer, OCR-copy, Share, or Delete in one tap.
4. *(Optional)* Customize **Liquid Glass**, **Backdrop style**, **Blur intensity**, **Auto-hide**, and **Root / Shizuku** in **Settings**, and configure timers or Per-App Rules in **Rules**.

## Building Locally

### One-Click Script (Linux / Pop!_OS / Ubuntu)

```bash
./BUILD_APK.sh
```

The script automatically sets up portable Eclipse Temurin JDK 21, Gradle 9.3.1, Android SDK/NDK (`28.2.13676358`), Rust targets, a persistent local release keystore (`anyshot-release.jks`, gitignored), compiles `libanyshot_jni.so`, and outputs a signed release APK.

### Manual Build

Requires **JDK 21**, **Rust** (`aarch64-linux-android` + `armv7-linux-androideabi` + `cargo-ndk`), **Android SDK 36**, **NDK 28.2.13676358**, and **Gradle 9.3.1**:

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
gradle :app:assembleRelease --no-daemon -PanyshotVersionName=3.4.1
```

### Release Signing Secrets (GitHub Actions)

To sign releases automatically via `.github/workflows/build-release.yml`, configure these repository secrets under **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64` — Base64-encoded `.jks` / `.keystore` file
- `KEYSTORE_PASSWORD` — Keystore password
- `KEY_ALIAS` — Signing key alias (defaults to `upload`)
- `KEY_PASSWORD` — Key password (optional if identical to `KEYSTORE_PASSWORD`)

## Security & Privacy

- **Zero network access:** `INTERNET` and `ACCESS_NETWORK_STATE` are explicitly stripped from the manifest. All OCR, QR scanning, PII detection, EXIF stripping, and ZIP backups run 100% locally on-device.
- **Hardened native & privilege code:** Rust image operations use overflow-checked math with zero `unsafe` blocks, and privileged Root/Shizuku shell helpers validate and sanitize paths/inputs strictly.
- **No secrets in repository:** Release keystores (`*.jks`, `.keystore.env`), local build caches (`.tools/`), and compiled binaries are excluded via `.gitignore`.
- **Verifiable releases:** Every GitHub Release includes the signed APK and its SHA-256 checksum so you can verify downloads before installing.
