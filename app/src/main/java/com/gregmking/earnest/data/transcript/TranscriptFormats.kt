package com.gregmking.earnest.data.transcript

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

/** One line of a transcript: a sentence or a few, said by one speaker. Untimed lines have no times. */
data class TranscriptLine(val startMs: Long?, val endMs: Long?, val speaker: String?, val text: String)

/** A transcript as read from a file: timed lines that can follow the audio, or plain paragraphs. */
data class ParsedTranscript(val timed: Boolean, val lines: List<TranscriptLine>)

/**
 * The transcript formats Podcasting 2.0's `<podcast:transcript>` tag allows: JSON, WebVTT, SRT,
 * HTML and plain text. Timed formats come in short pieces (often a word each, in JSON); those are
 * joined into lines a person reads, breaking at a new speaker, a long pause, or the end of a
 * sentence once a line is long enough.
 */
object TranscriptFormats {
    /** Best first: timed formats can follow along; JSON names speakers most reliably. */
    private val preference = listOf("application/json", "text/vtt", "application/x-subrip", "application/srt", "text/srt", "text/html", "text/plain")

    /** How good a transcript of [type] is, lower being better; null for a type Earnest can't read. */
    fun rank(type: String?): Int? = preference.indexOf(normalize(type)).takeIf { it >= 0 }

    fun normalize(type: String?): String? = type?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

    /** Reads [body] as [type], guessing from the text itself when the type is missing or wrong. Null if nothing is in it. */
    fun parse(type: String?, body: String): ParsedTranscript? {
        val text = body.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return null
        val parsed = when {
            text.startsWith("{") -> json(text)
            text.startsWith("WEBVTT") -> cues(text)
            normalize(type) == "application/json" -> json(text)
            normalize(type) in setOf("text/vtt", "application/x-subrip", "application/srt", "text/srt") -> cues(text)
            text.contains(CueTime) -> cues(text)
            text.startsWith("<") || normalize(type) == "text/html" -> ParsedTranscript(false, paragraphs(html(text)))
            else -> ParsedTranscript(false, paragraphs(text))
        }
        return parsed?.takeIf { it.lines.isNotEmpty() }
    }

    // --- JSON (Podcasting 2.0 transcript JSON) ---

    @Serializable
    private class JsonTranscript(val segments: List<Segment> = emptyList())

    @Serializable
    private class Segment(
        val speaker: String? = null,
        val startTime: Double? = null,
        val endTime: Double? = null,
        val body: String? = null,
    )

    private val lenient = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private fun json(text: String): ParsedTranscript? {
        val segments = runCatching { lenient.decodeFromString(JsonTranscript.serializer(), text).segments }.getOrNull() ?: return null
        val pieces = segments.mapNotNull { s ->
            val words = s.body?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val start = s.startTime ?: return@mapNotNull null
            Piece((start * 1000).toLong(), s.endTime?.let { (it * 1000).toLong() }, s.speaker?.trim()?.takeIf { it.isNotEmpty() }, words)
        }
        return ParsedTranscript(true, join(pieces))
    }

    // --- WebVTT and SRT ---

    private val CueTime = Regex("""((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})""")
    private val Voice = Regex("""<v(?:\.[^\s>]*)?\s+([^>]+)>""")
    private val Tag = Regex("""<[^>]+>""")
    private val SpeakerPrefix = Regex("""^([A-Z][\p{L}.'\- ]{0,40}):\s+(.+)$""")

    private fun cues(text: String): ParsedTranscript {
        val pieces = mutableListOf<Piece>()
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').lines()
        var i = 0
        while (i < lines.size) {
            val match = CueTime.find(lines[i])
            if (match == null) { i++; continue }
            val start = time(match.groupValues[1])
            val end = time(match.groupValues[2])
            val words = StringBuilder()
            var speaker: String? = null
            i++
            while (i < lines.size && lines[i].isNotBlank()) {
                var line = lines[i].trim()
                Voice.find(line)?.let { speaker = it.groupValues[1].trim() }
                line = decodeEntities(line.replace(Tag, "")).trim()
                if (speaker == null) SpeakerPrefix.find(line)?.let { speaker = it.groupValues[1].trim(); line = it.groupValues[2] }
                if (line.isNotEmpty()) words.append(if (words.isEmpty()) "" else " ").append(line)
                i++
            }
            if (words.isNotEmpty()) pieces += Piece(start, end, speaker, words.toString())
        }
        return ParsedTranscript(true, join(pieces))
    }

    private fun time(stamp: String): Long {
        val parts = stamp.replace(',', '.').split(':')
        val seconds = parts.last().toDouble()
        val minutes = parts.getOrNull(parts.size - 2)?.toLong() ?: 0
        val hours = if (parts.size == 3) parts[0].toLong() else 0
        return (hours * 3600 + minutes * 60) * 1000 + (seconds * 1000).toLong()
    }

    // --- HTML and plain text ---

    private val Breaks = Regex("""(?i)<\s*(br|/p|/div|/li|/h\d)\s*/?>""")

    /** HTML as plain text, one line per paragraph, line break or list item. */
    fun plainText(text: String): String = html(text)

    private fun html(text: String): String =
        decodeEntities(text.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "").replace(Breaks, "\n").replace(Tag, ""))

    private fun paragraphs(text: String): List<TranscriptLine> = text.replace("\r\n", "\n").split(Regex("\n\\s*\n|\n"))
        .map { it.trim().replace(Regex("\\s+"), " ") }
        .filter { it.isNotEmpty() }
        .map { line ->
            val m = SpeakerPrefix.find(line)
            if (m != null) TranscriptLine(null, null, m.groupValues[1].trim(), m.groupValues[2]) else TranscriptLine(null, null, null, line)
        }

    private val Entity = Regex("&(?:#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|([a-zA-Z]+));")
    private val NamedEntities = mapOf(
        "nbsp" to " ", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "amp" to "&",
        "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”",
    )

    /** HTML entities as text: numbered ones ("&#8211;") and the common named ones. Others are left as they are. */
    private fun decodeEntities(s: String) = Entity.replace(s) { m ->
        val (decimal, hex, name) = m.destructured
        val code = decimal.toIntOrNull() ?: hex.toIntOrNull(16)
        when {
            code == null -> NamedEntities[name] ?: m.value
            code == 160 -> " "
            Character.isValidCodePoint(code) && code > 0 -> String(Character.toChars(code))
            else -> m.value
        }
    }

    // --- Joining pieces into lines ---

    /** A timed piece of a transcript before joining: a word, a caption, or a whole sentence. */
    data class Piece(val startMs: Long, val endMs: Long?, val speaker: String?, val text: String)

    /** Joins pieces into readable lines. Shared with on-device transcription. */
    fun join(pieces: List<Piece>): List<TranscriptLine> {
        val out = mutableListOf<TranscriptLine>()
        var start = 0L
        var end: Long? = null
        var speaker: String? = null
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) out += TranscriptLine(start, end, speaker, text.toString().replace(Regex("\\s+"), " ").trim())
            text.setLength(0)
        }
        for (p in pieces.sortedBy { it.startMs }) {
            val gap = end?.let { p.startMs - it } ?: 0
            val newSpeaker = p.speaker != null && p.speaker != speaker
            val sentenceDone = text.length >= MIN_LINE && text.trimEnd().lastOrNull()?.let { it in ".?!…" } == true
            if (text.isNotEmpty() && (newSpeaker || gap >= PAUSE_MS || sentenceDone || text.length >= MAX_LINE)) flush()
            if (text.isEmpty()) { start = p.startMs; if (p.speaker != null) speaker = p.speaker }
            // Word pieces that are punctuation attach to the word before.
            val glue = text.isNotEmpty() && p.text.first() !in ".,?!;:…%)'’"
            if (glue) text.append(' ')
            text.append(p.text)
            end = p.endMs ?: p.startMs
        }
        flush()
        return out
    }

    /** A line ends at a sentence's end once it's at least this long, in characters. */
    private const val MIN_LINE = 60
    /** A line breaks wherever it is past this. */
    private const val MAX_LINE = 280
    /** A silence this long starts a new line. */
    private const val PAUSE_MS = 2_000L
}
