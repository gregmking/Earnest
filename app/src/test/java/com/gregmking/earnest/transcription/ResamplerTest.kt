package com.gregmking.earnest.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ResamplerTest {
    private fun tone(hz: Double, rate: Int, seconds: Double) = FloatArray((rate * seconds).toInt()) { sin(2 * PI * hz * it / rate).toFloat() }

    @Test fun `48 kHz becomes 16 kHz, the same in chunks as all at once`() {
        val input = tone(440.0, 48_000, 1.0)
        val whole = Resampler(48_000, 16_000).process(input)
        val chunked = Resampler(48_000, 16_000).let { r -> input.toList().chunked(1_234).flatMap { r.process(it.toFloatArray()).toList() } }
        assertTrue(abs(whole.size - 16_000) <= 2)
        assertEquals(whole.size, chunked.size)
        whole.indices.forEach { assertEquals(whole[it], chunked[it], 1e-5f) }
    }

    @Test fun `speech frequencies come through`() {
        val out = Resampler(44_100, 16_000).process(tone(300.0, 44_100, 1.0))
        // A 300 Hz tone, now at 16 kHz: compare it with the ideal, past the first few samples.
        val expected = tone(300.0, 16_000, 1.0)
        var error = 0.0
        for (i in 100 until out.size - 100) error += abs(out[i] - expected[i])
        assertTrue("mean error ${error / out.size}", error / out.size < 0.08)
    }

    @Test fun `the same rate passes straight through`() {
        val input = tone(200.0, 16_000, 0.1)
        assertEquals(input.toList(), Resampler(16_000, 16_000).process(input).toList())
    }
}
