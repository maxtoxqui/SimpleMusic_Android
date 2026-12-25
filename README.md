# Simple Music

**Simple Music** is a 100% Free & Open Source (GNU GPLv3), local-first, lossless-ready music player for Android, part of the **Simple Open** suite.

- **Package ID:** `com.simpleopen.music`
- **License:** GNU General Public License v3.0 ([LICENSE](LICENSE))
- **Minimum Android Version:** Android 10 (API 29) · Target SDK 35
- **Privacy & FOSS:** Zero proprietary services, zero Google Play Services, zero Firebase, zero ads, and zero trackers. F-Droid ready.

## Features (v0.6.0)

- **Lossless & Broad Codec Playback:** Powered by AndroidX Media3 ExoPlayer with the open-source Jellyfin FFmpeg audio decoder (`FLAC`, `ALAC`, `APE`, `WMA`, `Opus`, `WAV`, `MP3`, `AAC`, `OGG`, and more) plus float PCM output.
- **Subsonic / Navidrome Integration:** Multi-server setup with automatic LAN/Remote failover, Keystore-encrypted credentials, unified local/remote deduplication, configurable LRU stream cache, and bit-exact original file downloads (`.flac` stays `.flac`).
- **Pure-Kotlin Metadata & Tag Editor:** Reads FLAC `STREAMINFO` (bit depth, sample rate) and `VORBIS_COMMENT` tags; single and batch tag & embedded cover-art editor for FLAC, MP3 (ID3v2), Ogg Vorbis/Opus, and MP4/M4A/ALAC with persistent local override preservation.
- **Synced Lyrics Engine:** Priority waterfall supporting sidecar `.lrc`, embedded FLAC/ID3/Ogg/MP4 lyrics, Subsonic lyrics, and keyless LRCLIB lookup with word/line sync, tap-to-seek, and one-tap `.lrc` export.
- **Hybrid Artist Profile:** Keyless MusicBrainz → Wikipedia biography + ListenBrainz community charts + Subsonic `getArtistInfo2`/`getTopSongs` + optional Last.fm fallback, alongside personal Weekly/Monthly/All-Time rankings and a "Show missing hits" toggle.
- **Listening Stats, Offline Scrobbling & Smart Mixes:** Rolling Weekly/Monthly/All-Time stats, offline-safe Subsonic `/rest/scrobble` queue, and 7 dynamic Smart Mixes (Weekly Top, Monthly Top, Unplayed/Deep Cuts, Forgotten Gems, Genre/Decade, Artist Radio, Offline-Only) saveable as playlists.
- **Audiophile Engine & QOL Controls:**
  - ReplayGain (Off / Track / Album) with soft peak limiting
  - Smart equal-power crossfade (0–12s for mixes/playlists while preserving gapless album playback)
  - Android 14+ (API 34+) bit-perfect USB DAC routing toggle
  - Playback speed & pitch adjustment (`0.50x`–`2.00x`), A–B loop, and sleep timer
  - Full playlist suite with M3U/M3U8 import/export and two-way Subsonic sync
  - Non-secret local `.zip` Backup & Restore via SAF
  - Jetpack Glance home screen widget with artwork, quality badge, and playback controls
- **Smart Local Library Scanner:** Filter out short audio clips (customizable minimum duration, default 30s) and manage folder whitelists and blacklists via Storage Access Framework.
- **Material 3 + AMOLED Pure Black + Dynamic Album Art Theme:** System, Light, Dark, and pure `#000000` AMOLED Black themes with optional Material You and album-art dynamic accent extraction (preserving pure black in AMOLED mode).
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
