# Android Battery, Memory, and Performance Optimization Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminate background battery drain, stop 250ms whole-screen Compose recompositions, offload library sorting/filtering from the UI thread, and add SQLite WAL caching for instant cold-start library hydration.

**Architecture:** Wire `MainActivity` lifecycle (`ON_START` / `ON_STOP`) into `SyncViewModel` and `LocalPlaybackEngine` to pause mDNS discovery, exponential-backoff reconnects, and 250ms position tickers when backgrounded. Decouple high-frequency `positionMs` updates from `NowPlayingScreen`/`ModernLyricsView`/`FullScreenLyricsPage` recomposition roots, move `LibraryUiState.filteredTracks` sorting onto `Dispatchers.Default`, and add a `SQLiteOpenHelper` (WAL mode) cache for instant library & playback state hydration.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, AndroidX Media3, Coroutines/StateFlow, Android `SQLiteOpenHelper` (WAL), JUnit4 + `kotlinx-coroutines-test`.

## Global Constraints

- **Sub-repo rules (`prism-android/AGENTS.md`):**
  - Update `prism-android/docs/ARCHITECTURE.md` before concluding if core pipelines/components change.
  - Never trigger automated `sendPlayTrackCommand` or `sendRemoteCommand(PAUSE)` inside background connection listeners or launched effects on start.
  - Preserve `preventDoubleCounting` and `isRemoteOnlyActive` invariants in `PlaybackEngine`.
  - Keep `color = Color.White` contrast on `NowPlayingScreen` / lyrics headers over dynamic artwork.
  - Run `Run-Regression-Tests.bat` (all regression tests must pass), build debug APK (`assembleDebug`), install to connected device `41ab1f9a` if attached, and commit/push to `origin/master`.

## Review Focus

- **Sleep timer & ColorOS Live Lyrics while screen is off:** Pausing the UI `positionMs` ticker in `LocalPlaybackEngine` when backgrounded must not break sleep timer completion. Note that ColorOS Live Lyrics is defaulted to disabled (`cef0d4e`), so any background lyric-sync work should also be gated on that preference being enabled.
- **Manual mDNS pairing while connected:** If the user explicitly opens the pairing/device sheet, mDNS discovery should still be able to scan on demand even if previously paused.
- **MediaStore sync after SQLite cache hydration:** Background `MediaStore` refresh must still detect newly added/deleted songs and update `LibraryViewModel` without UI flicker.
- **WavySeekBar paused state:** When `isPlaying == false`, `WavySeekBar` must still render the static/scrubbed progress bar smoothly during user drag without running 60–120 FPS infinite wave animations.
- **Database schema upgrades:** `LibraryCacheDatabase` must use `DROP TABLE IF EXISTS` / `onUpgrade` safely so app updates never crash on old cache schemas.

---

### Task 1: Lifecycle-Aware Background Throttling & Exponential Backoff

**Files:**
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/ui/screens/sync/SyncViewModel.kt:139,193-275,1280-1291`
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/core/playback/LocalPlaybackEngine.kt:389-413`
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/MainActivity.kt`
- Test: `prism-android/app/src/test/java/com/secondjb/prism/SyncBackoffAndLifecycleTest.kt`

**Interfaces:**
- Produces:
  - `computeReconnectDelayMs(attempt: Int): Long` (exponential backoff: `3_500L`, `7_000L`, `15_000L`, `30_000L`, capped at `60_000L`)
  - `SyncViewModel.setAppForeground(isForeground: Boolean)`
  - `LocalPlaybackEngine.setAppForeground(isForeground: Boolean)`

- [ ] **Step 1: Write failing unit tests in `SyncBackoffAndLifecycleTest.kt`**

Test `computeReconnectDelayMs(0..5)` returns `3500, 7000, 14000, 28000, 56000, 60000` (capped at 60s).

- [ ] **Step 2: Run Gradle test to verify RED**

Run: `.\prism-android\gradlew.bat -p prism-android testDebugUnitTest --tests "com.secondjb.prism.SyncBackoffAndLifecycleTest"`
Expected: FAIL (unresolved reference).

- [ ] **Step 3: Implement lifecycle throttling & backoff in `SyncViewModel.kt`, `LocalPlaybackEngine.kt`, and `MainActivity.kt`**

- In `SyncViewModel.kt`:
  - **Event-driven burst mDNS (`NsdDiscoveryManager`):** Stop `discoveryManager?.stopDiscovery()` when `TransportConnectionState.Connected` is reached or when `!isAppForeground`. Only run a 10-second burst mDNS scan on `ON_START`, Wi-Fi `ConnectivityManager.onAvailable`, or when the Pairing/Device Switcher sheet is opened.
  - **Event-driven + foreground-only backoff reconnect:** Reset backoff to `0` and trigger an immediate reconnect attempt on `ON_START` and `ConnectivityManager.onAvailable` (so returning home to Wi-Fi connects in ~1s). While in the foreground and disconnected, use `computeReconnectDelayMs(attempt)` (`3.5s -> 7s -> 14s -> 28s -> 30s` max). When `!isAppForeground` and disconnected, pause the reconnect loop completely (0% background battery drain).
  - Pause `positionTickerJob` when `!isAppForeground`.
- In `LocalPlaybackEngine.kt`:
  - Add `setAppForeground(isForeground: Boolean)` to pause the 250ms `positionTickerJob` when backgrounded (while still updating `positionMs` once on pause/seek/foreground resume).
- In `MainActivity.kt`:
  - Attach a `DisposableEffect(lifecycleOwner)` observer calling `syncViewModel.setAppForeground(true/false)` and `playbackEngine.setAppForeground(true/false)` on `ON_START` / `ON_STOP`.

- [ ] **Step 4: Run tests to verify PASS**

Run: `.\prism-android\gradlew.bat -p prism-android testDebugUnitTest --tests "com.secondjb.prism.SyncBackoffAndLifecycleTest"`
Expected: PASS.

---

### Task 2: Gate `WavySeekBar` Infinite Animations on `isPlaying`

**Files:**
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/ui/components/WavySeekBar.kt:236-275`

- [ ] **Step 1: Gate `rememberInfiniteTransition` in `WavySeekBar.kt`**

Only instantiate/run `rememberInfiniteTransition` when `isPlaying || dragging`; when paused and not dragging, hold `phase1 = 0f, phase2 = 0f, phase3 = 0f` so Compose stops scheduling 60–120 FPS animation frames while paused.

- [ ] **Step 2: Verify compilation**

Run: `.\prism-android\gradlew.bat -p prism-android compileDebugKotlin`
Expected: PASS.

---

### Task 3: Decouple 250ms `positionMs` Updates from Whole-Screen Recomposition

**Files:**
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/MainActivity.kt`
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/ui/screens/player/NowPlayingScreen.kt`
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/ui/components/lyrics/ModernLyricsView.kt`
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/ui/screens/player/FullScreenLyricsPage.kt`

- [ ] **Step 1: Isolate `positionMs` reads in `MainActivity.kt` and `NowPlayingScreen.kt`**

- Keep `FluidArtworkBackground`, `NowPlayingScreen` header, and `PrismAppRoot` scaffold free of `positionMs` dependencies by passing `positionMsProvider: () -> Long` (backed by `rememberUpdatedState` or a separate `positionMsFlow: StateFlow<Long>`) down to `WavySeekBar`, time labels, `ModernLyricsView`, and `FullScreenLyricsPage` rather than triggering full-screen recomposition on every `PlaybackState.positionMs` tick.

- [ ] **Step 2: Verify compilation & previews**

Run: `.\prism-android\gradlew.bat -p prism-android compileDebugKotlin`
Expected: PASS.

---

### Task 4: Memoize `LibraryViewModel` Filtering & Sorting on `Dispatchers.Default`

**Files:**
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/ui/screens/library/LibraryViewModel.kt:70-200`
- Test: `prism-android/app/src/test/java/com/secondjb/prism/LibraryViewModelSortTest.kt`

- [ ] **Step 1: Write failing unit test `LibraryViewModelSortTest.kt`**

Test that `LibraryUiState.filteredTracks` returns pre-computed sorted/filtered results and `pcIndexMap` is memoized rather than recomputed per getter access.

- [ ] **Step 2: Run test to verify RED**

Run: `.\prism-android\gradlew.bat -p prism-android testDebugUnitTest --tests "com.secondjb.prism.LibraryViewModelSortTest"`
Expected: FAIL.

- [ ] **Step 3: Move `filteredTracks` and `pcIndexMap` computation to `Dispatchers.Default` in `LibraryViewModel.kt`**

Store `filteredTracks: List<Track> = emptyList()` as a regular field on `LibraryUiState`, precompute `pcIndexMap` when `pcTrackOrderList` changes, and recompute `filteredTracks` asynchronously on `Dispatchers.Default` (cancelling superseded jobs) whenever `tracks`, `searchQuery`, `songSortOption`, or `pcTrackOrderList` changes.

- [ ] **Step 4: Run test to verify PASS**

Run: `.\prism-android\gradlew.bat -p prism-android testDebugUnitTest --tests "com.secondjb.prism.LibraryViewModelSortTest"`
Expected: PASS.

---

### Task 5: SQLite WAL Library & Playback State Cache

**Files:**
- Create: `prism-android/app/src/main/java/com/secondjb/prism/core/data/LibraryCacheDatabase.kt`
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/core/data/MediaStoreAudioRepository.kt`
- Modify: `prism-android/app/src/main/java/com/secondjb/prism/ui/screens/sync/SyncViewModel.kt:238-253`
- Test: `prism-android/app/src/test/java/com/secondjb/prism/LibraryCacheDatabaseTest.kt`

- [ ] **Step 1: Write failing unit test `LibraryCacheDatabaseTest.kt`**

Test `Track` serialization/deserialization roundtrip and cache diff helper (`hasLibraryChanged(cached, scanned)`).

- [ ] **Step 2: Implement `LibraryCacheDatabase.kt` (`SQLiteOpenHelper` + `enableWriteAheadLogging()`) & integrate into `MediaStoreAudioRepository.kt`**

- Store `cached_tracks` table for instant cold-start hydration on `loadAllTracks()`, then refresh from `MediaStore` in the background and update cache if changed.
- Remove duplicate `cachedLocalTracks` retention in `SyncViewModel.kt` (query `localTracksProvider` on demand when pairing manifest is requested).

- [ ] **Step 3: Run unit tests**

Run: `.\prism-android\gradlew.bat -p prism-android testDebugUnitTest`
Expected: PASS.

---

### Task 6: Documentation, Regression Suite, APK Build, Install & Push

**Files:**
- Modify: `prism-android/docs/ARCHITECTURE.md`

- [ ] **Step 1: Update `prism-android/docs/ARCHITECTURE.md`**

Document lifecycle-aware mDNS/ticker throttling, `positionMs` recomposition isolation, background `Dispatchers.Default` library sorting, and `LibraryCacheDatabase` (SQLite WAL).

- [ ] **Step 2: Run full regression suite & build debug APK**

Run:
- `.\prism-android\gradlew.bat -p prism-android testDebugUnitTest --tests "com.secondjb.prism.PrismRegressionTestSuite" --console=plain`
- `.\prism-android\gradlew.bat -p prism-android assembleDebug`
Expected: All regression tests PASS and APK builds cleanly.

- [ ] **Step 3: Install to connected device (`41ab1f9a`) if attached & commit/push**

Run:
```powershell
adb -s 41ab1f9a install -r prism-android/app/build/outputs/apk/debug/app-debug.apk
git -C prism-android add -A
git -C prism-android commit -m "perf(android): throttle background polling, isolate recompositions, memoize sorting, and add SQLite library cache"
git -C prism-android push origin master
```
