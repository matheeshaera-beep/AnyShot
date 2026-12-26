#!/usr/bin/env bash
# ==============================================================================
# AnyShot Rust — One-Click Android APK Builder for Pop!_OS / Ubuntu / Linux
# Double-click this file or run ./BUILD_APK.sh
# Automatically opens a terminal window and stays open on success OR error.
# ==============================================================================

# 1. If launched from a file manager (no TTY), re-launch inside a terminal window
if [[ ! -t 0 && -z "${ANYSHOT_IN_TERM:-}" ]]; then
  SCRIPT_PATH="$(readlink -f "${BASH_SOURCE[0]}")"
  export ANYSHOT_IN_TERM=1
  if command -v gnome-terminal >/dev/null 2>&1; then
    exec gnome-terminal --title="AnyShot Rust APK Builder" -- bash -c "ANYSHOT_IN_TERM=1 bash '$SCRIPT_PATH'"
  elif command -v x-terminal-emulator >/dev/null 2>&1; then
    exec x-terminal-emulator -e bash -c "ANYSHOT_IN_TERM=1 bash '$SCRIPT_PATH'"
  elif command -v konsole >/dev/null 2>&1; then
    exec konsole -e bash -c "ANYSHOT_IN_TERM=1 bash '$SCRIPT_PATH'"
  elif command -v xterm >/dev/null 2>&1; then
    exec xterm -e bash -c "ANYSHOT_IN_TERM=1 bash '$SCRIPT_PATH'"
  fi
fi

set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

# Always keep the terminal open when finished or if any command fails
finish_and_pause() {
  local exit_code=$?
  echo ""
  echo "=================================================================="
  if [[ $exit_code -eq 0 ]]; then
    echo "  BUILD SUCCEEDED! Your signed APK is ready:"
    echo "  $ROOT_DIR/AnyShot-v${VERSION_NAME:-3.0.0}.apk"
  else
    echo "  BUILD FAILED (exit code $exit_code)"
    echo "  Copy the error lines above if you need help fixing it."
  fi
  echo "=================================================================="
  echo ""
  read -rp "Press Enter to close this terminal..." _
  exit $exit_code
}
trap finish_and_pause EXIT

export VERSION_NAME="${VERSION_NAME:-3.0.0}"
TOOLS_DIR="$ROOT_DIR/.tools"
mkdir -p "$TOOLS_DIR"

# Ensure ~/.cargo/bin is on PATH
export PATH="$HOME/.cargo/bin:$PATH"

echo "=================================================================="
echo "  AnyShot Rust v${VERSION_NAME} — Automated Android APK Builder"
echo "=================================================================="
echo ""

# ------------------------------------------------------------------------------
# [1/6] Auto-detect or Auto-download Portable JDK 21 (no sudo required!) & Rust
# ------------------------------------------------------------------------------
echo "==> [1/6] Checking Java 21+ and Rust toolchain..."
find_good_jdk() {
  local cand ver
  for cand in "$TOOLS_DIR/jdk-21" /usr/lib/jvm/java-21-* /usr/lib/jvm/java-17-*; do
    if [[ -x "$cand/bin/java" ]]; then
      ver=$("$cand/bin/java" -version 2>&1 | head -n 1 | sed -E 's/.*"([0-9]+).*/\1/')
      if [[ "${ver:-0}" -ge 17 ]]; then
        echo "$cand"
        return 0
      fi
    fi
  done
  if command -v java >/dev/null 2>&1; then
    ver=$(java -version 2>&1 | head -n 1 | sed -E 's/.*"([0-9]+).*/\1/')
    if [[ "${ver:-0}" -ge 17 ]]; then
      dirname "$(dirname "$(readlink -f "$(command -v java)")")"
      return 0
    fi
  fi
  return 1
}

if GOOD_JDK=$(find_good_jdk); then
  export JAVA_HOME="$GOOD_JDK"
else
  echo "    System Java is older than 17 — downloading portable Eclipse Temurin JDK 21 (one-time, no sudo)..."
  ARCH=$(uname -m)
  case "$ARCH" in
    x86_64|amd64) JDK_ARCH="x64" ;;
    aarch64|arm64) JDK_ARCH="aarch64" ;;
    *) echo "Unsupported CPU architecture: $ARCH"; exit 1 ;;
  esac
  curl -fL "https://api.adoptium.net/v3/binary/latest/21/ga/linux/${JDK_ARCH}/jdk/hotspot/normal/eclipse" -o "$TOOLS_DIR/jdk21.tar.gz"
  rm -rf "$TOOLS_DIR/jdk-tmp" "$TOOLS_DIR/jdk-21"
  mkdir -p "$TOOLS_DIR/jdk-tmp"
  tar -xzf "$TOOLS_DIR/jdk21.tar.gz" -C "$TOOLS_DIR/jdk-tmp"
  mv "$TOOLS_DIR/jdk-tmp"/jdk-* "$TOOLS_DIR/jdk-21"
  rm -rf "$TOOLS_DIR/jdk21.tar.gz" "$TOOLS_DIR/jdk-tmp"
  export JAVA_HOME="$TOOLS_DIR/jdk-21"
fi
export PATH="$JAVA_HOME/bin:$PATH"
echo "    Java OK ($(java -version 2>&1 | head -n 1))"

if ! command -v cargo >/dev/null 2>&1 || ! command -v rustup >/dev/null 2>&1; then
  echo "ERROR: Rust (cargo/rustup) not found. Install from https://rustup.rs"
  exit 1
fi
echo "    Rust OK ($(rustc --version))"

# ------------------------------------------------------------------------------
# [2/6] Portable Gradle 9.3.1 (bypasses old system apt gradle 4.4.1)
# ------------------------------------------------------------------------------
echo "==> [2/6] Setting up Gradle 9.3.1..."
GRADLE_VER="9.3.1"
GRADLE_BIN="$TOOLS_DIR/gradle-${GRADLE_VER}/bin/gradle"
if [[ ! -x "$GRADLE_BIN" ]]; then
  echo "    Downloading Gradle ${GRADLE_VER} (one-time)..."
  curl -fL "https://services.gradle.org/distributions/gradle-${GRADLE_VER}-bin.zip" -o "$TOOLS_DIR/gradle.zip"
  unzip -q -o "$TOOLS_DIR/gradle.zip" -d "$TOOLS_DIR"
  rm -f "$TOOLS_DIR/gradle.zip"
fi
echo "    Gradle OK ($GRADLE_BIN)"

# ------------------------------------------------------------------------------
# [3/6] Auto-detect or Auto-install Android SDK + Build-Tools 36 + NDK 28.2
# ------------------------------------------------------------------------------
echo "==> [3/6] Checking Android SDK & NDK..."
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
mkdir -p "$SDK_DIR"
export ANDROID_HOME="$SDK_DIR"
export ANDROID_SDK_ROOT="$SDK_DIR"

SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$SDKMANAGER" ]]; then
  echo "    Installing Android Command-Line Tools into $SDK_DIR (one-time)..."
  mkdir -p "$SDK_DIR/cmdline-tools"
  curl -fL "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip" -o "$TOOLS_DIR/cmdline-tools.zip"
  rm -rf "$TOOLS_DIR/cmdline-tmp"
  unzip -q "$TOOLS_DIR/cmdline-tmp.zip" -d "$TOOLS_DIR/cmdline-tmp" 2>/dev/null || unzip -q "$TOOLS_DIR/cmdline-tools.zip" -d "$TOOLS_DIR/cmdline-tmp"
  rm -rf "$SDK_DIR/cmdline-tools/latest"
  mv "$TOOLS_DIR/cmdline-tmp/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
  rm -rf "$TOOLS_DIR/cmdline-tools.zip" "$TOOLS_DIR/cmdline-tmp"
fi

# Find an existing NDK or install NDK 28.2.13676358 (AGP 9.1.1 default)
NDK_TARGET_VER="28.2.13676358"
EXISTING_NDK=$(find "$SDK_DIR/ndk" -maxdepth 1 -mindepth 1 -type d 2>/dev/null | sort -V | tail -n 1 || true)

if [[ -z "$EXISTING_NDK" || ! -d "$SDK_DIR/platforms/android-36" || ! -d "$SDK_DIR/build-tools/36.0.0" ]]; then
  echo "    Accepting Android SDK licenses & installing platform-36, build-tools 36.0.0, and NDK ${NDK_TARGET_VER}..."
  yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null 2>&1 || true
  "$SDKMANAGER" --sdk_root="$SDK_DIR" \
    "platform-tools" \
    "platforms;android-36" \
    "build-tools;36.0.0" \
    "ndk;${NDK_TARGET_VER}"
  EXISTING_NDK="$SDK_DIR/ndk/${NDK_TARGET_VER}"
fi

export ANDROID_NDK_HOME="$EXISTING_NDK"
printf 'sdk.dir=%s\n' "$SDK_DIR" > "$ROOT_DIR/local.properties"
echo "    ANDROID_HOME     = $ANDROID_HOME"
echo "    ANDROID_NDK_HOME = $ANDROID_NDK_HOME"

# ------------------------------------------------------------------------------
# [4/6] Persistent Release Keystore (created once so all future updates match!)
# ------------------------------------------------------------------------------
echo "==> [4/6] Checking persistent release signing keystore..."
KEYSTORE_FILE="$ROOT_DIR/anyshot-release.jks"
KEYSTORE_ENV="$ROOT_DIR/.keystore.env"

if [[ ! -f "$KEYSTORE_FILE" ]]; then
  echo "    Creating one-time persistent 4096-bit RSA release keystore (anyshot-release.jks)..."
  GEN_PASS=$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')
  keytool -genkeypair -noprompt \
    -keystore "$KEYSTORE_FILE" \
    -alias "upload" \
    -keyalg RSA \
    -keysize 4096 \
    -validity 10000 \
    -storepass "$GEN_PASS" \
    -keypass "$GEN_PASS" \
    -dname "CN=AnyShot Release, O=AnyShot, C=US"
  cat > "$KEYSTORE_ENV" <<ENVEOF
export KEYSTORE_PATH="$KEYSTORE_FILE"
export STORE_PASSWORD="$GEN_PASS"
export KEY_ALIAS="upload"
export KEY_PASSWORD="$GEN_PASS"
ENVEOF
  chmod 600 "$KEYSTORE_ENV" "$KEYSTORE_FILE"
  echo "    Saved persistent signing key to $KEYSTORE_FILE (keep this file safe for future updates!)"
else
  echo "    Reusing existing persistent keystore: $KEYSTORE_FILE"
fi

# shellcheck disable=SC1090
source "$KEYSTORE_ENV"

# ------------------------------------------------------------------------------
# [5/6] Run Rust Tests & Compile libanyshot_jni.so (arm64-v8a + armeabi-v7a)
# ------------------------------------------------------------------------------
echo "==> [5/6] Running Rust unit tests & compiling native Android .so libraries..."
(cd rust && cargo test -p anyshot-core --release)

if ! cargo --list | grep -qE '^\s+ndk\b'; then
  cargo install cargo-ndk
fi
rustup target add aarch64-linux-android armv7-linux-androideabi >/dev/null 2>&1 || true

(cd rust && cargo ndk \
  -t arm64-v8a -t armeabi-v7a \
  -o ../app/src/main/jniLibs \
  build --profile release-android -p anyshot-jni)

# ------------------------------------------------------------------------------
# [6/6] Build Signed Release APK & Verify Signature
# ------------------------------------------------------------------------------
EDITION="${EDITION:-standard}"
case "$EDITION" in
  standard)
    GRADLE_TASK=":app:assembleStandardRelease"
    APK_DIR="app/build/outputs/apk/standard/release"
    APK_OUT="$ROOT_DIR/AnyShot-v${VERSION_NAME}.apk"
    ;;
  power)
    GRADLE_TASK=":app:assemblePowerRelease"
    APK_DIR="app/build/outputs/apk/power/release"
    APK_OUT="$ROOT_DIR/AnyShot-v${VERSION_NAME}-power.apk"
    ;;
  *)
    echo "Unsupported EDITION='$EDITION' (expected 'standard' or 'power')"
    exit 1
    ;;
esac

echo "==> [6/6] Building signed, minified ${EDITION^} Release APK (v${VERSION_NAME})..."
"$GRADLE_BIN" "$GRADLE_TASK" --no-daemon -PanyshotVersionName="$VERSION_NAME"

APK_SRC=$(ls "$APK_DIR"/*.apk | head -n 1)
cp "$APK_SRC" "$APK_OUT"

APKSIGNER=$(find "$SDK_DIR/build-tools" -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)
if [[ -x "$APKSIGNER" ]]; then
  echo "    Verifying APK signature..."
  "$APKSIGNER" verify --verbose "$APK_OUT"
fi

# Offer 1-tap USB install if phone is connected via adb
ADB="$SDK_DIR/platform-tools/adb"
if [[ -x "$ADB" ]] && "$ADB" devices | grep -qE '\tdevice$'; then
  echo ""
  read -rp "Phone detected over USB! Install $(basename "$APK_OUT") now? [y/N]: " ans
  if [[ "$ans" =~ ^[Yy]$ ]]; then
    "$ADB" install -r "$APK_OUT"
  fi
fi
