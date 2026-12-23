# Prism Android Music Player

<div align="center">

[![Android](https://img.shields.io/badge/Android-API%2026%E2%80%9336%2B-3DDC84?style=flat-square&logo=android)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?style=flat-square&logo=kotlin)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.02.01-4285F4?style=flat-square&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![Media3](https://img.shields.io/badge/Media3-1.5.1-informational?style=flat-square)](https://developer.android.com/media/media3)
[![License](https://img.shields.io/badge/License-MIT-blue.svg?style=flat-square)](LICENSE)

**A standalone local music player, synced lyrics viewer, and desktop companion for Android.**

Gapless playback • Dynamic album-art theming • Word-synced lyrics • Desktop P2P sync

</div>

---

## Download & Install

Download the latest APK from **[GitHub Releases](https://github.com/secondjb/Prism-Android-Music-Player/releases)** (Android 8.0+ / API 26+).

## Features

- **Local lossless playback** — Powered by AndroidX Media3 (ExoPlayer) for FLAC, MP3, AAC, M4A, OGG, OPUS, and WAV with gapless transitions, audio focus handling, headset-unplug pause, and persistent media controls.
- **Audio format badges** — Reads embedded Vorbis/ID3 tags to display codec, sample rate, bit depth, and bitrate (e.g., `FLAC · 24-bit / 192 kHz`).
- **Dynamic artwork theming** — Extracts Material Color Utilities palettes from the current cover art with contrast guarding across dark/light surfaces and a wavy animated seekbar.
- **Fast library & two-tier queue** — Swipeable tabs (Playlists, Artists, Songs, Albums), alpha fast-scroller, folder/duration/format filtering, custom playlist covers, drag-to-reorder queue, and swipe gestures.
- **Synced lyrics** — Embedded tags, local `.lrc`/`.ttml` sidecars, and LRCLIB fallback with word-by-word sync, CJK romanization (`Replace`/`Below`), translations, and instrumental interlude indicators.
- **Desktop companion sync** — Pair with [Prism Desktop](https://github.com/secondjb/Prism-Music-Player) over Wi-Fi (mDNS or QR code) or USB ADB reverse for playback handoff, multi-room routing, and playlist/queue/stats sync.
- **Sleep timer** — Countdown by minutes, tracks, or end of queue, with optional finish-current-song behavior.
- **Local listening stats** — Private SQLite analytics (All Time, 30d, 7d, Today) with play-count and listening-time leaderboards.

## Screenshots

| Home | Library | Now Playing |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01_home_screen.png" width="220" alt="Home" /> | <img src="docs/screenshots/02_library_screen.png" width="220" alt="Library" /> | <img src="docs/screenshots/03_now_playing.png" width="220" alt="Now Playing" /> |

| Lyrics | Listening Stats | Settings |
| :---: | :---: | :---: |
| <img src="docs/screenshots/04_lyrics_screen.png" width="220" alt="Lyrics" /> | <img src="docs/screenshots/05_listening_stats.png" width="220" alt="Stats" /> | <img src="docs/screenshots/06_library_settings.png" width="220" alt="Settings" /> |

| Queue | Sleep Timer |
| :---: | :---: |
| <img src="docs/screenshots/07_queue_sheet.png" width="220" alt="Queue" /> | <img src="docs/screenshots/08_sleep_timer.png" width="220" alt="Sleep Timer" /> |

## Quick Start

1. **Grant storage/audio access** on first launch so Prism can index your local music.
2. **Filter folders** (optional) in **Settings** to exclude ringtones, short clips, or unwanted folders.
3. **Pair with Prism Desktop** (optional) — Open **Settings → Companion Sync** and scan the desktop QR code or enter `host:port:token`.

## Build from Source

**Prerequisites:** Android Studio Ladybug (2024.2+), JDK 17 or 21, Android SDK 36/37.

```bash
git clone https://github.com/secondjb/Prism-Android-Music-Player.git
cd Prism-Android-Music-Player
./gradlew assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug      # Install to connected device
./gradlew testDebugUnitTest # Run unit tests
```

## Documentation

- **[Technical Overview & Engineering Notes](docs/TECHNICAL_OVERVIEW.md)** — Architecture, playback/sync pipelines, performance fixes, and methodology.
- **[Changelog](CHANGELOG.md)** — Release history.

*Internal/agent docs:* [ARCHITECTURE.md](docs/ARCHITECTURE.md)

## Related

- [Prism Desktop Music Player](https://github.com/secondjb/Prism-Music-Player) — Windows/Linux/macOS desktop counterpart.

## License

[MIT License](LICENSE)
