package com.gregmking.earnest.transcription

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Decodes an audio file with the phone's own decoders and hands it on as 16 kHz mono floats, the
 * form speech models take, a chunk at a time so an hour-long episode never sits in memory.
 */
object AudioDecoder {
    const val SAMPLE_RATE = 16_000

    /** Decodes [file], calling [onSamples] with each chunk and [onProgress] with 0 to 1. */
    suspend fun decode(file: File, onProgress: (Float) -> Unit, onSamples: suspend (FloatArray) -> Unit) {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run { extractor.release(); throw IOException("No audio in the file") }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            var resampler = Resampler(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), SAMPLE_RATE)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var reported = -1
            while (true) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            if (durationUs > 0) {
                                val percent = (extractor.sampleTime * 100 / durationUs).toInt()
                                if (percent != reported) { reported = percent; onProgress((extractor.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f)) }
                            }
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        resampler = Resampler(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), SAMPLE_RATE)
                    }
                    out >= 0 -> {
                        val buffer = codec.getOutputBuffer(out)!!.order(ByteOrder.nativeOrder())
                        buffer.position(info.offset).limit(info.offset + info.size)
                        val mono = if (float) {
                            val fb = buffer.asFloatBuffer()
                            FloatArray(fb.remaining() / channels) { i -> var s = 0f; for (c in 0 until channels) s += fb.get(i * channels + c); s / channels }
                        } else {
                            val sb = buffer.asShortBuffer()
                            FloatArray(sb.remaining() / channels) { i -> var s = 0f; for (c in 0 until channels) s += sb.get(i * channels + c); s / channels / 32768f }
                        }
                        codec.releaseOutputBuffer(out, false)
                        val samples = resampler.process(mono)
                        if (samples.isNotEmpty()) onSamples(samples)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            onProgress(1f)
        } finally {
            runCatching { codec.stop() }
            codec.release()
            extractor.release()
        }
    }

    private const val TIMEOUT_US = 10_000L
}

/**
 * Converts a stream of samples from one rate to another: a moving average first, so higher
 * frequencies don't fold down into speech, then linear interpolation. Plenty for speech
 * recognition, which only needs up to 8 kHz.
 */
class Resampler(private val from: Int, private val to: Int) {
    private val step = from.toDouble() / to
    private val width = if (from > to) kotlin.math.ceil(step).toInt() else 1
    private var history = FloatArray(0)
    /** Where the next output sample falls, in input samples from the start of [history]. */
    private var position = 0.0

    fun process(input: FloatArray): FloatArray {
        if (from == to) return input
        val data = history + input
        val smoothed = if (width > 1) FloatArray(data.size) { i ->
            var s = 0f
            var n = 0
            for (k in maxOf(0, i - width + 1)..i) { s += data[k]; n++ }
            s / n
        } else data
        var count = 0
        while (position + count * step + 1 < smoothed.size) count++
        val out = FloatArray(count)
        for (n in 0 until count) {
            val p = position + n * step
            val i = p.toInt()
            val frac = (p - i).toFloat()
            out[n] = smoothed[i] * (1 - frac) + smoothed[i + 1] * frac
        }
        position += count * step
        // Keep what the next chunk still needs: the averaging window and the next sample's neighbours.
        val keepFrom = maxOf(0, minOf(position.toInt(), data.size) - width)
        history = data.copyOfRange(keepFrom, data.size)
        position -= keepFrom
        return out
    }
}
