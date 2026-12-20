package com.gregmking.earnest.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Software speech enhancement processor ("Enhance dialogue"):
 * 1. Gentle 85 Hz high-pass filter to reduce mic rumble, plosives, and road/AC hum.
 * 2. +3.5 dB vocal presence peaking EQ around 2.4 kHz for consonant clarity.
 * 3. Smooth multi-channel linked dynamic range compressor + noise-gated makeup gain + soft limiter
 *    so quiet hosts/guests are lifted cleanly while loud moments never clip or pump.
 *
 * Uses a 25 ms crossfade when toggled so switching Enhance dialogue on or off mid-sentence is
 * completely click-free with zero playback interruption.
 */
@UnstableApi
class EnhanceDialogueProcessor : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = false

    private var channels = 0
    private var sampleRate = 0

    // 1st-order high-pass state per channel
    private var hpAlpha = 0f
    private var hpPrevIn = FloatArray(0)
    private var hpPrevOut = FloatArray(0)

    // 2nd-order RBJ peaking EQ coefficients & state per channel
    private var eqB0 = 1f
    private var eqB1 = 0f
    private var eqB2 = 0f
    private var eqA1 = 0f
    private var eqA2 = 0f
    private var eqX1 = FloatArray(0)
    private var eqX2 = FloatArray(0)
    private var eqY1 = FloatArray(0)
    private var eqY2 = FloatArray(0)

    // Compressor & crossfade state
    private var attackCoeff = 0f
    private var releaseCoeff = 0f
    private var envelope = 0f
    private var wetMix = 0f
    private var mixStep = 0f
    // Per-frame scratch, kept so the audio thread doesn't allocate on every buffer.
    private var dryFrame = FloatArray(0)
    private var wetFrame = FloatArray(0)
    private var gain = 1f
    private var framesUntilGain = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        // Anything else passes by untouched (inactive) rather than failing playback.
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount <= 0) {
            return AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        recomputeCoefficients()
        resetFilterState()
        wetMix = if (enabled) 1f else 0f
        return inputAudioFormat
    }

    private fun recomputeCoefficients() {
        val sr = sampleRate.toDouble().coerceAtLeast(8000.0)

        // 1st-order high-pass at 85 Hz
        val rc = 1.0 / (2.0 * PI * HP_CUTOFF_HZ)
        val dt = 1.0 / sr
        hpAlpha = (rc / (rc + dt)).toFloat()

        // RBJ peaking EQ for vocal presence (+3.5 dB around 2.4 kHz, clamped safely below Nyquist)
        val fc = min(PRESENCE_FREQ_HZ, sr * 0.4)
        val a = 10.0.pow(PRESENCE_GAIN_DB / 40.0)
        val w0 = 2.0 * PI * fc / sr
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * PRESENCE_Q)
        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW0
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha / a
        eqB0 = (b0 / a0).toFloat()
        eqB1 = (b1 / a0).toFloat()
        eqB2 = (b2 / a0).toFloat()
        eqA1 = (a1 / a0).toFloat()
        eqA2 = (a2 / a0).toFloat()

        // Linked envelope detector (10 ms attack, 160 ms release)
        attackCoeff = exp(-1.0 / (ATTACK_SECONDS * sr)).toFloat()
        releaseCoeff = exp(-1.0 / (RELEASE_SECONDS * sr)).toFloat()

        // Smooth 25 ms crossfade when toggled live
        mixStep = (1.0 / (CROSSFADE_SECONDS * sr)).toFloat()
    }

    private fun resetFilterState() {
        hpPrevIn = FloatArray(channels)
        hpPrevOut = FloatArray(channels)
        eqX1 = FloatArray(channels)
        eqX2 = FloatArray(channels)
        eqY1 = FloatArray(channels)
        eqY2 = FloatArray(channels)
        dryFrame = FloatArray(channels)
        wetFrame = FloatArray(channels)
        envelope = 0f
        gain = 1f
        framesUntilGain = 0
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        resetFilterState()
        wetMix = if (enabled) 1f else 0f
    }

    override fun onReset() {
        channels = 0
        sampleRate = 0
        resetFilterState()
        wetMix = 0f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val targetEnabled = enabled
        // Fast zero-overhead passthrough when disabled and crossfade has finished.
        if (!targetEnabled && wetMix <= 0f) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        // Coming back on after a while off: the filters' memory is stale, so start them clean.
        if (wetMix <= 0f) resetFilterState()

        val chCount = channels

        val frameBytes = chCount * 2
        val frameCount = remaining / frameBytes
        if (frameCount == 0) return

        val out = replaceOutputBuffer(frameCount * frameBytes)
        val dryFrame = dryFrame
        val wetFrame = wetFrame

        for (f in 0 until frameCount) {
            // Smoothly ramp wetMix toward target to avoid toggle clicks.
            wetMix = if (targetEnabled) {
                min(1f, wetMix + mixStep)
            } else {
                max(0f, wetMix - mixStep)
            }

            var frameSqSum = 0f
            for (ch in 0 until chCount) {
                val sample = inputBuffer.getShort() * INV_SHORT_MAX
                dryFrame[ch] = sample

                // Stage 1: 85 Hz high-pass
                val hp = hpAlpha * (hpPrevOut[ch] + sample - hpPrevIn[ch])
                hpPrevIn[ch] = sample
                hpPrevOut[ch] = hp

                // Stage 2: 2.4 kHz vocal presence peaking EQ (Direct Form I)
                val eq = eqB0 * hp + eqB1 * eqX1[ch] + eqB2 * eqX2[ch] - eqA1 * eqY1[ch] - eqA2 * eqY2[ch]
                eqX2[ch] = eqX1[ch]
                eqX1[ch] = hp
                eqY2[ch] = eqY1[ch]
                eqY1[ch] = eq

                wetFrame[ch] = eq
                frameSqSum += eq * eq
            }

            // Stage 3: Linked RMS envelope + compressor + noise-gated makeup gain
            val frameRms = sqrt(frameSqSum / chCount)
            val coeff = if (frameRms > envelope) attackCoeff else releaseCoeff
            envelope = coeff * envelope + (1f - coeff) * frameRms

            // The gain curve (a log and a power) moves slowly, so it's worked out every few frames.
            if (framesUntilGain-- <= 0) {
                gain = computeGain(envelope)
                framesUntilGain = GAIN_INTERVAL_FRAMES - 1
            }
            val mix = wetMix
            val dryWeight = 1f - mix

            for (ch in 0 until chCount) {
                val processed = softLimit(wetFrame[ch] * gain)
                val blended = dryWeight * dryFrame[ch] + mix * processed
                val quantized = (blended * SHORT_MAX).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.putShort(quantized.toShort())
            }
        }
        out.flip()
    }

    private fun computeGain(env: Float): Float {
        if (env < NOISE_FLOOR_LINEAR) return 1f
        val envDb = (20.0 * ln(env.toDouble()) / LN_10).toFloat()

        // Compression above threshold (-20 dBFS, 3:1 ratio)
        val compressedDb = if (envDb > THRESHOLD_DB) {
            THRESHOLD_DB + (envDb - THRESHOLD_DB) / RATIO
        } else {
            envDb
        }
        val gainReductionDb = compressedDb - envDb // <= 0

        // Smoothly taper makeup gain between -50 dBFS and -38 dBFS so room noise isn't lifted.
        val gateFactor = ((envDb - GATE_LOW_DB) / (GATE_HIGH_DB - GATE_LOW_DB)).coerceIn(0f, 1f)
        val totalGainDb = gainReductionDb + MAKEUP_GAIN_DB * gateFactor
        return 10.0.pow(totalGainDb / 20.0).toFloat()
    }

    /** Soft-knee ceiling starting at 0.85 so loud bursts saturate musically instead of hard-clipping. */
    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= LIMIT_KNEE) return x
        val excess = ax - LIMIT_KNEE
        val headroom = LIMIT_CEILING - LIMIT_KNEE
        val compressed = LIMIT_KNEE + headroom * (excess / (excess + headroom))
        return if (x >= 0f) compressed else -compressed
    }

    private companion object {
        const val INV_SHORT_MAX = 1f / 32768f
        const val SHORT_MAX = 32767f
        val LN_10 = ln(10.0)

        const val HP_CUTOFF_HZ = 85.0
        const val PRESENCE_FREQ_HZ = 2400.0
        const val PRESENCE_Q = 0.85
        const val PRESENCE_GAIN_DB = 3.5

        const val ATTACK_SECONDS = 0.010
        const val RELEASE_SECONDS = 0.160
        const val CROSSFADE_SECONDS = 0.025

        const val THRESHOLD_DB = -20f
        const val RATIO = 3.0f
        const val MAKEUP_GAIN_DB = 5.0f
        const val NOISE_FLOOR_LINEAR = 0.0005f
        const val GATE_LOW_DB = -50f
        const val GATE_HIGH_DB = -38f

        const val LIMIT_KNEE = 0.85f
        const val LIMIT_CEILING = 0.97f

        /** About 0.3 ms at 48 kHz: far quicker than the 10 ms attack. */
        const val GAIN_INTERVAL_FRAMES = 16
    }
}
