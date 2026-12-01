#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

echo "==> [1/4] Running Rust core unit tests..."
cargo test --manifest-path rust/Cargo.toml -p anyshot-core --release

echo "==> [2/4] Ensuring cargo-ndk & Android Rust targets..."
if ! cargo --list | grep -qE '^\s+ndk\b'; then
  cargo install cargo-ndk
fi
rustup target add aarch64-linux-android armv7-linux-androideabi

echo "==> [3/4] Compiling libanyshot_jni.so (arm64-v8a + armeabi-v7a)..."
(cd rust && cargo ndk \
  -t arm64-v8a -t armeabi-v7a \
  -o ../app/src/main/jniLibs \
  build --profile release-android -p anyshot-jni)

echo "==> [4/4] Building Android APK..."
if [[ -n "${STORE_PASSWORD:-}" && -f "${KEYSTORE_PATH:-anyshot-release.jks}" ]]; then
  echo "    Building signed minified Release APK..."
  gradle assembleRelease --no-daemon -PanyshotVersionName="${VERSION_NAME:-3.0.0}"
  APK=$(ls app/build/outputs/apk/release/*.apk | head -n 1)
  echo "SUCCESS! Signed Release APK ready: $APK"
else
  echo "    No release keystore env set — building Debug APK (.debug suffix)..."
  echo "    (For production signed release, run ./scripts/generate-release-keystore.sh once and export KEYSTORE_PATH & STORE_PASSWORD)"
  gradle assembleDebug --no-daemon
  APK=$(ls app/build/outputs/apk/debug/*.apk | head -n 1)
  echo "SUCCESS! Debug APK ready: $APK"
fi
