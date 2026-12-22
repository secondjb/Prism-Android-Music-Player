package com.secondjb.prism.core.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.lyrics.ColorOSLyricInfoFormatter
import com.secondjb.prism.core.lyrics.PrismLyricsEngine
import com.secondjb.prism.core.service.MediaSessionBridge
import com.secondjb.prism.core.service.PrismPlaybackService
import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.domain.playback.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Local implementation of PlaybackController backed by AndroidX Media3 MediaController.
 * Supports distinct Priority User Queue ("Next Up") and Context Queue ("Next from Playlist / Album"),
 * reliable shuffling, queue persistence across restarts, and listening analytics.
 */
class LocalPlaybackEngine(
    private val context: Context,
    private val statsRepository: com.secondjb.prism.core.stats.ListeningStatsRepository? = null,
    private val preferencesRepository: PrismPreferencesRepository? = null,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
) : PlaybackController {

    private val _playbackState = MutableStateFlow(PlaybackState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    // Two-tier queue & shuffle state machine matching Prism Windows desktop logic
    private val queueManager = PlaybackQueueManager()
    val customQueueIds: MutableSet<String>
        get() = queueManager.customQueueIds

    private var positionTickerJob: Job? = null
    private var persistQueueJob: Job? = null
    private val statsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val replayGainScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _positionMsFlow = MutableStateFlow(0L)
    val positionMsFlow: StateFlow<Long> = _positionMsFlow.asStateFlow()
    @Volatile
    private var isAppForeground: Boolean = true

    fun setAppForeground(isForeground: Boolean) {
        if (isAppForeground == isForeground) return
        isAppForeground = isForeground
        if (isForeground) {
            mediaController?.let { controller ->
                val pos = controller.currentPosition.coerceAtLeast(0L)
                val dur = controller.duration
                _positionMsFlow.value = pos
                if (dur > 0L && _playbackState.value.durationMs != dur) {
                    _playbackState.update { it.copy(durationMs = dur) }
                }
                if (controller.isPlaying) {
                    flushActiveListeningTime()
                    if (lastPlayTickRealtime == 0L) {
                        lastPlayTickRealtime = SystemClock.elapsedRealtime()
                    }
                }
            }
            startPositionTicker()
        } else {
            if (mediaController?.isPlaying == true || lastPlayTickRealtime > 0L) {
                flushActiveListeningTime()
            }
            positionTickerJob?.cancel()
        }
    }

    var isRemoteOnlyActive: Boolean = false
    var preventDoubleCounting: Boolean = true
    var isStatsCollectionEnabled: Boolean = true

    // Listening stats accumulation
    private var lastPlayTickRealtime = 0L
    private var activeListeningMs = 0L
    private var currentScrobbleTrack: Track? = null
    private var hasLoggedCurrentTrack = false

    // ColorOS Live Lyrics (MediaMetadata["lyricInfo"]) publication state
    private val lyricsEngine = PrismLyricsEngine(context)
    private var currentLyricsTrackKey: String? = null
    private var lyricSessionGeneration: Long = 0L
    private var publishedLyricGeneration: Long = 0L
    private var lyricsPublishJob: Job? = null

    init {
        ReplayGainRegistry.setMode(preferencesRepository?.preferences?.value?.replayGainMode)
        initializeController()
        hydratePersistedQueue()
        observeTrackChangesForLyrics()
        observeReplayGainPreferences()
    }

    private fun observeReplayGainPreferences() {
        val repo = preferencesRepository ?: return
        scope.launch {
            repo.preferences
                .map { it.replayGainMode }
                .distinctUntilChanged()
                .collect { mode ->
                    ReplayGainRegistry.setMode(mode)
                }
        }
    }

    private fun preloadReplayGain(primaryTrack: Track?) {
        val candidates = buildList {
            if (primaryTrack != null) add(primaryTrack)
            queueManager.peekNext()?.let(::add)
            queueManager.userQueue.take(3).forEach(::add)
            val ctxStart = (queueManager.currentQueueIndex + 1).coerceAtLeast(0)
            queueManager.contextQueue.drop(ctxStart).take(3).forEach(::add)
        }.distinctBy { it.id }

        if (candidates.isEmpty()) return
        candidates.forEach { ReplayGainRegistry.seedFromTrack(it) }
        val uncached = candidates.filter { ReplayGainRegistry.getCachedTags(it.id) == null }
        if (uncached.isNotEmpty()) {
            replayGainScope.launch {
                uncached.forEach { track ->
                    ReplayGainRegistry.resolveAndCache(context, track)
                }
            }
        }
    }

    private fun observeTrackChangesForLyrics() {
        scope.launch {
            playbackState
                .map { it.currentTrack }
                .distinctUntilChangedBy { track -> track?.let { ColorOSLyricInfoFormatter.buildTrackKey(it) } }
                .collect { track ->
                    scheduleColorOSLyricsPublication(track)
                }
        }
        preferencesRepository?.let { repo ->
            scope.launch {
                repo.preferences
                    .map { it.colorOsLiveLyricsEnabled }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        if (enabled) {
                            scheduleColorOSLyricsPublication(_playbackState.value.currentTrack, forceRefresh = true)
                        } else {
                            clearPublishedColorOSLyrics()
                        }
                    }
            }
        }
    }

    private fun clearPublishedColorOSLyrics() {
        lyricsPublishJob?.cancel()
        publishedLyricGeneration = 0L
        if (MediaSessionBridge.hasTranslationLyrics) {
            MediaSessionBridge.hasTranslationLyrics = false
            MediaSessionBridge.onStateChanged?.invoke()
        }
        val controller = mediaController ?: return
        val currentIdx = controller.currentMediaItemIndex
        val currentItem = controller.currentMediaItem ?: return
        if (currentIdx < 0 || currentIdx >= controller.mediaItemCount) return
        val existingMeta = currentItem.mediaMetadata
        if (existingMeta.extras?.containsKey("lyricInfo") == true) {
            val updatedExtras = Bundle(existingMeta.extras ?: Bundle.EMPTY).apply {
                remove("lyricInfo")
            }
            val updatedMeta = existingMeta.buildUpon()
                .setExtras(updatedExtras)
                .build()
            controller.replaceMediaItem(currentIdx, currentItem.buildUpon().setMediaMetadata(updatedMeta).build())
        }
    }

    private fun scheduleColorOSLyricsPublication(track: Track?, forceRefresh: Boolean = false) {
        if (preferencesRepository?.preferences?.value?.colorOsLiveLyricsEnabled != true) {
            clearPublishedColorOSLyrics()
            return
        }
        if (track == null) {
            lyricsPublishJob?.cancel()
            currentLyricsTrackKey = null
            if (MediaSessionBridge.hasTranslationLyrics) {
                MediaSessionBridge.hasTranslationLyrics = false
                MediaSessionBridge.onStateChanged?.invoke()
            }
            return
        }

        val trackKey = ColorOSLyricInfoFormatter.buildTrackKey(track)
        if (trackKey != currentLyricsTrackKey) {
            currentLyricsTrackKey = trackKey
            lyricSessionGeneration += 1L
            if (MediaSessionBridge.hasTranslationLyrics) {
                MediaSessionBridge.hasTranslationLyrics = false
                MediaSessionBridge.onStateChanged?.invoke()
            }
        } else if (!forceRefresh && publishedLyricGeneration == lyricSessionGeneration) {
            return
        }

        val capturedKey = trackKey
        val capturedGen = lyricSessionGeneration
        lyricsPublishJob?.cancel()
        lyricsPublishJob = scope.launch {
            val rawLyrics = lyricsEngine.resolveLyrics(track, allowOnlineFetch = true)
            val payload = withContext(Dispatchers.Default) {
                ColorOSLyricInfoFormatter.format(track, rawLyrics, capturedGen)
            }
            if (currentLyricsTrackKey != capturedKey || lyricSessionGeneration != capturedGen) {
                return@launch
            }

            val controller = mediaController ?: return@launch
            val currentIdx = controller.currentMediaItemIndex
            val currentItem = controller.currentMediaItem ?: return@launch
            if (currentIdx < 0 || currentIdx >= controller.mediaItemCount) return@launch
            if (currentItem.mediaId != track.id) return@launch

            if (payload == null) {
                if (MediaSessionBridge.hasTranslationLyrics) {
                    MediaSessionBridge.hasTranslationLyrics = false
                    MediaSessionBridge.onStateChanged?.invoke()
                }
                return@launch
            }

            val existingMeta = currentItem.mediaMetadata
            if (existingMeta.extras?.getString("lyricInfo") == payload.json) {
                publishedLyricGeneration = capturedGen
                if (MediaSessionBridge.hasTranslationLyrics != payload.hasTranslation) {
                    MediaSessionBridge.hasTranslationLyrics = payload.hasTranslation
                    MediaSessionBridge.onStateChanged?.invoke()
                }
                return@launch
            }

            val updatedExtras = Bundle(existingMeta.extras ?: Bundle.EMPTY).apply {
                putString("lyricInfo", payload.json)
            }
            val updatedMeta = existingMeta.buildUpon()
                .setExtras(updatedExtras)
                .build()
            val updatedItem = currentItem.buildUpon()
                .setMediaMetadata(updatedMeta)
                .build()

            controller.replaceMediaItem(currentIdx, updatedItem)
            publishedLyricGeneration = capturedGen

            if (MediaSessionBridge.hasTranslationLyrics != payload.hasTranslation) {
                MediaSessionBridge.hasTranslationLyrics = payload.hasTranslation
                MediaSessionBridge.onStateChanged?.invoke()
            }
        }
    }

    private fun parseRepeatMode(raw: String?): RepeatMode {
        return try {
            if (raw.isNullOrBlank()) RepeatMode.OFF else RepeatMode.valueOf(raw)
        } catch (_: Exception) {
            RepeatMode.OFF
        }
    }

    private fun hydratePersistedQueue() {
        val prefs = preferencesRepository?.preferences?.value
        val prefRepeat = parseRepeatMode(prefs?.repeatMode)
        val prefShuffle = prefs?.isShuffleEnabled ?: false
        val persisted = preferencesRepository?.loadPersistedQueueState()

        if (persisted == null) {
            queueManager.hydrate(
                persistedUserQueue = emptyList(),
                persistedContextQueue = emptyList(),
                persistedOriginalQueue = emptyList(),
                persistedIndex = -1,
                persistedCurrentTrackId = null,
                persistedActivePlaylistId = null,
                persistedIsShuffled = null,
                persistedRepeatMode = null,
                prefIsShuffled = prefShuffle,
                prefRepeatMode = prefRepeat
            )
            _playbackState.update {
                it.copy(
                    isShuffled = queueManager.isShuffled,
                    repeatMode = queueManager.repeatMode
                )
            }
            return
        }

        val hasData = queueManager.hydrate(
            persistedUserQueue = persisted.userQueue,
            persistedContextQueue = persisted.contextQueue,
            persistedOriginalQueue = persisted.originalQueue,
            persistedIndex = persisted.currentIndex,
            persistedCurrentTrackId = persisted.currentTrackId,
            persistedActivePlaylistId = persisted.activePlaylistId,
            persistedIsShuffled = persisted.isShuffled,
            persistedRepeatMode = parseRepeatMode(persisted.repeatMode),
            prefIsShuffled = prefShuffle,
            prefRepeatMode = prefRepeat
        )
        if (hasData) {
            _positionMsFlow.value = persisted.positionMs
            _playbackState.update {
                it.copy(
                    currentTrack = queueManager.currentTrack,
                    queue = queueManager.contextQueue.toList(),
                    userQueue = queueManager.userQueue.toList(),
                    queueIndex = queueManager.currentQueueIndex,
                    activePlaylistId = queueManager.activePlaylistId,
                    positionMs = persisted.positionMs,
                    durationMs = queueManager.currentTrack?.durationMs ?: it.durationMs,
                    isShuffled = queueManager.isShuffled,
                    repeatMode = queueManager.repeatMode,
                    isPlaying = false
                )
            }
            preloadReplayGain(queueManager.currentTrack)
        } else {
            _playbackState.update {
                it.copy(
                    isShuffled = queueManager.isShuffled,
                    repeatMode = queueManager.repeatMode
                )
            }
        }
    }

    private fun persistQueue(immediate: Boolean = false) {
        persistQueueJob?.cancel()
        if (immediate) {
            persistQueueNow()
            return
        }
        persistQueueJob = scope.launch {
            delay(400L)
            persistQueueNow()
        }
    }

    private fun persistQueueNow() {
        val curPos = try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                mediaController?.currentPosition ?: _playbackState.value.positionMs
            } else {
                _playbackState.value.positionMs
            }
        } catch (_: Exception) {
            _playbackState.value.positionMs
        }
        preferencesRepository?.saveQueueState(
            userQueue = queueManager.userQueue.toList(),
            contextQueue = queueManager.contextQueue.toList(),
            originalQueue = queueManager.originalQueue.toList(),
            currentIndex = queueManager.currentQueueIndex,
            currentTrackId = _playbackState.value.currentTrack?.id ?: queueManager.currentTrack?.id,
            activePlaylistId = queueManager.activePlaylistId,
            positionMs = curPos,
            isShuffled = queueManager.isShuffled,
            repeatMode = queueManager.repeatMode.name
        )
    }

    private fun initializeController() {
        com.secondjb.prism.core.service.MediaSessionBridge.onLocalSkipNext = {
            scope.launch(Dispatchers.Main) {
                skipNext()
            }
        }
        com.secondjb.prism.core.service.MediaSessionBridge.onLocalSkipPrevious = {
            scope.launch(Dispatchers.Main) {
                skipPrevious()
            }
        }

        val sessionToken = SessionToken(
            context,
            ComponentName(context, PrismPlaybackService::class.java)
        )
        val connectionHints = Bundle().apply { putBoolean("IS_IN_APP_CONTROLLER", true) }
        val future = MediaController.Builder(context, sessionToken)
            .setConnectionHints(connectionHints)
            .buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val controller = future.get()
                mediaController = controller
                setupPlayerListener(controller)

                // Keep ExoPlayer's internal repeatMode OFF; LocalPlaybackEngine drives repeat/queue
                controller.repeatMode = Player.REPEAT_MODE_OFF

                syncFromController(controller, isInitialSync = true)
                _playbackState.value.currentTrack?.let { active ->
                    scheduleColorOSLyricsPublication(active, forceRefresh = true)
                }
            } catch (e: Exception) {
                // Service may still be initializing
            }
        }, MoreExecutors.directExecutor())
    }

    private fun setupPlayerListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playbackState.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    lastPlayTickRealtime = SystemClock.elapsedRealtime()
                    startPositionTicker()
                } else {
                    flushActiveListeningTime(isPaused = true)
                    stopPositionTicker()
                    syncFromController(controller)
                }
            }

            override fun onPlaybackStateChanged(playbackStateInt: Int) {
                val duration = controller.duration
                if (duration > 0L) {
                    _playbackState.update { it.copy(durationMs = duration) }
                }
                if (playbackStateInt == Player.STATE_ENDED) {
                    flushActiveListeningTime(isPaused = true)
                    val prevTrack = currentScrobbleTrack
                    val prevMs = activeListeningMs
                    commitActiveListeningEvent(prevTrack, prevMs, isCompleted = true)
                    activeListeningMs = 0L
                    currentScrobbleTrack = null

                    val hasMore = queueManager.hasMoreAfterEnded()

                    if (hasMore) {
                        advanceNextTrack(isUserInitiated = false)
                    } else {
                        _positionMsFlow.value = 0L
                        _playbackState.update {
                            it.copy(isPlaying = false, positionMs = 0L, lastActionTimestampMs = System.currentTimeMillis())
                        }
                        controller.pause()
                        stopPositionTicker()
                        persistQueue(immediate = true)
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    handleAutoTrackTransition(controller)
                }
            }

            override fun onRepeatModeChanged(repeatModeInt: Int) {
                // LocalPlaybackEngine owns repeatMode while keeping ExoPlayer's internal repeatMode OFF.
            }

            override fun onTracksChanged(tracks: Tracks) {
                val activeTrack = _playbackState.value.currentTrack ?: return
                val currentItem = controller.currentMediaItem ?: return
                if (currentItem.mediaId != activeTrack.id) return

                val audioFormat = tracks.groups
                    .asSequence()
                    .filter { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                    .flatMap { group -> (0 until group.length).asSequence().filter { group.isTrackSelected(it) }.map { group.getTrackFormat(it) } }
                    .firstOrNull() ?: return

                val realSampleRate = audioFormat.sampleRate.takeIf { it != Format.NO_VALUE && it > 0 } ?: activeTrack.sampleRate
                val realChannels = audioFormat.channelCount.takeIf { it != Format.NO_VALUE && it > 0 } ?: activeTrack.channels
                val realBitrateKbps = audioFormat.bitrate.takeIf { it != Format.NO_VALUE && it > 0 }?.div(1000) ?: activeTrack.bitRateKbps
                val realBitDepth = when (audioFormat.pcmEncoding) {
                    C.ENCODING_PCM_8BIT -> 8
                    C.ENCODING_PCM_16BIT -> 16
                    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
                    else -> activeTrack.bitDepth
                }

                if (realSampleRate != activeTrack.sampleRate ||
                    realChannels != activeTrack.channels ||
                    realBitrateKbps != activeTrack.bitRateKbps ||
                    realBitDepth != activeTrack.bitDepth
                ) {
                    val updated = activeTrack.copy(
                        sampleRate = realSampleRate,
                        channels = realChannels,
                        bitRateKbps = realBitrateKbps,
                        bitDepth = realBitDepth
                    )
                    _playbackState.update { state ->
                        if (state.currentTrack?.id == updated.id) state.copy(currentTrack = updated) else state
                    }
                }
            }
        })
    }

    private fun syncFromController(controller: MediaController, isInitialSync: Boolean = false) {
        val repeatMode = _playbackState.value.repeatMode

        val activeTrack = _playbackState.value.currentTrack
        val currentItem = controller.currentMediaItem
        val pos = if (currentItem == null && isInitialSync) {
            _playbackState.value.positionMs
        } else {
            controller.currentPosition.coerceAtLeast(0L)
        }

        _positionMsFlow.value = pos
        _playbackState.update {
            it.copy(
                currentTrack = activeTrack,
                queueIndex = queueManager.currentQueueIndex,
                isPlaying = controller.isPlaying,
                positionMs = pos,
                durationMs = if (controller.duration > 0) controller.duration else it.durationMs,
                repeatMode = repeatMode,
                volume = controller.volume,
                queue = queueManager.contextQueue.toList(),
                userQueue = queueManager.userQueue.toList(),
                activePlaylistId = queueManager.activePlaylistId
            )
        }
    }

    private fun flushActiveListeningTime(
        nowRealtime: Long = SystemClock.elapsedRealtime(),
        isPaused: Boolean = false
    ) {
        if (lastPlayTickRealtime > 0L) {
            val delta = (nowRealtime - lastPlayTickRealtime).coerceIn(0L, 6L * 3600_000L)
            activeListeningMs += delta
            lastPlayTickRealtime = if (isPaused) 0L else nowRealtime
        } else if (isPaused) {
            lastPlayTickRealtime = 0L
        }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        if (!isAppForeground) return
        positionTickerJob = scope.launch {
            while (isActive && isAppForeground) {
                val controller = mediaController
                if (controller != null && controller.isPlaying) {
                    val now = SystemClock.elapsedRealtime()
                    if (lastPlayTickRealtime > 0L) {
                        flushActiveListeningTime(now)
                    } else {
                        lastPlayTickRealtime = now
                    }

                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration
                    _positionMsFlow.value = pos
                    if (dur > 0L && _playbackState.value.durationMs != dur) {
                        _playbackState.update { it.copy(durationMs = dur) }
                    }
                } else {
                    lastPlayTickRealtime = 0L
                }
                delay(250)
            }
        }
    }

    private fun commitActiveListeningEvent(track: Track?, ms: Long, isCompleted: Boolean = false) {
        if (track == null || statsRepository == null) return
        if (!isStatsCollectionEnabled) return
        if (isRemoteOnlyActive && preventDoubleCounting) {
            // Audio rendered by remote desktop; remote logs this playback session. Prevent double counting.
            return
        }

        val durSecs = track.durationSecs
        val threshold = if (durSecs > 0) {
            Math.min(30000L, Math.max(5000L, (durSecs * 1000L) / 2))
        } else {
            15000L
        }

        if (ms >= threshold) {
            val durationToLog = if (isCompleted && durSecs > 0) durSecs * 1000L else ms
            statsScope.launch {
                statsRepository.logListeningEvent(track, durationToLog)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    override fun playTrack(track: Track, queue: List<Track>, startIndex: Int) {
        playTrack(track, queue, startIndex, playlistId = null)
    }

    override fun playTrack(track: Track, queue: List<Track>, playlistId: String?) {
        playTrack(track, queue, -1, playlistId)
    }

    override fun playTrack(track: Track, queue: List<Track>, startIndex: Int, playlistId: String?) {
        loadTrackInternal(track, queue, startIndex, playlistId, playWhenReady = true)
    }

    override fun prepareTrack(track: Track, queue: List<Track>, startIndex: Int) {
        loadTrackInternal(track, queue, startIndex, playlistId = null, playWhenReady = false)
    }

    override fun shufflePlay(tracks: List<Track>, playlistId: String?) {
        if (tracks.isEmpty()) return
        flushActiveListeningTime()
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = false)

        val firstTrack = queueManager.shufflePlay(tracks, playlistId) ?: return
        currentScrobbleTrack = firstTrack
        activeListeningMs = 0L
        lastPlayTickRealtime = SystemClock.elapsedRealtime()
        _positionMsFlow.value = 0L

        preloadReplayGain(firstTrack)
        preferencesRepository?.setShuffleEnabled(true)

        _playbackState.update {
            it.copy(
                currentTrack = firstTrack,
                queue = queueManager.contextQueue.toList(),
                userQueue = emptyList(),
                queueIndex = 0,
                activePlaylistId = playlistId,
                isShuffled = true,
                positionMs = 0L,
                durationMs = firstTrack.durationMs,
                isPlaying = true,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }

        playSingleTrack(firstTrack, playWhenReady = true)
        persistQueue()
    }

    private fun loadTrackInternal(
        track: Track,
        queue: List<Track>,
        startIndex: Int,
        playlistId: String?,
        playWhenReady: Boolean
    ) {
        flushActiveListeningTime()
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = false)

        queueManager.loadTrack(
            track = track,
            queue = queue,
            startIndex = startIndex,
            playlistId = playlistId
        )

        currentScrobbleTrack = track
        activeListeningMs = 0L
        lastPlayTickRealtime = if (playWhenReady) SystemClock.elapsedRealtime() else 0L
        _positionMsFlow.value = 0L

        preloadReplayGain(track)

        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = queueManager.contextQueue.toList(),
                userQueue = emptyList(),
                queueIndex = queueManager.currentQueueIndex,
                activePlaylistId = playlistId,
                isShuffled = queueManager.isShuffled,
                positionMs = 0L,
                durationMs = track.durationMs,
                isPlaying = playWhenReady,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }

        playSingleTrack(track, playWhenReady)
        persistQueue()
    }

    private fun peekNextTrack(): Track? = queueManager.peekNext()

    fun syncUpcomingTrackToPlayer() {
        val controller = mediaController ?: return
        val initialCount = controller.mediaItemCount
        if (initialCount == 0) return

        val currIdx = controller.currentMediaItemIndex
        if (currIdx > 0 && currIdx < initialCount) {
            controller.removeMediaItems(0, currIdx)
        }

        val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
        val upcoming = if (isGapless) queueManager.peekNext() else null

        if (upcoming != null) {
            val count = controller.mediaItemCount
            if (count > 2) {
                controller.removeMediaItems(2, count)
            }
            if (controller.mediaItemCount > 1) {
                val currentNextItem = controller.getMediaItemAt(1)
                if (currentNextItem.mediaId != upcoming.id) {
                    controller.replaceMediaItem(1, upcoming.toMediaItem())
                }
            } else {
                controller.addMediaItem(1, upcoming.toMediaItem())
            }
        } else {
            val count = controller.mediaItemCount
            if (count > 1) {
                controller.removeMediaItems(1, count)
            }
        }
    }

    private fun handleAutoTrackTransition(controller: MediaController) {
        flushActiveListeningTime()
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = true)
        activeListeningMs = 0L
        currentScrobbleTrack = null

        val nextTrack = queueManager.advanceNext(isUserInitiated = false)

        if (nextTrack != null) {
            currentScrobbleTrack = nextTrack
            activeListeningMs = 0L
            lastPlayTickRealtime = if (controller.isPlaying) SystemClock.elapsedRealtime() else 0L

            preloadReplayGain(nextTrack)

            val currIdx = controller.currentMediaItemIndex
            if (currIdx > 0 && currIdx < controller.mediaItemCount) {
                controller.removeMediaItems(0, currIdx)
            }
            val playerCurrentId = controller.currentMediaItem?.mediaId
            val pos: Long
            if (playerCurrentId != nextTrack.id) {
                playSingleTrack(nextTrack, playWhenReady = controller.playWhenReady)
                pos = 0L
            } else {
                syncUpcomingTrackToPlayer()
                pos = controller.currentPosition.coerceAtLeast(0L)
            }

            _positionMsFlow.value = pos
            _playbackState.update {
                it.copy(
                    currentTrack = nextTrack,
                    queue = queueManager.contextQueue.toList(),
                    queueIndex = queueManager.currentQueueIndex,
                    userQueue = queueManager.userQueue.toList(),
                    isPlaying = controller.isPlaying,
                    positionMs = pos,
                    durationMs = if (controller.duration > 0) controller.duration else nextTrack.durationMs,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            persistQueue()
        } else {
            _positionMsFlow.value = 0L
            _playbackState.update {
                it.copy(isPlaying = false, positionMs = 0L, lastActionTimestampMs = System.currentTimeMillis())
            }
            controller.pause()
            stopPositionTicker()
            persistQueue(immediate = true)
        }
    }

    private fun playSingleTrack(track: Track, playWhenReady: Boolean) {
        val controller = mediaController
        preloadReplayGain(track)
        val currentMediaItem = track.toMediaItem()
        val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
        val nextTrack = if (isGapless) peekNextTrack() else null
        val items = if (nextTrack != null) {
            listOf(currentMediaItem, nextTrack.toMediaItem())
        } else {
            listOf(currentMediaItem)
        }

        if (controller == null) {
            controllerFuture?.addListener({
                try {
                    val ctrl = controllerFuture?.get() ?: return@addListener
                    ctrl.repeatMode = Player.REPEAT_MODE_OFF
                    ctrl.setMediaItems(items, 0, 0L)
                    ctrl.prepare()
                    if (playWhenReady) {
                        ctrl.play()
                    } else {
                        ctrl.pause()
                    }
                } catch (e: Exception) {}
            }, MoreExecutors.directExecutor())
        } else {
            controller.repeatMode = Player.REPEAT_MODE_OFF
            controller.setMediaItems(items, 0, 0L)
            controller.prepare()
            if (playWhenReady) {
                controller.play()
            } else {
                controller.pause()
            }
        }
    }

    override fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    override fun play() {
        val controller = mediaController
        if (controller != null) {
            val currentTrack = _playbackState.value.currentTrack
            if (currentTrack != null && (controller.currentMediaItem == null || controller.currentMediaItem?.mediaId != currentTrack.id)) {
                val mediaItem = currentTrack.toMediaItem()
                controller.setMediaItem(mediaItem)
                controller.prepare()
                val targetPos = _playbackState.value.positionMs
                if (targetPos > 0) {
                    controller.seekTo(targetPos)
                }
                preloadReplayGain(currentTrack)
                currentScrobbleTrack = currentTrack
                activeListeningMs = 0L
                lastPlayTickRealtime = SystemClock.elapsedRealtime()
                syncUpcomingTrackToPlayer()
            } else if (currentTrack != null && currentScrobbleTrack == null) {
                preloadReplayGain(currentTrack)
                currentScrobbleTrack = currentTrack
                activeListeningMs = 0L
                lastPlayTickRealtime = SystemClock.elapsedRealtime()
            }
            controller.play()
        }
        _playbackState.update { it.copy(isPlaying = true, lastActionTimestampMs = System.currentTimeMillis()) }
    }

    override fun pause() {
        flushActiveListeningTime(isPaused = true)
        val curPos = mediaController?.currentPosition ?: _playbackState.value.positionMs
        mediaController?.pause()
        _positionMsFlow.value = curPos
        _playbackState.update { it.copy(isPlaying = false, positionMs = curPos, lastActionTimestampMs = System.currentTimeMillis()) }
        persistQueue(immediate = true)
    }

    override fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        controller.seekTo(positionMs)
        _positionMsFlow.value = positionMs
        _playbackState.update { it.copy(positionMs = positionMs, lastActionTimestampMs = System.currentTimeMillis()) }
    }

    override fun skipNext() {
        advanceNextTrack(isUserInitiated = true, playWhenReady = true)
    }

    override fun advanceToNextPaused() {
        advanceNextTrack(isUserInitiated = false, playWhenReady = false)
    }

    private fun advanceNextTrack(isUserInitiated: Boolean, playWhenReady: Boolean = true) {
        flushActiveListeningTime(isPaused = !playWhenReady)
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = !isUserInitiated)
        activeListeningMs = 0L
        currentScrobbleTrack = null

        val prevRepeat = queueManager.repeatMode
        val nextTrack = queueManager.advanceNext(isUserInitiated = isUserInitiated)
        if (queueManager.repeatMode != prevRepeat) {
            preferencesRepository?.setRepeatMode(queueManager.repeatMode.name)
        }

        if (nextTrack != null) {
            currentScrobbleTrack = nextTrack
            activeListeningMs = 0L
            lastPlayTickRealtime = if (playWhenReady) SystemClock.elapsedRealtime() else 0L
            _positionMsFlow.value = 0L
            if (!playWhenReady) {
                stopPositionTicker()
            }
            _playbackState.update {
                it.copy(
                    currentTrack = nextTrack,
                    queue = queueManager.contextQueue.toList(),
                    userQueue = queueManager.userQueue.toList(),
                    queueIndex = queueManager.currentQueueIndex,
                    repeatMode = queueManager.repeatMode,
                    positionMs = 0L,
                    durationMs = nextTrack.durationMs,
                    isPlaying = playWhenReady,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            playSingleTrack(nextTrack, playWhenReady = playWhenReady)
            persistQueue(immediate = !playWhenReady)
        } else {
            _positionMsFlow.value = 0L
            _playbackState.update {
                it.copy(isPlaying = false, positionMs = 0L, lastActionTimestampMs = System.currentTimeMillis())
            }
            stopPositionTicker()
            mediaController?.pause()
            mediaController?.seekTo(0L)
            persistQueue(immediate = true)
        }
    }

    override fun skipPrevious() {
        val controller = mediaController
        val currentPos = controller?.currentPosition ?: _playbackState.value.positionMs
        if (currentPos > 3000L) {
            seekTo(0L)
            return
        }
        val prevRepeat = queueManager.repeatMode
        flushActiveListeningTime()
        commitActiveListeningEvent(currentScrobbleTrack, activeListeningMs, isCompleted = false)
        activeListeningMs = 0L
        currentScrobbleTrack = null

        val prevTrack = queueManager.moveToPrevious()
        if (queueManager.repeatMode != prevRepeat) {
            preferencesRepository?.setRepeatMode(queueManager.repeatMode.name)
        }
        if (prevTrack == null) return

        currentScrobbleTrack = prevTrack
        activeListeningMs = 0L
        lastPlayTickRealtime = SystemClock.elapsedRealtime()
        _positionMsFlow.value = 0L
        playSingleTrack(prevTrack, playWhenReady = true)
        _playbackState.update {
            it.copy(
                currentTrack = prevTrack,
                queue = queueManager.contextQueue.toList(),
                queueIndex = queueManager.currentQueueIndex,
                repeatMode = queueManager.repeatMode,
                isPlaying = true,
                positionMs = 0L,
                durationMs = prevTrack.durationMs,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    override fun setRepeatMode(mode: RepeatMode) {
        queueManager.setRepeatMode(mode)
        _playbackState.update { it.copy(repeatMode = mode, lastActionTimestampMs = System.currentTimeMillis()) }
        preferencesRepository?.setRepeatMode(mode.name)
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun toggleShuffle() {
        val newShuffle = queueManager.toggleShuffle()
        _playbackState.update {
            it.copy(
                isShuffled = newShuffle,
                queue = queueManager.contextQueue.toList(),
                queueIndex = queueManager.currentQueueIndex,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        preferencesRepository?.setShuffleEnabled(newShuffle)
        preloadReplayGain(_playbackState.value.currentTrack)
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun reshuffleUpcomingContext() {
        queueManager.reshuffleUpcoming()
        _playbackState.update {
            it.copy(
                queue = queueManager.contextQueue.toList(),
                queueIndex = queueManager.currentQueueIndex,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        preloadReplayGain(_playbackState.value.currentTrack)
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun setVolume(volume: Float) {
        val controller = mediaController ?: return
        val clamped = volume.coerceIn(0f, 1f)
        controller.volume = clamped
        _playbackState.update { it.copy(volume = clamped) }
    }

    override fun addToQueue(track: Track) {
        queueManager.addToQueue(track)
        _playbackState.update {
            it.copy(userQueue = queueManager.userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
        }
        preloadReplayGain(_playbackState.value.currentTrack)
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun playNext(track: Track) {
        queueManager.playNext(track)
        _playbackState.update {
            it.copy(userQueue = queueManager.userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
        }
        preloadReplayGain(_playbackState.value.currentTrack)
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun removeFromUserQueue(index: Int) {
        if (queueManager.removeFromUserQueue(index)) {
            _playbackState.update {
                it.copy(userQueue = queueManager.userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun removeFromQueue(index: Int) {
        if (queueManager.removeFromQueue(index)) {
            _playbackState.update {
                it.copy(
                    queue = queueManager.contextQueue.toList(),
                    queueIndex = queueManager.currentQueueIndex,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun reorderQueue(fromIndex: Int, toIndex: Int) {
        if (queueManager.reorderQueue(fromIndex, toIndex)) {
            _playbackState.update {
                it.copy(
                    queue = queueManager.contextQueue.toList(),
                    queueIndex = queueManager.currentQueueIndex,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            preloadReplayGain(_playbackState.value.currentTrack)
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun reorderUserQueue(fromIndex: Int, toIndex: Int) {
        if (queueManager.reorderUserQueue(fromIndex, toIndex)) {
            _playbackState.update {
                it.copy(userQueue = queueManager.userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            preloadReplayGain(_playbackState.value.currentTrack)
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun reorderContextQueue(fromOffset: Int, toOffset: Int) {
        if (queueManager.reorderContextQueue(fromOffset, toOffset)) {
            _playbackState.update {
                it.copy(queue = queueManager.contextQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            preloadReplayGain(_playbackState.value.currentTrack)
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun playQueueIndex(index: Int) {
        val track = queueManager.playQueueIndex(index) ?: return
        flushActiveListeningTime()
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = false)

        currentScrobbleTrack = track
        activeListeningMs = 0L
        lastPlayTickRealtime = SystemClock.elapsedRealtime()
        _positionMsFlow.value = 0L

        playSingleTrack(track, playWhenReady = true)

        _playbackState.update {
            it.copy(
                currentTrack = track,
                queueIndex = queueManager.currentQueueIndex,
                isPlaying = true,
                positionMs = 0L,
                durationMs = track.durationMs,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    override fun playUserQueueIndex(index: Int) {
        val track = queueManager.playUserQueueIndex(index) ?: return
        flushActiveListeningTime()
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = false)

        currentScrobbleTrack = track
        activeListeningMs = 0L
        lastPlayTickRealtime = SystemClock.elapsedRealtime()
        _positionMsFlow.value = 0L

        playSingleTrack(track, playWhenReady = true)

        _playbackState.update {
            it.copy(
                currentTrack = track,
                userQueue = queueManager.userQueue.toList(),
                isPlaying = true,
                positionMs = 0L,
                durationMs = track.durationMs,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    override fun clearQueue() {
        queueManager.clearQueue()
        mediaController?.clearMediaItems()
        _playbackState.update {
            it.copy(
                queue = emptyList(),
                userQueue = emptyList(),
                currentTrack = null,
                queueIndex = -1,
                isPlaying = false,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    override fun addTrackToActivePlaylist(track: Track, playlistId: String) {
        if (queueManager.addTrackToActivePlaylist(track, playlistId)) {
            _playbackState.update {
                it.copy(queue = queueManager.contextQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    fun syncFromRemoteQueue(
        currentTrack: Track?,
        queue: List<Track>,
        userQueue: List<Track>,
        positionMs: Long,
        isPlaying: Boolean,
        loadToPlayer: Boolean = false,
        remoteIsShuffled: Boolean? = null,
        remoteRepeatMode: RepeatMode? = null
    ) {
        if (currentTrack == null && queue.isEmpty()) return
        queueManager.syncFromRemote(
            currentTrack = currentTrack,
            queue = queue,
            userQueue = userQueue,
            remoteIsShuffled = remoteIsShuffled,
            remoteRepeatMode = remoteRepeatMode
        )

        preloadReplayGain(currentTrack)

        val controller = mediaController
        if (loadToPlayer && currentTrack != null && controller != null) {
            val currentMediaId = controller.currentMediaItem?.mediaId
            if (currentMediaId != currentTrack.id) {
                val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
                val upcoming = if (isGapless) peekNextTrack() else null
                val items = if (upcoming != null) {
                    listOf(currentTrack.toMediaItem(), upcoming.toMediaItem())
                } else {
                    listOf(currentTrack.toMediaItem())
                }
                controller.repeatMode = Player.REPEAT_MODE_OFF
                controller.setMediaItems(items, 0, positionMs.coerceAtLeast(0L))
                controller.prepare()
                if (isPlaying) {
                    controller.play()
                } else {
                    controller.pause()
                }
            } else {
                val drift = Math.abs(controller.currentPosition - positionMs)
                if (drift > 1500L) {
                    controller.seekTo(positionMs.coerceAtLeast(0L))
                }
                if (isPlaying && !controller.isPlaying) {
                    controller.play()
                } else if (!isPlaying && controller.isPlaying) {
                    controller.pause()
                }
            }
        }

        _positionMsFlow.value = positionMs
        _playbackState.update {
            it.copy(
                currentTrack = currentTrack,
                queue = queueManager.contextQueue.toList(),
                userQueue = queueManager.userQueue.toList(),
                queueIndex = queueManager.currentQueueIndex,
                isShuffled = queueManager.isShuffled,
                repeatMode = queueManager.repeatMode,
                positionMs = positionMs,
                durationMs = currentTrack?.durationMs ?: it.durationMs,
                isPlaying = if (isRemoteOnlyActive) false else isPlaying,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    fun handoffFromRemote(
        track: Track,
        queue: List<Track>,
        positionMs: Long,
        isPlaying: Boolean,
        userQueue: List<Track> = emptyList(),
        remoteIsShuffled: Boolean? = null,
        remoteRepeatMode: RepeatMode? = null
    ) {
        val controller = mediaController ?: return
        val targetIdx = queueManager.handoffFromRemote(
            track = track,
            queue = queue,
            userQueue = userQueue,
            remoteIsShuffled = remoteIsShuffled,
            remoteRepeatMode = remoteRepeatMode
        )
        this.currentScrobbleTrack = track
        this.activeListeningMs = 0L
        this.lastPlayTickRealtime = if (isPlaying) SystemClock.elapsedRealtime() else 0L

        preloadReplayGain(track)

        val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
        val upcoming = if (isGapless) peekNextTrack() else null
        val items = if (upcoming != null) {
            listOf(track.toMediaItem(), upcoming.toMediaItem())
        } else {
            listOf(track.toMediaItem())
        }
        controller.repeatMode = Player.REPEAT_MODE_OFF
        controller.setMediaItems(items, 0, positionMs.coerceAtLeast(0L))
        controller.prepare()
        controller.volume = 1f
        if (isPlaying) {
            controller.play()
        } else {
            controller.pause()
        }
        _positionMsFlow.value = positionMs
        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = queueManager.contextQueue.toList(),
                userQueue = queueManager.userQueue.toList(),
                queueIndex = targetIdx,
                isShuffled = queueManager.isShuffled,
                repeatMode = queueManager.repeatMode,
                positionMs = positionMs,
                durationMs = track.durationMs,
                isPlaying = isPlaying,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
        startPositionTicker()
    }

    fun release() {
        com.secondjb.prism.core.service.MediaSessionBridge.onLocalSkipNext = null
        com.secondjb.prism.core.service.MediaSessionBridge.onLocalSkipPrevious = null
        flushActiveListeningTime(isPaused = true)
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = false)
        currentScrobbleTrack = null
        activeListeningMs = 0L
        lastPlayTickRealtime = 0L

        persistQueue(immediate = true)
        stopPositionTicker()
        lyricsPublishJob?.cancel()
        mediaController?.release()
        mediaController = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        replayGainScope.cancel()
        scope.cancel()
    }

    fun syncRemoteMetadata(
        remoteTrack: Track,
        playableUri: String,
        isPlaying: Boolean,
        positionMs: Long,
        serverName: String
    ) {
        val controller = mediaController ?: return

        // Mute local player stream volume so local speaker remains silent while remote plays
        controller.volume = 0f

        val currentItem = controller.currentMediaItem
        val targetArtist = "${remoteTrack.artist} • Playing on $serverName"
        val needsNewItem = currentItem?.mediaId != remoteTrack.id ||
                currentItem.mediaMetadata.title?.toString() != remoteTrack.title

        if (needsNewItem) {
            val metadata = MediaMetadata.Builder()
                .setTitle(remoteTrack.title)
                .setArtist(targetArtist)
                .setAlbumTitle(remoteTrack.album)
                .setArtworkUri(remoteTrack.artworkUri?.let { Uri.parse(it) })
                .build()

            val mediaItem = MediaItem.Builder()
                .setMediaId(remoteTrack.id)
                .setUri(Uri.parse(playableUri))
                .setMediaMetadata(metadata)
                .build()

            controller.setMediaItem(mediaItem)
            controller.prepare()
            scheduleColorOSLyricsPublication(remoteTrack, forceRefresh = true)
        }
    }

    fun silenceLocalOutput() {
        val controller = mediaController ?: return
        controller.volume = 0f
    }

    fun restoreLocalOutput() {
        val controller = mediaController ?: return
        controller.volume = 1f
    }

    companion object {
        fun Track.toMediaItem(): MediaItem {
            return MediaItem.Builder()
                .setMediaId(id)
                .setUri(Uri.parse(uri))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(artist)
                        .setAlbumTitle(album)
                        .setArtworkUri(artworkUri?.let { Uri.parse(it) })
                        .build()
                )
                .build()
        }
    }
}
