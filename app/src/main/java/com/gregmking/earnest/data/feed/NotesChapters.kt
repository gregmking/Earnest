package com.gregmking.earnest.data.feed

import com.gregmking.earnest.data.transcript.TranscriptFormats

/**
 * Chapters written into show notes as a list of times and titles, such as "00:00 Intro" or
 * "(12:34) - The big news". Used only when the show gives no other chapters, and only when the notes
 * hold at least [MIN_CHAPTERS] such lines in time order, so a stray time in a sentence never becomes one.
 */
object NotesChapters {
    // A time at the start of a line, after any bullet or bracket, then the title.
    private val Leading = Regex("""^[\s\-–—•*·\[(]*((?:\d{1,2}:)?\d{1,3}:[0-5]\d)[\])]?\s*[-–—:|.)]*\s*(.+)$""")
    // A title, then a time at the end of the line.
    private val Trailing = Regex("""^[\s\-–—•*·]*(.+?)\s*[-–—:|(\[]*\s*((?:\d{1,2}:)?\d{1,3}:[0-5]\d)[\])]?\s*$""")

    fun parse(notes: String?, durationMs: Long? = null): List<FeedChapter> {
        if (notes.isNullOrBlank()) return emptyList()
        val lines = TranscriptFormats.plainText(notes).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val found = lines.mapNotNull { line ->
            Leading.find(line)?.let { m -> chapter(m.groupValues[1], m.groupValues[2]) }
                ?: Trailing.find(line)?.let { m -> chapter(m.groupValues[2], m.groupValues[1]) }
        }.filter { durationMs == null || durationMs <= 0 || it.startMs < durationMs }
        // The longest run of lines in time order: notes sometimes repeat a time elsewhere.
        val run = mutableListOf<FeedChapter>()
        var best = emptyList<FeedChapter>()
        for (c in found) {
            if (run.isNotEmpty() && c.startMs <= run.last().startMs) run.clear()
            run += c
            if (run.size > best.size) best = run.toList()
        }
        if (best.size < MIN_CHAPTERS) return emptyList()
        // The first chapter starts the episode, even when the notes start it at 0:30.
        return if (best.first().startMs in 1..FIRST_WITHIN_MS) listOf(best.first().copy(startMs = 0)) + best.drop(1) else best
    }

    private fun chapter(time: String, rawTitle: String): FeedChapter? {
        val parts = time.split(':').map { it.toLong() }
        if (parts.size == 3 && parts[1] > 59) return null
        val ms = parts.fold(0L) { acc, p -> acc * 60 + p } * 1000
        val title = rawTitle.trim().trimEnd('-', '–', '—', ':', '|', ' ').trim()
        if (title.isEmpty() || title.length > MAX_TITLE) return null
        return FeedChapter(ms, title, null, null)
    }

    private const val MIN_CHAPTERS = 3
    private const val MAX_TITLE = 120
    private const val FIRST_WITHIN_MS = 60_000L
}
