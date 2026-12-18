# SLAP — Voice Recording Studio

SLAP is a tablet-first Android recording workspace focused on recording vocals over imported beats.

## Current milestone: Voice Recording Studio 0.8.0

- FL Studio-inspired playlist with a movable timeline cursor and bar-step transport arrows
- Start playback or vocal recording from the selected cursor position
- Vocal recordings are saved as movable clips with timeline offsets
- Non-overlapping vocal clips share a lane; a new lane is created only when the clip overlaps an existing clip
- Clips snap to a 1/16-note grid based on the editable project BPM
- Timeline zoom control; finer visual placement is available at higher zoom
- Double-tap a clip to open its future mixer-channel assignment panel (currently a placeholder)
- BPM can be set manually; BPM/KEY toolbar shortcut opens VocalRemover's Key/BPM Finder
- Audio-device settings list Android-visible microphone inputs and speaker/headphone outputs, including connected Bluetooth and USB devices when exposed by Android
- Per-lane mute and beat waveform bars redesigned for a denser playlist appearance
- Imports common Android-supported audio formats and records microphone input as 48 kHz mono WAV
- Local project and clip metadata survive app restarts, including migration of existing 0.7.0 projects

## Audio and latency notes

Playback uses Android MediaPlayer and microphone capture uses AudioRecord. The app can seek each source to a timeline position, route a player to a selected Android output device, and request a preferred microphone input. Android may still override an unavailable route. These APIs do not create a shared sample-accurate clock, so a small start offset or device latency can remain. Bluetooth monitoring is particularly variable; wired headphones are recommended for vocal recording.

The device list reflects devices Android currently exposes to the app. A Bluetooth or USB device must be connected and made available by Android before it can be selected. Physical route behavior and recording latency still need verification on the target Xiaomi Pad 8; GitHub Actions only confirms that the Android project compiles.

## Product direction

SLAP is a vocal recording studio, not a MIDI/synth beat maker. The mixer button and per-clip mixer-channel window are UI placeholders for a future mixer implementation. BPM/key detection inside SLAP has been removed; the BPM/KEY toolbar shortcut opens the external VocalRemover tool.

## Build locally

Open the repository in Android Studio and allow Gradle sync. Then choose **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Automated build

GitHub Actions builds a debug APK on pushes to `main` and uploads it as the `SLAP-debug-apk` artifact.

- Package: `com.slap.daw`
- Minimum Android: 8.0 (API 26)
- Compile SDK: 35
- Kotlin + Jetpack Compose
