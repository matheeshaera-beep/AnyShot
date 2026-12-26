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

EDITION="${EDITION:-standard}"
case "$EDITION" in
  standard) FLAVOR_CAP="Standard" ;;
  power) FLAVOR_CAP="Power" ;;
  *) echo "Unsupported EDITION='$EDITION' (expected 'standard' or 'power')"; exit 1 ;;
esac

echo "==> [4/4] Building Android APK (${EDITION})..."
if [[ -n "${STORE_PASSWORD:-}" && -f "${KEYSTORE_PATH:-anyshot-release.jks}" ]]; then
  echo "    Building signed minified ${FLAVOR_CAP} Release APK..."
  gradle ":app:assemble${FLAVOR_CAP}Release" --no-daemon -PanyshotVersionName="${VERSION_NAME:-3.0.0}"
  APK=$(ls "app/build/outputs/apk/${EDITION}/release/"*.apk | head -n 1)
  echo "SUCCESS! Signed Release APK ready: $APK"
else
  echo "    No release keystore env set — building ${FLAVOR_CAP} Debug APK (.debug suffix)..."
  echo "    (For production signed release, run ./scripts/generate-release-keystore.sh once and export KEYSTORE_PATH & STORE_PASSWORD)"
  gradle ":app:assemble${FLAVOR_CAP}Debug" --no-daemon
  APK=$(ls "app/build/outputs/apk/${EDITION}/debug/"*.apk | head -n 1)
  echo "SUCCESS! Debug APK ready: $APK"
fi
