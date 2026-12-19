package com.gregmking.earnest.data.ai

import com.gregmking.earnest.data.db.TranscriptLineEntity
import com.gregmking.earnest.data.feed.FeedChapter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates chapter markers from a timed transcript using Gemini Nano on the phone when an episode
 * doesn't publish chapters of its own. The transcript is read in overlapping windows sized for
 * Gemini Nano's context window, and results are merged with minimum spacing so chapters stay clean.
 */
@Singleton
open class ChapterModel @Inject constructor(
    private val ai: OnDeviceAi,
) {
    open suspend fun available(): Boolean = ai.available()

    /** Auto-generated chapters for [lines], or null if inference couldn't finish (may retry later). */
    open suspend fun find(lines: List<TranscriptLineEntity>): List<FeedChapter>? {
        val timed = lines.filter { it.startMs != null }
        if (timed.isEmpty()) return emptyList()
        val found = mutableListOf<FeedChapter>()
        for (window in windows(timed)) {
            val answer = ai.generate(INSTRUCTION, prompt(window), maxOutputTokens = 256) ?: return null
            found += parse(answer, window)
        }
        return merge(found)
    }

    companion object {
        private const val INSTRUCTION = "You read podcast transcripts and identify the main topic changes to create " +
            "chapter markers. Ignore ads, sponsor reads, and promos. Reply with one chapter per line as " +
            "\"lineNumber: Short Topic Title\" (2 to 6 words). Only mark genuine major topic changes. " +
            "Reply \"NONE\" if no clear topic change starts in this section. Reply with nothing else."

        private const val WINDOW_CHARS = 7_000
        private const val OVERLAP_LINES = 6
        /** Minimum separation between generated chapters so overlapping windows never emit near-duplicates. */
        const val MIN_GAP_MS = 90_000L
        private const val MAX_TITLE_CHARS = 80

        private val LinePattern = Regex("""^\s*(?:[-*•]\s*)?\[?(\d+)\]?\s*[:\-–]\s*(.+?)\s*$""")
        private val AdTitle = Regex("""(?i)\b(ads?|advert\w*|sponsor\w*|commercials?|promo(tion)?s?|ad break)\b""")

        fun prompt(window: List<TranscriptLineEntity>): String =
            window.withIndex().joinToString("\n") { (i, line) -> "[$i] ${line.text}" }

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

        fun parse(answer: String, window: List<TranscriptLineEntity>): List<FeedChapter> {
            if (answer.isBlank() || answer.trim().startsWith("NONE", ignoreCase = true)) return emptyList()
            return answer.lines().mapNotNull { raw ->
                val match = LinePattern.matchEntire(raw) ?: return@mapNotNull null
                val index = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val startMs = window.getOrNull(index)?.startMs ?: return@mapNotNull null
                val title = match.groupValues[2]
                    .trim()
                    .trim('"', '\'', '*', '`')
                    .replace(Regex("\\s+"), " ")
                    .take(MAX_TITLE_CHARS)
                    .trim()
                if (title.length < 2 || AdTitle.containsMatchIn(title)) return@mapNotNull null
                FeedChapter(startMs = startMs, title = title)
            }
        }

        /** Sorts and enforces minimum spacing between generated chapters; returns empty if fewer than 2 remain. */
        fun merge(candidates: List<FeedChapter>): List<FeedChapter> {
            val out = mutableListOf<FeedChapter>()
            for (chapter in candidates.sortedBy { it.startMs }) {
                val prev = out.lastOrNull()
                if (prev != null && chapter.startMs - prev.startMs < MIN_GAP_MS) continue
                out += chapter
            }
            return if (out.size >= 2) out else emptyList()
        }
    }
}
