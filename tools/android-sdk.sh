#!/usr/bin/env bash
# Linux x86_64. Install into this workspace unless an SDK was supplied.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$PWD/.android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$PWD/.gradle}"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$sdk" ]]; then
  if command -v sdkmanager >/dev/null; then
    sdk=$(command -v sdkmanager)
  else
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT
    curl --fail --location --retry 2 https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip -o "$tmp/sdk.zip"
    echo "4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583  $tmp/sdk.zip" | sha256sum -c -
    unzip -q "$tmp/sdk.zip" -d "$tmp"
    mkdir -p "$ANDROID_HOME/cmdline-tools"
    test ! -e "$ANDROID_HOME/cmdline-tools/latest"
    mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  fi
fi
"$sdk" --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-36" "build-tools;35.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
