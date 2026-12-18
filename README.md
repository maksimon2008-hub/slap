# SLAP — Voice Recording Studio

SLAP is a tablet-first Android recording studio focused on recording vocals over an existing beat. It is no longer presented as a beat-making workstation.

## Current milestone: Voice Recording Studio 0.7.0

- Single-screen, landscape-first voice recording workspace with continuous horizontal audio lanes
- Russian-first recording interface with compact REC / PLAY transport labels
- Import a beat or other audio file through Android's system picker
- Play multiple audio tracks together using Android MediaPlayer, including device-supported MP3, M4A, AAC, OGG, FLAC and WAV formats
- Press REC to start the imported session and capture the microphone at 48 kHz mono PCM WAV
- Each completed recording is added as a new VOCAL lane, aligned to the beginning of the session for overdubbing (each REC pass currently restarts from the beginning; punch-in / cursor-based recording is planned)
- Imported audio and recorded vocal takes are persisted locally in the project
- Continuous timeline ruler, waveform overview, playhead and per-track mute / volume controls
- Automatic beat analysis estimates tempo (BPM) and musical key after import
- Audio waveform overview is generated from a short decoded section of the audio
- Tracks can be removed from the project without deleting their local source files
- Dark forest / neon-lime visual identity and tablet-first layout
- Runtime microphone permission request and private local recording storage

## Audio and analysis notes

Playback uses Android MediaPlayer for broad format support. All prepared tracks are started together, but timing is best-effort MediaPlayer synchronization rather than a sample-accurate professional multitrack engine. Use wired or low-latency headphones while recording vocals to reduce backing-track bleed and monitoring delay. The 0.7.0 workflow still requires physical verification on the target Xiaomi Pad 8; GitHub Actions only confirms that the Android project compiles.

The analyzer uses the audio decoders available on the device and examines up to 75 seconds for BPM and key estimation. Results are estimates, not guaranteed musical truth; half-time / double-time BPM interpretations and ambiguous tonal material can affect the result. Full file duration is read separately for timeline sizing where Android exposes the metadata.

Microphone takes are recorded as 48 kHz mono WAV. Recording over Bluetooth audio can add monitoring latency; wired headphones are recommended. Physical latency and audio routing still need testing on the target tablet.

## Product direction

SLAP focuses on importing an existing beat, recording a vocal performance, layering takes, and managing continuous audio tracks. The old MIDI/synth audio engine, Piano Roll, sequencer and legacy MIDI project preferences have been removed. There is no beat-writing or generated metronome path in this build.

## Build locally

Open the repository in Android Studio and allow Gradle sync. Then choose:

**Build → Build Bundle(s) / APK(s) → Build APK(s)**

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Automated build

A GitHub Actions workflow is included at `.github/workflows/android.yml`. It builds the debug APK on pushes to `main` and uploads it as the `SLAP-debug-apk` artifact.

- Package: `com.slap.daw`
- Minimum Android: 8.0 (API 26)
- Compile SDK: 35
- Kotlin + Jetpack Compose
