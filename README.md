# SLAP — Personal Digital Audio Workstation

SLAP is a tablet-first Android DAW interface prototype, designed for landscape-first use with a dedicated portrait layout.

## Current milestone: Studio visual refresh 0.5.3

- Adaptive landscape and portrait workspace layouts
- Project settings, Piano Roll note pattern and 16 velocity values are stored locally on the device
- Workspace editor state is retained while switching tabs and during configuration changes
- Project settings include selectable tempo, time signature and musical key; those values are reflected in the project strip, transport and Piano Roll
- Browser with searchable sample categories and local recorded/imported audio preview, import and export
- Expandable Effects Rack with live effect bypass and wet controls
- Arrangement timeline with selectable tracks and interactive Mute / Solo / Record-arm controls
- Arrangement editor with an editable track list, clip creation, selection, duplication and deletion
- Per-track Mute / Solo / Record-arm states and adjustable visual level
- Audio output foundation using Android AudioTrack in stereo PCM at 48 kHz, with low-latency mode requested when supported
- Audible metronome click on Play, synchronized to BPM and time signature
- Microphone recording with runtime permission request, mono PCM capture at 48 kHz and WAV take finalization
- Recorded WAV takes are stored in the app-private recordings folder and listed in Browser under User Imports
- Saved takes can be auditioned in Browser and exported through Android's Create Document system picker
- WAV, MP3, M4A, AAC, OGG and FLAC imports can be copied into SLAP's private audio library via Android's system picker (codec support depends on the device)
- Meter-aware one-bar MIDI sequencing from Piano Roll, with per-step velocity, looped playback on Play and live pattern updates without restarting the playhead
- Short synthesized note audition when tapping a Piano Roll key cell
- Four built-in synth programs with live waveform, cutoff, resonance and output controls
- Realtime built-in DSP effects: EQ, compressor, reverb, saturation, echo delay, chorus, phaser and gate
- Simulated transport clock and bar / beat display while Play or Record is active
- Session matrix with selectable clips, scene launch states, add/delete clip controls
- Piano Roll with a 12-pitch keyboard, 16-step note grid, Draw / Select modes, per-step velocity editing and adjustable snap display
- Mixer with per-channel gain, mute / solo / left-center-right pan controls and level meters
- Instrument rack with selectable generators and adjustable visual parameters
- Effects rack with per-slot bypass and wet controls
- Browser with selectable sample categories and highlighted assets
- Transport controls on the left
- Custom dark-forest and neon-lime S launcher icon
- Full dark-emerald / neon-lime visual refresh: redesigned brand header, transport strip, project card, navigation rail, active states and higher-contrast work panels

This is an early audio alpha, not a complete DAW engine. AudioTrack renders the metronome, a looped 16-step MIDI pattern, built-in synth programs and the current DSP effect chain. Microphone takes are captured as 48 kHz mono WAV files. Recorded and imported audio is stored locally, can be previewed in Browser through Android MediaPlayer, and can be exported through the system Save dialog. Imported media is not yet scheduled as Arrangement clips or mixed with the MIDI sequencer. Multitrack arrangement playback, synchronized audio clip placement and MIDI recording are still pending.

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
