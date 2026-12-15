package com.secondjb.prism.core.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import com.secondjb.prism.core.metadata.AudioTagMetadataExtractor
import com.secondjb.prism.core.metadata.ReplayGainTags
import com.secondjb.prism.domain.model.Track
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Supported ReplayGain loudness normalization modes.
 */
enum class ReplayGainMode {
    TRACK,
    ALBUM,
    OFF;

    companion object {
        fun fromString(raw: String?): ReplayGainMode = when (raw?.trim()?.lowercase()) {
            "album" -> ALBUM
            "off", "none", "disabled" -> OFF
            else -> TRACK
        }
    }
}

/**
 * Pure ReplayGain dB-to-linear loudness calculation with untagged preamp fallback
 * and peak anti-clipping protection matching Prism Windows.
 */
object ReplayGainCalculator {
    /**
     * ReplayGain 2.0 targets -18 LUFS while commercial masters average -10 to -12 LUFS.
     * Applying -6.5 dB to untagged tracks prevents sudden loudness spikes next to tagged tracks.
     */
    const val UNTAGGED_PREAMP_DB = -6.5f
    const val MIN_GAIN_DB = -30.0f
    const val MAX_GAIN_DB = 24.0f

    fun resolveGainDb(tags: ReplayGainTags?, mode: ReplayGainMode): Float? {
        if (mode == ReplayGainMode.OFF) return null
        return when (mode) {
            ReplayGainMode.ALBUM -> tags?.albumGainDb ?: tags?.trackGainDb ?: UNTAGGED_PREAMP_DB
            ReplayGainMode.TRACK -> tags?.trackGainDb ?: tags?.albumGainDb ?: UNTAGGED_PREAMP_DB
            ReplayGainMode.OFF -> null
        }
    }

    fun resolvePeak(tags: ReplayGainTags?, mode: ReplayGainMode): Float? {
        if (mode == ReplayGainMode.OFF || tags == null) return null
        return when (mode) {
            ReplayGainMode.ALBUM -> {
                if (tags.albumGainDb != null) tags.albumPeak ?: tags.trackPeak
                else tags.trackPeak ?: tags.albumPeak
            }
            ReplayGainMode.TRACK -> {
                if (tags.trackGainDb != null) tags.trackPeak ?: tags.albumPeak
                else tags.albumPeak ?: tags.trackPeak
            }
            ReplayGainMode.OFF -> null
        }
    }

    fun dbToLinear(db: Float): Float {
        if (!db.isFinite()) return 1.0f
        val clamped = db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        return 10.0.pow(clamped / 20.0).toFloat()
    }

    fun computeLinearGain(tags: ReplayGainTags?, mode: ReplayGainMode): Float {
        val gainDb = resolveGainDb(tags, mode) ?: return 1.0f
        val rawLinear = dbToLinear(gainDb)
        val peak = resolvePeak(tags, mode)
        if (peak != null && peak.isFinite() && peak > 0f) {
            val peakCeiling = 1.0f / peak
            return minOf(rawLinear, peakCeiling)
        }
        return rawLinear
    }
}

/**
 * Thread-safe process-wide registry holding active ReplayGain mode and cached per-track tags,
 * bridging LocalPlaybackEngine/Preferences and ExoPlayer's in-process AudioSink.
 */
object ReplayGainRegistry {
    private const val MAX_CACHE_ENTRIES = 512

    @Volatile
    private var currentMode: ReplayGainMode = ReplayGainMode.TRACK

    private val tagsCache: MutableMap<String, ReplayGainTags> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ReplayGainTags>(MAX_CACHE_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReplayGainTags>?): Boolean {
                return size > MAX_CACHE_ENTRIES
            }
        }
    )

    fun setMode(mode: ReplayGainMode) {
        currentMode = mode
    }

    fun setMode(rawMode: String?) {
        currentMode = ReplayGainMode.fromString(rawMode)
    }

    fun getMode(): ReplayGainMode = currentMode

    fun seedFromTrack(track: Track) {
        val trackTags = ReplayGainTags(
            trackGainDb = track.replayGainTrackDb,
            trackPeak = track.replayGainTrackPeak,
            albumGainDb = track.replayGainAlbumDb,
            albumPeak = track.replayGainAlbumPeak
        )
        if (!trackTags.isEmpty) {
            putTags(track.id, trackTags)
        }
    }

    fun putTags(trackId: String, tags: ReplayGainTags) {
        if (trackId.isNotBlank()) {
            synchronized(tagsCache) {
                tagsCache[trackId] = tags
            }
        }
    }

    fun getCachedTags(trackId: String): ReplayGainTags? {
        return synchronized(tagsCache) { tagsCache[trackId] }
    }

    fun getLinearGain(trackId: String?): Float {
        val mode = currentMode
        if (mode == ReplayGainMode.OFF) return 1.0f
        val tags = if (!trackId.isNullOrBlank()) getCachedTags(trackId) else null
        return ReplayGainCalculator.computeLinearGain(tags, mode)
    }

    fun getEffectiveGainDb(trackId: String?): Float {
        val mode = currentMode
        if (mode == ReplayGainMode.OFF) return 0f
        val tags = if (!trackId.isNullOrBlank()) getCachedTags(trackId) else null
        return ReplayGainCalculator.resolveGainDb(tags, mode) ?: 0f
    }

    fun resolveAndCache(context: Context, track: Track): ReplayGainTags {
        getCachedTags(track.id)?.let { return it }

        val embeddedInModel = ReplayGainTags(
            trackGainDb = track.replayGainTrackDb,
            trackPeak = track.replayGainTrackPeak,
            albumGainDb = track.replayGainAlbumDb,
            albumPeak = track.replayGainAlbumPeak
        )
        if (!embeddedInModel.isEmpty) {
            putTags(track.id, embeddedInModel)
            return embeddedInModel
        }

        val appCtx = context.applicationContext
        var extracted: ReplayGainTags? = null

        val path = track.filePath
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.exists() && file.canRead()) {
                extracted = AudioTagMetadataExtractor.extractReplayGain(file)
            }
        }

        if (extracted == null && track.uri.isNotBlank()) {
            extracted = extractViaUri(appCtx, Uri.parse(track.uri))
        }

        val resolved = extracted ?: ReplayGainTags()
        putTags(track.id, resolved)
        return resolved
    }

    fun resolveAndCacheByUri(context: Context, trackId: String, uri: Uri): ReplayGainTags {
        getCachedTags(trackId)?.let { return it }
        val resolved = extractViaUri(context.applicationContext, uri) ?: ReplayGainTags()
        putTags(trackId, resolved)
        return resolved
    }

    private fun extractViaUri(context: Context, uri: Uri): ReplayGainTags? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val f = File(path)
                if (f.exists() && f.canRead()) {
                    return AudioTagMetadataExtractor.extractReplayGain(f)
                }
            }
        }
        // Prefer ParcelFileDescriptor so seekable MP4/M4A moov-at-end and MP3 APEv2 EOF tags work cleanly.
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val rg = AudioTagMetadataExtractor.extractReplayGainFromChannel(fis.channel)
                    if (rg != null && !rg.isEmpty) return rg
                }
            }
        } catch (_: Exception) {}

        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                AudioTagMetadataExtractor.extractReplayGainFromStream(stream)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        synchronized(tagsCache) {
            tagsCache.clear()
        }
        currentMode = ReplayGainMode.TRACK
    }
}

/**
 * Pure PCM linear gain scaler supporting 8/16/24/32-bit integer and 32-bit float encodings.
 * Reads `[input.position(), input.limit())` without mutating [input] and writes scaled
 * little-endian-ordered bytes into [output] (flipped and ready to consume).
 */
object PcmGainScaler {

    fun isSupportedPcmEncoding(pcmEncoding: Int): Boolean = when (pcmEncoding) {
        C.ENCODING_PCM_8BIT,
        C.ENCODING_PCM_16BIT,
        C.ENCODING_PCM_16BIT_BIG_ENDIAN,
        C.ENCODING_PCM_24BIT,
        C.ENCODING_PCM_24BIT_BIG_ENDIAN,
        C.ENCODING_PCM_32BIT,
        C.ENCODING_PCM_32BIT_BIG_ENDIAN,
        C.ENCODING_PCM_FLOAT -> true
        else -> false
    }

    fun scalePcm(
        input: ByteBuffer,
        output: ByteBuffer,
        pcmEncoding: Int,
        linearGain: Float
    ): Boolean {
        if (!isSupportedPcmEncoding(pcmEncoding)) return false

        val start = input.position()
        val end = input.limit()
        val size = end - start
        if (size <= 0) {
            output.clear()
            output.flip()
            return true
        }

        output.clear()
        output.order(ByteOrder.LITTLE_ENDIAN)

        val gain = if (linearGain.isFinite() && linearGain >= 0f) linearGain else 1.0f

        when (pcmEncoding) {
            C.ENCODING_PCM_8BIT -> {
                for (i in start until end) {
                    val unsigned = input.get(i).toInt() and 0xFF
                    val centered = unsigned - 128
                    val scaled = (centered * gain + 128f).roundToInt().coerceIn(0, 255)
                    output.put(scaled.toByte())
                }
            }
            C.ENCODING_PCM_16BIT -> {
                var i = start
                while (i + 1 < end) {
                    val lo = input.get(i).toInt() and 0xFF
                    val hi = input.get(i + 1).toInt()
                    val sample = (hi shl 8) or lo
                    val scaled = (sample * gain).roundToInt().coerceIn(-32768, 32767)
                    output.put((scaled and 0xFF).toByte())
                    output.put(((scaled shr 8) and 0xFF).toByte())
                    i += 2
                }
            }
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> {
                var i = start
                while (i + 1 < end) {
                    val hi = input.get(i).toInt()
                    val lo = input.get(i + 1).toInt() and 0xFF
                    val sample = (hi shl 8) or lo
                    val scaled = (sample * gain).roundToInt().coerceIn(-32768, 32767)
                    output.put(((scaled shr 8) and 0xFF).toByte())
                    output.put((scaled and 0xFF).toByte())
                    i += 2
                }
            }
            C.ENCODING_PCM_24BIT -> {
                var i = start
                while (i + 2 < end) {
                    val b0 = input.get(i).toInt() and 0xFF
                    val b1 = input.get(i + 1).toInt() and 0xFF
                    val b2 = input.get(i + 2).toInt() // signed MSByte
                    val sample = (b2 shl 16) or (b1 shl 8) or b0
                    val scaled = (sample.toDouble() * gain.toDouble())
                        .roundToInt()
                        .coerceIn(-8388608, 8388607)
                    output.put((scaled and 0xFF).toByte())
                    output.put(((scaled shr 8) and 0xFF).toByte())
                    output.put(((scaled shr 16) and 0xFF).toByte())
                    i += 3
                }
            }
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                var i = start
                while (i + 2 < end) {
                    val b2 = input.get(i).toInt() // signed MSByte
                    val b1 = input.get(i + 1).toInt() and 0xFF
                    val b0 = input.get(i + 2).toInt() and 0xFF
                    val sample = (b2 shl 16) or (b1 shl 8) or b0
                    val scaled = (sample.toDouble() * gain.toDouble())
                        .roundToInt()
                        .coerceIn(-8388608, 8388607)
                    output.put(((scaled shr 16) and 0xFF).toByte())
                    output.put(((scaled shr 8) and 0xFF).toByte())
                    output.put((scaled and 0xFF).toByte())
                    i += 3
                }
            }
            C.ENCODING_PCM_32BIT -> {
                var i = start
                while (i + 3 < end) {
                    val b0 = input.get(i).toInt() and 0xFF
                    val b1 = (input.get(i + 1).toInt() and 0xFF) shl 8
                    val b2 = (input.get(i + 2).toInt() and 0xFF) shl 16
                    val b3 = (input.get(i + 3).toInt() and 0xFF) shl 24
                    val sample = b3 or b2 or b1 or b0
                    val scaled = (sample.toDouble() * gain.toDouble())
                        .roundToLong()
                        .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                        .toInt()
                    output.put((scaled and 0xFF).toByte())
                    output.put(((scaled shr 8) and 0xFF).toByte())
                    output.put(((scaled shr 16) and 0xFF).toByte())
                    output.put(((scaled shr 24) and 0xFF).toByte())
                    i += 4
                }
            }
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> {
                var i = start
                while (i + 3 < end) {
                    val b3 = (input.get(i).toInt() and 0xFF) shl 24
                    val b2 = (input.get(i + 1).toInt() and 0xFF) shl 16
                    val b1 = (input.get(i + 2).toInt() and 0xFF) shl 8
                    val b0 = input.get(i + 3).toInt() and 0xFF
                    val sample = b3 or b2 or b1 or b0
                    val scaled = (sample.toDouble() * gain.toDouble())
                        .roundToLong()
                        .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                        .toInt()
                    output.put(((scaled shr 24) and 0xFF).toByte())
                    output.put(((scaled shr 16) and 0xFF).toByte())
                    output.put(((scaled shr 8) and 0xFF).toByte())
                    output.put((scaled and 0xFF).toByte())
                    i += 4
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                var i = start
                while (i + 3 < end) {
                    val bits = (input.get(i).toInt() and 0xFF) or
                        ((input.get(i + 1).toInt() and 0xFF) shl 8) or
                        ((input.get(i + 2).toInt() and 0xFF) shl 16) or
                        ((input.get(i + 3).toInt() and 0xFF) shl 24)
                    val sample = Float.fromBits(bits)
                    val scaled = if (sample.isFinite()) {
                        (sample * gain).coerceIn(-1.0f, 1.0f)
                    } else {
                        0.0f
                    }
                    val outBits = scaled.toRawBits()
                    output.put((outBits and 0xFF).toByte())
                    output.put(((outBits shr 8) and 0xFF).toByte())
                    output.put(((outBits shr 16) and 0xFF).toByte())
                    output.put(((outBits shr 24) and 0xFF).toByte())
                    i += 4
                }
            }
        }

        output.flip()
        return true
    }
}

/**
 * AudioSink decorator applying per-track ReplayGain scaling ahead of [DefaultAudioSink] so
 * both 16-bit PCM and 24-bit/32-bit float hi-res pipelines receive sample-accurate gain.
 */
@OptIn(UnstableApi::class)
class ReplayGainAudioSink(
    delegate: AudioSink,
    private val gainProvider: (String?) -> Float = { trackId -> ReplayGainRegistry.getLinearGain(trackId) }
) : ForwardingAudioSink(delegate) {

    @Volatile
    var activeTrackId: String? = null
        private set

    private var configuredPcmEncoding: Int = Format.NO_VALUE
    private var scaledBuffer: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.LITTLE_ENDIAN)
    private var pendingOriginalBuffer: ByteBuffer? = null
    private var pendingScaledBuffer: ByteBuffer? = null
    private var passthroughPendingBuffer: ByteBuffer? = null

    fun setActiveTrackId(trackId: String?) {
        activeTrackId = trackId
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        configuredPcmEncoding = inputFormat.pcmEncoding
        pendingOriginalBuffer = null
        pendingScaledBuffer = null
        passthroughPendingBuffer = null
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int
    ): Boolean {
        // Complete any partially consumed scaled or pass-through buffer before evaluating gain again
        if (buffer === pendingOriginalBuffer && pendingScaledBuffer != null) {
            val consumed = super.handleBuffer(pendingScaledBuffer!!, presentationTimeUs, encodedAccessUnitCount)
            if (consumed) {
                buffer.position(buffer.limit())
                pendingOriginalBuffer = null
                pendingScaledBuffer = null
            }
            return consumed
        }
        if (buffer === passthroughPendingBuffer) {
            val consumed = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            if (consumed) {
                passthroughPendingBuffer = null
            }
            return consumed
        }

        val gain = gainProvider(activeTrackId)
        val shouldPassThrough = !buffer.hasRemaining() ||
            !PcmGainScaler.isSupportedPcmEncoding(configuredPcmEncoding) ||
            abs(gain - 1.0f) < 1e-4f

        if (shouldPassThrough) {
            val consumed = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            if (!consumed) {
                passthroughPendingBuffer = buffer
            }
            return consumed
        }

        val needed = buffer.remaining()
        if (scaledBuffer.capacity() < needed) {
            scaledBuffer = ByteBuffer.allocateDirect(needed).order(ByteOrder.LITTLE_ENDIAN)
        }
        val scaled = PcmGainScaler.scalePcm(buffer, scaledBuffer, configuredPcmEncoding, gain)
        if (!scaled) {
            val consumed = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            if (!consumed) {
                passthroughPendingBuffer = buffer
            }
            return consumed
        }

        val consumed = super.handleBuffer(scaledBuffer, presentationTimeUs, encodedAccessUnitCount)
        if (consumed) {
            buffer.position(buffer.limit())
            pendingOriginalBuffer = null
            pendingScaledBuffer = null
        } else {
            pendingOriginalBuffer = buffer
            pendingScaledBuffer = scaledBuffer
        }
        return consumed
    }

    override fun flush() {
        pendingOriginalBuffer = null
        pendingScaledBuffer = null
        passthroughPendingBuffer = null
        super.flush()
    }

    override fun reset() {
        pendingOriginalBuffer = null
        pendingScaledBuffer = null
        passthroughPendingBuffer = null
        configuredPcmEncoding = Format.NO_VALUE
        super.reset()
    }

    override fun release() {
        pendingOriginalBuffer = null
        pendingScaledBuffer = null
        passthroughPendingBuffer = null
        super.release()
    }
}

/**
 * MediaCodecAudioRenderer that updates [ReplayGainAudioSink.setActiveTrackId] at the exact
 * sample-accurate [onProcessedStreamChange] boundary across gapless transitions.
 */
@OptIn(UnstableApi::class)
class PrismMediaCodecAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    private val replayGainAudioSink: ReplayGainAudioSink
) : MediaCodecAudioRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    replayGainAudioSink
) {
    private val period = Timeline.Period()
    private val window = Timeline.Window()
    private val pendingStreamTrackKeys = ArrayDeque<String?>()
    private var currentReadingTrackKey: String? = null

    init {
        experimentalEnableProcessedStreamChangedAtStart()
    }

    override fun onStreamChanged(
        formats: Array<Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId
    ) {
        val trackKey = resolveMediaId(mediaPeriodId)
        currentReadingTrackKey = trackKey
        pendingStreamTrackKeys.addLast(trackKey)
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
    }

    override fun onProcessedStreamChange() {
        super.onProcessedStreamChange()
        if (pendingStreamTrackKeys.isNotEmpty()) {
            val nextKey = pendingStreamTrackKeys.removeFirst()
            replayGainAudioSink.setActiveTrackId(nextKey)
        }
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        super.onPositionReset(positionUs, joining)
        // super.onPositionReset clears pendingOutputStreamChanges, so synchronize active track key
        if (pendingStreamTrackKeys.isNotEmpty()) {
            pendingStreamTrackKeys.clear()
            replayGainAudioSink.setActiveTrackId(currentReadingTrackKey)
        }
    }

    override fun onDisabled() {
        pendingStreamTrackKeys.clear()
        currentReadingTrackKey = null
        super.onDisabled()
    }

    override fun onReset() {
        pendingStreamTrackKeys.clear()
        currentReadingTrackKey = null
        super.onReset()
    }

    private fun resolveMediaId(mediaPeriodId: MediaSource.MediaPeriodId): String? {
        val tl = timeline
        if (tl.isEmpty) return null
        val periodIdx = tl.getIndexOfPeriod(mediaPeriodId.periodUid)
        if (periodIdx == C.INDEX_UNSET) return null
        tl.getPeriod(periodIdx, period)
        tl.getWindow(period.windowIndex, window)
        return window.mediaItem.mediaId.takeIf { it.isNotBlank() }
            ?: window.mediaItem.localConfiguration?.uri?.toString()
    }
}

/**
 * Custom [DefaultRenderersFactory] wiring [ReplayGainAudioSink] and [PrismMediaCodecAudioRenderer].
 */
@OptIn(UnstableApi::class)
class PrismRenderersFactory(
    context: Context,
    private val replayGainAudioSinkHolder: (AudioSink) -> ReplayGainAudioSink = { delegate ->
        ReplayGainAudioSink(delegate)
    }
) : DefaultRenderersFactory(context) {

    @Volatile
    var replayGainAudioSink: ReplayGainAudioSink? = null
        private set

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val delegate = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
        return replayGainAudioSinkHolder(delegate).also { replayGainAudioSink = it }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        audioRendererEventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        val rgSink = audioSink as? ReplayGainAudioSink
        if (rgSink != null) {
            out.add(
                PrismMediaCodecAudioRenderer(
                    context = context,
                    codecAdapterFactory = getCodecAdapterFactory(),
                    mediaCodecSelector = mediaCodecSelector,
                    enableDecoderFallback = enableDecoderFallback,
                    eventHandler = eventHandler,
                    eventListener = audioRendererEventListener,
                    replayGainAudioSink = rgSink
                )
            )
            // Keep extension audio renderers behavior identical by temporarily bypassing primary if needed,
            // or simply return when EXTENSION_RENDERER_MODE_OFF (which is DefaultRenderersFactory's default).
            if (extensionRendererMode != EXTENSION_RENDERER_MODE_OFF) {
                val baseList = ArrayList<Renderer>()
                super.buildAudioRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    audioSink,
                    eventHandler,
                    audioRendererEventListener,
                    baseList
                )
                // Skip the duplicate MediaCodecAudioRenderer at index 0
                if (baseList.size > 1) {
                    out.addAll(baseList.subList(1, baseList.size))
                }
            }
        } else {
            super.buildAudioRenderers(
                context,
                extensionRendererMode,
                mediaCodecSelector,
                enableDecoderFallback,
                audioSink,
                eventHandler,
                audioRendererEventListener,
                out
            )
        }
    }
}
