<div align="center">

# AnyShot
**100% Offline Android Screenshot Vault and Floating Action Bar (Powered by Rust)**

[![Latest release](https://img.shields.io/github/v/release/matheeshaera-beep/AnyShot?label=Latest%20release)](https://github.com/matheeshaera-beep/AnyShot/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B-green.svg)]()
[![Core](https://img.shields.io/badge/Core-Rust%20%2B%20Kotlin-orange.svg)]()
[![Size](https://img.shields.io/badge/Size-~5.9MB-purple.svg)]()
[![Offline](https://img.shields.io/badge/Network-Offline-emerald.svg)]()
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](./LICENSE)

</div>

## Overview

**AnyShot** is a lightweight, offline screenshot manager for Android built with **Rust** and **Kotlin (Jetpack Compose)**. Whenever you take a screenshot, a floating action bar slides in directly via an `ApplicationContext`-scoped overlay controller so you can keep, organize, copy the image, jump straight to a QR link, extract text, blur, share with metadata stripped, or schedule auto-deletion in one tap — using on-device processing and an event-driven design rather than background polling.

## 🎬 AnyShot in Action

See the floating toolbar, custom positioning, auto-delete timers, pinning, privacy blur, markup, search and collections in this 44-second showcase.

<p align="center">
  <a href="https://github.com/matheeshaera-beep/AnyShot/blob/main/public/assets/AnyShot-Showcase.mp4">
    <img src="public/assets/AnyShot-Showcase-Preview.jpg" alt="Watch the AnyShot showcase" width="240" />
  </a>
  <br />
  <a href="https://github.com/matheeshaera-beep/AnyShot/blob/main/public/assets/AnyShot-Showcase.mp4"><b>▶ Watch the showcase (44 seconds)</b></a>
  · <a href="https://raw.githubusercontent.com/matheeshaera-beep/AnyShot/main/public/assets/AnyShot-Showcase.mp4">MP4</a>
</p>

## Screenshots

<p align="center">
  <table>
    <tr>
      <td align="center">
        <img src="public/assets/screenshots/floating-bar-live.png" alt="Live Liquid Glass Floating Action Bar" width="210" /><br />
        <sub><b>Live Floating Action Bar</b></sub>
      </td>
      <td align="center">
        <img src="public/assets/screenshots/floating-bar-position.png" alt="Floating Bar Position & Size Studio" width="210" /><br />
        <sub><b>Position &amp; Size Studio</b></sub>
      </td>
      <td align="center">
        <img src="public/assets/screenshots/vault.png" alt="Screenshot Vault & Active Auto-Delete Timers" width="210" /><br />
        <sub><b>Screenshot Vault &amp; Timers</b></sub>
      </td>
      <td align="center">
        <img src="public/assets/screenshots/settings.png" alt="Settings & Control Center" width="210" /><br />
        <sub><b>Settings &amp; Privileges</b></sub>
      </td>
    </tr>
  </table>
</p>

---

## Floating Action Bar

* **One-tap actions:**
  * **Keep:** Save permanently (long-press to file into a Collection).
  * **Auto-Delete Timer:** Expire screenshots automatically in `1m`, `5m`, `15m`, `1h`, or `24h`.
  * **Offline OCR and QR:** Extract text, scan QR codes, and detect OTP codes locally with lazily cached ML Kit clients (auto-closed after 60s idle).
  * **Copy Image:** Copy the screenshot image directly to your clipboard in 1 tap to paste into messaging apps without opening the Android Share Sheet.
  * **Open Site (QR / URL indicator):** When a screenshot contains a QR code or detected web link, a compact domain chip appears on the pill asynchronously so you can open the site in 1 tap without delaying pill pop-in.
  * **Share / Share and Burn:** Zero-decode Rust metadata stripping for both JPEG (EXIF/XMP/IPTC/COM) and PNG (`tEXt`/`iTXt`/`zTXt`/`eXIf`/`tIME`) before sharing, with an option to auto-delete right after.
  * **More Tools:** Pin to Screen, Smart Privacy Blur, Quick Crop and Markup (with **Replace Original** vs. **Save as Copy** toggle), Reminders, and Soft-Delete Trash with Undo.
* **4 backdrop styles:** Pick between **Liquid Glass** (`12dp` clear optical blur with glass bezel refraction), **Frosted** (`28dp` matte blur), **Color** (`24dp` accent-tinted glass), and **Solid** (opaque Material 3 pill). On Android 12 to 16, live blur stays strictly inside the pill while 100%-opaque action icons stay crisp over any background.
* **Countdown ring and gestures:** A countdown ring wraps around the thumbnail and pauses whenever you touch the bar or open a menu. Swipe **down, left, or right** to dismiss (swiping **up** bounces back so you never dismiss by mistake). Press and hold for `260 ms` to drag the bar anywhere, or lock its position in Settings.

### Capture More

On Android 11 or later, take a screenshot, then tap **More → Capture More** (the first icon, with arrows above and below a rectangle). Keep the original app open. AnyShot uses Accessibility to capture the screen as you scroll up or down. It does not need the system screenshot preview. Android 14 and later support capture of just the app window. On older versions, the entire display is captured.

Scroll normally in either direction. Keep some content in view between captures. Tap **✓** to review. If there’s a gap, scroll back to fill it or tap **✓** again to use the matched portion. Pinch anywhere to zoom, drag to move, or double-tap to switch between the overview and screen width. Drag the top and bottom handles to crop, then copy, share, save a new image or save and edit. The original screenshot stays separate. Use **×** to cancel and return to the original floating bar.

There is no preset duration, step count or image size. Available storage, memory and image viewer support determine practical limits. Protected windows and some nested or animated views may not work.

## The Vault App

* **Vault:** Automatically imports existing screenshots (while excluding `anyshot_edited_*` and `anyshot_restored_*` outputs). Filter by `All`, `Timers`, `Kept`, `Collections`, `By App`, `Trash`, or hardened `Private` vault. Includes a duplicate cleaner, multi-select PDF export, and a zoomable viewer with **Live Text selection** (long-press any text on a screenshot to select with Android-style handles and copy or share).
* **Hardened Private Vault:** Uses `BIOMETRIC_STRONG | DEVICE_CREDENTIAL` authentication and automatically applies `FLAG_SECURE` while Private Vault content is on screen so Android Recents never captures private thumbnails.
* **Unified Memory Pipeline:** Uses a single app-wide Coil `ImageLoader` (bounded 15% memory cache, no duplicate disk cache) across Compose grids and detail views.
* **Search:** Fast offline full-text search (Room FTS4) across OCR text, notes, source apps, and collections.
* **Editor:** Google Photos–style Liquid Glass bottom dock with Crop, Draw, Shapes, Text, and Smart PII Redact tools plus a **Copy / Replace** toggle in the top bar so you can overwrite originals cleanly without leaving duplicate files behind.
* **Rules & Settings:** Default auto-delete timer, Trash retention (`Immediate`, `7 days`, `30 days`), Burn after use, metadata stripping, automatic PII checks before sharing, system popup hiding, Per-App Rules, local ZIP Backup/Restore, themes, and Root/Shizuku controls.

## Under the Hood

* **Slimmed Native Rust core:** Compiled to `libanyshot_jni.so` (`arm64-v8a` and `armeabi-v7a`) with unused `rusqlite`/`zip` crates gated behind an opt-in `full` Cargo feature. Handles zero-decode JPEG & PNG metadata stripping, overflow-checked in-place RGBA redaction, luminance sampling, downscale+blur, and 64-bit perceptual `dHash` grouping.
* **Android 14–17 Background HUD & Settings Overlay Reliability:** `HudOverlayController` opens the floating bar immediately without blocking shell timeouts, prefers `TYPE_ACCESSIBILITY_OVERLAY` when Accessibility is active so the bar stays visible over Android Settings (`HIDE_NON_SYSTEM_OVERLAY_WINDOWS`), and falls back to `TYPE_APPLICATION_OVERLAY` directly via `ApplicationContext`.
* **Bundled LSPosed / Vector Zero-Flash Hook (Android 14–17):** Includes an optional Xposed/LSPosed hook (`SystemUiScreenshotHook`) with self-hook detection (`XposedHookStatus`) that routes SystemUI through `HeadlessScreenshotHandler` (Android 15–16) or `ScreenshotController#saveScreenshotInBackground` (Android 17+) for true zero-flash capture without attaching `ScreenshotWindow`.
* **Event-driven idle behavior:** Uses an event-driven `MediaStore` `JobScheduler` trigger and scoped exact alarms (sweeping only overdue items on fire), with zero background polling loops and immediate overlay/ML Kit idle cleanup.
* **Optional Root and Shizuku support:** Integrates the official Shizuku SDK (with sticky binder lifecycle listeners) and optional Magisk/`su` root access for one-tap permission setup and fallback silent deletion when All Files Access isn't granted.

---

## Quick Start

> **Upgrading from v3.9.0?** Do not uninstall until you have verified copies of your important Private Vault images outside AnyShot. Android deletes app-local data on uninstall, and AnyShot's built-in ZIP backup excludes Private Vault images. See the [v3.9.1 upgrade note](https://github.com/matheeshaera-beep/AnyShot/releases/tag/v3.9.1).

1. Download the signed APK from the [latest release notes](https://github.com/matheeshaera-beep/AnyShot/releases/latest) and install it on Android 7.0+ (API 24+).
2. For full setup in Standard and Power, grant **Photos / Media** and **Display Over Other Apps**, then enable **AnyShot** in Android’s **Accessibility** settings. You can continue with limited features and finish later under **Settings → Setup & permissions**.
3. Take a screenshot. The floating bar appears right away so you can act on it in one tap.
4. *(Optional)* Tune backdrop styles, auto-hide timing, and Root/Shizuku in **Settings**, or set default timers and Per-App Rules in **Rules**.

---

## Permissions Explained

AnyShot removes `INTERNET` and `ACCESS_NETWORK_STATE` from its manifest and never sends data off your device.

| Permission | What It Does | Required? |
| :--- | :--- | :---: |
| **Photos / Media (`READ_MEDIA_IMAGES`)** | Detects new screenshots and imports existing ones into the Vault. | Required |
| **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)** | Draws the floating action bar and Pin to Screen overlays. | Required for full setup |
| **Notifications (`POST_NOTIFICATIONS`)** | Shows screenshot reminders and fallback actions on Android 13+. | Recommended |
| **Exact Alarms (`SCHEDULE_EXACT_ALARM`)** | Deletes expired screenshots right on schedule. | Optional |
| **All Files Access (`MANAGE_EXTERNAL_STORAGE`)** | Allows silent background deletion without system confirmation prompts. | Optional |
| **Accessibility Service** | Shows the floating bar over Settings, the lock screen, Quick Settings and the notification panel where supported, identifies the active app for per-app rules, and asks supported screenshot previews to dismiss without injecting swipes. On Android 11+, if a new SystemUI screenshot preview has no usable dismiss control, the service can send Back once after verifying that the preview is active and focused. Back is global, so a simultaneous focus change could affect another window. Previews can still appear briefly or remain visible on unsupported devices. Capture More captures the screen as you scroll. LSPosed only replaces popup dismissal. | Required for full setup in both editions |
| **LSPosed / Vector Module** | Enables true zero-flash SystemUI popup suppression on Android 14–17 (scope: `com.android.systemui` + `com.anyshot.app`). | Optional |
| **Root / Shizuku** | One-tap permission auto-grant and fallback silent deletion without All Files Access. | Optional |

---

## Security & Privacy

* **Zero network access:** All OCR, QR scanning, PII detection, JPEG/PNG metadata stripping, and ZIP backups run completely on-device.
* **Hardened Private Vault:** `BIOMETRIC_STRONG` / device credential gate plus automatic `FLAG_SECURE` Recents protection while viewing private screenshots.
* **Memory-safe image engine:** Native Rust image processing uses checked arithmetic with zero `unsafe` blocks, and Root/Shizuku helpers strictly sanitize file paths and inputs.
* **No secrets in Git:** Keystores (`*.jks`, `.keystore.env`), local build caches (`.tools/`), and binaries are excluded via `.gitignore`.
* **Verifiable builds:** Every GitHub Release ships with a signed APK and `SHA256SUMS.txt` so you can verify downloads before installing.

---

## Building Locally

### One-Click Script (Linux / Ubuntu / Pop!_OS)

```bash
./BUILD_APK.sh
```

Sets up portable Eclipse Temurin JDK 21, Gradle, Android SDK/NDK (`28.2.13676358`), Rust Android targets, and a local release keystore (`anyshot-release.jks`), then builds `libanyshot_jni.so` and a signed release APK.

### Manual Build

**Requirements:** JDK 21 (JDK 17+ for builds, JDK 21 for Robolectric SDK 36 tests), Rust (`aarch64-linux-android`, `armv7-linux-androideabi`, `cargo-ndk`), Android SDK 36, NDK `28.2.13676358`, and Gradle 9.x.

```bash
# 1. Run Rust tests (default & full feature sets) & build slimmed native JNI libraries
cd rust
cargo test --workspace
cargo test --workspace --features full
cargo ndk -t arm64-v8a -t armeabi-v7a -o ../app/src/main/jniLibs build --profile release-android -p anyshot-jni
cd ..

# 2. Run Android unit tests
gradle :app:testDebugUnitTest --no-daemon

# 3. Build signed, R8-minified Release APKs (Standard & Power)
KEYSTORE_PATH=/path/to/anyshot-release.jks \
STORE_PASSWORD=... \
KEY_ALIAS=upload \
KEY_PASSWORD=... \
gradle :app:assembleStandardRelease :app:assemblePowerRelease --no-daemon -PanyshotVersionName=3.10.0
```

See [CHANGELOG.md](./CHANGELOG.md) for the full release history.

### GitHub Actions Release Signing

For automated signed builds via `.github/workflows/build-release.yml`, add these secrets under **Settings > Secrets and variables > Actions**:

* `KEYSTORE_BASE64`: Base64-encoded `.jks` or `.keystore` file
* `KEYSTORE_PASSWORD`: Keystore password
* `KEY_ALIAS`: Signing key alias (defaults to `upload`)
* `KEY_PASSWORD`: Key password (optional if identical to `KEYSTORE_PASSWORD`)

Releases require the original AnyShot signing key. Missing credentials stop the build.
Before publishing, `scripts/package-release.sh` verifies both Standard and Power APKs
against the pinned SHA-256 fingerprint of the release certificate. A newly generated
local keystore cannot sign an update for existing users. Never commit the private key.

---

## License

Licensed under the [GNU General Public License v3.0 (GPL-3.0)](./LICENSE).

The [LongScreenshot engine](./rust/crates/stitch-core/README.md) is distributed under the [Apache License 2.0](./app/src/main/assets/licenses/LongScreenshot.txt).
