# SLAP — Personal Digital Audio Workstation

SLAP is a tablet-first Android DAW interface prototype, designed for landscape-first use with a dedicated portrait layout.

## Current milestone: Visual foundation 0.1.0

- Adaptive landscape and portrait workspace layouts
- Arrangement timeline with selectable tracks and interactive Mute / Solo / Record-arm controls
- Session clip matrix
- Piano Roll grid
- Mixer channel strips
- Instruments, Effects Rack and Browser sections
- Transport controls on the left
- Custom minimalist grey-and-white S launcher icon
- Dark emerald retro-futurist visual system

This milestone is intentionally visual-only. Audio recording, playback, MIDI processing, effects processing and export are not implemented.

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
