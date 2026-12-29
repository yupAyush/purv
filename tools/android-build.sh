#!/usr/bin/env bash
# Linux x86_64. Install into this workspace unless an SDK was supplied.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$PWD/.android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$PWD/.gradle}"
tools/android-sdk.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug "$@"
