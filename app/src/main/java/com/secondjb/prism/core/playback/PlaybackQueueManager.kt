package com.secondjb.prism.core.playback

import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
import kotlin.random.Random

/**
 * Pure-Kotlin two-tier playback queue and shuffle state machine matching Prism Windows semantics:
 * - Tier 1: Priority [userQueue] ("Next Up") played FIFO before context resumes
 * - Tier 2: [contextQueue] (playlist/album/library source) alongside [originalQueue] for lossless un-shuffling
 *
 * Isolates all queue, shuffle, repeat-wrap, reorder, persistence-hydration, and remote-reconciliation
 * rules from Media3 IPC so every edge case can be exhaustively verified on the JVM.
 */
class PlaybackQueueManager(
    private val random: Random = Random.Default
) {
    var userQueue: MutableList<Track> = mutableListOf()
        private set
    var contextQueue: MutableList<Track> = mutableListOf()
        private set
    var originalQueue: MutableList<Track> = mutableListOf()
        private set
    var currentQueueIndex: Int = -1
        private set
    var currentTrack: Track? = null
        private set
    var isPlayingFromUserQueue: Boolean = false
        private set
    var activePlaylistId: String? = null
        private set
    var isShuffled: Boolean = false
        private set
    var repeatMode: RepeatMode = RepeatMode.OFF
        private set

    val customQueueIds: MutableSet<String> = mutableSetOf()

    /**
     * Precomputed next-cycle permutation used when sitting at the last track of a shuffled queue
     * with [RepeatMode.ALL], keeping gapless [peekNext] pre-buffering and cycle wrap transitions
     * strictly aligned.
     */
    private var pendingNextCycleQueue: MutableList<Track>? = null

    fun hydrate(
        persistedUserQueue: List<Track>,
        persistedContextQueue: List<Track>,
        persistedOriginalQueue: List<Track>,
        persistedIndex: Int,
        persistedCurrentTrackId: String?,
        persistedActivePlaylistId: String?,
        persistedIsShuffled: Boolean?,
        persistedRepeatMode: RepeatMode?,
        prefIsShuffled: Boolean,
        prefRepeatMode: RepeatMode
    ): Boolean {
        pendingNextCycleQueue = null
        isShuffled = persistedIsShuffled ?: prefIsShuffled
        repeatMode = persistedRepeatMode ?: prefRepeatMode

        if (persistedContextQueue.isEmpty() && persistedUserQueue.isEmpty()) {
            userQueue.clear()
            contextQueue.clear()
            originalQueue.clear()
            customQueueIds.clear()
            currentQueueIndex = -1
            currentTrack = null
            isPlayingFromUserQueue = false
            activePlaylistId = null
            return false
        }

        userQueue = persistedUserQueue.toMutableList()
        contextQueue = persistedContextQueue.toMutableList()
        originalQueue = persistedOriginalQueue.ifEmpty { persistedContextQueue }.toMutableList()
        activePlaylistId = persistedActivePlaylistId
        customQueueIds.clear()
        customQueueIds.addAll(userQueue.map { it.id })

        val resolvedIndex = when {
            persistedIndex in contextQueue.indices &&
                (persistedCurrentTrackId == null || contextQueue[persistedIndex].id == persistedCurrentTrackId) -> {
                persistedIndex
            }
            persistedCurrentTrackId != null -> {
                val found = contextQueue.indexOfFirst { it.id == persistedCurrentTrackId }
                when {
                    found >= 0 -> found
                    persistedIndex in contextQueue.indices -> persistedIndex
                    contextQueue.isNotEmpty() -> 0
                    else -> -1
                }
            }
            persistedIndex in contextQueue.indices -> persistedIndex
            contextQueue.isNotEmpty() -> 0
            else -> -1
        }

        currentQueueIndex = resolvedIndex
        currentTrack = if (resolvedIndex in contextQueue.indices) contextQueue[resolvedIndex] else null
        isPlayingFromUserQueue = false
        return true
    }

    fun loadTrack(
        track: Track,
        queue: List<Track>,
        startIndex: Int = -1,
        playlistId: String? = null
    ) {
        pendingNextCycleQueue = null
        userQueue.clear()
        customQueueIds.clear()
        isPlayingFromUserQueue = false
        activePlaylistId = playlistId

        val baseQueue = if (queue.isNotEmpty()) queue else listOf(track)
        originalQueue = baseQueue.toMutableList()
        contextQueue = baseQueue.toMutableList()

        var targetIndex = if (startIndex in contextQueue.indices) {
            startIndex
        } else {
            contextQueue.indexOfFirst { it.id == track.id }.takeIf { it != -1 } ?: 0
        }

        if (isShuffled && contextQueue.size > 1) {
            val anchorInContext = if (contextQueue.getOrNull(targetIndex)?.id == track.id) {
                targetIndex
            } else {
                contextQueue.indexOfFirst { it.id == track.id }
            }
            val others = if (anchorInContext in contextQueue.indices) {
                contextQueue.filterIndexed { idx, _ -> idx != anchorInContext }.shuffled(random)
            } else {
                contextQueue.shuffled(random)
            }
            contextQueue = (listOf(track) + others).toMutableList()
            targetIndex = 0
        }

        currentQueueIndex = targetIndex
        currentTrack = track
    }

    fun shufflePlay(tracks: List<Track>, playlistId: String? = null): Track? {
        if (tracks.isEmpty()) return null
        pendingNextCycleQueue = null
        userQueue.clear()
        customQueueIds.clear()
        isPlayingFromUserQueue = false
        isShuffled = true
        activePlaylistId = playlistId
        originalQueue = tracks.toMutableList()
        contextQueue = tracks.shuffled(random).toMutableList()
        currentQueueIndex = 0
        val first = contextQueue[0]
        currentTrack = first
        return first
    }

    fun setRepeatMode(mode: RepeatMode) {
        if (repeatMode != mode) {
            repeatMode = mode
            pendingNextCycleQueue = null
        }
    }

    fun toggleShuffle(): Boolean {
        pendingNextCycleQueue = null
        val newShuffle = !isShuffled
        isShuffled = newShuffle
        val active = currentTrack

        if (newShuffle) {
            originalQueue = contextQueue.toMutableList()
            if (!isPlayingFromUserQueue && active != null && contextQueue.isNotEmpty()) {
                val matchIdx = if (currentQueueIndex in contextQueue.indices && contextQueue[currentQueueIndex].id == active.id) {
                    currentQueueIndex
                } else {
                    contextQueue.indexOfFirst { it.id == active.id }
                }
                if (matchIdx in contextQueue.indices) {
                    val pinned = contextQueue[matchIdx]
                    val others = contextQueue.filterIndexed { idx, _ -> idx != matchIdx }.shuffled(random)
                    contextQueue = (listOf(pinned) + others).toMutableList()
                    currentQueueIndex = 0
                } else {
                    // Never delete an unrelated context track or inject a non-context track into contextQueue
                    contextQueue = contextQueue.shuffled(random).toMutableList()
                    currentQueueIndex = -1
                }
            } else {
                contextQueue = contextQueue.shuffled(random).toMutableList()
                currentQueueIndex = -1
            }
        } else {
            val anchorContextTrack = if (!isPlayingFromUserQueue) active else contextQueue.getOrNull(currentQueueIndex)
            if (originalQueue.isNotEmpty()) {
                contextQueue = originalQueue.toMutableList()
                originalQueue.clear()
                currentQueueIndex = if (anchorContextTrack != null) {
                    val restoredIdx = contextQueue.indexOfFirst { it.id == anchorContextTrack.id }
                    if (restoredIdx >= 0) {
                        restoredIdx
                    } else if (isPlayingFromUserQueue) {
                        -1
                    } else {
                        0
                    }
                } else {
                    if (isPlayingFromUserQueue || contextQueue.isEmpty()) -1 else 0
                }
            }
        }
        return newShuffle
    }

    fun reshuffleUpcoming() {
        pendingNextCycleQueue = null
        val currIdx = resolveCurrentContextIndexForReorder()
        if (currIdx in 0 until contextQueue.lastIndex) {
            val head = contextQueue.take(currIdx + 1)
            val upcoming = contextQueue.drop(currIdx + 1).shuffled(random)
            contextQueue = (head + upcoming).toMutableList()
            currentQueueIndex = currIdx
        } else if (contextQueue.size > 1 && currIdx < 0) {
            contextQueue = contextQueue.shuffled(random).toMutableList()
        }
    }

    fun peekNext(): Track? {
        if (repeatMode == RepeatMode.ONE) {
            return currentTrack
        }
        if (userQueue.isNotEmpty()) {
            return userQueue[0]
        }
        if (contextQueue.isEmpty()) return null

        val nextIdx = currentQueueIndex + 1
        if (nextIdx < contextQueue.size) {
            return contextQueue[nextIdx]
        }
        if (repeatMode == RepeatMode.ALL) {
            if (isShuffled && contextQueue.size > 1) {
                val prepared = pendingNextCycleQueue ?: buildReshuffledCycle(excludingFirstId = currentTrack?.id).also {
                    pendingNextCycleQueue = it
                }
                return prepared[0]
            }
            return contextQueue[0]
        }
        return null
    }

    /**
     * Advances state on automatic gapless/end transition or explicit [advanceNext].
     * When [isUserInitiated] is true and [repeatMode] is [RepeatMode.ONE], shifts to [RepeatMode.ALL]
     * matching Prism desktop behavior.
     */
    fun advanceNext(isUserInitiated: Boolean): Track? {
        if (repeatMode == RepeatMode.ONE) {
            if (isUserInitiated) {
                repeatMode = RepeatMode.ALL
                pendingNextCycleQueue = null
            } else {
                return currentTrack
            }
        }

        if (userQueue.isNotEmpty()) {
            val nextUserTrack = userQueue.removeAt(0)
            if (userQueue.none { it.id == nextUserTrack.id }) {
                customQueueIds.remove(nextUserTrack.id)
            }
            currentTrack = nextUserTrack
            isPlayingFromUserQueue = true
            return nextUserTrack
        }

        if (contextQueue.isEmpty()) return null

        val effectiveRepeat = repeatMode
        val nextIdx = currentQueueIndex + 1
        return if (nextIdx < contextQueue.size) {
            pendingNextCycleQueue = null
            currentQueueIndex = nextIdx
            val next = contextQueue[nextIdx]
            currentTrack = next
            isPlayingFromUserQueue = false
            next
        } else if (effectiveRepeat == RepeatMode.ALL) {
            if (isShuffled && contextQueue.size > 1) {
                val nextCycle = pendingNextCycleQueue ?: buildReshuffledCycle(excludingFirstId = currentTrack?.id)
                pendingNextCycleQueue = null
                contextQueue = nextCycle
            }
            currentQueueIndex = 0
            val next = contextQueue[0]
            currentTrack = next
            isPlayingFromUserQueue = false
            next
        } else {
            null
        }
    }

    fun moveToPrevious(): Track? {
        pendingNextCycleQueue = null
        if (repeatMode == RepeatMode.ONE) {
            repeatMode = RepeatMode.ALL
        }
        if (contextQueue.isEmpty()) {
            return if (isPlayingFromUserQueue) currentTrack else null
        }
        if (isPlayingFromUserQueue) {
            val resumeIdx = if (currentQueueIndex in contextQueue.indices) currentQueueIndex else contextQueue.lastIndex
            currentQueueIndex = resumeIdx
            isPlayingFromUserQueue = false
            val target = contextQueue[resumeIdx]
            currentTrack = target
            return target
        }
        val prevIdx = if (currentQueueIndex > 0) currentQueueIndex - 1 else contextQueue.lastIndex
        currentQueueIndex = prevIdx
        isPlayingFromUserQueue = false
        val prev = contextQueue[prevIdx]
        currentTrack = prev
        return prev
    }

    fun playQueueIndex(index: Int): Track? {
        if (index !in contextQueue.indices) return null
        pendingNextCycleQueue = null
        currentQueueIndex = index
        isPlayingFromUserQueue = false
        val track = contextQueue[index]
        currentTrack = track
        return track
    }

    fun playUserQueueIndex(index: Int): Track? {
        if (index !in userQueue.indices) return null
        val track = userQueue.removeAt(index)
        if (userQueue.none { it.id == track.id }) {
            customQueueIds.remove(track.id)
        }
        isPlayingFromUserQueue = true
        currentTrack = track
        return track
    }

    fun addToQueue(track: Track) {
        userQueue.add(track)
        customQueueIds.add(track.id)
    }

    fun playNext(track: Track) {
        userQueue.add(0, track)
        customQueueIds.add(track.id)
    }

    fun removeFromUserQueue(index: Int): Boolean {
        if (index !in userQueue.indices) return false
        val removed = userQueue.removeAt(index)
        if (userQueue.none { it.id == removed.id }) {
            customQueueIds.remove(removed.id)
        }
        return true
    }

    fun removeFromQueue(index: Int): Boolean {
        if (index !in contextQueue.indices) return false
        pendingNextCycleQueue = null
        val removed = contextQueue.removeAt(index)
        originalQueue.remove(removed)
        if (index < currentQueueIndex) {
            currentQueueIndex = (currentQueueIndex - 1).coerceAtLeast(0)
        } else if (index == currentQueueIndex) {
            currentQueueIndex = currentQueueIndex.coerceAtMost(contextQueue.lastIndex)
        }
        return true
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in contextQueue.indices || toIndex !in contextQueue.indices || fromIndex == toIndex) {
            return false
        }
        pendingNextCycleQueue = null
        val item = contextQueue.removeAt(fromIndex)
        contextQueue.add(toIndex, item)
        if (currentQueueIndex == fromIndex) {
            currentQueueIndex = toIndex
        } else if (fromIndex < currentQueueIndex && toIndex >= currentQueueIndex) {
            currentQueueIndex -= 1
        } else if (fromIndex > currentQueueIndex && toIndex <= currentQueueIndex) {
            currentQueueIndex += 1
        }
        return true
    }

    fun reorderUserQueue(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in userQueue.indices || toIndex !in userQueue.indices || fromIndex == toIndex) {
            return false
        }
        val item = userQueue.removeAt(fromIndex)
        userQueue.add(toIndex, item)
        return true
    }

    fun reorderContextQueue(fromOffset: Int, toOffset: Int): Boolean {
        if (fromOffset < 0 || toOffset < 0) return false
        val base = if (currentQueueIndex in contextQueue.indices) currentQueueIndex + 1 else 0
        val fromIndex = base + fromOffset
        val toIndex = base + toOffset
        if (fromIndex !in contextQueue.indices || toIndex !in contextQueue.indices || fromIndex == toIndex) {
            return false
        }
        pendingNextCycleQueue = null
        val item = contextQueue.removeAt(fromIndex)
        contextQueue.add(toIndex, item)
        return true
    }

    fun addTrackToActivePlaylist(track: Track, playlistId: String): Boolean {
        if (activePlaylistId != playlistId) return false
        pendingNextCycleQueue = null
        if (isShuffled) {
            val minIdx = (currentQueueIndex + 1).coerceAtMost(contextQueue.size)
            val insertIdx = if (minIdx < contextQueue.size) {
                minIdx + (0..(contextQueue.size - minIdx)).random(random)
            } else {
                contextQueue.size
            }
            contextQueue.add(insertIdx.coerceIn(0, contextQueue.size), track)
        } else {
            contextQueue.add(track)
        }
        originalQueue.add(track)
        return true
    }

    fun clearQueue() {
        pendingNextCycleQueue = null
        userQueue.clear()
        contextQueue.clear()
        originalQueue.clear()
        customQueueIds.clear()
        currentQueueIndex = -1
        currentTrack = null
        isPlayingFromUserQueue = false
        activePlaylistId = null
    }

    /**
     * Reconciles remote queue state (e.g. from Prism Desktop, which slices outgoing state updates
     * to 100 tracks in `p2pSync.ts`) without clobbering a larger local superset queue or leaving
     * [currentQueueIndex] at -1 when [currentTrack] falls outside a remote slice.
     */
    fun syncFromRemote(
        currentTrack: Track?,
        queue: List<Track>,
        userQueue: List<Track>,
        remoteIsShuffled: Boolean? = null,
        remoteRepeatMode: RepeatMode? = null
    ) {
        if (currentTrack == null && queue.isEmpty()) return
        pendingNextCycleQueue = null

        val keepLocalSuperset = queue.isNotEmpty() &&
            isContiguousSublist(contextQueue, queue) &&
            (currentTrack == null || findTrackIndex(contextQueue, currentTrack) >= 0)

        if (!keepLocalSuperset) {
            val updatedQueue = queue.toMutableList()
            if (currentTrack != null && findTrackIndex(updatedQueue, currentTrack) < 0) {
                updatedQueue.add(0, currentTrack)
            }
            contextQueue = updatedQueue
            if (remoteIsShuffled != true || originalQueue.isEmpty()) {
                originalQueue = updatedQueue.toMutableList()
            }
        }

        this.userQueue = userQueue.toMutableList()
        customQueueIds.clear()
        customQueueIds.addAll(userQueue.map { it.id })

        if (remoteIsShuffled != null) {
            isShuffled = remoteIsShuffled
        }
        if (remoteRepeatMode != null) {
            repeatMode = remoteRepeatMode
        }

        this.currentTrack = currentTrack
        if (currentTrack != null) {
            val idx = findTrackIndex(contextQueue, currentTrack)
            currentQueueIndex = idx
            isPlayingFromUserQueue = idx < 0
        } else {
            currentQueueIndex = -1
            isPlayingFromUserQueue = false
        }
    }

    fun handoffFromRemote(
        track: Track,
        queue: List<Track>,
        userQueue: List<Track> = emptyList(),
        remoteIsShuffled: Boolean? = null,
        remoteRepeatMode: RepeatMode? = null
    ): Int {
        syncFromRemote(
            currentTrack = track,
            queue = if (queue.isNotEmpty()) queue else listOf(track),
            userQueue = userQueue,
            remoteIsShuffled = remoteIsShuffled,
            remoteRepeatMode = remoteRepeatMode
        )
        return currentQueueIndex.coerceAtLeast(0)
    }

    fun hasMoreAfterEnded(): Boolean {
        if (userQueue.isNotEmpty()) return true
        if (repeatMode == RepeatMode.ONE) return currentTrack != null
        if (contextQueue.isEmpty()) return false
        return currentQueueIndex + 1 < contextQueue.size || repeatMode == RepeatMode.ALL
    }

    private fun resolveCurrentContextIndexForReorder(): Int {
        if (isPlayingFromUserQueue) {
            return if (currentQueueIndex in contextQueue.indices) currentQueueIndex else -1
        }
        if (currentQueueIndex in contextQueue.indices) return currentQueueIndex
        val active = currentTrack ?: return -1
        return findTrackIndex(contextQueue, active)
    }

    private fun buildReshuffledCycle(excludingFirstId: String?): MutableList<Track> {
        val candidate = contextQueue.shuffled(random).toMutableList()
        if (candidate.size > 1 && excludingFirstId != null && candidate[0].id == excludingFirstId) {
            val swapIdx = (1 until candidate.size).random(random)
            val tmp = candidate[0]
            candidate[0] = candidate[swapIdx]
            candidate[swapIdx] = tmp
        }
        return candidate
    }

    private fun isContiguousSublist(existing: List<Track>, incoming: List<Track>): Boolean {
        if (incoming.isEmpty() || existing.size <= incoming.size) return false
        val first = incoming[0]
        val maxStart = existing.size - incoming.size
        for (start in 0..maxStart) {
            if (!tracksMatch(existing[start], first)) continue
            var matches = true
            for (offset in 1 until incoming.size) {
                if (!tracksMatch(existing[start + offset], incoming[offset])) {
                    matches = false
                    break
                }
            }
            if (matches) return true
        }
        return false
    }

    private fun findTrackIndex(list: List<Track>, target: Track): Int {
        val exactId = list.indexOfFirst { it.id == target.id }
        if (exactId >= 0) return exactId
        return list.indexOfFirst { tracksMatch(it, target) }
    }

    private fun tracksMatch(a: Track, b: Track): Boolean {
        if (a.id == b.id) return true
        val fileA = (a.filePath ?: a.uri).substringAfterLast('/').substringAfterLast('\\')
        val fileB = (b.filePath ?: b.uri).substringAfterLast('/').substringAfterLast('\\')
        if (fileA.isNotBlank() && fileB.isNotBlank() && fileA.equals(fileB, ignoreCase = true)) {
            return true
        }
        return a.title.isNotBlank() &&
            a.title.equals(b.title, ignoreCase = true) &&
            a.artist.equals(b.artist, ignoreCase = true)
    }
}
