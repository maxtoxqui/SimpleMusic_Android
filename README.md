# Simple Music

**Simple Music** is a 100% Free & Open Source (GNU GPLv3), local-first, lossless-ready music player for Android, part of the **Simple Open** suite.

- **Package ID:** `com.simpleopen.music`
- **License:** GNU General Public License v3.0 ([LICENSE](LICENSE))
- **Minimum Android Version:** Android 10 (API 29) · Target SDK 35
- **Privacy & FOSS:** Zero proprietary services, zero Google Play Services, zero Firebase, zero ads, and zero trackers. F-Droid ready.

## Features (v0.1.0)

- **Lossless & Broad Codec Playback:** Powered by AndroidX Media3 ExoPlayer with the open-source Jellyfin FFmpeg audio decoder (`FLAC`, `ALAC`, `APE`, `WMA`, `Opus`, `WAV`, `MP3`, `AAC`, `OGG`, and more) plus float PCM output.
- **Pure-Kotlin FLAC Metadata & ReplayGain:** Reads FLAC `STREAMINFO` (bit depth, sample rate) and `VORBIS_COMMENT` tags (ReplayGain track/album gain, album artist, disc/track numbers) directly in Kotlin without native tag crashes.
- **Audio Engine Controls:**
  - ReplayGain (Off / Track / Album) with soft peak limiting
  - Playback speed & pitch adjustment (`0.50x`–`2.00x`)
  - A–B loop controller
  - Sleep timer (presets, custom duration, or end of current track)
  - Configurable audio focus policy (Duck / Pause) and optional Bluetooth reconnect auto-resume
- **Smart Local Library Scanner:** Filter out short audio clips (customizable minimum duration, default 30s) and manage folder whitelists and blacklists via Storage Access Framework.
- **Material 3 + AMOLED Pure Black:** Expressive Material 3 interface with System, Light, Dark, and pure `#000000` AMOLED Black themes.
- **Instant Bilingual Support (EN / ES):** Native English and Spanish translations with instant in-app language switching via AndroidX AppCompat per-app locales.

## Building from Source

### Prerequisites
- JDK 21 (bytecode targets Java 17)
- Android SDK with Platform 35 and Build-Tools 35.0.0 (`ANDROID_HOME` configured)

### Commands

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Run Android Lint
./gradlew lintDebug

# Build debug APK
./gradlew assembleDebug
```

## License

Copyright (C) 2026 Simple Open Contributors

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

See [LICENSE](LICENSE) for the full text.
