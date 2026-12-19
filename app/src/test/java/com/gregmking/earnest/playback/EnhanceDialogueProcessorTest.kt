package com.gregmking.earnest.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class EnhanceDialogueProcessorTest {

    @Test fun `passthrough is bit-exact when disabled`() {
        val processor = EnhanceDialogueProcessor().apply { enabled = false }
        processor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val input = sineSamples(frames = 2048, channels = 2, sampleRate = 48_000, freqHz = 1000.0, amplitude = 0.25)
        val output = process(processor, input)
        assertArrayEquals(input, output)
    }

    @Test fun `boosts quiet dialogue cleanly when enabled`() {
        val processor = EnhanceDialogueProcessor().apply { enabled = true }
        processor.configure(AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

        // Quiet vocal frequency (~1.8 kHz at -26 dBFS ≈ 0.05 amplitude)
        val input = sineSamples(frames = 8192, channels = 1, sampleRate = 48_000, freqHz = 1800.0, amplitude = 0.05)
        val output = process(processor, input)

        val inRms = rms(input, start = 2048)
        val outRms = rms(output, start = 2048)
        assertTrue("Expected boosted RMS ($outRms) > input RMS ($inRms)", outRms > inRms * 1.5)
    }

    @Test fun `soft limiter prevents clipping on loud stereo signals`() {
        val processor = EnhanceDialogueProcessor().apply { enabled = true }
        processor.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val input = sineSamples(frames = 8192, channels = 2, sampleRate = 44_100, freqHz = 2200.0, amplitude = 0.95)
        val output = process(processor, input)

        val maxAbs = output.maxOf { abs(it.toInt()) }
        assertTrue("Peak ($maxAbs) should stay safely under hard-clip ceiling", maxAbs < 32_500)
        val outRms = rms(output, start = 2048)
        assertTrue("Output should remain strong and audible ($outRms)", outRms > 0.2)
    }

    @Test fun `noise gate avoids boosting very quiet silence floor`() {
        val processor = EnhanceDialogueProcessor().apply { enabled = true }
        processor.configure(AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

        // -60 dBFS (≈ 0.001 amplitude) room hum
        val input = sineSamples(frames = 4096, channels = 1, sampleRate = 48_000, freqHz = 500.0, amplitude = 0.001)
        val output = process(processor, input)

        val inRms = rms(input, start = 1024)
        val outRms = rms(output, start = 1024)
        assertTrue("Noise floor ($outRms) should not be boosted significantly over input ($inRms)", outRms < inRms * 1.3)
    }

    private fun sineSamples(frames: Int, channels: Int, sampleRate: Int, freqHz: Double, amplitude: Double): ShortArray {
        val out = ShortArray(frames * channels)
        for (f in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * f / sampleRate) * amplitude * 32767.0).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            for (c in 0 until channels) out[f * channels + c] = s
        }
        return out
    }

    private fun process(processor: EnhanceDialogueProcessor, samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        for (s in samples) input.putShort(s)
        input.flip()

        processor.queueInput(input)
        val outBuf = processor.output
        val result = ShortArray(outBuf.remaining() / 2)
        for (i in result.indices) result[i] = outBuf.getShort()
        return result
    }

    private fun rms(samples: ShortArray, start: Int): Double {
        var sum = 0.0
        val count = samples.size - start
        for (i in start until samples.size) {
            val v = samples[i] / 32768.0
            sum += v * v
        }
        return sqrt(sum / count)
    }
}
