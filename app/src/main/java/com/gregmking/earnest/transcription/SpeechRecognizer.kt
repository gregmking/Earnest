package com.gregmking.earnest.transcription

import android.content.res.AssetManager
import com.gregmking.earnest.data.transcript.TranscriptFormats
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/**
 * Speech to text on the phone: Silero VAD finds where people are speaking (bundled in the app's
 * assets, MIT licence), and Moonshine transcribes each stretch. Each stretch becomes a piece
 * timed from where it starts. Not thread-safe; [close] it when done.
 */
class SpeechRecognizer(assets: AssetManager, modelDir: File, threads: Int) : AutoCloseable {
    private val vad = Vad(
        assets,
        VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = "silero_vad.onnx",
                threshold = 0.5f,
                minSilenceDuration = 0.4f,
                minSpeechDuration = 0.25f,
                windowSize = WINDOW,
                maxSpeechDuration = 20f,
            ),
            sampleRate = AudioDecoder.SAMPLE_RATE,
            numThreads = 1,
        ),
    )

    private val recognizer = OfflineRecognizer(
        null,
        OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = AudioDecoder.SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    preprocessor = File(modelDir, "preprocess.onnx").path,
                    encoder = File(modelDir, "encode.int8.onnx").path,
                    uncachedDecoder = File(modelDir, "uncached_decode.int8.onnx").path,
                    cachedDecoder = File(modelDir, "cached_decode.int8.onnx").path,
                ),
                tokens = File(modelDir, "tokens.txt").path,
                numThreads = threads,
            ),
        ),
    )

    private var pending = FloatArray(0)

    /** Takes more audio (16 kHz mono) and returns the stretches of speech it completed. */
    fun accept(samples: FloatArray): List<TranscriptFormats.Piece> {
        val data = pending + samples
        var at = 0
        while (at + WINDOW <= data.size) {
            vad.acceptWaveform(data.copyOfRange(at, at + WINDOW))
            at += WINDOW
        }
        pending = data.copyOfRange(at, data.size)
        return drain()
    }

    /** The speech left once the audio has ended. */
    fun finish(): List<TranscriptFormats.Piece> {
        if (pending.isNotEmpty()) vad.acceptWaveform(pending + FloatArray(WINDOW - pending.size))
        pending = FloatArray(0)
        vad.flush()
        return drain()
    }

    private fun drain(): List<TranscriptFormats.Piece> {
        val out = mutableListOf<TranscriptFormats.Piece>()
        while (!vad.empty()) {
            val segment = vad.front()
            vad.pop()
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(segment.samples, AudioDecoder.SAMPLE_RATE)
                recognizer.decode(stream)
                val text = recognizer.getResult(stream).text.trim()
                val startMs = segment.start * 1000 / AudioDecoder.SAMPLE_RATE
                val endMs = startMs + segment.samples.size * 1000L / AudioDecoder.SAMPLE_RATE
                if (text.isNotEmpty()) out += TranscriptFormats.Piece(startMs, endMs, null, text)
            } finally {
                stream.release()
            }
        }
        return out
    }

    override fun close() {
        recognizer.release()
        vad.release()
    }

    private companion object {
        /** Silero VAD looks at 512 samples (32 ms) at a time. */
        const val WINDOW = 512
    }
}
