# Source this file from Fish to enable this project's SDKs for the current shell.
set -l root (realpath (dirname (status filename))/..)
set -gx ANDROID_HOME "$root/.android-sdk"
set -gx ANDROID_SDK_ROOT "$ANDROID_HOME"
set -gx GRADLE_USER_HOME "$root/.gradle"
set -gx PATH "$root/.flutter-sdk/bin" "$ANDROID_HOME/platform-tools" "$ANDROID_HOME/cmdline-tools/latest/bin" $PATH
