#!/usr/bin/env bash
# Build the Rust bridge for Android targets and assemble the APK.
#
# Requirements:
#   * Android SDK with platform 35, build-tools 35.0.0
#   * Android NDK 27.0.12077973 (set ANDROID_NDK_HOME or ANDROID_NDK_ROOT)
#   * Rust targets: aarch64-linux-android, armv7-linux-androideabi,
#     x86_64-linux-android
#   * cargo-ndk: cargo install cargo-ndk
#
# Usage:
#   scripts/build-android.sh [debug|release]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODE="${1:-debug}"

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export PATH="$HOME/.cargo/bin:$PATH"

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    if [[ -d "$ANDROID_HOME/ndk/27.0.12077973" ]]; then
        export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.0.12077973"
    fi
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    echo "error: set ANDROID_NDK_HOME to an installed NDK (27.x tested)" >&2
    exit 1
fi

JNI_DIR="$ROOT/android/app/src/main/jniLibs"
mkdir -p "$JNI_DIR"

echo "==> building Rust bridge ($MODE)"
cd "$ROOT"
cargo ndk \
    -t arm64-v8a \
    -t armeabi-v7a \
    -t x86_64 \
    -o "$JNI_DIR" \
    build -p ig-android --release

echo "==> assembling APK"
cd "$ROOT/android"
if [[ "$MODE" == "release" ]]; then
    ./gradlew :app:assembleRelease
else
    ./gradlew :app:assembleDebug
fi

APK_DIR="$ROOT/android/app/build/outputs/apk/$MODE"
echo "==> done: $APK_DIR"
ls -lh "$APK_DIR" 2>/dev/null || true
