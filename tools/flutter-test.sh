#!/usr/bin/env bash
# Linux x86_64. No device or installed app is modified unless "install" is requested.
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-build}
mode="${mode%$'\r'}"
case "$mode" in
    --install|instal) mode=install ;;
    build|install|test) ;;
    *) printf 'Unknown mode %q\n' "$mode" >&2; echo "Usage: $0 [build|install|test]" >&2; exit 2 ;;
esac
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$PWD/.android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$PWD/.gradle}"
export FLUTTER_SUPPRESS_ANALYTICS=true
export DART_SUPPRESS_ANALYTICS=true
export PATH="$PWD/.flutter-sdk/bin:$ANDROID_HOME/platform-tools:$PATH"
if ! command -v flutter >/dev/null; then
    git clone --depth 1 --branch 3.35.7 https://github.com/flutter/flutter.git .flutter-sdk
fi
flutter --version
flutter pub get
flutter analyze --no-pub lib test
flutter test --no-pub
if [[ "$mode" == test ]]; then exit 0; fi
if [[ ! -f "$ANDROID_HOME/platforms/android-36/android.jar" ||
      ! -x "$ANDROID_HOME/platform-tools/adb" ||
      ! -d "$ANDROID_HOME/ndk/28.2.13676358" ||
      ! -d "$ANDROID_HOME/build-tools/35.0.0" ||
      ! -d "$ANDROID_HOME/cmake/3.22.1" ]]; then
    tools/android-sdk.sh
fi
flutter build apk --debug --no-pub --split-per-abi --target-platform android-arm64,android-x64
for abi in arm64-v8a x86_64; do
    apk="build/app/outputs/flutter-apk/app-$abi-debug.apk"
    test -s "$apk"
    bytes=$(stat -c %s "$apk")
    echo "Flutter test APK: $PWD/$apk ($bytes bytes)"
    if (( bytes >= 100000000 )); then
        echo "APK exceeds the 100 MB target." >&2
        exit 1
    fi
done
if [[ "$mode" == install ]]; then
    adb devices
    abi=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')
    case "$abi" in
        arm64-v8a|x86_64) ;;
        *) echo "Unsupported device ABI: $abi" >&2; exit 1 ;;
    esac
    adb install -r "build/app/outputs/flutter-apk/app-$abi-debug.apk"
    adb shell am start -n dev.purv/.MainActivity
fi
