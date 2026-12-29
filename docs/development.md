# Purv developer notes

## Design

The shared Kotlin package root is app/src/main/java/dev/purv. Both Android hosts include this source directory. Hilt bindings live in PurvApplication.kt. Build configuration lives in build.gradle.kts, settings.gradle.kts, app/build.gradle.kts, gradle.properties and app/src/main/AndroidManifest.xml.

| Source under package root | Responsibility |
|---|---|
| lib/main.dart | Flutter screens, controls, search, confirmations and dialogs |
| android/app/src/main/java/dev/purv/MainActivity.kt | Android permissions, channels, playback and model import |
| recording/AudioRecordingService.kt, RecordingController.kt | Typed foreground session, non-sticky lifecycle, wake lock, notification commands |
| recording/AudioCaptureEngine.kt, Microphone.kt, RecordingStateManager.kt | Reusable 320-sample input, 16 kHz mono, input health, state transitions |
| repository/TemporaryAudioRepository.kt | Bounded pool and ordered Save/PCM queue, sample clock and rotation |
| recording/OpusEncoder.kt, app/src/main/cpp/codec.cpp | Independent 24 kbps target Opus packets with encoder delay compensation |
| storage/ChunkManager.kt | Serialization, RetentionManager, ownership, save journal and recovery |
| storage/AudioStorageManager.kt | Space checks, per-chunk Keystore AES-256-GCM and sole audio deletion authority |
| data/PurvDatabase.kt | Room entities and DAOs, schema version 1 |
| preferences/RecordingPreferences.kt | DataStore and RetentionSettings |
| repository/SavedAudioRepository.kt, playback/RecordingSource.kt | Streaming virtual WAV backed by one decrypted chunk at a time |
| ai/ModelDownloadManager.kt, ai/WhisperCppEngine.kt, repository/TranscriptionRepository.kt | Verified imports, offline inference, local transcripts |
| app/src/main/cpp/CMakeLists.txt, app/src/main/cpp/speech.cpp | Native build and optional JNI speech bridge |

Audio capture runs independently of storage on an IO worker. A second worker accumulates up to 480000 samples in RAM, encodes and seals each chunk while input continues. Queue saturation ends the session instead of silently discarding captured frames. Wall-clock display uses a first-read anchor with sample offsets. Cleanup runs at startup, after sealing, every five seconds of captured samples and at session end. Windows are session-local. Physical retention is chunk-granular. A partially overlapping chunk can contain up to 30 seconds before the requested boundary. Saved playback and transcription clip to the requested sample range. Manually deleting a save during recording can remove its uniquely owned samples from later saves.

The writer journals PendingSave and WRITING together, writes a synchronized .part file then renames it, commits the recording, promotes shared chunks and inserts ordered RecordingChunk ranges atomically. Uncommitted PCM and incomplete writes can be lost on process death. Reopening authenticates finalized WRITING files, replays pending intents and discards incomplete files. DELETING tombstones retry key destruction and unlink before DELETED rows are pruned. Process death delays cleanup until next launch. Failed saves must never be inferred successful from a button tap.

See docs/schema.sql for a host SQLite test mirror. Room is authoritative. Export JSON into app/schemas on first successful build, commit it and add tested explicit migrations before changing v1. Do not use destructive fallback.

## Verification checklist

- [x] Host libopus JNI round trips and truncated-stream rejection via `sh tools/codec-test.sh` (JDK, g++, pkg-config and libopus headers).
- [x] Host codec stress run via `STRESS=1 sh tools/codec-test.sh`. 240 synthetic chunks, 115200000 samples. This does not exercise Android or real-time recording.
- [x] Host SQLite boundary, pending save, repeated ownership, rollback and writing protection via `python3 tools/storage-test.py`.
- [ ] Phases 1–2. Run app/src/test/java/dev/purv/recording/AudioCaptureEngineTest.kt. Check denial, explicit retry, background and lock, notification actions, contention, mic privacy toggle, revoked permission, route change, force-stop and reboot.
- [ ] Phases 3–6. Run RetentionTest.kt and app/src/androidTest/java/dev/purv/StorageTest.kt. Check actual Room and Keystore, encryption tamper, rotation, repeated saves, concurrent cleanup, replay and space handling. Test every retention option with spoken time markers, Save at 29.99/30.01 seconds and just before Stop. Verify shared playback and deletion. Kill between journal, write, rename and commit and inspect next start.
- [ ] Phase 7. Verify both model hashes and imports, airplane mode, English, Hindi and Hinglish, search, cancellation, missing model and no-AI builds.
- [ ] Phase 8. Two hours of real microphone capture on physical devices including API 29, 33, 34 and 36. Track missed audio, memory with adb shell dumpsys meminfo dev.purv, CPU, wake lock release and battery with adb shell dumpsys batterystats. Repeat near disk exhaustion. Verify release signing, native packaging, dependency licenses and 16 KB page support before distributing.

## References

[AudioRecord](https://developer.android.com/reference/android/media/AudioRecord) · [Input sharing](https://developer.android.com/media/platform/sharing-audio-input) · [Microphone service rules](https://developer.android.com/develop/background-work/services/fgs/service-types) · [Notification permission](https://developer.android.com/develop/ui/views/notifications/notification-permission) · [StorageManager](https://developer.android.com/reference/android/os/storage/StorageManager) · [Media3 custom data sources](https://developer.android.com/media/media3/exoplayer/customization) · [Android tools](https://developer.android.com/studio) · [Whisper models](https://huggingface.co/ggerganov/whisper.cpp)
