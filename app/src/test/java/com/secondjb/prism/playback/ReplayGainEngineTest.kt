package com.secondjb.prism.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.audio.AudioSink
import com.secondjb.prism.core.metadata.ReplayGainTags
import com.secondjb.prism.core.playback.PcmGainScaler
import com.secondjb.prism.core.playback.ReplayGainAudioSink
import com.secondjb.prism.core.playback.ReplayGainCalculator
import com.secondjb.prism.core.playback.ReplayGainMode
import com.secondjb.prism.core.playback.ReplayGainRegistry
import com.secondjb.prism.domain.model.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class ReplayGainEngineTest {

    @Before
    fun setUp() {
        ReplayGainRegistry.clear()
    }

    @After
    fun tearDown() {
        ReplayGainRegistry.clear()
    }

    @Test
    fun testReplayGainModeParsingAndResolveDb() {
        assertEquals(ReplayGainMode.TRACK, ReplayGainMode.fromString("track"))
        assertEquals(ReplayGainMode.ALBUM, ReplayGainMode.fromString("album"))
        assertEquals(ReplayGainMode.OFF, ReplayGainMode.fromString("off"))
        assertEquals(ReplayGainMode.OFF, ReplayGainMode.fromString("disabled"))
        assertEquals(ReplayGainMode.TRACK, ReplayGainMode.fromString(null))

        val tags = ReplayGainTags(
            trackGainDb = -8.2f,
            trackPeak = 0.98f,
            albumGainDb = -5.4f,
            albumPeak = 1.0f
        )

        assertEquals(-8.2f, ReplayGainCalculator.resolveGainDb(tags, ReplayGainMode.TRACK)!!, 0.0001f)
        assertEquals(-5.4f, ReplayGainCalculator.resolveGainDb(tags, ReplayGainMode.ALBUM)!!, 0.0001f)
        assertNull(ReplayGainCalculator.resolveGainDb(tags, ReplayGainMode.OFF))

        // Album fallback to track and untagged -6.5 dB fallback
        val trackOnly = ReplayGainTags(trackGainDb = -4.0f)
        assertEquals(-4.0f, ReplayGainCalculator.resolveGainDb(trackOnly, ReplayGainMode.ALBUM)!!, 0.0001f)
        assertEquals(
            ReplayGainCalculator.UNTAGGED_PREAMP_DB,
            ReplayGainCalculator.resolveGainDb(null, ReplayGainMode.TRACK)!!,
            0.0001f
        )
        assertEquals(
            ReplayGainCalculator.UNTAGGED_PREAMP_DB,
            ReplayGainCalculator.resolveGainDb(ReplayGainTags(), ReplayGainMode.ALBUM)!!,
            0.0001f
        )
    }

    @Test
    fun testComputeLinearGainPeakProtectionAndClamping() {
        // -6.0206 dB -> ~0.5 linear amplitude
        val quietTags = ReplayGainTags(trackGainDb = -6.0206f, trackPeak = 0.9f)
        assertEquals(0.5f, ReplayGainCalculator.computeLinearGain(quietTags, ReplayGainMode.TRACK), 0.001f)

        // Positive gain (+6 dB -> ~1.995) capped by peak ceiling (1 / 0.8 = 1.25)
        val clippingRiskTags = ReplayGainTags(trackGainDb = 6.0f, trackPeak = 0.8f)
        assertEquals(1.25f, ReplayGainCalculator.computeLinearGain(clippingRiskTags, ReplayGainMode.TRACK), 0.0001f)

        // Extreme tags are clamped to [-30 dB, +24 dB]
        assertEquals(
            ReplayGainCalculator.dbToLinear(ReplayGainCalculator.MIN_GAIN_DB),
            ReplayGainCalculator.dbToLinear(-99.0f),
            1e-6f
        )
        assertEquals(
            ReplayGainCalculator.dbToLinear(ReplayGainCalculator.MAX_GAIN_DB),
            ReplayGainCalculator.dbToLinear(45.0f),
            1e-4f
        )
    }

    @Test
    fun testRegistryModeSwitchingAndTrackSeeding() {
        val loudTrack = Track(
            id = "loud",
            uri = "file:///loud.flac",
            title = "Loud",
            artist = "A",
            album = "B",
            durationMs = 1000L,
            replayGainTrackDb = -10.0f,
            replayGainAlbumDb = -7.0f
        )
        ReplayGainRegistry.seedFromTrack(loudTrack)

        ReplayGainRegistry.setMode(ReplayGainMode.TRACK)
        assertEquals(-10.0f, ReplayGainRegistry.getEffectiveGainDb("loud"), 0.001f)
        assertEquals(ReplayGainCalculator.dbToLinear(-10.0f), ReplayGainRegistry.getLinearGain("loud"), 0.0001f)

        // Untagged track uses -6.5 dB fallback when ReplayGain is enabled
        assertEquals(-6.5f, ReplayGainRegistry.getEffectiveGainDb("untagged"), 0.001f)
        assertEquals(ReplayGainCalculator.dbToLinear(-6.5f), ReplayGainRegistry.getLinearGain("untagged"), 0.0001f)

        ReplayGainRegistry.setMode(ReplayGainMode.ALBUM)
        assertEquals(-7.0f, ReplayGainRegistry.getEffectiveGainDb("loud"), 0.001f)

        ReplayGainRegistry.setMode(ReplayGainMode.OFF)
        assertEquals(1.0f, ReplayGainRegistry.getLinearGain("loud"), 0.0001f)
        assertEquals(1.0f, ReplayGainRegistry.getLinearGain("untagged"), 0.0001f)
    }

    @Test
    fun testPcmGainScalerAllSupportedEncodings() {
        val halfGain = 0.5f
        val boostGain = 4.0f

        // 16-bit LE
        val pcm16In = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        pcm16In.putShort(20000).putShort(-10000).flip()
        val pcm16Out = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(PcmGainScaler.scalePcm(pcm16In, pcm16Out, C.ENCODING_PCM_16BIT, halfGain))
        assertEquals(10000, pcm16Out.short.toInt())
        assertEquals(-5000, pcm16Out.short.toInt())

        // 16-bit BE saturation clipping check
        val pcm16BeIn = ByteBuffer.allocateDirect(4).order(ByteOrder.BIG_ENDIAN)
        pcm16BeIn.putShort(12000).putShort(-12000).flip()
        val pcm16BeOut = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(PcmGainScaler.scalePcm(pcm16BeIn, pcm16BeOut, C.ENCODING_PCM_16BIT_BIG_ENDIAN, boostGain))
        val beSample1 = ((pcm16BeOut.get(0).toInt() shl 8) or (pcm16BeOut.get(1).toInt() and 0xFF)).toShort()
        val beSample2 = ((pcm16BeOut.get(2).toInt() shl 8) or (pcm16BeOut.get(3).toInt() and 0xFF)).toShort()
        assertEquals(32767, beSample1.toInt())
        assertEquals(-32768, beSample2.toInt())

        // 24-bit LE
        val pcm24In = ByteBuffer.allocateDirect(6).order(ByteOrder.LITTLE_ENDIAN)
        val raw24Pos = 2_000_000
        val raw24Neg = -1_000_000
        pcm24In.put((raw24Pos and 0xFF).toByte()).put(((raw24Pos shr 8) and 0xFF).toByte()).put(((raw24Pos shr 16) and 0xFF).toByte())
        pcm24In.put((raw24Neg and 0xFF).toByte()).put(((raw24Neg shr 8) and 0xFF).toByte()).put(((raw24Neg shr 16) and 0xFF).toByte())
        pcm24In.flip()
        val pcm24Out = ByteBuffer.allocateDirect(6).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(PcmGainScaler.scalePcm(pcm24In, pcm24Out, C.ENCODING_PCM_24BIT, halfGain))
        val out24Pos = (pcm24Out.get(0).toInt() and 0xFF) or
            ((pcm24Out.get(1).toInt() and 0xFF) shl 8) or
            (pcm24Out.get(2).toInt() shl 16)
        val out24Neg = (pcm24Out.get(3).toInt() and 0xFF) or
            ((pcm24Out.get(4).toInt() and 0xFF) shl 8) or
            (pcm24Out.get(5).toInt() shl 16)
        assertEquals(1_000_000, out24Pos)
        assertEquals(-500_000, out24Neg)

        // 32-bit LE
        val pcm32In = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        pcm32In.putInt(1_000_000_000).putInt(-500_000_000).flip()
        val pcm32Out = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(PcmGainScaler.scalePcm(pcm32In, pcm32Out, C.ENCODING_PCM_32BIT, halfGain))
        assertEquals(500_000_000, pcm32Out.int)
        assertEquals(-250_000_000, pcm32Out.int)

        // 32-bit Float (hi-res pipeline) with NaN sanitize + clamp
        val floatIn = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        floatIn.putFloat(0.8f).putFloat(-0.6f).putFloat(Float.NaN).flip()
        val floatOut = ByteBuffer.allocateDirect(12).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(PcmGainScaler.scalePcm(floatIn, floatOut, C.ENCODING_PCM_FLOAT, 2.0f))
        assertEquals(1.0f, floatOut.float, 1e-5f)
        assertEquals(-1.0f, floatOut.float, 1e-5f)
        assertEquals(0.0f, floatOut.float, 1e-5f)

        // 8-bit unsigned centered at 128
        val pcm8In = ByteBuffer.allocateDirect(2)
        pcm8In.put(228.toByte()).put(28.toByte()).flip()
        val pcm8Out = ByteBuffer.allocateDirect(2)
        assertTrue(PcmGainScaler.scalePcm(pcm8In, pcm8Out, C.ENCODING_PCM_8BIT, halfGain))
        assertEquals(178, pcm8Out.get().toInt() and 0xFF)
        assertEquals(78, pcm8Out.get().toInt() and 0xFF)
    }

    @Test
    fun testReplayGainAudioSinkScalesWithoutDoubleScalingOnRetry() {
        val delegate = RecordingFakeAudioSink()
        val sink = ReplayGainAudioSink(delegate)
        ReplayGainRegistry.setMode(ReplayGainMode.TRACK)
        ReplayGainRegistry.putTags("track-quiet", ReplayGainTags(trackGainDb = -6.0206f)) // ~0.5x
        ReplayGainRegistry.putTags("track-unity", ReplayGainTags(trackGainDb = 0.0f)) // 1.0x pass-through

        sink.configure(
            Format.Builder()
                .setPcmEncoding(C.ENCODING_PCM_FLOAT)
                .setSampleRate(96000)
                .setChannelCount(2)
                .build(),
            0,
            null
        )

        // 1. Scale active track (~0.5x), simulating backpressure on first handleBuffer call
        sink.setActiveTrackId("track-quiet")
        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        input.putFloat(0.8f).putFloat(-0.4f).flip()

        delegate.shouldRejectNext = true
        assertFalse(sink.handleBuffer(input, 0L, 1))
        assertEquals(0, input.position())

        // Even if trackId updates before retry completes, pending buffer must not be scaled twice!
        sink.setActiveTrackId("track-unity")
        delegate.shouldRejectNext = false
        assertTrue(sink.handleBuffer(input, 0L, 1))
        assertEquals(input.limit(), input.position())

        val rendered = delegate.consumedBuffers.last()
        assertTrue(abs(rendered.float - 0.4f) < 0.002f)
        assertTrue(abs(rendered.float + 0.2f) < 0.002f)

        // 2. Subsequent buffer on unity track (0 dB -> 1.0x) passes through unscaled
        val unityInput = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        unityInput.putFloat(0.75f).putFloat(-0.25f).flip()
        assertTrue(sink.handleBuffer(unityInput, 1000L, 1))
        val unityRendered = delegate.consumedBuffers.last()
        assertEquals(0.75f, unityRendered.float, 1e-5f)
        assertEquals(-0.25f, unityRendered.float, 1e-5f)
    }

    private class RecordingFakeAudioSink : AudioSink {
        var shouldRejectNext = false
        val consumedBuffers = mutableListOf<ByteBuffer>()

        override fun setListener(listener: AudioSink.Listener) {}
        override fun supportsFormat(format: Format): Boolean = true
        override fun getFormatSupport(format: Format): Int = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        override fun getCurrentPositionUs(sourceEnded: Boolean): Long = 0L
        override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {}
        override fun play() {}
        override fun handleDiscontinuity() {}

        override fun handleBuffer(
            buffer: ByteBuffer,
            presentationTimeUs: Long,
            encodedAccessUnitCount: Int
        ): Boolean {
            if (shouldRejectNext) return false
            val copy = ByteBuffer.allocate(buffer.remaining()).order(buffer.order())
            copy.put(buffer.duplicate())
            copy.flip()
            consumedBuffers.add(copy)
            buffer.position(buffer.limit())
            return true
        }

        override fun playToEndOfStream() {}
        override fun isEnded(): Boolean = false
        override fun hasPendingData(): Boolean = false
        override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {}
        override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT
        override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {}
        override fun getSkipSilenceEnabled(): Boolean = false
        override fun setAudioAttributes(audioAttributes: AudioAttributes) {}
        override fun getAudioAttributes(): AudioAttributes? = null
        override fun setAudioSessionId(audioSessionId: Int) {}
        override fun setAuxEffectInfo(auxEffectInfo: androidx.media3.common.AuxEffectInfo) {}
        override fun enableTunnelingV21() {}
        override fun disableTunneling() {}
        override fun setVolume(volume: Float) {}
        override fun pause() {}
        override fun flush() {}
        override fun reset() {}
    }
}
