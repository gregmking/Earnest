package com.gregmking.earnest.data.ads

import com.gregmking.earnest.data.ai.OnDeviceAi
import com.gregmking.earnest.data.db.TranscriptLineEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds ad reads in a timed transcript with Gemini Nano, on the phone, where the phone has it. The
 * transcript goes in a window at a time (the model reads about 4,000 tokens); each window comes back
 * as ranges of line numbers. Nothing leaves the phone. On a phone without Gemini Nano this finds nothing.
 */
@Singleton
open class AdModel @Inject constructor(
    private val ai: OnDeviceAi,
) {
    /** True when Gemini Nano is ready on this phone. It isn't downloaded for this: that's the system's call. */
    open suspend fun available(): Boolean = ai.available()

    /** The ad breaks in [lines], or null when the model couldn't finish (it may run again later). */
    open suspend fun find(lines: List<TranscriptLineEntity>): List<AdBreak>? {
        val timed = lines.filter { it.startMs != null }
        val found = mutableListOf<AdBreak>()
        for (window in windows(timed)) {
            val answer = ai.generate(INSTRUCTION, prompt(window), maxOutputTokens = 128) ?: return null
            found += parse(answer, window)
        }
        return found
    }

    companion object {
        private const val INSTRUCTION = "You read podcast transcripts and find the advertisements: sponsor reads, " +
            "ad breaks and promotions for other shows or products. The show's own content is not an ad, even " +
            "when it mentions a company. Reply with the line number ranges that are ads, one per line, like " +
            "\"12-18\". Reply \"NONE\" if there are none. Reply with nothing else."

        private const val WINDOW_CHARS = 7_000
        private const val OVERLAP_LINES = 6

        /** Lines numbered from 0 within the window, so the model can name them. */
        fun prompt(window: List<TranscriptLineEntity>) =
            window.withIndex().joinToString("\n") { (i, line) -> "[$i] ${line.text}" }

        /** The transcript in windows the model can read, each overlapping the last a little. */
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

        private val Range = Regex("""(\d+)\s*(?:-|–|to)\s*(\d+)|\b(\d+)\b""")

        /** The model's answer as ad breaks, keeping only ones of a believable length. */
        fun parse(answer: String, window: List<TranscriptLineEntity>): List<AdBreak> {
            if (answer.isBlank() || answer.trim().startsWith("NONE", ignoreCase = true)) return emptyList()
            return answer.lines().mapNotNull { line ->
                val m = Range.find(line) ?: return@mapNotNull null
                val a = (m.groupValues[1].ifEmpty { m.groupValues[3] }).toIntOrNull() ?: return@mapNotNull null
                val b = m.groupValues[2].toIntOrNull() ?: a
                val first = window.getOrNull(minOf(a, b)) ?: return@mapNotNull null
                val last = window.getOrNull(maxOf(a, b).coerceAtMost(window.lastIndex)) ?: return@mapNotNull null
                val end = last.endMs ?: (last.startMs!! + 3_000)
                AdBreak(first.startMs!!, end, AdBreak.FROM_MODEL).takeIf { it.lengthMs in AdRules.MIN_MS..AdRules.MAX_MS }
            }
        }
    }
}
