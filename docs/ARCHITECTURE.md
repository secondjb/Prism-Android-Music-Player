# Prism Android Music Player — Architectural Specification & System Guide

> **Audience**: AI Agents and Core Contributors.
> **Purpose**: Authoritative reference for subsystem design, data flow, playback lifecycle, P2P sync protocol, and persistence across the Android app.

---

## 1. System Overview

Prism Android is a modern, high-fidelity music player and companion controller built on **Jetpack Compose**, **Material Design 3**, and **AndroidX Media3 (ExoPlayer)**.

```
+-----------------------------------------------------------------------------------+
|                        Jetpack Compose Presentation Layer                         |
|                                                                                   |
|  [MainActivity.kt] App Scaffolding, Navigation Coordinator, Audio Engine Binding  |
|     ├── [DashboardScreen.kt] Overview & Quick Actions                             |
|     ├── [LibraryScreen.kt] Swipeable Library Tabs (Playlists, Artists, Songs, ...) |
|     │     └── [FastScrollbar.kt] Dynamic-Themed Fast Scroller (Sort-Aware Bubble, 3s Auto-Hide) |
|     ├── [NowPlayingScreen.kt] Fullscreen Player (Fluid Art, WavySeekBar, Lyrics)   |
|     │     ├── [SleepTimerModal.kt] M3 Timer (Icons.Outlined.Timer, clean action icons) |
|     │     ├── [DeviceSwitcherSheet.kt] Local vs Desktop Output Routing & Disconnect |
|     │     └── [QueueBottomSheet.kt] Queue Inspector, Drag Handles & Reorder Menu   |
|     ├── [FullScreenLyricsPage.kt] Syllable/Line Synced Lyrics + Romanization      |
|     │     ├── [WordSyncedLyricsHelper.kt] Shared Word/Syllable Romanized Sync     |
|     │     └── [InstrumentalDotsIndicator.kt] Material 3 Instrumental 3-Dot Animation |
|     ├── [StatsScreen.kt] Listening Analytics (Time vs Plays Leaderboards)         |
|     ├── [SettingsScreen.kt] Companion Pairing, Double-Counting, Storage Clears    |
|     └── [PrismScreenPreviews.kt] Standalone @Preview Fixtures (Compose Preview)   |
|                                                                                   |
|  Theming: [Theme.kt] (Material 3 Dynamic Palette from Album Art; error = primary)  |
|  State Holders: [LibraryViewModel], [SyncViewModel], [StatsViewModel]             |
+-----------------------------------------▲-----------------------------------------+
                                          │ StateFlow / Coroutines
+-----------------------------------------▼-----------------------------------------+
|                               Core Subsystems & Services                          |
|                                                                                   |
|     ├── [PlaybackEngine.kt] / [LocalPlaybackEngine.kt] + [PlaybackQueueManager.kt]    |
|     │     ├── Two-Tier Queue, Reshuffle-on-Wrap, Cycle Preservation & Lyrics Bridge   |
|     │     └── [ReplayGainEngine.kt] (Sample-Accurate PCM Gain + Peak Limiter Sink)  |
|     └── [PrismPlaybackService.kt] (ExoPlayer + PrismRenderersFactory + MediaSession)  |
|                                                                                   |
|  [P2pSyncClient.kt] (OkHttp WebSocket Client + NsdManager mDNS)                   |
|     ├── Bi-directional SyncFrame Protocol (`command`, `state_sync`, `stats_sync`) |
|     └── Remote Output Routing & Handover                                          |
|                                                                                   |
|  Storage & Persistence:                                                           |
|     ├── [MediaStoreAudioRepository.kt] Local Device Audio, DateAdded & Tag Extraction |
|     ├── [AudioTagMetadataExtractor.kt] (Artists, Lyrics, ReplayGain Vorbis/ID3/APEv2/MP4) |
|     ├── [ArtistNameParser.kt] & [ArtistSplitRepository.kt] (Multi-Artist & Overrides) |
|     ├── [LibrarySearchRanker.kt] (Tiered Relevance Ranking: Title > Artist > Album > Lyrics) |
|     ├── [PrismPreferencesRepository.kt] SharedPrefs & Persisted Queue (`originalQueue`) |
|     ├── [PlaylistRepository.kt] JSON Custom Playlists                             |
|     └── [ListeningStatsEngine.kt] SQLite Database (`listening_stats.db`)          |
+-----------------------------------------------------------------------------------+
```

---

## 2. Audio Playback & Engine Architecture (`core/playback/`)

### 2.1 Playback Engine (`PlaybackEngine.kt`, `LocalPlaybackEngine.kt`, `PlaybackQueueManager.kt`, `PrismPlaybackService.kt`)
Playback is powered by **AndroidX Media3 (ExoPlayer)**:
1. **Audio Quality, ReplayGain & Buffering**:
   - `PrismPlaybackService` configures `PrismRenderersFactory` (`enableAudioFloatOutput(true)` for 24-bit/32-bit lossless float PCM + `enableAudioTrackPlaybackParams(true)`) and `DefaultLoadControl` tuned for local/LAN playback (`15s`–`30s` buffers) to minimize RAM footprint. `ForwardingPlayer` is the single dispatch point for external next/previous media commands, and `onDestroy()` preserves activity/engine-owned `MediaSessionBridge` callbacks.
   - `LocalPlaybackEngine` delegates queue, shuffle, persistence hydration, and remote reconciliation state to pure-Kotlin `PlaybackQueueManager`, maintaining ExoPlayer as a normalized 2-item sliding window (`[current, next]`, trimming consumed items before `currentMediaItemIndex` and verifying `mediaId` continuity across gapless transitions), keeps `_positionMsFlow` synced, and inspects ExoPlayer's active `Tracks` (`onTracksChanged`) to report real decoded `sampleRate`, `bitDepth`, `channels`, and `bitRateKbps` on `currentTrack`.
   - **Shuffle & Queue Integrity**: `PlaybackQueueManager` preserves `originalQueue` in `persisted_queue.json`, hydrates `isShuffleEnabled`/`repeatMode` preferences even on cold empty state, supports direct `shufflePlay(...)` from all-library/playlist actions, isolates `toggleShuffle()` when playing transient `userQueue` tracks, reshuffles on `RepeatMode.ALL` wraps without consecutive duplicates, keeps `currentQueueIndex` pinned across `reorderQueue`, and preserves larger local superset queues against 100-track remote sync slices (`p2pSync.ts`).
2. **ReplayGain Pipeline (`ReplayGainEngine.kt`, `AudioTagMetadataExtractor.kt`)**:
   - `AudioTagMetadataExtractor` extracts `ReplayGainTags` (`REPLAYGAIN_TRACK_GAIN`/`PEAK`, `REPLAYGAIN_ALBUM_GAIN`/`PEAK`, `RVA2`, and Opus `R128_*` Q7.8) across FLAC Vorbis Comments, Ogg Vorbis/Opus, ID3v2.3/2.4 (`TXXX`/`RVA2`), RIFF WAV `id3 `, seekable APEv2 footers, and seekable MP4/M4A `moov.udta.meta.ilst.----` atoms.
   - Because ExoPlayer bypasses `audioProcessorChain` when float PCM output is active, `PrismRenderersFactory` wraps `DefaultAudioSink` in `ReplayGainAudioSink` (`ForwardingAudioSink`) and subclasses `MediaCodecAudioRenderer` (`PrismMediaCodecAudioRenderer`) so `activeTrackId` switches sample-accurately on `onProcessedStreamChange` / `onPositionReset`.
   - `ReplayGainCalculator` applies `ReplayGainMode` (`TRACK` / `ALBUM` / `OFF`) with `-6.5 dB` untagged preamp fallback matching Prism Windows and peak ceiling anti-clipping (`min(linear, 1.0f / peak)`), scaling `8/16/24/32-bit` integer and `32-bit float` PCM buffers via `PcmGainScaler`.
2. **Audio Routing**:
   - Supports seamless switching between `local` and `desktop` output modes.
   - When Desktop Output is active in remote-only mode (`isRemoteOnlyActive = true`), local ExoPlayer audio output is muted or paused while maintaining UI state synchronization.
3. **Audio Focus & Headset Lifecycle**:
   - Manages audio focus requests with ducking / pausing on incoming notifications or phone calls.
   - Pauses playback gracefully on headset disconnect / Bluetooth unplug (`ACTION_AUDIO_BECOMING_NOISY`).
4. **Gapless Transitions**:
   - Pre-buffers next track items in the ExoPlayer playlist to ensure zero latency between tracks.

### 2.2 Sleep Timer (`SleepTimerManager.kt`)
- Supports 3 modes:
  1. **Time-Based**: Countdown by minutes (with slider `0` acting as "End of song" / 1-track stop, and custom input supporting durations beyond the 60-minute slider max).
  2. **Track-Based**: Countdown by remaining track completions (`1` = "Finish this track", `2+` = this + upcoming tracks, with clickable custom track count input supporting values beyond the 20-track slider max) using normalized keys plus Repeat-One wraparound detection.
  3. **End-of-Queue**: Stops playback once the active custom queue (`userQueue`) runs out; dynamically tracks `userQueue` additions/removals and automatically converts to single-track finish (`SleepTimerMode.TRACKS`, `remainingTracks = 1`, `switchedFromEndOfQueueByRepeatOne = true`) if `RepeatMode.ONE` is active or toggled on. Remaining duration is computed via shared `calculateCustomQueueRemainingSeconds`, `calculateTracksSleepTimerRemainingSeconds`, `calculateTimeBasedSleepTimerSeconds`, `formatSleepTimerEstimate`, `formatSleepTimerMinutes`, and `formatSleepTimerTracks` helpers.
- Options:
  - `finishLastSong`: Persisted via `PrismPreferencesRepository` (`sleepTimerFinishLastSong`); waits for the currently playing track to finish before executing the pause, and is factored into both modal ("Will finish last song") and Now Playing stop-time estimates (visually grayed out/overridden while still toggleable when `playToEndOfQueue` is active).
- Coordinates pause events locally and dispatches remote pause commands to the paired desktop over WebSocket with a 3-second multi-room sync latch (`sleepTimerJustPaused`) to prevent rapid pause/play oscillation, backed by a background-safe pre-end cutoff timer when the UI ticker is paused on `ON_STOP`.
- UI: Plain text countdown displayed in the bottom bar middle space (`NowPlayingScreen.kt`); `SleepTimerModal.kt` defaults to a compact scrollable height showing the seekbar card cleanly without bisecting options below, collapses/dims the seekbar card with tap-to-reopen when `playToEndOfQueue` is active, and dims the slider when a custom value exceeds the seekbar max while displaying the full custom value.

### 2.3 ColorOS Live Lyrics Integration (`ColorOSLyricInfoFormatter.kt`, `LocalPlaybackEngine.kt`, `PrismPlaybackService.kt`)
- **Direct `MediaMetadata["lyricInfo"]` Publication**:
  - `LocalPlaybackEngine` observes track transitions (`currentTrack` and remote notification metadata sync) with a monotonically increasing `lyricSessionGeneration` and `trackKey` guard to prevent stale async lyric results from overwriting newer tracks.
  - `ColorOSLyricInfoFormatter` formats timed lyrics (line-timed `lyric`, word-timed `rawLyric`, `translationLyric`, and optional compacted `ttml`) into the ColorOS SystemUI / ColorOS-Live-Lyrics-Bridge JSON contract, omitting plain unsynced text and enforcing Binder Parcel size limits.
  - `LocalPlaybackEngine` attaches `"lyricInfo"` to `MediaMetadata.extras`, which Media3's `LegacyConversions.convertToMediaMetadataCompat` forwards to the platform `MediaMetadata` on the single player-owned `MediaSession`.
- **Translation Toggle & Manifest Opt-in**:
  - `PrismPlaybackService` exposes `io.github.andrealtb.lockscreenlyrics.action.TOGGLE_TRANSLATION` in the session's `customLayout` whenever the active track has `translationLyric` (`MediaSessionBridge.hasTranslationLyrics`).
  - `AndroidManifest.xml` declares `io.github.andrealtb.lockscreenlyrics.OPLUS_MEDIA_HISTORY = true`.

---

## 3. P2P Companion Sync Protocol (`core/sync/`)

### 3.1 Connection & Discovery
- **Discovery**: LAN discovery uses mDNS (`_prism._tcp.`) via Android's `NsdManager` in event-driven 10-second bursts (`ON_START`, Wi-Fi `ConnectivityManager.onAvailable`, or manual pairing), stopping automatically once connected or backgrounded (`ON_STOP`).
- **Lifecycle-Aware Reconnection**: `SyncViewModel` pauses auto-reconnect loops and 250ms position interpolation when backgrounded (`ON_STOP`), resets exponential backoff (`3.5s` → `30s` max) on `ON_START` and Wi-Fi `onAvailable`, and gates `LocalPlaybackEngine`'s 250ms UI position ticker (`positionMsFlow`) on foreground visibility.
- **Alternative USB Mode**: Supports `1-Click Reverse Proxy` via ADB forwarding `127.0.0.1:9876`.
- **Authentication**: WebSocket client sends `handshake_req` containing the persistent pairing token (`clientToken`).

### 3.2 Frame Schema (`SyncProtocol.kt`)
The client exchange frames serialized via `kotlinx.serialization.json`:
- `handshake_req` / `handshake_resp`: Mutual client authentication.
- `state_sync`: Real-time playback synchronization (track title, artist, position, isPlaying, duration).
- `queue_sync`: Queue contents and current index.
- `command`: Remote control actions (`play`, `pause`, `skip_next`, `skip_previous`, `seek`, `play_track`, `play_next`, `add_to_queue`).
- `output_routing`: Dynamic toggling of local vs desktop speakers.
- `stats_sync`: Bi-directional listening history sync across devices.

---

## 4. Storage & Persistence (`data/` & `core/data/`)

1. **Jetpack DataStore & Persisted Queue (`PrismPreferencesRepository.kt`)**:
   - Stores user preferences:
     - `pairedDevices`: Array of paired hosts, ports, tokens, and device names.
     - `preventDoubleCounting`: Prevents duplicate play count entries when both devices are linked.
     - `isStatsCollectionEnabled`: Enables/disables listening analytics logging.
     - `lyricsRomanizationMode`, `lyricsTranslationMode`, `lyricsFontScale`: Fullscreen & preview lyrics display preferences.
     - `allSongsQuickAction`: Trailing row action in All Songs (`FAVORITE`, `ADD_TO_QUEUE`, `PLAY_NEXT`).
     - `sleepTimerFinishLastSong`: Persisted default for "Finish last song before stopping" in the sleep timer modal.
   - Persists the active playback queue asynchronously on `Dispatchers.IO` into `persisted_queue.json` via debounced atomic temp-file writes (migrating from legacy SharedPreferences on first read).
2. **Local SQLite (`ListeningStatsRepository.kt`)**:
   - Stores listening history in `listening_stats.db` (SQLite WAL mode with indexes on `played_at` and unique deduplication index `idx_listening_events_dedup`, using thread-safe `java.time` formatters, single-pass aggregation, and batched `INSERT OR IGNORE` sync inserts).
   - Records track title, artist, album, duration, timestamp, and device origin (`phone` or `desktop`).
   - Supports aggregation by total listening time or play counts with custom time filters (Today, 7 Days, 30 Days, All Time).
3. **Shared Networking & Lyrics Cache (`PrismHttpClient.kt`, `PrismLyricsEngine.kt`)**:
   - `PrismHttpClient` provides a single shared `OkHttpClient` (`ConnectionPool` + `Dispatcher`) across Coil, `ArtistImageRepository`, `LrclibClient`, `UpdateChecker`, and `LanWebSocketSyncTransport`.
   - `PrismLyricsEngine` shares a bounded 64-entry LRU cache across playback and UI consumers.
   - `SyncViewModel` indexes local tracks (`LocalTrackIndex`) for $O(1)$ P2P state/playlist matching, streams 512 KB file chunks via `FileInputStream`, and `LanWebSocketSyncTransport` dispatches frames sequentially with socket-identity guards.
4. **Playlists (`PlaylistRepository.kt`)**:
   - Stores custom playlists as JSON files in app-internal private storage, loading and writing atomically on `Dispatchers.IO` (supporting single-write batch `addTracksToPlaylist`).
5. **Library Cache, Metadata Extraction & Artist Splitting (`LibraryCacheDatabase.kt`, `MediaStoreAudioRepository.kt`, `AudioTagMetadataExtractor.kt`, `ArtistNameParser.kt`, `ArtistSplitRepository.kt`)**:
   - `MediaStoreAudioRepository` normalizes MediaStore timestamps to ms and takes the earliest positive timestamp across `DATE_ADDED`, `DATE_MODIFIED`, and `File.lastModified()` to avoid Syncthing/USB copy-time skew, with path-based tie-breaking in `LibraryViewModel` matching Desktop's initial scan order.
   - `AudioTagMetadataExtractor.extractLibraryMetadata()` extracts multi-value artist tags (`ARTIST`/`ARTISTS` Vorbis, `\u0000`-separated ID3v2.4 `TPE1`/`TXXX`, MP4 `©ART`), `albumArtist` (`ALBUMARTIST`/`TPE2`/`aART`), and embedded/sidecar lyrics in a single pass, cached in `prism_library_cache.db` (v2, SQLite WAL).
   - `ArtistNameParser` & `ArtistSplitRepository` resolve multi-artist credits (respecting multi-value tags, curated canonical comma-containing artists, `feat.`/`ft.`/`featuring` title credits, background iTunes/MusicBrainz single-artist verification persisted in `artist_split_overrides.json`, and manual user overrides via `TrackActionsBottomSheet`). `ClickableArtistLinks` renders individually clickable artist tokens across Library, Album/Artist detail, Now Playing, and Full-Screen Lyrics screens.
6. **UI Performance & Search Ranking (`LibraryViewModel.kt`, `LibrarySearchRanker.kt`, `NowPlayingScreen.kt`, `WavySeekBar.kt`, `InstrumentalDotsIndicator.kt`, `LrcParser.kt`, `StatsScreen.kt`)**:
   - `LibraryUiState` lazily memoizes `filteredTracks`, `pcIndexMap`, `filteredAlbums`, `filteredArtists`, `filteredPlaylists`, and active detail track lists per state instance, using `LibrarySearchRanker` when searching (strict priority: Title [exact > prefix > word-boundary > substring > fuzzy] > Artist > Album > Lyrics with LRC timestamp stripping).
   - `WavySeekBar` and `InstrumentalDotsIndicator` read animation states inside `Canvas` (gated on `isPlaying`) with reused `Path` instances for zero recompositions/frame.
   - `NowPlayingScreen`, `FloatingNowPlayingBar`, `ModernLyricsView`, and `FullScreenLyricsPage` isolate live `positionMsFlow` reads, parse/cache lyrics off-main-thread (`LrcParser` cached singleton ICU `Transliterator`), and `StatsScreen` virtualizes leaderboard rows with $O(1)$ pre-indexed track artwork lookups.

---

## 5. UI Guidelines & Component Conventions

1. **Icons**:
   - Always use standard **Material Design 3 icons** (`Icons.Outlined.*`, `Icons.Default.*`).
   - Outlined Timer: Use `Icons.Outlined.Timer` directly (`androidx.compose.material.icons.outlined.Timer`).
   - Custom Vector Drawables are reserved exclusively for brand-specific or non-standard icons (e.g. Lucide's tilted handheld karaoke mic `ic_karaoke_mic.xml`).
2. **Text Contrast & Layout Stability over Album Art**:
   - Now Playing screens and lyric preview cards sit on top of dynamic fluid artwork backdrops.
   - Text elements must specify high-contrast colors (e.g. `Color.White`, `Color.White.copy(alpha = 0.8f)`) to remain fully legible regardless of artwork palette extraction.
   - `NowPlayingScreen` single-line metadata fields (album, title, artist) use `StableSingleLineTextSlot` with fixed font-scaled heights and `PlatformTextStyle(includeFontPadding = false)` / `LineHeightStyle.Trim.Both` so CJK / non-Latin fallback fonts never shift downstream elements vertically.
3. **Regression Testing**:
   - All code changes must pass the regression suite (`PrismRegressionTestSuite` covering domain, playback, ReplayGain, queue/shuffle, metadata extraction, lyrics, stats, and sync) via `.\Run-Regression-Tests.bat` / `.\gradlew.bat testDebugUnitTest`.
