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
|     ├── [LibraryScreen.kt] 4-Icon Swipeable Library Tabs, Inline Add Songs & [LibraryDisplayStyleSheet.kt] |
|     │     └── [FastScrollbar.kt] Dynamic-Themed Fast Scroller (10s-Rounded Duration Pill) |
|     ├── [NowPlayingScreen.kt] Fullscreen Player ([PondReflectionBackdrop.kt], [PrismSeekBars.kt], Immersive Lyrics) |
|     │     ├── [SleepTimerModal.kt] M3 Expandable Sheet Timer (PrismIcons.Outlined.Timer) |
|     │     ├── [DeviceSwitcherSheet.kt] Local vs Desktop Output Routing & Disconnect |
|     │     └── [QueueBottomSheet.kt] Queue Inspector, Drag Handles & Reorder Menu   |
|     ├── [FullScreenLyricsPage.kt] Syllable/Line Synced Lyrics + Immersive Toggle |
|     │     ├── [WordSyncedLyricsHelper.kt] Shared Word/Syllable Romanized Sync     |
|     │     └── [InstrumentalDotsIndicator.kt] Material 3 Instrumental 3-Dot Animation |
|     ├── [StatsScreen.kt] Mobile-First stats.fm Analytics & [ListeningClockCanvas.kt] (24h Clocks) |
|     ├── [SettingsScreen.kt] + [SettingsSubPages.kt] 2-Tier Hub, Grit Custom Seed, Seekbar Previews |
|     └── [PrismScreenPreviews.kt] Standalone @Preview Fixtures (Compose Preview)   |
|  Icons: [ui/icons/PrismIcons.kt] (Local 24x24 ImageVectors, zero icon artifact)   |
|                                                                                   |
|  Theming: [Theme.kt], [Type.kt] (Rubik + Plus Jakarta Sans), [PrismThemeConfig.kt] & [PaletteHelper.kt] |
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
|  [LanWebSocketSyncTransport.kt] + [NsdDiscoveryManager.kt] + [UdpLanDiscovery.kt]     |
|     ├── Dual Discovery: mDNS (_prism._tcp. + MulticastLock) & UDP Probe (45872)  |
|     ├── Bi-directional SyncFrame Protocol (command, state_sync, stats_sync, ...)  |
|     └── Stats-Only Sync Isolation & Stable deviceId Auto-Healing Reconnect        |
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
- UI: Plain text countdown displayed in the bottom bar middle space (`NowPlayingScreen.kt`); `SleepTimerModal.kt` uses a two-stage expandable modal sheet that opens compactly to the header/active banner/slider card without bisecting options below and drags upward as a whole sheet to reveal options (avoiding interior scrolling on standard portrait screens). It collapses/dims the seekbar card with tap-to-reopen when `playToEndOfQueue` is active and dims the slider when a custom value exceeds the seekbar max while displaying the full custom value without redundant "exceeds ... slider" text.

### 2.3 ColorOS Live Lyrics Integration (`ColorOSLyricInfoFormatter.kt`, `LocalPlaybackEngine.kt`, `PrismPlaybackService.kt`)
- **Direct `MediaMetadata["lyricInfo"]` Publication**:
  - `LocalPlaybackEngine` observes track transitions (`currentTrack` and remote notification metadata sync) with a monotonically increasing `lyricSessionGeneration` and `trackKey` guard to prevent stale async lyric results from overwriting newer tracks.
  - `ColorOSLyricInfoFormatter` formats timed lyrics (line-timed `lyric`, word-timed `rawLyric`, `translationLyric`, and optional compacted `ttml`) into the ColorOS SystemUI / ColorOS-Live-Lyrics-Bridge JSON contract, omitting plain unsynced text and enforcing Binder Parcel size limits.
  - `LocalPlaybackEngine` attaches `"lyricInfo"` to `MediaMetadata.extras`, which Media3's `LegacyConversions.convertToMediaMetadataCompat` forwards to the platform `MediaMetadata` on the single player-owned `MediaSession`.
- **Translation Toggle & Manifest Opt-in**:
  - `PrismPlaybackService` exposes `io.github.andrealtb.lockscreenlyrics.action.TOGGLE_TRANSLATION` in the session's `customLayout` whenever the active track has `translationLyric` (`MediaSessionBridge.hasTranslationLyrics`).
  - `AndroidManifest.xml` declares `io.github.andrealtb.lockscreenlyrics.OPLUS_MEDIA_HISTORY = true`.

### 2.4 ColorOS 17 Now Playing Visual Upgrades (`PondReflectionBackground.kt`, `CometSeekBar.kt`)
- **Pond Reflection Background (`PondReflectionBackground.kt`)**:
  - Powered by `PondReflectionConfig` and an AGSL 1:1 `TileMode.MIRROR` 13-tap progressive blur shader (`POND_REFLECTION_AGSL`) that samples album artwork dynamically along top and bottom reflection mirrors.
  - Derives Tone-10 deep pond scrim color via `toPondScrimTint()` from M3 primary expressive dynamic accents.
  - Smoothly darkens blur radius and scrim alpha during live lyrics visibility (`lyricsVisible` state transitioning `lyricsMix`).
  - Includes a robust Compose fallback (`PondReflectionFallback`) for API < 33.
- **Comet Seekbar (`CometSeekBar.kt`)**:
  - Powered by `CometSeekBarConfig` and an AGSL V-cone water-wake shader (`VCONE_WAKE_AGSL`) computed in bar-height units for cross-device parity.
  - Features fluid drag pill vertical expansion (`4.5.dp -> 6.5.dp`) with smooth animations and zero forward bleed (`dx <= 0.0` clipping).
  - Includes high-contrast active white tips and luminous halos/sheens, with standard Compose canvas fallback for API < 33.
- **Over-Art Floating Lyrics (`AlbumArtLyricsOverlay.kt`)**:
  - Renders synchronized lyrics strictly inside the 1:1 album art bounds with subtle drop shadow (`Shadow`) and soft `BlendMode.DstIn` top/bottom edge fade while keeping all Now Playing controls visible and untouched.
  - Centers the active line at the exact vertical midpoint using `contentPadding(vertical = viewportHeight / 2)` + `scrollOffset = itemHeight / 2`, `O(log N)` binary search (`findActiveLyricIndex`), shared off-main `LrcParser` caching, and a `2.5 s` manual-scroll pause before resuming auto-centering.

---

## 3. P2P Companion Sync Protocol (`core/sync/`)

### 3.1 Connection, Discovery & Reconnect Reliability
- **Stable Device Identity (`deviceId`)**: `PrismPreferencesRepository.getOrCreateLocalDeviceId()` persists a stable Android UUID across restarts and sends it in `handshake_req` and UDP discovery probes. `PairedDevice` records are keyed and deduplicated by `deviceId` (upgrading legacy `host:port` entries) alongside `token`, treating `host:port` purely as an optimistic fast-path.
- **Dual-Stack LAN Discovery (`NsdDiscoveryManager.kt`, `UdpLanDiscovery.kt`, `DeviceEndpointResolver.kt`)**:
  - **Primary (mDNS / DNS-SD)**: `NsdManager` (`_prism._tcp.`) acquires `WifiManager.MulticastLock` (`setReferenceCounted(false)`) strictly during active discovery windows with a 30s safety timeout, parsing `deviceId`, `deviceName`, and `port`/`wsPort` TXT records and updating nodes across DHCP changes (`ServiceInfoCallback` on API 34+, `resolveService` on earlier APIs).
  - **UDP LAN Fallback (Port `45872`)**: `UdpLanDiscovery` sends `prism-discover-v1` JSON probes to interface-directed broadcasts and `255.255.255.255:45872` in parallel with cached-IP probing so DHCP IP changes resolve rapidly even when routers/firewalls drop mDNS multicast.
  - **Last-Resort Subnet Sweep**: Bounded concurrent TCP port probe when both multicast and UDP broadcast are blocked.
- **Lifecycle & Stale-Socket Recovery (`LanWebSocketSyncTransport.kt`, `PrismHttpClient.kt`, `SyncViewModel.kt`)**:
  - `PrismHttpClient.webSocketClient` uses a 4-second ping interval aligned with the desktop server's 3s ping / 7s dead-peer timeout.
  - `LanWebSocketSyncTransport` uses atomic connection-generation guards, delays `TransportConnectionState.Connected` until `handshake_resp(isApproved = true)` arrives (with a 6s handshake timeout), persists rotated tokens on re-pair, and halts auto-retry loops on auth rejection or `host_unpaired` while keeping `server_shutdown` disconnects auto-recoverable.
  - `SyncViewModel` verifies live socket responsiveness (`verifyLiveness`) on foreground resume (`ON_START`) and `ConnectivityManager.NetworkCallback` Wi-Fi/Ethernet transitions (`onAvailable`, `onLinkPropertiesChanged`, `onLost`), immediately tearing down half-open sockets and re-resolving by `deviceId`.
- **Alternative USB Mode**: Supports `1-Click Reverse Proxy` via ADB forwarding `127.0.0.1:9876`.

### 3.2 Frame Schema & Stats-Only Sync (`SyncFrame.kt`)
The client exchange frames serialized via `kotlinx.serialization.json`:
- `handshake_req` / `handshake_resp`: Mutual client authentication with optional `deviceId` and `statsOnly` fields.
- `sync_mode_update` / `sync_mode_query`: Reconciles `effectiveStatsOnly = localStatsOnly || peerStatsOnly`. When enabled on either side (`statsOnlySync`), Android snapshots the active output routing, isolates playback (hiding paired/discovered desktop devices from Now Playing, `FloatingNowPlayingBar`, `MediaSessionBridge`, and `DeviceSwitcherSheet`, ignoring/suppressing `state_sync`, `queue_sync`, `command`, `swap_device`, and `routing_sync`, and suppressing disconnect `handoffFromRemote()` in `MainActivity` so phantom local playback never triggers) while keeping WebSocket transport and `stats_sync` active. Disabling `statsOnlySync` (locally or via peer `sync_mode_update`) dispatches `sync_mode_query`, restores the snapshotted routing via `exitStatsOnlyIsolation()` once both sides report `statsOnly == false`, re-requests the desktop manifest, and resumes playback sharing without restarting the app (or triggers reconnect if disconnected). `LocalPlaybackEngine` also preserves existing positive `durationMs` values when ExoPlayer temporarily reports `C.TIME_UNSET`/`0L` during transitions.
- `state_sync`: Real-time playback synchronization (track title, artist, position, isPlaying, duration).
- `queue_sync`: Queue contents and current index.
- `command`: Remote control actions (`play`, `pause`, `skip_next`, `skip_previous`, `seek`, `play_track`, `play_next`, `add_to_queue`).
- `output_routing` (`routing_sync`): Dynamic toggling of local vs desktop speakers.
- `stats_sync`: Bi-directional listening history sync across devices.

---

## 4. Storage & Persistence (`data/` & `core/data/`)

1. **Jetpack DataStore & Persisted Queue (`PrismPreferencesRepository.kt`)**:
   - Stores user preferences:
     - `pairedDevices`: Array of paired peers keyed by stable `deviceId`, plus `name`, last-known `host`/`port`, `token`, and `isFamilyMember`, alongside persistent `localDeviceId` UUID.
     - `statsOnlySync`: Enables Stats-Only Sync mode (reconciled with connected peer via `handshake` / `sync_mode_update` / `sync_mode_query`).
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
   - **Invariant Lyrics Layout & Compositor Scaling (`FullScreenLyricsPage.kt`, `ModernLyricsView.kt`, `WordSyncedLyricsHelper.kt`)**: Lyric rows always measure and lay out main lines, romanization sublines, and translation sublines at their active font size, line height, and constant weight (`FontWeight.Bold` for main lines, `FontWeight.Normal` for sublines; `WordSyncedLyricsHelper` defaults `fontWeightCurrent = fontWeightNormal` and highlights active syllables via color/alpha contrast only). Word-synced lines always render through `WordSyncedLyricsHelper` for both active and inactive states. Active/inactive size transitions animate strictly on the GPU compositor via `Modifier.graphicsLayer { scaleX = ...; scaleY = ...; transformOrigin = TransformOrigin(0f, 0.5f) }` so line wrapping and `LazyColumn` vertical layout never jump.
3. **Material 3 Expressive Redesign & Typography (`Type.kt`, `Theme.kt`, `PrismThemeConfig.kt`, `PrismSeekBars.kt`, `PondReflectionBackdrop.kt`)**:
   - Bundled `Rubik` (display/headlines) + `Plus Jakarta Sans` (titles/body/labels) variable fonts with tabular numerals (`tnum`) and clean system CJK fallback.
   - `PaletteHelper.buildSeedColorScheme` generates deeply tinted M3 Expressive surface hierarchies for both `ColorSource.CURRENT_SONG` (dynamic album art) and `ColorSource.CUSTOM` (Grit-style custom seed color chooser), plus `ThemeMode` (`SYSTEM`/`DARK`/`LIGHT`) and `oledBlack` pure-black base mode.
   - `PrismSeekBars.kt` provides battery-gated (`isPlaying && isAppForeground`) `Wavy`, `Comet` (OnePlus luminous star-trail), `Expressive`, and `Standard` progress/seekbars selectable independently for `NowPlayingScreen` and `FloatingNowPlayingBar`.
   - `PondReflectionBackdrop.kt` renders seamless full-bleed vertically mirrored (`scaleY = -1f`) blurred artwork reflections above and below the active cover art, with smooth scrim dimming for `LyricsPresentationMode.IMMERSIVE_OVER_ART`.
   - `SettingsScreen.kt` + `SettingsSubPages.kt` provide a 2-tier M3 Expressive hub with an attached Companion Sync status row, `(i)` info popovers, live seekbar previews, configurable bottom-nav double-tap shortcuts, and an interactive `TrackActionsBottomSheet` layout editor.
   - `StatsScreen.kt` + `ListeningClockCanvas.kt` deliver a mobile-first `stats.fm`-inspired experience with dual 24-hour radial Listening Clocks, period stepping (`Day`/`Week`/`Month`/`Year`/`Lifetime`), daily activity charts, and per-entity stats drill-downs.
4. **Regression Testing**:
   - All code changes must pass the regression suite (`PrismRegressionTestSuite` covering domain, playback, ReplayGain, queue/shuffle, metadata extraction, lyrics, stats, and sync) plus `PrismThemeEngineTest` and `StatsAnalyticsEngineTest` via `.\Run-Regression-Tests.bat` / `.\gradlew.bat testDebugUnitTest`.
