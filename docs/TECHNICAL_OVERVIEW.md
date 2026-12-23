# Technical Overview & Engineering Notes

How Prism Android works under the hood, why key choices were made, and the major improvements implemented along the way. *(For AI-agent/contributor file maps, see [ARCHITECTURE.md](ARCHITECTURE.md).)*

---

## Architecture

```text
Jetpack Compose UI (Material 3, Dynamic Artwork Palette, WavySeekBar)
        ▲  StateFlow / Coroutines
        ▼
Core Subsystems & Services
  ├── Playback: LocalPlaybackEngine (Media3 / ExoPlayer) + SleepTimerManager
  ├── Sync: LanWebSocketSyncTransport (OkHttp) + NsdDiscoveryManager (mDNS)
  ├── Metadata: MediaStoreAudioRepository + AudioTagMetadataExtractor
  └── Persistence: DataStore Preferences + SQLite (playlists, stats, caches)
```

## Core Subsystems

### Playback Engine
- **AndroidX Media3 (ExoPlayer):** Direct playback for FLAC, MP3, AAC, M4A, OGG, OPUS, and WAV with gapless pre-buffering, position persistence, audio focus ducking/pausing, and `ACTION_AUDIO_BECOMING_NOISY` protection.
- **Sleep Timer:** Supports time countdowns, track-count stops, end-of-queue stops, and advancing to the next track paused at `0:00` when finishing the final song.

### Dynamic Theming & UI
- **Material Color Utilities:** Extracts dominant/accent palettes from active album artwork with luminance contrast guards across dark and light surfaces.
- **Custom Canvas components:** Multi-layer sine-wave `WavySeekBar` reacting to playback state and an auto-hiding alpha fast-scroller.

### Synchronized Lyrics
- Resolves embedded USLT/Vorbis tags first, then local `.lrc`/`.ttml` sidecars, then LRCLIB over HTTP.
- Renders word/syllable sync, animated instrumental interlude indicators, translations, and CJK romanization (`Replace` / `Below`).

### P2P Companion Sync
- Discovers Prism Desktop via Android `NsdManager` (`_prism._tcp` / `_prism-sync._tcp`), with dual-stack endpoint recovery and CameraX/ZXing QR pairing.
- Uses `kotlinx.serialization` `SyncFrame` messages over WebSocket for `handshake`, `state_sync`, `queue_sync`, `command`, `swap_device`, `output_routing`, and deduplicated `stats_sync`.
- Supports USB ADB reverse forwarding (`127.0.0.1:9876`) when Wi-Fi is noisy or isolated.

### Local Storage & Analytics
- Filters MediaStore entries by folder, minimum duration, and file format.
- Stores play history in local SQLite with no external telemetry; leaderboards aggregate across All Time, 30 Days, 7 Days, and Today.

## Key Improvements & Methodology

| Area | Problem | Fix / Methodology |
| :--- | :--- | :--- |
| **Library ANRs & jank** | Repeated regex parsing and unpaginated cache reads on the main thread | Cached `ArtistNameParser` regexes, memoized row artist resolution, and paginated SQLite cache loads. |
| **Search responsiveness** | Filtering large libraries on the UI thread | Precomputed normalized search indices and ran filtering off the main thread. |
| **Color theming** | Flat or low-contrast palette results from Palette API | Upgraded album art extraction to Material Color Utilities with contrast guarding. |
| **Stats-only sync** | Stats-only companion sessions leaking playback or duration state | Isolated stats-only sessions from transport routing and added transition recovery. |
| **Sleep timer UX** | Collapsed bottom-sheet peek and end-of-song edge cases | Fixed nested drag-down behavior, trimmed overflow labels, and advanced paused to `0:00`. |
| **Build speed** | Slow repeated Gradle builds | Enabled Gradle parallel execution, build cache, and configuration cache. |

## Tech Stack

- **Language & UI:** Kotlin 2.2.10, Jetpack Compose (BOM 2026.02.01), Material 3, Coil 2.7.0
- **Audio & Media:** AndroidX Media3 (ExoPlayer 1.5.1)
- **Networking & Pairing:** OkHttp 4.12.0, `kotlinx.serialization` 1.7.3, CameraX 1.4.1, ZXing 3.5.3, Android `NsdManager`
- **Persistence:** Jetpack DataStore, SQLite
- **SDK:** Min API 26 (Android 8.0), Target API 36/37
