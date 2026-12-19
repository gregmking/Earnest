package com.gregmking.earnest.data.ai

import android.util.Log
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.gregmking.earnest.data.db.TranscriptLineEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared handle on Android's on-device Gemini Nano (via AICore / ML Kit GenAI Prompt API).
 * Serializes inference calls with a mutex so concurrent ad and chapter checks never collide with
 * AICore's single-request limit. Nothing leaves the phone.
 */
@Singleton
open class OnDeviceAi @Inject constructor() {
    private val model: GenerativeModel by lazy { Generation.getClient() }
    private val lock = Mutex()

    /** True when Gemini Nano is ready on this phone. It isn't downloaded by Earnest: that's the system's call. */
    open suspend fun available(): Boolean = try {
        model.checkStatus() == FeatureStatus.AVAILABLE
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.i(TAG, "Gemini Nano unavailable", e)
        false
    }

    /** Runs one text prompt on Gemini Nano; returns null if inference stopped or failed so callers can retry later. */
    open suspend fun generate(instruction: String, prompt: String, maxOutputTokens: Int = 256): String? = lock.withLock {
        try {
            model.generateContent(
                generateContentRequest(SystemInstruction(instruction), TextPart(prompt)) {
                    temperature = 0f
                    this.maxOutputTokens = maxOutputTokens
                },
            ).candidates.firstOrNull()?.text.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Busy, over quota, or app moved to background: let callers retry another time.
            Log.i(TAG, "On-device inference stopped", e)
            null
        }
    }

    private companion object {
        const val TAG = "OnDeviceAi"
    }
}

/** Shared windowing and line-numbered prompt formatting for Gemini Nano's ~4K-token context window. */
internal object TranscriptWindows {
    private const val WINDOW_CHARS = 7_000
    private const val OVERLAP_LINES = 6

    /** Lines numbered from 0 within the window, so the model can refer to them by index. */
    fun prompt(window: List<TranscriptLineEntity>): String =
        window.withIndex().joinToString("\n") { (i, line) -> "[$i] ${line.text}" }

    /** Splits [lines] into overlapping windows sized for Gemini Nano's context window. */
    fun windows(lines: List<TranscriptLineEntity>): List<List<TranscriptLineEntity>> {
        val out = mutableListOf<List<TranscriptLineEntity>>()
        var start = 0
        while (start < lines.size) {
            var end = start
            var chars = 0
            while (end < lines.size && (end == start || chars + lines[end].text.length + 8 <= WINDOW_CHARS)) {
                chars += lines[end].text.length + 8
                end++
            }
            out += lines.subList(start, end)
            if (end >= lines.size) break
            start = maxOf(start + 1, end - OVERLAP_LINES)
        }
        return out
    }
}
