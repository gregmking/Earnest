package com.gregmking.earnest.data.ai

import android.util.Log
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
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
