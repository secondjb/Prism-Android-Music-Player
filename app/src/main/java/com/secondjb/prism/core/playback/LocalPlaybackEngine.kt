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

    // Two-tier queue matching Prism Windows desktop logic
    private var userQueue: MutableList<Track> = mutableListOf()
    private var contextQueue: MutableList<Track> = mutableListOf()
    private var originalQueue: MutableList<Track> = mutableListOf()
    private var currentQueueIndex: Int = -1
    private var activePlaylistId: String? = null

    val customQueueIds = mutableSetOf<String>()
    private var positionTickerJob: Job? = null
    private var persistQueueJob: Job? = null
    private val statsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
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
                val dur = controller.duration.coerceAtLeast(0L)
                _positionMsFlow.value = pos
                if (_playbackState.value.durationMs != dur) {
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
        initializeController()
        hydratePersistedQueue()
        observeTrackChangesForLyrics()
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

    private fun hydratePersistedQueue() {
        val persisted = preferencesRepository?.loadPersistedQueueState() ?: return
        if (persisted.contextQueue.isNotEmpty() || persisted.userQueue.isNotEmpty()) {
            userQueue = persisted.userQueue.toMutableList()
            contextQueue = persisted.contextQueue.toMutableList()
            originalQueue = persisted.contextQueue.toMutableList()
            currentQueueIndex = persisted.currentIndex
            activePlaylistId = persisted.activePlaylistId
            val activeTrack = if (currentQueueIndex in contextQueue.indices) contextQueue[currentQueueIndex] else contextQueue.firstOrNull()
            val restoredRepeat = try {
                RepeatMode.valueOf(persisted.repeatMode)
            } catch (e: Exception) {
                RepeatMode.OFF
            }
            _positionMsFlow.value = persisted.positionMs
            _playbackState.update {
                it.copy(
                    currentTrack = activeTrack,
                    queue = contextQueue.toList(),
                    userQueue = userQueue.toList(),
                    queueIndex = currentQueueIndex,
                    activePlaylistId = activePlaylistId,
                    positionMs = persisted.positionMs,
                    isShuffled = persisted.isShuffled,
                    repeatMode = restoredRepeat,
                    isPlaying = false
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
            userQueue = userQueue.toList(),
            contextQueue = contextQueue.toList(),
            currentIndex = currentQueueIndex,
            currentTrackId = _playbackState.value.currentTrack?.id,
            activePlaylistId = activePlaylistId,
            positionMs = curPos,
            isShuffled = _playbackState.value.isShuffled,
            repeatMode = _playbackState.value.repeatMode.name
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
                val duration = controller.duration.coerceAtLeast(0L)
                _playbackState.update { it.copy(durationMs = duration) }
                if (playbackStateInt == Player.STATE_ENDED) {
                    flushActiveListeningTime(isPaused = true)
                    val prevTrack = currentScrobbleTrack
                    val prevMs = activeListeningMs
                    commitActiveListeningEvent(prevTrack, prevMs, isCompleted = true)
                    activeListeningMs = 0L
                    currentScrobbleTrack = null

                    val hasMore = userQueue.isNotEmpty() ||
                        (_playbackState.value.repeatMode == RepeatMode.ONE) ||
                        (contextQueue.isNotEmpty() && (currentQueueIndex + 1 < contextQueue.size || _playbackState.value.repeatMode == RepeatMode.ALL))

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
                queueIndex = currentQueueIndex,
                isPlaying = controller.isPlaying,
                positionMs = pos,
                durationMs = if (controller.duration > 0) controller.duration else it.durationMs,
                repeatMode = repeatMode,
                volume = controller.volume,
                queue = contextQueue.toList(),
                userQueue = userQueue.toList(),
                activePlaylistId = activePlaylistId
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
                    val dur = controller.duration.coerceAtLeast(0L)
                    _positionMsFlow.value = pos
                    if (_playbackState.value.durationMs != dur) {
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

        userQueue.clear()
        customQueueIds.clear()
        contextQueue = queue.toMutableList()
        originalQueue = queue.toMutableList()
        activePlaylistId = playlistId

        var targetIndex = if (startIndex != -1 && startIndex in contextQueue.indices) {
            startIndex
        } else {
            contextQueue.indexOfFirst { it.id == track.id }.takeIf { it != -1 } ?: 0
        }

        if (_playbackState.value.isShuffled && contextQueue.size > 1) {
            val otherTracks = contextQueue.filterIndexed { idx, _ -> idx != targetIndex }.shuffled()
            contextQueue = (listOf(track) + otherTracks).toMutableList()
            targetIndex = 0
        }

        currentQueueIndex = targetIndex
        currentScrobbleTrack = track
        activeListeningMs = 0L
        lastPlayTickRealtime = if (playWhenReady) SystemClock.elapsedRealtime() else 0L
        _positionMsFlow.value = 0L

        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = contextQueue.toList(),
                userQueue = emptyList(),
                queueIndex = targetIndex,
                activePlaylistId = playlistId,
                positionMs = 0L,
                durationMs = track.durationMs,
                isPlaying = playWhenReady,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }

        playSingleTrack(track, playWhenReady)
        persistQueue()
    }

    private fun peekNextTrack(): Track? {
        if (_playbackState.value.repeatMode == RepeatMode.ONE) {
            return _playbackState.value.currentTrack
        }
        if (userQueue.isNotEmpty()) return userQueue[0]
        if (contextQueue.isEmpty()) return null
        val nextIdx = currentQueueIndex + 1
        return if (nextIdx < contextQueue.size) {
            contextQueue[nextIdx]
        } else if (_playbackState.value.repeatMode == RepeatMode.ALL) {
            contextQueue[0]
        } else {
            null
        }
    }

    fun syncUpcomingTrackToPlayer() {
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) return

        val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
        val upcoming = if (isGapless) peekNextTrack() else null

        if (upcoming != null) {
            if (controller.mediaItemCount > 1) {
                val currentNextItem = controller.getMediaItemAt(1)
                if (currentNextItem.mediaId != upcoming.id) {
                    controller.removeMediaItem(1)
                    controller.addMediaItem(1, upcoming.toMediaItem())
                }
            } else {
                controller.addMediaItem(upcoming.toMediaItem())
            }
        } else {
            if (controller.mediaItemCount > 1) {
                for (i in (controller.mediaItemCount - 1) downTo 1) {
                    controller.removeMediaItem(i)
                }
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

        val nextTrack: Track?
        if (userQueue.isNotEmpty()) {
            val userTrack = userQueue.removeAt(0)
            customQueueIds.remove(userTrack.id)
            nextTrack = userTrack
        } else if (_playbackState.value.repeatMode == RepeatMode.ONE) {
            nextTrack = _playbackState.value.currentTrack
        } else if (contextQueue.isNotEmpty()) {
            val nextIdx = currentQueueIndex + 1
            if (nextIdx < contextQueue.size) {
                currentQueueIndex = nextIdx
                nextTrack = contextQueue[nextIdx]
            } else if (_playbackState.value.repeatMode == RepeatMode.ALL) {
                currentQueueIndex = 0
                nextTrack = contextQueue[0]
            } else {
                nextTrack = null
            }
        } else {
            nextTrack = null
        }

        if (nextTrack != null) {
            currentScrobbleTrack = nextTrack
            activeListeningMs = 0L
            lastPlayTickRealtime = if (controller.isPlaying) SystemClock.elapsedRealtime() else 0L

            if (controller.mediaItemCount > 1) {
                controller.removeMediaItem(0)
            }

            val pos = controller.currentPosition.coerceAtLeast(0L)
            _positionMsFlow.value = pos
            _playbackState.update {
                it.copy(
                    currentTrack = nextTrack,
                    queueIndex = currentQueueIndex,
                    userQueue = userQueue.toList(),
                    isPlaying = controller.isPlaying,
                    positionMs = pos,
                    durationMs = if (controller.duration > 0) controller.duration else nextTrack.durationMs,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            syncUpcomingTrackToPlayer()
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
        val currentMediaItem = track.toMediaItem()
        val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
        val nextTrack = if (isGapless) peekNextTrack() else null
        val items = if (nextTrack != null && nextTrack.id != track.id) {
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
                currentScrobbleTrack = currentTrack
                activeListeningMs = 0L
                lastPlayTickRealtime = SystemClock.elapsedRealtime()
                syncUpcomingTrackToPlayer()
            } else if (currentTrack != null && currentScrobbleTrack == null) {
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
        advanceNextTrack(isUserInitiated = true)
    }

    private fun advanceNextTrack(isUserInitiated: Boolean) {
        flushActiveListeningTime()
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = !isUserInitiated)
        activeListeningMs = 0L
        currentScrobbleTrack = null

        if (_playbackState.value.repeatMode == RepeatMode.ONE) {
            if (isUserInitiated) {
                setRepeatMode(RepeatMode.ALL)
            } else {
                _playbackState.value.currentTrack?.let { track ->
                    currentScrobbleTrack = track
                    activeListeningMs = 0L
                    lastPlayTickRealtime = SystemClock.elapsedRealtime()
                    playSingleTrack(track, playWhenReady = true)
                }
                return
            }
        }

        // 1. Priority User Queue ("Next Up") takes precedence over context queue
        if (userQueue.isNotEmpty()) {
            val nextUserTrack = userQueue.removeAt(0)
            customQueueIds.remove(nextUserTrack.id)
            currentScrobbleTrack = nextUserTrack
            activeListeningMs = 0L
            lastPlayTickRealtime = SystemClock.elapsedRealtime()
            _positionMsFlow.value = 0L
            playSingleTrack(nextUserTrack, playWhenReady = true)
            _playbackState.update {
                it.copy(
                    currentTrack = nextUserTrack,
                    userQueue = userQueue.toList(),
                    positionMs = 0L,
                    durationMs = nextUserTrack.durationMs,
                    isPlaying = true,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            persistQueue()
            return
        }

        // 2. Context Queue
        if (contextQueue.isEmpty()) return

        val effectiveRepeat = if (_playbackState.value.repeatMode == RepeatMode.ONE) RepeatMode.ALL else _playbackState.value.repeatMode
        val nextIdx = currentQueueIndex + 1
        if (nextIdx >= contextQueue.size) {
            if (effectiveRepeat == RepeatMode.ALL) {
                currentQueueIndex = 0
                val next = contextQueue[0]
                currentScrobbleTrack = next
                activeListeningMs = 0L
                lastPlayTickRealtime = SystemClock.elapsedRealtime()
                _positionMsFlow.value = 0L
                playSingleTrack(next, playWhenReady = true)
                _playbackState.update {
                    it.copy(
                        currentTrack = next,
                        queueIndex = 0,
                        positionMs = 0L,
                        durationMs = next.durationMs,
                        isPlaying = true,
                        lastActionTimestampMs = System.currentTimeMillis()
                    )
                }
                persistQueue()
            } else {
                _positionMsFlow.value = 0L
                _playbackState.update {
                    it.copy(isPlaying = false, positionMs = 0L, lastActionTimestampMs = System.currentTimeMillis())
                }
                mediaController?.pause()
                persistQueue(immediate = true)
            }
        } else {
            currentQueueIndex = nextIdx
            val next = contextQueue[nextIdx]
            currentScrobbleTrack = next
            activeListeningMs = 0L
            lastPlayTickRealtime = SystemClock.elapsedRealtime()
            _positionMsFlow.value = 0L
            playSingleTrack(next, playWhenReady = true)
            _playbackState.update {
                it.copy(
                    currentTrack = next,
                    queueIndex = nextIdx,
                    positionMs = 0L,
                    durationMs = next.durationMs,
                    isPlaying = true,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            persistQueue()
        }
    }

    override fun skipPrevious() {
        val controller = mediaController
        val currentPos = controller?.currentPosition ?: _playbackState.value.positionMs
        if (currentPos > 3000L) {
            seekTo(0L)
            return
        }
        if (_playbackState.value.repeatMode == RepeatMode.ONE) {
            setRepeatMode(RepeatMode.ALL)
        }
        if (contextQueue.isEmpty()) return

        flushActiveListeningTime()
        commitActiveListeningEvent(currentScrobbleTrack, activeListeningMs, isCompleted = false)
        activeListeningMs = 0L
        currentScrobbleTrack = null

        val prevIdx = if (currentQueueIndex > 0) currentQueueIndex - 1 else contextQueue.lastIndex
        currentQueueIndex = prevIdx
        val prevTrack = contextQueue[prevIdx]
        currentScrobbleTrack = prevTrack
        activeListeningMs = 0L
        lastPlayTickRealtime = SystemClock.elapsedRealtime()
        _positionMsFlow.value = 0L
        playSingleTrack(prevTrack, playWhenReady = true)
        _playbackState.update {
            it.copy(
                currentTrack = prevTrack,
                queueIndex = prevIdx,
                isPlaying = true,
                positionMs = 0L,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    override fun setRepeatMode(mode: RepeatMode) {
        _playbackState.update { it.copy(repeatMode = mode, lastActionTimestampMs = System.currentTimeMillis()) }
        preferencesRepository?.setRepeatMode(mode.name)
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun toggleShuffle() {
        val newShuffle = !_playbackState.value.isShuffled
        if (newShuffle) {
            originalQueue = contextQueue.toMutableList()
            val current = _playbackState.value.currentTrack
            val currentIdx = currentQueueIndex
            if (current != null && contextQueue.isNotEmpty()) {
                val others = contextQueue.filterIndexed { idx, _ -> idx != currentIdx }.shuffled()
                contextQueue = (listOf(current) + others).toMutableList()
                currentQueueIndex = 0
            } else {
                contextQueue = contextQueue.shuffled().toMutableList()
            }
        } else {
            val current = _playbackState.value.currentTrack
            if (originalQueue.isNotEmpty()) {
                contextQueue = originalQueue.toMutableList()
                currentQueueIndex = if (current != null) {
                    contextQueue.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
                } else 0
                originalQueue.clear()
            }
        }
        _playbackState.update {
            it.copy(
                isShuffled = newShuffle,
                queue = contextQueue.toList(),
                queueIndex = currentQueueIndex,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        preferencesRepository?.setShuffleEnabled(newShuffle)
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun reshuffleUpcomingContext() {
        val currIdx = if (currentQueueIndex in contextQueue.indices) {
            currentQueueIndex
        } else {
            val currTrack = _playbackState.value.currentTrack
            if (currTrack != null) contextQueue.indexOfFirst { it.id == currTrack.id } else -1
        }
        if (currIdx in 0 until contextQueue.lastIndex) {
            val head = contextQueue.take(currIdx + 1)
            val upcoming = contextQueue.drop(currIdx + 1).shuffled()
            contextQueue = (head + upcoming).toMutableList()
            currentQueueIndex = currIdx
            _playbackState.update {
                it.copy(queue = contextQueue.toList(), queueIndex = currIdx, lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        } else if (contextQueue.size > 1 && currIdx < 0) {
            contextQueue = contextQueue.shuffled().toMutableList()
            _playbackState.update {
                it.copy(queue = contextQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun setVolume(volume: Float) {
        val controller = mediaController ?: return
        val clamped = volume.coerceIn(0f, 1f)
        controller.volume = clamped
        _playbackState.update { it.copy(volume = clamped) }
    }

    override fun addToQueue(track: Track) {
        userQueue.add(track)
        customQueueIds.add(track.id)
        _playbackState.update {
            it.copy(userQueue = userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
        }
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun playNext(track: Track) {
        userQueue.add(0, track)
        customQueueIds.add(track.id)
        _playbackState.update {
            it.copy(userQueue = userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
        }
        syncUpcomingTrackToPlayer()
        persistQueue()
    }

    override fun removeFromUserQueue(index: Int) {
        if (index in userQueue.indices) {
            val removed = userQueue.removeAt(index)
            if (userQueue.none { it.id == removed.id }) {
                customQueueIds.remove(removed.id)
            }
            _playbackState.update {
                it.copy(userQueue = userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun removeFromQueue(index: Int) {
        if (index in contextQueue.indices) {
            contextQueue.removeAt(index)
            if (index < currentQueueIndex) {
                currentQueueIndex = (currentQueueIndex - 1).coerceAtLeast(0)
            } else if (index == currentQueueIndex) {
                currentQueueIndex = currentQueueIndex.coerceAtMost(contextQueue.lastIndex)
            }
            _playbackState.update {
                it.copy(
                    queue = contextQueue.toList(),
                    queueIndex = currentQueueIndex,
                    lastActionTimestampMs = System.currentTimeMillis()
                )
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun reorderQueue(fromIndex: Int, toIndex: Int) {
        if (fromIndex in contextQueue.indices && toIndex in contextQueue.indices) {
            val item = contextQueue.removeAt(fromIndex)
            contextQueue.add(toIndex, item)
            _playbackState.update {
                it.copy(queue = contextQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun reorderUserQueue(fromIndex: Int, toIndex: Int) {
        if (fromIndex in userQueue.indices && toIndex in userQueue.indices) {
            val item = userQueue.removeAt(fromIndex)
            userQueue.add(toIndex, item)
            _playbackState.update {
                it.copy(userQueue = userQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun reorderContextQueue(fromOffset: Int, toOffset: Int) {
        val base = if (currentQueueIndex in contextQueue.indices) currentQueueIndex + 1 else 0
        val fromIndex = base + fromOffset
        val toIndex = base + toOffset
        if (fromIndex in contextQueue.indices && toIndex in contextQueue.indices) {
            val item = contextQueue.removeAt(fromIndex)
            contextQueue.add(toIndex, item)
            _playbackState.update {
                it.copy(queue = contextQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
            }
            syncUpcomingTrackToPlayer()
            persistQueue()
        }
    }

    override fun playQueueIndex(index: Int) {
        if (index !in contextQueue.indices) return
        flushActiveListeningTime()
        val track = contextQueue[index]
        val prevTrack = currentScrobbleTrack
        val prevMs = activeListeningMs
        commitActiveListeningEvent(prevTrack, prevMs, isCompleted = false)

        currentQueueIndex = index
        currentScrobbleTrack = track
        activeListeningMs = 0L
        lastPlayTickRealtime = SystemClock.elapsedRealtime()
        _positionMsFlow.value = 0L

        playSingleTrack(track, playWhenReady = true)

        _playbackState.update {
            it.copy(
                currentTrack = track,
                queueIndex = index,
                isPlaying = true,
                positionMs = 0L,
                durationMs = track.durationMs,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    override fun playUserQueueIndex(index: Int) {
        if (index !in userQueue.indices) return
        flushActiveListeningTime()
        val track = userQueue.removeAt(index)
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
                userQueue = userQueue.toList(),
                isPlaying = true,
                positionMs = 0L,
                durationMs = track.durationMs,
                lastActionTimestampMs = System.currentTimeMillis()
            )
        }
        persistQueue()
    }

    override fun clearQueue() {
        userQueue.clear()
        contextQueue.clear()
        originalQueue.clear()
        currentQueueIndex = -1
        activePlaylistId = null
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
        if (activePlaylistId == playlistId) {
            if (_playbackState.value.isShuffled) {
                val minIdx = (currentQueueIndex + 1).coerceAtMost(contextQueue.size)
                val insertIdx = if (minIdx < contextQueue.size) {
                    minIdx + (0..(contextQueue.size - minIdx)).random()
                } else {
                    contextQueue.size
                }
                contextQueue.add(insertIdx.coerceIn(0, contextQueue.size), track)
            } else {
                contextQueue.add(track)
            }
            originalQueue.add(track)
            _playbackState.update {
                it.copy(queue = contextQueue.toList(), lastActionTimestampMs = System.currentTimeMillis())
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
        loadToPlayer: Boolean = false
    ) {
        if (currentTrack == null && queue.isEmpty()) return
        this.contextQueue = queue.toMutableList()
        this.userQueue = userQueue.toMutableList()
        this.originalQueue = queue.toMutableList()
        this.currentQueueIndex = if (currentTrack != null) queue.indexOfFirst { it.id == currentTrack.id } else -1

        val controller = mediaController
        if (loadToPlayer && currentTrack != null && controller != null) {
            val currentMediaId = controller.currentMediaItem?.mediaId
            if (currentMediaId != currentTrack.id) {
                val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
                val upcoming = if (isGapless) peekNextTrack() else null
                val items = if (upcoming != null && upcoming.id != currentTrack.id) {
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
                queue = queue,
                userQueue = userQueue,
                queueIndex = currentQueueIndex,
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
        isPlaying: Boolean
    ) {
        val controller = mediaController ?: return
        this.contextQueue = queue.toMutableList()
        this.originalQueue = queue.toMutableList()
        val targetIdx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        this.currentQueueIndex = targetIdx
        this.currentScrobbleTrack = track
        this.activeListeningMs = 0L
        this.lastPlayTickRealtime = if (isPlaying) SystemClock.elapsedRealtime() else 0L

        val isGapless = preferencesRepository?.preferences?.value?.isGaplessEnabled ?: true
        val upcoming = if (isGapless) peekNextTrack() else null
        val items = if (upcoming != null && upcoming.id != track.id) {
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
                queue = queue,
                queueIndex = targetIdx,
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
