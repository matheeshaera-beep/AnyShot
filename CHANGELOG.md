# Changelog

All notable changes to **AnyShot** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [3.10.0] - 2026-12-31

### Added
- **Manual Capture More (Extended Screenshots):** Scroll up or down in any app using a native Rust stitching engine (`stitch-core`) with live preview, bidirectional stitching, gap-recovery prompts, and post-capture cropping.
- **App-Wide Liquid Glass UI:** Expanded live optical Liquid Glass refraction, adaptive contrast veils, touch-reactive specular illumination, and spring motion across the viewer, editor, search bar, multi-select toolbar, floating HUD, menus, badges, and sheets.
- **Live Text Selection in Screenshot Viewer:** Long-press directly on any text inside a screenshot (at any zoom level) to highlight it with Android-style teardrop drag handles and a floating Liquid Glass **Copy / Select all / Share** toolbar.
- **Google Photos–Style Editor Dock:** Redesigned the portrait editor bottom dock with a unified floating Liquid Glass surface, dedicated Rotate 90° and Reset icon actions, compact aspect-ratio pills, custom vector icons for Pen, Marker, Shapes, Text, and Redact, live stroke-size preview, and a 5-tab mode rail.

### Changed
- **Screenshot Viewer & Fullscreen:** Unified fullscreen toggle into a single smooth 240 ms transition that fits unzoomed images cleanly to the display while preserving your current zoom/pan when hiding controls; slimmed the *Details, Timer & Text* pill and centered images evenly between chrome bars.
- **Editor Canvas & Markup:** Crop handles and grids now appear exclusively in Crop mode; drawing and text tools can zoom/pan across the full editing workspace without a bounding box or affecting crop exports, and switching between tool trays animates smoothly without stretching or shifting the image.
- **Extended Screenshot Preview:** Long captures now open fully zoomed out with a cleaner crop canvas (removed cluttering hint/pixel text).

### Fixed
- **Details, Image Info & Reminder Sheets:** Fixed a Material 3 `ModalBottomSheet` layout/clipping bug where applying glass styling directly to the sheet modifier pinned the background at the top of the screen and clipped `File Info`; removed duplicate card padding and fixed chip sizing/scrolling.
- **Pinned Screenshot Gestures:** Anchored pinch-to-zoom to your finger midpoint (up to 8×), enabled smooth 1- and 2-finger panning, added double-tap zoom/reset, and prevented finger-lift jumps or accidental window drags.
- **Extended Screenshot Stitching:** Fixed repeated content on similar list cards, rejected valid overlaps on faster scrolls, stationary footers repeating mid-capture, off-center crop handle jumps, and rate-limited final captures skipping missing-content warnings.
- **Vault & Selection:** Fixed unreliable long-press multi-select entry and improved text contrast on dark sheets.

## [3.9.2] - 2026-12-26

### Changed
- Split builds into **Standard** (everyday devices, no Root/Shizuku/LSPosed) and **Power** (optional Root, Shizuku, and LSPosed/Vector integrations) editions.
- Added automated release signing verification (`scripts/package-release.sh`) and `SHA256SUMS.txt` publication.

[3.10.0]: https://github.com/matheeshaera-beep/AnyShot/compare/v3.9.2...v3.10.0
[3.9.2]: https://github.com/matheeshaera-beep/AnyShot/compare/v3.9.1...v3.9.2
