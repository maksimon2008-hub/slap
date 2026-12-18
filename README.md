# SLAP — Personal Digital Audio Workstation

SLAP is a tablet-first Android DAW interface prototype, designed for landscape-first use with a dedicated portrait layout.

## Current milestone: Interactive interface 0.3.8

- Adaptive landscape and portrait workspace layouts
- Project, transport, arrangement, session and editor controls retain their state through orientation changes
- Project settings include selectable tempo, time signature and musical key; those values are reflected in the project strip, transport and Piano Roll
- Browser sample search with filtered results and preview / queue feedback
- Expandable visual effects rack with additional effect slots
- Arrangement timeline with selectable tracks and interactive Mute / Solo / Record-arm controls
- Arrangement editor with an editable track list, clip creation, selection, duplication and deletion
- Per-track Mute / Solo / Record-arm states and adjustable visual level
- Simulated transport clock and bar / beat display while Play or Record is active
- Session matrix with selectable clips, scene launch states, add/delete clip controls
- Piano Roll with a 12-pitch keyboard, 16-step note grid, Draw / Select modes, per-step velocity editing and adjustable snap display
- Mixer with per-channel gain, mute / solo / left-center-right pan controls and level meters
- Instrument rack with selectable generators and adjustable visual parameters
- Effects rack with per-slot bypass and wet controls
- Browser with selectable sample categories and highlighted assets
- Transport controls on the left
- Custom minimalist grey-and-white S launcher icon
- Dark emerald retro-futurist visual system

This milestone remains a visual prototype. The transport clock is simulated; there is no audio engine yet. Audio recording, sound playback, MIDI processing, effect processing and export are not implemented.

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
