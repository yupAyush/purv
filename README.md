# Purv

Purv is an Android app that keeps a rolling audio buffer. Start recording before a conversation or lecture, then tap **Save** to keep the last 5, 10, 15, 30 or 60 minutes. You can save several moments without stopping the session.

## Recording

1. Choose a time window and tap **Start recording**. Allow microphone access and notifications.
2. Tap **Save** in the app, the ongoing notification or the home screen widget. Wait for confirmation.
3. Tap **Stop** to clear unsaved audio. Open **Library** to play, search, transcribe or delete saved moments.

Recording continues with the screen locked. When Android reports a call, Purv releases the microphone and waits for the call to end. Playback skips the pause. Pressing **Stop** while paused cancels automatic resume. If the service ends, start a new session manually.

To add the widget, long-press an empty area of the home screen, open **Widgets** and select **Purv**. If the widget shows **Set up**, start a recording in the app once to grant permissions.

## Build a debug APK

The included scripts target Linux x86_64. Install JDK 17 or 21, Git, curl, unzip and xz. Run the following command from the project root with internet access.

```sh
./tools/flutter-test.sh build
```

The script uses an available Flutter SDK or downloads Flutter 3.35.7. It resolves dependencies, analyzes Dart, runs Flutter tests and builds separate debug APKs. It installs missing Android SDK components locally. Review any Android license prompts.

| Target | APK |
| --- | --- |
| Most 64-bit Android phones | `build/app/outputs/flutter-apk/app-arm64-v8a-debug.apk` |
| x86_64 Android emulator | `build/app/outputs/flutter-apk/app-x86_64-debug.apk` |

### Install on a phone

Use Android 10 or later. Enable USB debugging, connect the phone and authorize the computer. Set `ANDROID_SERIAL` if several devices are connected.

```sh
./tools/flutter-test.sh install
```

The script builds, installs and launches Purv. Updates require the same signing key. **Uninstalling Purv or clearing app data deletes your recordings.**

## Privacy and transcription

Audio stays on the device in encrypted chunks. Recording metadata and transcript text use app-private storage without additional app-level encryption. Android backup is disabled. Get permission before recording other people.

For offline transcription, use the speech settings to download and import a supported multilingual Whisper model (`ggml-tiny.bin` or `ggml-base.bin`). Purv verifies the model before importing it. In **Library**, open the recording's menu and choose **Transcript**, then select the model you imported. Try **Tiny** first on slower phones. Keep the app open while it runs.

Purv processes up to 30 seconds of audio at a time. The percentage may pause while Whisper processes a block. Tap the progress control to cancel. If a block exceeds three minutes, Purv requests a stop and reports a timeout. Cancelled or failed runs leave any previous transcript intact.

## Development

Flutter screens live in `lib/`. The Flutter Android host in `android/` shares the recording service, widget, storage and native audio code in `app/src/main/`. Keep both directories. The root Gradle project builds the older native Android interface.

Run Dart analysis and Flutter tests without building an APK.

```sh
./tools/flutter-test.sh test
```

Run the host storage and codec tests with Python 3, a JDK, g++, pkg-config and the libopus development headers installed.

```sh
python3 tools/storage-test.py
sh tools/codec-test.sh
```

See the [developer notes](docs/development.md) for storage details and device testing.

## License

Purv's original code is available under the [MIT License](LICENSE). Third-party dependencies and separately downloaded models retain their respective licenses.
