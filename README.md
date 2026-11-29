# AnyShot

**AnyShot** is a 100% offline, zero-telemetry Android screenshot vault and instant action manager built in Kotlin and Jetpack Compose. It pairs a 0% idle battery `JobScheduler` capture engine with a pure native View 120Hz floating HUD so every screenshot can be kept, organized, OCR-copied, redacted, pinned, or auto-deleted in one thumb tap.

## Offline Features

- **5-Icon Floating Action HUD** (pure Android View + 1/4-scale `RenderEffect` blur, configurable for Bottom Dock, Top Island, or Right Vertical):
  - **Keep** — Tap to keep permanently (+ lazy offline OCR indexing); long-press to save directly into a Collection (`Receipts`, `Tickets`, `Study`, `Memes`, `+ New`).
  - **Auto-Delete Timer** — Tap for your default timer or long-press for `1m`, `5m`, `15m`, `1h`, `24h`.
  - **OCR Copy Text & QR** — Offline Google Play Services ML Kit Text Recognition v2 & QR scanner with OTP detection, one-tap clipboard copy, and inline **Copied · Delete shot?** (or automatic **Copy & Burn**).
  - **Share / Share & Burn** — Automatically strips EXIF metadata before sharing; long-press to auto-delete right after sharing.
  - **More Tools** (smooth spring-expanded second row) — **Pin to Screen** (draggable/resizable semi-transparent reference window with opacity slider & Close & Delete), **Smart Privacy Blur** (offline PII detection for emails, phone numbers, 13–19 digit cards, OTPs, and `@handles` with permanent pixelation/blackout), **Quick Crop & Markup** (Crop, Arrow, Highlighter, Blur Brush, and 1-tap Social Mockup Export), **Set Reminder**, and **Delete Now** (Soft-Delete Trash with Undo).
- **3-Tab Minimal Vault App**:
  - **Vault** — Pinned Room FTS4 full-text search across OCR text, notes, apps, and collections; single-row filter chips (`All`, `Pending`, `Kept`, `Collections`, `By App`, `Trash`, biometric-locked `.nomedia` `Private` vault); collapsible stats bar; perceptual-hash (`dHash`) burst duplicate cleaner; multi-select merged PDF export; and full-res zoomable detail viewer with voice-to-text notes.
  - **Rules** — Default timers, Trash retention (`Off`, `7 days`, `30 days`), Copy & Burn / Share & Burn defaults, Per-App Rules (Always Keep, Custom Timer, Suppress HUD, Auto-Assign Collection), EXIF stripping, and Auto-PII share guard.
  - **Settings** — Zero-Battery vs Turbo Instant engine, Multi-OEM Popup Suppressor, Quick Settings Tile, Home Screen Search Widget, HUD customization, Local ZIP Backup/Restore, and offline SAF Local Folder Sync.

## Android Permissions Explained

AnyShot requests **zero `INTERNET` permission** and sends nothing off your device.

| Permission | Purpose | Required? |
| --- | --- | --- |
| **Photos / Media (`READ_MEDIA_IMAGES`)** | Detect and display newly captured screenshots in the Vault. | Required |
| **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)** | Render the 120Hz floating HUD and **Pin to Screen** reference overlay. | Recommended |
| **Notifications (`POST_NOTIFICATIONS`)** | Deliver rich thumbnail Reminders and fallback capture actions on Android 13+. | Recommended |
| **Accessibility Service** | Automatically dismiss stock Android/OEM screenshot popups and tag screenshots with their source app for Per-App Rules. | Optional |
| **All Files Access (`MANAGE_EXTERNAL_STORAGE`)** | Enables silent background deletion and instant app-staged Trash. Without it, AnyShot automatically falls back to **Play-Safe Mode** (`MediaStore.createTrashRequest` / `createDeleteRequest`) on Android 11+. | Optional |

## Download

Download the latest signed, R8-minified APK directly from **GitHub Releases** (`AnyShot-vX.Y.Z.apk`), then install it on Android 7.0+ (API 24+).

## Building Locally

Requires JDK 17+ (or 21), Android SDK (API 36), and Gradle:

```bash
# Run unit & Robolectric tests
gradle :app:testDebugUnitTest

# Build Debug APK
gradle assembleDebug

# Build signed, minified Release APK (optional env vars)
KEYSTORE_PATH=/path/to/upload.jks \
STORE_PASSWORD=... \
KEY_PASSWORD=... \
gradle assembleRelease -PanyshotVersionName=1.1.0
```

### Release Signing Secrets (GitHub Actions)

To sign releases automatically in `.github/workflows/build-release.yml`, add these repository secrets under **Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64` — Base64-encoded `.jks` / `.keystore` file
- `KEYSTORE_PASSWORD` — Keystore password
- `KEY_ALIAS` — Signing key alias
- `KEY_PASSWORD` — Key password (optional if identical to `KEYSTORE_PASSWORD`)
