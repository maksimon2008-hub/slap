# SLAP — Personal Digital Audio Workstation

SLAP is a tablet-first Android DAW interface prototype, designed for landscape-first use with a dedicated portrait layout.

## Current milestone: Audio Clip Engine alpha 0.6.0

- Adaptive landscape and portrait workspace layouts
- Project settings, Piano Roll note pattern and 16 velocity values are stored locally on the device
- Workspace editor state is retained while switching tabs and during configuration changes
- Project settings include selectable tempo, time signature and musical key; those values are reflected in the project strip, transport and Piano Roll
- Browser with searchable sample categories and local recorded/imported audio preview, import and export
- Expandable Effects Rack with live effect bypass and wet controls
- Arrangement timeline with selectable tracks, audio clip placement, duplication, deletion and interactive Mute / Solo / Record-arm controls
- Browser can place recorded or imported PCM16 WAV files on the selected Arrangement track; clips occupy the first free four-bar slot and persist with the project
- Per-track Mute / Solo / Record-arm states and adjustable visual level
- Audio output foundation using Android AudioTrack in stereo PCM at 48 kHz, with low-latency mode requested when supported
- Arrangement PCM WAV playback is mixed sample-by-sample with the MIDI sequencer, synth voices, metronome and DSP chain
- PCM16 WAV clips support mono/stereo sources from 8–96 kHz, resampled to 48 kHz for playback, up to 166 seconds per clip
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

This is an early audio alpha, not a complete DAW engine. AudioTrack renders the metronome, a looped 16-step MIDI pattern, built-in synth programs, the current DSP effect chain and basic synchronized PCM WAV Arrangement clips. Recorded and imported audio is stored locally, can be previewed in Browser through Android MediaPlayer, and can be exported through the system Save dialog. Arrangement playback currently accepts uncompressed PCM16 WAV (mono or stereo, 8–96 kHz source); MP3, M4A, AAC, OGG and FLAC remain preview/import-only until a compressed-audio decoder is added. Each placed WAV clip is limited to about 2:46 to keep decoded audio memory bounded. Track mute/solo/volume, fades, time-stretching, MIDI recording and full-length transport positioning remain future work.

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
